package com.lody.virtual.client.automation;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.graphics.Matrix;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.view.Window;
import com.lody.virtual.client.NativeEngine;
import com.lody.virtual.client.core.VirtualCore;
import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONObject;

/** Game-only buffer sizing, on the surface's window thread. No display override or Unity method patch. */
public final class LimbusGameResolution {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"bybus-resolution");t.setDaemon(true);return t;});
    private static WeakReference<Activity> owner=new WeakReference<>(null);
    private static WeakReference<SurfaceView> surface=new WeakReference<>(null);
    private static WeakReference<View> window=new WeakReference<>(null);
    private static volatile File directory;
    private static FileObserver observer;
    private static int front=100,back=0,originalW,originalH,originalViewW,originalViewH;
    private static int targetW,targetH,appliedPercent=100;
    private static boolean background,overridden,baselineKnown;
    private static volatile long epoch,settleUntil;
    private static Window.Callback inputWrapper,inputOriginal;
    private static final ThreadLocal<MotionEvent> physicalInput=new ThreadLocal<>();
    private static Matrix manualGestureMap,automaticGestureMap;
    private static long gestureAt,lastGestureReport;
    private static int gestureMoves;
    private static boolean gestureMapped,gestureHandled;
    private static final java.util.ArrayDeque<JSONObject> recentInputs=new java.util.ArrayDeque<>();
    private static final Runnable APPLY=()->apply();
    private static final Runnable BIND=()->{Activity a=owner.get();if(a!=null)bind(a,40);};
    private static final android.view.ViewTreeObserver.OnGlobalLayoutListener DISCOVER=()->{
        if(surface.get()==null){MAIN.removeCallbacks(BIND);MAIN.postDelayed(BIND,50);}
    };
    private static final View.OnLayoutChangeListener LAYOUT=(v,l,t,r,b,ol,ot,or,ob)->{
        if(r-l!=or-ol||b-t!=ob-ot)queueApply();
    };
    private static final SurfaceHolder.Callback CALLBACK=new SurfaceHolder.Callback() {
        public void surfaceCreated(SurfaceHolder h){queueApply();}
        public void surfaceDestroyed(SurfaceHolder h){epoch++;settleUntil=SystemClock.elapsedRealtime()+700;}
        public void surfaceChanged(SurfaceHolder h,int format,int w,int height){
            settleUntil=SystemClock.elapsedRealtime()+350;
            publish(w,height,overridden&&(w!=targetW||height!=targetH)?"pending":"applied");
        }
    };
    private LimbusGameResolution() { }
    public static long epoch(){return epoch;}
    public static boolean transitioning(){return SystemClock.elapsedRealtime()<settleUntil;}
    public static void resumed(Activity activity) {
        try {
            ActivityInfo info=mirror.android.app.Activity.mActivityInfo.get(activity);
            if(info==null||!"com.ProjectMoon.LimbusCompany".equals(info.packageName)||
                !("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(info.name)||"com.unity3d.player.UnityPlayerActivity".equals(info.name)))return;
            if(owner.get()!=activity) {detach();owner=new WeakReference<>(activity);}
            installInput(activity);
            if(observer==null) {
                String path=VirtualCore.getConfig().getLimbusGameDisplayDirectory();
                if(path==null)return;
                directory=new File(path);if(!directory.isDirectory()&&!directory.mkdirs())return;
                observer=new FileObserver(directory.getAbsolutePath(),FileObserver.CLOSE_WRITE|FileObserver.MOVED_TO|FileObserver.DELETE) {
                    public void onEvent(int event,String name){
                        if("resolution".equals(name))readSettings();
                        else if("frame-limit".equals(name))readFrameLimit();
                    }
                };
                observer.startWatching();
            }
            if(window.get()==null) {
                View decor=activity.getWindow().getDecorView();window=new WeakReference<>(decor);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(DISCOVER);
            }
            readSettings();readFrameLimit();bind(activity,0);
        }catch(RuntimeException e){Log.w("BybusResolution","Attach failed: "+e.getClass().getSimpleName());}
    }
    private static void readFrameLimit() {
        final File dir=directory;if(dir==null)return;
        IO.execute(()->{if(directory==dir) NativeEngine.refreshLimbusFrameLimit();});
    }
    private static void readSettings() {
        final File dir=directory;if(dir==null)return;
        IO.execute(()->{
            int[] values={100,0};
            try {File f=new File(dir,"resolution");if(f.isFile()&&f.length()<=32)
                values=LimbusResolutionPolicy.parse(new String(Files.readAllBytes(f.toPath()),StandardCharsets.US_ASCII));
            }catch(Exception ignored) { }
            final int[] selected=values;
            MAIN.post(()->{if(directory!=dir)return;front=selected[0];back=selected[1];
                if(surface.get()==null){Activity a=owner.get();if(a!=null)bind(a,40);}else queueApply();});
        });
    }
    private static void bind(Activity activity,int attempt) {
        if(owner.get()!=activity||activity.isDestroyed())return;
        if(surface.get()!=null){queueApply();return;}
        SurfaceView found=null;boolean ambiguous=false;
        View root=null;
        try {
            Object player=LimbusCruiseDisplay.findPlayer(activity);
            if(player instanceof ViewGroup)root=(ViewGroup)player;
            else {
                java.lang.reflect.Method layout=player.getClass().getMethod("getFrameLayout");
                if(layout.getDeclaringClass().getName().equals("com.unity3d.player.UnityPlayerForActivityOrService")&&
                    android.widget.FrameLayout.class.isAssignableFrom(layout.getReturnType()))root=(View)layout.invoke(player);
            }
        }catch(Exception ignored) { }
        // New Unity players wrap the render view in obfuscated FrameLayouts.
        // Its exported resource ID is stable and identifies the render surface itself.
        boolean namedOnly=root==null;
        ArrayDeque<View> queue=new ArrayDeque<>();queue.add(root!=null?root:activity.getWindow().getDecorView());int seen=0;
        while(!queue.isEmpty()&&++seen<=256) {
            View v=queue.removeFirst();
            if(v instanceof SurfaceView&&(!namedOnly||unitySurface(v))&&v.getVisibility()==View.VISIBLE&&v.getWidth()>0&&v.getHeight()>0) {
                if(found!=null){ambiguous=true;break;}found=(SurfaceView)v;
            }
            if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)queue.add(((ViewGroup)v).getChildAt(i));
        }
        if(found==null||ambiguous||seen>256) {
            if(attempt<40)MAIN.postDelayed(()->bind(activity,attempt+1),250);
            else publish(0,0,"surface_unavailable");
            return;
        }
        surface=new WeakReference<>(found);found.addOnLayoutChangeListener(LAYOUT);found.getHolder().addCallback(CALLBACK);
        stopDiscovery();
        queueApply();
    }
    private static boolean unitySurface(View v) {
        try{return v.getClass().getName().startsWith("com.unity3d.player.")&&v.getId()!=View.NO_ID&&
            "unitySurfaceView".equals(v.getResources().getResourceEntryName(v.getId()));}
        catch(RuntimeException e){return false;}
    }
    // Unity's Android input keeps window-pixel coordinates after setFixedSize.
    // Transform a copy for Unity; observers and Android keep the original event.
    public static MotionEvent physicalInput(MotionEvent event) {
        MotionEvent original=physicalInput.get();return original==null?event:original;
    }
    private static void setGestureMap(boolean automatic,Matrix matrix) {
        if(automatic)automaticGestureMap=matrix;
        else manualGestureMap=matrix;
    }
    private static MotionEvent mapInput(MotionEvent event,boolean automatic) {
        final int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)setGestureMap(automatic,null);
        else {
            Matrix mapping=automatic?automaticGestureMap:manualGestureMap;
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)setGestureMap(automatic,null);
            if(mapping==null)return null;
            MotionEvent copy=MotionEvent.obtain(event);copy.transform(mapping);return copy;
        }
        SurfaceView v=surface.get();Activity a=owner.get();
        if(!baselineKnown||v==null||a==null||!v.isShown())return null;
        View focus=a.getWindow().getDecorView().findFocus();
        if(focus instanceof android.widget.EditText)return null;
        int[] location=new int[2];v.getLocationInWindow(location);
        if(event.getX()<location[0]||event.getY()<location[1]||event.getX()>=location[0]+v.getWidth()||event.getY()>=location[1]+v.getHeight())return null;
        Rect frame=v.getHolder().getSurfaceFrame();
        float baseW=(float)v.getWidth()*originalW/originalViewW,baseH=(float)v.getHeight()*originalH/originalViewH;
        float sx=LimbusResolutionPolicy.inputScale(frame.width(),baseW),sy=LimbusResolutionPolicy.inputScale(frame.height(),baseH);
        if(sx==1f&&sy==1f)return null;
        Matrix matrix=new Matrix();matrix.setScale(sx,sy,location[0],location[1]);
        setGestureMap(automatic,matrix);
        MotionEvent copy=MotionEvent.obtain(event);copy.transform(matrix);return copy;
    }
    private static void recordInput(MotionEvent event,boolean mapped,boolean handled) {
        if(event==null)return;
        int action=event.getActionMasked();long now=SystemClock.elapsedRealtime();
        if(action==MotionEvent.ACTION_DOWN){gestureAt=now;gestureMoves=0;gestureMapped=false;gestureHandled=false;}
        if(action==MotionEvent.ACTION_MOVE)gestureMoves++;
        gestureMapped|=mapped;gestureHandled|=handled;
        if(action!=MotionEvent.ACTION_UP&&action!=MotionEvent.ACTION_CANCEL||now-lastGestureReport<500)return;
        lastGestureReport=now;
        final File dir=directory;final Activity a=owner.get();final SurfaceView v=surface.get();if(dir==null||a==null)return;
        try {
            Rect bounds=v==null?new Rect():v.getHolder().getSurfaceFrame();
            final JSONObject row=new JSONObject().put("at",now).put("durationMs",now-gestureAt).put("moves",gestureMoves)
                .put("cancelled",action==MotionEvent.ACTION_CANCEL).put("mapped",gestureMapped)
                .put("handled",gestureHandled).put("focused",a.hasWindowFocus()).put("pointers",event.getPointerCount())
                .put("viewWidth",v==null?0:v.getWidth()).put("viewHeight",v==null?0:v.getHeight())
                .put("bufferWidth",bounds.width()).put("bufferHeight",bounds.height()).put("percent",appliedPercent);
            IO.execute(()->{try {
                recentInputs.addLast(row);while(recentInputs.size()>12)recentInputs.removeFirst();
                JSONObject state=new JSONObject().put("schema",1).put("pid",android.os.Process.myPid())
                    .put("events",new org.json.JSONArray(recentInputs));
                File temp=new File(dir,"input-state.tmp");Files.write(temp.toPath(),state.toString().getBytes(StandardCharsets.UTF_8));
                Files.move(temp.toPath(),new File(dir,"input-state.json").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(Exception ignored){}});
        }catch(Exception ignored) { }
    }
    private static void installInput(Activity activity) {
        if(inputWrapper!=null)return;
        Window.Callback original=activity.getWindow().getCallback();if(original==null)return;
        inputOriginal=original;
        inputWrapper=(Window.Callback)java.lang.reflect.Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),new Class<?>[]{Window.Callback.class},(proxy,method,args)->{
            MotionEvent mapped=null,physical=null;
            if(method.getName().equals("dispatchTouchEvent")&&args!=null&&args.length==1&&args[0] instanceof MotionEvent) {
                physical=(MotionEvent)args[0];
                if(physicalInput.get()==null)mapped=mapInput(physical,false);
                if(mapped!=null){args=args.clone();args[0]=mapped;physicalInput.set(physical);}
            }
            try{
                Object result=method.invoke(original,args);
                recordInput(physical,mapped!=null,Boolean.TRUE.equals(result));
                return result;
            }
            catch(java.lang.reflect.InvocationTargetException e){throw e.getCause();}
            finally{if(mapped!=null){physicalInput.remove();mapped.recycle();}}
        });
        activity.getWindow().setCallback(inputWrapper);
    }
    static boolean dispatch(Activity a,android.app.Presentation presentation,MotionEvent event) {
        // Manual DOWN can cancel cruise reentrantly inside the Window callback.
        // Preserve the original touch while dispatching cancellation to Unity.
        MotionEvent previous=physicalInput.get();
        MotionEvent mapped=mapInput(event,true);
        physicalInput.set(event);
        try{return presentation!=null?presentation.dispatchTouchEvent(mapped==null?event:mapped):a.dispatchTouchEvent(mapped==null?event:mapped);}
        finally{
            if(previous==null)physicalInput.remove();else physicalInput.set(previous);
            if(mapped!=null)mapped.recycle();
        }
    }
    private static void stopDiscovery() {
        MAIN.removeCallbacks(BIND);View v=window.get();
        if(v!=null&&v.getViewTreeObserver().isAlive())v.getViewTreeObserver().removeOnGlobalLayoutListener(DISCOVER);
        window.clear();
    }
    private static void queueApply(){MAIN.removeCallbacks(APPLY);MAIN.post(APPLY);}
    public static void background(boolean value){
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->background(value));return;}
        if(background==value)return;background=value;queueApply();
    }
    private static void apply() {
        SurfaceView v=surface.get();if(v==null||!v.isAttachedToWindow()||v.getWidth()<=0||v.getHeight()<=0)return;
        SurfaceHolder h=v.getHolder();Rect actual=h.getSurfaceFrame();if(actual.width()<=0||actual.height()<=0)return;
        int percent=LimbusResolutionPolicy.effective(front,back,background);
        try {
            if(!overridden&&percent==100){appliedPercent=100;publish(actual.width(),actual.height(),"original");return;}
            if(!baselineKnown) {
                originalW=actual.width();originalH=actual.height();originalViewW=v.getWidth();originalViewH=v.getHeight();
                baselineKnown=true;
            }
            // Scale the game's own baseline, never raise a resolution chosen by the game.
            int baseW=Math.max(1,Math.round((float)v.getWidth()*originalW/originalViewW));
            int baseH=Math.max(1,Math.round((float)v.getHeight()*originalH/originalViewH));
            int[] size=LimbusResolutionPolicy.size(baseW,baseH,percent);
            if(overridden&&percent==appliedPercent&&size[0]==targetW&&size[1]==targetH)return;
            epoch++;settleUntil=SystemClock.elapsedRealtime()+700;appliedPercent=percent;targetW=size[0];targetH=size[1];
            if(percent==100) {
                if(originalW==originalViewW&&originalH==originalViewH)h.setSizeFromLayout();
                else h.setFixedSize(baseW,baseH);
                overridden=false;
            } else {overridden=true;h.setFixedSize(targetW,targetH);}
            publish(actual.width(),actual.height(),"pending");
            Log.i("BybusResolution","scale="+percent+" target="+targetW+"x"+targetH+" background="+background);
        }catch(RuntimeException e){publish(actual.width(),actual.height(),"apply_failed");Log.w("BybusResolution","Apply failed: "+e.getClass().getSimpleName());}
    }
    public static void destroyed(Activity activity){if(owner.get()==activity){detach();owner.clear();}}
    private static void detach() {
        Activity a=owner.get();if(a!=null&&a.getWindow().getCallback()==inputWrapper)a.getWindow().setCallback(inputOriginal);
        inputWrapper=null;inputOriginal=null;
        manualGestureMap=null;automaticGestureMap=null;
        stopDiscovery();
        MAIN.removeCallbacks(APPLY);SurfaceView v=surface.get();if(v!=null){v.removeOnLayoutChangeListener(LAYOUT);v.getHolder().removeCallback(CALLBACK);}
        surface.clear();overridden=false;baselineKnown=false;background=false;originalW=originalH=originalViewW=originalViewH=0;epoch++;
        if(observer!=null){observer.stopWatching();observer=null;}directory=null;
    }
    private static void publish(int width,int height,String status) {
        final File dir=directory;SurfaceView v=surface.get();if(dir==null)return;
        try {
            final String data=new JSONObject().put("pid",android.os.Process.myPid()).put("elapsed",SystemClock.elapsedRealtime())
                .put("percent",appliedPercent).put("background",background).put("width",width).put("height",height)
                .put("viewWidth",v==null?0:v.getWidth()).put("viewHeight",v==null?0:v.getHeight())
                .put("targetWidth",targetW).put("targetHeight",targetH).put("status",status).toString();
            IO.execute(()->{try{File tmp=new File(dir,"status.tmp");Files.write(tmp.toPath(),data.getBytes(StandardCharsets.UTF_8));
                Files.move(tmp.toPath(),new File(dir,"status.json").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(Exception ignored){}});
        }catch(Exception ignored) { }
    }
}
