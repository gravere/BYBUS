package com.lody.virtual.client.automation;

import android.app.Activity;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import com.lody.virtual.client.core.VirtualCore;
import java.lang.ref.WeakReference;

/** One private, activity-scoped channel. No broadcast, screen capture, or polling of pixels. */
public final class LimbusEmbedded extends ResultReceiver {
    public static final int ATTACH=1, DETACH=2, FRAME=3, TOUCH=4, FINISH=5, PARK=6, CHECK=7;
    public static final String REPLY="reply", PREVIOUS="previous";
    public static final String EXTRA="bybus.viewer", VIEW="view", INPUT="touch", TICKET="ticket";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static volatile LimbusEmbedded session;
    private final WeakReference<Activity> player;
    final int width,height;
    private volatile long ticket;
    // A parked window owns no Surface and grants no background-rendering lease.
    // Only this private endpoint and the last attached ticket can reopen it.
    private volatile boolean parked;
    private volatile Surface output;
    private boolean touching;
    private long opened;

    private LimbusEmbedded(Activity a,int width,int height) {
        super(MAIN);
        player=new WeakReference<>(a);
        this.width=width;this.height=height;
    }

    static boolean owns(Activity a) {
        LimbusEmbedded s=session;
        return s!=null && a!=null && s.player.get()==a;
    }
    public static boolean activeFor(Activity activity){
        LimbusEmbedded s=session;
        return s!=null && activity!=null && !s.parked && s.player.get()==activity;
    }
    // A ticket alone is not proof of visibility. The host must independently
    // receive a new frame for this exact surface while the ticket page is focused.
    static long visibleTicket() {
        LimbusEmbedded s=session;
        return s!=null && !s.parked && s.output!=null ? s.ticket : 0;
    }
    static boolean visible(){
        LimbusEmbedded s=session;
        return s!=null && s.output!=null;
    }
    static Surface target(){
        return session!=null?session.output:null;
    }
    static LimbusEmbedded current(){return session;}

    private boolean systemWindow, split;
    public static final String STILL="bybus.splitFrame";
    private android.graphics.Bitmap firstImage;
    private Runnable removeStill;

    /** One in-memory frame for the private same-uid handoff, never a touch
     * authority, a rendered-frame receipt, a persisted extra or a timer loop. */
    public static android.graphics.Bitmap transitionImage(ResultReceiver receiver) {
        return receiver instanceof LimbusEmbedded ? ((LimbusEmbedded)receiver).firstImage : null;
    }
    private void cover(Activity owner,View root,android.graphics.Bitmap image) {
        if(!split || image==null || !root.isAttachedToWindow() ||
            (owner.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0)return;
        try {
            android.graphics.drawable.BitmapDrawable still=new android.graphics.drawable.BitmapDrawable(root.getResources(),image);
            still.setBounds(0,0,root.getWidth(),root.getHeight());
            still.setGravity(android.view.Gravity.FILL);
            root.getOverlay().add(still);
            removeStill=()->root.getOverlay().remove(still);
            firstImage=image;
            MAIN.postDelayed(this::uncover,1400);
        } catch(RuntimeException ignored) { uncover(); }
    }
    private void uncover() {
        firstImage=null;
        if(removeStill!=null){removeStill.run();removeStill=null;}
    }
    private ResultReceiver systemOwner;
    public static boolean isSystemWindow(ResultReceiver receiver) {
        return receiver instanceof LimbusEmbedded && ((LimbusEmbedded)receiver).systemWindow;
    }
    public static boolean isSplit(ResultReceiver receiver) {
        return receiver instanceof LimbusEmbedded && ((LimbusEmbedded)receiver).split;
    }
    static void open(Activity a, View content,boolean system){open(a,content,system,false,null);}
    static void open(Activity a, View content,boolean system,boolean split,android.graphics.Bitmap image){
        if(session!=null || !a.hasWindowFocus() || a.isFinishing() || a.isDestroyed())return;
        int w=content.getWidth(),h=content.getHeight();
        if(w<=0||h<=0)return;
        // Orientation of the physical handoff is independent of the Unity display.
        if(w<h){int shortSide=w;w=h;h=shortSide;}
        float scale=Math.min(1f,1280f/Math.max(w,h));
        LimbusEmbedded s=new LimbusEmbedded(a,Math.round(w*scale),Math.round(h*scale));
        s.systemWindow=system;s.split=split;
        session=s;
        s.opened=SystemClock.elapsedRealtime();
        LimbusCruiseDisplay.beginPreview(a);
        s.cover(a,content,image);
        if(s.firstImage!=null) {
            // Submit the departing decor before onPause can clear Unity's
            // SurfaceView. Both callbacks are on the main looper; one wins.
            Runnable launch=new Runnable() {
                boolean sent;
                @Override public void run(){
                    if(sent||session!=s)return;
                    sent=true;
                    if(!a.hasWindowFocus()||a.isFinishing()||a.isDestroyed()||!content.isAttachedToWindow()){
                        s.close();return;
                    }
                    launchHost(a,s);
                }
            };
            content.postOnAnimation(()->MAIN.post(launch));
            MAIN.postDelayed(launch,100);
        } else launchHost(a,s);
    }
    private static void launchHost(Activity a,LimbusEmbedded s) {
        try {
            VirtualCore.getConfig().openLimbusViewer(a,s,s.width,s.height);
            s.firstImage=null;
            MAIN.postDelayed(()->{
                if(session==s && s.output==null && s.ticket==0) {
                    if(a.hasWindowFocus())android.widget.Toast.makeText(a,s.systemWindow?"系统小窗未打开，已保留全屏":s.split?"分栏未打开，已保留全屏":"竖屏窗口未打开，已保留全屏",android.widget.Toast.LENGTH_SHORT).show();
                    s.close();
                }
            },15000);
        }catch(RuntimeException e){
            Log.w("BybusViewer","open failed: "+e.getClass().getSimpleName());
            android.widget.Toast.makeText(a,"游戏窗口启动失败 · "+e.getClass().getSimpleName(),android.widget.Toast.LENGTH_SHORT).show();
            s.close();
        }
    }

    public static void paused(Activity a) {
        if(owns(a))LimbusCruiseDisplay.leaving(a);
    }
    public static void stopped(Activity a) {
        if(owns(a)){session.uncover();LimbusCruiseDisplay.stopped(a);}
    }
    static void returned(Activity a) {
        if(!owns(a))return;
        LimbusEmbedded s=session;
        s.cancelTouch();
        session=null;
        com.lody.virtual.helper.compat.LimbusGameOrientation.release(a);
        LimbusCruiseDisplay.foregrounded(a);
        s.releaseOutput();
    }
    static void destroyed(Activity a) {
        if(!owns(a))return;
        LimbusEmbedded s=session;session=null;
        LimbusCruiseDisplay.close(a);s.releaseOutput();
    }
    private void releaseOutput(){
        uncover();
        if(output!=null){output.release();output=null;}
        if(systemOwner!=null){
            Bundle state=new Bundle();state.putLong(TICKET,ticket);
            systemOwner.send(FINISH,state);
            systemOwner=null;
        }
    }
    private void disconnect() {
        cancelTouch();
        Surface old=output;output=null;
        LimbusCruiseDisplay.previewSurface(player.get(),null);
        if(old!=null)old.release();
    }
    private boolean canReopen(Activity a,long id) {
        return parked && id>0 && id==ticket && output==null && !a.isFinishing()
                && LimbusCruiseDisplay.canReopen(a);
    }
    private void close() {
        if(session!=this)return;
        disconnect();
        session=null;
        com.lody.virtual.helper.compat.LimbusGameOrientation.release(player.get());
        LimbusCruiseDisplay.endPreview(player.get());
    }
    private void cancelTouch(){
        if(!touching)return;
        long now=SystemClock.uptimeMillis();
        MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,0,0,0);
        try{LimbusCruiseDisplay.dispatch(player.get(),cancel);}
        finally{touching=false;cancel.recycle();}
    }

    @Override protected void onReceiveResult(int code,Bundle data) {
        Surface next=code==ATTACH && data!=null?data.getParcelable(VIEW):null;
        MotionEvent event=code==TOUCH && data!=null?data.getParcelable(INPUT):null;
        try {
            Activity a=player.get();
            if(session!=this || a==null || a.isDestroyed()||data==null)return;
            long id=data.getLong(TICKET);
            if(code==CHECK){
                ResultReceiver reply=data.getParcelable(REPLY);
                if(reply!=null)reply.send(canReopen(a,id)?CHECK:0,null);
                return;
            }
            if(code==ATTACH){
                if(id<=ticket || next==null || !next.isValid())return;
                if(parked && !canReopen(a,data.getLong(PREVIOUS)))return;
                parked=false;
                cancelTouch();
                Surface old=output;
                if(systemWindow || data.containsKey(REPLY))systemOwner=data.getParcelable(REPLY);
                ticket=id;output=next;next=null;
                LimbusCruiseDisplay.previewSurface(a,output);
                if(old!=null)old.release();
                Log.i("BybusViewer","attached "+width+"x"+height);
                return;
            }
            if(id!=ticket)return;
            if(code==FINISH){close();return;}
            if(parked)return;
            if(code==PARK && id>0){
                if(output!=null)disconnect();
                parked=true;
                LimbusCruiseDisplay.endPreview(a);
                return;
            }
            if(code==DETACH){disconnect();return;}
            if(output==null)return;
            if(code==FRAME){
                if(opened!=0){
                    Log.i("BybusViewer","first frame ms="+(SystemClock.elapsedRealtime()-opened));
                    opened=0;
                }
                LimbusCruiseDisplay.previewFrame(a);
            } else if(event!=null) {
                View root=LimbusCruiseDisplay.inputRoot(a);
                if(root==null || !LimbusCruiseDisplay.owns(a))return;
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN)touching=true;
                if(!touching)return;
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)touching=false;
                Matrix matrix=new Matrix();
                matrix.setScale((float)root.getWidth()/width,(float)root.getHeight()/height);
                event.transform(matrix);
                LimbusCruiseDisplay.dispatch(a,event);
            }
        }catch(RuntimeException e){
            Log.w("BybusViewer","preview event failed: "+e.getClass().getSimpleName());
        }finally{
            if(next!=null)next.release();
            if(event!=null)event.recycle();
        }
    }
}
