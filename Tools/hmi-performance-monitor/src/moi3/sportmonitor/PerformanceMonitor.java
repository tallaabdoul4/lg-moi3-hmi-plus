package moi3.sportmonitor;

import moi3.i18n.HmiLanguage;
import moi3.datamonitor.*;
import de.vw.mib.app.framework.AppDefinition;
import de.vw.mib.app.internal.AppSystemServices;
import de.vw.mib.sm.internal.StatemachineServices;
import de.vw.mib.hmi.internal.CommonHmiServices;
import de.vw.mib.event.HMIEvent;
import de.vw.mib.event.TouchEvent;
import de.vw.mib.widgets.Container;
import de.vw.mib.widgets.controller.AbstractWidgetController;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.params.ContainerParams;
import de.vw.mib.widgets.ui.ContainerUI;
import java.util.*;
/** Independently installed native CarDesktop hosted screen. */
public final class PerformanceMonitor {
 static String text(String key){return HmiLanguage.text("sportmonitor",key);}
 private static final String APP="Moi3SportMonitor";
 private static final MonitorState state=new MonitorState();
 private static boolean shown,renderedCurrent;private static String[] demandCurrent=new String[0];
 public static Map<String,String> snapshot(){Map<String,String> out=new LinkedHashMap<String,String>();out.put("shown",Boolean.toString(shown));out.put("rendered",Boolean.toString(renderedCurrent));out.put("menu.active",Boolean.toString(DataMonitor.hostedEntryActive(3)));out.put("background.bitmap","module:2139");out.put("menu.registration",DataMonitor.hostedEntryStage(3));
   for(int c=0;c<3;c++){out.put("selected."+c,Integer.toString(state.selected(c)));out.put("label."+c,MonitorState.NAMES[state.selected(c)]);}out.put("demand",Arrays.toString(demandCurrent));Gate gate=(Gate)CarScreens.gate(APP);if(gate!=null){out.putAll(gate.lifecycleSnapshot());gate.signalTestSnapshot(out);}return Collections.unmodifiableMap(out);
 }
 private static final Runnable fastRefresh=new Runnable(){public void run(){NativeCarScreenGate g=CarScreens.gate(APP);if(g!=null&&shown)g.refresh();}};
 public static void tick()throws Exception{
  HmiLanguage.tick();
  DataMonitor.configureHostedEntry(3,text("menu"),1122,APP);
  NativeCarScreenGate gate=CarScreens.gate(APP);shown=gate!=null&&gate.visible();
  if(shown)gate.refresh();
  FastTick.want(shown,fastRefresh);
  boolean eligible=shown&&!DataMonitor.screenOpen();
  if(eligible&&!DataMonitor.externalSelected(APP))DataMonitor.selectExternalScreen(APP);
  renderedCurrent=eligible&&gate.rendered();demandCurrent=renderedCurrent?gate.demand():new String[0];
  if(!shown)DataMonitor.dismissExternalScreen(APP);
  DataMonitor.externalScreen(APP,renderedCurrent,demandCurrent);
 }
 public static final class Gate extends NativeCarScreenGate {
  private PerformanceScreen screen;
  public Gate(AppDefinition app,AppSystemServices system,StatemachineServices sm,CommonHmiServices common){super(app,system,sm,common,"MOI3_SPORT_MONITOR_MAIN");}
   protected Container createScreen(int width,int height){
    try{DialImages.install();}catch(java.io.IOException e){throw new IllegalStateException(e);}
    screen=new PerformanceScreen(width,height,state,CarScreens::drivingData);
    ContainerParams params=new ContainerParams();
    params.width=width;params.height=height;params.layoutable=false;
    Container host=new Container();
    host.init(params,"PerformanceMonitor_Content",0);
    host.setUI(new ContainerUI());
    host.setChildren(new WidgetModel[]{screen});
    host.setController(new AbstractWidgetController(){
     public boolean consumeHMIEvent(HMIEvent event,String name){return false;}
     public boolean consumeTouchEvent(TouchEvent event){
      return screen.consumeTouchEvent(event);
     }
    });
    return host;
   }
   private void signalTestSnapshot(Map<String,String> out){
    VehicleSignalScreen signalTest=VehicleSignalScreen.active();
    out.put("dataMonitor.visible",Boolean.toString(DataMonitor.settingsMonitorOpen()));
    out.put("signalTest.visible",Boolean.toString(signalTest!=null));
    if(signalTest!=null){
     out.put("signalTest.page",Integer.toString(signalTest.pageNumber()));
     out.put("signalTest.sources",signalTest.sourceStatus());
    }
   }
   public void refresh(){
    if(!visible()||screen==null)return;
    screen.update(TileFeed.snapshot());
   }
  public boolean rendered(){return visible()&&screen!=null&&screen.rendered();}
   public String[] demand(){
    return screen==null?new String[0]:screen.demand();
   }
 }
}
