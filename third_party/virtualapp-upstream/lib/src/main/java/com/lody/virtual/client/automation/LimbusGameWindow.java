package com.lody.virtual.client.automation;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * BYBUS's in-window control surface. The game stays in its original content tree:
 * the producer buffer stays fixed while the SurfaceView destination rectangle moves.
 */
final class LimbusGameWindow extends FrameLayout {
    private static final int GREEN=0xff245449, INK=0xff203a31, SOFT=0xffe5eee6;
    private final Activity activity;
    private final ViewGroup game;
    private final SurfaceView surface;
    private final ScrollView controls;
    private final LinearLayout panel;
    private final TextView detail;
    private final Paint mat=new Paint();
    private final int[] anchor=new int[2];
    private final float density;
    private int sourceWidth,sourceHeight;
    private boolean fixedByUs, layingOut;
    private final android.view.ViewTreeObserver.OnPreDrawListener keepDestination=this::beforeDraw;
    private boolean beforeDraw(){
        if(!disposed && scale!=1 && surface.getRootView()==getRootView())placeSurface(scale);
        return true;
    }
    private final TextView[] sizes=new TextView[3], rates=new TextView[3];
    private final int[] fps={0,30,60};
    private int mode=1,extent=2,limit;
    private ValueAnimator animation;
    private LimbusViewport target;
    private float scale=1,x,y;
    private boolean disposed,adjusting;
    private int safeLeft,safeTop,safeRight,safeBottom;
    private long lastSample,worstGap;
    private int samples;
    private final View.OnLayoutChangeListener changed=(v,l,t,r,b,ol,ot,or,ob)->{
        if(l!=ol||r!=or||t!=ot||b!=ob)post(this::arrange);
    };

    static LimbusGameWindow attach(Activity a,SurfaceView surface,int limit) {
        View root=a.getWindow().getDecorView();
        View content=a.findViewById(android.R.id.content);
        if(!(root instanceof ViewGroup)||!(content instanceof ViewGroup)||root==content||
            !content.getMatrix().isIdentity()||surface.getRootView()!=root)return null;
        View cursor=surface;
        while(cursor!=content && cursor.getParent() instanceof View)cursor=(View)cursor.getParent();
        if(cursor!=content)return null;
        LimbusGameWindow layer=new LimbusGameWindow(a,(ViewGroup)content,surface,limit);
        ((ViewGroup)root).addView(layer,new FrameLayout.LayoutParams(-1,-1));
        content.addOnLayoutChangeListener(layer.changed);
        layer.getViewTreeObserver().addOnPreDrawListener(layer.keepDestination);
        return layer;
    }

    private LimbusGameWindow(Activity a,ViewGroup tree,SurfaceView surface,int fpsLimit) {
        super(a);
        this.activity=a;this.game=tree;this.surface=surface;this.limit=fpsLimit;
        sourceWidth=surface.getWidth();sourceHeight=surface.getHeight();
        density=getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        mat.setColor(0xffeef2ea);
        controls=new ScrollView(a);
        controls.setFillViewport(true);controls.setVerticalScrollBarEnabled(false);
        controls.setBackground(shape(0xfffdfef9,24));
        panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(14),dp(12),dp(14),dp(12));
        controls.addView(panel,new ScrollView.LayoutParams(-1,-2));
        TextView brand=text("BYBUS",17,INK);
        brand.setLetterSpacing(.12f);
        panel.addView(brand,new LinearLayout.LayoutParams(-1,dp(27)));
        detail=text("",12,0xff587066);
        panel.addView(detail,new LinearLayout.LayoutParams(-1,dp(22)));
        TextView expand=text("返回全屏",15,Color.WHITE);
        expand.setBackground(shape(GREEN,22));expand.setOnClickListener(v->selectMode(1));
        panel.addView(expand,row(44,10));
        panel.addView(text("窗口大小",12,INK),row(22,10));
        choices(sizes,new String[]{"小","中","大"},i->{
            extent=i;highlight(sizes,i);animateTo(true);
        });
        panel.addView(text("帧率上限",12,INK),row(22,8));
        choices(rates,new String[]{"默认","30","60"},i->LimbusGameResolution.chooseFrameLimit(fps[i]));
        highlight(sizes,extent);setRate(limit);
        controls.setVisibility(INVISIBLE);
        addView(controls,new LayoutParams(1,1));
    }

    private int dp(int n){return Math.round(n*density);}
    private GradientDrawable shape(int color,int radius){
        GradientDrawable result=new GradientDrawable();result.setColor(color);result.setCornerRadius(dp(radius));return result;
    }
    private TextView text(String value,int size,int color){
        TextView t=new TextView(activity);t.setText(value);t.setGravity(Gravity.CENTER);
        t.setTextColor(color);t.setTextSize(size);t.setTypeface(Typeface.DEFAULT,size>=15?Typeface.BOLD:Typeface.NORMAL);
        t.setIncludeFontPadding(false);return t;
    }
    private LinearLayout.LayoutParams row(int height,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(height));lp.topMargin=dp(margin);return lp;
    }
    private interface Choice { void select(int i); }
    private void choices(TextView[] views,String[] titles,Choice listener){
        LinearLayout r=new LinearLayout(activity);
        r.setBackground(shape(SOFT,16));r.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<views.length;i++){
            final int index=i;TextView item=text(titles[i],13,INK);
            item.setOnClickListener(v->listener.select(index));views[i]=item;
            r.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        }
        panel.addView(r,row(43,4));
    }
    private void highlight(TextView[] group,int index){
        for(int i=0;i<group.length;i++){
            group[i].setSelected(i==index);
            group[i].setBackground(i==index?shape(GREEN,14):null);
            group[i].setTextColor(i==index?Color.WHITE:GREEN);
        }
    }
    void setRate(int rate){
        limit=rate;highlight(rates,rate==0?0:rate==30?1:rate==60?2:-1);
        Rect buffer=surface.getHolder().getSurfaceFrame();
        detail.setText(buffer.width()+" × "+buffer.height()+(rate>0?" · "+rate+" FPS":""));
    }
    private void arrange(){
        if(disposed||surface.getRootView()!=getRootView()||getWidth()==0||game.getWidth()==0||getHeight()==0||game.getHeight()==0)return;
        WindowInsets in=getRootWindowInsets();
        if(in!=null){
            safeLeft=in.getSystemWindowInsetLeft();safeRight=in.getSystemWindowInsetRight();
            safeTop=in.getSystemWindowInsetTop();safeBottom=in.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=28&&in.getDisplayCutout()!=null){
                safeLeft=Math.max(safeLeft,in.getDisplayCutout().getSafeInsetLeft());
                safeRight=Math.max(safeRight,in.getDisplayCutout().getSafeInsetRight());
                safeTop=Math.max(safeTop,in.getDisplayCutout().getSafeInsetTop());
                safeBottom=Math.max(safeBottom,in.getDisplayCutout().getSafeInsetBottom());
            }
        }
        // Measure the original container, never the scaled visible rectangle.
        if(surface.getRootView()==getRootView() && scale==1f){
            sourceWidth=surface.getWidth();sourceHeight=surface.getHeight();
        }
        game.getLocationInWindow(anchor);
        anchor[0]-=Math.round(x);anchor[1]-=Math.round(y);
        target=fit();
        LayoutParams lp=(LayoutParams)controls.getLayoutParams();
        int pad=Math.min(dp(16),Math.min(game.getWidth(),game.getHeight())/20);
        lp.width=target.sidebar?Math.round(target.panelSize):game.getWidth()-safeLeft-safeRight-pad*2;
        lp.height=target.sidebar?game.getHeight()-safeTop-safeBottom-pad*2:Math.round(target.panelSize);
        lp.leftMargin=anchor[0]+game.getWidth()-safeRight-pad-lp.width;
        lp.topMargin=anchor[1]+game.getHeight()-safeBottom-pad-lp.height;
        controls.setLayoutParams(lp);
        animateTo(false);
    }
    private LimbusViewport fit(){
        return LimbusViewport.fit(game.getWidth(),game.getHeight(),density,safeLeft,safeTop,safeRight,safeBottom,60+extent*20);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){post(this::arrange);}
    void apply(int desired){
        if(disposed||desired==mode)return;
        mode=desired;
        if(target!=null)animateTo(true);
    }
    private void selectMode(int desired){
        apply(desired);LimbusGameResolution.persistMode(desired);
    }
    private void animateTo(boolean animate){
        if(disposed||target==null)return;
        if(animation!=null){animation.cancel();animation=null;}
        // Never compound the application sidebar transform with an OS window.
        boolean compact=mode==2 && !LimbusGameResolution.systemWindow(activity);
        target=fit();
        float toX=compact?target.left:0,toY=compact?target.top:0,toScale=compact?target.scale:1;
        float fromX=x,fromY=y,fromScale=scale;
        if(!animate||!isAttachedToWindow()||fromScale==toScale){
            applyFrame(toX,toY,toScale,compact?1:0);
            controls.setVisibility(compact?VISIBLE:INVISIBLE);adjusting=false;return;
        }
        float fromAlpha=controls.getAlpha(),toAlpha=compact?1:0;
        controls.setVisibility(VISIBLE);adjusting=true;
        samples=0;lastSample=worstGap=0;
        ValueAnimator animator=ValueAnimator.ofFloat(0f,1f);
        animator.setDuration(260);animator.setInterpolator(new PathInterpolator(.2f,0,.15f,1));
        animator.addUpdateListener(value->{
            float t=(float)value.getAnimatedValue();
            long now=SystemClock.uptimeMillis();
            if(lastSample>0)worstGap=Math.max(worstGap,now-lastSample);
            lastSample=now;samples++;
            applyFrame(fromX+(toX-fromX)*t,fromY+(toY-fromY)*t,fromScale+(toScale-fromScale)*t,
                fromAlpha+(toAlpha-fromAlpha)*t);
        });
        animator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationCancel(Animator a){animation=null;}
            @Override public void onAnimationEnd(Animator a){
                if(animation!=a)return;
                animation=null;adjusting=false;
                controls.setVisibility(compact?VISIBLE:INVISIBLE);
                Log.i("BybusViewport","mode="+mode+" frames="+samples+" maxCallbackGapMs="+worstGap+
                    " scale="+scale+" x="+x+" y="+y+" buffer="+surface.getHolder().getSurfaceFrame().toShortString());
            }
        });
        animation=animator;animator.start();
    }
    private void applyFrame(float dx,float dy,float factor,float opacity){
        x=dx;y=dy;scale=factor;
        game.setTranslationX(x);game.setTranslationY(y);
        if(surface.getRootView()==getRootView()&&(factor!=1f||fixedByUs||adjusting))placeSurface(factor);
        controls.setAlpha(opacity);
        controls.setTranslationX(target.sidebar?(1-opacity)*dp(18):0);
        controls.setTranslationY(target.sidebar?0:(1-opacity)*dp(18));
        invalidate();
    }
    // Some vendor renderers translate a SurfaceView but drop its ancestor's scale.
    // Pin the producer once, then change only the real destination bounds, including
    // after Unity has relaid out its children. Never resize the buffer every frame.
    private void placeSurface(float factor){
        if(layingOut||sourceWidth<=0||sourceHeight<=0)return;
        int w=Math.max(1,Math.round(sourceWidth*factor)),h=Math.max(1,Math.round(sourceHeight*factor));
        if(surface.getWidth()==w&&surface.getHeight()==h&&(!fixedByUs||factor!=1))return;
        layingOut=true;
        try {
            if(factor!=1 && !fixedByUs && !LimbusGameResolution.hasOverride()){
                Rect buffer=surface.getHolder().getSurfaceFrame();
                if(buffer.width()<=0||buffer.height()<=0)return;
                fixedByUs=buffer.width()==sourceWidth&&buffer.height()==sourceHeight;
                if(fixedByUs)surface.getHolder().setFixedSize(buffer.width(),buffer.height());
            }
            surface.layout(surface.getLeft(),surface.getTop(),surface.getLeft()+w,surface.getTop()+h);
            if(factor==1&&fixedByUs){
                fixedByUs=false;
                if(!LimbusGameResolution.hasOverride())surface.getHolder().setSizeFromLayout();
            }
        }finally{layingOut=false;}
    }
    int sourceWidth(){return sourceWidth;}
    int sourceHeight(){return sourceHeight;}
    boolean placing(){return layingOut;}
    void fixed(){fixedByUs=true;}
    void leaving(){
        if(animation!=null)animation.cancel();
        adjusting=false;
        if(scale!=1f)applyFrame(0,0,1,0);
    }
    void returned(){post(this::arrange);}
    @Override protected void onDraw(Canvas c){
        if(scale==1)return;
        float l=anchor[0]+x,t=anchor[1]+y,r=l+game.getWidth()*scale,b=t+game.getHeight()*scale;
        c.drawRect(0,0,getWidth(),t,mat);c.drawRect(0,b,getWidth(),getHeight(),mat);
        c.drawRect(0,t,l,b,mat);c.drawRect(r,t,getWidth(),b,mat);
    }
    boolean compact(){return !disposed && (adjusting||scale!=1f) && surface.getRootView()==getRootView();}
    boolean changing(){return adjusting;}
    boolean outside(MotionEvent e){
        if(adjusting)return true;
        float px=e.getX(),py=e.getY();
        if(compact())return !target.contains(px-anchor[0],py-anchor[1]);
        return false;
    }
    Matrix inverse(){
        Matrix m=new Matrix();m.setScale(1/scale,1/scale);
        m.postTranslate(anchor[0]-(anchor[0]+x)/scale,anchor[1]-(anchor[1]+y)/scale);return m;
    }
    void logicalOrigin(int[] location){
        location[0]=anchor[0]+Math.round((location[0]-anchor[0]-x)/scale);
        location[1]=anchor[1]+Math.round((location[1]-anchor[1]-y)/scale);
    }
    boolean fullyVisible(Rect r){
        return !adjusting && Math.abs(r.width()-sourceWidth*scale)<=1 &&
            Math.abs(r.height()-sourceHeight*scale)<=1;
    }
    boolean dispatchGame(MotionEvent logical){
        MotionEvent local=MotionEvent.obtain(logical);
        try{
            local.offsetLocation(-anchor[0],-anchor[1]);
            // Bypass only the outer transform. The game's child hierarchy and Activity
            // fallback receive the same local coordinates as a normal full-size window.
            return game.dispatchTouchEvent(local)||activity.onTouchEvent(logical);
        }finally{local.recycle();}
    }
    void release(){
        disposed=true;if(animation!=null)animation.cancel();
        game.removeOnLayoutChangeListener(changed);
        if(getViewTreeObserver().isAlive())getViewTreeObserver().removeOnPreDrawListener(keepDestination);
        if(target!=null)applyFrame(0,0,1,0);
        if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);
    }
}
