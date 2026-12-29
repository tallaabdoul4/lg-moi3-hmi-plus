package moi3.performance;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;

final class ClusterQualitySettings {
    static final int FPS=122;
    private static final int[] RATES={10,20,30};
    private static int value=30, applied=30;
    private static byte[] loadedFile;

    static boolean owns(int kind){return kind==FPS;}
    static int count(int kind){return RATES.length;}
    static int selected(int kind){return value/10-1;}
    static String label(int kind){return TileText.format("maps.restartAA",TileText.text("maps.qualityFps"));}
    static String option(int kind,int index){return RATES[index]+" fps";}
    static boolean pending(){return value!=applied;}

    private static byte[] read(Path path)throws IOException{
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return null;
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("invalid quality file");
        try(InputStream in=Files.newInputStream(path)){
            byte[] data=new byte[17];int used=0,n;
            while(used<data.length&&(n=in.read(data,used,data.length-used))>0)used+=n;
            if(used>16)throw new IOException("quality file too large");
            return Arrays.copyOf(data,used);
        }
    }

    private static int parse(byte[] bytes,int fallback)throws IOException{
        if(bytes==null)return fallback;
        String text=new String(bytes,StandardCharsets.US_ASCII);
        if(!text.matches("(720|1080) (10|20|30)\\n?"))throw new IOException("invalid quality profile");
        String[] parts=text.trim().split(" ");
        return Integer.parseInt(parts[1]);
    }

    static void reload(Path directory)throws IOException{
        applied=30;
        value=30;
        loadedFile=null;
        try{applied=parse(read(directory.resolve("cluster-quality.applied")),30);}
        catch(IOException invalid){System.err.println("[CLUSTER QUALITY] Applied profile unavailable: "+invalid);}
        loadedFile=read(directory.resolve("cluster-quality.profile"));
        value=parse(loadedFile,30);
    }

    static boolean select(Path directory,int kind,int index)throws IOException{
        if(!owns(kind))return false;
        int next=RATES[index];
        if(next==value)return false;
        Path path=directory.resolve("cluster-quality.profile");
        if(!Arrays.equals(read(path),loadedFile))throw new IOException("reopen settings; file changed");
        Files.createDirectories(directory);
        Path temp=Files.createTempFile(directory,".cluster-quality-",".tmp");
        byte[] bytes=("720 "+next+"\n").getBytes(StandardCharsets.US_ASCII);
        try{
            try(FileOutputStream out=new FileOutputStream(temp.toFile())){out.write(bytes);out.getFD().sync();}
            Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            loadedFile=bytes;value=next;return true;
        }finally{Files.deleteIfExists(temp);}
    }
}
