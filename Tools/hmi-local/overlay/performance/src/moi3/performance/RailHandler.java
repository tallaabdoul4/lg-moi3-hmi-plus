package moi3.performance;
import de.vw.mib.animation.control.AnimatedPropertiesAccessor;
import de.vw.mib.event.HMIEvent;
import de.vw.mib.event.TouchEvent;
import de.vw.mib.viewmanager.internal.ViewHandler;
import de.vw.mib.widgets.models.ViewModel;

/** Only the generated compact bar has the reserved 199 x 220 area. */
final class RailHandler implements ViewHandler {
    private final ViewHandler original;
    private Rail rail;
    RailHandler(ViewHandler h){original=h;}
    public String getName(){return original.getName();}
    public ViewModel getView(){return original.getView();}
    public void create(){original.create();}
    public void setup(){
        original.setup();
        try{rail=Rail.attach(original);}
        catch(Throwable e){System.err.println("[CLIMATE] keep factory bar: "+e);}
    }
    public void init(boolean reset){prepare();original.init(reset);}
    private void prepare(){
        try{if(rail!=null)rail.prepare();}
        catch(Throwable failure){System.err.println("[CLIMATE] prepare: "+failure);}
    }
    private void release(boolean destroy){
        if(rail==null)return;
        try{if(destroy)rail.detach();else rail.stop();}
        catch(Throwable failure){System.err.println("[CLIMATE] cleanup: "+failure);}
        finally{if(destroy)rail=null;}
    }
    public void activate(){
        prepare();
        original.activate();
        try{if(rail!=null)rail.start();}
        catch(Throwable failure){
            System.err.println("[CLIMATE] activation: "+failure);
            release(false);
        }
    }
    public void deactivate(){
        try{if(rail!=null)rail.pause();}
        catch(Throwable failure){System.err.println("[CLIMATE] pause: "+failure);}
        finally{original.deactivate();}
    }
    public void deinit(){try{release(false);}finally{original.deinit();}}
    public void teardown(){
        try{release(true);}finally{original.teardown();}
    }
    public void destroy(){original.destroy();}
    public boolean consumeEvent(HMIEvent e){return original.consumeEvent(e);}
    public boolean consumeEvent(TouchEvent e){return original.consumeEvent(e);}
    public boolean isFastAccessible(){return original.isFastAccessible();}
    public AnimatedPropertiesAccessor getAnimatedPropertiesAccessor(){return original.getAnimatedPropertiesAccessor();}
}
