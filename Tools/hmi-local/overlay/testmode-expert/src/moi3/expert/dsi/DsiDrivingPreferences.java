package moi3.expert.dsi;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import org.dsi.ifc.cardrivingcharacteristics.*;
import org.dsi.ifc.global.CarViewOption;

import java.util.function.Supplier;

import static moi3.expert.dsi.DsiPreferencePages.capability;
import static org.dsi.ifc.cardrivingcharacteristics.DSICarDrivingCharacteristics.*;
import static org.dsi.ifc.global.CarConstants.VIEWOPTIONSTATE_NORMAL_OPERATION;

final class DsiDrivingPreferences {
    private DsiDrivingPreferences() {}

    static DsiPreferencePage<DSICarDrivingCharacteristics, DSICarDrivingCharacteristicsListener> controls(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarDrivingCharacteristics, DSICarDrivingCharacteristicsListener> page = new DsiPreferencePage<>(
            DSICarDrivingCharacteristics.class, DSICarDrivingCharacteristicsListener.class, access,
            feedback -> new DSICarDrivingCharacteristicsListener() {
                @Override public void updateCharismaViewOptions(CharismaViewOptions value, int flag) { feedback.accept(ATTR_CHARISMAVIEWOPTIONS, value, flag); }
                @Override public void updateCharismaActiveOperationMode(int value, int flag) { feedback.accept(ATTR_CHARISMAACTIVEOPERATIONMODE, value, flag); }
                @Override public void updateCharismaOperationModePreselection(int value, int flag) { feedback.accept(ATTR_CHARISMAOPERATIONMODEPRESELECTION, value, flag); }
                @Override public void updateCharismaSound(boolean value, int flag) { feedback.accept(ATTR_CHARISMASOUND, value, flag); }
                @Override public void updateSoundViewOptions(SoundViewOptions value, int flag) { feedback.accept(ATTR_SOUNDVIEWOPTIONS, value, flag); }
                @Override public void updateSoundStyle(int value, int flag) { feedback.accept(ATTR_SOUNDSTYLE, value, flag); }
                @Override public void updateSoundOnOff(boolean value, int flag) { feedback.accept(ATTR_SOUNDONOFF, value, flag); }
            }, ATTR_CHARISMAVIEWOPTIONS, ATTR_SOUNDVIEWOPTIONS);

        String[] modeNames = {"Electric", "Hybrid", "Battery hold", "Battery charging", "Charge-level control", "Hybrid Sport"};
        int[] modes = {CHARISMAOPERATIONMODE_EVMODE, CHARISMAOPERATIONMODE_HYBRIDMODE, CHARISMAOPERATIONMODE_SUSTAININGMODE,
            CHARISMAOPERATIONMODE_CHARGINGMODE, CHARISMAOPERATIONMODE_SOCCONTROLMODE, CHARISMAOPERATIONMODE_HYBRIDSPORTMODE};
        page.choice("setCharismaActiveOperationMode", "Hybrid operating mode", ATTR_CHARISMAACTIVEOPERATIONMODE,
            capability(ATTR_CHARISMAVIEWOPTIONS, CharismaViewOptions.class, CharismaViewOptions::getActiveOperationMode),
            modeNames, modes, DSICarDrivingCharacteristics::setCharismaActiveOperationMode, DsiDrivingPreferences::modeOffered);
        page.choice("setCharismaOperationModePreselection", "Hybrid operating mode preselection", ATTR_CHARISMAOPERATIONMODEPRESELECTION,
            capability(ATTR_CHARISMAVIEWOPTIONS, CharismaViewOptions.class, CharismaViewOptions::getOperationModePreselection),
            modeNames, modes, DSICarDrivingCharacteristics::setCharismaOperationModePreselection, DsiDrivingPreferences::modeOffered);
        page.toggle("setCharismaSound", "Driving profile sound", ATTR_CHARISMASOUND,
            capability(ATTR_CHARISMAVIEWOPTIONS, CharismaViewOptions.class, CharismaViewOptions::getSound),
            DSICarDrivingCharacteristics::setCharismaSound);
        page.toggle("setSoundOnOff", "Drive sound", ATTR_SOUNDONOFF,
            capability(ATTR_SOUNDVIEWOPTIONS, SoundViewOptions.class, SoundViewOptions::getSoundOnOff),
            DSICarDrivingCharacteristics::setSoundOnOff);
        page.choice("setSoundStyle", "Drive sound style", ATTR_SOUNDSTYLE,
            capability(ATTR_SOUNDVIEWOPTIONS, SoundViewOptions.class, SoundViewOptions::getStyle),
            new String[]{"Style 1", "Style 2", "Style 3", "Style 4", "Style 5", "Style 6", "Style 7", "Style 8"},
            new int[]{SOUNDSTYLE_STYLE1, SOUNDSTYLE_STYLE2, SOUNDSTYLE_STYLE3, SOUNDSTYLE_STYLE4,
                SOUNDSTYLE_STYLE5, SOUNDSTYLE_STYLE6, SOUNDSTYLE_STYLE7, SOUNDSTYLE_STYLE8},
            DSICarDrivingCharacteristics::setSoundStyle, DsiDrivingPreferences::styleOffered);
        return page;
    }

    private static boolean modeOffered(DsiPreferencePage.Feedback feedback, int mode) {
        CharismaViewOptions options = feedback.get(ATTR_CHARISMAVIEWOPTIONS, CharismaViewOptions.class);
        if (options == null) return false;
        switch (mode) {
            case CHARISMAOPERATIONMODE_EVMODE: return normal(options.evMode);
            case CHARISMAOPERATIONMODE_HYBRIDMODE: return normal(options.hybridMode);
            case CHARISMAOPERATIONMODE_SUSTAININGMODE: return normal(options.sustainingMode);
            case CHARISMAOPERATIONMODE_CHARGINGMODE: return normal(options.chargingMode);
            case CHARISMAOPERATIONMODE_SOCCONTROLMODE: return normal(options.socControlMode);
            case CHARISMAOPERATIONMODE_HYBRIDSPORTMODE: return normal(options.hybridSportMode);
            default: return false;
        }
    }

    private static boolean normal(CarViewOption option) {
        return option != null && option.state == VIEWOPTIONSTATE_NORMAL_OPERATION;
    }

    private static boolean styleOffered(DsiPreferencePage.Feedback feedback, int style) {
        SoundViewOptions options = feedback.get(ATTR_SOUNDVIEWOPTIONS, SoundViewOptions.class);
        if (options == null || options.configuration == null || options.configuration.availableSoundStyles == null) return false;
        SoundAvailableStyles styles = options.configuration.availableSoundStyles;
        switch (style) {
            case SOUNDSTYLE_STYLE1: return styles.style1;
            case SOUNDSTYLE_STYLE2: return styles.style2;
            case SOUNDSTYLE_STYLE3: return styles.style3;
            case SOUNDSTYLE_STYLE4: return styles.style4;
            case SOUNDSTYLE_STYLE5: return styles.style5;
            case SOUNDSTYLE_STYLE6: return styles.style6;
            case SOUNDSTYLE_STYLE7: return styles.style7;
            case SOUNDSTYLE_STYLE8: return styles.style8;
            default: return false;
        }
    }
}
