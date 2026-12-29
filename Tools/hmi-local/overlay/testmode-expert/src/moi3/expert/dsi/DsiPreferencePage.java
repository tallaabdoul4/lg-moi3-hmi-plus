package moi3.expert.dsi;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIServiceStateListener;
import moi3.expert.Control;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.base.DSIListener;
import org.dsi.ifc.global.CarViewOption;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.dsi.ifc.base.DSIListener.ATTRVALIDFLAG_VALID;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NORMAL_OPERATION;

/** A page-owned subscription for explicitly typed preferences on one DSI service instance. */
final class DsiPreferencePage<S extends DSIBase, L extends DSIListener> {
    private final Class<S> serviceType;
    private final Class<L> listenerType;
    private final Supplier<DSIProxy> access;
    private final Function<Feedback, L> listenerFactory;
    private final Set<Integer> attributes = new TreeSet<>();
    private final Map<String, List<Control>> rows = new LinkedHashMap<>();
    private Binding binding;
    private long retryAt;
    private String connection = "Awaiting DSI service";

    DsiPreferencePage(Class<S> serviceType, Class<L> listenerType, Supplier<DSIProxy> access,
                      Function<Feedback, L> listenerFactory, int... capabilityAttributes) {
        this.serviceType = serviceType;
        this.listenerType = listenerType;
        this.access = access;
        this.listenerFactory = listenerFactory;
        for (int attribute : capabilityAttributes) attributes.add(attribute);
    }

    void toggle(String id, String label, int attribute, Function<Feedback, CarViewOption> capability,
                BiConsumer<S, Boolean> request) {
        add(id, id, "(Z)V", label, attribute, capability, feedback -> feedback.number(attribute),
            new String[]{"Off", "On"}, new int[]{0, 1},
            (service, feedback, value) -> request.accept(service, value != 0), (feedback, value) -> true);
    }

    void toggleThroughFactory(String method, String descriptor, String field, String label, int attribute,
                              Function<Feedback, CarViewOption> capability, Function<Feedback, Boolean> observe,
                              BiConsumer<Feedback, Boolean> request) {
        add(method + "." + field, method, descriptor, label, attribute, capability, feedback -> {
            Boolean active = observe.apply(feedback);
            return active == null ? null : active ? 1 : 0;
        }, new String[]{"Off", "On"}, new int[]{0, 1},
            (service, feedback, value) -> request.accept(feedback, value != 0), (feedback, value) -> true);
    }

    void choice(String id, String label, int attribute, Function<Feedback, CarViewOption> capability,
                String[] labels, int[] values, BiConsumer<S, Integer> request) {
        choice(id, label, attribute, capability, labels, values, request, (feedback, value) -> true);
    }

    void choice(String id, String label, int attribute, Function<Feedback, CarViewOption> capability,
                String[] labels, int[] values, BiConsumer<S, Integer> request, BiPredicate<Feedback, Integer> offered) {
        choice(id, "(I)V", label, attribute, capability, labels, values, request, offered);
    }

    void choice(String id, String descriptor, String label, int attribute, Function<Feedback, CarViewOption> capability,
                String[] labels, int[] values, BiConsumer<S, Integer> request, BiPredicate<Feedback, Integer> offered) {
        add(id, id, descriptor, label, attribute, capability, feedback -> feedback.number(attribute), labels, values,
            (service, feedback, value) -> request.accept(service, value), offered);
    }

    <T> void recordToggle(String method, String descriptor, String field, String label, int attribute,
                          Function<Feedback, CarViewOption> capability, Class<T> type, Predicate<T> read,
                          BiFunction<T, Boolean, T> edit, BiConsumer<S, T> request) {
        recordChoice(method, descriptor, field, label, attribute, capability, type, value -> read.test(value) ? 1 : 0,
            new String[]{"Off", "On"}, new int[]{0, 1}, (record, value) -> edit.apply(record, value != 0), request);
    }

    <T> void recordChoice(String method, String descriptor, String field, String label, int attribute,
                          Function<Feedback, CarViewOption> capability, Class<T> type, Function<T, Integer> read,
                          String[] labels, int[] values, BiFunction<T, Integer, T> edit, BiConsumer<S, T> request) {
        recordChoice(method, descriptor, field, label, attribute, capability, type, read, labels, values, edit, request,
            (record, value) -> true);
    }

    <T> void recordChoice(String method, String descriptor, String field, String label, int attribute,
                          Function<Feedback, CarViewOption> capability, Class<T> type, Function<T, Integer> read,
                          String[] labels, int[] values, BiFunction<T, Integer, T> edit, BiConsumer<S, T> request,
                          BiPredicate<T, Integer> offered) {
        add(method + "." + field, method, descriptor, label, attribute, capability,
            feedback -> {
                T record = feedback.get(attribute, type);
                return record == null ? null : read.apply(record);
            }, labels, values, (service, feedback, value) -> {
                T record = feedback.get(attribute, type);
                if (record == null) throw new IllegalStateException("Vehicle readback expired");
                if (!offered.test(record, value)) throw new IllegalStateException("Option is no longer available");
                request.accept(service, edit.apply(record, value));
            }, (feedback, value) -> {
                T record = feedback.get(attribute, type);
                return record != null && offered.test(record, value);
            });
    }

    private void add(String id, String method, String descriptor, String label, int attribute,
                     Function<Feedback, CarViewOption> capability, Function<Feedback, Integer> read,
                     String[] labels, int[] values, Request<S> request, BiPredicate<Feedback, Integer> offered) {
        attributes.add(attribute);
        rows.computeIfAbsent(serviceType.getName() + "." + method + descriptor, ignored -> new ArrayList<>())
            .add(new Preference(id, label, capability, read, labels, values, request, offered));
    }

    List<Control> controls(String signature) {
        return Collections.unmodifiableList(rows.getOrDefault(signature, Collections.emptyList()));
    }

    boolean hasControls(String signature) { return rows.containsKey(signature); }

    private interface Request<S> {
        void send(S service, Feedback feedback, int value);
    }

    void tick() {
        if (binding != null && !binding.active) disconnect();
        long now = System.currentTimeMillis();
        if (binding != null || now < retryAt) return;
        retryAt = now + 5000;
        try {
            binding = new Binding(access.get());
            binding.subscribe();
        } catch (RuntimeException | LinkageError failure) {
            disconnect();
            connection = "DSI service unavailable: " + failure.getClass().getSimpleName();
        }
    }

    void close() {
        disconnect();
        retryAt = 0;
    }

    private void disconnect() {
        Binding old = binding;
        binding = null;
        if (old != null) old.close();
        connection = "Awaiting DSI service";
    }

    static final class Feedback {
        private final Map<Integer, Object> values = new ConcurrentHashMap<>();

        void accept(int attribute, Object value, int validity) {
            if (validity == ATTRVALIDFLAG_VALID && value != null) values.put(attribute, value);
            else values.remove(attribute);
        }

        <T> T get(int attribute, Class<T> type) { return type.cast(values.get(attribute)); }

        Integer number(int attribute) {
            Object value = values.get(attribute);
            if (value instanceof Boolean) return ((Boolean)value) ? 1 : 0;
            return (Integer)value;
        }
    }

    private final class Binding implements DSIServiceStateListener {
        private final DSIProxy proxy;
        private final Feedback feedback = new Feedback();
        private final Map<String, Integer> pending = new ConcurrentHashMap<>();
        private final L listener = listenerFactory.apply(feedback);
        private final int[] subscribedAttributes = attributes.stream().mapToInt(Integer::intValue).toArray();
        private final S service;
        private volatile boolean active = true;

        Binding(DSIProxy proxy) {
            this.proxy = proxy;
            service = serviceType.cast(proxy.getService(null, serviceType, 0));
            if (service == null) throw new IllegalStateException("DSI service missing");
        }

        void subscribe() {
            proxy.addServiceStateListener(serviceType, 0, this);
            proxy.addResponseListener(null, listenerType, 0, listener);
            service.setNotification(subscribedAttributes, listener);
        }

        public void registered(String name, int instance) { }

        public void unregistered(String name, int instance) {
            if (instance == 0 && serviceType.getName().equals(name)) active = false;
        }

        void close() {
            active = false;
            try { service.clearNotification(subscribedAttributes, listener); }
            catch (RuntimeException | LinkageError ignored) { }
            try { proxy.removeResponseListener(null, listenerType, 0, listener); }
            catch (RuntimeException | LinkageError ignored) { }
            try { proxy.removeServiceStateListener(serviceType, 0, this); }
            catch (RuntimeException | LinkageError ignored) { }
        }
    }

    private final class Preference implements Control {
        private final String id, label;
        private final Function<Feedback, CarViewOption> capability;
        private final Function<Feedback, Integer> read;
        private final String[] labels;
        private final int[] values;
        private final Request<S> request;
        private final BiPredicate<Feedback, Integer> offered;

        Preference(String id, String label, Function<Feedback, CarViewOption> capability, Function<Feedback, Integer> read,
                   String[] labels, int[] values, Request<S> request, BiPredicate<Feedback, Integer> offered) {
            this.id = id;
            this.label = label;
            this.capability = capability;
            this.read = read;
            this.labels = labels;
            this.values = values;
            this.request = request;
            this.offered = offered;
        }

        public String id() { return id; }
        public String label() { return label; }

        private List<Integer> choices(Binding current) {
            List<Integer> choices = new ArrayList<>();
            if (current != null && current.active) {
                for (int i = 0; i < values.length; i++) {
                    if (offered.test(current.feedback, values[i])) choices.add(i);
                }
            }
            return choices;
        }

        public String[] options() {
            List<Integer> choices = choices(binding);
            String[] result = new String[choices.size()];
            for (int i = 0; i < result.length; i++) result[i] = labels[choices.get(i)];
            return result;
        }

        public int selected() {
            Binding current = binding;
            if (current == null || !current.active) return -1;
            Integer observed = read.apply(current.feedback);
            if (observed == null) return -1;
            int index = 0;
            for (int value : values) {
                if (!offered.test(current.feedback, value)) continue;
                if (value == observed) return index;
                index++;
            }
            return -1;
        }

        private String unavailable(Binding current) {
            if (current == null) return connection;
            if (!current.active) return "DSI service disconnected";
            CarViewOption option = capability.apply(current.feedback);
            if (option == null) return "Awaiting valid capability report";
            if (option.state != VIEWOPTIONSTATE_NORMAL_OPERATION) {
                return "Unavailable (state " + option.state + ", reason " + option.reason + ")";
            }
            if (read.apply(current.feedback) == null) return "Awaiting valid vehicle readback";
            for (int value : values) if (offered.test(current.feedback, value)) return null;
            return "No supported choices reported";
        }

        public boolean available() { return unavailable(binding) == null; }

        public String status() {
            Binding current = binding;
            String unavailable = unavailable(current);
            if (unavailable != null) return unavailable;
            Integer observed = read.apply(current.feedback);
            if (observed == null) return "Awaiting valid vehicle readback";
            Integer requested = current.pending.get(id);
            if (observed.equals(requested)) current.pending.remove(id, requested);
            return "Vehicle readback: " + labelFor(observed)
                + (requested != null && !requested.equals(observed) ? " | Awaiting " + labelFor(requested) : "");
        }

        private String labelFor(int value) {
            for (int i = 0; i < values.length; i++) if (values[i] == value) return labels[i];
            return Integer.toString(value);
        }

        public void select(int index) { select(index, null); }

        public void select(int index, String[] displayedOptions) {
            Binding current = binding;
            String unavailable = unavailable(current);
            if (unavailable != null) throw new IllegalStateException(unavailable);
            List<Integer> choices = choices(current);
            if (displayedOptions != null && !matchesDisplayedChoices(choices, displayedOptions)) {
                throw new IllegalStateException("Available choices changed");
            }
            if (index < 0 || index >= choices.size()) throw new IllegalArgumentException("Invalid option");
            int value = values[choices.get(index)];
            if (!current.active || !offered.test(current.feedback, value)) throw new IllegalStateException("Option is no longer available");
            request.send(current.service, current.feedback, value);
            current.pending.put(id, value);
        }

        private boolean matchesDisplayedChoices(List<Integer> choices, String[] displayedOptions) {
            if (choices.size() != displayedOptions.length) return false;
            for (int i = 0; i < displayedOptions.length; i++) {
                if (!labels[choices.get(i)].equals(displayedOptions[i])) return false;
            }
            return true;
        }
    }
}
