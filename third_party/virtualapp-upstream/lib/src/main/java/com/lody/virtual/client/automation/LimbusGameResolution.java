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
    private static int bufferW,bufferH,layoutW,layoutH;
    private static boolean small;
    private static int oldLayoutW,oldLayoutH;
    private static final Runnable FIT=LimbusGameResolution::fitPhysicalSurface;
    private static final Runnable REBIND=LimbusGameResolution::rebind;
    private static void rebind() {
        Activity a=owner.get();
        SurfaceView old=surface.get();
        if(a==null||a.isDestroyed()||a.isFinishing()||old==null||old.isAttachedToWindow()||
                background||LimbusCruiseDisplay.owns(a)||LimbusEmbedded.owns(a))return;
        old.removeOnAttachStateChangeListener(ATTACH);
        old.removeOnLayoutChangeListener(LAYOUT);
        old.getHolder().removeCallback(CALLBACK);
        if(windowLayer!=null){windowLayer.release();windowLayer=null;}
        surface.clear();
        overridden=baselineKnown=false;
        bufferW=bufferH=layoutW=layoutH=0;
        bind(a,0);
    }
    private static final View.OnAttachStateChangeListener ATTACH=new View.OnAttachStateChangeListener() {
        public void onViewAttachedToWindow(View v){
            if(surface.get()==v){MAIN.removeCallbacks(REBIND);queueApply();}
        }
        public void onViewDetachedFromWindow(View v){
            if(surface.get()==v){MAIN.removeCallbacks(REBIND);MAIN.post(REBIND);}
        }
    };
    private static boolean background,overridden,baselineKnown;
    private static volatile long epoch,settleUntil;
    private static Window.Callback inputWrapper,inputOriginal;
    private static final ThreadLocal<MotionEvent> physicalInput=new ThreadLocal<>();
    private static Matrix manualGestureMap,automaticGestureMap;
    private static LimbusGameWindow windowLayer;
    private static int windowMode,frameLimit;
    private static final Runnable RETURN_FIT=()->{
        Activity a=owner.get(); SurfaceView v=surface.get();
        if(a==null||v==null||!a.hasWindowFocus()||a.isDestroyed()||a.isFinishing()||a.isChangingConfigurations()
                ||!v.isAttachedToWindow()||v.getRootView()!=a.getWindow().getDecorView()
                ||background||windowMode==2||windowMode==3||inWindow(v)||systemWindow(a)
                ||LimbusCruiseDisplay.owns(a)||LimbusEmbedded.owns(a))return;
        if(v.getWidth()>0 && v.getHeight()>v.getWidth()){
            com.lody.virtual.helper.compat.LimbusGameOrientation.recoverFullscreen(a);
        }else fitPhysicalSurface();
    };
    private static void afterReturn(){
        MAIN.removeCallbacks(RETURN_FIT);
        MAIN.postDelayed(RETURN_FIT,650);
    }
    private static boolean controlGesture;
    private static Matrix manualViewport;
    private static long modeSerial;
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
        if((r-l!=or-ol||b-t!=ob-ot) && (windowLayer==null || !windowLayer.placing())) {
            if(v==surface.get())geometryChanged();
            queueApply();
        }
    };
    private static final SurfaceHolder.Callback CALLBACK=new SurfaceHolder.Callback() {
        public void surfaceCreated(SurfaceHolder h){geometryChanged();queueApply();}
        public void surfaceDestroyed(SurfaceHolder h){bufferW=bufferH=0;geometryChanged();}
        public void surfaceChanged(SurfaceHolder h,int format,int w,int height){
            if(bufferW!=w||bufferH!=height){
                bufferW=w;bufferH=height;geometryChanged();queueApply();
            }
            publish(w,height,overridden&&(w!=targetW||height!=targetH)?"pending":"applied");
        }
    };
    private LimbusGameResolution() { }
    private static void geometryChanged() {
        epoch++;
        settleUntil=SystemClock.elapsedRealtime()+350;
    }

    static boolean systemWindow(Activity a) {
        if(a==null||a.isDestroyed()||a.isFinishing()||LimbusEmbedded.owns(a))return false;
        if(a.isInMultiWindowMode())return true;
        if(android.os.Build.VERSION.SDK_INT>=30) {
            View decor=a.getWindow().getDecorView();
            android.view.WindowInsets insets=decor.getRootWindowInsets();
            if(insets!=null && insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.captionBar()).top>0)return true;
            // Some systems keep their own landscape freeform mode on a
            // portrait display. In that case Android reports neither split
            // screen nor a caption, but reports distinct app and display bounds.
            android.view.WindowManager wm=a.getWindowManager();
            Rect max=wm.getMaximumWindowMetrics().getBounds();
            Rect bounds=wm.getCurrentWindowMetrics().getBounds();
            if(LimbusResolutionPolicy.rotatedWindow(bounds.width(),bounds.height(),max.width(),max.height(),
                    decor.getWidth(),decor.getHeight()))return true;
            // A vendor can virtualize both WindowMetrics for its task. Check
            // the physical mode in its current rotation, not cached metrics
            // from the portrait launcher or the previous landscape activity.
            android.view.Display physical=decor.getDisplay();
            if(physical!=null && physical.getDisplayId()==android.view.Display.DEFAULT_DISPLAY) {
                android.view.Display.Mode mode=physical.getMode();
                int rotation=physical.getRotation();
                int width=mode.getPhysicalWidth(),height=mode.getPhysicalHeight();
                if(rotation==android.view.Surface.ROTATION_90||rotation==android.view.Surface.ROTATION_270) {
                    int temp=width;width=height;height=temp;
                }
                if(LimbusResolutionPolicy.rotatedWindow(decor.getWidth(),decor.getHeight(),width,height,
                        decor.getWidth(),decor.getHeight()))return true;
            }
            // A few OEM builds virtualize Display.Mode as well. Require a
            // named freeform configuration, plus an attached landscape
            // content pane inset below a real caption. Do not log the config.
            View content=a.findViewById(android.R.id.content);
            if(content!=null && content.isAttachedToWindow() && decor.getWidth()>decor.getHeight() &&
                    content.getWidth()==decor.getWidth() && content.getHeight()>0 && content.getHeight()<decor.getHeight()) {
                String config=decor.getResources().getConfiguration().toString();
                if(config.contains("mWindowingMode=vivofreeform ")||config.contains("mWindowingMode=freeform "))return true;
            }
        }
        return false;
    }
    private static String viewportReason="";
    static boolean visibleSystemWindow(Activity a) {
        SurfaceView v=surface.get();
        String result;
        if(a==null||a!=owner.get()||v==null)result="owner";
        else if(background||transitioning())result="handoff";
        else if(!systemWindow(a))result="ordinary";
        else if(!v.isAttachedToWindow()||v.getRootView()!=a.getWindow().getDecorView())result="detached";
        else if(!v.isShown()||v.getWindowVisibility()!=View.VISIBLE||!v.getHolder().getSurface().isValid())result="hidden";
        else if(v.getWidth()<=0||v.getHeight()<=0||!visibleSurface(v,new Rect()))result="partial";
        else result="window";
        if(!viewportReason.equals(result)) {
            viewportReason=result;
            Log.i("BybusViewport","physical owner="+result);
        }
        return "window".equals(result);
    }
    public static long epoch(){return epoch;}
    public static boolean transitioning(){return SystemClock.elapsedRealtime()<settleUntil ||
        (windowLayer!=null && windowLayer.changing() && !background);}
    static Activity player() { return owner.get(); }
    public static void resumed(Activity activity) {
        if(LimbusIdentityWindow.defer(activity))return;
        try {
            ActivityInfo info=mirror.android.app.Activity.mActivityInfo.get(activity);
            if(info==null||!"com.ProjectMoon.LimbusCompany".equals(info.packageName)||
                !("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(info.name)||"com.unity3d.player.UnityPlayerActivity".equals(info.name)))return;
            LimbusEmbedded.returned(activity);
            if(owner.get()!=activity) {detach();owner=new WeakReference<>(activity);}
            installInput(activity);
            if(observer==null) {
                String path=VirtualCore.getConfig().getLimbusGameDisplayDirectory();
                if(path==null)return;
                directory=new File(path);if(!directory.isDirectory()&&!directory.mkdirs())return;
                observer=new FileObserver(directory.getAbsolutePath(),FileObserver.CLOSE_WRITE|FileObserver.MOVED_TO|FileObserver.DELETE) {
                    public void onEvent(int event,String name){
                        if("system-window".equals(name))readWindowRequest();
                        else if("window-mode".equals(name))MAIN.post(LimbusGameResolution::readMode);
                        else if("resolution".equals(name))readSettings();
                        else if("frame-limit".equals(name))readFrameLimit();
                        else if("extensions".equals(name))readExtensions();
                    }
                };
                observer.startWatching();
            }
            if(window.get()==null) {
                View decor=activity.getWindow().getDecorView();window=new WeakReference<>(decor);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(DISCOVER);
            }
            readSettings();readFrameLimit();readMode();bind(activity,0);afterReturn();
            // A selection may have committed while there was no foreground Surface.
            if(directory!=null && new File(directory,"extensions").isFile())readExtensions();
        }catch(RuntimeException e){Log.w("BybusResolution","Attach failed: "+e.getClass().getSimpleName());}
    }
    private static void readExtensions() {
        final File dir=directory;
        IO.execute(()->{if(dir!=null && directory==dir)NativeEngine.refreshLimbusExtensions();});
    }
    private static void readFrameLimit() {
        final File dir=directory;if(dir==null)return;
        IO.execute(()->{
            if(directory!=dir)return;
            NativeEngine.refreshLimbusFrameLimit();
            int rate=VirtualCore.getConfig().getLimbusGameFrameLimit();
            MAIN.post(()->{if(directory==dir){frameLimit=rate;if(windowLayer!=null)windowLayer.setRate(rate);}});
        });
    }
    static void chooseFrameLimit(int rate){
        final File dir=directory;
        IO.execute(()->{if(dir!=null&&directory==dir)try{VirtualCore.getConfig().setLimbusGameFrameLimit(rate);}
            catch(RuntimeException error){Log.w("BybusViewport","frame limit unavailable");}});
    }
    private static long windowRequest;
    private static void readWindowRequest() {
        final File dir=directory;
        if(dir==null)return;
        IO.execute(()->{
            try {
                File command=new File(dir,"system-window");
                if(!command.isFile()||command.length()>256)return;
                JSONObject req=new JSONObject(new String(Files.readAllBytes(command.toPath()),StandardCharsets.UTF_8));
                long at=req.getLong("at");
                if(req.getInt("pid")!=android.os.Process.myPid())return;
                MAIN.post(()->{
                    long age=SystemClock.elapsedRealtime()-at;
                    Activity a=owner.get();SurfaceView v=surface.get();
                    if(directory!=dir||at<=windowRequest||age<0||age>3500||a==null||v==null||a.isFinishing()||a.isDestroyed())return;
                    windowRequest=at;
                    if(systemWindow(a)){
                        android.widget.Toast.makeText(a,"已在系统小窗中，可用系统控件恢复全屏",android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if(!a.hasWindowFocus()||!v.isShown()||v.getRootView()!=a.getWindow().getDecorView()||
                       !v.getHolder().getSurface().isValid()||LimbusEmbedded.owns(a)||LimbusCruiseDisplay.owns(a)||transitioning()) {
                        android.widget.Toast.makeText(a,"请先回到游戏，等画面稳定再试",android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    LimbusEmbedded.open(a,v,true);
                });
            }catch(Exception unavailable){Log.w("BybusViewport","system window request unavailable");}
        });
    }
    private static boolean restorable(Activity a){
        return a==owner.get() && !a.isFinishing() && !a.isDestroyed() && !a.isChangingConfigurations()
                && !a.isInMultiWindowMode() && !a.isInPictureInPictureMode() && LimbusEmbedded.current()==null;
    }
    // The private viewer's single-use ticket has already been checked by LimbusEmbedded.
    // Keep only a weak player reference while a transparent sign-in page is on top.
    // Starting the 12s PixelCopy budget before real focus left users in landscape.
    private static WeakReference<Activity> pendingReturn = new WeakReference<>(null);
    private static final Runnable RESTORE_ON_FOCUS = () -> {
        Activity a=pendingReturn.get();
        if(a==null)return;
        if(!restorable(a)){forgetReturn();return;}
        if(a.hasWindowFocus() && !com.lody.virtual.helper.compat.LimbusAppleAuthBridge.active()) readMode(a);
    };
    private static final android.view.ViewTreeObserver.OnWindowFocusChangeListener RETURN_FOCUS = focused -> {
        MAIN.removeCallbacks(RESTORE_ON_FOCUS);
        if(focused) MAIN.postDelayed(RESTORE_ON_FOCUS,120);
    };
    private static void forgetReturn() {
        MAIN.removeCallbacks(RESTORE_ON_FOCUS);
        Activity a=pendingReturn.get();
        pendingReturn.clear();
        if(a!=null) {
            android.view.ViewTreeObserver vto=a.getWindow().getDecorView().getViewTreeObserver();
            if(vto.isAlive())vto.removeOnWindowFocusChangeListener(RETURN_FOCUS);
        }
    }
    static void reopenPortrait(Activity a){
        if(!restorable(a) || windowMode!=1)return;
        forgetReturn();
        pendingReturn = new WeakReference<>(a);
        a.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(RETURN_FOCUS);
        if(!a.hasWindowFocus() || com.lody.virtual.helper.compat.LimbusAppleAuthBridge.active())
            Log.i("BybusViewer","portrait return waiting for player focus");
        MAIN.postDelayed(RESTORE_ON_FOCUS,150);
    }
    public static void authWindowRetired() {
        if(pendingReturn.get()!=null) MAIN.post(RESTORE_ON_FOCUS);
    }
    private static void readMode(){readMode(null);}
    private static void readMode(Activity returnedPlayer){
        final File dir=directory;if(dir==null)return;
        final long serial=++modeSerial;
        IO.execute(()->{
            int stored=0;
            try {
                File f=new File(dir,"window-mode");
                if(f.isFile()&&f.length()==1)stored=Files.readAllBytes(f.toPath())[0]-'0';
            }catch(Exception ignored){ }
            final int selected=(stored>=1&&stored<=3)?stored:0;
            MAIN.post(()->{
                if(directory!=dir||serial!=modeSerial)return;
                // Mode 1 is what a consumed portrait request leaves behind.
                // Prefer any newer explicit mode. Never persist a recovery request.
                Activity pending=pendingReturn.get();
                if(pending!=null && (selected!=1 || !restorable(pending))) {
                    forgetReturn();
                    pending=null;
                }
                boolean recover=pending!=null && LimbusPreviewReturn.ready(pending==owner.get(),selected,
                        pending.hasWindowFocus(),com.lody.virtual.helper.compat.LimbusAppleAuthBridge.active(),
                        !background && pending.getWindow().getDecorView().isShown(),
                        returnedPlayer==null || pending==returnedPlayer);
                if(recover)forgetReturn();
                windowMode=recover?3:selected;
                if(recover)Log.i("BybusViewer","restoring portrait after player resume");
                updateLayer();
            });
        });
    }
    static void persistMode(int mode){
        forgetReturn();
        final File dir=directory;
        if(dir==null)return;
        ++modeSerial;windowMode=mode;
        IO.execute(()->{
            try {
                File temp=new File(dir,"window-mode.pending");
                Files.write(temp.toPath(),new byte[]{(byte)('0'+mode)});
                Files.move(temp.toPath(),new File(dir,"window-mode").toPath(),
                    StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(Exception error){Log.w("BybusViewport","window preference unavailable");}
        });
    }
    private static void updateLayer(){
        Activity a=owner.get();SurfaceView view=surface.get();
        if(windowMode==0){
            if(windowLayer!=null){windowLayer.release();windowLayer=null;}
            return;
        }
        if(a==null||a.isDestroyed()||view==null||background||!view.isAttachedToWindow())return;
        try {
            if(windowLayer==null)windowLayer=LimbusGameWindow.attach(a,view,frameLimit);
            if(windowLayer!=null){
                // Both embedded layouts own one stream. Never apply the
                // former SurfaceView scale and a second host transform.
                windowLayer.apply(1);
                if(windowMode==2||windowMode==3)openPreview(a,view,modeSerial);
            }
            else Log.w("BybusViewport","waiting for game content");
        }catch(RuntimeException error){
            Log.w("BybusViewport","window unavailable "+error.getClass().getSimpleName());
        }
    }
    private static long previewProbe=-1;
    private static boolean sameWindow(Activity a,SurfaceView v,long serial){
        return owner.get()==a && surface.get()==v && modeSerial==serial && (windowMode==2||windowMode==3) &&
                !a.isDestroyed() && !a.isFinishing() && !LimbusEmbedded.owns(a);
    }
    private static void openPreview(Activity a,SurfaceView v,long serial){
        if(!sameWindow(a,v,serial) || previewProbe==serial)return;
        previewProbe=serial;
        MAIN.postDelayed(()->fallbackToGame(a,serial),12200);
        awaitRenderedSurface(a,v,serial,SystemClock.uptimeMillis()+12000);
    }
    // A newly created Surface is valid before Unity has created its Vulkan swapchain.
    // Reparenting it then can abandon the queue still used by the graphics thread.
    // Most transfers need just a readiness probe. A split transition uses one
    // scaled game frame to bridge the interval between the two render targets.
    // No screen capture, disk write or image analysis. Never copy a protected window.
    private static android.graphics.Bitmap handoffImage(Activity a,SurfaceView v) {
        if(windowMode==2 && v.getWidth()>v.getHeight() && v.getHeight()>0 &&
                (a.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE)==0) {
            int w=Math.min(v.getWidth(),android.os.Build.VERSION.SDK_INT>=31 ? 1024:480);
            int h=Math.max(1,Math.round(w*(v.getHeight()/(float)v.getWidth())));
            try{return android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);}
            catch(OutOfMemoryError ignored) { /* A transition never blocks a normal handoff. */ }
        }
        return android.graphics.Bitmap.createBitmap(1,1,android.graphics.Bitmap.Config.ARGB_8888);
    }
    private static void awaitRenderedSurface(Activity a,SurfaceView v,long serial,long deadline){
        if(!sameWindow(a,v,serial))return;
        if(SystemClock.uptimeMillis()>=deadline){
            fallbackToGame(a,serial);
            return;
        }
        View root=a.getWindow().getDecorView();
        android.view.Surface source=v.getHolder().getSurface();
        if(!a.hasWindowFocus() || !root.isShown() || root.getWidth()<=0 || root.getHeight()<=0 ||
                !v.isAttachedToWindow() || !source.isValid()){
            MAIN.postDelayed(()->awaitRenderedSurface(a,v,serial,deadline),90);
            return;
        }
        long generation=epoch;
        android.graphics.Bitmap probe=handoffImage(a,v);
        try {
            boolean copy=probe.getWidth()>1;
            android.view.PixelCopy.request(source,copy?null:new Rect(0,0,1,1),probe,result->{
                if(!sameWindow(a,v,serial)){probe.recycle();return;}
                if(!copy || result!=android.view.PixelCopy.SUCCESS)probe.recycle();
                if(result==android.view.PixelCopy.SUCCESS && a.hasWindowFocus() && source.isValid() &&
                        generation==epoch && source==v.getHolder().getSurface()){
                    v.postOnAnimation(()->{
                        if(!sameWindow(a,v,serial))return;
                        if(!a.hasWindowFocus() || !source.isValid() || generation!=epoch ||
                                source!=v.getHolder().getSurface() || !v.isAttachedToWindow()){
                            awaitRenderedSurface(a,v,serial,deadline);
                            return;
                        }
                        Log.i("BybusViewer","render buffer ready before handoff");
                        boolean split=windowMode==2;
                        persistMode(1);
                        LimbusEmbedded.open(a,root,false,split,copy && split?probe:null);
                    });
                } else {
                    MAIN.postDelayed(()->awaitRenderedSurface(a,v,serial,deadline),110);
                }
            },MAIN);
        }catch(RuntimeException unavailable){
            probe.recycle();
            MAIN.postDelayed(()->awaitRenderedSurface(a,v,serial,deadline),120);
        }
    }
    private static void fallbackToGame(Activity a,long serial){
        if(owner.get()!=a||serial!=modeSerial||(windowMode!=2&&windowMode!=3))return;
        persistMode(1);
        com.lody.virtual.helper.compat.LimbusGameOrientation.release(a);
        Log.w("BybusViewer","no rendered buffer, keeping fullscreen");
        if(a.hasWindowFocus())android.widget.Toast.makeText(a,"画面尚未就绪，已保留全屏",android.widget.Toast.LENGTH_SHORT).show();
    }
    static boolean hasOverride(){return overridden;}
    static void leavingWindow(){if(windowLayer!=null)windowLayer.leaving();}
    // The compact overlay stays in the activity when Unity moves into the
    // presentation. Its insets and old origin never belong to that display.
    private static boolean inWindow(SurfaceView view){
        return view!=null && view==surface.get() && windowLayer!=null &&
            view.getRootView()==windowLayer.getRootView() && windowLayer.compact();
    }
    static int logicalWidth(SurfaceView view){
        return inWindow(view)?windowLayer.sourceWidth():view.getWidth();
    }
    static int logicalHeight(SurfaceView view){
        return inWindow(view)?windowLayer.sourceHeight():view.getHeight();
    }
    static void logicalOrigin(SurfaceView view,int[] location){
        view.getLocationInWindow(location);
        if(inWindow(view))windowLayer.logicalOrigin(location);
    }
    static boolean visibleSurface(SurfaceView view,Rect visible){
        if(!view.getGlobalVisibleRect(visible))return false;
        if(inWindow(view))return windowLayer.fullyVisible(visible);
        return visible.width()==view.getWidth() && visible.height()==view.getHeight();
    }
    static boolean windowControl(MotionEvent e){
        return windowLayer!=null && !background && (e.getActionMasked()==MotionEvent.ACTION_DOWN
            ? windowLayer.outside(e) : controlGesture);
    }
    static MotionEvent logicalTouch(MotionEvent event) {
        if(!inWindow(surface.get()))return event;
        MotionEvent copy=MotionEvent.obtain(event);copy.transform(windowLayer.inverse());return copy;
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
        if(surface.get()!=null){
            if(!surface.get().isAttachedToWindow())MAIN.post(REBIND);else queueApply();
            return;
        }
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
        surface=new WeakReference<>(found);found.addOnLayoutChangeListener(LAYOUT);
        found.addOnAttachStateChangeListener(ATTACH);found.getHolder().addCallback(CALLBACK);
        stopDiscovery();
        updateLayer();queueApply();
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
        int[] location=new int[2];logicalOrigin(v,location);
        if(event.getX()<location[0]||event.getY()<location[1]||event.getX()>=location[0]+logicalWidth(v)||event.getY()>=location[1]+logicalHeight(v))return null;
        Rect frame=v.getHolder().getSurfaceFrame();
        float baseW=(float)logicalWidth(v)*originalW/originalViewW,baseH=(float)logicalHeight(v)*originalH/originalViewH;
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
                .put("viewWidth",v==null?0:logicalWidth(v)).put("viewHeight",v==null?0:logicalHeight(v))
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
                if(physicalInput.get()==null && windowLayer!=null && !background) {
                    int action=physical.getActionMasked();
                    if(action==MotionEvent.ACTION_DOWN){
                        controlGesture=windowLayer.outside(physical);
                        manualViewport=!controlGesture && windowLayer.compact()?windowLayer.inverse():null;
                    }
                    if(controlGesture){
                        windowLayer.dispatchTouchEvent(physical);
                        return true;
                    }
                    if(manualViewport!=null){
                        MotionEvent logical=MotionEvent.obtain(physical);
                        logical.transform(manualViewport);
                        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)manualViewport=null;
                        physicalInput.set(physical);
                        try {
                            mapped=mapInput(logical,false);
                            boolean handled=windowLayer.dispatchGame(mapped==null?logical:mapped);
                            recordInput(physical,true,handled);
                            return true;
                        }finally {
                            if(mapped!=null)mapped.recycle();
                            physicalInput.remove();logical.recycle();
                        }
                    }
                }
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
        try{
            MotionEvent game=mapped==null?event:mapped;
            if(presentation!=null)return presentation.dispatchTouchEvent(game);
            if(windowLayer!=null&&windowLayer.compact())return windowLayer.dispatchGame(game);
            return a.dispatchTouchEvent(game);
        }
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
        if(background==value)return;background=value;
        if(!value)MAIN.post(()->{updateLayer();if(windowLayer!=null)windowLayer.returned();afterReturn();authWindowRetired();});
        queueApply();
    }
    private static void fitPhysicalSurface() {
        Activity a=owner.get();
        SurfaceView v=surface.get();
        if(a==null||a.isDestroyed()||v==null||!v.isAttachedToWindow()||v.getRootView()!=a.getWindow().getDecorView()||
            background||overridden||front!=100||LimbusCruiseDisplay.owns(a)||LimbusEmbedded.owns(a)||inWindow(v)||
            v.getWidth()!=layoutW||v.getHeight()!=layoutH)return;
        SurfaceHolder holder=v.getHolder();
        Rect b=holder.getSurfaceFrame();
        if(!holder.getSurface().isValid()||!LimbusResolutionPolicy.staleWindow(oldLayoutW,oldLayoutH,layoutW,layoutH,b.width(),b.height()))return;
        // A surface can be retained across the Android resize without another
        // surfaceCreated. Do not re-use an earlier fixed producer or tap matrix.
        baselineKnown=false;
        geometryChanged();
        holder.setSizeFromLayout();
        v.requestLayout();
        Log.i("BybusResolution","restoring window buffer "+layoutW+"x"+layoutH);
    }
    private static void observeLayout(SurfaceView v) {
        Activity a=owner.get();
        if(a==null||background||v.getRootView()!=a.getWindow().getDecorView()||LimbusEmbedded.owns(a))return;
        boolean nowSmall=systemWindow(a);
        int w=logicalWidth(v),h=logicalHeight(v);
        if(w==layoutW&&h==layoutH&&small==nowSmall)return;
        // A plain Home/return can also switch surface orientation, without
        // Android ever entering multi-window. Refit stale buffers in this case too.
        boolean changedAspect=layoutW>0&&layoutH>0&&w>0&&h>0&&
                LimbusResolutionPolicy.staleWindow(0,0,w,h,layoutW,layoutH);
        boolean resize=small||nowSmall||changedAspect;
        oldLayoutW=layoutW;oldLayoutH=layoutH;layoutW=w;layoutH=h;small=nowSmall;
        MAIN.removeCallbacks(FIT);
        if(resize) {
            if(!overridden)baselineKnown=false;
            geometryChanged();
            MAIN.postDelayed(FIT,180);
            Log.i("BybusResolution","window="+(small?"multi":"full")+" content="+w+"x"+h);
        }
    }
    private static void apply() {
        SurfaceView v=surface.get();if(v==null||!v.isAttachedToWindow()||logicalWidth(v)<=0||logicalHeight(v)<=0)return;
        observeLayout(v);
        SurfaceHolder h=v.getHolder();Rect actual=h.getSurfaceFrame();if(actual.width()<=0||actual.height()<=0)return;
        int percent=LimbusResolutionPolicy.effective(front,back,background);
        try {
            if(!overridden&&percent==100){appliedPercent=100;publish(actual.width(),actual.height(),"original");return;}
            if(!baselineKnown) {
                originalW=actual.width();originalH=actual.height();originalViewW=logicalWidth(v);originalViewH=logicalHeight(v);
                baselineKnown=true;
            }
            // Scale the game's own baseline, never raise a resolution chosen by the game.
            int baseW=Math.max(1,Math.round((float)logicalWidth(v)*originalW/originalViewW));
            int baseH=Math.max(1,Math.round((float)logicalHeight(v)*originalH/originalViewH));
            int[] size=LimbusResolutionPolicy.size(baseW,baseH,percent);
            if(overridden&&percent==appliedPercent&&size[0]==targetW&&size[1]==targetH &&
                actual.width()==targetW&&actual.height()==targetH)return;
            epoch++;settleUntil=SystemClock.elapsedRealtime()+700;appliedPercent=percent;targetW=size[0];targetH=size[1];
            if(percent==100) {
                if(inWindow(v)){
                    h.setFixedSize(baseW,baseH);
                    if(originalW==originalViewW&&originalH==originalViewH)windowLayer.fixed();
                }else if(originalW==originalViewW&&originalH==originalViewH)h.setSizeFromLayout();
                else h.setFixedSize(baseW,baseH);
                overridden=false;
            } else {overridden=true;h.setFixedSize(targetW,targetH);}
            publish(actual.width(),actual.height(),"pending");
            Log.i("BybusResolution","scale="+percent+" target="+targetW+"x"+targetH+" background="+background);
        }catch(RuntimeException e){publish(actual.width(),actual.height(),"apply_failed");Log.w("BybusResolution","Apply failed: "+e.getClass().getSimpleName());}
    }
    public static void destroyed(Activity activity){
        LimbusIdentityWindow.destroyed(activity);
        if(owner.get()==activity){LimbusEmbedded.destroyed(activity);detach();owner.clear();}
    }
    private static void detach() {
        forgetReturn();
        Activity a=owner.get();if(a!=null&&a.getWindow().getCallback()==inputWrapper)a.getWindow().setCallback(inputOriginal);
        inputWrapper=null;inputOriginal=null;
        if(windowLayer!=null){windowLayer.release();windowLayer=null;}
        modeSerial++;windowMode=frameLimit=0;controlGesture=false;manualViewport=null;
        manualGestureMap=null;automaticGestureMap=null;
        stopDiscovery();
        MAIN.removeCallbacks(APPLY);MAIN.removeCallbacks(REBIND);MAIN.removeCallbacks(FIT);MAIN.removeCallbacks(RETURN_FIT);
        SurfaceView v=surface.get();if(v!=null){v.removeOnAttachStateChangeListener(ATTACH);v.removeOnLayoutChangeListener(LAYOUT);v.getHolder().removeCallback(CALLBACK);}
        bufferW=bufferH=layoutW=layoutH=0;small=false;
        surface.clear();overridden=false;baselineKnown=false;background=false;originalW=originalH=originalViewW=originalViewH=0;epoch++;
        if(observer!=null){observer.stopWatching();observer=null;}directory=null;
    }
    private static void publish(int width,int height,String status) {
        final File dir=directory;SurfaceView v=surface.get();if(dir==null)return;
        try {
            final String data=new JSONObject().put("pid",android.os.Process.myPid()).put("elapsed",SystemClock.elapsedRealtime())
                .put("percent",appliedPercent).put("background",background).put("width",width).put("height",height)
                .put("viewWidth",v==null?0:logicalWidth(v)).put("viewHeight",v==null?0:logicalHeight(v))
                .put("targetWidth",targetW).put("targetHeight",targetH).put("status",status).toString();
            IO.execute(()->{try{File tmp=new File(dir,"status.tmp");Files.write(tmp.toPath(),data.getBytes(StandardCharsets.UTF_8));
                Files.move(tmp.toPath(),new File(dir,"status.json").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(Exception ignored){}});
        }catch(Exception ignored) { }
    }
}
