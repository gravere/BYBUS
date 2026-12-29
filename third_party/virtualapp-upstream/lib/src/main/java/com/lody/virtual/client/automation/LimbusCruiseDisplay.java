package com.lody.virtual.client.automation;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import com.lody.virtual.client.core.VirtualCore;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;

/** Only the game's existing Unity view is rendered here. No activity/display permission bypass. */
final class LimbusCruiseDisplay {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> bound=new WeakReference<>(null);
    private static volatile boolean background,audioMuteRequested;
    private static volatile long epoch,handoffUntil;
    private static volatile String status="idle";
    private static volatile boolean guestWindow;
    private static final LimbusDisplayHandoff handoff=new LimbusDisplayHandoff();
    private static String task="";
    private static WeakReference<Activity> stoppedPlayer=new WeakReference<>(null);
    private static long nextRepair,repairFrame,healthyAt;
    private static int repairs;
    private static void resetRecovery(){repairs=0;nextRepair=0;repairFrame=0;healthyAt=0;}
    private static VirtualDisplay display;
    private static long previewRevision;
    private static ImageReader reader;
    private static HandlerThread drain;
    private static Presentation presentation;
    private static ViewGroup unity,originalParent;
    private static Object player;
    private static ViewGroup.LayoutParams originalLayout;
    private static int originalIndex;
    private static Method resume,pause,focus;
    private static boolean returning;
    // Audio ownership outlives the private display: close/park may release bound
    // while the same game Activity is still on screen or about to resume.
    private static WeakReference<Activity> resumedPlayer=new WeakReference<>(null);
    static String status(){return status;}
    static boolean audioMuteRequested(){return audioMuteRequested;}
    private static void mute(boolean requested) {
        audioMuteRequested=requested;
        com.lody.virtual.client.NativeEngine.nativeLimbusBackgroundAudio(requested);
    }
    static long epoch(){return (epoch<<32)^LimbusGameResolution.epoch();}
    static boolean transitioning(){return SystemClock.elapsedRealtime()<handoffUntil;}
    static boolean inputTransitioning(){return transitioning()||LimbusGameResolution.transitioning();}
    static boolean owns(Activity a){return a!=null&&bound.get()==a&&background;}
    static long frames(){return handoff.frames();}
    static long lastFrameElapsed(){return handoff.lastFrameElapsed();}
    static boolean armed(Activity a){return a==bound.get()&&(!task.isEmpty()||LimbusEmbedded.activeFor(a))&&!guestWindow;}
    static boolean canReopen(Activity a){
        return a==bound.get() && a==stoppedPlayer.get() && !guestWindow && !a.hasWindowFocus()
                && !returning && (background || !hasPrivateResources());
    }

    static void beginPreview(Activity a){
        if(bound.get()!=a){close(bound.get());bound=new WeakReference<>(a);}
        guestWindow=false;
    }
    static void previewFrame(Activity a){
        if(owns(a))handoff.frame(handoff.current(),SystemClock.elapsedRealtime());
    }
    static void previewSurface(Activity a, android.view.Surface output){
        if(a==null||!LimbusEmbedded.owns(a))return;
        final long revision=++previewRevision;
        if(!owns(a)){
            if(output!=null&&!a.hasWindowFocus()&&!transitioning())leaving(a);
            return;
        }
        try {
            if(display==null||reader==null)return;
            display.setSurface(output!=null?output:reader.getSurface());
            // A reconnect may retain the Presentation but replace its output
            // Surface. Refit the window to the virtual display, not the handset.
            if(output!=null && presentation!=null && presentation.getWindow()!=null) {
                android.view.Window win=presentation.getWindow();
                win.setGravity(android.view.Gravity.CENTER);
                win.setLayout(reader.getWidth(),reader.getHeight());
                if(unity!=null)unity.requestLayout();
            }
            mute(output==null);
            LimbusGameResolution.background(output==null);
            status=output!=null?"embedded":"background";
            if(output!=null)resumeRenderer();
            else if(task.isEmpty()) {
                // Rotation removes one TextureView just before its replacement. Keep
                // Unity drawing into the muted reader during that short interval.
                // Explicit close/end still calls endPreview and restores immediately.
                final LimbusEmbedded preview=LimbusEmbedded.current();
                final VirtualDisplay previous=display;
                MAIN.postDelayed(()->{
                    if(previewRevision==revision && preview!=null && preview==LimbusEmbedded.current() &&
                       !LimbusEmbedded.visible() && previous==display && owns(a) && task.isEmpty())
                        restore(a,false);
                },700);
            }
        } catch(RuntimeException error) {
            Log.w("BybusViewer","surface handoff failed: "+error.getClass().getSimpleName());
            restore(a,false);
        }
    }
    static void endPreview(Activity a){
        if(a!=null && a==bound.get()&&task.isEmpty()){
            restore(a,a.hasWindowFocus());
            if(a.hasWindowFocus())mute(false);
        }
    }

    static void prepare(Activity a,String id) {
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->prepare(a,id));return;}
        if(a==null||a.isDestroyed()||id.isEmpty())return;
        if(!task.isEmpty()&&(!task.equals(id)||bound.get()!=a)&&!LimbusEmbedded.owns(a))close(bound.get());
        bound=new WeakReference<>(a);task=id;
        if(status.equals("idle")||status.equals("parked"))status="ready";
        // Some ROMs deliver STOP before the new durable task is seen by the poller.
        // Reattach only the exact stopped game, never a guest/login window.
        long now=SystemClock.elapsedRealtime();
        if(repairs>0) {
            long last=lastFrameElapsed();
            if(!background||transitioning()||returning||last<=0||now-last>1800)healthyAt=0;
            else if(healthyAt==0)healthyAt=now;
            else if(now-healthyAt>=30000){resetRecovery();nextRepair=now+4500;}
        }
        if(!LimbusCruiseLifecycle.canRepair(armed(a),stoppedPlayer.get()==a,a.hasWindowFocus(),
            transitioning()||returning,repairs,now,nextRepair))return;
        if(background && backgroundSurfaceReady()) {
            long rendered=frames();
            if(rendered!=repairFrame){repairFrame=rendered;nextRepair=now+4500;return;}
            // A valid Surface handle can have a stopped producer. After one
            // failed resume, renew only the background Presentation. The
            // embedded view owns its own surface ticket and retry policy.
            if(LimbusCruiseLifecycle.rebuildStalled(LimbusEmbedded.owns(a),repairs,rendered,lastFrameElapsed(),now)) {
                repairs++;nextRepair=now+8000;
                restore(a,false);
                leaving(a);
                return;
            }
            repairs++;nextRepair=now+6500;resumeRenderer();
        } else {
            // The authorized, stopped owner can lose its private surface while
            // retaining the Presentation object. Also retire orphaned resources
            // left after a renderer exception dropped background ownership.
            // canRepair above still excludes pauses, focus, transitions and
            // exhausted attempts; do not change the Activity lifecycle itself.
            repairs++;nextRepair=now+8000;
            if(background||hasPrivateResources())restore(a,false);
            leaving(a);
        }
    }
    static void leaving(Activity a) {
        if(!armed(a))return;
        if(background||transitioning()){if(!audioMuteRequested&&!LimbusEmbedded.visible())mute(true);return;}
        if(returning||hasPrivateResources())return;
        if(!LimbusEmbedded.visible())mute(true);
        long serial=handoff.begin();
        handoffUntil=SystemClock.elapsedRealtime()+6500;status="preparing";
        MAIN.postDelayed(()->enter(a,serial),200);
    }
    /** After the real lifecycle; never suppress Activity onPause/onStop. */
    static void stopped(Activity a) {
        stoppedPlayer=new WeakReference<>(a);
        nextRepair=SystemClock.elapsedRealtime()+4500;
        if(armed(a)) {
            if(!background&&!transitioning())leaving(a);
            long serial=handoff.current();
            MAIN.post(()->{
            if(!handoff.isCurrent(serial))return;
            if(owns(a))resumeRenderer();else if(transitioning())enter(a,serial);
            });
        }
    }
    static void guestWindowOpened() {
        resumedPlayer.clear();
        guestWindow=true;
        restore(bound.get());
        status="guest_window";
    }
    private static ViewGroup findUnity(View root)throws Exception {
        ArrayDeque<View> queue=new ArrayDeque<>();queue.add(root);
        ViewGroup found=null;int seen=0;
        while(!queue.isEmpty()&&++seen<=256) {
            View next=queue.removeFirst();
            if(next instanceof ViewGroup) {
                ViewGroup group=(ViewGroup)next;
                for(Class<?> c=group.getClass();c!=null;c=c.getSuperclass())
                    if(c.getName().equals("com.unity3d.player.UnityPlayer")) {
                        if(found!=null)throw new IllegalStateException("Ambiguous Unity host");
                        found=group;break;
                    }
                for(int i=0;i<group.getChildCount();i++)queue.add(group.getChildAt(i));
            }
        }
        if(found==null||seen>256)throw new IllegalStateException("Unity host unavailable");
        return found;
    }
    private static boolean hostClass(Class<?> type) {
        String name=type.getName();
        return name.equals("com.unity3d.player.UnityPlayer")||name.equals("com.unity3d.player.UnityPlayerForActivityOrService");
    }
    // During a presentation the player is no longer under the Activity decor.
    static Object inputPlayer(Activity a) {
        return owns(a)&&armed(a)&&!inputTransitioning()&&inputRoot(a)!=null ? player : null;
    }
    static Object findPlayer(Activity activity)throws Exception {
        for(Class<?> c=activity.getClass();c!=null;c=c.getSuperclass()) {
            try {
                java.lang.reflect.Field field=c.getDeclaredField("mUnityPlayer");
                if(!hostClass(field.getType())||java.lang.reflect.Modifier.isStatic(field.getModifiers()))continue;
                field.setAccessible(true);Object value=field.get(activity);
                if(value!=null&&field.getType().isInstance(value))return value;
            }catch(NoSuchFieldException ignored){}
        }
        return findUnity(activity.getWindow().getDecorView());
    }
    private static Method hostMethod(Object view,String name,Class<?>...args)throws Exception {
        Method m=view.getClass().getMethod(name,args);
        if(m.getReturnType()!=void.class||!hostClass(m.getDeclaringClass()))
            throw new NoSuchMethodException(name);
        return m;
    }
    private static void enter(Activity a,long serial) {
        if(!handoff.isCurrent(serial)||!armed(a)||a.isDestroyed()||a.isFinishing()||background||returning||
            hasPrivateResources()||!transitioning())return;
        // HOME's exit animation can retain focus beyond the initial callback. Wait for the
        // actual handoff; an early sample must not disarm onPause/onStop's continuation.
        // foregrounded() cancels this lease if the user returns before leaving completes.
        if(a.hasWindowFocus()){MAIN.postDelayed(()->enter(a,serial),100);return;}
        String phase="bind";
        try {
            player=findPlayer(a);
            if(player instanceof ViewGroup)unity=(ViewGroup)player;
            else {
                Method layout=player.getClass().getMethod("getFrameLayout");
                if(!hostClass(layout.getDeclaringClass())||!FrameLayout.class.isAssignableFrom(layout.getReturnType()))
                    throw new NoSuchMethodException("getFrameLayout");
                unity=(ViewGroup)layout.invoke(player);
            }
            resume=hostMethod(player,"resume");pause=hostMethod(player,"pause");
            focus=hostMethod(player,"windowFocusChanged",boolean.class);
            if(!(unity.getParent() instanceof ViewGroup))throw new IllegalStateException("No Unity parent");
            View current=unity;int parents=0;
            while(current!=a.getWindow().getDecorView()&&current.getParent() instanceof View&&++parents<20)current=(View)current.getParent();
            if(current!=a.getWindow().getDecorView())throw new IllegalStateException("Foreign Unity parent");
            originalParent=(ViewGroup)unity.getParent();originalIndex=originalParent.indexOfChild(unity);originalLayout=unity.getLayoutParams();
            int w=unity.getWidth(),h=unity.getHeight();
            if(w<=0||h<=0)throw new IllegalStateException("No game geometry");
            DisplayMetrics metrics=new DisplayMetrics();a.getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
            float scale=Math.min(1f,1280f/Math.max(w,h));
            phase="display";
            Context host=VirtualCore.get().getContext();
            drain=new HandlerThread("bybus-game-display");drain.start();
            LimbusEmbedded preview=LimbusEmbedded.current();
            int targetWidth=preview!=null?preview.width:Math.round(w*scale);
            int targetHeight=preview!=null?preview.height:Math.round(h*scale);
            reader=ImageReader.newInstance(targetWidth,targetHeight,PixelFormat.RGBA_8888,2);
            reader.setOnImageAvailableListener(r->{try(android.media.Image image=r.acquireLatestImage()){
                if(image!=null)handoff.frame(serial,SystemClock.elapsedRealtime());
            }catch(RuntimeException ignored){}},new Handler(drain.getLooper()));
            display=host.getSystemService(DisplayManager.class).createVirtualDisplay("BYBUS cruise",reader.getWidth(),reader.getHeight(),
                Math.max(120,Math.round(metrics.densityDpi*scale)),
                LimbusEmbedded.visible()?LimbusEmbedded.target():reader.getSurface(),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
            if(display==null)throw new IllegalStateException("No private display");
            phase="presentation";
            presentation=new Presentation(host,display.getDisplay(),android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            FrameLayout content=new FrameLayout(presentation.getContext());
            LimbusGameResolution.leavingWindow();
            originalParent.removeView(unity);epoch++;
            content.addView(unity,new FrameLayout.LayoutParams(-1,-1));
            presentation.setContentView(content);presentation.setCancelable(false);
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if(android.os.Build.VERSION.SDK_INT>=30)presentation.getWindow().setDecorFitsSystemWindows(false);
            presentation.getWindow().setGravity(android.view.Gravity.CENTER);
            presentation.show();presentation.getWindow().setLayout(targetWidth,targetHeight);
            unity.setVisibility(View.VISIBLE);background=true;status="background";
            boolean embedded=LimbusEmbedded.visible();
            if(embedded)status="embedded";
            LimbusGameResolution.background(!embedded);
            mute(!embedded);
            resumeRenderer();
            MAIN.postDelayed(()->{if(handoff.isCurrent(serial)&&owns(a)){resumeRenderer();handoffUntil=0;}},500);
            Log.i("BybusCruise","Unity presentation ready display="+display.getDisplay().getDisplayId()+" epoch="+epoch);
        }catch(Throwable e) {
            String failure="handoff_"+phase+"_"+e.getClass().getSimpleName();restore(a);status=failure;handoffUntil=0;
            Log.w("BybusCruise","Unity presentation failed: "+failure);
        }
    }
    private static void resumeRenderer() {
        if(!background||unity==null||presentation==null||!presentation.isShowing())return;
        try{resume.invoke(player);focus.invoke(player,true);}
        catch(Exception e){background=false;status="renderer_"+e.getClass().getSimpleName();}
    }
    /** A retained Presentation reference does not prove a live render surface. */
    private static boolean backgroundSurfaceReady() {
        try {
            return presentation!=null && presentation.isShowing() && display!=null &&
                display.getDisplay()!=null && display.getDisplay().isValid() &&
                reader!=null && reader.getSurface()!=null && reader.getSurface().isValid() &&
                unity!=null && unity.getDisplay()!=null &&
                unity.getDisplay().getDisplayId()==display.getDisplay().getDisplayId();
        } catch(RuntimeException unavailable) { return false; }
    }
    /** Main-thread input rechecks actual attachment to this exact display. */
    static View inputRoot(Activity a) {
        if(a==null||guestWindow)return null;
        if(owns(a)) {
            if(!backgroundSurfaceReady())return null;
            return presentation.getWindow().getDecorView();
        }
        return a.hasWindowFocus() || LimbusAutomationGuest.canUseWindow(a) ? a.getWindow().getDecorView() : null;
    }
    static boolean dispatch(Activity a,MotionEvent e) {
        if(inputRoot(a)==null)return false;
        return LimbusGameResolution.dispatch(a,owns(a)?presentation:null,e);
    }
    static void restore(Activity a) {
        restore(a,false);
    }
    static void foregrounded(Activity a){
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->foregrounded(a));return;}
        stoppedPlayer.clear();resetRecovery();
        resumedPlayer=new WeakReference<>(a);
        guestWindow=false;
        restore(a,true);
        foregroundFocused(a);
        if(audioMuteRequested) retryForegroundAudio(a,40);
    }
    private static void retryForegroundAudio(Activity a,int remaining) {
        MAIN.postDelayed(()->{
            if(a==null||a.isDestroyed()||resumedPlayer.get()!=a||!audioMuteRequested)return;
            foregroundFocused(a);
            if(audioMuteRequested&&remaining>1)retryForegroundAudio(a,remaining-1);
        },125);
    }
    /** Resume arrives before focus and may be followed by a modal or another task. */
    static void foregroundFocused(Activity a) {
        if(a!=null && !a.isDestroyed() && !transitioning() && LimbusCruiseLifecycle.foregroundAudio(a.hasWindowFocus(),guestWindow,background,resumedPlayer.get()==a)
                && audioMuteRequested) mute(false);
    }
    static void paused(Activity a) { if(a!=null&&resumedPlayer.get()==a)resumedPlayer.clear(); }
    private static boolean hasPrivateResources() {
        return presentation!=null||display!=null||reader!=null||drain!=null;
    }
    private static void cleanupWarning(String resource,RuntimeException error) {
        Log.w("BybusCruise","Private display cleanup pending: "+resource+" "+error.getClass().getSimpleName());
    }
    private static void releasePrivateResources() {
        // Keep only the handles whose API did not confirm cleanup. They are
        // non-owning and block a new handoff, while the other resources close.
        if(presentation!=null)try{presentation.dismiss();presentation=null;}
        catch(RuntimeException e){cleanupWarning("presentation",e);}
        if(display!=null)try{display.release();display=null;}
        catch(RuntimeException e){cleanupWarning("display",e);}
        if(reader!=null)try{reader.close();reader=null;}
        catch(RuntimeException e){cleanupWarning("reader",e);}
        if(drain!=null)try{drain.quitSafely();drain=null;}
        catch(RuntimeException e){cleanupWarning("drain",e);}
    }
    private static void restore(Activity a,boolean foreground) {
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->restore(a,foreground));return;}
        if(a!=bound.get()||returning)return;
        handoff.invalidate();
        returning=true;boolean wasBackground=background;background=false;handoffUntil=0;
        try {
            LimbusGameResolution.background(false);
            // If the game remains behind another Activity/Home, do not unmute it
            // merely because its private presentation has been torn down.
            if(a!=null && LimbusCruiseLifecycle.foregroundAudio(a.hasWindowFocus(),guestWindow,wasBackground,resumedPlayer.get()==a)
                    && audioMuteRequested)mute(false);
            try {
                if(unity!=null&&originalParent!=null&&unity.getParent()!=originalParent) {
                    if(pause!=null)try{pause.invoke(player);}catch(Exception ignored){}
                    if(unity.getParent() instanceof ViewGroup)((ViewGroup)unity.getParent()).removeView(unity);
                    originalParent.addView(unity,Math.min(originalIndex,originalParent.getChildCount()),originalLayout);epoch++;
                    if(a!=null&&!a.isDestroyed()&&resumedPlayer.get()==a&&(foreground||a.hasWindowFocus())){resume.invoke(player);focus.invoke(player,a.hasWindowFocus());}
                }
            }catch(Exception e){Log.w("BybusCruise","Restore Unity view failed: "+e.getClass().getSimpleName());}
        } finally {
            try {releasePrivateResources();} finally {
                unity=null;player=null;originalParent=null;originalLayout=null;resume=null;pause=null;focus=null;
                returning=false;
                if(hasPrivateResources())status="cleanup_pending";
                else if(wasBackground||"cleanup_pending".equals(status))status="ready";
            }
        }
    }
    /** Park a paused/ended cruise. Keep normal foreground play; disarm all late handoffs. */
    static void park(Activity a) {
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->park(a));return;}
        if(a==null||a!=bound.get()||task.isEmpty())return;
        if(LimbusEmbedded.owns(a)){
            task="";
            if(!LimbusEmbedded.visible()&&background)restore(a,false);
            return;
        }
        task="";handoffUntil=0;resetRecovery();
        if(background&&!a.hasWindowFocus())mute(true);
        restore(a,false);
        status="parked";
    }

    static void close(Activity a) {
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->close(a));return;}
        if(a!=null&&a!=bound.get())return;
        if(LimbusEmbedded.owns(bound.get())){task="";return;}
        resetRecovery();restore(bound.get());task="";handoffUntil=0;bound.clear();guestWindow=false;status="idle";
    }
}
