package com.lody.virtual.client.automation;

/** Pure sizing rules shared by the host settings and the game surface. */
public final class LimbusResolutionPolicy {
    private LimbusResolutionPolicy() { }
    public static boolean valid(int percent) { return percent==100||percent==75||percent==50; }
    public static int[] parse(String text) {
        try {
            String[] parts=text.trim().split(":",-1);
            if(parts.length!=2)return new int[]{100,0};
            int front=Integer.parseInt(parts[0]),back=Integer.parseInt(parts[1]);
            if(valid(front)&&(back==0||valid(back)))return new int[]{front,back};
        } catch(RuntimeException ignored) { }
        return new int[]{100,0};
    }
    public static int effective(int front,int back,boolean background) {
        return background&&valid(back)?back:valid(front)?front:100;
    }
    public static int[] size(int width,int height,int percent) {
        if(width<=0||height<=0||!valid(percent))return new int[]{0,0};
        return new int[]{Math.max(1,Math.round(width*(percent/100f))),Math.max(1,Math.round(height*(percent/100f)))};
    }
    /** A game may choose a lower resolution. Only a stale viewport or a
     * buffer pinned to the old window should be returned to the layout. */
    public static boolean staleWindow(int oldW,int oldH,int width,int height,int bufferW,int bufferH) {
        if(width<=0||height<=0||bufferW<=0||bufferH<=0||(width==bufferW && height==bufferH))return false;
        if(oldW==bufferW&&oldH==bufferH)return true;
        return Math.abs(width/(double)height-bufferW/(double)bufferH)>.03;
    }
    public static boolean rotatedWindow(int w,int h,int maxW,int maxH,int rootW,int rootH) {
        // Requires a smaller landscape app window on a still-portrait display,
        // never just a letterbox, an IME inset or a rotation in flight.
        return maxW>0 && maxH>maxW && w>maxW && w<maxH && h==maxW && rootW==w && rootH==h;
    }
    public static float inputScale(int buffer,float baseline) {
        return buffer>0&&baseline>0&&Float.isFinite(baseline)?buffer/baseline:1f;
    }
}
