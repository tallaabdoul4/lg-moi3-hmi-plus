package moi3.performance;

import de.vw.mib.app.esam.EsamChangeListener;
import de.vw.mib.app.esam.EsamService;
import de.vw.mib.graphics.Insets;
import de.vw.mib.modelapi.ui.ModelApiDownEventService;
import de.vw.mib.view.internal.LifeCycleViewHandler;
import de.vw.mib.view.internal.ViewHandlerAppServices;
import de.vw.mib.viewmanager.internal.ViewHandler;
import de.vw.mib.widgets.Button;
import de.vw.mib.widgets.controller.DefaultPushButtonController;
import de.vw.mib.widgets.event.OutEventAdapter;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.params.ButtonParams;
import de.vw.mib.widgets.ui.ButtonUI;
import java.lang.reflect.Field;
import java.util.*;
import de.vw.mib.datapool.LocalDataSet;
import de.vw.mib.datapool.ReadableDatapoolObserver;

/** Append hit areas to the generated Scl tree. The OEM owns all readings, artwork and state. */
@SuppressWarnings("deprecation")
final class Rail {
    private static final boolean TRACE=Boolean.getBoolean("moi3.climate.trace");
    // MU1989 generated.de.vw.mib.appadapter.proxy.seatclimatebar.ModelApiServiceProxy
    private static final int LEFT_HEAT=6, RIGHT_HEAT=7;
    private final ViewModel view;
    private final ContainerModel space;
    private final WidgetModel[] original;
    private final ModelApiDownEventService events;
    private static final int FIRST=153, SECOND=239, THIRD=323;
    // Move both seat groups inward to match the 19 px gap between the two 22.0 readings.
    private static final int LEFT_OFFSET=23, RIGHT_OFFSET=38;
    private final Map<WidgetModel,Integer> widths=new IdentityHashMap<>();
    private final int heaterX;
    private final TransformContainerModel heater;
    private final float sx,sy;
    private final WidgetModel divider;
    private final WidgetModel[] icons,levels;
    private final int[] oldX=new int[4];
    private final int dividerY, heaterY, oldHeight;
    private final Insets oldInsets;
    private WidgetModel bottomRule;
    private final WidgetModel stock, highlight;
    private final int highlightHeight;
    private final List<WidgetModel> added=new ArrayList<>();
    private static final int RECIRC=3, AVAILABLE=2000000008, MANUAL=2000000009, AUTO=2000000007, AUTO_AVAILABLE=2000000006;
    private static Rail current;
    private static Button template;
    private LocalDataSet data;
    private Button recirc;
    private WidgetModel auto,icon;
    private boolean active,installed,blocked=true,observing,lateAttempted;
    private WidgetModel activeCall;
    private final ReadableDatapoolObserver observer=(pool,id)->{
        if(active && (id==AVAILABLE||id==MANUAL||id==AUTO_AVAILABLE||id==AUTO))sync();
    };
    private Button pressed;

    static Rail attach(ViewHandler handler) throws ReflectiveOperationException {
        ViewModel view=handler.getView();
        if("SEAT_CLIMATEBAR_2ZONES_SEATS".equals(view.get_name())){
            template=null;
            WidgetModel donor=NativeSettingsWidgets.find(view,"Button_recirculation");
            if(donor instanceof ButtonModel){
                template=(Button)NativeSettingsWidgets.copy(donor,null,Collections.emptyMap(),"ClimateRecirc");
                if(TRACE)System.err.println("[CLIMATE] factory recirculation button acquired");
            }
            return null;
        }
        if(!"SEAT_CLIMATEBAR_LITE".equals(view.get_name()) || view.get_width()!=199 || view.get_height()!=220
                || view.get_x()!=0 || view.get_y()!=86)return null;
        ContainerModel parent=(ContainerModel)NativeSettingsWidgets.find(view,"ClimatebarSpace");
        if(parent==null || parent.get_width()!=199 || parent.get_height()!=220)return null;
        Field field=LifeCycleViewHandler.class.getDeclaredField("appServices");
        field.setAccessible(true);
        ViewHandlerAppServices services=(ViewHandlerAppServices)field.get(handler);
        ModelApiDownEventService api=services.getAppEnvironment().getModelApiDownEventService();
        if(api==null)return null;
        Rail r=new Rail(view,parent,api);
        r.data=services.getAppEnvironment().getLocalDataSet();
        if(template!=null)r.addCirculation();
        List<WidgetModel> children=new ArrayList<>(Arrays.asList(r.original));
        for(WidgetModel w:r.added)w.set_visible(false);
        children.addAll(r.added);
        try{
            parent.setChildren(children.toArray(new WidgetModel[0]));
            r.prepare();
        }catch(Throwable failure){r.detach();throw failure;}
        if(TRACE)System.err.println("[CLIMATE] compact view ready");
        return r;
    }
    private WidgetModel find(String name){return Objects.requireNonNull(NativeSettingsWidgets.find(space,name));}
    private Rail(ViewModel v, ContainerModel parent,ModelApiDownEventService service){
        view=v;space=parent;original=parent.getChildren();events=service;
        stock=find("Button_climate");
        highlight=Objects.requireNonNull(NativeSettingsWidgets.find(stock,"Background"));
        highlightHeight=highlight.get_height();
        oldHeight=stock.get_height();oldInsets=stock.get_touchInsets();
        heater=(TransformContainerModel)find("SeatHeating");sx=heater.get_scalingX();sy=heater.get_scalingY();heaterY=heater.get_y();heaterX=heater.get_x();
        for(WidgetModel item:new WidgetModel[]{heater,find("Container_seatHeater"),find("seatIcons"),find("seatLevel"),find("Container_seatHeater").getParent()})
            widths.put(item,item.get_width());
        divider=find("Divider2");dividerY=divider.get_y();
        icons=new WidgetModel[]{find("LeftSeat"),find("RightSeat")};
        levels=new WidgetModel[]{find("Left heat level"),find("Right heat level")};
        for(int i=0;i<2;i++){
            oldX[i]=icons[i].get_x();oldX[2+i]=levels[i].get_x();
        }
        seat(LEFT_HEAT,7,0);
        seat(RIGHT_HEAT,105,1);
        rule(SECOND,"ClimateSeatDivider");
    }
    private void layout(boolean installed){
        int height=installed?(recirc==null?SECOND+2:THIRD+2):220;
        view.set_height(height);space.set_height(height);
        // Leave the generated CLIMA caption and temperature widgets exactly where they are.
        stock.set_height(installed?FIRST-stock.get_y():oldHeight);
        // The stock press image has its own fixed size. Preserve the original top/bottom margins.
        highlight.set_height(installed?FIRST-2*stock.get_y():highlightHeight);
        stock.set_touchInsets(installed?new Insets():oldInsets);
        divider.set_y(installed?FIRST:dividerY);
        // Keep the expanded children inside the original artwork's coordinate system.
        heater.set_scalingX(installed?1f:sx);heater.set_scalingY(installed?1f:sy);
        heater.set_x(installed?0:heaterX);
        for(Map.Entry<WidgetModel,Integer> e:widths.entrySet())
            e.getKey().set_width(e.getValue()+(installed?66:0));
        heater.set_y(installed?FIRST:heaterY);
        for(int i=0;i<2;i++){
            int dx=installed?(i==0?LEFT_OFFSET:RIGHT_OFFSET):0;
            icons[i].set_x(oldX[i]+dx);
            levels[i].set_x(oldX[i+2]+dx);
        }
    }
    private WidgetModel rule(int y,String name){
        WidgetModel rule=NativeSettingsWidgets.copy(divider,null,Collections.emptyMap(),name);
        rule.set_layoutable(false);rule.set_y(y);
        added.add(rule);
        return rule;
    }
    // MU1989 can retain View.covered across a hide/show cycle. The native controller
    // routes touches to the active view. Require the same visible button on both edges.
    private boolean accepts(Button button){
        return active && current==this && installed && ClimatePreference.enabled()
            && view.is_activated() && view.is_visible() && space.is_visible()
            && button.is_visible() && button.is_enabled() && button.areParentsVisible();
    }
    private void seat(final int id,int x,final int side){
        ButtonParams p=new ButtonParams();
        p.x=x;p.y=FIRST+2;p.width=87;p.height=SECOND-FIRST-2;p.interactive=true;p.enabled=true;
        p.visible=true;p.availableInVariant=true;p.layoutable=false;p.alpha=255;
        final Button b=new Button();
        b.init(p,"ClimateHit"+id,0);
        b.setUI(new ButtonUI());
        b.setController(new DefaultPushButtonController());
        b.getController().addOutEventListener(new OutEventAdapter(){
            public void outHMIEventFired(String event){
                try{
                    boolean valid=accepts(b)
                        && stock.is_enabled() && stock.is_visible() && heater.is_visible()
                        && heater.is_enabled() && heater.is_availableInVariant() && icons[side].is_visible() && icons[side].is_enabled() && icons[side].is_availableInVariant();
                    if("pressed".equals(event)&&valid){
                        pressed=b;
                        icons[side].set_alpha(135);
                    }else if("released".equals(event)||"cancelled".equals(event)){
                        boolean commit=valid && pressed==b && "released".equals(event);
                        pressed=null;
                        icons[side].set_alpha(255);
                        if(commit){
                            events.sendEvent(events.createEvent(id));
                            if(TRACE)System.err.println("[CLIMATE] action "+id);
                        }
                    }
                }catch(Throwable failure){stop();System.err.println("[CLIMATE] disabled: "+failure);}
            }
        });
        added.add(b);
    }
    private void addCirculation(){
        recirc=(Button)NativeSettingsWidgets.copy(template,null,Collections.emptyMap(),"ClimateRecircButton");
        recirc.set_layoutable(false);
        recirc.set_x(20);recirc.set_y(SECOND+(THIRD-SECOND-recirc.get_height())/2);
        recirc.set_touchInsets(new Insets());
        recirc.set_interactive(true);
        auto=NativeSettingsWidgets.find(recirc,"Autorecirculation");
        icon=NativeSettingsWidgets.find(recirc,"Icon");
        recirc.getController().addOutEventListener(new OutEventAdapter(){
            public void outHMIEventFired(String event){
                try{
                    if("pressed".equals(event))pressed=accepts(recirc) && !blocked && !inCall()?recirc:null;
                    if("released".equals(event)||"cancelled".equals(event)){
                        boolean send=pressed==recirc && "released".equals(event) && accepts(recirc) && !blocked && !inCall()
                            && data.getLocalHmiBoolean(AVAILABLE);
                        pressed=null;
                        if(send){
                            events.sendEvent(events.createEvent(RECIRC));
                            if(TRACE)System.err.println("[CLIMATE] action "+RECIRC);
                        }
                    }
                }catch(Throwable e){recirc.set_visible(false);}
            }
        });
        added.add(recirc);
        bottomRule=rule(THIRD,"ClimateRecircDivider");
    }
    private void sync(){
        if(recirc==null||!installed)return;
        try{
            boolean enabled=data.getLocalHmiBoolean(AVAILABLE),on=data.getLocalHmiBoolean(MANUAL);
            recirc.set_enabled(enabled);
            recirc.set_activated(on);
            recirc.set_selected(data.getLocalHmiBoolean(AUTO));
            // Sc2s script 18. Manual recirculation takes priority over the automatic indicator.
            boolean automatic=enabled && !on && data.getLocalHmiBoolean(AUTO_AVAILABLE) && data.getLocalHmiBoolean(AUTO);
            if(auto!=null)auto.set_visible(automatic);
            if(icon!=null)icon.set_visible(!automatic);
            recirc.set_visible(!blocked&&enabled);
            bottomRule.set_visible(!blocked&&enabled);
            if(TRACE)System.err.println("[CLIMATE] recirc "+enabled+" "+on+" auto="+automatic+" blocked="+blocked);
        }catch(Throwable problem){recirc.set_visible(false);bottomRule.set_visible(false);}
    }
    // A cold phone reconnect may create Scl before the normal two-zone view.
    // setChildren updates the parent links only, so initialize just the two new controls.
    private void attachLate(){
        if(template==null||recirc!=null||lateAttempted||!active||!installed)return;
        lateAttempted=true;
        WidgetModel[] before=space.getChildren();
        int first=added.size(),initialized=0,activated=0;
        try{
            addCirculation();
            WidgetModel[] next=Arrays.copyOf(before,before.length+2);
            for(int i=0;i<2;i++){
                WidgetModel w=added.get(first+i);
                w.set_visible(false);next[before.length+i]=w;
            }
            space.setChildren(next);
            for(;initialized<2;initialized++)added.get(first+initialized).init(view);
            for(;activated<2;activated++)added.get(first+activated).activate();
            data.getLocalHmiDatapool().register(observer);observing=true;
            layout(true);sync();space.repaint();
            if(TRACE)System.err.println("[CLIMATE] late template attached");
        }catch(Throwable failure){
            if(observing){data.getLocalHmiDatapool().deregister(observer);observing=false;}
            while(activated>0)try{added.get(first+ --activated).deActivate();}catch(Throwable ignored){}
            while(initialized>0)try{added.get(first+ --initialized).deInit();}catch(Throwable ignored){}
            space.setChildren(before);added.subList(first,added.size()).clear();
            recirc=null;bottomRule=null;icon=null;auto=null;layout(true);
            System.err.println("[CLIMATE] recirculation template unavailable: "+failure);
        }
    }
    private boolean inCall(){
        return activeCall!=null && activeCall.is_visible() && activeCall.areParentsVisible();
    }
    private static WidgetModel callButton(Object[] views){
        for(Object v:views)if(v instanceof WidgetModel&&"vStatusBar".equals(((WidgetModel)v).get_name()))
            return NativeSettingsWidgets.find((WidgetModel)v,"ButtonActiveCallFulllink");
        return null;
    }
    // The rear camera and the parking screens go first: the bar keeps its factory size
    // whenever one of them is shown.
    private static final String[] PARKING={"EsamMember.Parking.ParkingActive","EsamMember.CarParking2.ParkingOverlay",
        "EsamMember.CarParking2.ParkingOverlayAPAActive","EsamMember.CarParking2.ParkingOverlayMenu","EsamMember.CarParking2.ParkingOverlayFMVSS"};
    private static EsamService screens;
    private static boolean reported;
    private static boolean listening,calling;
    private static final EsamChangeListener screenChange=()->{
        try{Rail r=current;if(busy() && r!=null)r.factory();}
        catch(Throwable failure){System.err.println("[CLIMATE] screen change: "+failure);}
    };
    private static boolean busy(){
        if(!listening && screens()!=null){screens().registerEsamChangeListener(screenChange);listening=true;}
        return parking();
    }
    private static EsamService screens(){
        if(screens!=null)return screens;
        org.osgi.framework.BundleContext ctx=com.lge.mib3oi.dsi.base.ServiceManager.bundleContext;
        org.osgi.framework.ServiceReference ref=ctx==null?null:ctx.getServiceReference(EsamService.class.getName());
        return screens=ref==null?null:(EsamService)ctx.getService(ref);
    }
    /** Unknown counts as parking, so a missing service can never enlarge the bar over the camera. */
    private static boolean parking(){
        try{
            EsamService service=screens();
            if(service==null)return true;
            for(String member:PARKING)if(service.isEsamMemberVisible(member))return true;
            return false;
        }catch(RuntimeException|LinkageError failure){
            if(!reported){reported=true;System.err.println("[CLIMATE] parking state unknown: "+failure);}
            return true;
        }
    }
    private void factory(){
        if(installed)apply(false);
    }
    /** Called before the bar is drawn, so that it never appears in one size and then in the other. */
    void prepare(){
        if(!ClimatePreference.enabled())return;
        if(busy())factory();
        else if(!installed){blocked=calling;apply(true);}
    }
    static void tick(Object[] views){
        Rail r=current;
        boolean enabled=ClimatePreference.enabled();
        WidgetModel button=enabled?callButton(views):null;
        calling=button!=null && button.is_visible() && button.areParentsVisible();
        if(r==null)return;
        if(!enabled){if(r.installed)r.apply(false);return;}
        if(busy()){r.factory();return;}
        r.activeCall=button;
        if(!r.installed){
            r.blocked=r.inCall();
            r.apply(true);
        }
        if(r.recirc==null)r.attachLate();
        if(r.recirc==null)return;
        boolean call=r.inCall();
        if(r.blocked!=call){r.blocked=call;r.sync();}
    }
    private void apply(boolean enabled){
        pressed=null;
        installed=enabled;
        layout(enabled);
        // The compositor can draw the new view before activate(). Set up every row
        // together and avoid hiding an already visible button during activation.
        for(WidgetModel w:added)if(!enabled || (w!=recirc && w!=bottomRule))w.set_visible(enabled);
        for(WidgetModel icon:icons)icon.set_alpha(255);
        if(enabled && recirc!=null)sync();
        space.repaint();
        if(TRACE)System.err.println("[CLIMATE] controls "+enabled);
    }
    void start(){
        active=true;current=this;
        if(recirc!=null && !observing){
            data.getLocalHmiDatapool().register(observer);
            observing=true;
        }
        prepare();
    }
    // Leave no enlarged bar behind: the next screen can be the rear camera.
    void pause(){
        active=false;pressed=null;activeCall=null;blocked=true;if(current==this)current=null;
        if(observing){data.getLocalHmiDatapool().deregister(observer);observing=false;}
        if(installed)apply(false);
    }
    void stop(){pause();}
    void detach(){try{stop();}finally{space.setChildren(original);}}
}
