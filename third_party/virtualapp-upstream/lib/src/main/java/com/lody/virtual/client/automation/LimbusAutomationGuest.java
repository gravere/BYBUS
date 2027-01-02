package com.lody.virtual.client.automation;

import android.app.Activity;
import android.os.SystemClock;
import java.nio.file.Files;
import com.lody.virtual.client.NativeEngine;
import org.json.JSONObject;
import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.app.KeyguardManager;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.SurfaceView;
import android.view.Window;
import android.view.MotionEvent;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationTargetException;
import org.json.JSONArray;

/** Copies captured state and delivers narrowly validated ordinary touch input to the current game surface. */
public final class LimbusAutomationGuest {
    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "bybus-game-observer"); t.setDaemon(true); return t;
    });
    private static File directory;
    private static ScheduledFuture<?> polling;
    private static long nextPollAt, fastUntil;
    private static android.os.FileObserver commands;
    private static void stopCommands() {
        if (commands != null) commands.stopWatching();
        commands = null;
        fastUntil = 0;
    }
    @SuppressWarnings("deprecation")
    private static void watchCommands(long id, File dir) {
        stopCommands();
        try {
            commands = new android.os.FileObserver(dir.getAbsolutePath(),
                    android.os.FileObserver.MOVED_TO | android.os.FileObserver.CLOSE_WRITE) {
                final java.util.concurrent.atomic.AtomicBoolean queued = new java.util.concurrent.atomic.AtomicBoolean();
                @Override public void onEvent(int event, String path) {
                    if (!"input.json".equals(path) || !queued.compareAndSet(false,true)) return;
                    worker.execute(() -> {
                        queued.set(false);
                        synchronized (LimbusAutomationGuest.class) {
                            if (id != activityGeneration || commands != this) return;
                            nextPollAt = 0;
                            fastUntil = SystemClock.elapsedRealtime() + 1200;
                        }
                        poll(id);
                    });
                }
            };
            commands.startWatching();
        } catch (RuntimeException ignored) { stopCommands(); } // timed fallback remains
    }
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static long activityGeneration;
    private static final LimbusObservationPayload payloadCache=new LimbusObservationPayload();
    private static final LimbusPollTask pollTask=new LimbusPollTask();
    private static String lastWindowState;
    private static String lastParkReport="";
    private static String lastPayload;
    private static final long observerStarted = SystemClock.elapsedRealtime();
    private static String lastInputId;
    private static JSONObject lastUserInput;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.ExecutorService windowWriter = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bybus-window-observer"); t.setDaemon(true); return t;
    });
    // Main-thread lifecycle state, independent of native capture and its worker queue.
    private static volatile WeakReference<Activity> windowActivity = new WeakReference<>(null);
    private static final Runnable windowHeartbeat = new Runnable() {
        @Override public void run() {
            Activity activity=windowActivity.get();
            if(activity==null)return;
            LimbusCruiseDisplay.foregroundFocused(activity);
            writeWindow(activity);
            main.postDelayed(this,500);
        }
    };
    private static boolean injecting;
    private static final LimbusGestureOwnership gestures = new LimbusGestureOwnership();
    // The foreground window and the window which received DOWN can differ during a
    // display handoff. Only a matching stream can finish a physical gesture.
    private static WeakReference<Activity> manualWindow = new WeakReference<>(null);
    private static long manualDownTime = -1;
    private static volatile boolean teamCodeEditor;
    private static final String TEAM_POPUP="LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup";
    private static final LimbusTeamEditorSample privateEditor=new LimbusTeamEditorSample();

    /** Called under the observer lock. The foreground heartbeat is deliberately
     * stopped on pause, but a private-display roster can open a Unity keyboard.
     * Inspect only an actual deck-code popup, on the UI thread. */
    private static boolean observeEditor(Activity owner,long generation,JSONObject frame) {
        if(!LimbusCruiseDisplay.owns(owner)) {
            privateEditor.clear();
            return teamCodeEditor;
        }
        JSONArray models=frame.optJSONArray("models");
        int popup=0;
        if(models!=null)for(int i=0;i<models.length();i++) {
            JSONObject m=models.optJSONObject(i);
            if(m==null||!TEAM_POPUP.equals(m.optString("type")))continue;
            if(popup!=0){privateEditor.clear();return false;}
            popup=m.optInt("instance");
        }
        final long epoch=LimbusCruiseDisplay.epoch(),now=SystemClock.elapsedRealtime();
        final long ticket=privateEditor.request(generation,epoch,popup,now);
        if(ticket!=0)main.post(()->{
            boolean visible=LimbusTeamCodeInput.sample(owner);
            synchronized(LimbusAutomationGuest.class) {
                if(activityGeneration==generation&&foreground.get()==owner&&LimbusCruiseDisplay.owns(owner)&&
                   LimbusCruiseDisplay.epoch()==epoch)privateEditor.report(ticket,SystemClock.elapsedRealtime(),visible);
            }
        });
        return privateEditor.open(now);
    }

    private static final LimbusAutomationActivity.ResumeState<Activity> resumedWindow =
            new LimbusAutomationActivity.ResumeState<>();
    private static final java.util.WeakHashMap<Activity, WeakReference<Window.Callback>> touchCallbacks = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<Activity, WeakReference<Window.Callback>> originalCallbacks = new java.util.WeakHashMap<>();

    public static synchronized void configure(String path) {
        directory = path == null ? null : new File(path);
        recordObserver("configured", null);
    }

    // Credentials and account consent are separate Android activities. They must
    // never inherit an input observer or the Unity background-rendering lease.
    public static void identityUiRequested() {
        LimbusIdentityWindow.requested();
    }

    static synchronized void suspendForIdentity(Activity activity) {
        resumedWindow.leave(activity);
        LimbusCruiseDisplay.guestWindowOpened();
        if (windowActivity.get()==activity) {
            windowActivity.clear();main.removeCallbacks(windowHeartbeat);writeWindow(null);
        }
        if (foreground.get()==activity) suspendPlayerObserver();
    }

    private static void suspendPlayerObserver() {
        foreground.clear();
        ++activityGeneration;
        if (polling != null) polling.cancel(false);
        stopCommands();
        polling = null;
        pollTask.clear();
        payloadCache.clear();
        lastWindowState=null;
        lastPayload=null;
    }

    public static synchronized void resumed(Activity activity) {
        if (directory == null) return;
        if (!isGame(activity)) {
            resumedWindow.clear();
            if (foreground.get()!=null || polling!=null) suspendPlayerObserver();
            recordObserver("not_player", activity);
            LimbusCruiseDisplay.guestWindowOpened();
            main.post(() -> {windowActivity.clear();main.removeCallbacks(windowHeartbeat);writeWindow(null);});
            return;
        }
        if (LimbusIdentityWindow.defer(activity)) return;
        if (!enabled(directory)) { LimbusCruiseDisplay.foregrounded(activity); shutdown(); return; }
        // Application callbacks and Instrumentation can both report resume.
        // Do not reset a healthy observer or invalidate an in-flight input.
        if (!resumedWindow.enter(activity, polling != null && !polling.isDone())) return;
        if (gestures.manualActive() && manualWindow.get()!=activity) clearManualWindow();
        LimbusCruiseDisplay.foregrounded(activity);
        foreground = new WeakReference<>(activity);
        main.post(() -> {
            windowActivity=new WeakReference<>(activity);
            main.removeCallbacks(windowHeartbeat);
            windowHeartbeat.run();
        });
        installTouchObserver(activity);
        final long id = ++activityGeneration;
        if (polling != null) polling.cancel(false);
        nextPollAt = 0;
        lastParkReport="";
        watchCommands(id,directory);
        polling = worker.scheduleWithFixedDelay(() -> poll(id), 0, 50, TimeUnit.MILLISECONDS);
        recordObserver("attached", activity);
        android.util.Log.i("LimbusAutomation", "observer=attached pid=" + android.os.Process.myPid()
                + " activity=" + activity.getClass().getName());
    }

    public static synchronized void paused(Activity activity) {
        resumedWindow.leave(activity);
        if (manualWindow.get()==activity) finishManual(activity,null);
        if (foreground.get() != activity) return;
        if (LimbusIdentityWindow.paused(activity)) return;
        armBeforeLeaving(activity);
        LimbusCruiseDisplay.paused(activity);
        // onUserLeaveHint is absent for screen-off and some task switches. Keep the
        // observer alive until the same game's private-display handoff is resolved.
        if(LimbusCruiseDisplay.armed(activity))LimbusCruiseDisplay.leaving(activity);
        if(windowActivity.get()==activity) {
            windowActivity.clear();main.removeCallbacks(windowHeartbeat);writeWindow(null);
        }
        if(LimbusCruiseDisplay.owns(activity)||LimbusCruiseDisplay.inputTransitioning())return;
        suspendPlayerObserver();
        final long id = activityGeneration;
        worker.execute(() -> {
            synchronized (LimbusAutomationGuest.class) {
                if (id != activityGeneration || foreground.get() != null) return;
                NativeEngine.nativeReadLimbusAutomation(0, 0, 0);
                NativeEngine.nativeLimbusBattleFeatures(0,null);
                writeStatus("game_not_foreground");
            }
        });
    }

    private static boolean isGame(Activity a) {
        if(a == null || !"com.ProjectMoon.LimbusCompany".equals(a.getPackageName())) return false;
        for(Class<?> type=a.getClass(); type!=null; type=type.getSuperclass())
            if(LimbusAutomationActivity.isPlayerClass(type.getName())) return true;
        return false;
    }

    public static void leaving(Activity activity) {
        if(LimbusIdentityWindow.blocks(activity))return;
        if(directory!=null&&isGame(activity)) {
            armBeforeLeaving(activity);
            LimbusCruiseDisplay.leaving(activity);
        }
    }
    /** HOME can arrive before the first asynchronous observer tick after Start.
     * Read only the existing durable task; never create or resume a paused task. */
    private static void armBeforeLeaving(Activity activity) {
        File dir=directory;
        if(com.lody.virtual.BuildConfig.ENTRANCE_ONLY_QA || dir==null||activity==null||foreground.get()!=activity||LimbusCruiseDisplay.armed(activity))return;
        File file=new File(dir,"cruise.json");
        if(!file.isFile()||file.length()>512*1024||!enabled(dir))return;
        JSONObject task=read(dir,"cruise.json");
        if(task!=null&&LimbusCruiseLifecycle.active(task.optString("status")))
            LimbusCruiseDisplay.prepare(activity,task.optString("id"));
    }
    public static void stopped(Activity activity) {
        if(directory!=null&&isGame(activity))LimbusCruiseDisplay.stopped(activity);
    }
    public static void destroyed(Activity activity) {
        if(directory!=null&&isGame(activity))LimbusCruiseDisplay.close(activity);
    }
    private static final class VisibleWindow {
        final long epoch=LimbusCruiseDisplay.epoch(), at=SystemClock.elapsedRealtime();
        final WeakReference<Activity> owner;
        VisibleWindow(Activity a){owner=new WeakReference<>(a);}
    }
    private static volatile VisibleWindow visibleMulti;
    private static int lastWindowBits=-1;
    static boolean canUseWindow(Activity activity) {
        // Local dispatch only. An overlay, a launcher or a login dialog can
        // never become the target, even when another app has physical focus.
        return activity!=null && windowActivity.get()==activity &&
            LimbusGameResolution.visibleSystemWindow(activity);
    }
    private static boolean inputWindow(Activity activity) {
        return activity!=null && (activity.hasWindowFocus() || LimbusCruiseDisplay.owns(activity) || canUseWindow(activity));
    }
    private static boolean inputPowerReady(Activity activity) {
        if(activity==null)return false;
        if(LimbusCruiseDisplay.owns(activity))return LimbusCruiseDisplay.inputRoot(activity)!=null;
        return activity.getSystemService(PowerManager.class).isInteractive() &&
            !activity.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private static void poll(long id) {
        File dir;
        synchronized (LimbusAutomationGuest.class) {
            if (id != activityGeneration || foreground.get() == null) return;
            if (SystemClock.elapsedRealtime() < nextPollAt) return;
            nextPollAt = SystemClock.elapsedRealtime() + 650;
            dir = directory;
        }
        if (dir == null) return;
        if (!enabled(dir)) { shutdown(); return; }
        try {
            File request = new File(dir, "observe.json");
            boolean requested = false;
            if (request.isFile() && request.length() <= 4096) {
                byte[] bytes = Files.readAllBytes(request.toPath());
                JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                long until = json.optLong("untilElapsed", 0);
                long now = SystemClock.elapsedRealtime();
                requested = json.optInt("schema") == 1 && until > now && until-now <= 15*60_000L;
            }
            JSONObject task = readPollTask(dir);
            String phase = task == null ? "" : task.optString("status");
            boolean running=LimbusCruiseLifecycle.active(phase);
            Activity current;
            synchronized (LimbusAutomationGuest.class) {
                if (id != activityGeneration) return;
                current=foreground.get();
                if(current==null)return;
                if(running) {
                    long now = SystemClock.elapsedRealtime();
                    nextPollAt = now + (now < fastUntil ? 0 : 180);
                }
            }
            // processInput is intentionally silent while paused. A cancellation, however,
            // needs a receipt even if Unity is parked and never produces another frame.
            // This poll and the pre-DOWN claim run on the same single worker.
            JSONObject candidate = running || task != null && task.has("pending") ? read(dir, "input.json") : null;
            if (LimbusInputCancellation.unconsumed(task,candidate,lastInputId,android.os.Process.myPid(),
                    observerStarted,SystemClock.elapsedRealtime())) {
                String cancelledId = candidate.optString("id");
                JSONObject prior = read(dir, "input-result.json");
                lastInputId = cancelledId;
                if (prior == null || !cancelledId.equals(prior.optString("id"))) reportInput(dir,cancelledId,false);
            }
            if(running&&!com.lody.virtual.BuildConfig.ENTRANCE_ONLY_QA)LimbusCruiseDisplay.prepare(current,task.optString("id"));
            else LimbusCruiseDisplay.park(current);
            JSONObject displayCommand=read(dir,"display-command.json");
            if(!LimbusEmbedded.owns(current) && displayCommand!=null && displayCommand.optInt("pid")==android.os.Process.myPid() &&
                displayCommand.optLong("untilElapsed")>SystemClock.elapsedRealtime())LimbusCruiseDisplay.restore(current);
            boolean foregroundWindow=windowActivity.get()==current;
            if(!running&&!foregroundWindow&&!LimbusEmbedded.visible()) {
                // A stale host observation lease must not keep a parked Unity scene active.
                synchronized (LimbusAutomationGuest.class) {
                    if(id!=activityGeneration)return;
                    NativeEngine.nativeReadLimbusAutomation(0,0,0);
                    NativeEngine.nativeLimbusAutomationInputFrame(0);
                    NativeEngine.nativeLimbusBattleFeatures(0,null);
                    nextPollAt=SystemClock.elapsedRealtime()+1000;
                    String report=phase+":"+LimbusCruiseDisplay.status()+":"+LimbusCruiseDisplay.epoch()+":"+
                        LimbusCruiseDisplay.audioMuteRequested()+":"+LimbusCruiseDisplay.inputTransitioning();
                    if(!report.equals(lastParkReport)) {
                        writeStatus("game_not_foreground");
                        lastParkReport=report;
                    }
                }
                return;
            }
            synchronized(LimbusAutomationGuest.class) {lastParkReport="";}
            requested = com.lody.virtual.BuildConfig.ENTRANCE_ONLY_QA || running || requested || "paused".equals(phase);
            JSONObject battleOptions=task==null?null:task.optJSONObject("battleOptions");
            if (!LimbusHelmCapture.usesOrders(task)) battleOptions=null;
            JSONArray egoRules=battleOptions==null?null:battleOptions.optJSONArray("egoRules");
            int[] selectedEgos=new int[egoRules==null?0:Math.min(24,egoRules.length())*2];
            for(int i=0;i<selectedEgos.length/2;i++){JSONObject rule=egoRules.optJSONObject(i);
                if(rule!=null){selectedEgos[2*i]=rule.optInt("identity");selectedEgos[2*i+1]=rule.optInt("ego");}}
            JSONObject helm=battleOptions==null?null:battleOptions.optJSONObject("smart");
            int tactics=LimbusHelmCapture.flags(task,helm);
            if(com.lody.virtual.BuildConfig.SPIDER_EXECUTION_QA&&LimbusHelmCapture.spiderExecutionQa(helm,true))
                tactics|=LimbusHelmCapture.SPIDER_EXECUTION_TRACE;
            int parts=running&&selectedEgos.length>0&&LimbusEgoInput.observeRoseParts(task)?32:0;
            NativeEngine.nativeLimbusBattleFeatures(running&&battleOptions!=null?
                ((egoRules!=null&&egoRules.length()>0?1:0)|(battleOptions.optBoolean("accelerateEgo")?2:0)|
                tactics|parts):0,selectedEgos);
            if(!requested) {
                synchronized (LimbusAutomationGuest.class) { nextPollAt=SystemClock.elapsedRealtime()+2500; }
            }
            String payload;
            int target = running && candidate != null && !candidate.optBoolean("cancelled") &&
                candidate.optLong("expires") >= SystemClock.elapsedRealtime() ? candidate.optInt("control") : 0;
            synchronized (LimbusAutomationGuest.class) {
                if (id != activityGeneration || foreground.get() == null) return;
                payload = NativeEngine.nativeReadLimbusAutomation(2000, requested ? target : -1,
                    requested && target!=0 && ("battle_ego_slot".equals(candidate.optString("purpose")) ||
                        "battle_smart".equals(candidate.optString("purpose"))) ? candidate.optInt("slotEnd") : 0);
            }
            if (payload == null || payload.length() > 512*1024) return;
            LimbusObservationPayload.Frame captured=payloadCache.read(payload,SystemClock.elapsedRealtime(),SystemClock.uptimeMillis());
            boolean changed=captured.changed;
            JSONObject json=captured.value;
            if(changed) {
                if(json.has("inventory"))saveInventory(dir,json);
                try {saveFormations(dir,json);} catch(Exception ignored) {json.put("catalogStatus","write_failed");}
            }
            if(!requested)return;
            if ("observing".equals(json.optString("status"))) {
                long age = SystemClock.uptimeMillis() - json.optLong("capturedMs", -1);
                if (age < 0 || age > 2000) { writeStatus("waiting_for_capture"); return; }
            }
            synchronized (LimbusAutomationGuest.class) {
                if (id != activityGeneration || foreground.get() == null) return;
                if(changed && "observing".equals(json.optString("status")) && !json.optBoolean("truncated")) {
                    try { saveMirrorGiftRegistry(dir,json); } catch(Exception ignored) { /* QA cache, not input state */ }
                }
                json.put("focused", foreground.get().hasWindowFocus());
                boolean editor=observeEditor(foreground.get(),id,json);
                json.put("teamCodeEditor",editor);
                json.put("privateDisplay",LimbusCruiseDisplay.owns(foreground.get()));
                json.put("displayTransition",LimbusCruiseDisplay.inputTransitioning());
                json.put("displayState",LimbusCruiseDisplay.status());
                long visibleTicket=LimbusEmbedded.visibleTicket();
                if(visibleTicket>0)json.put("previewTicket",visibleTicket);
                json.put("audioMuteRequested",LimbusCruiseDisplay.audioMuteRequested());
                json.put("displayEpoch",LimbusCruiseDisplay.epoch());
                VisibleWindow shown=visibleMulti;
                boolean multi=shown!=null && shown.owner.get()==foreground.get() && windowActivity.get()==foreground.get() &&
                    shown.epoch==json.optLong("displayEpoch") && SystemClock.elapsedRealtime()-shown.at<1500;
                json.put("multiWindowReady",multi);
                if(multi)json.put("multiWindowAt",shown.at).put("multiWindowEpoch",shown.epoch);
                else {json.remove("multiWindowAt");json.remove("multiWindowEpoch");}
                json.put("displayFrames",LimbusCruiseDisplay.frames());
                json.put("displayLastFrameElapsed",LimbusCruiseDisplay.lastFrameElapsed());
                json.put("touchActive",gestures.manualActive());
                if (lastUserInput != null) json.put("lastUserInput", lastUserInput);
                String windowState=visibleTicket+":"+multi+":"+json.optBoolean("focused")+":"+editor+":"+json.optBoolean("privateDisplay")+":"+
                    json.optBoolean("displayTransition")+":"+json.optString("displayState")+":"+json.optLong("displayEpoch")+":"+
                    gestures.manualActive()+":"+(lastUserInput==null?0:lastUserInput.optLong("at"));
                if(changed||!windowState.equals(lastWindowState)) {
                    write(dir,json.toString());lastWindowState=windowState;
                }
                lastPayload=payload;
            }
            if(running)processInput(dir, id, json);
        } catch (Exception e) {
            // Error classification only: neither private UI text nor account data enter logcat.
            synchronized (LimbusAutomationGuest.class) {
                if (id == activityGeneration && foreground.get() != null) {
                    writeStatus("observation_io_error",e.getClass().getSimpleName());
                }
            }
        }
    }

    private static JSONObject entranceTrial(File dir) {
        JSONObject task = read(dir, "entrance-qa-task.json");
        if (task == null || task.optInt("schema") != 1 || !"running".equals(task.optString("status"))
                || task.optInt("pid") != android.os.Process.myPid()) return null;
        long now = SystemClock.elapsedRealtime(), started = task.optLong("started"), end = task.optLong("expires");
        return started > 0 && end - started == 24000 && now >= started && now < end ? task : null;
    }

    private static JSONObject inputTask(File dir, JSONObject request) {
        if (!com.lody.virtual.BuildConfig.ENTRANCE_ONLY_QA) return read(dir, "cruise.json");
        return "plan_navigate".equals(request.optString("purpose"))
                && !request.has("holdMs") && !request.has("dragX") && !request.has("dragY")
                && !request.has("battleStartReplan") ? entranceTrial(dir) : null;
    }

    private static JSONObject readPollTask(File dir) {
        if (com.lody.virtual.BuildConfig.ENTRANCE_ONLY_QA) return entranceTrial(dir);
        try {
            File file = new File(dir,"cruise.json");
            return pollTask.read(file.isFile() && file.length() <= 512 * 1024 ?
                    Files.readAllBytes(file.toPath()) : null);
        } catch (Exception ignored) { pollTask.clear(); return null; }
    }

    private static JSONObject read(File dir, String name) {
        try {
            File file = new File(dir, name);
            if (!file.isFile() || file.length() > 512 * 1024) return null;
            return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (Exception ignored) { return null; }
    }

    /** Window visibility has its own heartbeat; render/capture gaps do not hide the overlay. */
    private static void writeWindow(Activity activity) {
        File dir=directory;if(dir==null)return;
        try {
            teamCodeEditor=activity!=null&&LimbusTeamCodeInput.editor(activity)!=null;
            // onPause clears windowActivity immediately. A temporary decor layout/visibility
            // change inside the same resumed game is not an app switch and must not blink the overlay.
            boolean visible=activity!=null&&!activity.isDestroyed()&&!activity.isFinishing()&&
                windowActivity.get()==activity&&
                !LimbusCruiseDisplay.owns(activity)&&!LimbusCruiseDisplay.inputTransitioning()&&
                activity.getSystemService(PowerManager.class).isInteractive()&&
                !activity.getSystemService(KeyguardManager.class).isKeyguardLocked();
            boolean multi=visible&&canUseWindow(activity);
            visibleMulti=multi?new VisibleWindow(activity):null;
            int bits=(visible?1:0)|(multi?2:0)|(visible&&activity.hasWindowFocus()?4:0);
            if(bits!=lastWindowBits) {
                lastWindowBits=bits;
                android.util.Log.i("BybusViewport","game visible="+visible+" windowed="+multi+" focus="+((bits&4)!=0));
            }
            String payload=new JSONObject().put("schema",1).put("pid",android.os.Process.myPid())
                .put("foreground",visible).put("focused",visible&&activity.hasWindowFocus()).put("multiWindow",multi)
                .put("observedElapsed",SystemClock.elapsedRealtime()).toString();
            windowWriter.execute(()->{try{writeFile(dir,"window.json",payload);}catch(Exception ignored){}});
        }catch(Exception ignored){}
    }

    private static boolean enabled(File dir) {
        JSONObject gate = read(dir, "enabled.json");
        return gate != null && gate.optInt("schema") == 1 && gate.optBoolean("enabled", false);
    }

    private static synchronized void shutdown() {
        recordObserver("stopped", foreground.get());
        clearManualWindow();
        resumedWindow.clear();
        LimbusCruiseDisplay.close(foreground.get());
        NativeEngine.disableLimbusAutomation();
        final long stoppedGeneration=++activityGeneration;
        if (polling != null) polling.cancel(false);
        stopCommands();
        polling = null; foreground.clear(); lastPayload = null; pollTask.clear();payloadCache.clear();lastWindowState=null;directory = null;
        main.post(() -> {
            synchronized (LimbusAutomationGuest.class) {
                if(activityGeneration!=stoppedGeneration)return;
                windowActivity.clear();main.removeCallbacks(windowHeartbeat);
                for (java.util.Map.Entry<Activity, WeakReference<Window.Callback>> entry : originalCallbacks.entrySet()) {
                    Activity a=entry.getKey(); WeakReference<Window.Callback> wrapper=touchCallbacks.get(a);
                    Window.Callback original=entry.getValue().get();
                    if (a!=null && original!=null && wrapper!=null && a.getWindow().getCallback()==wrapper.get())
                        a.getWindow().setCallback(original);
                }
                touchCallbacks.clear(); originalCallbacks.clear();
            }
        });
        // The process can outlive the switch. Cancel polling, not its reusable executor.
    }

    private static void processInput(File dir, long activityId, JSONObject frame) {
        if(gestures.manualActive())return;
        JSONObject request = read(dir, "input.json");
        if (request == null || request.optBoolean("cancelled")) return;
        // Wait for the render thread's hit test of this exact target, without queuing past expiry.
        if (request.optLong("expires") >= SystemClock.elapsedRealtime() &&
            (frame.optBoolean("truncated") || frame.optInt("hitTestTarget") != request.optInt("control") ||
             frame.optInt("hitTestEnd") != request.optInt("slotEnd") ||
             frame.optLong("capturedElapsed") < request.optLong("createdAt"))) return;
        String id = request.optString("id");
        synchronized (LimbusAutomationGuest.class) {
            if (id.isEmpty() || id.equals(lastInputId)) return;
            lastInputId = id; // Consumed even if rejected. Never replay it after returning to the app.
        }
        main.post(() -> {
            boolean scheduled = false;
            boolean attempted = false;
            boolean captureDeferred = false;
            JSONObject occlusionEvidence = null;
            String rejection = "user_input";
            try {
                if (!gestures.canBeginAutomatic(LimbusSmartInput.manualCutoff(request))) return;
                Activity activity;
                synchronized (LimbusAutomationGuest.class) {
                    activity = activityId == activityGeneration ? foreground.get() : null;
                    if (lastUserInput != null && lastUserInput.optLong("at") >= LimbusSmartInput.manualCutoff(request)) return;
                }
                JSONObject current = read(dir, "input.json"), task = inputTask(dir,request);
                if (!LimbusSmartInput.restoredCutoffMatches(task,request)) return;
                long now = SystemClock.elapsedRealtime();
                boolean codeInput=request.optString("purpose").equals("plan_team_input");
                android.widget.EditText codeEditor=codeInput?LimbusTeamCodeInput.editor(activity):null;
                rejection="display_changed";
                if(LimbusCruiseDisplay.inputTransitioning()||request.optLong("displayEpoch")!=LimbusCruiseDisplay.epoch())return;
                rejection = now > request.optLong("expires") ? "expired" : "session_or_frame_changed";
                if(activity!=null && !activity.hasWindowFocus() && !LimbusCruiseDisplay.owns(activity) &&
                        codeEditor==null && !LimbusPlayWindow.multi(frame))return;
                if (!enabled(dir) || activity == null || (!inputWindow(activity)&&codeEditor==null) || activity.isFinishing() || activity.isDestroyed() ||
                    current == null || !id.equals(current.optString("id")) || current.optBoolean("cancelled") ||
                    task == null || !request.optString("task").equals(task.optString("id")) ||
                    !(task.optString("status").equals("running") || task.optString("status").equals("recovering")) ||
                    request.optInt("pid") != android.os.Process.myPid() || now > request.optLong("expires") ||
                    now - request.optLong("createdAt") < 0 || frame.optLong("generation") < request.optLong("generation") ||
                    now - frame.optLong("receivedElapsed") > 1600 ||
                    SystemClock.uptimeMillis() - frame.optLong("capturedMs", -1) > 2000 ||
                    !inputPowerReady(activity)) return;
                int width = frame.optInt("width"), height = frame.optInt("height");
                rejection = "geometry_changed";
                if (width != request.optInt("width") || height != request.optInt("height") || width <= 0 || height <= 0) return;
                JSONArray controls = frame.optJSONArray("controls"); JSONObject target = null;
                rejection = "capture_incomplete";
                if (controls == null || frame.optBoolean("truncated")) return;
                for (int i=0;i<controls.length();i++) {
                    JSONObject c=controls.getJSONObject(i);
                    if (c.optInt("id") == request.optInt("control") && path(c).equals(request.optString("path"))) {
                        if (target != null) return; target=c;
                    }
                }
                rejection = "target_missing";
                if (target == null) return;
                rejection = "target_disabled";
                if (!target.optBoolean("enabled")) return;
                rejection = "target_unlocated";
                if (!target.optBoolean("located") || !target.optBoolean("centered")) return;
                rejection = "hit_test_pending";
                if (frame.optInt("hitTestTarget") != request.optInt("control")) return;
                rejection = "occluded";
                if (!target.optBoolean("hittable")) {
                    if ("plan_navigate".equals(request.optString("purpose")))
                        occlusionEvidence = LimbusShopOcclusionEvidence.capture(frame,target);
                    else if ("battle_smart".equals(request.optString("purpose")))
                        occlusionEvidence = LimbusSmartOcclusionEvidence.capture(frame,request,target);
                    return;
                }
                if (LimbusMirrorDirectoryEvidence.REFRESH.equals(request.optString("purpose"))) {
                    rejection="mirror_directory_changed";
                    if (!LimbusMirrorDirectoryEvidence.refresh(task,frame,target.optInt("id"),path(target),true)) return;
                }
                if (LimbusMirrorDirectoryEvidence.PURPOSE.equals(request.optString("purpose"))) {
                    rejection="mirror_directory_changed";
                    if (!LimbusMirrorDirectoryEvidence.matches(task,frame,target.optInt("id"),path(target))) return;
                }
                if (LimbusParkedMirrorDirectory.PURPOSE.equals(request.optString("purpose"))) {
                    rejection="parked_existing_directory_changed";
                    if (!LimbusParkedMirrorDirectory.matches(task,frame,request,now)) return;
                }
                if(LimbusConsentedMirrorTrial.required(task,request)) {
                    rejection="consented_trial_scope_changed";
                    if(!LimbusConsentedMirrorTrial.matches(task,frame,request,target,now))return;
                }
                if (LimbusMirrorSavedBattleEntry.required(task,request)) {
                    rejection="mirror_saved_battle_cost_changed";
                    if (!LimbusMirrorSavedBattleEntry.matches(task,frame,request)) return;
                }
                if (request.has("slotTopology") || request.has("slotSelections")) {
                    rejection="battle_slot_topology_changed";
                    if (!LimbusBattleSlots.matches(frame,request)) return;
                }
                if (LimbusBoughInput.PURPOSE.equals(request.optString("purpose"))) {
                    rejection="sapling_selection_changed";
                    if(!LimbusBoughInput.matches(task,frame,request,target))return;
                }
                if ("battle_smart".equals(request.optString("purpose"))) {
                    rejection="battle_hand_changed";
                    if (!LimbusSmartInput.matches(task,frame,request,target)) return;
                    JSONObject smartHand=task.optJSONObject("smartHand");
                    rejection="battle_spider_target_changed";
                    if(smartHand!=null && !LimbusSpiderProof.matchesAim(frame.optJSONObject("battle"),
                            smartHand.optJSONObject("spiderProof"),request.optJSONObject("smartInput")))return;
                }
                if ("battle_defense".equals(request.optString("purpose"))) {
                    rejection="battle_defense_changed";
                    if (!LimbusSmartInput.matchesFixed(task,frame,request,target)) return;
                }
                if ("plan_shop_service".equals(request.optString("purpose"))) {
                    JSONObject tx=task.optJSONObject("shopTransaction");
                    boolean search=tx!=null && "skillSearch".equals(tx.optString("kind"));
                    if (search || request.optBoolean("skillCostOnly")) {
                        rejection="skill_quote_changed";
                        if (!search || !request.optBoolean("skillCostOnly") ||
                                !LimbusSkillQuote.matches(tx,frame,request.optInt("control"))) return;
                    }
                }
                if (request.has("paidOpeningGrace")) {
                    rejection = "opening_grace_quote_changed";
                    if (!LimbusOpeningGraceInput.matches(request, frame)) return;
                }
                if (LimbusBackgroundBattleStart.required(task,request)) {
                    rejection="background_start_proof_changed";
                    final long manualAt;
                    synchronized (LimbusAutomationGuest.class) {
                        manualAt=lastUserInput==null?0:lastUserInput.optLong("at");
                    }
                    if (!LimbusBackgroundBattleStart.matches(task,frame,request,now,manualAt)) return;
                }
                if (request.optBoolean("battleStartReplan")) {
                    rejection = "battle_round_changed";
                    JSONObject battle = frame.optJSONObject("battle");
                    if (!"start".equals(request.optString("purpose")) ||
                            !"battle_start".equals(target.optString("role")) ||
                            !request.has("battleRound") || request.optInt("battleController") == 0 ||
                            battle == null || !battle.optBoolean("active") || !battle.optBoolean("supported") ||
                            !battle.optBoolean("turnKnown") || !battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled") ||
                            battle.optInt("controllerId") != request.optInt("battleController") ||
                            battle.optInt("round", -1) != request.optInt("battleRound")) return;
                    if (request.optBoolean("verifySkillOrders")) {
                        rejection="battle_order_changed";
                        JSONObject hand=task.optJSONObject("smartHand");
                        if(hand==null || hand.optInt("orders")<=0 || !LimbusSmartInput.ordersMatch(battle,hand)) return;
                    }
                    if (request.has("guardChain")) {
                        rejection="battle_guard_changed";
                        if (!request.optString("guardChain").equals(LimbusSmartInput.guardChain(battle))) return;
                    }
                    if (request.has("selectionChain") || request.has("guardChain") && request.optBoolean("guardStartRetry")) {
                        rejection="user_input";
                        long originalAt=LimbusBattleStartEvidence.unchangedSince(request);
                        if(originalAt<=0 || !gestures.canBeginAutomatic(originalAt))return;
                        synchronized (LimbusAutomationGuest.class) {
                            if(lastUserInput!=null && lastUserInput.optLong("at")>=originalAt)return;
                        }
                    }
                    if (request.has("selectionChain")) {
                        rejection="battle_selection_changed";
                        if (!request.optString("selectionChain").equals(LimbusBattleStartEvidence.mixedChain(battle))) return;
                    }
                }
                if ("start".equals(request.optString("purpose"))) {
                    JSONObject hand=task.optJSONObject("smartHand");
                    if(hand!=null&&hand.has("spiderProof")) {
                        rejection="battle_spider_plan_changed";
                        if(!"battle_start".equals(target.optString("role")) ||
                                !LimbusSpiderProof.matches(frame.optJSONObject("battle"),hand.optJSONObject("spiderProof"))) return;
                    }
                }
                if (request.has("guardSelections")) {
                    rejection="battle_guard_changed";
                    JSONObject battle=frame.optJSONObject("battle");
                    if (!"start".equals(request.optString("purpose")) ||
                            !"battle_start".equals(target.optString("role")) || battle==null ||
                            !battle.optBoolean("active") || !battle.optBoolean("turnKnown") ||
                            !request.has("battleRound") || request.optInt("battleController")==0 ||
                            battle.optInt("controllerId")!=request.optInt("battleController") ||
                            battle.optInt("round",-1)!=request.optInt("battleRound") ||
                            !LimbusSmartInput.guardsMatch(battle,request.optJSONArray("guardSelections"))) return;
                }
                if(codeInput) {
                    rejection="team_code_target_mismatch";
                    JSONObject team=task.optJSONObject("transferTeamSnapshot");if(team==null)team=task.optJSONObject("teamSnapshot");
                    String code=team==null?"":team.optString("team_code","");
                    JSONArray models=frame.optJSONArray("models");int matches=0;
                    if(models!=null)for(int i=0;i<models.length();i++) {
                        JSONObject model=models.optJSONObject(i);
                        if(model!=null&&model.optString("type").equals("LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")&&
                            model.optBoolean("pasting")&&model.optInt("input")==target.optInt("id")&&target.optString("role").equals("formation_code_input"))matches++;
                    }
                    if(matches!=1||codeEditor==null||code.isEmpty()||code.length()>8192||!code.matches("[A-Za-z0-9+/=]+"))return;
                    attempted=true;
                    rejection="team_code_write_failed";
                    try{injecting=true;rejection=LimbusTeamCodeInput.fill(activity,codeEditor,code);}finally{injecting=false;}
                    reportInput(dir,id,"delivered".equals(rejection),true,rejection);scheduled=true;
                    return;
                }
                rejection = "surface_not_ready";
                SurfaceView surface = surface(LimbusCruiseDisplay.inputRoot(activity));
                if (surface == null || !surface.isShown() || LimbusGameResolution.logicalWidth(surface) <= 0 || LimbusGameResolution.logicalHeight(surface) <= 0) return;
                Rect visible = new Rect();
                if (!LimbusGameResolution.visibleSurface(surface,visible)) return;
                if (Math.abs((double)width / height - (double)LimbusGameResolution.logicalWidth(surface) / LimbusGameResolution.logicalHeight(surface)) > .03) return;
                int[] location = new int[2]; LimbusGameResolution.logicalOrigin(surface,location);
                float x = location[0] + (float)(target.optDouble("x") * LimbusGameResolution.logicalWidth(surface) / width);
                float y = location[1] + (float)(target.optDouble("y") * LimbusGameResolution.logicalHeight(surface) / height);
                if (!Float.isFinite(x) || !Float.isFinite(y) || x < location[0] || y < location[1] ||
                    x >= location[0]+LimbusGameResolution.logicalWidth(surface) || y >= location[1]+LimbusGameResolution.logicalHeight(surface)) return;
                final double drag = request.optDouble("dragY",0);
                final double dragX = request.optDouble("dragX",0);
                final String purpose=request.optString("purpose");
                final int holdMillis=request.optInt("holdMs");
                // A linked ordinary hand expands under a held finger. A short tap
                // must end on the original card before Unity moves the next slot.
                final JSONObject liveBattle=frame.optJSONObject("battle");
                if(purpose.equals("battle_outro")&&(!"battle_outro".equals(target.optString("role"))||
                    liveBattle==null||!liveBattle.optBoolean("outroTouch")||liveBattle.optInt("outro")==0||liveBattle.optInt("outro")!=target.optInt("id")||
                    liveBattle.optBoolean("active")||liveBattle.optInt("egoAnimation")!=0||holdMillis!=0||drag!=0||dragX!=0))return;
                final JSONObject liveEgo=liveBattle==null?null:liveBattle.optJSONObject("ego");
                final boolean guardTap=LimbusGestureFrames.guardTap(purpose,target.optString("role"),holdMillis,dragX,drag);
                final boolean quickCard=guardTap || holdMillis==0&&drag==0&&dragX==0&&(
                    purpose.equals("battle_smart")&&request.getJSONObject("smartInput").optBoolean("quick")||
                    purpose.equals("battle_ego_slot")&&liveEgo!=null&&liveEgo.optBoolean("encounterKnown")&&
                        !liveEgo.optBoolean("focused",true)&&"battle_ego_slot".equals(target.optString("role"))&&
                        task.optJSONObject("egoIntent")!=null&&task.getJSONObject("egoIntent").optInt("linkRetries")==0);
                final boolean egoSpeed=purpose.equals("battle_ego_speed");
                final boolean backgroundHold=holdMillis>0&&!egoSpeed&&LimbusCruiseDisplay.owns(activity);
                final int egoAnimationTarget=target.optInt("id");
                rejection="ego_state_changed";
                if(!LimbusEgoInput.allowed(task,frame,request))return;
                if(holdMillis<0||holdMillis>1100||holdMillis>0&&(drag!=0||dragX!=0||
                    !(purpose.equals("battle_ego_open")&&target.optString("role").equals("battle_defense_portrait")||
                      purpose.equals("battle_ego_select")&&target.optString("role").equals("battle_ego_choice")||
                      egoSpeed&&target.optString("role").equals("battle_ego_hold"))))return;
                if(egoSpeed&&(holdMillis<200||NativeEngine.nativeLimbusAutomationInputFrame(-2)!=target.optInt("id")))return;
                if (purpose.equals("plan_team_confirm")) {
                    rejection="team_code_target_mismatch";
                    if(LimbusTeamCodeInput.editor(activity)!=null)return;
                    JSONObject team=task.optJSONObject("transferTeamSnapshot");
                    if(team==null)team=task.optJSONObject("teamSnapshot");
                    String wanted=team==null?"":team.optString("team_code","");
                    JSONArray models=frame.optJSONArray("models");int matches=0;
                    if(models!=null&&!wanted.isEmpty())for(int i=0;i<models.length();i++) {
                        JSONObject model=models.optJSONObject(i);
                        if(model!=null&&TEAM_POPUP.equals(model.optString("type"))&&
                            model.optInt("confirm")==target.optInt("id")&&wanted.equals(model.opt("code")))matches++;
                    }
                    if(matches!=1)return;
                }
                if (purpose.equals("plan_team_focus")) {
                    rejection="team_code_target_mismatch";
                    if(!LimbusCruiseDisplay.owns(activity)||LimbusTeamCodeInput.editor(activity)!=null||
                       !"formation_code_input".equals(target.optString("role")))return;
                    JSONArray models=frame.optJSONArray("models");int matches=0;
                    if(models!=null)for(int i=0;i<models.length();i++) {
                        JSONObject model=models.optJSONObject(i);
                        if(model!=null&&model.optString("type").equals("LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")&&
                           model.optBoolean("pasting")&&"".equals(model.opt("code"))&&model.optInt("input")==target.optInt("id"))matches++;
                    }
                    if(matches!=1)return;
                }
                if (purpose.equals("plan_team_paste")) {
                    rejection="team_code_target_mismatch";
                    JSONObject team=task.optJSONObject("transferTeamSnapshot");
                    if(team==null)team=task.optJSONObject("teamSnapshot");
                    String code=team==null?"":team.optString("team_code","");
                    JSONArray models=frame.optJSONArray("models");int matches=0;
                    if(models!=null)for(int i=0;i<models.length();i++) {
                        JSONObject model=models.optJSONObject(i);
                        if(model!=null&&model.optString("type").equals("LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")&&
                            model.optInt("paste")==target.optInt("id"))matches++;
                    }
                    if(matches!=1||code.length()<1||code.length()>8192||!code.matches("[A-Za-z0-9+/=]+"))return;
                    com.lody.virtual.client.hook.proxies.clipboard.ClipBoardStub.cachePrivateClip(
                            android.content.ClipData.newPlainText("BYBUS 编队",code));
                }
                rejection = "invalid_gesture";
                final boolean teamMove=purpose.equals("plan_order_formation");
                if(teamMove && !LimbusFormationOrder.allowed(task,frame,request,height,drag))return;
                final double dragLimit=purpose.equals("plan_theme")&&target.optString("role").equals("mirror_theme")?.70:.35;
                if(!Double.isFinite(drag)||Math.abs(drag)>dragLimit || (drag!=0 &&
                    !(teamMove || purpose.equals("plan_theme")&&target.optString("role").equals("mirror_theme") ||
                      purpose.equals("plan_scroll_missions")&&path(target).contains("PassMissionRoot") ||
                      purpose.equals("plan_scroll_formation")&&target.optString("role").equals("formation_team_scroll") ||
                      purpose.equals("plan_scroll_fusion")&&target.optString("role").equals("fusion_scroll") ||
                      purpose.equals("plan_scroll_shop")&&(target.optString("role").equals("shop_scroll")||
                          target.optString("role").equals("shop_upgrade_scroll")||target.optString("role").equals("shop_sell_scroll")) ||
                      purpose.equals("plan_scroll_observation")&&target.optString("role").equals("observation_scroll") ||
                      purpose.equals("plan_scroll_theme")&&target.optString("role").equals("theme_observe_scroll") ||
                      purpose.equals("plan_scroll_thread")&&target.optString("role").equals("thread_scroll") ||
                      purpose.equals("plan_scroll_opening_category")&&target.optString("role").equals("opening_category_scroll") ||
                      purpose.equals("plan_scroll_name")&&target.optString("role").equals("formation_name_scroll"))))return;
                if(!Double.isFinite(dragX)||Math.abs(dragX)>.35 || (dragX!=0 &&
                    (drag!=0 || !purpose.equals("plan_scroll_daily") || !target.optString("role").equals("daily_scroll"))))return;
                // Never turn a failed skill link into a swipe on the battlefield.
                final boolean linking=request.optInt("slotEnd")!=0;
                final JSONObject endpoint=!linking ? null : purpose.equals("battle_smart")
                        ? LimbusSmartInput.linkEndpoint(frame,request) : LimbusEgoInput.linkEndpoint(frame,request);
                rejection="skill_slot_changed";
                if(linking&&(endpoint==null||drag!=0||dragX!=0||holdMillis!=0))return;
                final int linkControl=request.optInt("slotEnd");
                final int linkAction=linking?LimbusSmartInput.linkAction(liveBattle,linkControl):0;
                if(linking&&linkAction==0)return;
                final JSONObject smart=purpose.equals("battle_smart")?request.optJSONObject("smartInput"):null;
                final float[] swap=smart!=null&&smart.has("swapTo")?LimbusSmartInput.swapEnd(frame,smart):null;
                if(smart!=null&&smart.has("swapTo")&&(swap==null||linking||drag!=0||dragX!=0||holdMillis!=0))return;
                final boolean dragging=swap!=null||linking||drag!=0||dragX!=0;
                final float endX=swap!=null?location[0]+swap[0]*LimbusGameResolution.logicalWidth(surface)/width:linking?location[0]+(float)(endpoint.optDouble("x")*LimbusGameResolution.logicalWidth(surface)/width):x+(float)dragX*LimbusGameResolution.logicalWidth(surface);
                if(endX<location[0]||endX>=location[0]+LimbusGameResolution.logicalWidth(surface))return;
                final float endY=swap!=null?location[1]+swap[1]*LimbusGameResolution.logicalHeight(surface)/height:linking?location[1]+(float)(endpoint.optDouble("y")*LimbusGameResolution.logicalHeight(surface)/height):y+(float)drag*LimbusGameResolution.logicalHeight(surface);
                if(!Float.isFinite(endX)||!Float.isFinite(endY))return;
                if(endY<location[1]||endY>=location[1]+LimbusGameResolution.logicalHeight(surface))return;
                if(purpose.equals("plan_scroll_fusion")||purpose.equals("plan_scroll_observation")||purpose.equals("plan_scroll_shop")||
                    purpose.equals("plan_scroll_theme")||purpose.equals("plan_scroll_opening_category")||purpose.equals("plan_scroll_thread")||purpose.equals("plan_scroll_formation")) {
                    String panelType=purpose.equals("plan_scroll_shop")?
                        (target.optString("role").equals("shop_sell_scroll")?"EGOGift.EgoGiftSellPanelUI":
                         target.optString("role").equals("shop_upgrade_scroll")?"EGOGift.EgoGiftUpgradePanelUI":"Dungeon.Shop.MirrorDungeonShopUIController"):
                        purpose.equals("plan_scroll_thread")?"MainUI.ThreadDungeonCheckPopup":
                        purpose.equals("plan_scroll_formation")?"MainUI.FormationUIDeckPanel":
                        purpose.equals("plan_scroll_observation")?"MainUI.ObservationEgoGiftUI":
                        purpose.equals("plan_scroll_theme")?"MainUI.MirrorDungeonThemeListUIPopup":
                        purpose.equals("plan_scroll_opening_category")?"MainUI.SelectEgoGiftCategorySetUIPanel":"EGOGift.EgoGiftCombinePanelUI";
                    JSONArray models=frame.optJSONArray("models");JSONObject panel=null;
                    if(models!=null)for(int i=0;i<models.length();i++) {
                        JSONObject m=models.optJSONObject(i);
                        if(m!=null&&m.optString("type").equals(panelType)) {
                            JSONObject view=m;
                            if(view.optInt("scroll")!=target.optInt("id")&&target.optString("role").equals("shop_scroll"))
                                view=m.optJSONObject("skillViewport");
                            if(view==null||view.optInt("scroll")!=target.optInt("id"))continue;
                            if(panel!=null)return;panel=view;
                        }
                    }
                    if(panel==null||drag==0||dragX!=0)return;
                    final double destination=target.optDouble("y")+drag*height;
                    double top=panel.optDouble("scrollTop"),bottom=panel.optDouble("scrollBottom");
                    double left=panel.optDouble("scrollLeft"), right=panel.optDouble("scrollRight");
                    if(!Double.isFinite(top)||!Double.isFinite(bottom)||destination<=top||destination>=bottom||
                        target.optDouble("x")<=left||target.optDouble("x")>=right)return;
                    if((purpose.equals("plan_scroll_opening_category")||purpose.equals("plan_scroll_thread"))&&
                        (!Double.isFinite(left)||!Double.isFinite(right)||left<0||right>width||top<0||bottom>height||
                         target.optDouble("y")<=top||target.optDouble("y")>=bottom))return;
                }
                final int originalWidth=LimbusGameResolution.logicalWidth(surface), originalHeight=LimbusGameResolution.logicalHeight(surface);
                rejection = "expired";
                if(!LimbusGestureFrames.canBegin(request.optLong("createdAt"),request.optLong("expires"),SystemClock.elapsedRealtime()))return;
                long downAt = SystemClock.uptimeMillis();
                if(purpose.equals("battle_outro")&&
                    NativeEngine.nativeLimbusAutomationInputFrame(-3)!=target.optInt("id"))return;
                rejection = "game_frames_unavailable";
                final long firstFrame = NativeEngine.nativeLimbusAutomationInputFrame(
                    dragging ? LimbusGestureFrames.DRAG_TIMEOUT_MS + 400 : 2000);
                captureDeferred = true;
                if(firstFrame < 0) return;
                final LimbusGestureFrames pacing = new LimbusGestureFrames(downAt, firstFrame, dragging,holdMillis,
                    (teamMove||purpose.equals("plan_scroll_formation"))&&dragging);
                rejection = "touch_dispatch";
                MotionEvent down = MotionEvent.obtain(downAt, downAt, MotionEvent.ACTION_DOWN, x, y, 0);
                down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                boolean accepted;
                try {
                    injecting = true;
                    attempted = true;
                    accepted = LimbusCruiseDisplay.dispatch(activity,down);
                } catch (Exception failure) {
                    cancelTouch(activity,downAt,x,y);
                    accepted = false;
                } finally { injecting = false; down.recycle(); }
                final boolean downAccepted = accepted;
                final class PendingGesture implements Runnable {
                    float currentX=x, currentY=y;
                    final Runnable cancellation = this::yieldToManual;
                    void yieldToManual() {
                        main.removeCallbacks(this);
                        try {
                            if (downAccepted) cancelTouch(activity,downAt,currentX,currentY);
                        } finally {
                            NativeEngine.nativeLimbusAutomationInputFrame(0);
                            reportInput(dir,id,false,true,"user_input");
                        }
                    }
                    @Override public void run() {
                    boolean delivered = false;
                    boolean finished = true;
                    boolean released = false;
                    String reason = "touch_cancelled";
                    long gameFrame = -1;
                    try {
                        JSONObject latest = read(dir, "input.json"), currentTask = inputTask(dir,request);
                        boolean valid;
                        synchronized (LimbusAutomationGuest.class) {
                            valid = activityId == activityGeneration && foreground.get() == activity;
                            if (lastUserInput != null && lastUserInput.optLong("at") >= LimbusSmartInput.manualCutoff(request)) valid = false;
                        }
                        valid = valid && request.optLong("displayEpoch")==LimbusCruiseDisplay.epoch() &&
                            (!LimbusCruiseDisplay.inputTransitioning() || activity.hasWindowFocus()&&!LimbusCruiseDisplay.owns(activity)) &&
                            enabled(dir) && inputWindow(activity) && latest != null && id.equals(latest.optString("id")) &&
                            // expires gated DOWN above. The pacing clock bounds an already-started
                            // gesture; expiring its queue window must not cancel UP halfway through.
                            !latest.optBoolean("cancelled") &&
                            currentTask != null && request.optString("task").equals(currentTask.optString("id")) &&
                            LimbusSmartInput.restoredCutoffMatches(currentTask,request) &&
                            (currentTask.optString("status").equals("running") || currentTask.optString("status").equals("recovering"));
                        if(LimbusParkedMirrorDirectory.PURPOSE.equals(request.optString("purpose")))
                            valid=valid&&LimbusParkedMirrorDirectory.armed(currentTask,request,SystemClock.elapsedRealtime());
                        if(LimbusConsentedMirrorTrial.required(currentTask,request))
                            valid=valid&&LimbusConsentedMirrorTrial.armed(currentTask,request,SystemClock.elapsedRealtime());
                        int[] currentLocation=new int[2];LimbusGameResolution.logicalOrigin(surface,currentLocation);
                        valid=valid&&surface.isShown()&&LimbusGameResolution.logicalWidth(surface)==originalWidth&&LimbusGameResolution.logicalHeight(surface)==originalHeight&&
                            currentLocation[0]==location[0]&&currentLocation[1]==location[1]&&
                            inputPowerReady(activity);
                        gameFrame=NativeEngine.nativeLimbusAutomationInputFrame(-1);
                        final long clock=SystemClock.uptimeMillis();
                        final int liveAnimation=egoSpeed?(int)NativeEngine.nativeLimbusAutomationInputFrame(-2):0;
                        // A blocked main thread must not turn a delayed guard into a deliberate hold.
                        if (guardTap && SystemClock.uptimeMillis() - downAt >= 180) valid = false;
                        int action=valid&&downAccepted?
                            (teamMove?pacing.nextFormationOrder(clock,gameFrame):
                                egoSpeed?pacing.nextAnimation(clock,gameFrame,egoAnimationTarget,liveAnimation):
                                linking?pacing.followSlot(clock,gameFrame,
                                            NativeEngine.nativeLimbusAutomationLinkPoint(frame.optLong("generation"),
                                                    liveBattle.optInt("controllerId"),liveBattle.optInt("round"),
                                                    linkAction,linkControl,gameFrame),width,height):
                                quickCard&&gameFrame>=firstFrame?LimbusGestureFrames.UP:pacing.next(clock,gameFrame,backgroundHold)):
                            LimbusGestureFrames.CANCEL;
                        if(action==LimbusGestureFrames.WAIT) {
                            if(egoSpeed&&pacing.renewAnimation(clock))NativeEngine.nativeLimbusAutomationInputFrame(2000);
                            finished=!main.postDelayed(this,egoSpeed?32:16);
                            return;
                        }
                        if(action==LimbusGestureFrames.CANCEL&&valid&&downAccepted)
                            reason=linking?"skill_slot_changed":egoSpeed&&liveAnimation!=egoAnimationTarget?"animation_ended":"game_frames_stalled";
                        final boolean moving=action==LimbusGestureFrames.MOVE;
                        if(dragging&&action!=LimbusGestureFrames.CANCEL) {
                            currentY=y+((linking?location[1]+pacing.slotY()*originalHeight/height:endY)-y)*pacing.fraction();
                            currentX=x+((linking?location[0]+pacing.slotX()*originalWidth/width:endX)-x)*pacing.fraction();
                        }
                        MotionEvent up = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action==LimbusGestureFrames.CANCEL ? MotionEvent.ACTION_CANCEL : moving?MotionEvent.ACTION_MOVE:MotionEvent.ACTION_UP, currentX, currentY, 0);
                        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        try {
                            injecting = true;
                            delivered = LimbusCruiseDisplay.dispatch(activity,up) && downAccepted && valid && action!=LimbusGestureFrames.CANCEL;
                            released=!moving;
                            if(delivered)reason="delivered";
                        }
                        finally { injecting = false; up.recycle(); }
                        if(moving&&delivered) {finished=!main.postDelayed(this,16);return;}
                    } catch (Exception ignored) { }
                    finally {
                        if(finished) {
                            gestures.endAutomatic(cancellation);
                            if(!released) {cancelTouch(activity,downAt,currentX,currentY);delivered=false;reason="touch_cancelled";}
                            NativeEngine.nativeLimbusAutomationInputFrame(0);
                            reportInput(dir,id,delivered,true,reason,SystemClock.uptimeMillis()-downAt,
                                gameFrame<0?-1:gameFrame-firstFrame);
                        }
                    }
                    }
                }
                PendingGesture pending = new PendingGesture();
                if(quickCard) {
                    scheduled=true;
                    gestures.beginAutomatic(pending.cancellation);
                    pending.run(); // same permission, surface and cancellation checks as the paced path
                } else {
                    scheduled = main.postDelayed(pending,16);
                    if(scheduled)gestures.beginAutomatic(pending.cancellation);
                    else cancelTouch(activity,downAt,x,y);
                }
            } catch (Exception ignored) { }
            finally {
                if (!scheduled) {
                    if(captureDeferred)NativeEngine.nativeLimbusAutomationInputFrame(0);
                    reportInput(dir, id, false, attempted, rejection, -1, -1, occlusionEvidence);
                }
            }
        });
    }

    private static void cancelTouch(Activity activity,long downAt,float x,float y) {
        MotionEvent cancel=MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,x,y,0);
        cancel.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try {injecting=true;LimbusCruiseDisplay.dispatch(activity,cancel);} catch(Exception ignored) { }
        finally {injecting=false;cancel.recycle();}
    }

    private static void reportInput(File dir, String id, boolean result) {
        reportInput(dir,id,result,false);
    }
    private static void reportInput(File dir, String id, boolean result, boolean attempted) {
        reportInput(dir,id,result,attempted,result?"delivered":attempted?"touch_cancelled":"cancelled");
    }
    private static void reportInput(File dir, String id, boolean result, boolean attempted, String reason) {
        reportInput(dir,id,result,attempted,reason,-1,-1);
    }
    private static void reportInput(File dir, String id, boolean result, boolean attempted, String reason, long touchMillis, long gameFrames) {
        reportInput(dir,id,result,attempted,reason,touchMillis,gameFrames,null);
    }
    private static void reportInput(File dir, String id, boolean result, boolean attempted, String reason, long touchMillis, long gameFrames, JSONObject occlusionEvidence) {
        if(worker.isShutdown())return;
        try { worker.execute(() -> {
            try {
                JSONObject receipt=new JSONObject().put("schema",1).put("id",id)
                    .put("delivered",result).put("attempted",attempted).put("reason",reason).put("at",SystemClock.elapsedRealtime());
                if(touchMillis>=0)receipt.put("touchMillis",touchMillis);
                if(gameFrames>=0)receipt.put("gameFrames",gameFrames);
                if(occlusionEvidence!=null)receipt.put("occlusionEvidence",occlusionEvidence);
                writeFile(dir,"input-result.json",receipt.toString());
                synchronized(LimbusAutomationGuest.class) {
                    if(dir.equals(directory) && id.equals(lastInputId)) {
                        nextPollAt=0;
                        fastUntil=SystemClock.elapsedRealtime()+850;
                    }
                }
            }
            catch (Exception ignored) { }
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    private static String path(JSONObject control) {
        JSONArray names=control.optJSONArray("path");StringBuilder result=new StringBuilder();
        if(names!=null)for(int i=0;i<names.length();i++){if(i>0)result.append('/');result.append(names.optString(i));}
        return result.toString();
    }

    private static SurfaceView surface(View root) {
        if(root==null)return null;
        java.util.ArrayDeque<View> pending=new java.util.ArrayDeque<>();pending.add(root);
        SurfaceView found=null;int seen=0;
        while(!pending.isEmpty() && ++seen<=256) {
            View view=pending.removeFirst();
            if(!view.isShown())continue;
            if(view instanceof SurfaceView) { if(found!=null)return null;found=(SurfaceView)view; }
            if(view instanceof ViewGroup) {
                ViewGroup group=(ViewGroup)view;
                for(int i=0;i<group.getChildCount();i++)pending.add(group.getChildAt(i));
            }
        }
        return seen>256?null:found;
    }

    private static void installTouchObserver(Activity activity) {
        Window window=activity.getWindow();Window.Callback original=window.getCallback();
        WeakReference<Window.Callback> installed = touchCallbacks.get(activity);
        if(original==null || (installed != null && installed.get() == original))return;
        Window.Callback wrapped = (Window.Callback)Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),new Class<?>[]{Window.Callback.class},(proxy,method,args)->{
            if(method.getName().equals("dispatchTouchEvent") && args!=null && args.length==1 && args[0] instanceof MotionEvent) {
                MotionEvent event=LimbusGameResolution.physicalInput((MotionEvent)args[0]);
                if(!injecting) observePhysical(activity,event);
            }
            try {return method.invoke(original,args);}catch(InvocationTargetException e){throw e.getCause();}
        });
        window.setCallback(wrapped);
        originalCallbacks.put(activity, new WeakReference<>(original));
        touchCallbacks.put(activity, new WeakReference<>(wrapped));
    }

    private static void clearManualWindow() {
        manualWindow.clear();
        manualDownTime=-1;
        gestures.endManual();
    }
    private static void observePhysical(Activity activity,MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            if(LimbusGameResolution.windowControl(event))return;
            synchronized(LimbusAutomationGuest.class) {
                Activity live=foreground.get();
                if(live!=null && live!=activity)return;
                manualWindow=new WeakReference<>(activity);
                manualDownTime=event.getDownTime();
                gestures.beginManual(SystemClock.elapsedRealtime());
            }
            return;
        }
        if(action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL)return;
        synchronized(LimbusAutomationGuest.class) {
            if(manualWindow.get()!=activity || manualDownTime!=event.getDownTime())return;
        }
        MotionEvent logical=null;
        try {
            if(action==MotionEvent.ACTION_UP && !LimbusGameResolution.windowControl(event))
                logical=LimbusGameResolution.logicalTouch(event);
        } catch(RuntimeException noLongerMapped) {
            // The surface can disappear between DOWN and UP. The path hint is optional.
        } finally {
            try {finishManual(activity,logical);}
            finally {if(logical!=null && logical!=event)logical.recycle();}
        }
    }

    // The release fence is mandatory even for CANCEL, a surface handoff or
    // an unreadable route. Publish the fence before returning gesture ownership.
    private static void finishManual(Activity activity, MotionEvent event) {
        JSONObject input = new JSONObject();
        try {
            input.put("at",SystemClock.elapsedRealtime()).put("path","");
            if (event == null) return;
            String payload;
            synchronized(LimbusAutomationGuest.class){if(foreground.get()!=activity)return;payload=lastPayload;}
            JSONObject frame=payload==null?null:new JSONObject(payload);
            SurfaceView surface=surface(activity.getWindow().getDecorView());
            if(frame!=null && surface!=null && LimbusGameResolution.logicalWidth(surface)>0 && LimbusGameResolution.logicalHeight(surface)>0) {
                int[] location=new int[2];LimbusGameResolution.logicalOrigin(surface,location);
                double x=(event.getX()-location[0])*frame.optInt("width")/LimbusGameResolution.logicalWidth(surface);
                double y=(event.getY()-location[1])*frame.optInt("height")/LimbusGameResolution.logicalHeight(surface);
                JSONArray controls=frame.optJSONArray("controls");JSONObject selected=null;
                double threshold=32*activity.getResources().getDisplayMetrics().density;
                double distance=threshold;
                if(controls!=null)for(int i=0;i<controls.length();i++) {
                    JSONObject c=controls.getJSONObject(i);
                    if(!c.optBoolean("enabled")||!c.optBoolean("located")||!c.optBoolean("centered"))continue;
                    double d=Math.hypot(c.optDouble("x")-x,c.optDouble("y")-y);
                    if(d<distance){distance=d;selected=c;}
                }
                if(selected!=null)input.put("path",path(selected));
            }
        } catch(Exception ignored) {
            // An optional route hint must never swallow the release.
        } finally {
            synchronized(LimbusAutomationGuest.class) {
                if(manualWindow.get()==activity) {
                    if(foreground.get()==activity)lastUserInput=input;
                    clearManualWindow();
                }
            }
        }
    }

    private static void writeStatus(String status) {
        writeStatus(status,"");
    }
    private static void recordObserver(String event, Activity activity) {
        File dir=directory;
        if(dir==null)return;
        try {
            JSONObject row=new JSONObject().put("schema",1).put("pid",android.os.Process.myPid())
                .put("at",SystemClock.elapsedRealtime()).put("event",event)
                .put("nativeEnabled",NativeEngine.isLimbusAutomationEnabled())
                .put("gatePresent",new File(dir,"enabled.json").isFile());
            JSONObject gate=read(dir,"enabled.json");
            if(gate!=null)row.put("gateEnabled",gate.optBoolean("enabled"));
            if(activity!=null)row.put("activity",activity.getClass().getName())
                .put("gamePackage","com.ProjectMoon.LimbusCompany".equals(activity.getPackageName()));
            writeFile(dir,"observer.json",row.toString());
        }catch(Exception error){android.util.Log.w("LimbusAutomation","observer="+event+" io="+error.getClass().getSimpleName());}
    }
    private static void writeStatus(String status,String error) {
        File dir;
        synchronized (LimbusAutomationGuest.class) {dir=directory;}
        if (dir != null) try {
            JSONObject state=new JSONObject().put("schema",1).put("status",status);
            File previous=new File(dir,"snapshot.json");
            if(previous.isFile() && previous.length()<512*1024) {
                state=new JSONObject(new String(Files.readAllBytes(previous.toPath()),StandardCharsets.UTF_8));
                state.put("status",status);
            }
            Activity activity=foreground.get();
            state.put("pid",android.os.Process.myPid());
            state.remove("ioError");
            if(!error.isEmpty())state.put("ioError",error);
            state.put("focused",activity!=null&&activity.hasWindowFocus());
            state.put("privateDisplay",LimbusCruiseDisplay.owns(activity));
            state.put("displayTransition",LimbusCruiseDisplay.inputTransitioning());
            state.put("displayState",LimbusCruiseDisplay.status());
            state.put("audioMuteRequested",LimbusCruiseDisplay.audioMuteRequested());
            state.put("displayEpoch",LimbusCruiseDisplay.epoch());
            write(dir,state.put("receivedElapsed",SystemClock.elapsedRealtime()).toString());
        } catch (Exception ignored) { }
    }
    private static String savedFormations;
    private static String savedInventory;
    private static void saveInventory(File dir,JSONObject frame) throws Exception {
        JSONObject inventory=frame.optJSONObject("inventory");
        if(!LimbusInventoryCache.canSave(inventory))return;
        String content=inventory.toString();
        if(content.length()>128*1024)return;
        if(content.equals(savedInventory)&&new File(dir,"inventory.json").isFile())return;
        writeFile(dir,"inventory.json",new JSONObject().put("schema",1).put("capturedAt",System.currentTimeMillis())
            .put("inventory",inventory).toString());
        savedInventory=content;
    }
    private static final String MIRROR_GIFT_REGISTRY="mirror-gift-registry.json";
    private static final java.util.Set<String> GIFT_KEYWORDS=new java.util.HashSet<>(java.util.Arrays.asList(
            "None","Combustion","Laceration","Vibration","Burst","Sinking","Breath","Charge","Slash","Penetrate","Hit","Random"));
    private static String savedMirrorRegistry;
    private static int rawGiftInt(JSONObject value,String key) { return rawGiftInt(value.opt(key)); }
    private static int rawGiftInt(Object value) {
        if(value instanceof Integer)return (Integer)value;
        if(value instanceof Long && (Long)value>=Integer.MIN_VALUE && (Long)value<=Integer.MAX_VALUE)
            return ((Long)value).intValue();
        return -1;
    }
    private static void saveMirrorGiftRegistry(File dir,JSONObject frame) throws Exception {
        int pid=android.os.Process.myPid();
        long captured=frame.optLong("capturedElapsed",-1);
        long age=SystemClock.elapsedRealtime()-captured;
        if(rawGiftInt(frame,"pid")!=pid||captured<=0||age<0||age>2000)return;
        JSONArray models=frame.optJSONArray("models");
        JSONObject registry=null;
        if(models==null||models.length()>512)return;
        for(int i=0;i<models.length();i++) {
            JSONObject candidate=models.optJSONObject(i);
            if(candidate!=null&&"Cruise.RawMirrorGiftRegistry".equals(candidate.optString("type"))) {
                if(registry!=null)return;
                registry=candidate;
            }
        }
        if(registry==null||!"raw".equals(registry.optString("status")))return;
        int dungeon=rawGiftInt(registry,"dungeon"),count=rawGiftInt(registry,"count");
        JSONArray rows=registry.optJSONArray("rows");
        if(dungeon<=0||count<1||count>1500||rawGiftInt(registry,"scanned")!=count||rows==null||rows.length()!=count)return;
        String content=rows.toString();
        if(content.length()>64*1024)return;
        String identity=pid+":"+dungeon+":"+content;
        if(identity.equals(savedMirrorRegistry)&&new File(dir,MIRROR_GIFT_REGISTRY).isFile())return;
        int previous=0;
        for(int i=0;i<count;i++) {
            JSONArray row=rows.optJSONArray(i);
            if(row==null||row.length()!=4)return;
            int id=rawGiftInt(row.opt(0)),tier=rawGiftInt(row.opt(1));
            if(id<=previous||tier<0||tier>64||!GIFT_KEYWORDS.contains(row.opt(2))||!(row.opt(3) instanceof Boolean))return;
            previous=id;
        }
        JSONObject clean=new JSONObject().put("type","Cruise.RawMirrorGiftRegistry").put("status","raw")
            .put("dungeon",dungeon).put("count",count).put("scanned",count).put("rows",rows);
        writeFile(dir,MIRROR_GIFT_REGISTRY,new JSONObject().put("schema",1).put("pid",pid)
            .put("capturedElapsed",captured).put("registry",clean).toString());
        savedMirrorRegistry=identity;
    }
    private static String savedFormationNames;
    private static void saveFormations(File dir,JSONObject frame) throws Exception {
        org.json.JSONArray rows=frame.optJSONArray("formations");
        if(rows==null||rows.length()<1||rows.length()>40)return;
        org.json.JSONArray clean=new org.json.JSONArray();
        java.util.HashSet<Integer> ids=new java.util.HashSet<>();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);if(row==null)return;
            int id=row.optInt("id",-1);String code=row.optString("code"),name=row.optString("name");
            if(id<0||id>=40||!ids.add(id)||code.isEmpty()||code.length()>8192||name.length()>160)return;
            JSONObject item=new JSONObject().put("id",id).put("code",code).put("name",name);
            JSONArray equipped=row.optJSONArray("equippedIds");
            if(equipped!=null && equipped.length()==12)item.put("equippedIds",equipped);
            if(row.has("current"))item.put("current",row.getBoolean("current"));
            if(row.has("empty"))item.put("empty",row.getBoolean("empty"));
            if(row.has("defaultCode")&&row.optString("defaultCode").length()<=8192)item.put("defaultCode",row.getString("defaultCode"));
            JSONArray nameParts=row.optJSONArray("nameParts");
            if(nameParts!=null&&nameParts.length()<=12)item.put("nameParts",nameParts);
            clean.put(item);
        }
        JSONObject names=frame.optJSONObject("formationNames");
        String namesText=names==null?null:names.toString();
        if(namesText!=null&&namesText.length()<=128*1024&&
            (!namesText.equals(savedFormationNames)||!new File(dir,"formation-names.json").isFile())) {
            writeFile(dir,"formation-names.json",new JSONObject().put("schema",1).put("catalog",names).toString());
            savedFormationNames=namesText;
        }
        String content=clean.toString();
        if(content.equals(savedFormations)&&new File(dir,"formations.json").isFile())return;
        writeFile(dir,"formations.json",new JSONObject().put("schema",1)
                .put("capturedAt",System.currentTimeMillis()).put("formations",clean).toString());
        savedFormations=content;
    }
    private static void write(File dir,String text) throws Exception {
        writeFile(dir,"snapshot.json",text);
    }
    private static void writeFile(File dir,String name,String text) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        GuestExchangeFile.publish(dir, name, text.getBytes(StandardCharsets.UTF_8));
    }
}
