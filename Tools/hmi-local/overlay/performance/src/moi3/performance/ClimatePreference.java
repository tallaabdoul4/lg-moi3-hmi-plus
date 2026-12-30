package moi3.performance;

/** Use the same asynchronous, atomic enabled=true/false store as the other vehicle settings. */
final class ClimatePreference {
    private static final StartStopPreference store=new StartStopPreference(
        StartStopPreference.file().resolveSibling("full-link-climate.properties"));
    private ClimatePreference(){}
    static boolean enabled(){return store.loaded() && store.enabled();}
    static boolean available(){return store.loaded() && !store.saving();}
    static void toggle(){
        if(available())store.save(!enabled());
    }
}
