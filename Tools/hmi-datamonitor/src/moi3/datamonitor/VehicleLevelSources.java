package moi3.datamonitor;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.dsiproxy.DSIServiceStateListener;
import de.vw.mib.asl.internal.car.abstractclasses.dsiadapter.DSICarComfortAdapter;
import de.vw.mib.asl.internal.car.abstractclasses.dsiadapter.DSICarHybridAdapter;
import de.vw.mib.asl.internal.car.abstractclasses.dsiadapter.DSICarKombiAdapter;
import de.vw.mib.asl.internal.car.abstractclasses.dsiadapter.DSICarVehicleStatesAdapter;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.base.DSIListener;
import org.dsi.ifc.carcomfort.DSICarComfort;
import org.dsi.ifc.carcomfort.DSICarComfortListener;
import org.dsi.ifc.carcomfort.RDKResidualBatteryLifetime;
import org.dsi.ifc.carcomfort.RDKViewOptions;
import org.dsi.ifc.carhybrid.BatteryControlChargeState;
import org.dsi.ifc.carhybrid.DSICarHybrid;
import org.dsi.ifc.carhybrid.DSICarHybridListener;
import org.dsi.ifc.carkombi.DSICarKombi;
import org.dsi.ifc.carkombi.DSICarKombiListener;
import org.dsi.ifc.carvehiclestates.DSICarVehicleStates;
import org.dsi.ifc.carvehiclestates.DSICarVehicleStatesListener;
import org.dsi.ifc.carvehiclestates.OilLevelData;
import org.dsi.ifc.global.CarBCCurrentRange;
import org.dsi.ifc.global.CarConstants;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/** Read-only subscriptions owned by visible charging, range, oil-level and tyre-battery pages. */
final class VehicleLevelSources {
    static final String CHARGING_CURRENT = "charging.current";
    static final String FUEL_RANGE = "range.fuel";
    static final String ELECTRIC_RANGE = "range.electric";
    static final String OIL_LEVEL = "oil.level";
    private static final long RETRY_MS = 5000;

    private final SignalBook book;
    private final Supplier<DSIProxy> access;
    private final Source charging, range, oil, tyreBattery;

    VehicleLevelSources(SignalBook book) {
        this(book, () -> DSIProxyFactory.getDSIProxyAPI().getDSIProxy());
    }

    VehicleLevelSources(SignalBook book, Supplier<DSIProxy> access) {
        this.book = book;
        this.access = access;
        book.define(CHARGING_CURRENT, "Charging current", "DSI.CarHybrid.BatteryControlChargeState.current");
        book.define(FUEL_RANGE, "Fuel range", "DSI.CarKombi.BCCurrentRange1");
        book.define(ELECTRIC_RANGE, "Electric range", "DSI.CarKombi.BCCurrentRange2");
        book.define(OIL_LEVEL, "Engine oil level", "DSI.CarVehicleStates.OilLevelData.level");
        String[] wheels = {"FrontLeft", "FrontRight", "RearLeft", "RearRight"};
        for (int i = 0; i < wheels.length; i++) {
            book.define(SignalBook.TYRE_BATTERY_IDS[i], "TPMS battery " + wheels[i],
                "DSI.CarComfort.RDKResidualBatteryLifetime.lifetime" + wheels[i]);
        }
        charging = new Source(DSICarHybrid.class, DSICarHybridListener.class,
            new int[]{DSICarHybrid.ATTR_BATTERYCONTROLCHARGESTATE}, this::chargingListener, CHARGING_CURRENT);
        range = new Source(DSICarKombi.class, DSICarKombiListener.class,
            new int[]{DSICarKombi.ATTR_BCCURRENTRANGE1, DSICarKombi.ATTR_BCCURRENTRANGE2},
            this::rangeListener, FUEL_RANGE, ELECTRIC_RANGE);
        oil = new Source(DSICarVehicleStates.class, DSICarVehicleStatesListener.class,
            new int[]{DSICarVehicleStates.ATTR_OILLEVELDATA}, this::oilListener, OIL_LEVEL);
        tyreBattery = new Source(DSICarComfort.class, DSICarComfortListener.class,
            new int[]{DSICarComfort.ATTR_RDKVIEWOPTIONS, DSICarComfort.ATTR_RDKRESIDUALBATTERYLIFETIME},
            this::tyreBatteryListener, SignalBook.TYRE_BATTERY_IDS);
    }

    void reconcile(Set<String> demand) {
        charging.reconcile(demand.contains(CHARGING_CURRENT));
        range.reconcile(demand.contains(FUEL_RANGE) || demand.contains(ELECTRIC_RANGE));
        oil.reconcile(demand.contains(OIL_LEVEL));
        boolean batteryNeeded = false;
        for (String id : SignalBook.TYRE_BATTERY_IDS) batteryNeeded |= demand.contains(id);
        tyreBattery.reconcile(batteryNeeded);
    }

    private DSIListener chargingListener(Binding binding) {
        return new DSICarHybridAdapter() {
            @Override public void updateBatteryControlChargeState(BatteryControlChargeState value, int flag) {
                Integer current = value == null ? null : value.current;
                // BatteryControl V2.43 uses amperes for 0–240. Higher codes are reserved or logical levels.
                boolean valid = current != null && current >= 0 && current <= 240
                    && value.chargeState != DSICarHybrid.BATTERYCONTROLCHARGESTATE_INIT;
                binding.observe(CHARGING_CURRENT, current, "A", flag, valid);
            }
        };
    }

    private DSIListener rangeListener(Binding binding) {
        return new DSICarKombiAdapter() {
            @Override public void updateBCCurrentRange1(CarBCCurrentRange value, int flag) {
                distance(FUEL_RANGE, value, flag);
            }

            @Override public void updateBCCurrentRange2(CarBCCurrentRange value, int flag) {
                distance(ELECTRIC_RANGE, value, flag);
            }

            private void distance(String id, CarBCCurrentRange value, int flag) {
                String unit = value == null ? "?" :
                    value.currentRangeUnit == CarConstants.DISTANCEUNIT_KM ? "km" :
                    value.currentRangeUnit == CarConstants.DISTANCEUNIT_MI ? "mi" : "?";
                boolean valid = value != null && value.state == CarConstants.BCVALUESTATE_VALID
                    && !"?".equals(unit) && value.currentRangeValue >= 0 && value.currentRangeValue < 0xffff;
                binding.observe(id, value == null ? null : value.currentRangeValue, unit, flag, valid);
            }
        };
    }

    private DSIListener oilListener(Binding binding) {
        return new DSICarVehicleStatesAdapter() {
            @Override public void updateOilLevelData(OilLevelData value, int flag) {
                // The factory OilStatusService uses the eight-step bar graph.
                boolean valid = value != null && value.oilsystem && value.bargraph && value.level >= 0 && value.level <= 8
                    && (value.warnings == DSICarVehicleStates.OILLEVELWARNINGS_MIN
                        || value.warnings == DSICarVehicleStates.OILLEVELWARNINGS_UNDERFILL
                        || value.warnings == DSICarVehicleStates.OILLEVELWARNINGS_OVERFILL
                        || value.warnings == DSICarVehicleStates.OILLEVELWARNINGS_OILOK
                        || value.warnings == DSICarVehicleStates.OILLEVELWARNINGS_CHECKOIL);
                binding.observe(OIL_LEVEL, value == null ? null : value.level, "step", flag, valid);
            }
        };
    }

    private DSIListener tyreBatteryListener(Binding binding) {
        return new DSICarComfortAdapter() {
            private boolean optionsReceived, available;
            private RDKResidualBatteryLifetime initialValue;
            private int initialFlag;

            @Override public void updateRDKViewOptions(RDKViewOptions options, int flag) {
                synchronized (binding) {
                    if (!binding.active) return;
                    boolean enabled = flag == DSIListener.ATTRVALIDFLAG_VALID && options != null
                        && options.residualBatteryLifetime != null
                        && options.residualBatteryLifetime.state == CarConstants.VIEWOPTIONSTATE_NORMAL_OPERATION;
                    if (enabled && !optionsReceived && initialValue != null) publish(initialValue, initialFlag);
                    if (!enabled && (available || !optionsReceived)) publish(null, flag);
                    initialValue = null;
                    available = enabled;
                    optionsReceived = true;
                }
            }

            @Override public void updateRDKResidualBatteryLifetime(RDKResidualBatteryLifetime value, int flag) {
                synchronized (binding) {
                    if (!binding.active) return;
                    if (available) publish(value, flag);
                    else if (!optionsReceived) {
                        initialValue = value;
                        initialFlag = flag;
                    }
                }
            }

            private void publish(RDKResidualBatteryLifetime value, int flag) {
                int unit = value == null ? -1 : value.lifetimeUnit;
                boolean months = unit == DSICarComfort.RDKBATTERYLIFETIMEUNIT_MONTH;
                boolean percent = unit == DSICarComfort.RDKBATTERYLIFETIMEUNIT_PERCENT;
                int max = months ? 120 : percent ? 100 : -1;
                int[] readings = value == null ? new int[]{-1, -1, -1, -1} :
                    new int[]{value.lifetimeFrontLeft, value.lifetimeFrontRight, value.lifetimeRearLeft, value.lifetimeRearRight};
                for (int i = 0; i < readings.length; i++) {
                    int reading = readings[i];
                    // Out-of-range fields include the supplier's 255 unavailable sentinel.
                    boolean valid = reading >= 0 && reading <= max;
                    binding.observe(SignalBook.TYRE_BATTERY_IDS[i], valid ? reading : null,
                        months ? "months" : percent ? "%" : "?", flag, valid);
                }
            }
        };
    }

    private final class Source {
        final Class<? extends DSIBase> type;
        final Class<?> listenerType;
        final int[] attributes;
        final Function<Binding, DSIListener> listenerFactory;
        final String[] ids;
        private Binding binding;
        private long retryAt;

        Source(Class<? extends DSIBase> type, Class<?> listenerType, int[] attributes,
               Function<Binding, DSIListener> listenerFactory, String... ids) {
            this.type = type;
            this.listenerType = listenerType;
            this.attributes = attributes;
            this.listenerFactory = listenerFactory;
            this.ids = ids;
        }

        void reconcile(boolean needed) {
            if (binding != null && (!needed || !binding.active)) {
                binding.close();
                binding = null;
            }
            if (!needed) {
                retryAt = 0;
                return;
            }
            long now = VehicleSources.now();
            if (binding != null || now < retryAt) return;
            retryAt = now + RETRY_MS;
            try {
                DSIProxy proxy = access.get();
                if (proxy == null) throw new IllegalStateException("DSI proxy unavailable");
                binding = new Binding(this, proxy);
                binding.open();
            } catch (RuntimeException | LinkageError failure) {
                if (binding != null) {
                    binding.close();
                    binding = null;
                }
                for (String id : ids) book.waiting(id, type.getSimpleName() + ": " + failure.getClass().getSimpleName());
            }
        }
    }

    private final class Binding implements DSIServiceStateListener {
        final Source source;
        final DSIProxy proxy;
        final DSIListener listener;
        private DSIBase service;
        volatile boolean active = true;

        Binding(Source source, DSIProxy proxy) {
            this.source = source;
            this.proxy = proxy;
            this.listener = source.listenerFactory.apply(this);
        }

        void open() {
            for (String id : source.ids) book.waiting(id, "Awaiting " + source.type.getSimpleName());
            service = proxy.getService(null, source.type);
            if (service == null) throw new IllegalStateException("DSI service unavailable");
            proxy.addServiceStateListener(source.type, 0, this);
            proxy.addResponseListener(null, source.listenerType, listener);
            service.setNotification(source.attributes, listener);
        }

        synchronized void observe(String id, Integer value, String unit, int flag, boolean valid) {
            if (active) book.observeSubscription(id, value, unit, valid && flag == DSIListener.ATTRVALIDFLAG_VALID,
                source.type.getSimpleName() + " validFlag=" + flag, VehicleSources.now());
        }

        @Override public void registered(String name, int instance) {}

        @Override public void unregistered(String name, int instance) {
            if (instance == 0 && source.type.getName().equals(name)) invalidate();
        }

        private synchronized void invalidate() {
            if (!active) return;
            active = false;
            for (String id : source.ids) book.pause(id);
        }

        void close() {
            invalidate();
            try { if (service != null) service.clearNotification(source.attributes, listener); }
            catch (RuntimeException | LinkageError failure) { report(failure); }
            try { proxy.removeResponseListener(null, source.listenerType, listener); }
            catch (RuntimeException | LinkageError failure) { report(failure); }
            try { proxy.removeServiceStateListener(source.type, 0, this); }
            catch (RuntimeException | LinkageError failure) { report(failure); }
        }

        private void report(Throwable failure) {
            System.err.println("[VEHICLE LEVELS] " + source.type.getSimpleName() + " unsubscribe: " + failure.getClass().getSimpleName());
        }
    }
}
