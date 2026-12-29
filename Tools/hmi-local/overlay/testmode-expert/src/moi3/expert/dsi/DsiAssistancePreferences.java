package moi3.expert.dsi;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import org.dsi.ifc.cardriverassistance.*;
import org.dsi.ifc.global.CarBCSpeed;
import org.dsi.ifc.global.CarViewOption;

import java.util.function.Function;
import java.util.function.Supplier;

import static moi3.expert.dsi.DsiPreferencePages.capability;
import static org.dsi.ifc.cardriverassistance.DSICarDriverAssistance.*;

/** Factory driver-assistance preferences gated by their live view options. */
final class DsiAssistancePreferences {
    private DsiAssistancePreferences() {}

    static DsiPreferencePage<DSICarDriverAssistance, DSICarDriverAssistanceListener> controls(Supplier<DSIProxy> access) {
        DsiPreferencePage<DSICarDriverAssistance, DSICarDriverAssistanceListener> page = new DsiPreferencePage<>(
            DSICarDriverAssistance.class, DSICarDriverAssistanceListener.class, access, feedback -> new DSICarDriverAssistanceListener() {
                @Override public void updateACCViewOptions(ACCViewOptions value, int flag) { feedback.accept(ATTR_ACCVIEWOPTIONS, value, flag); }
                @Override public void updateACCDefaultMode(int value, int flag) { feedback.accept(ATTR_ACCDEFAULTMODE, value, flag); }
                @Override public void updateACCDrivingProgram(int value, int flag) { feedback.accept(ATTR_ACCDRIVINGPROGRAM, value, flag); }
                @Override public void updateACCTimeGap(int value, int flag) { feedback.accept(ATTR_ACCTIMEGAP, value, flag); }
                @Override public void updateACCCurveAssist(boolean value, int flag) { feedback.accept(ATTR_ACCCURVEASSIST, value, flag); }
                @Override public void updateACCCurveAssistExtended(boolean enabled, int intervention, int flag) {
                    feedback.accept(ATTR_ACCCURVEASSISTEXTENDED, new CurveSetting(enabled, intervention), flag);
                }
                @Override public void updateACCSpeedLimitAdoption(boolean value, int flag) { feedback.accept(ATTR_ACCSPEEDLIMITADOPTION, value, flag); }
                @Override public void updateLDWHCAViewOptions(LDWHCAViewOptions value, int flag) { feedback.accept(ATTR_LDWHCAVIEWOPTIONS, value, flag); }
                @Override public void updateLDWSteeringWheelVibration(int value, int flag) { feedback.accept(ATTR_LDWSTEERINGWHEELVIBRATION, value, flag); }
                @Override public void updateHCAInterventionStyle(int value, int flag) { feedback.accept(ATTR_HCAINTERVENTIONSTYLE, value, flag); }
                @Override public void updateSWAViewOptions(SWAViewOptions value, int flag) { feedback.accept(ATTR_SWAVIEWOPTIONS, value, flag); }
                @Override public void updateSWABrightness(int value, int flag) { feedback.accept(ATTR_SWABRIGHTNESS, value, flag); }
                @Override public void updateSWAGongVolume(int value, int flag) { feedback.accept(ATTR_SWAGONGVOLUME, value, flag); }
                @Override public void updateSWASystem(int value, int flag) { feedback.accept(ATTR_SWASYSTEM, value, flag); }
                @Override public void updateLDWHCACutCorner(LDWHCACutCorner value, int flag) { feedback.accept(ATTR_LDWHCACUTCORNER, value, flag); }
                @Override public void updateLDWHCALaneChange(LDWHCALaneChange value, int flag) { feedback.accept(ATTR_LDWHCALANECHANGE, value, flag); }
                @Override public void updateAWVViewOptions(AWVViewOptions value, int flag) { feedback.accept(ATTR_AWVVIEWOPTIONS, value, flag); }
                @Override public void updatePAViewOptions(PAViewOptions value, int flag) { feedback.accept(ATTR_PAVIEWOPTIONS, value, flag); }
                @Override public void updateMKEViewOptions(MKEViewOptions value, int flag) { feedback.accept(ATTR_MKEVIEWOPTIONS, value, flag); }
                @Override public void updateNVViewOptions(NVViewOptions value, int flag) { feedback.accept(ATTR_NVVIEWOPTIONS, value, flag); }
                @Override public void updateTSDViewOptions(TSDViewOptions value, int flag) { feedback.accept(ATTR_TSDVIEWOPTIONS, value, flag); }
                @Override public void updateTSDRoadSignFilter(TSDRoadSignFilter value, int flag) { feedback.accept(ATTR_TSDROADSIGNFILTER, value, flag); }
                @Override public void updateTSDSpeedWarningThreshold(boolean active, CarBCSpeed speed, int flag) {
                    feedback.accept(ATTR_TSDSPEEDWARNINGTHRESHOLD, speed == null ? null : active, flag);
                }
                @Override public void updateTSDSpeedWarningAcoustics(boolean value, int flag) { feedback.accept(ATTR_TSDSPEEDWARNINGACOUSTICS, value, flag); }
                @Override public void updateACCGongState(boolean value, int flag) { feedback.accept(ATTR_ACCGONGSTATE, value, flag); }
                @Override public void updateACCSpeedLimitOffset(int value, int flag) { feedback.accept(ATTR_ACCSPEEDLIMITOFFSET, value, flag); }
                @Override public void updateACCTrafficJamTailEndAssist(boolean value, int flag) { feedback.accept(ATTR_ACCTRAFFICJAMTAILENDASSIST, value, flag); }
                @Override public void updateAWVSystem(int value, int flag) { feedback.accept(ATTR_AWVSYSTEM, value, flag); }
                @Override public void updateAWVWarning(boolean value, int flag) { feedback.accept(ATTR_AWVWARNING, value, flag); }
                @Override public void updateAWVGong(boolean value, int flag) { feedback.accept(ATTR_AWVGONG, value, flag); }
                @Override public void updateAWVDistanceWarning(boolean value, int flag) { feedback.accept(ATTR_AWVDISTANCEWARNING, value, flag); }
                @Override public void updateAWVWarningTimegap(int value, int flag) { feedback.accept(ATTR_AWVWARNINGTIMEGAP, value, flag); }
                @Override public void updatePASystemOnOff(boolean value, int flag) { feedback.accept(ATTR_PASYSTEMONOFF, value, flag); }
                @Override public void updatePAConfigInformation(boolean value, int flag) { feedback.accept(ATTR_PACONFIGINFORMATION, value, flag); }
                @Override public void updatePAConfigWarning(boolean value, int flag) { feedback.accept(ATTR_PACONFIGWARNING, value, flag); }
                @Override public void updatePAWarningTimegap(int value, int flag) { feedback.accept(ATTR_PAWARNINGTIMEGAP, value, flag); }
                @Override public void updateLDWHCASystemOnOff(boolean value, int flag) { feedback.accept(ATTR_LDWHCASYSTEMONOFF, value, flag); }
                @Override public void updateLDWHCAEmergencyAssist(boolean value, int flag) { feedback.accept(ATTR_LDWHCAEMERGENCYASSIST, value, flag); }
                @Override public void updateHCAToleranceLevel(int value, int flag) { feedback.accept(ATTR_HCATOLERANCELEVEL, value, flag); }
                @Override public void updateLDWWarningTime(int value, int flag) { feedback.accept(ATTR_LDWWARNINGTIME, value, flag); }
                @Override public void updateLDWOnOff(boolean value, int flag) { feedback.accept(ATTR_LDWONOFF, value, flag); }
                @Override public void updateLDWHCASportDriveRecognition(LDWHCASportDriveRecognition value, int flag) {
                    feedback.accept(ATTR_LDWHCASPORTDRIVERECOGNITION, value, flag);
                }
                @Override public void updateMKESystemOnOff(boolean value, int flag) { feedback.accept(ATTR_MKESYSTEMONOFF, value, flag); }
                @Override public void updateSWAGongState(boolean value, int flag) { feedback.accept(ATTR_SWAGONGSTATE, value, flag); }
                @Override public void updateSWAWarningTime(int value, int flag) { feedback.accept(ATTR_SWAWARNINGTIME, value, flag); }
                @Override public void updateSWAExitAssist(boolean value, int flag) { feedback.accept(ATTR_SWAEXITASSIST, value, flag); }
                @Override public void updateSWARCTA(boolean value, int flag) { feedback.accept(ATTR_SWARCTA, value, flag); }
                @Override public void updateNVSymbol(boolean value, int flag) { feedback.accept(ATTR_NVSYMBOL, value, flag); }
                @Override public void updateNVWarningTimegap(int value, int flag) { feedback.accept(ATTR_NVWARNINGTIMEGAP, value, flag); }
                @Override public void updateACCTurnAssist(ACCTurnAssist value, int flag) { feedback.accept(ATTR_ACCTURNASSIST, value, flag); }
                @Override public void updateACCEvasiveSteeringSupport(ACCEvasiveSteeringSupport value, int flag) { feedback.accept(ATTR_ACCEVASIVESTEERINGSUPPORT, value, flag); }
                @Override public void updateNVObjectDetection(NVObjectDetection value, int flag) { feedback.accept(ATTR_NVOBJECTDETECTION, value, flag); }
                @Override public void updateNVDisplay(int value, int flag) { feedback.accept(ATTR_NVDISPLAY, value, flag); }
                @Override public void updateNVZoomPanning(int value, int flag) { feedback.accept(ATTR_NVZOOMPANNING, value, flag); }
                @Override public void updateLDWHCAWarningSound(boolean enabled, int loudness, int flag) {
                    feedback.accept(ATTR_LDWHCAWARNINGSOUND, new LaneSound(enabled, loudness), flag);
                }
            }, ATTR_ACCVIEWOPTIONS, ATTR_LDWHCAVIEWOPTIONS, ATTR_SWAVIEWOPTIONS, ATTR_AWVVIEWOPTIONS,
            ATTR_PAVIEWOPTIONS, ATTR_MKEVIEWOPTIONS, ATTR_NVVIEWOPTIONS, ATTR_TSDVIEWOPTIONS, ATTR_TSDSPEEDWARNINGTHRESHOLD);

        page.choice("setACCDefaultMode", "Cruise-control distance at start", ATTR_ACCDEFAULTMODE,
            acc(ACCViewOptions::getDefaultMode), new String[]{"Preset distance", "Last used distance"},
            new int[]{ACCDEFAULTMODE_PRESELECTION, ACCDEFAULTMODE_LASTVALUE}, DSICarDriverAssistance::setACCDefaultMode);
        page.choice("setACCDrivingProgram", "Adaptive cruise-control program", ATTR_ACCDRIVINGPROGRAM,
            acc(ACCViewOptions::getDrivingProgram), new String[]{"Eco", "Comfort", "Standard", "Dynamic"},
            new int[]{ACCDRIVINGPROGRAM_ECO, ACCDRIVINGPROGRAM_COMFORT, ACCDRIVINGPROGRAM_STANDARD, ACCDRIVINGPROGRAM_DYNAMIC},
            DSICarDriverAssistance::setACCDrivingProgram, DsiAssistancePreferences::programOffered);
        // The supplier automatic-distance mapper uses the five protocol positions in this order.
        page.choice("setACCTimeGap", "Adaptive cruise-control following distance", ATTR_ACCTIMEGAP,
            acc(ACCViewOptions::getTimegap), new String[]{"Very short", "Short", "Medium", "Long", "Very long"},
            new int[]{0, 1, 2, 3, 4}, DSICarDriverAssistance::setACCTimeGap);
        page.toggle("setACCCurveAssist", "Adaptive cruise-control curve assistance", ATTR_ACCCURVEASSIST,
            acc(ACCViewOptions::getCurveAssist), DSICarDriverAssistance::setACCCurveAssist);
        Function<DsiPreferencePage.Feedback, CarViewOption> extended = acc(ACCViewOptions::getCurveAssistExtended);
        page.recordToggle("setACCCurveAssistExtended", "(ZI)V", "enabled", "Extended curve assistance", ATTR_ACCCURVEASSISTEXTENDED,
            feedback -> {
                CurveSetting setting = feedback.get(ATTR_ACCCURVEASSISTEXTENDED, CurveSetting.class);
                return setting != null && setting.hasKnownResponse() ? extended.apply(feedback) : null;
            }, CurveSetting.class, setting -> setting.enabled, (setting, enabled) -> new CurveSetting(enabled, setting.intervention),
            CurveSetting::send);
        page.recordChoice("setACCCurveAssistExtended", "(ZI)V", "response", "Extended curve assistance response", ATTR_ACCCURVEASSISTEXTENDED,
            extended, CurveSetting.class, setting -> setting.intervention, new String[]{"Slow", "Medium", "Fast"},
            new int[]{ACCCURVEASSISTINTERVENTION_SLOW, ACCCURVEASSISTINTERVENTION_MEDIUM, ACCCURVEASSISTINTERVENTION_FAST},
            (setting, value) -> new CurveSetting(setting.enabled, value), CurveSetting::send);
        page.toggle("setACCSpeedLimitAdoption", "Cruise control uses detected speed limits", ATTR_ACCSPEEDLIMITADOPTION,
            acc(ACCViewOptions::getSpeedLimitAdoption), DSICarDriverAssistance::setACCSpeedLimitAdoption);
        page.choice("setLDWSteeringWheelVibration", "Lane warning vibration strength", ATTR_LDWSTEERINGWHEELVIBRATION,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLDWSteeringWheelVibration),
            new String[]{"Low", "Medium or adaptive", "Strong"},
            new int[]{LDWSTEERINGWHEELVIBRATION_LOW, LDWSTEERINGWHEELVIBRATION_MEDIUMADAPTIVE, LDWSTEERINGWHEELVIBRATION_STRONG},
            DSICarDriverAssistance::setLDWSteeringWheelVibration);
        page.choice("setHCAInterventionStyle", "Lane assist steering vibration", ATTR_HCAINTERVENTIONSTYLE,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getHCAInterventionStyle),
            new String[]{"Torque only", "Torque and vibration"}, new int[]{HCAINTERVENTIONSTYLE_TORQUE, HCAINTERVENTIONSTYLE_TORQUEVIBRATION},
            DSICarDriverAssistance::setHCAInterventionStyle);
        page.choice("setSWABrightness", "Side Assist indicator brightness", ATTR_SWABRIGHTNESS,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getBrightness),
            new String[]{"Very dark", "Dark", "Medium", "Bright", "Very bright"},
            new int[]{SWABRIGHTNESS_VERY_DARK, SWABRIGHTNESS_DARK, SWABRIGHTNESS_MEDIUM, SWABRIGHTNESS_BRIGHT, SWABRIGHTNESS_VERY_BRIGHT},
            DSICarDriverAssistance::setSWABrightness);
        page.choice("setSWAGongVolume", "Side Assist warning volume", ATTR_SWAGONGVOLUME,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getGongVolume),
            new String[]{"Quiet", "Normal", "Loud"}, new int[]{SWAGONGVOLUME_QUIET, SWAGONGVOLUME_NORMAL, SWAGONGVOLUME_LOUD},
            DSICarDriverAssistance::setSWAGongVolume);
        page.toggle("setACCGongState", "Cruise-control warning sound", ATTR_ACCGONGSTATE,
            acc(ACCViewOptions::getGongState), DSICarDriverAssistance::setACCGongState);
        page.choice("setACCSpeedLimitOffset", "Detected speed limit offset", ATTR_ACCSPEEDLIMITOFFSET,
            acc(ACCViewOptions::getSpeedLimitOffset),
            new String[]{"Off", "Small", "Medium", "Large"},
            new int[]{ACCSPEEDLIMITOFFSET_OFF, ACCSPEEDLIMITOFFSET_SMALL, ACCSPEEDLIMITOFFSET_MEDIUM, ACCSPEEDLIMITOFFSET_LARGE}, DSICarDriverAssistance::setACCSpeedLimitOffset);
        page.toggle("setACCTrafficJamTailEndAssist", "Traffic-jam tail-end assistance", ATTR_ACCTRAFFICJAMTAILENDASSIST,
            acc(ACCViewOptions::getTrafficJamTailEndAssist), DSICarDriverAssistance::setACCTrafficJamTailEndAssist);
        page.choice("setAWVSystem", "Front Assist", ATTR_AWVSYSTEM,
            capability(ATTR_AWVVIEWOPTIONS, AWVViewOptions.class, AWVViewOptions::getSystem),
            new String[]{"Off", "On"},
            new int[]{0, 1}, DSICarDriverAssistance::setAWVSystem);
        page.toggle("setAWVWarning", "Front Assist prewarning", ATTR_AWVWARNING,
            capability(ATTR_AWVVIEWOPTIONS, AWVViewOptions.class, AWVViewOptions::getWarning), DSICarDriverAssistance::setAWVWarning);
        page.toggle("setAWVGong", "Front Assist warning sound", ATTR_AWVGONG,
            capability(ATTR_AWVVIEWOPTIONS, AWVViewOptions.class, AWVViewOptions::getGong), DSICarDriverAssistance::setAWVGong);
        page.toggle("setAWVDistanceWarning", "Front Assist distance warning", ATTR_AWVDISTANCEWARNING,
            capability(ATTR_AWVVIEWOPTIONS, AWVViewOptions.class, AWVViewOptions::getDistanceWarning), DSICarDriverAssistance::setAWVDistanceWarning);
        page.choice("setAWVWarningTimegap", "Front Assist prewarning timing", ATTR_AWVWARNINGTIMEGAP,
            capability(ATTR_AWVVIEWOPTIONS, AWVViewOptions.class, AWVViewOptions::getWarningTimegap),
            new String[]{"Off", "Late", "Medium", "Early"},
            new int[]{WARNINGTIMEGAP_OFF, WARNINGTIMEGAP_LATE, WARNINGTIMEGAP_MEDIUM, WARNINGTIMEGAP_EARLY}, DSICarDriverAssistance::setAWVWarningTimegap);
        page.toggle("setPASystemOnOff", "Pedestrian Assist", ATTR_PASYSTEMONOFF,
            capability(ATTR_PAVIEWOPTIONS, PAViewOptions.class, PAViewOptions::getPaSystemOnOff), DSICarDriverAssistance::setPASystemOnOff);
        page.toggle("setPAConfigInformation", "Pedestrian Assist information", ATTR_PACONFIGINFORMATION,
            capability(ATTR_PAVIEWOPTIONS, PAViewOptions.class, PAViewOptions::getPaConfigInformation), DSICarDriverAssistance::setPAConfigInformation);
        page.toggle("setPAConfigWarning", "Pedestrian Assist warning", ATTR_PACONFIGWARNING,
            capability(ATTR_PAVIEWOPTIONS, PAViewOptions.class, PAViewOptions::getPaConfigWarning), DSICarDriverAssistance::setPAConfigWarning);
        page.choice("setPAWarningTimegap", "Pedestrian Assist prewarning timing", ATTR_PAWARNINGTIMEGAP,
            capability(ATTR_PAVIEWOPTIONS, PAViewOptions.class, PAViewOptions::getPaWarningTimegap),
            new String[]{"Off", "Late", "Medium", "Early"},
            new int[]{WARNINGTIMEGAP_OFF, WARNINGTIMEGAP_LATE, WARNINGTIMEGAP_MEDIUM, WARNINGTIMEGAP_EARLY}, DSICarDriverAssistance::setPAWarningTimegap);
        page.toggle("setLDWHCASystemOnOff", "Combined Lane Assist system", ATTR_LDWHCASYSTEMONOFF,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaSystemOnOff), DSICarDriverAssistance::setLDWHCASystemOnOff);
        page.toggle("setLDWOnOff", "Lane departure warning", ATTR_LDWONOFF,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwOnOff), DSICarDriverAssistance::setLDWOnOff);
        page.recordToggle("setLDWHCASportDriveRecognition", "(Lorg/dsi/ifc/cardriverassistance/LDWHCASportDriveRecognition;)V",
            "enabled", "Lane Assist sporty driving recognition", ATTR_LDWHCASPORTDRIVERECOGNITION,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaSportDriveRecognition),
            LDWHCASportDriveRecognition.class, LDWHCASportDriveRecognition::isSystemState,
            (value, enabled) -> new LDWHCASportDriveRecognition(enabled), DSICarDriverAssistance::setLDWHCASportDriveRecognition);
        page.toggle("setLDWHCAEmergencyAssist", "Emergency Assist preference", ATTR_LDWHCAEMERGENCYASSIST,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaEmergencyAssist), DSICarDriverAssistance::setLDWHCAEmergencyAssist);
        page.recordToggle("setLDWHCACutCorner", "(Lorg/dsi/ifc/cardriverassistance/LDWHCACutCorner;)V",
            "enabled", "Lane Assist corner cutting recognition", ATTR_LDWHCACUTCORNER,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaCutCorner),
            LDWHCACutCorner.class, LDWHCACutCorner::isSystemState, (value, enabled) -> new LDWHCACutCorner(enabled),
            DSICarDriverAssistance::setLDWHCACutCorner);
        page.recordToggle("setLDWHCALaneChange", "(Lorg/dsi/ifc/cardriverassistance/LDWHCALaneChange;)V",
            "enabled", "Lane Assist lane change setting", ATTR_LDWHCALANECHANGE,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaLaneChange),
            LDWHCALaneChange.class, LDWHCALaneChange::isSystemState, (value, enabled) -> new LDWHCALaneChange(enabled),
            DSICarDriverAssistance::setLDWHCALaneChange);
        page.choice("setHCAToleranceLevel", "Lane Assist intervention timing", ATTR_HCATOLERANCELEVEL,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getHCAToleranceLevel),
            new String[]{"Early", "Late"},
            new int[]{HCATOLERANCELEVEL_EARLY, HCATOLERANCELEVEL_LATE}, DSICarDriverAssistance::setHCAToleranceLevel);
        page.choice("setLDWWarningTime", "Lane departure warning timing", ATTR_LDWWARNINGTIME,
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLDWWarningTime),
            new String[]{"Early", "Medium or adaptive", "Late"},
            new int[]{LDWWARNINGTIME_EARLY, LDWWARNINGTIME_MEDIUMADAPTIVE, LDWWARNINGTIME_LATE}, DSICarDriverAssistance::setLDWWarningTime);
        page.toggle("setMKESystemOnOff", "Fatigue detection", ATTR_MKESYSTEMONOFF,
            capability(ATTR_MKEVIEWOPTIONS, MKEViewOptions.class, MKEViewOptions::getSystemOnOff), DSICarDriverAssistance::setMKESystemOnOff);
        page.toggle("setSWAGongState", "Side Assist warning sound", ATTR_SWAGONGSTATE,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getGongState), DSICarDriverAssistance::setSWAGongState);
        // The supplier gets the system type from configuration and uses this attribute for the on/off state.
        page.choice("setSWASystem", "Side Assist", ATTR_SWASYSTEM,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getSystem),
            new String[]{"Off", "On"}, new int[]{0, 1}, DSICarDriverAssistance::setSWASystem);
        page.choice("setSWAWarningTime", "Side Assist warning timing", ATTR_SWAWARNINGTIME,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getWarningTime),
            new String[]{"Early", "Medium", "Late"},
            new int[]{SWAWARNINGTIME_EARLY, SWAWARNINGTIME_MEDIUM, SWAWARNINGTIME_LATE}, DSICarDriverAssistance::setSWAWarningTime);
        page.toggle("setSWAExitAssist", "Exit warning", ATTR_SWAEXITASSIST,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getExitAssist), DSICarDriverAssistance::setSWAExitAssist);
        page.toggle("setSWARCTA", "Rear cross-traffic warning", ATTR_SWARCTA,
            capability(ATTR_SWAVIEWOPTIONS, SWAViewOptions.class, SWAViewOptions::getRcta), DSICarDriverAssistance::setSWARCTA);
        page.toggle("setNVSymbol", "Night Vision warning symbol", ATTR_NVSYMBOL,
            capability(ATTR_NVVIEWOPTIONS, NVViewOptions.class, NVViewOptions::getSymbol), DSICarDriverAssistance::setNVSymbol);
        page.choice("setNVWarningTimegap", "Night Vision warning timing", ATTR_NVWARNINGTIMEGAP,
            capability(ATTR_NVVIEWOPTIONS, NVViewOptions.class, NVViewOptions::getWarningTimegap),
            new String[]{"Off", "Late", "Medium", "Early"},
            new int[]{NVWARNINGTIMEGAP_OFF, NVWARNINGTIMEGAP_LATE, NVWARNINGTIMEGAP_MEDIUM, NVWARNINGTIMEGAP_EARLY},
            DSICarDriverAssistance::setNVWarningTimegap);
        page.recordToggle("setACCTurnAssist", "(Lorg/dsi/ifc/cardriverassistance/ACCTurnAssist;)V",
            "enabled", "Front Assist turn assistance", ATTR_ACCTURNASSIST, acc(ACCViewOptions::getTurnAssist),
            ACCTurnAssist.class, ACCTurnAssist::isSystemState, (value, enabled) -> new ACCTurnAssist(enabled),
            DSICarDriverAssistance::setACCTurnAssist);
        page.recordToggle("setACCEvasiveSteeringSupport", "(Lorg/dsi/ifc/cardriverassistance/ACCEvasiveSteeringSupport;)V",
            "enabled", "Front Assist evasive steering support", ATTR_ACCEVASIVESTEERINGSUPPORT,
            acc(ACCViewOptions::getEvasiveSteeringSupport), ACCEvasiveSteeringSupport.class,
            ACCEvasiveSteeringSupport::isSystemState, (value, enabled) -> new ACCEvasiveSteeringSupport(enabled),
            DSICarDriverAssistance::setACCEvasiveSteeringSupport);
        Function<DsiPreferencePage.Feedback, CarViewOption> laneSound =
            capability(ATTR_LDWHCAVIEWOPTIONS, LDWHCAViewOptions.class, LDWHCAViewOptions::getLdwhcaWarningSound);
        page.recordToggle("setLDWHCAWarningSound", "(ZI)V", "enabled", "Lane departure warning sound",
            ATTR_LDWHCAWARNINGSOUND, feedback -> {
                LaneSound sound = feedback.get(ATTR_LDWHCAWARNINGSOUND, LaneSound.class);
                return sound != null && sound.hasKnownLoudness() ? laneSound.apply(feedback) : null;
            }, LaneSound.class, sound -> sound.enabled, (sound, enabled) -> new LaneSound(enabled, sound.loudness),
            LaneSound::send);
        page.recordChoice("setLDWHCAWarningSound", "(ZI)V", "loudness", "Lane departure warning sound volume",
            ATTR_LDWHCAWARNINGSOUND, laneSound, LaneSound.class, sound -> sound.loudness,
            new String[]{"Very quiet", "Quiet", "Medium", "Loud", "Very loud"},
            new int[]{LDWHCAWARNINGSOUND_VERYSILENT, LDWHCAWARNINGSOUND_SILENT, LDWHCAWARNINGSOUND_MEDIUM,
                LDWHCAWARNINGSOUND_LOUD, LDWHCAWARNINGSOUND_VERYLOUD},
            (sound, loudness) -> new LaneSound(sound.enabled, loudness), LaneSound::send);
        page.choice("setNVDisplay", "Night Vision display", ATTR_NVDISPLAY,
            capability(ATTR_NVVIEWOPTIONS, NVViewOptions.class, NVViewOptions::getDisplay),
            new String[]{"Instrument cluster", "Head-up display", "Infotainment"},
            new int[]{NVDISPLAY_INSTRUMENTCLUSTER, NVDISPLAY_HEADUPDISPLAY, NVDISPLAY_MMI},
            DSICarDriverAssistance::setNVDisplay, DsiAssistancePreferences::nightVisionDisplayOffered);
        page.choice("setNVZoomPanning", "Night Vision zoom and panning", ATTR_NVZOOMPANNING,
            capability(ATTR_NVVIEWOPTIONS, NVViewOptions.class, NVViewOptions::getZoomPanning),
            new String[]{"Off", "Zoom", "Zoom and panning"},
            new int[]{NVZOOMPANNING_ZOOMPANNINGOFF, NVZOOMPANNING_ZOOMON, NVZOOMPANNING_ZOOMPANNINGON},
            DSICarDriverAssistance::setNVZoomPanning, (feedback, choice) -> {
                NVConfiguration config = nightVisionConfig(feedback);
                return config != null && (choice != NVZOOMPANNING_ZOOMPANNINGON || config.panning);
            });
        String detection = "(Lorg/dsi/ifc/cardriverassistance/NVObjectDetection;)V";
        page.recordToggle("setNVObjectDetection", detection, "animals", "Night Vision animal detection",
            ATTR_NVOBJECTDETECTION, feedback -> nightVisionDetection(feedback, true),
            NVObjectDetection.class, NVObjectDetection::isAnimalDetection,
            (value, enabled) -> new NVObjectDetection(enabled, value.pedestrianDetection),
            DSICarDriverAssistance::setNVObjectDetection);
        page.recordToggle("setNVObjectDetection", detection, "pedestrians", "Night Vision pedestrian detection",
            ATTR_NVOBJECTDETECTION, feedback -> nightVisionDetection(feedback, false),
            NVObjectDetection.class, NVObjectDetection::isPedestrianDetection,
            (value, enabled) -> new NVObjectDetection(value.animalDetection, enabled),
            DSICarDriverAssistance::setNVObjectDetection);
        page.recordToggle("setTSDRoadSignFilter", "(Lorg/dsi/ifc/cardriverassistance/TSDRoadSignFilter;)V",
            "trailer", "Show trailer-related road signs", ATTR_TSDROADSIGNFILTER,
            capability(ATTR_TSDVIEWOPTIONS, TSDViewOptions.class, TSDViewOptions::getRoadSignFilter),
            TSDRoadSignFilter.class, TSDRoadSignFilter::isTrailerLimits, (value, enabled) -> new TSDRoadSignFilter(enabled),
            DSICarDriverAssistance::setTSDRoadSignFilter);
        page.toggle("setTSDSpeedWarningAcoustics", "Traffic-sign speed warning sound", ATTR_TSDSPEEDWARNINGACOUSTICS,
            feedback -> {
                TSDViewOptions view = feedback.get(ATTR_TSDVIEWOPTIONS, TSDViewOptions.class);
                Boolean thresholdActive = feedback.get(ATTR_TSDSPEEDWARNINGTHRESHOLD, Boolean.class);
                return view != null && Boolean.TRUE.equals(thresholdActive) ? view.getSpeedWarnAcoustics() : null;
            }, DSICarDriverAssistance::setTSDSpeedWarningAcoustics);
        return page;
    }

    private static NVConfiguration nightVisionConfig(DsiPreferencePage.Feedback feedback) {
        NVViewOptions view = feedback.get(ATTR_NVVIEWOPTIONS, NVViewOptions.class);
        return view == null ? null : view.configuration;
    }

    private static boolean nightVisionDisplayOffered(DsiPreferencePage.Feedback feedback, int display) {
        NVConfiguration config = nightVisionConfig(feedback);
        if (config == null) return false;
        switch (display) {
            case NVDISPLAY_INSTRUMENTCLUSTER: return config.installationKombiDisplay;
            case NVDISPLAY_HEADUPDISPLAY: return config.installationHUDDisplay;
            case NVDISPLAY_MMI: return config.installationMMIDisplay;
            default: return false;
        }
    }

    private static CarViewOption nightVisionDetection(DsiPreferencePage.Feedback feedback, boolean animals) {
        NVViewOptions view = feedback.get(ATTR_NVVIEWOPTIONS, NVViewOptions.class);
        if (view == null || view.configuration == null) return null;
        boolean installed = animals ? view.configuration.animalDetection : view.configuration.pedestrianDetection;
        return installed ? view.getObjectDetection() : null;
    }

    private static final class LaneSound {
        final boolean enabled;
        final int loudness;

        LaneSound(boolean enabled, int loudness) {
            this.enabled = enabled;
            this.loudness = loudness;
        }

        boolean hasKnownLoudness() {
            return loudness >= LDWHCAWARNINGSOUND_VERYSILENT && loudness <= LDWHCAWARNINGSOUND_VERYLOUD;
        }

        static void send(DSICarDriverAssistance service, LaneSound value) {
            service.setLDWHCAWarningSound(value.enabled, value.loudness);
        }
    }

    private static Function<DsiPreferencePage.Feedback, CarViewOption> acc(Function<ACCViewOptions, CarViewOption> getter) {
        return capability(ATTR_ACCVIEWOPTIONS, ACCViewOptions.class, getter);
    }

    private static boolean programOffered(DsiPreferencePage.Feedback feedback, int program) {
        ACCViewOptions view = feedback.get(ATTR_ACCVIEWOPTIONS, ACCViewOptions.class);
        if (view == null || view.configuration == null || view.configuration.drivingPrograms == null) return false;
        ACCAvailableDrivingPrograms programs = view.configuration.drivingPrograms;
        switch (program) {
            case ACCDRIVINGPROGRAM_ECO: return programs.eco;
            case ACCDRIVINGPROGRAM_COMFORT: return programs.comfort;
            case ACCDRIVINGPROGRAM_STANDARD: return programs.standard;
            case ACCDRIVINGPROGRAM_DYNAMIC: return programs.dynamic;
            default: return false;
        }
    }

    private static final class CurveSetting {
        final boolean enabled;
        final int intervention;

        CurveSetting(boolean enabled, int intervention) {
            this.enabled = enabled;
            this.intervention = intervention;
        }

        boolean hasKnownResponse() {
            return intervention == ACCCURVEASSISTINTERVENTION_SLOW || intervention == ACCCURVEASSISTINTERVENTION_MEDIUM
                || intervention == ACCCURVEASSISTINTERVENTION_FAST;
        }

        static void send(DSICarDriverAssistance service, CurveSetting setting) {
            if (!setting.hasKnownResponse()) throw new IllegalStateException("Curve assistance response is unknown");
            service.setACCCurveAssistExtended(setting.enabled, setting.intervention);
        }
    }
}
