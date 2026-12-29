package moi3.expert.dsi;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import moi3.expert.Control;
import moi3.expert.RangeControl;
import moi3.expert.RgbControl;
import moi3.expert.ambience.AmbienceControls;
import moi3.expert.cockpit.CockpitControls;
import moi3.expert.vehicle.VehicleControls;

/** Generated DSI declarations with editors for reviewed preference contracts. */
public final class DsiCatalogueControls {
    private static final String KOMBI = "org.dsi.ifc.carkombi.DSICarKombi";
    private static final String CLIMATE = "org.dsi.ifc.caraircondition.DSICarAirCondition";
    private static final String LIGHT = "org.dsi.ifc.carlight.DSICarLight";
    private static final String COMFORT = "org.dsi.ifc.carcomfort.DSICarComfort";
    private static final String DRIVING = "org.dsi.ifc.cardrivingcharacteristics.DSICarDrivingCharacteristics";
    private static final Map<String, DsiPreferencePage<?, ?>> DIRECT_PAGES = directPages();
    private static final Map<String, String[]> EDITORS = new HashMap<>();
    private static List<Control> controls;
    private static String activeDomain = "";
    private static DsiPreferencePage<?, ?> direct;

    static {
        bind(KOMBI, "setHUDSystemOnOff", "(Z)V", "hud.on");
        bind(KOMBI, "setHUDBrightness", "(B)V", "hud.brightness");
        bind(KOMBI, "setHUDHeightAdjustment", "(B)V", "hud.height");
        bind(KOMBI, "setHUDRotationAdjustment", "(I)V", "hud.rotation");
        bind(KOMBI, "setHUDColour", "(II)V", "hud.colour", "hud.colourDesign");
        bind(KOMBI, "setHUDAutoSkinSwitch", "(Z)V", "hud.autoSkin");
        bind(KOMBI, "setHUDPresets", "(II)V", "hud.preset");
        bind(KOMBI, "setHUDContent", kombiRecord("HUDContent"),
            "hud.content.speed", "hud.content.warning", "hud.content.roadsign", "hud.content.rgi",
            "hud.content.navInfo", "hud.content.infoList", "hud.content.telephone",
            "hud.content.efficiencyAssist", "hud.content.sds");
        bind(KOMBI, "setHUDCollectiveTopics", kombiRecord("HUDCollectiveTopics"),
            "hud.overlay.acc", "hud.overlay.roadsign", "hud.overlay.rgi", "hud.overlay.efficiencyAssist");
        bind(KOMBI, "setDCBrightness", "(I)V", "dc.brightness");
        bind(KOMBI, "setDCVolume", "(I)V", "dc.volume");
        bind(KOMBI, "setDCDisplayViewConfiguration", kombiRecord("DCDisplayViewConfiguration"), "dc.layout");
        bind(KOMBI, "setDCLEDConfiguration", "(Z)V", "dc.led");
        bind(KOMBI, "setDCAdditionalInstrumentSetup", kombiRecord("DCAdditionalInstrument"),
            "dc.instrument.instrumentOnOff", "dc.instrument.light", "dc.instrument.time");
        bind(KOMBI, "setDCAdditionalInstrument2Setup", kombiRecord("DCAdditionalInstrument2"),
            "dc.instrument2.instrumentOnOff", "dc.instrument2.digitalClock", "dc.instrument2.analogClock",
            "dc.instrument2.compass", "dc.instrument2.navigation");
        bind(KOMBI, "setDCDisplay1MainSelection", kombiRecord("DCMainItems"), "dc.main1");
        bind(KOMBI, "setDCDisplay2MainSelection", kombiRecord("DCMainItems"), "dc.main2");
        bind(KOMBI, "setDCDisplay3MainSelection", kombiRecord("DCMainItems"), "dc.main3");
        bind(KOMBI, "setDCActiveDisplayPreset", "(I)V", "dc.preset");
        bind(KOMBI, "setBCDigitalSpeed", "(Z)V", "mfa.digitalSpeed");
        bind(KOMBI, "setBCOilTemperature", "(Z)V", "mfa.oilTemperature");
        bind(KOMBI, "setBCLifeTipsDisplay", "(Z)V", "mfa.ecoTips");
        bind(KOMBI, "setBCVzaMFA", "(Z)V", "mfa.signAssist");
        bind(KOMBI, "setBCConsumerDisplay", "(Z)V", "mfa.ecoComfort");
        bind(KOMBI, "setBCAstaMFA", "(Z)V", "mfa.towBarLoad");

        bind(CLIMATE, "setAirconIndirectVentilation", "(Z)V", "climate.indirect");
        bind(CLIMATE, "setAirconFrontWindowHeaterAuto", "(Z)V", "climate.windowAuto");

        // The supplier ambience controller translates these ASL requests to the matching DSI setters.
        bind(LIGHT, "setIntLightAmbientLightColor", "(Lorg/dsi/ifc/carlight/IntLightRGBValues;)V",
            "ambience.ambient.rgb", "ambience.ambient.palette");
        bind(LIGHT, "setIntLightContourLightColor", "(Lorg/dsi/ifc/carlight/IntLightRGBValues;)V",
            "ambience.contour.rgb", "ambience.contour.palette");
        bind(LIGHT, "setIntLightActiveProfile", "(I)V", "ambience.profile", "ambience.mode");
        bind(LIGHT, "setIntLightActiveScheme", "(I)V", "ambience.scheme");
        String[] areas = new String[18];
        for (int i = 0; i < areas.length; i++) areas[i] = "ambience.brightness." + (i + 1);
        bind(LIGHT, "setIntLightIlluminationSet", "(II)V", areas);

        bind(COMFORT, "setMirrorFolding", "(Z)V", "comfort.mirrorFold");
        bind(COMFORT, "setMirrorLowering", "(Z)V", "comfort.mirrorLower");
        bind(COMFORT, "setMirrorSyncAdjust", "(Z)V", "comfort.mirrorSync");
        bind(COMFORT, "setMirrorDimming", "(Z)V", "comfort.mirrorDimming");
        bind(COMFORT, "setMirrorHeating", "(Z)V", "comfort.mirrorHeating");
        bind(COMFORT, "setDoorLockingAutoLock", "(I)V", "comfort.autoLock");
        bind(COMFORT, "setDoorLockingAutoUnlock", "(Z)V", "comfort.autoUnlock");
        bind(COMFORT, "setDoorLockingRainClosing", "(Z)V", "comfort.rainClosing");
        bind(COMFORT, "setDoorLockingWindowAutoClose", "(Z)V", "comfort.windowAutoClose");
        bind(COMFORT, "setDoorLockingKeyless", "(Z)V", "comfort.keyless");
        bind(COMFORT, "setDoorLockingBootOpen", "(Z)V", "comfort.easyOpen");

        bind(DRIVING, "setCharismaActiveProfile", "(I)V", "drivemode.profile");
        bind(DRIVING, "setCharismaHybridSport", "(Z)V", "drivemode.hybridSport");
    }

    private static String kombiRecord(String type) { return "(Lorg/dsi/ifc/carkombi/" + type + ";)V"; }

    private static void bind(String owner, String method, String descriptor, String... ids) {
        EDITORS.put(owner + "." + method + descriptor, ids);
    }

    public static synchronized List<Control> controls() {
        if (controls == null) controls = Collections.unmodifiableList(load());
        return controls;
    }

    public static List<Control> sections() {
        return sections(false);
    }

    public static List<Control> inventorySections() {
        return sections(true);
    }

    private static List<Control> sections(boolean inventory) {
        Map<String,Integer> counts = new TreeMap<>();
        int unbound = 0;
        for (Control control : controls()) {
            Entry entry = (Entry)control;
            boolean reviewed = hasEditor(entry);
            if (!reviewed) unbound++;
            if (reviewed != inventory) counts.merge(entry.domain, 1, Integer::sum);
        }
        List<Control> result = new ArrayList<>();
        for (Map.Entry<String,Integer> section : counts.entrySet()) result.add(new Section(section.getKey(), section.getValue()));
        if (!inventory && unbound > 0) result.add(new Section("dsi.inventory", "Inventory only", unbound));
        return result;
    }

    private static boolean hasEditor(Entry entry) {
        DsiPreferencePage<?, ?> page = DIRECT_PAGES.get(entry.domain);
        return EDITORS.containsKey(entry.signature) || page != null && page.hasControls(entry.signature);
    }

    public static List<Control> inventory(String domain) {
        List<Control> result = new ArrayList<>();
        for (Control control : controls()) {
            Entry entry = (Entry)control;
            if (entry.domain.equals(domain) && !hasEditor(entry)) result.add(entry);
        }
        return result;
    }

    public static List<Control> controls(String domain) {
        close();
        direct = DIRECT_PAGES.get(domain);
        if (direct != null) direct.tick();
        Map<String, Control> adapters = new HashMap<>();
        for (Control control : open(domain)) adapters.put(control.id(), control);
        List<Control> result = new ArrayList<>();
        for (Control control : controls()) {
            Entry entry = (Entry)control;
            if (!entry.domain.equals(domain)) continue;
            List<Control> preferences = direct == null ? Collections.emptyList() : direct.controls(entry.signature);
            if (!preferences.isEmpty()) {
                for (Control preference : preferences) result.add(new Editor(entry, preference));
                continue;
            }
            String[] ids = EDITORS.get(entry.signature);
            if (ids != null) {
                for (String id : ids) {
                    Control adapter = adapters.get(id);
                    if (adapter instanceof RgbControl && id.endsWith(".rgb")) {
                        result.add(new RgbEditor(entry, (RgbControl)adapter));
                    } else if (adapter instanceof RangeControl) {
                        result.add(new RangeEditor(entry, adapter));
                    } else if (adapter != null) {
                        result.add(new Editor(entry, adapter));
                    }
                }
            }
        }
        return result;
    }

    private static DSIProxy proxy() { return DSIProxyFactory.getDSIProxyAPI().getDSIProxy(); }

    private static Map<String, DsiPreferencePage<?, ?>> directPages() {
        Map<String, DsiPreferencePage<?, ?>> pages = new HashMap<>();
        pages.put("caraircondition", DsiPreferencePages.climate(DsiCatalogueControls::proxy));
        pages.put("carauxheatercooler", DsiAdditionalPreferences.auxiliaryClimate(DsiCatalogueControls::proxy));
        pages.put("carcomfort", DsiAdditionalPreferences.comfort(DsiCatalogueControls::proxy));
        pages.put("cardriverassistance", DsiAssistancePreferences.controls(DsiCatalogueControls::proxy));
        pages.put("cardrivingcharacteristics", DsiDrivingPreferences.controls(DsiCatalogueControls::proxy));
        pages.put("careco", DsiAdditionalPreferences.eco(DsiCatalogueControls::proxy));
        pages.put("carhybrid", DsiPreferencePages.charging(DsiCatalogueControls::proxy));
        pages.put("carkombi", DsiPreferencePages.tripComputer(DsiCatalogueControls::proxy));
        pages.put("carlight", DsiPreferencePages.lights(DsiCatalogueControls::proxy));
        pages.put("carparkingsystem", DsiAdditionalPreferences.parking(DsiCatalogueControls::proxy));
        pages.put("carseat", DsiPreferencePages.seats(DsiCatalogueControls::proxy));
        pages.put("cartimeunitslanguage", DsiPreferencePages.units(DsiCatalogueControls::proxy));
        return pages;
    }

    private static List<Control> open(String domain) {
        activeDomain = domain;
        switch (domain) {
            case "carkombi":
                List<Control> cockpit = new ArrayList<>(CockpitControls.controls());
                cockpit.addAll(VehicleControls.controls());
                return cockpit;
            case "caraircondition":
                VehicleControls.activate("climate");
                return VehicleControls.controls();
            case "carlight": return AmbienceControls.controls();
            case "carcomfort":
            case "cardrivingcharacteristics": return VehicleControls.controls();
            default: return Collections.emptyList();
        }
    }

    public static void tick() {
        if (direct != null) direct.tick();
        switch (activeDomain) {
            case "carkombi": CockpitControls.tick(); break;
            case "caraircondition": VehicleControls.tick(); break;
            case "carlight": AmbienceControls.tick(); break;
        }
    }

    public static void close() {
        if (direct != null) {
            direct.close();
            direct = null;
        }
        String domain = activeDomain;
        activeDomain = "";
        switch (domain) {
            case "carkombi": CockpitControls.close(); break;
            case "caraircondition": VehicleControls.close(); break;
            case "carlight": AmbienceControls.close(); break;
        }
    }

    private static List<Control> load() {
        InputStream stream = DsiCatalogueControls.class.getResourceAsStream("/moi3/expert/dsi-setters.tsv");
        if (stream == null) throw new IllegalStateException("Embedded DSI setter catalogue is missing");
        List<Control> result = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split("\\t", -1);
                if (fields.length >= 6 && "DSI".equals(fields[1])) result.add(new Entry(result.size(), fields[2], fields[3], fields[4], fields[5]));
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read embedded DSI setter catalogue", failure);
        }
        Collections.sort(result, (left, right) -> ((Entry)left).sortKey.compareTo(((Entry)right).sortKey));
        return result;
    }

    private static final class Entry implements Control {
        private final String id, label, signature, setter, sortKey, domain;
        Entry(int index, String domain, String owner, String method, String descriptor) {
            this.domain = domain;
            id = "dsi." + domain + "." + index;
            String simple = owner.substring(owner.lastIndexOf('.') + 1);
            setter = simple + "." + method;
            label = domain + " | " + setter;
            signature = owner + "." + method + descriptor;
            sortKey = domain.toLowerCase(Locale.ROOT) + "\u0000" + owner.toLowerCase(Locale.ROOT) + "\u0000" + method.toLowerCase(Locale.ROOT) + "\u0000" + descriptor;
        }
        public String id() { return id; }
        public String label() { return label; }
        public String[] options() { return new String[0]; }
        public int selected() { return -1; }
        public boolean available() { return false; }
        public String status() { return signature + " | Inventory only; no reviewed argument adapter/readback"; }
        public void select(int index) { throw new IllegalStateException("Inventory-only DSI setter"); }
    }

    private static class Editor implements Control {
        private final Entry entry;
        private final Control adapter;

        Editor(Entry entry, Control adapter) { this.entry = entry; this.adapter = adapter; }
        public String id() { return entry.id() + "." + adapter.id(); }
        public String label() { return adapter.label() + " | " + entry.setter; }
        public String[] options() { return adapter.options(); }
        public int selected() { return adapter.selected(); }
        public boolean available() { return adapter.available(); }
        public String status() { return adapter.status(); }
        public void select(int index) { adapter.select(index); }
        public void select(int index, String[] displayedOptions) { adapter.select(index, displayedOptions); }
    }

    private static final class RgbEditor extends Editor implements RgbControl {
        private final RgbControl rgb;

        RgbEditor(Entry entry, RgbControl rgb) { super(entry, rgb); this.rgb = rgb; }
        public int color() { return rgb.color(); }
        public void sendColor(int color) { rgb.sendColor(color); }
    }

    private static final class RangeEditor extends Editor implements RangeControl {
        RangeEditor(Entry entry, Control adapter) { super(entry, adapter); }
    }

    private static final class Section implements Control {
        private final String id, label, status;
        Section(String domain, int count) { this("dsi.section." + domain, domain, count); }
        Section(String id, String label, int count) {
            this.id = id;
            this.label = label;
            status = count + " setter" + (count == 1 ? "" : "s");
        }
        public String id() { return id; }
        public String label() { return label; }
        public String[] options() { return new String[0]; }
        public int selected() { return -1; }
        public boolean available() { return false; }
        public String status() { return status; }
        public void select(int index) { throw new IllegalStateException("DSI section row"); }
    }
}
