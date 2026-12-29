package moi3.expert.dsi;

import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.clientapi.car.etrak.timer.EtrakTimer;
import de.vw.mib.asl.clientapi.car.etrak.timer.EtrakTimerAPI;
import moi3.expert.ExpertScreens;
import org.dsi.ifc.carhybrid.BatteryControlProgrammedTimer;
import org.dsi.ifc.carhybrid.BatteryControlTimerState;
import org.dsi.ifc.carhybrid.BatteryControlViewOptions;
import org.dsi.ifc.carhybrid.DSICarHybrid;
import org.dsi.ifc.carhybrid.DSICarHybridListener;
import org.dsi.ifc.global.CarViewOption;

import java.util.function.Supplier;

import static de.vw.mib.asl.clientapi.ASLClientAPI.API_STATE_CONNECTED;
import static org.dsi.ifc.carhybrid.DSICarHybrid.ATTR_BATTERYCONTROLTIMERSTATE;
import static org.dsi.ifc.carhybrid.DSICarHybrid.ATTR_BATTERYCONTROLVIEWOPTIONS;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NORMAL_OPERATION;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NOT_EXISTING;

/** Uses the factory activation controller so one-shot departure dates can be corrected before activation. */
final class DsiChargingTimerActivation {
    private final Supplier<EtrakTimerAPI> access;
    private Pending pending;

    DsiChargingTimerActivation(Supplier<EtrakTimerAPI> access) {
        this.access = access;
    }

    static EtrakTimerAPI api() {
        ASLClientAPIRegistry registry = (ASLClientAPIRegistry) ExpertScreens.service(ASLClientAPIRegistry.class.getName());
        return registry == null ? null : registry.getAPI(EtrakTimerAPI.class, 0);
    }

    void addTo(DsiPreferencePage<DSICarHybrid, DSICarHybridListener> page) {
        for (int index = 0; index < 3; index++) {
            int slot = index;
            int number = slot + 1;
            page.toggleThroughFactory("setBatteryControlTimerState", "(Lorg/dsi/ifc/carhybrid/BatteryControlProgrammedTimer;)V",
                "timer" + number, "Charging departure timer " + number, ATTR_BATTERYCONTROLTIMERSTATE,
                this::available, feedback -> {
                    BatteryControlProgrammedTimer state = state(feedback);
                    return state == null ? null : active(state, slot);
                }, (feedback, enabled) -> send(feedback, slot, enabled));
        }
    }

    void update(DsiPreferencePage.Feedback feedback, BatteryControlTimerState value, int flag) {
        BatteryControlProgrammedTimer timer = value == null ? null : value.programmedTimer;
        feedback.accept(ATTR_BATTERYCONTROLTIMERSTATE, timer == null ? null :
            new BatteryControlProgrammedTimer(timer.timer1, timer.timer2, timer.timer3, timer.timer4), flag);
    }

    private synchronized CarViewOption available(DsiPreferencePage.Feedback feedback) {
        BatteryControlViewOptions view = feedback.get(ATTR_BATTERYCONTROLVIEWOPTIONS, BatteryControlViewOptions.class);
        return ready(state(feedback), view) == null ? null : view.getTimerState();
    }

    private EtrakTimerAPI ready(BatteryControlProgrammedTimer state, BatteryControlViewOptions view) {
        if (state == null) return null;
        if (pending != null && active(state, pending.slot) == pending.desired) pending = null;
        // The supplier controller writes all three slots and always clears slot four.
        if (pending != null || view == null || state.timer4 || view.timer4 == null
            || view.timer4.state != VIEWOPTIONSTATE_NOT_EXISTING || !normal(view.timerState) || !normal(view.profileList)
            || !normal(view.timer1) || !normal(view.timer2) || !normal(view.timer3)) return null;
        try {
            EtrakTimerAPI api = access.get();
            if (api == null || api.getAPIState() != API_STATE_CONNECTED || api.requests() == null) return null;
            EtrakTimerAPI.Attributes attrs = api.attributes();
            if (attrs == null || !attrs.isWaitingForDataStateValid() || attrs.getWaitingForDataState()
                || !attrs.isTimer1Valid() || !attrs.isTimer2Valid() || !attrs.isTimer3Valid()) return null;
            return matches(attrs.getTimer1(), state.timer1) && matches(attrs.getTimer2(), state.timer2)
                && matches(attrs.getTimer3(), state.timer3) ? api : null;
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private synchronized void send(DsiPreferencePage.Feedback feedback, int slot, boolean enabled) {
        BatteryControlViewOptions view = feedback.get(ATTR_BATTERYCONTROLVIEWOPTIONS, BatteryControlViewOptions.class);
        BatteryControlProgrammedTimer state = state(feedback);
        EtrakTimerAPI api = ready(state, view);
        if (api == null) throw new IllegalStateException("Charging timers are unavailable");
        // The factory request toggles the slot even when its boolean equals the current state.
        if (active(state, slot) == enabled) return;
        Pending request = new Pending(slot, enabled);
        pending = request;
        api.requests().requestTimerActivation(code -> {
            if (code != 0) rejected(request);
        }, slot, enabled);
    }

    private synchronized void rejected(Pending request) {
        if (pending == request) pending = null;
    }

    private static boolean normal(CarViewOption option) {
        return option != null && option.state == VIEWOPTIONSTATE_NORMAL_OPERATION;
    }

    private static boolean matches(EtrakTimer timer, boolean active) {
        return timer != null && timer.isIsTimerActivatedSet() && timer.getIsTimerActivated() == active;
    }

    private static boolean active(BatteryControlProgrammedTimer state, int slot) {
        switch (slot) {
            case 0: return state.timer1;
            case 1: return state.timer2;
            case 2: return state.timer3;
            default: throw new IllegalArgumentException("Invalid charging timer slot");
        }
    }

    private static BatteryControlProgrammedTimer state(DsiPreferencePage.Feedback feedback) {
        return feedback.get(ATTR_BATTERYCONTROLTIMERSTATE, BatteryControlProgrammedTimer.class);
    }

    private static final class Pending {
        final int slot;
        final boolean desired;

        Pending(int slot, boolean desired) {
            this.slot = slot;
            this.desired = desired;
        }
    }
}
