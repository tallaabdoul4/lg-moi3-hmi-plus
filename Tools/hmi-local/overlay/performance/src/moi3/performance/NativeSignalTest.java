package moi3.performance;

import de.vw.mib.widgets.Container;
import de.vw.mib.widgets.models.ContainerModel;
import java.lang.reflect.Method;

/** Hosts the optional diagnostic screen in the Expert settings view. */
final class NativeSignalTest {
    final Container screen;
    private final Method open,close,refresh;

    static NativeSignalTest create(ContainerModel overlays,Runnable back){
        try{
            Class<?> type=Class.forName("moi3.datamonitor.VehicleSignalScreen");
            int width=overlays.get_width()-150;
            int height=overlays.get_height()-170;
            Container screen=(Container)type.getConstructor(int.class,int.class,Runnable.class).newInstance(width,height,back);
            screen.set_x(75);screen.set_y(65);
            return new NativeSignalTest(screen,type);
        }catch(ClassNotFoundException|NoSuchMethodException absent){return null;}
        catch(ReflectiveOperationException|LinkageError failure){
            System.err.println("[SIGNAL TEST] Expert screen unavailable: "+failure);return null;
        }
    }

    private NativeSignalTest(Container screen,Class<?> type)throws NoSuchMethodException{
        this.screen=screen;
        open=type.getMethod("open");close=type.getMethod("close");refresh=type.getMethod("refresh");
    }
    boolean visible(){return screen.is_visible();}
    void open(){invoke(open);}
    void close(){if(visible())invoke(close);}
    void refresh(){if(visible())invoke(refresh);}
    private void invoke(Method method){
        try{method.invoke(screen);}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("Signal test "+method.getName(),failure);}
    }
}
