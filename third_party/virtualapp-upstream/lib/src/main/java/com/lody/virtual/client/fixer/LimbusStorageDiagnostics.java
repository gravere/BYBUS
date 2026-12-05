package com.lody.virtual.client.fixer;

import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import com.lody.virtual.client.NativeEngine;
import com.lody.virtual.client.core.VirtualCore;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One bounded probe before Unity starts. No resource scan, cleanup or path policy changes. */
public final class LimbusStorageDiagnostics {
    private static final AtomicBoolean started=new AtomicBoolean();
    public static void start() {
        if(!started.compareAndSet(false,true))return;
        new Thread(()->{
            try {
                String output=VirtualCore.getConfig().getLimbusGameDisplayDirectory();if(output==null)return;
                JSONArray rows=new JSONArray();
                for(String[] area:new String[][]{{"internal","/data/user/0/com.ProjectMoon.LimbusCompany/"},
                    {"external","/storage/emulated/0/Android/data/com.ProjectMoon.LimbusCompany/files/"}}) {
                    String mapped=NativeEngine.getRedirectedPath(area[1]);
                    JSONObject row=new JSONObject().put("area",area[0]).put("mappingPresent",mapped!=null&&!mapped.equals(area[1]));
                    inspect(row,"visible",new File(area[1]));
                    if(mapped!=null&&!mapped.equals(area[1])) {
                        File physical=new File(mapped);inspect(row,"physical",physical);
                        // Only the app's own private virtual storage may receive the 32-byte probe.
                        String host=VirtualCore.get().getContext().getApplicationInfo().dataDir;
                        String canonical=physical.getCanonicalPath(),allowed=new File(host,"virtual").getCanonicalPath()+"/";
                        if(canonical.startsWith(allowed)&&physical.isDirectory()) {
                            File probe=null;
                            try {
                                probe=File.createTempFile(".bybus-storage-",".tmp",physical);
                                try(FileOutputStream out=new FileOutputStream(probe)){out.write(new byte[32]);out.getFD().sync();}
                                row.put("writeReadback",java.util.Arrays.equals(Files.readAllBytes(probe.toPath()),new byte[32]));
                            }catch(Exception error){row.put("writeError",error.getClass().getSimpleName());}
                            finally{if(probe!=null)row.put("probeRemoved",probe.delete());}
                        }
                    }
                    rows.put(row);
                }
                JSONObject state=new JSONObject().put("schema",2).put("pid",Process.myPid())
                    .put("mappedJavaContext",com.lody.virtual.client.VClient.isLimbusJavaStorageFallback())
                    .put("at",SystemClock.elapsedRealtime()).put("areas",rows);
                File dir=new File(output);if(!dir.isDirectory()&&!dir.mkdirs())return;
                File temp=new File(dir,"storage-"+Process.myPid()+".tmp");
                Files.write(temp.toPath(),state.toString().getBytes(StandardCharsets.UTF_8));
                Files.move(temp.toPath(),new File(dir,"storage-state.json").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(Exception ignored){android.util.Log.w("LimbusVA","game_storage_probe_unavailable");}
        },"bybus-storage-check").start();
    }
    private static void inspect(JSONObject row,String prefix,File path)throws Exception {
        row.put(prefix+"Exists",path.isDirectory()).put(prefix+"CanWrite",path.canWrite());
        row.put(prefix+"FileExists",path.exists());
        try {
            android.system.StructStat stat=Os.stat(path.getAbsolutePath());
            row.put(prefix+"OsDirectory",android.system.OsConstants.S_ISDIR(stat.st_mode))
                .put(prefix+"Mode",stat.st_mode);
        }catch(ErrnoException error){row.put(prefix+"StatErrno",error.errno);}
        try {
            android.system.StructStatVfs stat=Os.statvfs(path.getAbsolutePath());
            row.put(prefix+"AvailableBytes",Math.multiplyExact(stat.f_bavail,stat.f_frsize));
        }catch(ErrnoException error){row.put(prefix+"Errno",error.errno);}
        catch(RuntimeException error){row.put(prefix+"Error",error.getClass().getSimpleName());}
    }
    private LimbusStorageDiagnostics() { }
}
