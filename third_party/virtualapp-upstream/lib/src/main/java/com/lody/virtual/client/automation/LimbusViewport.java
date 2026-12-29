package com.lody.virtual.client.automation;

/** Unscaled game pixels and host-window pixels are separate coordinate spaces. */
public final class LimbusViewport {
    public final float left, top, scale;
    public final int width, height;
    public final float panelSize;
    public final boolean sidebar;

    private LimbusViewport(int w,int h,float x,float y,float scale,boolean side,float panelSize) {
        width=w; height=h; left=x; top=y; this.scale=scale; sidebar=side; this.panelSize=panelSize;
    }

    public static LimbusViewport fit(int width,int height,float density,int left,int top,int right,int bottom,int percent) {
        if(width<=0||height<=0||!Float.isFinite(density)||density<=0)throw new IllegalArgumentException();
        float w=width-left-right, h=height-top-bottom;
        boolean side=w>h*1.25f;
        float pad=Math.min(16*density,Math.min(w,h)*.05f);
        float maxW=side?w-Math.min(202*density,w*.31f)-3*pad:w-2*pad;
        float maxH=side?h-2*pad:h-Math.min(208*density,h*.35f)-3*pad;
        float fit=Math.min(maxW/width,maxH/height);
        float scale=Math.min(.94f,Math.max(.1f,fit*Math.max(60,Math.min(100,percent))/100f));
        return new LimbusViewport(width,height,left+pad+(maxW-width*scale)*.5f,
            top+pad+(maxH-height*scale)*.5f,scale,side,side?w-3*pad-maxW:h-3*pad-maxH);
    }

    public boolean contains(float x,float y) {
        return x>=left&&y>=top&&x<left+width*scale&&y<top+height*scale;
    }
    public float gameX(float x){return (x-left)/scale;}
    public float gameY(float y){return (y-top)/scale;}
}
