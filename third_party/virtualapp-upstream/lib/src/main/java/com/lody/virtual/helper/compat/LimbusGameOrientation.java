package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.os.IBinder;
import com.lody.virtual.client.core.VirtualCore;
import com.lody.virtual.helper.utils.VLog;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Only the game surface opts in. Login, billing and host activities keep their own orientation. */
public final class LimbusGameOrientation {
    private static final Map<IBinder, Integer> REQUESTS = Collections.synchronizedMap(new WeakHashMap<>());
    private LimbusGameOrientation() { }

    // Only the short, private launch handoff uses portrait. It is not a game
    // preference, and must not affect login, billing or normal fullscreen launches.
    private static final Map<IBinder, Handoff> STARTS = new WeakHashMap<>();

    private static int homeDirection() {
        android.content.Context host=VirtualCore.get().getContext();
        return host!=null && host.getResources().getConfiguration().smallestScreenWidthDp>=600
                ?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    }

    private static boolean pending() {
        try {
            String dir=VirtualCore.getConfig().getLimbusGameDisplayDirectory();
            if(dir==null)return false;
            java.io.File file=new java.io.File(dir,"window-mode");
            return file.length()==1 && java.nio.file.Files.readAllBytes(file.toPath())[0]=='3';
        }catch(Exception unavailable){return false;}
    }

    /** Only the embedded Unity handoff is drawn by the home ticket. Set the flag
     * on the actual host intent, before the system snapshots the task transition.
     * By onCreate the platform may already have started its own slide animation. */
    public static boolean prepareHomeTransition(ActivityInfo info,android.content.Intent stub) {
        if(!isGameSurface(info) || !pending())return false;
        stub.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return android.os.Build.VERSION.SDK_INT >= 30;
    }

    // A listener on our own non-drawing child leaves the player's listeners
    // alone. Cancel the pending hide before the system animates the clock out.
    @android.annotation.TargetApi(30)
    private static final class TicketBar extends android.view.View
            implements Runnable,android.view.WindowInsetsAnimationControlListener {
        private final Handoff owner;
        private final int mask=android.view.WindowInsets.Type.statusBars();
        private android.os.CancellationSignal pending;
        private boolean scheduled;

        TicketBar(android.view.ViewGroup decor,Handoff owner) {
            super(decor.getContext());
            this.owner=owner;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWindowInsetsAnimationCallback(new android.view.WindowInsetsAnimation.Callback(
                    android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @Override public void onPrepare(android.view.WindowInsetsAnimation animation) {
                    if((animation.getTypeMask()&mask)!=0)requestShown();
                }
                @Override public android.view.WindowInsets onProgress(android.view.WindowInsets insets,
                        java.util.List<android.view.WindowInsetsAnimation> running) { return insets; }
            });
            decor.addView(this,0,0);
        }

        // Cancelling a hide commits its hidden end state. Acquire control in
        // the animation phase, just ahead of the same frame's pre-draw, so
        // that the visible replacement lands in that same compositor frame.
        void requestShown() {
            if(scheduled||pending!=null||!owner.transparent||!isAttachedToWindow())return;
            scheduled=true;
            postOnAnimation(this);
        }
        @Override public void run() {
            scheduled=false;
            android.view.WindowInsetsController ctl=getWindowInsetsController();
            if(pending!=null||!owner.transparent||ctl==null||!hasWindowFocus())return;
            pending=new android.os.CancellationSignal();
            try { ctl.controlWindowInsetsAnimation(mask,0,null,pending,this); }
            catch(RuntimeException unavailable) {
                pending=null;
                ctl.show(mask);
            }
        }
        @Override public void onReady(android.view.WindowInsetsAnimationController controller,int types) {
            if(pending==null||!owner.transparent||!controller.isReady())return;
            controller.setInsetsAndAlpha(controller.getShownStateInsets(),1f,1f);
            controller.finish(true);
        }
        @Override public void onCancelled(android.view.WindowInsetsAnimationController controller) { pending=null; }
        @Override public void onFinished(android.view.WindowInsetsAnimationController controller) { pending=null; }

        void release() {
            scheduled=false;
            setWindowInsetsAnimationCallback(null);
            removeCallbacks(this);
            if(pending!=null)pending.cancel();
            pending=null;
            if(getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)getParent()).removeView(this);
        }
    }

    private static final class Handoff implements android.view.ViewTreeObserver.OnWindowFocusChangeListener,
            android.view.ViewTreeObserver.OnPreDrawListener, Runnable {
        final int orientation;
        float alpha;
        boolean transparent,blocked;
        boolean statusHidden,lightIcons,fullScreen;
        int barColor;
        private java.lang.ref.WeakReference<android.view.Window> stagingWindow;
        private java.lang.ref.WeakReference<TicketBar> bar;

        // Unity can request immersive mode on its first focus, well after
        // onCreate. Only the transparent bridge shares the launcher's bars.
        private void watchBars(android.view.Window w) {
            stagingWindow=new java.lang.ref.WeakReference<>(w);
            android.view.View decor=w.getDecorView();
            if(android.os.Build.VERSION.SDK_INT>=30 && decor instanceof android.view.ViewGroup)
                bar=new java.lang.ref.WeakReference<>(new TicketBar((android.view.ViewGroup)decor,this));
            decor.getViewTreeObserver().addOnWindowFocusChangeListener(this);
            decor.getViewTreeObserver().addOnPreDrawListener(this);
            decor.post(this);
        }
        private void stopWatching() {
            android.view.Window w=stagingWindow!=null?stagingWindow.get():null;
            stagingWindow=null;
            if(android.os.Build.VERSION.SDK_INT>=30 && bar!=null) {
                TicketBar child=bar.get();
                bar=null;
                if(child!=null)child.release();
            }
            if(w==null)return;
            android.view.View decor=w.getDecorView();
            decor.removeCallbacks(this);
            android.view.ViewTreeObserver tree=decor.getViewTreeObserver();
            if(tree.isAlive()) {
                tree.removeOnWindowFocusChangeListener(this);
                tree.removeOnPreDrawListener(this);
            }
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            android.view.Window w=stagingWindow!=null?stagingWindow.get():null;
            if(!transparent||w==null)return;
            if(focused) {
                // Reconcile after the Activity and player have handled focus.
                w.getDecorView().post(this);
            } else if(w.getContext() instanceof Activity &&
                    com.lody.virtual.client.automation.LimbusEmbedded.activeFor((Activity)w.getContext()))stopWatching();
        }
        @Override public void run() {
            android.view.Window w=stagingWindow!=null?stagingWindow.get():null;
            if(transparent&&w!=null)ticketBars(w);
        }
        @Override public boolean onPreDraw() {
            android.view.Window w=stagingWindow!=null?stagingWindow.get():null;
            if(!transparent||w==null||android.os.Build.VERSION.SDK_INT<30)return true;
            android.view.View decor=w.getDecorView();
            android.view.WindowInsets insets=decor.getRootWindowInsets();
            if(decor.hasWindowFocus()&&insets!=null&&!insets.isVisible(android.view.WindowInsets.Type.statusBars())) {
                statusHidden=true;
                TicketBar child=bar==null?null:bar.get();
                if(child!=null)child.requestShown();else ticketBars(w);
            }
            return true;
        }
        private void ticketBars(android.view.Window w) {
            if(android.os.Build.VERSION.SDK_INT<30)return;
            android.view.WindowInsetsController ctl=w.getInsetsController();
            if(ctl==null)return;
            int light=android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            int mask=android.view.WindowInsets.Type.statusBars();
            if(!transparent) {
                barColor=w.getStatusBarColor();
                fullScreen=(w.getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)!=0;
                android.view.WindowInsets insets=w.getDecorView().getRootWindowInsets();
                statusHidden=fullScreen || insets!=null && !insets.isVisible(mask);
                lightIcons=(ctl.getSystemBarsAppearance()&light)!=0;
            }
            if((w.getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)!=0) {
                fullScreen=true;
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
            if(w.getStatusBarColor()!=android.graphics.Color.TRANSPARENT)w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
            if((ctl.getSystemBarsAppearance()&light)==0)ctl.setSystemBarsAppearance(light,light);
            TicketBar child=bar==null?null:bar.get();
            if(child==null || (!child.scheduled && child.pending==null))ctl.show(mask);
        }
        Handoff(ActivityInfo info,int preference) {
            orientation=select(info.packageName,info.name,info.screenOrientation,preference);
        }
        void begin(Activity a,IBinder token) {
            // The launcher keeps rendering underneath while Unity creates its first
            // surface. Do not leave an invisible, interactive window on a failed launch.
            android.view.Window w=a.getWindow();
            w.getDecorView().postDelayed(()->{
                if(STARTS.get(token)!=this)return;
                // Keep the launcher visible while the focused game prepares its first
                // frame, but restore the physical window on failure or lost focus.
                if(!a.hasWindowFocus() || !pending())reveal(a);
                // Let a slow window receive focus before restoring its orientation.
                // The display owner consumes the portrait request when it attaches.
                if(!com.lody.virtual.client.automation.LimbusEmbedded.activeFor(a)) {
                    w.getDecorView().postDelayed(()->{
                        if(STARTS.get(token)!=this)return;
                        reveal(a);
                        if(!com.lody.virtual.client.automation.LimbusEmbedded.activeFor(a))release(a);
                    }, 12000);
                }
            },3000);
            if(android.os.Build.VERSION.SDK_INT>=34)a.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,0,0);
            else a.overridePendingTransition(0,0);
            if(android.os.Build.VERSION.SDK_INT<30 || transparent)return;
            // The ticket uses a non-occluding host before onCreate. Android's
            // convertToTranslucent returns whether occlusion *changed*. With the
            // right host false is normal. The Unity window must still yield the
            // visible frame and input until its first buffer reaches the ticket.
            a.setTranslucent(true);
            // The translucent Unity host owns the system bars even at 1% alpha.
            // Keep the launcher's light surface readable until focus is handed back.
            ticketBars(w);
            transparent=true;
            watchBars(w);
            android.view.WindowManager.LayoutParams params=w.getAttributes();
            alpha=params.alpha;
            blocked=(params.flags&android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)!=0;
            params.flags|=android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            // A fully transparent window cannot acquire input focus on some OEMs.
            // Preserve focus for the display handoff while keeping touches disabled.
            params.alpha=.01f;
            w.setAttributes(params);
        }
        void reveal(Activity a) {
            stopWatching();
            if(!transparent || a.isDestroyed())return;
            android.view.Window w=a.getWindow();
            android.view.WindowManager.LayoutParams params=w.getAttributes();
            params.alpha=alpha;
            if(!blocked)params.flags&=~android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            w.setAttributes(params);
            if(android.os.Build.VERSION.SDK_INT>=30) {
                w.setStatusBarColor(barColor);
                if(fullScreen)w.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
                android.view.WindowInsetsController ctl=w.getInsetsController();
                if(ctl!=null){
                    int light=android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    ctl.setSystemBarsAppearance(lightIcons?light:0,light);
                    if(statusHidden)ctl.hide(android.view.WindowInsets.Type.statusBars());
                }
                a.setTranslucent(false);
            }
            transparent=false;
        }
    }

    /** Do not request decor before the game has applied its theme and window features.
     * Inflating it during prepare() permanently installs the stub's title bar. */
    public static void contentReady(Activity activity) {
        if(STARTS.isEmpty())return;
        IBinder token=mirror.android.app.Activity.mToken.get(activity);
        Handoff start=STARTS.get(token);
        if(start==null)return;
        try { start.begin(activity,token); }catch(RuntimeException unavailable){release(activity);}
    }

    public static void release(Activity activity) {
        if(activity==null)return;
        IBinder token=mirror.android.app.Activity.mToken.get(activity);
        Handoff saved=STARTS.remove(token);
        if(saved==null)return;
        ActivityInfo info=mirror.android.app.Activity.mActivityInfo.get(activity);
        REQUESTS.remove(token);
        if(activity.isDestroyed())return;
        try { saved.reveal(activity); }catch(RuntimeException ignored){ }
        // Vendor ROMs may reject clearing the transition after a task switch.
        // That must not strand the game in the ticket's temporary portrait mode.
        if(android.os.Build.VERSION.SDK_INT>=34)try {
            activity.clearOverrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN);
        }catch(RuntimeException ignored){ }
        try {
            if(info!=null)remember(token,info.packageName,info.name,VirtualCore.getConfig().getLimbusGameOrientation());
            activity.setRequestedOrientation(fullscreen(saved.orientation));
        }catch(RuntimeException error){ VLog.w("GameOrientation","Unable to restore fullscreen direction"); }
    }

    public static int fullscreen(int orientation) {
        return orientation==ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
                orientation==ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE ||
                orientation==ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE ||
                orientation==ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ?
                orientation:ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
    }

    /** The game has a landscape-only surface. Login and floating windows keep their own orientation. */
    public static void recoverFullscreen(Activity activity) {
        try {
            IBinder token=mirror.android.app.Activity.mToken.get(activity);
            ActivityInfo info=mirror.android.app.Activity.mActivityInfo.get(activity);
            if(!isGameSurface(info)||token==null||STARTS.containsKey(token)||pending()||
                    activity.isInMultiWindowMode()||activity.isInPictureInPictureMode())return;
            int preference=VirtualCore.getConfig().getLimbusGameOrientation();
            remember(token,info.packageName,info.name,preference);
            int orientation=fullscreen(select(info.packageName,info.name,info.screenOrientation,preference));
            // A cached requested direction is not proof that the actual surface rotated.
            activity.setRequestedOrientation(orientation);
        }catch(RuntimeException error){VLog.w("GameOrientation","Fullscreen orientation request unavailable");}
    }

    public static int select(String packageName, String className, int original, int preference) {
        if (!isGameSurface(packageName, className)) return original;
        return preference == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                || preference == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                || preference == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ? preference : original;
    }

    public static int resolve(ActivityInfo info) {
        if (info == null) return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if (!isGameSurface(info)) return info.screenOrientation;
        if (pending()) return homeDirection();
        try {
            return select(info.packageName, info.name, info.screenOrientation,
                    VirtualCore.getConfig().getLimbusGameOrientation());
        } catch (RuntimeException e) {
            return info.screenOrientation;
        }
    }

    /** Register before Unity.onCreate: Unity also requests orientation later from its render thread. */
    public static boolean prepare(Activity activity) {
        try {
            ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
            if (!isGameSurface(info)) return false;
            IBinder token = mirror.android.app.Activity.mToken.get(activity);
            int preference = VirtualCore.getConfig().getLimbusGameOrientation();
            if(token!=null && (STARTS.containsKey(token)||pending())) {
                if(!STARTS.containsKey(token)){
                    Handoff start=new Handoff(info,preference);
                    STARTS.put(token,start);
                    REQUESTS.put(token,homeDirection());
                }
                return true;
            }
            remember(token, info.packageName, info.name, preference);
            VLog.i("GameOrientation", "Game surface preference=%d original=%d", preference, info.screenOrientation);
            return token != null && REQUESTS.containsKey(token);
        } catch (RuntimeException e) {
            VLog.w("GameOrientation", "Unable to prepare game orientation: %s", e.getClass().getSimpleName());
            return false;
        }
    }

    public static void remember(IBinder token, String packageName, String className, int preference) {
        if (token == null) return;
        int requested = select(packageName, className, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, preference);
        if (requested == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) REQUESTS.remove(token);
        else REQUESTS.put(token, requested);
    }

    public static void forget(IBinder token) {
        if (token != null) {
            REQUESTS.remove(token);
            Handoff start=STARTS.remove(token);
            if(start!=null)start.stopWatching();
        }
    }

    /** AM (8-9), ATM (10-11) and ActivityClient (12+) share this exact token-scoped request. */
    public static void rewriteRequest(String methodName, Object[] args) {
        if (!"setRequestedOrientation".equals(methodName) || args == null || args.length != 2
                || !(args[0] instanceof IBinder) || !(args[1] instanceof Integer)) return;
        Integer requested = REQUESTS.get((IBinder) args[0]);
        if (requested != null) args[1] = requested;
    }

    public static boolean apply(Activity activity) {
        try {
            ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
            if (!isGameSurface(info)) return false;
            int requested = STARTS.containsKey(mirror.android.app.Activity.mToken.get(activity))
                    ? homeDirection()
                    : select(info.packageName, info.name, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                    VirtualCore.getConfig().getLimbusGameOrientation());
            if (requested == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) return false;
            if (activity.getRequestedOrientation() != requested) activity.setRequestedOrientation(requested);
            return true;
        } catch (RuntimeException e) {
            VLog.w("GameOrientation", "Unable to apply game orientation: %s", e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isGameSurface(ActivityInfo info) {
        return info != null && isGameSurface(info.packageName, info.name);
    }

    private static boolean isGameSurface(String packageName, String className) {
        return "com.ProjectMoon.LimbusCompany".equals(packageName)
                && ("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(className)
                || "com.unity3d.player.UnityPlayerActivity".equals(className));
    }
}
