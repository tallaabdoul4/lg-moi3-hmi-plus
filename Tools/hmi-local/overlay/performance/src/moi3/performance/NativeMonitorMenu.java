package moi3.performance;

import java.lang.reflect.Method;

/** Optional monitor model for the same native list used by Expert settings. */
final class NativeMonitorMenu implements NativeExpertMenu.Model {
    static final String GROUP = "data-monitor";
    private final Method open;
    private Object monitor;
    private String[][] rows = new String[0][];
    private String scope="",group="";
    private String[] scopes=new String[0],groups=new String[0];
    private int revision;
    private NativeMonitorKeyboard keyboard;

    static NativeMonitorMenu create() {
        try { return new NativeMonitorMenu(Class.forName("moi3.datamonitor.DataMonitor").getMethod("openSettingsMonitor")); }
        catch (ReflectiveOperationException | LinkageError absent) { return null; }
    }

    private NativeMonitorMenu(Method open) { this.open = open; }
    void keyboard(NativeMonitorKeyboard value) { keyboard = value; }
    private Object invoke(String name, Class<?>[] types, Object... args) {
        if (monitor == null) return null;
        try { return monitor.getClass().getMethod(name, types).invoke(monitor, args); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Data monitor " + name, failure); }
    }
    private Object invoke(String name) { return invoke(name, new Class<?>[0]); }

    public void open(String group) {
        close();
        pollEntries();
        revision++;
    }
    private void connect() {
        try { monitor = open.invoke(null); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Data monitor unavailable", failure); }
    }
    public void close() {
        if (keyboard != null) keyboard.dismiss();
        invoke("close");
        monitor = null;
        rows = new String[0][];
        scope=group="";
        scopes=groups=new String[0];
    }
    public boolean back() {
        if (keyboard != null && keyboard.isOpen()) {
            keyboard.dismiss();
            invoke("searching", new Class<?>[]{boolean.class}, false);
            return true;
        }
        boolean result = Boolean.TRUE.equals(invoke("back"));
        if (result) { pollEntries(); revision++; }
        return result;
    }
    public String title() { return monitor == null ? "Data monitor" : (String)invoke("title"); }
    public void pollEntries() {
        if(monitor==null)connect();
        String[][] next = monitor == null ? new String[][]{{"Data catalogue loading", "", "false"}} : (String[][])invoke("rows");
        if (next.length != rows.length) revision++;
        rows = next;
        if(monitor!=null){
            String nextScope=(String)invoke("scope");
            String nextGroup=(String)invoke("group");
            if(!nextScope.equals(scope)){
                scope=nextScope;
                scopes=(String[])invoke("scopeOptions");
                groups=(String[])invoke("groupOptions");
                revision++;
            }
            if(!nextGroup.equals(group)){group=nextGroup;revision++;}
        }
    }
    public int revision() { return revision; }
    public void visibleRows(int[] indices) { invoke("visibleRows", new Class<?>[]{int[].class}, indices); }
    public int rowCount() { return rows.length; }
    public NativeExpertMenu.Entry entry(int index) {
        String[] row = rows[index];
        boolean action=Boolean.parseBoolean(row[2]);
        return new NativeExpertMenu.Entry(row[0], row[1], action, false, !action);
    }
    public void activate(int index) {
        if (monitor == null) return;
        if (index == 0 && "Data monitor".equals(title())) {
            if (keyboard == null) return;
            invoke("searching", new Class<?>[]{boolean.class}, true);
            keyboard.open((String)invoke("query"), query -> {
                invoke("search", new Class<?>[]{String.class}, query);
                pollEntries(); revision++;
            });
        } else {
            invoke("activate", new Class<?>[]{int.class}, index);
            pollEntries(); revision++;
        }
    }
    private boolean listing(){return monitor!=null&&"Data monitor".equals(title());}
    public int choiceCount() { return listing()?scopes.length:0; }
    public NativeExpertMenu.Entry choice() { return new NativeExpertMenu.Entry("Scope",scope,true,false); }
    public NativeExpertMenu.Entry option(int index) { return new NativeExpertMenu.Entry(scopes[index],"",true,scope.equals(scopes[index])); }
    public void chooseDraft(int index) {
        if(index<0||index>=choiceCount()||scope.equals(scopes[index]))return;
        invoke("selectScope",new Class<?>[]{String.class},scopes[index]);
        pollEntries();revision++;
    }
    int groupChoiceCount(){return listing()?groups.length:0;}
    NativeExpertMenu.Entry groupChoice(){return new NativeExpertMenu.Entry("Group",group,true,false);}
    NativeExpertMenu.Entry groupOption(int index){return new NativeExpertMenu.Entry(groups[index],"",true,group.equals(groups[index]));}
    void chooseGroup(int index){
        if(index<0||index>=groupChoiceCount()||group.equals(groups[index]))return;
        invoke("selectGroup",new Class<?>[]{String.class},groups[index]);
        pollEntries();revision++;
    }
    public int sliderCount() { return 0; }
    public NativeExpertMenu.Entry slider(int index) { return null; }
    public int sliderMax() { return 0; }
    public int sliderValue(int index) { return 0; }
    public void draftSlider(int index, int value) { }
}
