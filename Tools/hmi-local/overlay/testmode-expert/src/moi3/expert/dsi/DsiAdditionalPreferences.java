package moi3.expert.dsi;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import org.dsi.ifc.carauxheatercooler.*;
import org.dsi.ifc.carcomfort.*;
import org.dsi.ifc.careco.*;
import org.dsi.ifc.carparkingsystem.*;
import org.dsi.ifc.global.CarViewOption;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.Locale;
import java.util.stream.IntStream;

import static moi3.expert.dsi.DsiPreferencePages.capability;
import static org.dsi.ifc.carauxheatercooler.DSICarAuxHeaterCooler.*;
import static org.dsi.ifc.carcomfort.DSICarComfort.*;
import static org.dsi.ifc.careco.DSICarEco.*;
import static org.dsi.ifc.carparkingsystem.DSICarParkingSystem.*;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NOT_EXISTING;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NORMAL_OPERATION;

final class DsiAdditionalPreferences {
    private DsiAdditionalPreferences() {}

    static DsiPreferencePage<DSICarComfort, DSICarComfortListener> comfort(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarComfort, DSICarComfortListener> page = new DsiPreferencePage<>(DSICarComfort.class,
            DSICarComfortListener.class, access, feedback -> new DSICarComfortListener() {
                @Override public void updateDoorLockingViewOptions(DoorLockingViewOptions value, int flag) { feedback.accept(ATTR_DOORLOCKINGVIEWOPTIONS, value, flag); }
                @Override public void updateWiperViewOptions(WiperViewOptions value, int flag) { feedback.accept(ATTR_WIPERVIEWOPTIONS, value, flag); }
                @Override public void updateDoorLockingMirrorProtection(boolean value, int flag) { feedback.accept(ATTR_DOORLOCKINGMIRRORPROTECTION, value, flag); }
                @Override public void updateDoorLockingTurnIndRepeat(boolean value, int flag) { feedback.accept(ATTR_DOORLOCKINGTURNINDREPEAT, value, flag); }
                @Override public void updateDoorLockingConfirmation(boolean value, int flag) { feedback.accept(ATTR_DOORLOCKINGCONFIRMATION, value, flag); }
                @Override public void updateDoorLockingChildPresenceDetection(boolean value, int flag) { feedback.accept(ATTR_DOORLOCKINGCHILDPRESENCEDETECTION, value, flag); }
                @Override public void updateDoorLockingTheftWarningSettings(DoorLockingTheftWarningSettings value, int flag) {
                    feedback.accept(ATTR_DOORLOCKINGTHEFTWARNINGSETTINGS, value, flag);
                }
                @Override public void updateCar2xViewOptions(Car2xViewOptions value, int flag) { feedback.accept(ATTR_CAR2XVIEWOPTIONS, value, flag); }
                @Override public void updateCar2xSystemOnOff(boolean value, int flag) { feedback.accept(ATTR_CAR2XSYSTEMONOFF, value, flag); }
                @Override public void updateRDKViewOptions(RDKViewOptions value, int flag) { feedback.accept(ATTR_RDKVIEWOPTIONS, value, flag); }
                @Override public void updateRDKPressureLevel(byte value, int flag) { feedback.accept(ATTR_RDKPRESSURELEVEL, (int) value, flag); }
                @Override public void updateRDKSelectedWheelType(int value, int flag) { feedback.accept(ATTR_RDKSELECTEDWHEELTYPE, value, flag); }
                @Override public void updateRGSViewOptions(RGSViewOptions value, int flag) { feedback.accept(ATTR_RGSVIEWOPTIONS, value, flag); }
                @Override public void updateRGSPreCrashSystem(boolean value, int flag) { feedback.accept(ATTR_RGSPRECRASHSYSTEM, value, flag); }
                @Override public void updateRGSPreSenseSystem(boolean value, int flag) { feedback.accept(ATTR_RGSPRESENSESYSTEM, value, flag); }
                @Override public void updateRGSPreSenseWarning(int value, int flag) { feedback.accept(ATTR_RGSPRESENSEWARNING, value, flag); }
                @Override public void updateRGSPreSenseDistanceWarning(boolean value, int flag) {
                    feedback.accept(ATTR_RGSPRESENSEDISTANCEWARNING, value, flag);
                }
                @Override public void updateRGSPreSenseTurnAssist(boolean value, int flag) { feedback.accept(ATTR_RGSPRESENSETURNASSIST, value, flag); }
                @Override public void updateDoorLockingUnlockingMode(int value, int flag) { feedback.accept(ATTR_DOORLOCKINGUNLOCKINGMODE, value, flag); }
                @Override public void updateDoorLockingComfortOpenSettings(DoorLockingComfortOpenSettings value, int flag) { feedback.accept(ATTR_DOORLOCKINGCOMFORTOPENSETTINGS, value, flag); }
                @Override public void updateDoorLockingRearBlind(DoorLockingRearBlind value, int flag) { feedback.accept(ATTR_DOORLOCKINGREARBLIND, value, flag); }
                @Override public void updateWiperTearsWiping(boolean value, int flag) { feedback.accept(ATTR_WIPERTEARSWIPING, value, flag); }
                @Override public void updateWiperRainSensorOnOff(boolean value, int flag) { feedback.accept(ATTR_WIPERRAINSENSORONOFF, value, flag); }
                @Override public void updateWiperRearWiping(boolean value, int flag) { feedback.accept(ATTR_WIPERREARWIPING, value, flag); }
                @Override public void updateEasyEntrySteeringColumn(boolean value, int flag) { feedback.accept(ATTR_EASYENTRYSTEERINGCOLUMN, value, flag); }
                @Override public void updateBrakeViewOptions(BrakeViewOptions value, int flag) { feedback.accept(ATTR_BRAKEVIEWOPTIONS, value, flag); }
                @Override public void updateBrakeAutoHold(int value, int flag) { feedback.accept(ATTR_BRAKEAUTOHOLD, value, flag); }
                @Override public void updateDoorLockingKeylessAdvanced(DoorLockingKeylessAdvancedControl control, int distance, int flag) {
                    feedback.accept(ATTR_DOORLOCKINGKEYLESSADVANCED, control == null ? null : new KeylessSettings(control, distance), flag);
                }
            }, ATTR_DOORLOCKINGVIEWOPTIONS, ATTR_WIPERVIEWOPTIONS, ATTR_BRAKEVIEWOPTIONS, ATTR_CAR2XVIEWOPTIONS,
            ATTR_RDKVIEWOPTIONS, ATTR_RGSVIEWOPTIONS);
        page.toggle("setDoorLockingMirrorProtection", "Mirror protection", ATTR_DOORLOCKINGMIRRORPROTECTION,
            door(DoorLockingViewOptions::getMirrorProtection), DSICarComfort::setDoorLockingMirrorProtection);
        page.toggle("setDoorLockingTurnIndRepeat", "Turn-indicator confirmation when locking", ATTR_DOORLOCKINGTURNINDREPEAT,
            door(DoorLockingViewOptions::getTurnIndRepeat), DSICarComfort::setDoorLockingTurnIndRepeat);
        page.toggle("setDoorLockingConfirmation", "Theft protection setting", ATTR_DOORLOCKINGCONFIRMATION,
            door(DoorLockingViewOptions::getLockingConfirmation), DSICarComfort::setDoorLockingConfirmation);
        page.toggle("setDoorLockingChildPresenceDetection", "Child presence detection", ATTR_DOORLOCKINGCHILDPRESENCEDETECTION,
            door(DoorLockingViewOptions::getChildPresenceDetect), DSICarComfort::setDoorLockingChildPresenceDetection);
        page.recordToggle("setDoorLockingTheftWarningSettings", "(Lorg/dsi/ifc/carcomfort/DoorLockingTheftWarningSettings;)V",
            "interior", "Interior surveillance", ATTR_DOORLOCKINGTHEFTWARNINGSETTINGS, door(DoorLockingViewOptions::getTheftWarning),
            DoorLockingTheftWarningSettings.class, DoorLockingTheftWarningSettings::isInterior,
            (settings, enabled) -> new DoorLockingTheftWarningSettings(enabled, settings.decline),
            DSICarComfort::setDoorLockingTheftWarningSettings);
        page.toggle("setCar2xSystemOnOff", "Car2X communication", ATTR_CAR2XSYSTEMONOFF,
            capability(ATTR_CAR2XVIEWOPTIONS, Car2xViewOptions.class, Car2xViewOptions::getSystemOnOff),
            DSICarComfort::setCar2xSystemOnOff);
        page.toggle("setRGSPreCrashSystem", "PreCrash Assist", ATTR_RGSPRECRASHSYSTEM,
            capability(ATTR_RGSVIEWOPTIONS, RGSViewOptions.class, RGSViewOptions::getPreCrashSystem),
            DSICarComfort::setRGSPreCrashSystem);
        page.toggle("setRGSPreSenseSystem", "Pre Sense", ATTR_RGSPRESENSESYSTEM,
            capability(ATTR_RGSVIEWOPTIONS, RGSViewOptions.class, RGSViewOptions::getPreSenseSystem),
            DSICarComfort::setRGSPreSenseSystem);
        page.choice("setRGSPreSenseWarning", "Pre Sense warning timing", ATTR_RGSPRESENSEWARNING,
            capability(ATTR_RGSVIEWOPTIONS, RGSViewOptions.class, RGSViewOptions::getPreSenseWarning),
            new String[]{"Off", "Early", "Medium", "Late"},
            new int[]{RGSPRESENSEWARNING_OFF, RGSPRESENSEWARNING_EARLY, RGSPRESENSEWARNING_MEDIUM, RGSPRESENSEWARNING_LATE},
            DSICarComfort::setRGSPreSenseWarning);
        page.toggle("setRGSPreSenseDistanceWarning", "Pre Sense distance warning", ATTR_RGSPRESENSEDISTANCEWARNING,
            capability(ATTR_RGSVIEWOPTIONS, RGSViewOptions.class, RGSViewOptions::getPreSenseDistanceWarning),
            DSICarComfort::setRGSPreSenseDistanceWarning);
        page.toggle("setRGSPreSenseTurnAssist", "Pre Sense turn assistance", ATTR_RGSPRESENSETURNASSIST,
            capability(ATTR_RGSVIEWOPTIONS, RGSViewOptions.class, RGSViewOptions::getPreSenseTurnAssist),
            DSICarComfort::setRGSPreSenseTurnAssist);
        page.choice("setRDKPressureLevel", "(B)V", "Tire pressure load setting", ATTR_RDKPRESSURELEVEL,
            capability(ATTR_RDKVIEWOPTIONS, RDKViewOptions.class, RDKViewOptions::getPressureLevel),
            new String[]{"Comfort", "Standard", "Fully loaded"},
            new int[]{RDKPRESSURELEVEL_PRESSURE3, RDKPRESSURELEVEL_PRESSURE1, RDKPRESSURELEVEL_PRESSURE2},
            (service, value) -> service.setRDKPressureLevel(value.byteValue()), DsiAdditionalPreferences::pressureLevelOffered);
        page.choice("setRDKSelectedWheelType", "Installed tire type", ATTR_RDKSELECTEDWHEELTYPE,
            capability(ATTR_RDKVIEWOPTIONS, RDKViewOptions.class, RDKViewOptions::getSelectedWheelType),
            new String[]{"Winter", "Summer", "All-season", "Custom", "Ultra-high performance"},
            new int[]{0, 1, 2, 3, 4}, DSICarComfort::setRDKSelectedWheelType, DsiAdditionalPreferences::tireTypeOffered);
        page.toggle("setWiperTearsWiping", "Follow-up wipe after washing", ATTR_WIPERTEARSWIPING,
            wiper(WiperViewOptions::getWiperTearsWiping), DSICarComfort::setWiperTearsWiping);
        // The supplier wiper ASL bridge discards the incoming validity flag.
        page.toggle("setWiperRainSensorOnOff", "Rain sensor", ATTR_WIPERRAINSENSORONOFF,
            wiper(WiperViewOptions::getWiperRainSensorOnOff), DSICarComfort::setWiperRainSensorOnOff);
        page.toggle("setWiperRearWiping", "Rear wiping in reverse", ATTR_WIPERREARWIPING,
            wiper(WiperViewOptions::getWiperRearWiping), DSICarComfort::setWiperRearWiping);
        page.toggle("setEasyEntrySteeringColumn", "Steering-column easy entry", ATTR_EASYENTRYSTEERINGCOLUMN,
            wiper(WiperViewOptions::getEasyEntrySteeringColumn), DSICarComfort::setEasyEntrySteeringColumn);
        // These are the three DSI modes in the supplier manual-unlocking request map.
        page.choice("setDoorLockingUnlockingMode", "Manual unlocking mode", ATTR_DOORLOCKINGUNLOCKINGMODE,
            door(DoorLockingViewOptions::getUnlockingMode), new String[]{"All doors", "Single door", "One side"},
            new int[]{UNLOCKINGMODE_ALLDOORS, UNLOCKINGMODE_SEPARATEDOOR, UNLOCKINGMODE_SIDE},
            DSICarComfort::setDoorLockingUnlockingMode);
        page.recordToggle("setDoorLockingRearBlind", "(Lorg/dsi/ifc/carcomfort/DoorLockingRearBlind;)V",
            "reverse", "Open rear blind in reverse", ATTR_DOORLOCKINGREARBLIND, door(DoorLockingViewOptions::getRearBlind),
            DoorLockingRearBlind.class, DoorLockingRearBlind::isRearBlindReverseGear,
            (record, enabled) -> new DoorLockingRearBlind(record.rearBlindButton, record.rearBlindSunProtection, enabled),
            DSICarComfort::setDoorLockingRearBlind);

        window(page, "driver", "Comfort opening for driver window", config -> config.numberOfWindows >= 1,
            DoorLockingComfortOpenSettings::isDriverWindow, (record, enabled) -> record.driverWindow = enabled);
        window(page, "passenger", "Comfort opening for front passenger window", config -> config.numberOfWindows >= 2,
            DoorLockingComfortOpenSettings::isCodriverWindow, (record, enabled) -> record.codriverWindow = enabled);
        window(page, "rearDriver", "Comfort opening for rear driver-side window", config -> config.numberOfWindows >= 3,
            DoorLockingComfortOpenSettings::isDriverRearWindow, (record, enabled) -> record.driverRearWindow = enabled);
        window(page, "rearPassenger", "Comfort opening for rear passenger-side window", config -> config.numberOfWindows >= 4,
            DoorLockingComfortOpenSettings::isCodriverRearWindow, (record, enabled) -> record.codriverRearWindow = enabled);
        window(page, "roof", "Comfort opening for sunroof", config -> config.sunRoof,
            DoorLockingComfortOpenSettings::isSunRoof, (record, enabled) -> record.sunRoof = enabled);
        page.choice("setBrakeAutoHold", "Auto Hold preference", ATTR_BRAKEAUTOHOLD,
            capability(ATTR_BRAKEVIEWOPTIONS, BrakeViewOptions.class, BrakeViewOptions::getBrakeAutoHold),
            new String[]{"Off", "On", "Last mode"}, new int[]{BRAKEAUTOHOLD_OFF, BRAKEAUTOHOLD_ON, BRAKEAUTOHOLD_LASTMODE},
            DSICarComfort::setBrakeAutoHold, DsiAdditionalPreferences::autoHoldOffered);
        keylessToggle(page, "lock", "Keyless locking when walking away", settings -> settings.lock,
            (settings, enabled) -> new KeylessSettings(enabled, settings.unlock, settings.acknowledge, settings.distance));
        keylessToggle(page, "unlock", "Keyless unlocking on approach", settings -> settings.unlock,
            (settings, enabled) -> new KeylessSettings(settings.lock, enabled, settings.acknowledge, settings.distance));
        keylessToggle(page, "sound", "Keyless locking confirmation sound", settings -> settings.acknowledge,
            (settings, enabled) -> new KeylessSettings(settings.lock, settings.unlock, enabled, settings.distance));
        page.recordChoice("setDoorLockingKeylessAdvanced", KEYLESS_DESCRIPTOR, "distance", "Keyless detection distance",
            ATTR_DOORLOCKINGKEYLESSADVANCED, door(DoorLockingViewOptions::getKeylessAdvanced), KeylessSettings.class,
            settings -> settings.distance, new String[]{"Near", "Middle", "Far"},
            new int[]{DOORLOCKINGKEYLESSADVANCEDDISTANCE_NEAR, DOORLOCKINGKEYLESSADVANCEDDISTANCE_MIDDLE, DOORLOCKINGKEYLESSADVANCEDDISTANCE_FAR},
            (settings, distance) -> new KeylessSettings(settings.lock, settings.unlock, settings.acknowledge, distance),
            KeylessSettings::send, (settings, distance) -> settings.hasDistance());
        return page;
    }

    private static boolean autoHoldOffered(DsiPreferencePage.Feedback feedback, int mode) {
        BrakeViewOptions view = feedback.get(ATTR_BRAKEVIEWOPTIONS, BrakeViewOptions.class);
        if (view == null || view.configuration == null) return false;
        if (mode == BRAKEAUTOHOLD_LASTMODE) return view.configuration.autoHoldLastMode;
        return view.configuration.autoHoldOnOff;
    }

    private static RDKConfiguration tireConfig(DsiPreferencePage.Feedback feedback) {
        RDKViewOptions view = feedback.get(ATTR_RDKVIEWOPTIONS, RDKViewOptions.class);
        return view == null ? null : view.configuration;
    }

    private static boolean pressureLevelOffered(DsiPreferencePage.Feedback feedback, int level) {
        RDKConfiguration config = tireConfig(feedback);
        if (config == null) return false;
        switch (level) {
            case RDKPRESSURELEVEL_PRESSURE1: return config.pressureLevel1;
            case RDKPRESSURELEVEL_PRESSURE2: return config.pressureLevel2;
            case RDKPRESSURELEVEL_PRESSURE3: return config.pressureLevel3;
            default: return false;
        }
    }

    private static boolean tireTypeOffered(DsiPreferencePage.Feedback feedback, int type) {
        RDKConfiguration config = tireConfig(feedback);
        if (config == null || config.wheelTypeAvailability == null) return false;
        RDKWheelTypeAvailability types = config.wheelTypeAvailability;
        switch (type) {
            case 0: return types.winter;
            case 1: return types.summer;
            case 2: return types.allSeason;
            case 3: return types.custom;
            case 4: return types.uhp;
            default: return false;
        }
    }

    private static final String KEYLESS_DESCRIPTOR = "(Lorg/dsi/ifc/carcomfort/DoorLockingKeylessAdvancedControl;I)V";

    private static void keylessToggle(DsiPreferencePage<DSICarComfort, DSICarComfortListener> page, String field, String label,
                                      Predicate<KeylessSettings> read, BiFunction<KeylessSettings, Boolean, KeylessSettings> edit) {
        page.recordToggle("setDoorLockingKeylessAdvanced", KEYLESS_DESCRIPTOR, field, label, ATTR_DOORLOCKINGKEYLESSADVANCED,
            feedback -> {
                KeylessSettings settings = feedback.get(ATTR_DOORLOCKINGKEYLESSADVANCED, KeylessSettings.class);
                DoorLockingViewOptions view = feedback.get(ATTR_DOORLOCKINGVIEWOPTIONS, DoorLockingViewOptions.class);
                return settings != null && settings.hasKnownDistance() && view != null ? view.keylessAdvanced : null;
            }, KeylessSettings.class, read, edit, KeylessSettings::send);
    }

    private static final class KeylessSettings {
        final boolean lock, unlock, acknowledge;
        final int distance;

        KeylessSettings(DoorLockingKeylessAdvancedControl control, int distance) {
            this(control.distanceLock, control.distanceUnlock, control.acknowledge, distance);
        }

        KeylessSettings(boolean lock, boolean unlock, boolean acknowledge, int distance) {
            this.lock = lock;
            this.unlock = unlock;
            this.acknowledge = acknowledge;
            this.distance = distance;
        }

        boolean hasDistance() {
            return distance == DOORLOCKINGKEYLESSADVANCEDDISTANCE_NEAR || distance == DOORLOCKINGKEYLESSADVANCEDDISTANCE_MIDDLE
                || distance == DOORLOCKINGKEYLESSADVANCEDDISTANCE_FAR;
        }

        boolean hasKnownDistance() { return hasDistance() || distance == DOORLOCKINGKEYLESSADVANCEDDISTANCE_NOTSUPPORTED; }

        static void send(DSICarComfort service, KeylessSettings settings) {
            if (!settings.hasKnownDistance()) {
                throw new IllegalStateException("Unrecognized keyless distance readback");
            }
            service.setDoorLockingKeylessAdvanced(new DoorLockingKeylessAdvancedControl(settings.lock, settings.unlock, settings.acknowledge),
                settings.distance);
        }
    }

    private static Function<DsiPreferencePage.Feedback, CarViewOption> door(Function<DoorLockingViewOptions, CarViewOption> getter) {
        return capability(ATTR_DOORLOCKINGVIEWOPTIONS, DoorLockingViewOptions.class, getter);
    }

    private static Function<DsiPreferencePage.Feedback, CarViewOption> wiper(Function<WiperViewOptions, CarViewOption> getter) {
        return capability(ATTR_WIPERVIEWOPTIONS, WiperViewOptions.class, getter);
    }

    private static void window(DsiPreferencePage<DSICarComfort, DSICarComfortListener> page, String field, String label,
                               Predicate<DoorLockingConfiguration> installed, Predicate<DoorLockingComfortOpenSettings> read,
                               BiConsumer<DoorLockingComfortOpenSettings, Boolean> edit) {
        page.recordToggle("setDoorLockingComfortOpenSettings", "(Lorg/dsi/ifc/carcomfort/DoorLockingComfortOpenSettings;)V",
            field, label, ATTR_DOORLOCKINGCOMFORTOPENSETTINGS, door(view -> {
                DoorLockingConfiguration config = view.getConfiguration();
                return config != null && installed.test(config) ? view.comfortOpen : null;
            }), DoorLockingComfortOpenSettings.class, read, (record, enabled) -> {
                DoorLockingComfortOpenSettings copy = new DoorLockingComfortOpenSettings(record.driverWindow,
                    record.codriverWindow, record.driverRearWindow, record.codriverRearWindow, record.sunRoof, record.rearBlind);
                edit.accept(copy, enabled);
                return copy;
            }, DSICarComfort::setDoorLockingComfortOpenSettings);
    }

    static DsiPreferencePage<DSICarEco, DSICarEcoListener> eco(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarEco, DSICarEcoListener> page = new DsiPreferencePage<>(DSICarEco.class,
            DSICarEcoListener.class, access, feedback -> new DSICarEcoListener() {
                @Override public void updateEAViewOptions(EAViewOptions value, int flag) { feedback.accept(ATTR_EAVIEWOPTIONS, value, flag); }
                @Override public void updateEASystem(boolean value, int flag) { feedback.accept(ATTR_EASYSTEM, value, flag); }
                @Override public void updateEAFreeWheeling(boolean value, int flag) { feedback.accept(ATTR_EAFREEWHEELING, value, flag); }
                @Override public void updateEAPedalJerk(boolean value, int flag) { feedback.accept(ATTR_EAPEDALJERK, value, flag); }
                @Override public void updateEAIntelligentRecuperation(int value, int flag) { feedback.accept(ATTR_EAINTELLIGENTRECUPERATION, value, flag); }
                @Override public void updateEAPredictiveHints(int value, int flag) { feedback.accept(ATTR_EAPREDICTIVEHINTS, value, flag); }
                @Override public void updateEAStartStop(boolean value, int flag) { feedback.accept(ATTR_EASTARTSTOP, value, flag); }
            }, ATTR_EAVIEWOPTIONS);
        page.toggle("setEASystem", "Predictive efficiency assistance", ATTR_EASYSTEM,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getSystem), DSICarEco::setEASystem);
        page.toggle("setEAFreeWheeling", "Coasting assistance", ATTR_EAFREEWHEELING,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getFreeWheeling), DSICarEco::setEAFreeWheeling);
        page.toggle("setEAPedalJerk", "Efficiency hint through accelerator pedal", ATTR_EAPEDALJERK,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getPedalJerk), DSICarEco::setEAPedalJerk);
        page.toggle("setEAStartStop", "Start-stop system", ATTR_EASTARTSTOP,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getStartStop), DSICarEco::setEAStartStop);
        page.choice("setEAPredictiveHints", "Predictive efficiency hints", ATTR_EAPREDICTIVEHINTS,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getPredictiveHints), new String[]{"Off", "On"},
            new int[]{EAPREDICTIVEHINTS_OFF, EAPREDICTIVEHINTS_ON}, DSICarEco::setEAPredictiveHints);
        page.choice("setEAIntelligentRecuperation", "Recuperation mode", ATTR_EAINTELLIGENTRECUPERATION,
            capability(ATTR_EAVIEWOPTIONS, EAViewOptions.class, EAViewOptions::getIntelligentRecuperation),
            new String[]{"Off", "Weak", "Medium", "Strong", "Auto", "Manual"},
            new int[]{EAINTELLIGENTRECUPERATIONSTATE_OFF, EAINTELLIGENTRECUPERATIONSTATE_WEAK,
                EAINTELLIGENTRECUPERATIONSTATE_MEDIUM, EAINTELLIGENTRECUPERATIONSTATE_STRONG,
                EAINTELLIGENTRECUPERATIONSTATE_AUTO, EAINTELLIGENTRECUPERATIONSTATE_MANUAL},
            DSICarEco::setEAIntelligentRecuperation, DsiAdditionalPreferences::recuperationOffered);
        return page;
    }

    private static boolean recuperationOffered(DsiPreferencePage.Feedback feedback, int mode) {
        EAViewOptions view = feedback.get(ATTR_EAVIEWOPTIONS, EAViewOptions.class);
        if (view == null || view.configuration == null) return false;
        EAConfiguration config = view.configuration;
        switch (mode) {
            case EAINTELLIGENTRECUPERATIONSTATE_OFF: return config.intelligentRecuModeOff;
            case EAINTELLIGENTRECUPERATIONSTATE_WEAK: return config.intelligentRecuModeWeak;
            case EAINTELLIGENTRECUPERATIONSTATE_MEDIUM: return config.intelligentRecuModeMedium;
            case EAINTELLIGENTRECUPERATIONSTATE_STRONG: return config.intelligentRecuModeStrong;
            case EAINTELLIGENTRECUPERATIONSTATE_AUTO: return config.intelligentRecuModeAuto;
            case EAINTELLIGENTRECUPERATIONSTATE_MANUAL: return config.intelligentRecuModeManual;
            default: return false;
        }
    }

    static DsiPreferencePage<DSICarAuxHeaterCooler, DSICarAuxHeaterCoolerListener> auxiliaryClimate(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarAuxHeaterCooler, DSICarAuxHeaterCoolerListener> page = new DsiPreferencePage<>(
            DSICarAuxHeaterCooler.class, DSICarAuxHeaterCoolerListener.class, access, feedback -> new DSICarAuxHeaterCoolerListener() {
                @Override public void updateAuxHeaterCoolerViewOptions(AuxHeaterCoolerViewOptions value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERVIEWOPTIONS, value, flag); }
                @Override public void updateAuxHeaterCoolerDefaultStartMode(int value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERDEFAULTSTARTMODE, value, flag); }
                @Override public void updateAuxHeaterCoolerEngineHeater(boolean value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERENGINEHEATER, value, flag); }
                @Override public void updateAuxHeaterCoolerUnlockClimating(int value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERUNLOCKCLIMATING, value, flag); }
                @Override public void updateAuxHeaterCoolerOnOff(boolean value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERONOFF, value, flag); }
                @Override public void updateAuxHeaterCoolerMode(int value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERMODE, value, flag); }
                @Override public void updateAuxHeaterCoolerAirQuality(boolean setup, boolean state, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERAIRQUALITY, setup, flag); }
                @Override public void updateAuxHeaterCoolerTimer1(AuxHeaterCoolerTimer value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERTIMER1, value, flag); }
                @Override public void updateAuxHeaterCoolerTimer2(AuxHeaterCoolerTimer value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERTIMER2, value, flag); }
                @Override public void updateAuxHeaterCoolerTimer3(AuxHeaterCoolerTimer value, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERTIMER3, value, flag); }
                @Override public void updateAuxHeaterCoolerWindowHeating(boolean setup, boolean state, int flag) { feedback.accept(ATTR_AUXHEATERCOOLERWINDOWHEATING, setup, flag); }
            }, ATTR_AUXHEATERCOOLERVIEWOPTIONS);
        page.choice("setAuxHeaterCoolerDefaultStartMode", "Auxiliary climate default mode", ATTR_AUXHEATERCOOLERDEFAULTSTARTMODE,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerDefaultStartMode),
            new String[]{"Ventilation", "Heating"}, new int[]{AUXHEATERCOOLERDEFAULTSTARTMODE_VENTILATION, AUXHEATERCOOLERDEFAULTSTARTMODE_HEATING},
            DSICarAuxHeaterCooler::setAuxHeaterCoolerDefaultStartMode);
        page.toggle("setAuxHeaterCoolerEngineHeater", "Auxiliary engine-heating preference", ATTR_AUXHEATERCOOLERENGINEHEATER,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerEngineHeater),
            DSICarAuxHeaterCooler::setAuxHeaterCoolerEngineHeater);
        page.choice("setAuxHeaterCoolerUnlockClimating", "Start auxiliary climate when unlocking", ATTR_AUXHEATERCOOLERUNLOCKCLIMATING,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerUnlockClimating),
            new String[]{"Off", "On"}, new int[]{AUXHEATERCOOLERUNLOCKCLIMATINGSTATE_OFF, AUXHEATERCOOLERUNLOCKCLIMATINGSTATE_ON},
            DSICarAuxHeaterCooler::setAuxHeaterCoolerUnlockClimating);
        page.toggle("setAuxHeaterCoolerOnOff", "Auxiliary climate", ATTR_AUXHEATERCOOLERONOFF,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerOnOff),
            DSICarAuxHeaterCooler::setAuxHeaterCoolerOnOff);
        page.choice("setAuxHeaterCoolerMode", "Auxiliary climate comfort mode", ATTR_AUXHEATERCOOLERMODE,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerMode),
            new String[]{"Economy", "Normal", "Comfort"}, new int[]{AUXHEATERCOOLERMODE_ECONOMY, AUXHEATERCOOLERMODE_NORMAL, AUXHEATERCOOLERMODE_COMFORT},
            DSICarAuxHeaterCooler::setAuxHeaterCoolerMode);
        page.toggle("setAuxHeaterCoolerAirQuality", "Auxiliary climate air-quality setup", ATTR_AUXHEATERCOOLERAIRQUALITY,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerAirQuality),
            DSICarAuxHeaterCooler::setAuxHeaterCoolerAirQuality);
        page.toggle("setAuxHeaterCoolerWindowHeating", "Auxiliary climate window heating", ATTR_AUXHEATERCOOLERWINDOWHEATING,
            capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, AuxHeaterCoolerViewOptions::getAuxHeaterCoolerWindowHeating),
            DSICarAuxHeaterCooler::setAuxHeaterCoolerWindowHeating);
        auxiliaryTimer(page, "setAuxHeaterCoolerTimer1", "Auxiliary climate timer 1", ATTR_AUXHEATERCOOLERTIMER1,
            AuxHeaterCoolerViewOptions::getAuxHeaterCoolerTimer1, DSICarAuxHeaterCooler::setAuxHeaterCoolerTimer1);
        auxiliaryTimer(page, "setAuxHeaterCoolerTimer2", "Auxiliary climate timer 2", ATTR_AUXHEATERCOOLERTIMER2,
            AuxHeaterCoolerViewOptions::getAuxHeaterCoolerTimer2, DSICarAuxHeaterCooler::setAuxHeaterCoolerTimer2);
        auxiliaryTimer(page, "setAuxHeaterCoolerTimer3", "Auxiliary climate timer 3", ATTR_AUXHEATERCOOLERTIMER3,
            AuxHeaterCoolerViewOptions::getAuxHeaterCoolerTimer3, DSICarAuxHeaterCooler::setAuxHeaterCoolerTimer3);
        return page;
    }

    private static Function<DsiPreferencePage.Feedback, CarViewOption> auxiliaryOption(Function<AuxHeaterCoolerViewOptions, CarViewOption> getter) {
        return capability(ATTR_AUXHEATERCOOLERVIEWOPTIONS, AuxHeaterCoolerViewOptions.class, getter);
    }

    private static boolean validTimerTime(AuxHeaterCoolerTimer timer) {
        return timer != null && timer.hour >= 0 && timer.hour < 24 && timer.minute >= 0 && timer.minute < 60
            && timer.second >= 0 && timer.second < 60;
    }

    private static void auxiliaryTimer(DsiPreferencePage<DSICarAuxHeaterCooler, DSICarAuxHeaterCoolerListener> page, String method,
                                       String label, int attribute, Function<AuxHeaterCoolerViewOptions, CarViewOption> option,
                                       BiConsumer<DSICarAuxHeaterCooler, AuxHeaterCoolerTimer> request) {
        Function<DsiPreferencePage.Feedback, CarViewOption> slot = auxiliaryOption(option);
        Function<DsiPreferencePage.Feedback, CarViewOption> editable = feedback ->
            validTimerTime(feedback.get(attribute, AuxHeaterCoolerTimer.class)) ? slot.apply(feedback) : null;
        String descriptor = "(Lorg/dsi/ifc/carauxheatercooler/AuxHeaterCoolerTimer;)V";
        int[] hours = IntStream.range(0, 24).toArray();
        int[] minutes = IntStream.range(0, 60).toArray();
        page.recordChoice(method, descriptor, "hour", label + " hour", attribute, editable, AuxHeaterCoolerTimer.class,
            timer -> (int)timer.hour, timeLabels(hours), hours,
            (timer, hour) -> new AuxHeaterCoolerTimer(hour.shortValue(), timer.minute, timer.second, timer.year, timer.month, timer.day, timer.dateMode),
            request);
        page.recordChoice(method, descriptor, "minute", label + " minute", attribute, editable, AuxHeaterCoolerTimer.class,
            timer -> (int)timer.minute, timeLabels(minutes), minutes,
            (timer, minute) -> new AuxHeaterCoolerTimer(timer.hour, minute.shortValue(), timer.second, timer.year, timer.month, timer.day, timer.dateMode),
            request);
    }

    private static String[] timeLabels(int[] values) {
        return IntStream.of(values).mapToObj(value -> String.format(Locale.ROOT, "%02d", value)).toArray(String[]::new);
    }

    private static boolean normal(CarViewOption option) {
        return option != null && option.state == VIEWOPTIONSTATE_NORMAL_OPERATION;
    }

    static DsiPreferencePage<DSICarParkingSystem, DSICarParkingSystemListener> parking(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarParkingSystem, DSICarParkingSystemListener> page = new DsiPreferencePage<>(
            DSICarParkingSystem.class, DSICarParkingSystemListener.class, access, feedback -> new DSICarParkingSystemListener() {
                @Override public void updateParkingSystemViewOptions(ParkingSystemViewOptions value, int flag) { feedback.accept(ATTR_PARKINGSYSTEMVIEWOPTIONS, value, flag); }
                @Override public void updateVPSGuidelines(VPSGuidelines value, int flag) { feedback.accept(ATTR_VPSGUIDELINES, value, flag); }
                @Override public void updateVPSOPSOverlay(VPSOPSOverlay value, int flag) { feedback.accept(ATTR_VPSOPSOVERLAY, value, flag); }
                @Override public void updateVPSDefaultView(int value, int flag) { feedback.accept(ATTR_VPSDEFAULTVIEW, value, flag); }
                @Override public void updateVPSSwitch2D3D(int value, int flag) { feedback.accept(ATTR_VPSSWITCH2D3D, value, flag); }
                @Override public void updatePDCOPSVisualisationPosition(int value, int flag) { feedback.accept(ATTR_PDCOPSVISUALISATIONPOSITION, value, flag); }
                @Override public void updatePDCDefaultParkingMode(int value, int flag) { feedback.accept(ATTR_PDCDEFAULTPARKINGMODE, value, flag); }
                @Override public void updatePDCFlankGuard(boolean value, int flag) { feedback.accept(ATTR_PDCFLANKGUARD, value, flag); }
                @Override public void updatePDCOffroadMode(boolean value, int flag) { feedback.accept(ATTR_PDCOFFROADMODE, value, flag); }
            }, ATTR_PARKINGSYSTEMVIEWOPTIONS);
        page.recordToggle("setVPSGuidelines", "(Lorg/dsi/ifc/carparkingsystem/VPSGuidelines;)V", "visibility", "Parking camera guidelines",
            ATTR_VPSGUIDELINES, capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getVpsGuidelines),
            VPSGuidelines.class, VPSGuidelines::isVisibility, (record, visible) -> new VPSGuidelines(visible), DSICarParkingSystem::setVPSGuidelines);
        overlay(page, "rear", "Parking sensor overlay in rear view", ParkingSystemViewOptions::getVpsDefaultModeRV,
            VPSOPSOverlay::isRearview, (record, visible) -> record.rearview = visible);
        overlay(page, "front", "Parking sensor overlay in front view", ParkingSystemViewOptions::getVpsDefaultModeFV,
            VPSOPSOverlay::isFrontview, (record, visible) -> record.frontview = visible);
        overlay(page, "side", "Parking sensor overlay in side view", ParkingSystemViewOptions::getVpsDefaultModeSV,
            VPSOPSOverlay::isSideview, (record, visible) -> record.sideview = visible);
        overlay(page, "bird", "Parking sensor overlay in bird’s-eye view", ParkingSystemViewOptions::getVpsDefaultModeBV,
            VPSOPSOverlay::isBirdview, (record, visible) -> record.birdview = visible);
        page.choice("setVPSDefaultView", "Default parking camera view", ATTR_VPSDEFAULTVIEW,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getVpsDefaultView),
            new String[]{"Rear", "Front", "Side", "Bird’s-eye", "External camera"},
            new int[]{VPSDEFAULTVIEW_REARVIEW, VPSDEFAULTVIEW_FRONTVIEW, VPSDEFAULTVIEW_SIDEVIEW, VPSDEFAULTVIEW_BIRDVIEW, VPSDEFAULTVIEW_EXTCAM},
            DSICarParkingSystem::setVPSDefaultView, DsiAdditionalPreferences::cameraViewOffered);
        page.choice("setVPSSwitch2D3D", "Parking camera 2D and 3D view selection", ATTR_VPSSWITCH2D3D,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getVpsSwitch2D3D),
            new String[]{"Last 2D view", "Last 3D view", "2D view matching 3D", "3D view matching 2D"},
            new int[]{VPSSWITCH2D3D_2DVIEW_LASTVIEW, VPSSWITCH2D3D_3DVIEW_LASTBOWL,
                VPSSWITCH2D3D_2DVIEW_CORRESPONDING_3DBOWL, VPSSWITCH2D3D_3DVIEW_CORRESPONDING_2DVIEW},
            DSICarParkingSystem::setVPSSwitch2D3D);
        page.choice("setPDCOPSVisualisationPosition", "Parking sensor display position", ATTR_PDCOPSVISUALISATIONPOSITION,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getPdcOPSVisualisationPosition),
            new String[]{"Left", "Right"}, new int[]{PDCOPSVISUALISATIONPOSITION_LEFT, PDCOPSVISUALISATIONPOSITION_RIGHT},
            DSICarParkingSystem::setPDCOPSVisualisationPosition);
        page.choice("setPDCDefaultParkingMode", "Default parking sensor mode", ATTR_PDCDEFAULTPARKINGMODE,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getPdcDefaultParkingMode),
            new String[]{"Off", "Optical parking display", "Optical display with automatic activation", "Optical display with flank guard", "Last used"},
            new int[]{PDCDEFAULTPARKINGMODE_OFF, PDCDEFAULTPARKINGMODE_OPS, PDCDEFAULTPARKINGMODE_OPS_AUTOACTIVATION,
                PDCDEFAULTPARKINGMODE_OPS_FLANKGUARD, PDCDEFAULTPARKINGMODE_LASTUSED},
            DSICarParkingSystem::setPDCDefaultParkingMode, DsiAdditionalPreferences::parkingModeOffered);
        page.toggle("setPDCFlankGuard", "Parking sensor flank guard", ATTR_PDCFLANKGUARD,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getPdcFlankGuard),
            DSICarParkingSystem::setPDCFlankGuard);
        page.toggle("setPDCOffroadMode", "Off-road parking sensor mode", ATTR_PDCOFFROADMODE,
            capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, ParkingSystemViewOptions::getPdcOffroadMode),
            DSICarParkingSystem::setPDCOffroadMode);
        return page;
    }

    private static boolean parkingModeOffered(DsiPreferencePage.Feedback feedback, int mode) {
        ParkingSystemViewOptions options = feedback.get(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class);
        if (options == null) return false;
        if (mode == PDCDEFAULTPARKINGMODE_OPS_AUTOACTIVATION) return normal(options.pdcAutoActivation);
        if (mode == PDCDEFAULTPARKINGMODE_OPS_FLANKGUARD) return normal(options.pdcFlankGuard);
        return true;
    }

    private static boolean cameraViewOffered(DsiPreferencePage.Feedback feedback, int mode) {
        ParkingSystemViewOptions options = feedback.get(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class);
        if (options == null) return false;
        CarViewOption view;
        switch (mode) {
            case VPSDEFAULTVIEW_REARVIEW: view = options.vpsDefaultModeRV; break;
            case VPSDEFAULTVIEW_FRONTVIEW: view = options.vpsDefaultModeFV; break;
            case VPSDEFAULTVIEW_SIDEVIEW: view = options.vpsDefaultModeSV; break;
            case VPSDEFAULTVIEW_BIRDVIEW: view = options.vpsDefaultModeBV; break;
            case VPSDEFAULTVIEW_EXTCAM: view = options.vpsExtCamConfig; break;
            default: return false;
        }
        return view != null && view.state != VIEWOPTIONSTATE_NOT_EXISTING;
    }

    private static void overlay(DsiPreferencePage<DSICarParkingSystem, DSICarParkingSystemListener> page, String field, String label,
                                Function<ParkingSystemViewOptions, CarViewOption> camera,
                                Predicate<VPSOPSOverlay> read, BiConsumer<VPSOPSOverlay, Boolean> edit) {
        page.recordToggle("setVPSOPSOverlay", "(Lorg/dsi/ifc/carparkingsystem/VPSOPSOverlay;)V", field, label,
            ATTR_VPSOPSOVERLAY, capability(ATTR_PARKINGSYSTEMVIEWOPTIONS, ParkingSystemViewOptions.class, view -> {
                CarViewOption option = camera.apply(view);
                return option == null || option.state == VIEWOPTIONSTATE_NOT_EXISTING ? null : view.vpsOPSOverlay;
            }),
            VPSOPSOverlay.class, read, (record, visible) -> {
                VPSOPSOverlay copy = new VPSOPSOverlay(record.rearview, record.frontview, record.sideview, record.birdview);
                edit.accept(copy, visible);
                return copy;
            }, DSICarParkingSystem::setVPSOPSOverlay);
    }
}
