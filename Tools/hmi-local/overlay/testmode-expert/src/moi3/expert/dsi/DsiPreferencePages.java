package moi3.expert.dsi;

import de.vw.mib.asl.clientapi.car.etrak.timer.EtrakTimerAPI;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.internal.timedate.baseservice.requests.TimeZoneMapper;
import org.dsi.ifc.caraircondition.*;
import org.dsi.ifc.carhybrid.*;
import org.dsi.ifc.carkombi.*;
import org.dsi.ifc.carlight.*;
import org.dsi.ifc.carseat.*;
import org.dsi.ifc.cartimeunitslanguage.*;
import org.dsi.ifc.global.CarViewOption;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Month;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.Locale;
import java.util.stream.IntStream;

import static org.dsi.ifc.caraircondition.DSICarAirCondition.*;
import static org.dsi.ifc.carhybrid.DSICarHybrid.*;
import static org.dsi.ifc.carkombi.DSICarKombi.*;
import static org.dsi.ifc.carlight.DSICarLight.*;
import static org.dsi.ifc.carseat.DSICarSeat.*;
import static org.dsi.ifc.cartimeunitslanguage.DSICarTimeUnitsLanguage.*;
import static org.dsi.ifc.global.CarConstants.*;

/** Typed setter, notification and capability bindings from the supplier DSI interfaces. */
final class DsiPreferencePages {
    private static final float HEADLAMP_STEP = 16.666666F;

    private DsiPreferencePages() {}

    static <T> Function<DsiPreferencePage.Feedback, CarViewOption> capability(
            int attribute, Class<T> type, Function<T, CarViewOption> getter) {
        return feedback -> {
            T view = feedback.get(attribute, type);
            return view == null ? null : getter.apply(view);
        };
    }

    static DsiPreferencePage<DSICarAirCondition, DSICarAirConditionListener> climate(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarAirCondition, DSICarAirConditionListener> page =
            new DsiPreferencePage<>(DSICarAirCondition.class, DSICarAirConditionListener.class, access, feedback -> new DSICarAirConditionListener() {
                @Override public void updateAirconViewOptionsMaster(AirconMasterViewOptions value, int flag) { feedback.accept(ATTR_AIRCONVIEWOPTIONSMASTER, value, flag); }
                @Override public void updateAirconAirCirculationMan(boolean value, int flag) { feedback.accept(ATTR_AIRCONAIRCIRCULATIONMAN, value, flag); }
                @Override public void updateAirconAirCirculationAuto(boolean value, int flag) { feedback.accept(ATTR_AIRCONAIRCIRCULATIONAUTO, value, flag); }
                @Override public void updateAirconRearWindowHeater(boolean value, int flag) { feedback.accept(ATTR_AIRCONREARWINDOWHEATER, value, flag); }
                @Override public void updateAirconRearWindowHeaterPermanent(boolean value, int flag) { feedback.accept(ATTR_AIRCONREARWINDOWHEATERPERMANENT, value, flag); }
                @Override public void updateAirconFrontWindowHeater(boolean value, int flag) { feedback.accept(ATTR_AIRCONFRONTWINDOWHEATER, value, flag); }
                @Override public void updateAirconHeater(boolean value, int flag) { feedback.accept(ATTR_AIRCONHEATER, value, flag); }
                @Override public void updateAirconRearAuxHeater(boolean value, int flag) { feedback.accept(ATTR_AIRCONREARAUXHEATER, value, flag); }
                @Override public void updateAirconDefrost(boolean value, int flag) { feedback.accept(ATTR_AIRCONDEFROST, value, flag); }
                @Override public void updateAirconMaxDefrost(boolean value, int flag) { feedback.accept(ATTR_AIRCONMAXDEFROST, value, flag); }
                @Override public void updateAirconSolar(boolean value, int flag) { feedback.accept(ATTR_AIRCONSOLAR, value, flag); }
                @Override public void updateAirconAC(boolean value, int flag) { feedback.accept(ATTR_AIRCONAC, value, flag); }
                @Override public void updateAirconMaxAC(boolean value, int flag) { feedback.accept(ATTR_AIRCONMAXAC, value, flag); }
                @Override public void updateAirconEcoAC(boolean value, int flag) { feedback.accept(ATTR_AIRCONECOAC, value, flag); }
                @Override public void updateAirconMaxACRear(boolean value, int flag) { feedback.accept(ATTR_AIRCONMAXACREAR, value, flag); }
                @Override public void updateAirconRearControl(boolean value, int flag) { feedback.accept(ATTR_AIRCONREARCONTROL, value, flag); }
                @Override public void updateAirconRearControlFondPlus(boolean value, int flag) { feedback.accept(ATTR_AIRCONREARCONTROLFONDPLUS, value, flag); }
                @Override public void updateAirconSuppressVisualisation(boolean value, int flag) { feedback.accept(ATTR_AIRCONSUPPRESSVISUALISATION, value, flag); }
                @Override public void updateAirconResidualHeat(boolean value, int flag) { feedback.accept(ATTR_AIRCONRESIDUALHEAT, value, flag); }
                @Override public void updateAirconSideWindowDefrost(boolean value, int flag) { feedback.accept(ATTR_AIRCONSIDEWINDOWDEFROST, value, flag); }
                @Override public void updateAirconBehaviorMode(int value, int flag) { feedback.accept(ATTR_AIRCONBEHAVIORMODE, value, flag); }
                @Override public void updateAirconACAll(AirconAC value, int flag) { feedback.accept(ATTR_AIRCONACALL, value, flag); }
                @Override public void updateAirconBlowerCompensation(AirconBlowerCompensation value, int flag) { feedback.accept(ATTR_AIRCONBLOWERCOMPENSATION, value, flag); }
                @Override public void updateAirconSteeringWheelHeater(AirconSteeringWheelHeater value, int flag) { feedback.accept(ATTR_AIRCONSTEERINGWHEELHEATER, value, flag); }
                @Override public void updateAirconPureAir(AirconPureAirSetup setup, int state, int flag) { feedback.accept(ATTR_AIRCONPUREAIR, setup, flag); }
                @Override public void updateAirconPureAirExtended(AirconPureAirSetup setup, int state, AirconPureAirMessages messages, int flag) {
                    feedback.accept(ATTR_AIRCONPUREAIREXTENDED, setup, flag);
                }
            }, ATTR_AIRCONVIEWOPTIONSMASTER);
        page.toggle("setAirconAirCirculationMan", "Manual air recirculation", ATTR_AIRCONAIRCIRCULATIONMAN,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconAirCirculationMan), DSICarAirCondition::setAirconAirCirculationMan);
        page.toggle("setAirconAirCirculationAuto", "Automatic air recirculation", ATTR_AIRCONAIRCIRCULATIONAUTO,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconAirCirculationAuto), DSICarAirCondition::setAirconAirCirculationAuto);
        page.toggle("setAirconRearWindowHeater", "Rear-window heating", ATTR_AIRCONREARWINDOWHEATER,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconRearWindowHeater), DSICarAirCondition::setAirconRearWindowHeater);
        page.toggle("setAirconRearWindowHeaterPermanent", "Continuous rear-window heating", ATTR_AIRCONREARWINDOWHEATERPERMANENT,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconRearWindowHeaterPermanent), DSICarAirCondition::setAirconRearWindowHeaterPermanent);
        page.toggle("setAirconFrontWindowHeater", "Front-window heating", ATTR_AIRCONFRONTWINDOWHEATER,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconFrontWindowHeater), DSICarAirCondition::setAirconFrontWindowHeater);
        page.toggle("setAirconHeater", "Climate heater", ATTR_AIRCONHEATER,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconHeater), DSICarAirCondition::setAirconHeater);
        page.toggle("setAirconRearAuxHeater", "Rear auxiliary heater", ATTR_AIRCONREARAUXHEATER,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconRearAuxHeater), DSICarAirCondition::setAirconRearAuxHeater);
        page.toggle("setAirconDefrost", "Defrost", ATTR_AIRCONDEFROST,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconDefrost), DSICarAirCondition::setAirconDefrost);
        page.toggle("setAirconMaxDefrost", "Maximum defrost", ATTR_AIRCONMAXDEFROST,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconMaxDefrost), DSICarAirCondition::setAirconMaxDefrost);
        page.toggle("setAirconSolar", "Solar ventilation", ATTR_AIRCONSOLAR,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconSolar), DSICarAirCondition::setAirconSolar);
        page.toggle("setAirconAC", "Air conditioning", ATTR_AIRCONAC,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconAC), DSICarAirCondition::setAirconAC);
        page.toggle("setAirconMaxAC", "Maximum air conditioning", ATTR_AIRCONMAXAC,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconMaxAC), DSICarAirCondition::setAirconMaxAC);
        page.toggle("setAirconEcoAC", "Eco air conditioning", ATTR_AIRCONECOAC,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconEcoAC), DSICarAirCondition::setAirconEcoAC);
        page.toggle("setAirconMaxACRear", "Maximum rear air conditioning", ATTR_AIRCONMAXACREAR,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconMaxACRear), DSICarAirCondition::setAirconMaxACRear);
        page.toggle("setAirconRearControl", "Rear climate controls", ATTR_AIRCONREARCONTROL,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconRearControl), DSICarAirCondition::setAirconRearControl);
        page.toggle("setAirconRearControlFondPlus", "Rear Plus climate controls", ATTR_AIRCONREARCONTROLFONDPLUS,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconRearControlFondPlus), DSICarAirCondition::setAirconRearControlFondPlus);
        page.toggle("setAirconSuppressVisualisation", "Suppress climate pop-up", ATTR_AIRCONSUPPRESSVISUALISATION,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconSuppressVisualisation), DSICarAirCondition::setAirconSuppressVisualisation);
        page.toggle("setAirconResidualHeat", "Residual heating", ATTR_AIRCONRESIDUALHEAT,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconResidualHeat), DSICarAirCondition::setAirconResidualHeat);
        page.toggle("setAirconSideWindowDefrost", "Side-window defrost", ATTR_AIRCONSIDEWINDOWDEFROST,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconSideWindowDefrost), DSICarAirCondition::setAirconSideWindowDefrost);
        page.choice("setAirconBehaviorMode", "Climate operating mode", ATTR_AIRCONBEHAVIORMODE,
            capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, AirconMasterViewOptions::getAirconBehaviorMode),
            new String[]{"Default", "Easy", "Range"}, new int[]{BEHAVIORMODE_DEFAULT, BEHAVIORMODE_EASY, BEHAVIORMODE_RANGE},
            DSICarAirCondition::setAirconBehaviorMode);
        acMode(page, "ac", "Combined AC setup: air conditioning", AirconMasterViewOptions::getAirconAC, AirconAC::isAc,
            (record, enabled) -> record.ac = enabled);
        acMode(page, "eco", "Combined AC setup: Eco AC", AirconMasterViewOptions::getAirconEcoAC, AirconAC::isAcEco,
            (record, enabled) -> record.acEco = enabled);
        acMode(page, "max", "Combined AC setup: maximum AC", AirconMasterViewOptions::getAirconMaxAC, AirconAC::isAcMax,
            (record, enabled) -> record.acMax = enabled);
        acMode(page, "rear", "Combined AC setup: maximum rear AC", AirconMasterViewOptions::getAirconMaxACRear, AirconAC::isAcMaxRear,
            (record, enabled) -> record.acMaxRear = enabled);
        String blower = "(Lorg/dsi/ifc/caraircondition/AirconBlowerCompensation;)V";
        page.recordToggle("setAirconBlowerCompensation", blower, "speech", "Blower compensation during voice control",
            ATTR_AIRCONBLOWERCOMPENSATION, climateOption(AirconMasterViewOptions::getAirconSDSAirBlowerCompensation),
            AirconBlowerCompensation.class, AirconBlowerCompensation::isSds,
            (record, enabled) -> new AirconBlowerCompensation(enabled, record.tel), DSICarAirCondition::setAirconBlowerCompensation);
        page.recordToggle("setAirconBlowerCompensation", blower, "telephone", "Blower compensation during calls",
            ATTR_AIRCONBLOWERCOMPENSATION, climateOption(AirconMasterViewOptions::getAirconTelAirBlowerCompensation),
            AirconBlowerCompensation.class, AirconBlowerCompensation::isTel,
            (record, enabled) -> new AirconBlowerCompensation(record.sds, enabled), DSICarAirCondition::setAirconBlowerCompensation);
        steeringHeat(page, "heating", "Steering-wheel heating", AirconSteeringWheelHeaterViewOptions::getHeating,
            AirconSteeringWheelHeater::isHeating, (record, enabled) -> record.heating = enabled);
        steeringHeat(page, "auto", "Automatic steering-wheel heating", AirconSteeringWheelHeaterViewOptions::getAutoHeating,
            AirconSteeringWheelHeater::isAutoHeating, (record, enabled) -> record.autoHeating = enabled);
        steeringHeat(page, "coupled", "Link steering-wheel and seat heating", AirconSteeringWheelHeaterViewOptions::getAdjustViaSeatHeating,
            AirconSteeringWheelHeater::isAdjustViaSeatHeating, (record, enabled) -> record.adjustViaSeatHeating = enabled);
        pureAir(page, "setAirconPureAir", "Air purification", ATTR_AIRCONPUREAIR,
            AirconMasterViewOptions::getAirconPureAir, DSICarAirCondition::setAirconPureAir);
        pureAir(page, "setAirconPureAirExtended", "Extended air purification", ATTR_AIRCONPUREAIREXTENDED,
            AirconMasterViewOptions::getAirconPureAirExtended, DSICarAirCondition::setAirconPureAirExtended);
        return page;
    }

    private static void pureAir(DsiPreferencePage<DSICarAirCondition, DSICarAirConditionListener> page,
                                String setter, String label, int attribute, Function<AirconMasterViewOptions, CarViewOption> option,
                                BiConsumer<DSICarAirCondition, AirconPureAirSetup> request) {
        String descriptor = "(Lorg/dsi/ifc/caraircondition/AirconPureAirSetup;)V";
        page.recordToggle(setter, descriptor, "system", label, attribute, climateOption(option),
            AirconPureAirSetup.class, AirconPureAirSetup::isSystemOnOff,
            (record, enabled) -> new AirconPureAirSetup(enabled, record.ionisator, record.fragrance), request);
        page.recordToggle(setter, descriptor, "ioniser", label + " ioniser", attribute,
            climateOption(view -> view.configuration != null && view.configuration.isPureAirIonisator() ? option.apply(view) : null),
            AirconPureAirSetup.class, AirconPureAirSetup::isIonisator,
            (record, enabled) -> new AirconPureAirSetup(record.systemOnOff, enabled, record.fragrance), request);
        page.recordToggle(setter, descriptor, "fragrance", label + " fragrance", attribute,
            climateOption(view -> view.configuration != null && view.configuration.isPureAirFragrance() ? option.apply(view) : null),
            AirconPureAirSetup.class, AirconPureAirSetup::isFragrance,
            (record, enabled) -> new AirconPureAirSetup(record.systemOnOff, record.ionisator, enabled), request);
    }

    private static Function<DsiPreferencePage.Feedback, CarViewOption> climateOption(Function<AirconMasterViewOptions, CarViewOption> getter) {
        return capability(ATTR_AIRCONVIEWOPTIONSMASTER, AirconMasterViewOptions.class, getter);
    }

    private static void acMode(DsiPreferencePage<DSICarAirCondition, DSICarAirConditionListener> page, String field, String label,
                               Function<AirconMasterViewOptions, CarViewOption> option, Predicate<AirconAC> read,
                               BiConsumer<AirconAC, Boolean> edit) {
        page.recordToggle("setAirconACAll", "(Lorg/dsi/ifc/caraircondition/AirconAC;)V", field, label,
            ATTR_AIRCONACALL, climateOption(option), AirconAC.class, read, (record, enabled) -> {
                AirconAC copy = new AirconAC(record.ac, record.acEco, record.acMax, record.acMaxRear);
                edit.accept(copy, enabled);
                return copy;
            }, DSICarAirCondition::setAirconACAll);
    }

    private static void steeringHeat(DsiPreferencePage<DSICarAirCondition, DSICarAirConditionListener> page, String field, String label,
                                     Function<AirconSteeringWheelHeaterViewOptions, CarViewOption> option, Predicate<AirconSteeringWheelHeater> read,
                                     BiConsumer<AirconSteeringWheelHeater, Boolean> edit) {
        page.recordToggle("setAirconSteeringWheelHeater", "(Lorg/dsi/ifc/caraircondition/AirconSteeringWheelHeater;)V", field, label,
            ATTR_AIRCONSTEERINGWHEELHEATER, climateOption(view -> {
                AirconSteeringWheelHeaterViewOptions heater = view.getAirconSteeringWheelHeaterViewOptions();
                return heater == null ? null : option.apply(heater);
            }), AirconSteeringWheelHeater.class, read, (record, enabled) -> {
                AirconSteeringWheelHeater copy = new AirconSteeringWheelHeater(record.heating, record.currentState,
                    record.autoHeating, record.adjustViaSeatHeating, record.heatingStep);
                edit.accept(copy, enabled);
                return copy;
            }, DSICarAirCondition::setAirconSteeringWheelHeater);
    }

    static DsiPreferencePage<DSICarSeat, DSICarSeatListener> seats(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarSeat, DSICarSeatListener> page =
            new DsiPreferencePage<>(DSICarSeat.class, DSICarSeatListener.class, access, feedback -> new DSICarSeatListener() {
                @Override public void updateSeatViewOptions(SeatViewOptions value, int flag) { feedback.accept(ATTR_SEATVIEWOPTIONS, value, flag); }
                @Override public void updateSeatEasyEntryFrontLeft(boolean value, int flag) { feedback.accept(ATTR_SEATEASYENTRYFRONTLEFT, value, flag); }
                @Override public void updateSeatEasyEntryFrontRight(boolean value, int flag) { feedback.accept(ATTR_SEATEASYENTRYFRONTRIGHT, value, flag); }
                @Override public void updateSeatEasyEntryRearLeft(boolean value, int flag) { feedback.accept(ATTR_SEATEASYENTRYREARLEFT, value, flag); }
                @Override public void updateSeatEasyEntryRearRight(boolean value, int flag) { feedback.accept(ATTR_SEATEASYENTRYREARRIGHT, value, flag); }
                @Override public void updateSeatRadioKeyAutomatic(boolean value, int flag) { feedback.accept(ATTR_SEATRADIOKEYAUTOMATIC, value, flag); }
            }, ATTR_SEATVIEWOPTIONS);
        page.toggle("setSeatEasyEntryFrontLeft", "Front-left seat easy entry", ATTR_SEATEASYENTRYFRONTLEFT,
            capability(ATTR_SEATVIEWOPTIONS, SeatViewOptions.class, SeatViewOptions::getSeatEasyEntryFrontLeft), DSICarSeat::setSeatEasyEntryFrontLeft);
        page.toggle("setSeatEasyEntryFrontRight", "Front-right seat easy entry", ATTR_SEATEASYENTRYFRONTRIGHT,
            capability(ATTR_SEATVIEWOPTIONS, SeatViewOptions.class, SeatViewOptions::getSeatEasyEntryFrontRight), DSICarSeat::setSeatEasyEntryFrontRight);
        page.toggle("setSeatEasyEntryRearLeft", "Rear-left seat easy entry", ATTR_SEATEASYENTRYREARLEFT,
            capability(ATTR_SEATVIEWOPTIONS, SeatViewOptions.class, SeatViewOptions::getSeatEasyEntryRearLeft), DSICarSeat::setSeatEasyEntryRearLeft);
        page.toggle("setSeatEasyEntryRearRight", "Rear-right seat easy entry", ATTR_SEATEASYENTRYREARRIGHT,
            capability(ATTR_SEATVIEWOPTIONS, SeatViewOptions.class, SeatViewOptions::getSeatEasyEntryRearRight), DSICarSeat::setSeatEasyEntryRearRight);
        page.toggle("setSeatRadioKeyAutomatic", "Seat memory linked to vehicle key", ATTR_SEATRADIOKEYAUTOMATIC,
            capability(ATTR_SEATVIEWOPTIONS, SeatViewOptions.class, SeatViewOptions::getSeatRadioKeyAutomatic), DSICarSeat::setSeatRadioKeyAutomatic);
        return page;
    }

    static DsiPreferencePage<DSICarLight, DSICarLightListener> lights(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarLight, DSICarLightListener> page =
            new DsiPreferencePage<>(DSICarLight.class, DSICarLightListener.class, access, feedback -> new DSICarLightListener() {
                @Override public void updateExtLightViewOptions(ExtLightViewOptions value, int flag) { feedback.accept(ATTR_EXTLIGHTVIEWOPTIONS, value, flag); }
                @Override public void updateExtLightDaylight(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTDAYLIGHT, value, flag); }
                @Override public void updateExtLightTourist(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTTOURIST, value, flag); }
                @Override public void updateExtLightAdaptive(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTADAPTIVE, value, flag); }
                @Override public void updateExtLightHeadlightRange(int value, int flag) {
                    feedback.accept(ATTR_EXTLIGHTHEADLIGHTRANGE, value >= 0 && value <= 100
                        ? 6 - Math.round(value / HEADLAMP_STEP) : null, flag);
                }
                @Override public void updateExtLightSignatureLight(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTSIGNATURELIGHT, value, flag); }
                @Override public void updateExtLightSwitchOnSensitivity(int value, int flag) { feedback.accept(ATTR_EXTLIGHTSWITCHONSENSITIVITY, value, flag); }
                @Override public void updateExtLightAnimationRearLight(int value, int flag) { feedback.accept(ATTR_EXTLIGHTANIMATIONREARLIGHT, value, flag); }
                @Override public void updateExtLightAnimationTurnLight(int value, int flag) { feedback.accept(ATTR_EXTLIGHTANIMATIONTURNLIGHT, value, flag); }
                @Override public void updateExtLightMotorwayBlinking(MotorwayBlinkingSettings value, int flag) {
                    feedback.accept(ATTR_EXTLIGHTMOTORWAYBLINKING, value, flag);
                }
                @Override public void updateExtLightComingHome(TimeState value, int flag) { feedback.accept(ATTR_EXTLIGHTCOMINGHOME, value, flag); }
                @Override public void updateExtLightLeavingHome(TimeState value, int flag) { feedback.accept(ATTR_EXTLIGHTLEAVINGHOME, value, flag); }
                @Override public void updateIntLightViewOptions(IntLightViewOptions value, int flag) { feedback.accept(ATTR_INTLIGHTVIEWOPTIONS, value, flag); }
                @Override public void updateIntLightEnvironment(boolean value, int flag) { feedback.accept(ATTR_INTLIGHTENVIRONMENT, value, flag); }
                @Override public void updateIntLightSpeed(boolean value, int flag) { feedback.accept(ATTR_INTLIGHTSPEED, value, flag); }
                @Override public void updateIntLightTemperature(boolean value, int flag) { feedback.accept(ATTR_INTLIGHTTEMPERATURE, value, flag); }
                @Override public void updateIntLightDoorContact(boolean value, int flag) { feedback.accept(ATTR_INTLIGHTDOORCONTACT, value, flag); }
                @Override public void updateExtLightAutomaticLight(boolean rain, boolean speed, int flag) {
                    feedback.accept(ATTR_EXTLIGHTAUTOMATICLIGHT, new AutomaticLight(rain, speed), flag);
                }
                @Override public void updateExtLightHeadLightSystem(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTHEADLIGHTSYSTEM, value, flag); }
                @Override public void updateExtLightMaskedHighBeam(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTMASKEDHIGHBEAM, value, flag); }
                @Override public void updateExtLightLaserLight(boolean value, int flag) { feedback.accept(ATTR_EXTLIGHTLASERLIGHT, value, flag); }
                @Override public void updateExtLightLightGuidance(int value, int flag) { feedback.accept(ATTR_EXTLIGHTLIGHTGUIDANCE, value, flag); }
                @Override public void updateExtLightLightAssistance(int value, int flag) { feedback.accept(ATTR_EXTLIGHTLIGHTASSISTANCE, value, flag); }
                @Override public void updateIntLightReadingLightSwitchZoneLeft(int value, int flag) { feedback.accept(ATTR_INTLIGHTREADINGLIGHTSWITCHZONELEFT, value, flag); }
                @Override public void updateIntLightReadingLightSwitchZoneRight(int value, int flag) { feedback.accept(ATTR_INTLIGHTREADINGLIGHTSWITCHZONERIGHT, value, flag); }
                @Override public void updateIntLightState(int value, int flag) { feedback.accept(ATTR_INTLIGHTSTATE, value, flag); }
                @Override public void updateIntLightColour(int value, int flag) { feedback.accept(ATTR_INTLIGHTCOLOUR, value, flag); }
            }, ATTR_EXTLIGHTVIEWOPTIONS, ATTR_INTLIGHTVIEWOPTIONS);
        // The supplier UI reverses the seven positions before rounding them onto the DSI scale.
        page.choice("setExtLightHeadlightRange", "Headlamp levelling position", ATTR_EXTLIGHTHEADLIGHTRANGE,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getHeadlightRange),
            new String[]{"0", "1", "2", "3", "4", "5", "6"}, new int[]{0, 1, 2, 3, 4, 5, 6},
            (service, value) -> service.setExtLightHeadlightRange(Math.round((6 - value) * HEADLAMP_STEP)));
        page.toggle("setExtLightDayLight", "Daytime running lights", ATTR_EXTLIGHTDAYLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getDayLight), DSICarLight::setExtLightDayLight);
        page.toggle("setExtLightTourist", "Tourist headlight mode", ATTR_EXTLIGHTTOURIST,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getTouristLight), DSICarLight::setExtLightTourist);
        page.toggle("setExtLightAdaptive", "Adaptive cornering lights", ATTR_EXTLIGHTADAPTIVE,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getAdaptiveLightSystem), DSICarLight::setExtLightAdaptive);
        page.toggle("setExtLightSignatureLight", "Signature lighting", ATTR_EXTLIGHTSIGNATURELIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getSignatureLight), DSICarLight::setExtLightSignatureLight);
        page.choice("setExtLightSwitchOnSensitivity", "Automatic light sensitivity", ATTR_EXTLIGHTSWITCHONSENSITIVITY,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getSwitchOnSensitivity),
            new String[]{"Early", "Normal", "Late"},
            new int[]{SWITCHONSENSITIVITY_SENSITIVE, SWITCHONSENSITIVITY_NORMAL, SWITCHONSENSITIVITY_INSENSITIVE},
            DSICarLight::setExtLightSwitchOnSensitivity);
        page.choice("setExtLightAnimationRearLight", "Rear-light animation", ATTR_EXTLIGHTANIMATIONREARLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getAnimationRearLight),
            new String[]{"Off", "Linear", "Rotating", "Crossing"},
            new int[]{EXTLIGHTANIMATIONREARLIGHT_OFF, EXTLIGHTANIMATIONREARLIGHT_LINEAR, EXTLIGHTANIMATIONREARLIGHT_ROTATING, EXTLIGHTANIMATIONREARLIGHT_CROSSING},
            DSICarLight::setExtLightAnimationRearLight);
        page.choice("setExtLightAnimationTurnLight", "Turn-light animation", ATTR_EXTLIGHTANIMATIONTURNLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getAnimationTurnLight),
            new String[]{"Off", "Wiping", "Rapid", "Trailed"},
            new int[]{EXTLIGHTANIMATIONTURNLIGHT_OFF, EXTLIGHTANIMATIONTURNLIGHT_WIPING, EXTLIGHTANIMATIONTURNLIGHT_RAPID, EXTLIGHTANIMATIONTURNLIGHT_TRAILED},
            DSICarLight::setExtLightAnimationTurnLight);
        Function<DsiPreferencePage.Feedback, CarViewOption> motorway =
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getMotorwayBlinking);
        String motorwayDescriptor = "(Lorg/dsi/ifc/carlight/MotorwayBlinkingSettings;)V";
        page.recordToggle("setExtLightMotorwayBlinking", motorwayDescriptor, "enabled", "Motorway indicator repeat",
            ATTR_EXTLIGHTMOTORWAYBLINKING, motorway, MotorwayBlinkingSettings.class, MotorwayBlinkingSettings::isState,
            (record, enabled) -> new MotorwayBlinkingSettings(record.time, enabled), DSICarLight::setExtLightMotorwayBlinking);
        page.recordChoice("setExtLightMotorwayBlinking", motorwayDescriptor, "flashes", "Motorway indicator flashes",
            ATTR_EXTLIGHTMOTORWAYBLINKING, motorway, MotorwayBlinkingSettings.class, MotorwayBlinkingSettings::getTime,
            new String[]{"2 flashes", "3 flashes", "4 flashes", "5 flashes"},
            new int[]{MOTORWAYBLINKINGTIMES_2TIMES, MOTORWAYBLINKINGTIMES_3TIMES, MOTORWAYBLINKINGTIMES_4TIMES, MOTORWAYBLINKINGTIMES_5TIMES},
            (record, flashes) -> new MotorwayBlinkingSettings(flashes, record.state), DSICarLight::setExtLightMotorwayBlinking);
        String home = "(Lorg/dsi/ifc/carlight/TimeState;)V";
        page.recordToggle("setExtLightComingHome", home, "enabled", "Coming-home lights", ATTR_EXTLIGHTCOMINGHOME,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getComingHome), TimeState.class, TimeState::isState,
            (record, enabled) -> new TimeState(record.time, enabled, record.ambiance), DSICarLight::setExtLightComingHome);
        page.recordToggle("setExtLightLeavingHome", home, "enabled", "Leaving-home lights", ATTR_EXTLIGHTLEAVINGHOME,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getLeavingHome), TimeState.class, TimeState::isState,
            (record, enabled) -> new TimeState(record.time, enabled, record.ambiance), DSICarLight::setExtLightLeavingHome);
        page.toggle("setIntLightEnvironment", "Interior lighting follows ambient conditions", ATTR_INTLIGHTENVIRONMENT,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightEnvironment), DSICarLight::setIntLightEnvironment);
        page.toggle("setIntLightSpeed", "Speed-dependent interior lighting", ATTR_INTLIGHTSPEED,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightSpeed), DSICarLight::setIntLightSpeed);
        page.toggle("setIntLightTemperature", "Temperature-dependent interior lighting", ATTR_INTLIGHTTEMPERATURE,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightTemperature), DSICarLight::setIntLightTemperature);
        page.toggle("setIntLightDoorContact", "Interior lights on door opening", ATTR_INTLIGHTDOORCONTACT,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightDoorContact), DSICarLight::setIntLightDoorContact);
        page.recordToggle("setExtLightAutomaticLight", "(ZZ)V", "rain", "Automatic headlights in rain", ATTR_EXTLIGHTAUTOMATICLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, view ->
                view.extLightConfig != null && view.extLightConfig.rainDependency ? view.automaticLight : null),
            AutomaticLight.class, value -> value.rain, (value, enabled) -> new AutomaticLight(enabled, value.speed), AutomaticLight::send);
        page.recordToggle("setExtLightAutomaticLight", "(ZZ)V", "speed", "Speed-dependent automatic headlights", ATTR_EXTLIGHTAUTOMATICLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, view ->
                view.extLightConfig != null && view.extLightConfig.speedDependency ? view.automaticLight : null),
            AutomaticLight.class, value -> value.speed, (value, enabled) -> new AutomaticLight(value.rain, enabled), AutomaticLight::send);
        page.toggle("setExtLightHeadLightSystem", "Automatic headlight system", ATTR_EXTLIGHTHEADLIGHTSYSTEM,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, view -> view.headlightSystem), DSICarLight::setExtLightHeadLightSystem);
        page.toggle("setExtLightMaskedHighBeam", "Adaptive high-beam masking", ATTR_EXTLIGHTMASKEDHIGHBEAM,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getMaskedHighBeam), DSICarLight::setExtLightMaskedHighBeam);
        page.toggle("setExtLightLaserLight", "Laser-light preference", ATTR_EXTLIGHTLASERLIGHT,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getLaserLight), DSICarLight::setExtLightLaserLight);
        page.choice("setExtLightLightGuidance", "Headlight guidance projections", ATTR_EXTLIGHTLIGHTGUIDANCE,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getLightGuidance),
            new String[]{"Off", "On"}, new int[]{EXTLIGHTLIGHTGUIDANCE_OFF, EXTLIGHTLIGHTGUIDANCE_ON}, DSICarLight::setExtLightLightGuidance);
        page.choice("setExtLightLightAssistance", "Headlight assistance projections", ATTR_EXTLIGHTLIGHTASSISTANCE,
            capability(ATTR_EXTLIGHTVIEWOPTIONS, ExtLightViewOptions.class, ExtLightViewOptions::getLightAssistance),
            new String[]{"Off", "On"}, new int[]{EXTLIGHTLIGHTASSISTANCE_OFF, EXTLIGHTLIGHTASSISTANCE_ON}, DSICarLight::setExtLightLightAssistance);
        Function<DsiPreferencePage.Feedback, CarViewOption> reading =
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightReadingLightSwitch);
        page.choice("setIntLightReadingLightSwitchZoneLeft", "Left reading light", ATTR_INTLIGHTREADINGLIGHTSWITCHZONELEFT,
            reading, new String[]{"Off", "On"}, new int[]{READINGLIGHTSWITCH_OFF, READINGLIGHTSWITCH_ON}, DSICarLight::setIntLightReadingLightSwitchZoneLeft);
        page.choice("setIntLightReadingLightSwitchZoneRight", "Right reading light", ATTR_INTLIGHTREADINGLIGHTSWITCHZONERIGHT,
            reading, new String[]{"Off", "On"}, new int[]{READINGLIGHTSWITCH_OFF, READINGLIGHTSWITCH_ON}, DSICarLight::setIntLightReadingLightSwitchZoneRight);
        page.choice("setIntLightState", "Interior ambient lighting state", ATTR_INTLIGHTSTATE,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightState),
            new String[]{"Off", "Normal", "Auto", "Privacy", "Off with functional ambience", "On with functional ambience"},
            new int[]{LIGHTSTATE_OFF, LIGHTSTATE_NORMAL, LIGHTSTATE_AUTO, LIGHTSTATE_PRIVACY,
                LIGHTSTATE_OFF_AND_FUNCTIONALAMBIANCELIGHTING, LIGHTSTATE_ON_AND_FUNCTIONALAMBIANCELIGHTING},
            DSICarLight::setIntLightState, DsiPreferencePages::interiorLightStateOffered);
        page.choice("setIntLightColour", "Interior preset colour", ATTR_INTLIGHTCOLOUR,
            capability(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class, IntLightViewOptions::getIntLightColour),
            new String[]{"Warm white", "Cool white", "Red and white", "Orange", "Blue", "Cyan"},
            new int[]{COLOUR_WARMWHITE, COLOUR_COLDWHITE, COLOUR_REDWHITE, COLOUR_ORANGE, COLOUR_BLUE, COLOUR_CYAN},
            DSICarLight::setIntLightColour, DsiPreferencePages::interiorColourOffered);
        return page;
    }

    private static IntLightConfig interiorLightConfig(DsiPreferencePage.Feedback feedback) {
        IntLightViewOptions view = feedback.get(ATTR_INTLIGHTVIEWOPTIONS, IntLightViewOptions.class);
        return view == null ? null : view.getIntLightConfig();
    }

    private static boolean interiorLightStateOffered(DsiPreferencePage.Feedback feedback, int state) {
        IntLightConfig config = interiorLightConfig(feedback);
        switch (state) {
            case LIGHTSTATE_OFF:
            case LIGHTSTATE_NORMAL: return true;
            case LIGHTSTATE_AUTO: return config != null && config.ambienceStateAutoAvailable;
            case LIGHTSTATE_PRIVACY: return config != null && config.ambienceStatePrivacyAvailable;
            case LIGHTSTATE_OFF_AND_FUNCTIONALAMBIANCELIGHTING:
            case LIGHTSTATE_ON_AND_FUNCTIONALAMBIANCELIGHTING: return config != null && config.functionalAmbianceAvailable;
            default: return false;
        }
    }

    private static boolean interiorColourOffered(DsiPreferencePage.Feedback feedback, int colour) {
        IntLightConfig config = interiorLightConfig(feedback);
        if (config == null || config.setupColors == null) return false;
        IntLightSetupColors colours = config.setupColors;
        switch (colour) {
            case COLOUR_WARMWHITE: return colours.warmWhite;
            case COLOUR_COLDWHITE: return colours.coldWhite;
            case COLOUR_REDWHITE: return colours.redWhite;
            case COLOUR_ORANGE: return colours.orange;
            case COLOUR_BLUE: return colours.blue;
            case COLOUR_CYAN: return colours.cyan;
            default: return false;
        }
    }

    private static final class AutomaticLight {
        final boolean rain, speed;

        AutomaticLight(boolean rain, boolean speed) { this.rain = rain; this.speed = speed; }

        static void send(DSICarLight service, AutomaticLight value) { service.setExtLightAutomaticLight(value.rain, value.speed); }
    }

    static DsiPreferencePage<DSICarHybrid, DSICarHybridListener> charging(Supplier<DSIProxy> access) {
        return charging(access, DsiChargingTimerActivation::api);
    }

    static DsiPreferencePage<DSICarHybrid, DSICarHybridListener> charging(
            Supplier<DSIProxy> access, Supplier<EtrakTimerAPI> timerApi) {
        DsiChargingTimerActivation activation = new DsiChargingTimerActivation(timerApi);
        DsiPreferencePage<DSICarHybrid, DSICarHybridListener> page =
            new DsiPreferencePage<>(DSICarHybrid.class, DSICarHybridListener.class, access, feedback -> new DSICarHybridListener() {
                @Override public void updateBatteryControlViewOptions(BatteryControlViewOptions value, int flag) {
                    feedback.accept(ATTR_BATTERYCONTROLVIEWOPTIONS, value, flag);
                }

                @Override public void updateBatteryControlChargeModeSelection(int value, int flag) {
                    feedback.accept(ATTR_BATTERYCONTROLCHARGEMODESELECTION, value, flag);
                }

                @Override public void updateBatteryControlTimerState(BatteryControlTimerState value, int flag) {
                    activation.update(feedback, value, flag);
                }
                @Override public void updateHybridViewOptions(HybridViewOptions value, int flag) {
                    feedback.accept(ATTR_HYBRIDVIEWOPTIONS, value, flag);
                }
                @Override public void updateHybridActivePedal(boolean value, int flag) {
                    feedback.accept(ATTR_HYBRIDACTIVEPEDAL, value, flag);
                }
            }, ATTR_BATTERYCONTROLVIEWOPTIONS, ATTR_HYBRIDVIEWOPTIONS);
        // The supplier charging UI requests the timer-based and immediate modes.
        page.choice("setBatteryControlChargeModeSelection", "Charging schedule", ATTR_BATTERYCONTROLCHARGEMODESELECTION,
            capability(ATTR_BATTERYCONTROLVIEWOPTIONS, BatteryControlViewOptions.class, BatteryControlViewOptions::getChargeModeSelection),
            new String[]{"Timer-based charging", "Charge immediately"},
            new int[]{BATTERYCONTROLCHARGEMODESELECTION_TIMER_BASED, BATTERYCONTROLCHARGEMODESELECTION_IMMEDIATELY},
            DSICarHybrid::setBatteryControlChargeModeSelection);
        page.toggle("setHybridActivePedal", "Hybrid active accelerator-pedal feedback", ATTR_HYBRIDACTIVEPEDAL,
            capability(ATTR_HYBRIDVIEWOPTIONS, HybridViewOptions.class, HybridViewOptions::getHybridActivePedal),
            DSICarHybrid::setHybridActivePedal);
        activation.addTo(page);
        return page;
    }

    static DsiPreferencePage<DSICarKombi, DSICarKombiListener> tripComputer(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarKombi, DSICarKombiListener> page =
            new DsiPreferencePage<>(DSICarKombi.class, DSICarKombiListener.class, access, feedback -> new DSICarKombiListener() {
                @Override public void updateBCViewOptions(BCViewOptions value, int flag) {
                    feedback.accept(ATTR_BCVIEWOPTIONS, value, flag);
                }

                @Override public void updateBCMenue1Config(BCMenueConfiguration value, int flag) {
                    feedback.accept(ATTR_BCMENUE1CONFIG, value == null ? null : copyMenu(value), flag);
                }
                @Override public void updateBCGearRecommendation(boolean value, int flag) { feedback.accept(ATTR_BCGEARRECOMMENDATION, value, flag); }
                @Override public void updateBCStopwatch(boolean value, int flag) { feedback.accept(ATTR_BCSTOPWATCH, value, flag); }
                @Override public void updateBCVZADisplay(boolean value, int flag) { feedback.accept(ATTR_BCVZADISPLAY, value, flag); }
                @Override public void updateBCSpeedWarning(BCSpeedWarningSettings value, int flag) { feedback.accept(ATTR_BCSPEEDWARNING, value, flag); }
            }, ATTR_BCVIEWOPTIONS);
        page.toggle("setBCGearRecommendation", "Gear recommendation display", ATTR_BCGEARRECOMMENDATION,
            capability(ATTR_BCVIEWOPTIONS, BCViewOptions.class, BCViewOptions::getGearRecommendation), DSICarKombi::setBCGearRecommendation);
        page.toggle("setBCStopwatch", "Trip-computer stopwatch display", ATTR_BCSTOPWATCH,
            capability(ATTR_BCVIEWOPTIONS, BCViewOptions.class, BCViewOptions::getStopwatch), DSICarKombi::setBCStopwatch);
        page.toggle("setBCVZADisplay", "Road-sign display", ATTR_BCVZADISPLAY,
            capability(ATTR_BCVIEWOPTIONS, BCViewOptions.class, BCViewOptions::getVZADisplay), DSICarKombi::setBCVZADisplay);
        Function<DsiPreferencePage.Feedback, CarViewOption> snowTireWarning =
            capability(ATTR_BCVIEWOPTIONS, BCViewOptions.class, BCViewOptions::getSpeedWarning);
        String snowTireDescriptor = "(Lorg/dsi/ifc/carkombi/BCSpeedWarningSettings;)V";
        page.recordToggle("setBCSpeedWarning", snowTireDescriptor, "enabled", "Winter tire speed warning",
            ATTR_BCSPEEDWARNING, feedback -> {
                BCSpeedWarningSettings settings = feedback.get(ATTR_BCSPEEDWARNING, BCSpeedWarningSettings.class);
                return settings != null && validSnowTireSpeed(settings) ? snowTireWarning.apply(feedback) : null;
            }, BCSpeedWarningSettings.class, BCSpeedWarningSettings::isState,
            (settings, enabled) -> new BCSpeedWarningSettings(enabled, settings.speedValue, settings.speedUnit),
            DSICarKombi::setBCSpeedWarning);
        snowTireLimit(page, snowTireDescriptor, snowTireWarning, SPEEDUNIT_KMPH, 30, 240, 10, "km/h");
        snowTireLimit(page, snowTireDescriptor, snowTireWarning, SPEEDUNIT_MPH, 20, 150, 5, "mph");
        Function<DsiPreferencePage.Feedback, CarViewOption> menu =
            capability(ATTR_BCVIEWOPTIONS, BCViewOptions.class, BCViewOptions::getMenue1Config);
        tripToggle(page, "currentConsumption", "Current consumption", menu, BCMenueConfiguration::isCurrentConsumption,
            (config, enabled) -> config.currentConsumption = enabled);
        tripToggle(page, "averageConsumption", "Average consumption", menu, BCMenueConfiguration::isAverageConsumption,
            (config, enabled) -> config.averageConsumption = enabled);
        tripToggle(page, "averageSpeed", "Average speed", menu, BCMenueConfiguration::isAverageSpeed,
            (config, enabled) -> config.averageSpeed = enabled);
        tripToggle(page, "drivingTime", "Driving time", menu, BCMenueConfiguration::isDrivingTime,
            (config, enabled) -> config.drivingTime = enabled);
        tripToggle(page, "drivenDistance", "Trip distance", menu, BCMenueConfiguration::isDrivenDistance,
            (config, enabled) -> config.drivenDistance = enabled);
        tripToggle(page, "refuelVolume", "Refuelling amount", menu, BCMenueConfiguration::isRefuelVolume,
            (config, enabled) -> config.refuelVolume = enabled);
        tripToggle(page, "coolantTemp", "Coolant temperature", menu, BCMenueConfiguration::isCoolantTemp,
            (config, enabled) -> config.coolantTemp = enabled);
        return page;
    }

    private static boolean validSnowTireSpeed(BCSpeedWarningSettings settings) {
        return (settings.speedUnit == SPEEDUNIT_KMPH && settings.speedValue >= 30 && settings.speedValue <= 240)
            || (settings.speedUnit == SPEEDUNIT_MPH && settings.speedValue >= 20 && settings.speedValue <= 150);
    }

    private static void snowTireLimit(DsiPreferencePage<DSICarKombi, DSICarKombiListener> page, String descriptor,
                                     Function<DsiPreferencePage.Feedback, CarViewOption> capability,
                                     int unit, int min, int max, int step, String suffix) {
        int[] values = IntStream.rangeClosed(0, (max - min) / step).map(index -> min + step * index).toArray();
        String[] labels = IntStream.of(values).mapToObj(value -> value + " " + suffix).toArray(String[]::new);
        page.recordChoice("setBCSpeedWarning", descriptor, unit == SPEEDUNIT_KMPH ? "kilometres" : "miles",
            "Winter tire warning speed (" + suffix + ")", ATTR_BCSPEEDWARNING, capability,
            BCSpeedWarningSettings.class, BCSpeedWarningSettings::getSpeedValue, labels, values,
            (settings, speed) -> new BCSpeedWarningSettings(settings.state, speed, settings.speedUnit),
            DSICarKombi::setBCSpeedWarning, (settings, speed) -> settings.speedUnit == unit);
    }

    private static void tripToggle(DsiPreferencePage<DSICarKombi, DSICarKombiListener> page, String field, String label,
                                   Function<DsiPreferencePage.Feedback, CarViewOption> capability,
                                   Predicate<BCMenueConfiguration> read, BiConsumer<BCMenueConfiguration, Boolean> edit) {
        page.recordToggle("setBCMenueConfig", "(Lorg/dsi/ifc/carkombi/BCMenueConfiguration;I)V", field, label,
            ATTR_BCMENUE1CONFIG, capability, BCMenueConfiguration.class, read, (config, enabled) -> {
                BCMenueConfiguration draft = copyMenu(config);
                edit.accept(draft, enabled);
                return draft;
            }, (service, config) -> service.setBCMenueConfig(config, 0));
    }

    private static BCMenueConfiguration copyMenu(BCMenueConfiguration config) {
        return new BCMenueConfiguration(config.cruisingRange, config.averageConsumption, config.currentConsumption,
            config.averageSpeed, config.drivingTime, config.drivenDistance, config.menueDisplay, config.refuelVolume,
            config.speedWarningFIS, config.coolantTemp, config.secondarySpeed, config.resetTime,
            config.comfortPowerConsumption, config.zeroEmissionTime, config.zeroEmissionDistance);
    }

    static DsiPreferencePage<DSICarTimeUnitsLanguage, DSICarTimeUnitsLanguageListener> units(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarTimeUnitsLanguage, DSICarTimeUnitsLanguageListener> page =
            new DsiPreferencePage<>(DSICarTimeUnitsLanguage.class, DSICarTimeUnitsLanguageListener.class, access,
                feedback -> new DSICarTimeUnitsLanguageListener() {
                    @Override public void updateUnitmasterViewOptions(UnitmasterViewOptions value, int flag) { feedback.accept(ATTR_UNITMASTERVIEWOPTIONS, value, flag); }
                    @Override public void updateClockViewOptions(ClockViewOptions value, int flag) { feedback.accept(ATTR_CLOCKVIEWOPTIONS, value, flag); }
                    @Override public void updateClockTimeSourcesAvailable(ClockSources value, int flag) { feedback.accept(ATTR_CLOCKTIMESOURCESAVAILABLE, value, flag); }
                    @Override public void updateClockSource(int value, int flag) { feedback.accept(ATTR_CLOCKSOURCE, value, flag); }
                    @Override public void updateClockTime(ClockTime value, int flag) { feedback.accept(ATTR_CLOCKTIME, value, flag); }
                    @Override public void updateClockDate(ClockDate value, int flag) { feedback.accept(ATTR_CLOCKDATE, decodeDate(value), flag); }
                    @Override public void updateClockTimeZoneOffset(float value, int flag) {
                        int minutes = Math.round(value * 60.0f);
                        feedback.accept(ATTR_CLOCKTIMEZONEOFFSET, Float.isFinite(value) && TimeZoneMapper.getIndex(minutes).isPresent() ? minutes : null, flag);
                    }
                    @Override public void updateClockDayLightSaving(boolean value, int flag) { feedback.accept(ATTR_CLOCKDAYLIGHTSAVING, value, flag); }
                    @Override public void updateSkin(int value, int flag) { feedback.accept(ATTR_SKIN, value, flag); }
                    @Override public void updateClockFormat(int value, int flag) { feedback.accept(ATTR_CLOCKFORMAT, value, flag); }
                    @Override public void updateDateFormat(int value, int flag) { feedback.accept(ATTR_DATEFORMAT, value, flag); }
                    @Override public void updateTemperatureUnit(int value, int flag) { feedback.accept(ATTR_TEMPERATUREUNIT, value, flag); }
                    @Override public void updateDistanceUnit(int value, int flag) { feedback.accept(ATTR_DISTANCEUNIT, value, flag); }
                    @Override public void updateSpeedUnit(int value, int flag) { feedback.accept(ATTR_SPEEDUNIT, value, flag); }
                    @Override public void updatePressureUnit(int value, int flag) { feedback.accept(ATTR_PRESSUREUNIT, value, flag); }
                    @Override public void updateWeightUnit(int value, int flag) { feedback.accept(ATTR_WEIGHTUNIT, value, flag); }
                    @Override public void updateVolumeUnit(int value, int flag) { feedback.accept(ATTR_VOLUMEUNIT, value, flag); }
                    @Override public void updateConsumptionPetrolUnit(int value, int flag) { feedback.accept(ATTR_CONSUMPTIONPETROLUNIT, value, flag); }
                    @Override public void updateConsumptionGasUnit(int value, int flag) { feedback.accept(ATTR_CONSUMPTIONGASUNIT, value, flag); }
                    @Override public void updateConsumptionElectricUnit(int value, int flag) { feedback.accept(ATTR_CONSUMPTIONELECTRICUNIT, value, flag); }
                }, ATTR_UNITMASTERVIEWOPTIONS, ATTR_CLOCKVIEWOPTIONS, ATTR_CLOCKTIMESOURCESAVAILABLE);
        page.choice("setClockFormat", "Clock format", ATTR_CLOCKFORMAT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getClockFormat),
            new String[]{"24-hour", "12-hour"}, new int[]{CLOCKFORMAT_24H, CLOCKFORMAT_12AMPM},
            DSICarTimeUnitsLanguage::setClockFormat);
        page.choice("setDateFormat", "Date format", ATTR_DATEFORMAT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getDateFormat),
            new String[]{"Day–month–year", "Month–day–year", "Year–month–day"}, new int[]{DATEFORMAT_DAY_MONTH_YEAR, DATEFORMAT_MONTH_DAY_YEAR, DATEFORMAT_YEAR_MONTH_DAY},
            DSICarTimeUnitsLanguage::setDateFormat);
        page.choice("setTemperatureUnit", "Temperature unit", ATTR_TEMPERATUREUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getTemperatureUnit),
            new String[]{"°C", "°F"}, new int[]{TEMPERATUREUNIT_C, TEMPERATUREUNIT_F},
            DSICarTimeUnitsLanguage::setTemperatureUnit);
        page.choice("setDistanceUnit", "Distance unit", ATTR_DISTANCEUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getDistanceUnit),
            new String[]{"Kilometres", "Miles"}, new int[]{DISTANCEUNIT_KM, DISTANCEUNIT_MI},
            DSICarTimeUnitsLanguage::setDistanceUnit);
        page.choice("setSpeedUnit", "Speed unit", ATTR_SPEEDUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getSpeedUnit),
            new String[]{"km/h", "mph"}, new int[]{SPEEDUNIT_KMPH, SPEEDUNIT_MPH},
            DSICarTimeUnitsLanguage::setSpeedUnit);
        page.choice("setPressureUnit", "Pressure unit", ATTR_PRESSUREUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getPressureUnit),
            new String[]{"bar", "psi", "kPa"}, new int[]{PRESSUREUNIT_BAR, PRESSUREUNIT_PSI, PRESSUREUNIT_KPA},
            DSICarTimeUnitsLanguage::setPressureUnit);
        page.choice("setWeightUnit", "Weight unit", ATTR_WEIGHTUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getWeightUnit),
            new String[]{"Kilograms", "Pounds"}, new int[]{WEIGHTUNIT_KG, WEIGHTUNIT_LBS},
            DSICarTimeUnitsLanguage::setWeightUnit);
        page.choice("setVolumeUnit", "Volume display unit", ATTR_VOLUMEUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getVolumeUnit),
            new String[]{"Litres", "Imperial gallons", "US gallons", "Cubic metres", "Cubic yards", "Kilograms", "Pounds"},
            new int[]{VOLUMEUNIT_LITER, VOLUMEUNIT_GALLON_UK, VOLUMEUNIT_GALLON_US, VOLUMEUNIT_M3, VOLUMEUNIT_YARD3, VOLUMEUNIT_KG, VOLUMEUNIT_POUNDS},
            DSICarTimeUnitsLanguage::setVolumeUnit, DsiPreferencePages::volumeUnitOffered);
        page.choice("setConsumptionPetrolUnit", "Fuel consumption unit", ATTR_CONSUMPTIONPETROLUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getConsumptionPetrolUnit),
            new String[]{"L/100 km", "km/L", "mpg (UK)", "mpg (US)"},
            new int[]{CONSUMPTIONUNIT_LP100KM, CONSUMPTIONUNIT_KMPL, CONSUMPTIONUNIT_MPG_UK, CONSUMPTIONUNIT_MPG_US},
            DSICarTimeUnitsLanguage::setConsumptionPetrolUnit);
        page.choice("setConsumptionGasUnit", "Gas consumption unit", ATTR_CONSUMPTIONGASUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getConsumptionGasUnit),
            new String[]{"kg/100 km", "km/kg", "mi/kg", "m³/100 km", "km/m³", "mi/m³"},
            new int[]{CONSUMPTIONUNIT_KGP100KM, CONSUMPTIONUNIT_KMPKG, CONSUMPTIONUNIT_MPKG,
                CONSUMPTIONUNIT_M3P100KM, CONSUMPTIONUNIT_KMPM3, CONSUMPTIONUNIT_MPM3},
            DSICarTimeUnitsLanguage::setConsumptionGasUnit, DsiPreferencePages::gasUnitOffered);
        page.choice("setConsumptionElectricUnit", "Electric consumption unit", ATTR_CONSUMPTIONELECTRICUNIT,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getConsumptionElectricUnit),
            new String[]{"kWh/100 km", "km/kWh", "kWh/mi", "mi/kWh", "MPGe (US)"},
            new int[]{CONSUMPTIONUNIT_KWHP100KM, CONSUMPTIONUNIT_KMPKWH, CONSUMPTIONUNIT_KWHPM, CONSUMPTIONUNIT_MPKWH, CONSUMPTIONUNIT_MPGUSE},
            DSICarTimeUnitsLanguage::setConsumptionElectricUnit, DsiPreferencePages::electricUnitOffered);
        page.toggle("setClockDayLightSaving", "Daylight saving time", ATTR_CLOCKDAYLIGHTSAVING,
            capability(ATTR_CLOCKVIEWOPTIONS, ClockViewOptions.class, ClockViewOptions::getDayLightSaving),
            DSICarTimeUnitsLanguage::setClockDayLightSaving);
        page.choice("setClockSource", "Clock source", ATTR_CLOCKSOURCE,
            capability(ATTR_CLOCKVIEWOPTIONS, ClockViewOptions.class, ClockViewOptions::getClockSource),
            new String[]{"Quartz", "DCF77 radio time", "GPS"}, new int[]{CLOCKSOURCE_QUARTZ, CLOCKSOURCE_DCF77, CLOCKSOURCE_GPS},
            DSICarTimeUnitsLanguage::setClockSource, DsiPreferencePages::clockSourceOffered);
        clockPart(page, true);
        clockPart(page, false);
        // DsiTimeDateApiHandler advertises 2000–2254 and sends years relative to 2000.
        datePart(page, "year", "Calendar year", 2000, 2254, LocalDate::getYear,
            (date, value) -> LocalDate.of(value, date.getMonthValue(), date.getDayOfMonth()),
            (date, value) -> date.getMonth() != Month.FEBRUARY || date.getDayOfMonth() != 29 || Year.isLeap(value));
        datePart(page, "month", "Calendar month", 1, 12, LocalDate::getMonthValue,
            (date, value) -> LocalDate.of(date.getYear(), value, date.getDayOfMonth()),
            (date, value) -> date.getDayOfMonth() <= Month.of(value).length(date.isLeapYear()));
        datePart(page, "day", "Calendar day", 1, 31, LocalDate::getDayOfMonth,
            (date, value) -> LocalDate.of(date.getYear(), date.getMonthValue(), value), (date, value) -> value <= date.lengthOfMonth());
        timeZone(page);
        page.choice("setSkin", "Instrument display skin", ATTR_SKIN,
            capability(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class, UnitmasterViewOptions::getSkin),
            new String[]{"Skin 1", "Skin 2", "Skin 3", "Skin 4", "Skin 5", "Skin 6", "Skin 7", "Skin 8"},
            new int[]{SKIN_SKIN1, SKIN_SKIN2, SKIN_SKIN3, SKIN_SKIN4, SKIN_SKIN5, SKIN_SKIN6, SKIN_SKIN7, SKIN_SKIN8},
            DSICarTimeUnitsLanguage::setSkin, DsiPreferencePages::skinOffered);
        return page;
    }

    private static boolean volumeUnitOffered(DsiPreferencePage.Feedback feedback, int choice) {
        Integer observed = feedback.number(ATTR_VOLUMEUNIT);
        if (observed == null) return false;
        switch (observed) {
            case VOLUMEUNIT_LITER:
            case VOLUMEUNIT_GALLON_UK:
            case VOLUMEUNIT_GALLON_US: return choice == VOLUMEUNIT_LITER || choice == VOLUMEUNIT_GALLON_UK || choice == VOLUMEUNIT_GALLON_US;
            case VOLUMEUNIT_M3:
            case VOLUMEUNIT_YARD3: return choice == VOLUMEUNIT_M3 || choice == VOLUMEUNIT_YARD3;
            case VOLUMEUNIT_KG:
            case VOLUMEUNIT_POUNDS: return choice == VOLUMEUNIT_KG || choice == VOLUMEUNIT_POUNDS;
            default: return false;
        }
    }

    private static void timeZone(DsiPreferencePage<DSICarTimeUnitsLanguage, DSICarTimeUnitsLanguageListener> page) {
        List<Integer> offsets = new ArrayList<>();
        for (int index = 0; ; index++) {
            OptionalInt offset = TimeZoneMapper.getOffsetInMinutes(index);
            if (!offset.isPresent()) break;
            offsets.add(offset.getAsInt());
        }
        int[] values = offsets.stream().mapToInt(Integer::intValue).toArray();
        String[] labels = offsets.stream().map(minutes -> minutes == 0 ? "UTC" : "UTC" + ZoneOffset.ofTotalSeconds(minutes * 60).getId())
            .toArray(String[]::new);
        page.recordChoice("setClockTimeZoneOffset", "(F)V", "offset", "Clock time zone", ATTR_CLOCKTIMEZONEOFFSET,
            capability(ATTR_CLOCKVIEWOPTIONS, ClockViewOptions.class, ClockViewOptions::getTimeZone), Integer.class, value -> value,
            labels, values, (current, value) -> value, (service, minutes) -> service.setClockTimeZoneOffset(minutes / 60.0f));
    }

    private static LocalDate decodeDate(ClockDate value) {
        if (value == null || value.year < 0 || value.year > 254) return null;
        try { return LocalDate.of(2000 + value.year, value.month, value.day); }
        catch (DateTimeException invalid) { return null; }
    }

    private static void datePart(DsiPreferencePage<DSICarTimeUnitsLanguage, DSICarTimeUnitsLanguageListener> page,
                                 String field, String label, int first, int last, Function<LocalDate, Integer> read,
                                 BiFunction<LocalDate, Integer, LocalDate> edit, BiPredicate<LocalDate, Integer> valid) {
        int[] values = new int[last - first + 1];
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = first + i;
            labels[i] = Integer.toString(values[i]);
        }
        page.recordChoice("setClockDate", "(Lorg/dsi/ifc/cartimeunitslanguage/ClockDate;)V", field, label, ATTR_CLOCKDATE,
            feedback -> {
                ClockViewOptions options = feedback.get(ATTR_CLOCKVIEWOPTIONS, ClockViewOptions.class);
                Integer source = feedback.number(ATTR_CLOCKSOURCE);
                return options != null && source != null && source == CLOCKSOURCE_QUARTZ ? options.date : null;
            }, LocalDate.class, read, labels, values, edit, (service, date) -> service.setClockDate(new ClockDate(
                (short)(date.getYear() - 2000), (byte)date.getMonthValue(), (byte)date.getDayOfMonth())), valid);
    }

    private static void clockPart(DsiPreferencePage<DSICarTimeUnitsLanguage, DSICarTimeUnitsLanguageListener> page, boolean hour) {
        int size = hour ? 24 : 60;
        String[] labels = new String[size];
        int[] values = new int[size];
        for (int i = 0; i < size; i++) {
            labels[i] = String.format(Locale.ROOT, "%02d", i);
            values[i] = i;
        }
        page.recordChoice("setClockTime", "(BBB)V", hour ? "hour" : "minute", hour ? "Clock hour" : "Clock minute", ATTR_CLOCKTIME,
            feedback -> {
                ClockViewOptions options = feedback.get(ATTR_CLOCKVIEWOPTIONS, ClockViewOptions.class);
                ClockTime time = feedback.get(ATTR_CLOCKTIME, ClockTime.class);
                Integer source = feedback.number(ATTR_CLOCKSOURCE);
                if (options == null || source == null || source != CLOCKSOURCE_QUARTZ || time == null
                    || time.hours < 0 || time.hours > 23 || time.minutes < 0 || time.minutes > 59 || time.seconds < 0 || time.seconds > 59) return null;
                return options.time;
            }, ClockTime.class, time -> (int)(hour ? time.hours : time.minutes), labels, values,
            (time, value) -> new ClockTime(hour ? value.byteValue() : time.hours, hour ? time.minutes : value.byteValue(),
                time.seconds, time.timeZone, time.summerTime),
            (service, time) -> service.setClockTime(time.hours, time.minutes, time.seconds));
    }

    private static UnitmasterSupportedConsumptionUnits consumptionOptions(DsiPreferencePage.Feedback feedback) {
        UnitmasterViewOptions options = feedback.get(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class);
        return options == null || options.umConfiguration == null ? null : options.umConfiguration.supportedConsumptionUnits;
    }

    private static boolean electricUnitOffered(DsiPreferencePage.Feedback feedback, int choice) {
        UnitmasterSupportedConsumptionUnits options = consumptionOptions(feedback);
        if (choice == CONSUMPTIONUNIT_KWHPM) return options != null && options.kWhPerMiles;
        if (choice == CONSUMPTIONUNIT_MPGUSE) return options != null && options.mpgeUS;
        return true;
    }

    private static boolean gasUnitOffered(DsiPreferencePage.Feedback feedback, int choice) {
        Integer current = feedback.number(ATTR_CONSUMPTIONGASUNIT);
        if (current == null) return false;
        UnitmasterSupportedConsumptionUnits options = consumptionOptions(feedback);
        switch (current) {
            case CONSUMPTIONUNIT_KGP100KM:
            case CONSUMPTIONUNIT_KMPKG:
            case CONSUMPTIONUNIT_MPKG:
                return choice == CONSUMPTIONUNIT_KGP100KM || choice == CONSUMPTIONUNIT_KMPKG
                    || choice == CONSUMPTIONUNIT_MPKG && options != null && options.milesPerKg;
            case CONSUMPTIONUNIT_M3P100KM:
            case CONSUMPTIONUNIT_KMPM3:
            case CONSUMPTIONUNIT_MPM3:
                return choice == CONSUMPTIONUNIT_M3P100KM || choice == CONSUMPTIONUNIT_KMPM3
                    || choice == CONSUMPTIONUNIT_MPM3 && options != null && options.milesPerM3;
            default: return false;
        }
    }

    private static boolean clockSourceOffered(DsiPreferencePage.Feedback feedback, int source) {
        ClockSources sources = feedback.get(ATTR_CLOCKTIMESOURCESAVAILABLE, ClockSources.class);
        if (sources == null) return false;
        switch (source) {
            case CLOCKSOURCE_QUARTZ: return sources.quartz;
            case CLOCKSOURCE_DCF77: return sources.dcf77;
            case CLOCKSOURCE_GPS: return sources.gps;
            default: return false;
        }
    }

    private static boolean skinOffered(DsiPreferencePage.Feedback feedback, int skin) {
        UnitmasterViewOptions options = feedback.get(ATTR_UNITMASTERVIEWOPTIONS, UnitmasterViewOptions.class);
        if (options == null || options.umConfiguration == null || options.umConfiguration.supportedSkins == null) return false;
        UnitmasterSupportedSkins skins = options.umConfiguration.supportedSkins;
        switch (skin) {
            case SKIN_SKIN1: return skins.skin1;
            case SKIN_SKIN2: return skins.skin2;
            case SKIN_SKIN3: return skins.skin3;
            case SKIN_SKIN4: return skins.skin4;
            case SKIN_SKIN5: return skins.skin5;
            case SKIN_SKIN6: return skins.skin6;
            case SKIN_SKIN7: return skins.skin7;
            case SKIN_SKIN8: return skins.skin8;
            default: return false;
        }
    }
}
