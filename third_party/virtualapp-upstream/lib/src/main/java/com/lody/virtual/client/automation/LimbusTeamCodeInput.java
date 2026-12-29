package com.lody.virtual.client.automation;

import android.app.Activity;
import android.app.Dialog;
import android.text.Editable;
import android.view.inputmethod.BaseInputConnection;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;

/** Only a foreground owned window or the current presentation player's own Unity dialog. */
final class LimbusTeamCodeInput {
    // Main-thread, fixed booleans only. Do not retain views, codes or user input.
    private static int probe,lastProbe=-1;
    private static long lastLog;
    static boolean sample(Activity owner) {
        probe=1;
        EditText candidate=editor(owner);
        int facts=probe|(candidate!=null?1024:0);
        probe=0;
        long now=android.os.SystemClock.elapsedRealtime();
        if(facts!=lastProbe&&now-lastLog>=250) {
            android.util.Log.i("BybusCruise","Formation editor stage="+facts);
            lastLog=now;lastProbe=facts;
        }
        return candidate!=null;
    }
    private static void found(int bit){if(probe!=0)probe|=bit;}
    private static boolean unity(Class<?> type){return type!=null&&type.getName().startsWith("com.unity3d.player.");}
    private static void dialogs(Object player,boolean follow,java.util.List<Dialog> result)throws Exception{
        if(player==null)return;
        int count=0;
        for(Class<?> c=player.getClass();unity(c);c=c.getSuperclass()){
            for(Field field:c.getDeclaredFields()){
                if(++count>256||result.size()>8)throw new IllegalStateException();
                if(Modifier.isStatic(field.getModifiers()))continue;
                Class<?> declared=field.getType();
                if(Dialog.class.isAssignableFrom(declared)){
                    field.setAccessible(true);
                    Dialog value=(Dialog)field.get(player);
                    if(value!=null&&unity(value.getClass())&&!result.contains(value))result.add(value);
                }else if(follow&&unity(declared)&&!declared.isEnum()){
                    // Unity versions with a separate keyboard controller hold
                    // the dialog one level below the bound player.
                    for(Field child:declared.getDeclaredFields()){
                        if(Modifier.isStatic(child.getModifiers())||!Dialog.class.isAssignableFrom(child.getType()))continue;
                        field.setAccessible(true);
                        dialogs(field.get(player),false,result);
                        break;
                    }
                }
            }
        }
    }
    static EditText editor(Activity activity) {
        if(activity==null||activity.isDestroyed()||activity.isFinishing())return null;
        try {
            boolean background=LimbusCruiseDisplay.owns(activity);
            if(LimbusCruiseDisplay.inputTransitioning())return null;
            if(!background)return foregroundEditor(activity);
            // A Unity keyboard may belong to a small controller inside the
            // player instead of a Dialog field on the player itself.
            if(LimbusCruiseDisplay.inputPlayer(activity)==null)return null;
            found(2);
            return findPlayerEditor(activity,true);
        }catch(Exception ignored){found(512);return null;}
    }
    private static EditText foregroundEditor(Activity activity)throws Exception {
        EditText current=windowEditor(activity,false);
        return current!=null?current:findPlayerEditor(activity,false);
    }
    private static EditText findPlayerEditor(Activity activity,boolean background)throws Exception {
            Object player=background?LimbusCruiseDisplay.inputPlayer(activity):LimbusCruiseDisplay.findPlayer(activity);
            if(player==null)return null;
            EditText result=background?windowEditor(activity,true):null;
            if(result!=null)return result;
            java.util.ArrayList<Dialog> owned=new java.util.ArrayList<>();
            dialogs(player,background,owned);
            for(Dialog dialog:owned) {
                    found(4);
                    if(dialog==null||!dialog.getClass().getName().startsWith("com.unity3d.player.")||
                        !dialog.isShowing()||dialog.getWindow()==null)continue;
                    View root=dialog.getWindow().getDecorView();
                    if(!root.isAttachedToWindow()||root.getWindowToken()==null||
                        (!root.hasWindowFocus()&&!background))continue;
                    if(background) {
                        if(dialog.getOwnerActivity()!=null&&dialog.getOwnerActivity()!=activity)continue;
                        View owner=activity.getWindow().getDecorView(),surface=LimbusCruiseDisplay.inputRoot(activity);
                        if(surface==null||root.getDisplay()==null||(!sameDisplay(owner,root)&&!sameDisplay(surface,root)))continue;
                    }
                    ArrayDeque<View> queue=new ArrayDeque<>();queue.add(root);int seen=0;
                    while(!queue.isEmpty()&&++seen<=96) {
                        View view=queue.removeFirst();
                        if(view instanceof EditText&&view.isEnabled()&&
                            ((view.isShown()&&view.isFocused())||(background&&isPlayerField(root,view,true)))) {
                            EditText candidate=(EditText)view;
                            if(!safeField(candidate))return null;
                            if(result!=null&&result!=candidate)return null;result=candidate;
                        }
                        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)queue.add(group.getChildAt(i));}
                    }
                    if(seen>96)return null;
            }
            return result;
    }
    private static boolean sameDisplay(View owner, View root) {
        return owner.getDisplay()!=null&&root.getDisplay().getDisplayId()==owner.getDisplay().getDisplayId();
    }
    private static boolean safeField(EditText candidate) {
        found(256);
        int type=candidate.getInputType(),variation=type&InputType.TYPE_MASK_VARIATION;
        return !(candidate.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod)&&
            (type&InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT&&
            variation!=InputType.TYPE_TEXT_VARIATION_PASSWORD&&variation!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD&&
            variation!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    }
    // With an embedded surface the underlying Activity is covered. Android sets
    // the keyboard window to GONE even though the game's editor is still open.
    // Accept only this player's bottom soft-input dialog, never an arbitrary
    // text field. The request also needs the live formation popup and slot,
    // a still-empty editor, the same display epoch and a separate TMP readback.
    private static boolean isPlayerField(View root,View view,boolean dialogOwned) {
        found(8);
        if(!root.isAttachedToWindow()||!view.isAttachedToWindow()||root.getWindowToken()==null||
                !root.getWindowToken().equals(view.getWindowToken())||!view.isEnabled()||
                !(view instanceof EditText)||!(root.getLayoutParams() instanceof android.view.WindowManager.LayoutParams))
            return false;
        found(2048);
        android.view.WindowManager.LayoutParams lp=(android.view.WindowManager.LayoutParams)root.getLayoutParams();
        if(lp.type!=android.view.WindowManager.LayoutParams.TYPE_APPLICATION ||
            (lp.gravity&android.view.Gravity.VERTICAL_GRAVITY_MASK)!=android.view.Gravity.BOTTOM)return false;
        found(4096);
        final boolean local=unity(view.getClass());
        final boolean hidden=root.getWindowVisibility()!=View.VISIBLE||root.getVisibility()!=View.VISIBLE;
        if(local)found(32);
        if(hidden)found(8192);
        if(view.getVisibility()==View.VISIBLE)found(16384);
        if(view.isFocusable())found(32768);
        // softInputMode is a request to the window manager, not an owner ID.
        // On vivo a bound Unity field kept its token and local visibility but
        // the in-memory request did not equal the system's effective mode.
        // Only a Unity-specific editor or its player's exact Dialog qualifies.
        if(!dialogOwned&&!local)return false;
        if(!view.isFocusable()||view.getVisibility()!=View.VISIBLE)return false;
        final View focused=root.findFocus();
        if(focused!=null&&focused!=view)return false;
        found(16);
        return hidden||focused==view;
    }
    private static EditText windowEditor(Activity activity,boolean embedded)throws Exception {
        // WindowInspector is a public, process-local API. Unity's keyboard is a separate
        // window, so Activity.getCurrentFocus() cannot find it. Older Android uses the
        // same process-local window list, still gated by the current Activity's tokens.
        java.util.List<?> roots;
        if(android.os.Build.VERSION.SDK_INT>=29)roots=android.view.inspector.WindowInspector.getGlobalWindowViews();
        else {
            Class<?> manager=Class.forName("android.view.WindowManagerGlobal");
            Object instance=manager.getDeclaredMethod("getInstance").invoke(null);
            Field views=manager.getDeclaredField("mViews");views.setAccessible(true);
            Object value=views.get(instance);if(!(value instanceof java.util.List))return null;
            roots=new java.util.ArrayList<>((java.util.List<?>)value);
        }
        if(roots.size()>32)return null;
        View owner=activity.getWindow().getDecorView();EditText result=null;
        for(Object item:roots) {
            if(!(item instanceof View))continue;View root=(View)item;
            if(root==owner||(!embedded&&(!root.isShown()||!root.hasWindowFocus()))||root.getDisplay()==null||owner.getDisplay()==null||
                root.getDisplay().getDisplayId()!=owner.getDisplay().getDisplayId())continue;
            if(!(root.getLayoutParams() instanceof android.view.WindowManager.LayoutParams))continue;
            android.view.WindowManager.LayoutParams params=(android.view.WindowManager.LayoutParams)root.getLayoutParams();
            if(params.type<1||params.type>99)continue;
            found(64);
            android.os.IBinder activityToken=owner.getLayoutParams() instanceof android.view.WindowManager.LayoutParams?
                ((android.view.WindowManager.LayoutParams)owner.getLayoutParams()).token:null;
            // A TYPE_APPLICATION dialog has its own IWindow token. Both windows' layout
            // params still carry the same Activity token; do not confuse these identities.
            boolean token=activityToken!=null&&activityToken.equals(params.token)||
                owner.getApplicationWindowToken()!=null&&owner.getApplicationWindowToken().equals(root.getApplicationWindowToken())||
                owner.getWindowToken()!=null&&owner.getWindowToken().equals(params.token);
            if(!token)continue;
            found(128);
            ArrayDeque<View> queue=new ArrayDeque<>();queue.add(root);int seen=0;
            while(!queue.isEmpty()&&++seen<=96) {
                View view=queue.removeFirst();
                if(view instanceof EditText&&view.isEnabled()&&(embedded?isPlayerField(root,view,false):
                        view.isShown()&&view.isFocused())) {
                    EditText candidate=(EditText)view;
                    if(!safeField(candidate))return null;
                    if(result!=null&&result!=candidate)return null;result=candidate;
                }
                if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)queue.add(group.getChildAt(i));}
            }
            if(seen>96)return null;
        }
        return result;
    }
    static String fill(Activity activity,EditText field,String code) {
        return LimbusTeamCodeWriter.commit(new LimbusTeamCodeWriter.Editor() {
            @Override public boolean current() {
                return field!=null && field==editor(activity) && (field.hasWindowFocus()||LimbusCruiseDisplay.inputPlayer(activity)!=null);
            }
            @Override public CharSequence read() { return field.getText(); }
            @Override public void replace(String value) {
                // Use the EditText's own filters and Unity TextWatcher. Calling
                // the OEM paste menu can read a different clipboard or throw.
                Editable text=field.getText();
                BaseInputConnection.removeComposingSpans(text);
                text.replace(0,text.length(),value);
            }
            @Override public void done() { field.onEditorAction(EditorInfo.IME_ACTION_DONE); }
        },code);
    }
}
