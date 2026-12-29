package moi3.datamonitor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Read-only data for the native settings page. */
public final class MonitorSettings {
    private final Catalog catalog;
    private final MonitorBrowser browser;
    private String detailId;
    private Catalog.Entry detailEntry;
    private boolean open, searching;
    private int[] visibleRows = new int[0];
    private List<Catalog.Entry> displayedEntries = new ArrayList<>();
    private List<String> displayedIds = new ArrayList<>();
    private int controlsStart;

    MonitorSettings(Catalog catalog, MonitorBrowser browser) {
        this.catalog = catalog;
        this.browser = browser;
    }

    public void open() {
        open = true;
        searching = false;
        browser.pageSize(20);
        back();
    }

    public void close() {
        open = false;
        searching = false;
        browser.pageSize(10);
        back();
    }

    public boolean back() {
        if (searching) { searching = false; return true; }
        if (detailId == null) return false;
        detailId = null;
        detailEntry = null;
        visibleRows = new int[0];
        return true;
    }

    public String query() { return browser.query(); }
    public String scope() { return browser.scope(); }
    public String group() { return browser.group(); }
    public String[] scopeOptions() { return browser.scopes(); }
    public String[] groupOptions() {
        return "Core".equals(browser.scope()) ? new String[]{"All"} : browser.groups().toArray(new String[0]);
    }
    public void selectScope(String scope) { visibleRows = new int[0]; browser.scope(scope); }
    public void selectGroup(String group) { visibleRows = new int[0]; browser.selectGroup(group); }
    public void searching(boolean value) { searching = value; visibleRows = new int[0]; }
    public void search(String value) { browser.search(value); searching = false; }
    public void visibleRows(int[] indices) { visibleRows = indices.clone(); }
    public String title() { return detailId == null ? "Data monitor" : "Signal details"; }
    public boolean openPage() { return open; }
    boolean showingReadings() { return open && !searching; }

    private Catalog.Entry entry(int index, SignalBook book) {
        return "Core".equals(browser.scope()) ? null : browser.entry(index, book);
    }

    private SignalBook.Signal signal(int index, SignalBook book) {
        if ("Core".equals(browser.scope())) return book.core().get(index);
        Catalog.Entry declaration = entry(index, book);
        return declaration == null ? null : book.signal(declaration.id);
    }

    private static String[] row(String label, String value, boolean action) {
        return new String[]{label, value, Boolean.toString(action)};
    }

    private static String listValue(SignalBook.Signal signal, long now) {
        if (signal == null || "--".equals(signal.raw)) return "";
        String state = signal.state(now);
        if ("STALE".equals(state) || "INVALID".equals(state) || "UNSUPPORTED".equals(state) || "CACHED".equals(state)) return "";
        return signal.raw + ("?".equals(signal.unit) ? "" : " " + signal.unit);
    }

    private static String listSource(Catalog.Entry declaration, SignalBook.Signal signal) {
        if(declaration==null)return signal==null?"":signal.source;
        String owner=declaration.owner;
        if(owner.startsWith("de.")||owner.startsWith("org.")||owner.startsWith("com.")||owner.startsWith("generated."))
            owner=owner.substring(owner.lastIndexOf('.')+1);
        return declaration.layer+" / "+declaration.domain+(owner.isEmpty()?"":" · "+owner);
    }

    public String[][] rows() {
        SignalBook book = DataMonitor.settingsBook();
        long now = VehicleSources.now();
        List<String[]> rows = new ArrayList<>();
        if (detailId != null) {
            SignalBook.Signal signal = book.signal(detailId);
            rows.add(row("Signal", detailEntry == null ? signal == null ? detailId : signal.name : detailEntry.name, false));
            rows.add(row("Value", signal == null ? "--" : signal.raw, false));
            rows.add(row("Unit", signal == null ? "?" : signal.unit, false));
            rows.add(row("State", signal == null ? catalog.wiring(detailEntry) : signal.state(now), false));
            rows.add(row("Age", signal == null ? "--" : signal.age(now), false));
            rows.add(row("Count", signal == null ? "0" : String.valueOf(signal.count), false));
            rows.add(row("Min / max", signal == null ? "--" : signal.range(), false));
            rows.add(row("Source", signal == null ? detailEntry.layer + "." + detailEntry.domain : signal.source, false));
            rows.add(row("Identifier", detailId, false));
            if (detailEntry != null) {
                rows.add(row("Layer", detailEntry.layer, false));
                rows.add(row("Domain", detailEntry.domain, false));
                rows.add(row("Member kind", detailEntry.kind, false));
                rows.add(row("Owner", detailEntry.owner, false));
                rows.add(row("Type", detailEntry.type, false));
                rows.add(row("Location", detailEntry.location, false));
            } else if (signal != null) rows.add(row("Type", signal.type, false));
            rows.add(row("Flags", signal == null ? "Declaration only" : signal.flags, false));
            rows.add(row("Data source", DataMonitor.settingsOrigin(), false));
        } else {
            displayedEntries = new ArrayList<>();
            displayedIds = new ArrayList<>();
            rows.add(row("Find", browser.query(), true));
            for (int i = 0; i < Math.min(browser.pageSize(), browser.total(book) - browser.offset(book)); i++) {
                Catalog.Entry declaration = entry(i, book);
                SignalBook.Signal signal = signal(i, book);
                displayedEntries.add(declaration);
                displayedIds.add(signal == null ? declaration.id : signal.id);
                String value=listValue(signal,now),source=listSource(declaration,signal);
                rows.add(row(signal == null ? declaration.name : signal.name, source+(value.isEmpty()?"":"\n"+value), true));
            }
            if(displayedIds.isEmpty())rows.add(row("No matching signals", "", false));
            controlsStart=rows.size();
            rows.add(row("Previous page", (browser.page()+1) + " / " + browser.pages(book), true));
            rows.add(row("Next page", browser.total(book) + " matches", true));
        }
        return rows.toArray(new String[0][]);
    }

    public void activate(int index) {
        if (detailId != null || index == 0) return;
        visibleRows = new int[0];
        SignalBook book = DataMonitor.settingsBook();
        if (index == controlsStart) browser.move(-1, book);
        else if (index == controlsStart+1) browser.move(1, book);
        else if (index > 0 && index - 1 < displayedIds.size()) {
            detailEntry = displayedEntries.get(index - 1);
            detailId = displayedIds.get(index - 1);
        }
    }

    List<Catalog.Entry> visibleEntries(SignalBook book) {
        if (detailId != null) return detailEntry == null ? java.util.Collections.emptyList() : java.util.Collections.singletonList(detailEntry);
        List<Catalog.Entry> result = new ArrayList<>();
        for (int index : visibleRows) if (index >= 1 && index - 1 < displayedEntries.size()) {
            Catalog.Entry declaration = displayedEntries.get(index - 1);
            if (declaration != null) result.add(declaration);
        }
        return result;
    }

    Set<String> visibleIds(SignalBook book) {
        if (detailId != null) return java.util.Collections.singleton(detailId);
        Set<String> result = new HashSet<>();
        for (int index : visibleRows) if (index >= 1 && index - 1 < displayedIds.size()) {
            result.add(displayedIds.get(index - 1));
        }
        return result;
    }
}
