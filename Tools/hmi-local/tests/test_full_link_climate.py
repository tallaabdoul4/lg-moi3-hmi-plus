"""Climate bar and parking screens, with the real widget classes of the head unit.

These classes belong to the manufacturer and are not in this repository. Set MOI3_CLASSPATH to the compiled overlay
followed by the libraries of the build guide; without it the test is skipped.
"""
from pathlib import Path
import os,shutil,subprocess,tempfile,unittest
CP=os.environ.get('MOI3_CLASSPATH')
@unittest.skipUnless(CP and shutil.which('javac') and shutil.which('java'),'JDK and MOI3_CLASSPATH required')
class FullLinkClimateTest(unittest.TestCase):
 def test_factory_size_while_a_parking_screen_is_shown(self):
  with tempfile.TemporaryDirectory() as t:
   p=Path(t);h=p/'RailProof.java';(p/'tmp').mkdir()
   (p/'tmp/full-link-climate.properties').write_text('enabled=true\n')
   h.write_text(r'''package moi3.performance;
import de.vw.mib.app.esam.*;
import de.vw.mib.widgets.*;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.params.*;
import java.lang.reflect.*;
import java.util.*;
public class RailProof {
    static Set<String> shown=new HashSet<>();static List<EsamChangeListener> ears=new ArrayList<>();static boolean broken;
    static int ok,bad;
    static void check(String n,boolean v){if(v)ok++;else bad++;System.out.println((v?"ok   ":"FAIL ")+n);}
    static <T extends WidgetParams> T p(T p,int x,int y,int w,int h){p.x=x;p.y=y;p.width=w;p.height=h;p.visible=p.enabled=p.availableInVariant=true;p.alpha=255;return p;}
    static Container c(String n,int x,int y,int w,int h,WidgetModel...k){Container c=new Container();ContainerParams q=p(new ContainerParams(),x,y,w,h);c.init(q,n,0);c.setChildren(k);return c;}
    static Object proxy(Class<?> t,InvocationHandler h){return Proxy.newProxyInstance(t.getClassLoader(),new Class<?>[]{t},h);}
    static Object stub(Class<?> t){return proxy(t,(o,m,x)->{Class<?> r=m.getReturnType();
        if(m.getName().equals("hashCode"))return System.identityHashCode(o);if(m.getName().equals("equals"))return o==x[0];
        if(r==boolean.class)return false;if(r==int.class)return 0;if(r==long.class)return 0L;if(r==float.class)return 0f;if(r==double.class)return 0d;if(r==String.class)return "";return r.isInterface()?stub(r):null;});}
    static void services()throws Exception{for(Field f:de.vw.mib.widgets.internal.ServiceManager.class.getDeclaredFields())
        if(Modifier.isStatic(f.getModifiers())&&!Modifier.isFinal(f.getModifiers())&&f.getType().isInterface()){f.setAccessible(true);if(f.get(null)==null)f.set(null,stub(f.getType()));}}
    static void fire(){for(EsamChangeListener e:new ArrayList<>(ears))e.onEsamChanged();}
    static View view;static Container space;
    static String shape(){StringBuilder b=new StringBuilder();walk(view,b);return b.toString();}
    static void walk(WidgetModel w,StringBuilder b){b.append(w.get_name()).append(' ').append(w.get_x()).append(',').append(w.get_y()).append(',').append(w.get_width()).append(',').append(w.get_height()).append(',').append(w.is_visible()).append(';');
        if(w instanceof ContainerModel)for(WidgetModel k:((ContainerModel)w).getChildren())walk(k,b);}
    public static void main(String[] a)throws Exception{
        EsamService esam=(EsamService)proxy(EsamService.class,(o,m,x)->{
            switch(m.getName()){case "isEsamMemberVisible":if(broken)throw new IllegalStateException("test");return shown.contains(x[0]);
                case "registerEsamChangeListener":ears.add((EsamChangeListener)x[0]);return null;
                case "unregisterEsamChangeListener":ears.remove(x[0]);return null;}
            throw new UnsupportedOperationException(m.getName());});
        org.osgi.framework.ServiceReference ref=(org.osgi.framework.ServiceReference)proxy(org.osgi.framework.ServiceReference.class,(o,m,x)->null);
        boolean[] ready={false};
        com.lge.mib3oi.dsi.base.ServiceManager.bundleContext=(org.osgi.framework.BundleContext)proxy(org.osgi.framework.BundleContext.class,(o,m,x)->{
            if(m.getName().equals("getServiceReference"))return ready[0]&&x[0].equals(EsamService.class.getName())?ref:null;
            if(m.getName().equals("getService"))return esam;return null;});
        services();ClimatePreference.enabled();Thread.sleep(300);check("preference on",ClimatePreference.enabled());
        TransformContainer heater=new TransformContainer();TransformContainerParams t=p(new TransformContainerParams(),10,150,133,60);t.scalingX=t.scalingY=t.scalingZ=0.8f;
        WidgetModel[] hk={c("wrap",0,0,133,60,c("Container_seatHeater",0,0,133,60,c("seatIcons",0,0,133,40,c("LeftSeat",0,0,40,40),c("RightSeat",80,0,40,40)),c("seatLevel",0,40,133,20,c("Left heat level",0,0,40,10),c("Right heat level",80,0,40,10))))};
        heater.init(t,"SeatHeating",0);heater.setChildren(hk);
        space=c("ClimatebarSpace",0,0,199,220,c("Button_climate",0,3,199,140,c("Background",0,0,199,134)),c("Divider2",0,145,199,2),heater);
        view=new View();ViewParams v=p(new ViewParams(),0,86,199,220);view.init(v,"SEAT_CLIMATEBAR_LITE",0);view.setChildren(new WidgetModel[]{space});
        Constructor<Rail> k=(Constructor<Rail>)(Constructor)Rail.class.getDeclaredConstructors()[0];k.setAccessible(true);
        Rail r=k.newInstance(view,space,null);
        Field f=Rail.class.getDeclaredField("added");f.setAccessible(true);
        List<WidgetModel> kids=new ArrayList<>(Arrays.asList(space.getChildren()));for(WidgetModel w:(List<WidgetModel>)f.get(r)){w.set_visible(false);kids.add(w);}
        space.setChildren(kids.toArray(new WidgetModel[0]));
        String factory=shape();Object[] none=new Object[0];
        r.prepare();check("no service: factory bar",shape().equals(factory));
        ready[0]=true;r.prepare();r.prepare();String large=shape();check("enlarged before activation, "+view.get_height(),view.get_height()==241&&!large.equals(factory));
        r.start();check("same size on activation",shape().equals(large));Rail.tick(none);check("same size on the next second",shape().equals(large));
        r.pause();check("bar gone: factory",shape().equals(factory));
        for(int i=0;i<5;i++){r.prepare();check("reopened: enlarged at once",shape().equals(large));r.start();Rail.tick(none);check("  no change after",shape().equals(large));r.pause();}
        r.prepare();r.start();
        for(String m:new String[]{"EsamMember.Parking.ParkingActive","EsamMember.CarParking2.ParkingOverlay","EsamMember.CarParking2.ParkingOverlayAPAActive","EsamMember.CarParking2.ParkingOverlayMenu","EsamMember.CarParking2.ParkingOverlayFMVSS"}){
            shown.add(m);fire();check(m+": factory at once",shape().equals(factory));
            Rail.tick(none);check("  and stays",shape().equals(factory));
            r.pause();shown.clear();fire();r.prepare();check("  closed: enlarged before it is drawn",shape().equals(large));r.start();
            Rail.tick(none);check("  then enlarged again",shape().equals(large));
        }
        shown.add("EsamMember.Popups.High");fire();check("other popup changes nothing",shape().equals(large));shown.clear();
        for(int i=0;i<5;i++){
            shown.add("EsamMember.CarParking2.ParkingOverlay");r.pause();check("bar leaves before the notice: factory",shape().equals(factory));
            fire();Rail.tick(none);r.prepare();r.start();Rail.tick(none);Rail.tick(none);check("bar returns during reverse: factory",shape().equals(factory));
            r.pause();
            r.pause();shown.clear();fire();r.prepare();check("later: enlarged before activation",shape().equals(large));
            shown.add("EsamMember.CarParking2.ParkingOverlay");r.prepare();check("reverse between preparation and activation: factory",shape().equals(factory));
            shown.clear();fire();r.prepare();r.start();check("enlarged",shape().equals(large)&&ears.size()==1);
        }
        broken=true;Rail.tick(none);check("service error: factory",shape().equals(factory));broken=false;Rail.tick(none);Rail.tick(none);check("recovers",shape().equals(large));
        ClimatePreference.toggle();Thread.sleep(500);Rail.tick(none);check("option off: factory",shape().equals(factory));r.pause();r.prepare();r.start();Rail.tick(none);check("option off: stays factory",shape().equals(factory));
        System.out.println(ok+" ok, "+bad+" failed");System.exit(bad==0?0:1);
    }
}
''')
   subprocess.run(['javac','-nowarn','-cp',CP,'-d',str(p),str(h)],check=True,capture_output=True,text=True,timeout=60)
   r=subprocess.run(['java','-Dmoi3.local.root='+t,'-cp',str(p)+os.pathsep+CP,'moi3.performance.RailProof'],capture_output=True,text=True,timeout=60)
   self.assertEqual(r.returncode,0,r.stdout+r.stderr)
if __name__=='__main__':unittest.main()
