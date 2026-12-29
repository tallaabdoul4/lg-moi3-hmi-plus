package moi3.performance;

import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.interfaces.*;
import de.vw.mib.graphics.Dimension;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Native Navigation tile Canvas only. Feed availability is pushed by the guard. */
final class NavTileMapBinding {
    static final int NATIVE=19,AA=7005,CARPLAY=7006;
    private static final byte[] CARPLAY_LIVE={'1','\n'};
    private static final Map<CanvasModel,Saved> canvases=new WeakHashMap<CanvasModel,Saved>();
    private static final Map<ButtonModel,Boolean> routeButtons=new WeakHashMap<>();
    private static final Set<WidgetCloneFactory> factories=Collections.newSetFromMap(new WeakHashMap<WidgetCloneFactory,Boolean>());
    private static final Set<WidgetCloneFactory> wrappers=Collections.newSetFromMap(new WeakHashMap<WidgetCloneFactory,Boolean>());
    private static volatile boolean available;
    private static volatile boolean carplayAvailable;
    private static volatile long feedRevision;
    private static boolean watching;
    private static boolean mapConfirmed;
    private static long appliedFeed=-1,appliedSettings=-1;
    private NavTileMapBinding(){}
    /** The supplier passes ViewHandlerImpl, not a generated node-controller factory. */
    static void register(de.vw.mib.viewmanager.internal.ViewHandler handler,String viewPackage,String viewName){
        if(!(handler instanceof WidgetCloneFactory)||!"generated.de.vw.mib.appui.seatnavtile.internal.view".equals(viewPackage)||viewName==null)return;
        String name=viewName.split("@",2)[0];
        if(!name.equals("Snp")&&!name.equals("SEAT_NAVTILE_POSITION0"))return;
        if(factories.add((WidgetCloneFactory)handler))System.err.println("[AA TILE] Registered Navigation view "+name+" factory="+handler.getClass().getName());
    }
    static WidgetCloneFactory wrap(final WidgetCloneFactory original){
        if(original==null||wrappers.contains(original)||!factories.contains(original))return original;
        WidgetCloneFactory result=new WidgetCloneFactory(){
            public WidgetCloneable createWidgetCloneable(WidgetCloneable source){
                WidgetCloneable clone=original.createWidgetCloneable(source);
                // AbstractListLUT uses the original template as its first visible
                // item; newly created clones may only be hidden helper items.
                if(source instanceof WidgetModel)track((WidgetModel)source);
                if(clone instanceof WidgetModel)track((WidgetModel)clone);
                return clone;
            }
            public void destroyWidgetCloneable(WidgetCloneable clone){if(clone instanceof WidgetModel)forget((WidgetModel)clone);original.destroyWidgetCloneable(clone);}
        };
        wrappers.add(result);startWatch();return result;
    }
    private static void track(WidgetModel widget){
        if(widget instanceof CanvasModel&&"Map".equals(widget.get_name())&&((CanvasModel)widget).get_displayable()==NATIVE){
            CanvasModel canvas=(CanvasModel)widget;canvases.put(canvas,new Saved(canvas));
            System.err.println("[AA TILE] Tracking native Map Canvas displayable=19");apply(canvas,canvases.get(canvas));
        }
        if (widget instanceof ButtonModel && "ToggleNavigationButton".equals(widget.get_name())) {
            ButtonModel button=(ButtonModel)widget;
            if(!routeButtons.containsKey(button))routeButtons.put(button,null);
        }
        if(widget instanceof ContainerModel)for(WidgetModel child:((ContainerModel)widget).getChildren())track(child);
    }
    private static void forget(WidgetModel widget){
        if(widget instanceof CanvasModel){Saved old=canvases.remove(widget);if(old!=null)old.restore((CanvasModel)widget);}
        if(widget instanceof ButtonModel){Boolean visible=routeButtons.remove(widget);if(visible!=null)widget.set_visible(visible);}
        if(widget instanceof ContainerModel)for(WidgetModel child:((ContainerModel)widget).getChildren())forget(child);
    }
    static void tick(){
        long settings=ClusterMapSettings.revision(),feed=feedRevision;
        int target=surface();
        boolean selected=target==AA;
        if(!selected)mapConfirmed=false;
        if(settings!=appliedSettings||feed!=appliedFeed){
            appliedSettings=settings;appliedFeed=feed;
            for(Map.Entry<CanvasModel,Saved> entry:new ArrayList<Map.Entry<CanvasModel,Saved>>(canvases.entrySet()))if(entry.getKey()!=null)apply(entry.getKey(),entry.getValue());
        }
        boolean projected=NavTileGuidance.tick(selected&&mapConfirmed);
        for(Map.Entry<ButtonModel,Boolean> entry:new ArrayList<>(routeButtons.entrySet())) {
            ButtonModel button=entry.getKey();
            if(button==null)continue;
            if(projected){
                if(entry.getValue()==null)routeButtons.put(button,button.is_visible());
                if(button.is_visible())button.set_visible(false);
            }else if(entry.getValue()!=null){
                button.set_visible(entry.getValue());routeButtons.put(button,null);
            }
        }
    }
    private static int surface(){
        int selected=MapSourceSettings.selected(MapSourceSettings.TILE);
        if(selected==MapSourceSettings.CARPLAY&&carplayAvailable)return CARPLAY;
        if(selected==MapSourceSettings.ANDROID_AUTO&&available)return AA;
        return NATIVE;
    }
    private static void apply(CanvasModel canvas,Saved saved){
        int target=surface();
        if(canvas.get_displayable()==target)return;
        saved.restore(canvas);
        if(target!=NATIVE){
            try{
                Dimension size=de.vw.mib.widgets.internal.ServiceManager.displayManager.getDisplayableSize(0,target);
                if(size==null||size.width!=1280||size.height!=480){canvas.repaint();return;}
                canvas.set_displayable(target);canvas.set_displayableWidth(1280);canvas.set_displayableHeight(480);
                // Positive aspectratio forces letterboxing before Canvas applies its scale mode.
                // AUTO + FIT fills the tile, centrally cropping the shared stream without stretching it.
                canvas.set_displayableOffsetX(0);canvas.set_displayableOffsetY(0);canvas.set_aspectratio(CanvasModel.ASPECT_RATIO_AUTO);canvas.set_scalemode(CanvasModel.SCALEMODE_FIT);
                mapConfirmed=target==AA;
            }catch(Exception unavailable){System.err.println("[NAV TILE] Native source retained: "+unavailable);saved.restore(canvas);}
        }
        canvas.repaint();
    }
    private static final class Saved{
        final int width,height,x,y,scale;final float aspect;
        Saved(CanvasModel canvas){width=canvas.get_displayableWidth();height=canvas.get_displayableHeight();x=canvas.get_displayableOffsetX();y=canvas.get_displayableOffsetY();scale=canvas.get_scalemode();aspect=canvas.get_aspectratio();}
        void restore(CanvasModel canvas){if(canvas.get_displayable()!=AA&&canvas.get_displayable()!=CARPLAY)return;canvas.set_displayable(NATIVE);canvas.set_displayableWidth(width);canvas.set_displayableHeight(height);canvas.set_displayableOffsetX(x);canvas.set_displayableOffsetY(y);canvas.set_scalemode(scale);canvas.set_aspectratio(aspect);}
    }
    static byte[] bounded(Path path,int max)throws IOException{
        if(Files.isSymbolicLink(path)||!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid availability file");
        try(InputStream in=Files.newInputStream(path)){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[64];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Availability too large");out.write(b,0,n);}return out.toByteArray();}
    }
    private static void readState(Path directory,String boot){
        boolean live=false;
        try{String text=new String(bounded(directory.resolve("cluster-map.state"),128),StandardCharsets.US_ASCII);live=text.equals("boot="+boot+"\nactive=1\n");}
        catch(IOException absent){/* Unavailable feed always retains native navigation. */}
        available=live;feedRevision++;
    }
    static boolean carplayLive(Path marker,long now){
        try{
            long age=now-Files.getLastModifiedTime(marker,LinkOption.NOFOLLOW_LINKS).toMillis();
            return age>=0&&age<3000&&Arrays.equals(bounded(marker,2),CARPLAY_LIVE);
        }catch(IOException absent){return false;}
    }
    private static void startWatch(){
        if(watching||!Boolean.getBoolean("moi3.oncar"))return;watching=true;
        final Path directory=Paths.get("/vw/moi3-hmi-trial");
        Thread worker=new Thread(new Runnable(){public void run(){
            try{
                final String boot=new String(Files.readAllBytes(Paths.get("/proc/sys/kernel/random/boot_id")),StandardCharsets.US_ASCII).trim();
                try(WatchService watch=FileSystems.getDefault().newWatchService()){
                    directory.register(watch,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_MODIFY,StandardWatchEventKinds.ENTRY_DELETE);readState(directory,boot);
                    final Path tmp=Paths.get("/tmp");
                    WatchKey navigationKey=null;
                    try {
                        navigationKey=tmp.register(watch,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_MODIFY,StandardWatchEventKinds.ENTRY_DELETE);
                        NavTileGuidance.refresh(tmp);
                    } catch(IOException unavailable){NavTileGuidance.clear();}
                    Path carplayMarker=Paths.get("/run/hmiplus-carplay/tile-live");
                    long lastCarplayRead=0;
                    for(;;){WatchKey key=watch.poll(400,TimeUnit.MILLISECONDS);boolean changed=false;
                        long now=System.nanoTime();
                        if(now-lastCarplayRead>=TimeUnit.MILLISECONDS.toNanos(400)||lastCarplayRead==0){
                            MapSourceSettings.refreshSupport();
                            boolean live=carplayLive(carplayMarker,System.currentTimeMillis());
                            // Retry a live surface whose dimensions were unavailable during the last bind.
                            if(live||carplayAvailable){carplayAvailable=live;feedRevision++;}
                            lastCarplayRead=now;
                        }
                        if(key==null)continue;
                        if(key==navigationKey){
                            for(WatchEvent<?> event:key.pollEvents())
                                if(event.kind()==StandardWatchEventKinds.OVERFLOW||NavTileGuidance.STATE_FILE.equals(String.valueOf(event.context())))changed=true;
                            if(changed)NavTileGuidance.refresh(tmp);
                            if(!key.reset())NavTileGuidance.clear();
                            continue;
                        }
                        for(WatchEvent<?> event:key.pollEvents()){
                            String name=String.valueOf(event.context());
                            if(event.kind()==StandardWatchEventKinds.OVERFLOW||name.equals("cluster-map.state"))changed=true;
                            if(event.kind()==StandardWatchEventKinds.OVERFLOW||name.equals("map-sources.ini")||
                                name.equals("map-selection.ini")||name.equals("carplay-home-tile")){
                                MapSourceSettings.reload();feedRevision++;
                            }
                        }
                        if(changed)readState(directory,boot);
                        if(!key.reset())break;
                    }
                }
            }catch(Exception unavailable){System.err.println("[NAV TILE] Availability watcher unavailable: "+unavailable);}
            finally{available=false;carplayAvailable=false;NavTileGuidance.clear();feedRevision++;}
        }},"Navigation tile availability");worker.setDaemon(true);worker.start();
    }
}
