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
    static EditText editor(Activity activity) {
        if(activity==null||activity.isDestroyed()||activity.isFinishing())return null;
        try {
            boolean background=LimbusCruiseDisplay.owns(activity);
            if(LimbusCruiseDisplay.inputTransitioning())return null;
            if(!background) {
                EditText inspected=windowEditor(activity);
                if(inspected!=null)return inspected;
            }
            // The Android window may not get global focus in the background.
            // Never search unfocused process windows; require the bound player's
            // actual Dialog reference, local field focus and live display owner.
            Object player=background?LimbusCruiseDisplay.inputPlayer(activity):LimbusCruiseDisplay.findPlayer(activity);
            if(player==null)return null;
            EditText result=null;
            for(Class<?> type=player.getClass();type!=null&&type.getName().startsWith("com.unity3d.player.");type=type.getSuperclass()) {
                for(Field field:type.getDeclaredFields()) {
                    if(Modifier.isStatic(field.getModifiers())||!Dialog.class.isAssignableFrom(field.getType()))continue;
                    field.setAccessible(true);Dialog dialog=(Dialog)field.get(player);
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
                        if(view instanceof EditText&&view.isShown()&&view.isFocused()&&view.isEnabled()) {
                            EditText candidate=(EditText)view;
                            if(!safeField(candidate))return null;
                            if(result!=null&&result!=candidate)return null;result=candidate;
                        }
                        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)queue.add(group.getChildAt(i));}
                    }
                    if(seen>96)return null;
                }
            }
            return result;
        }catch(Exception ignored){return null;}
    }
    private static boolean sameDisplay(View owner, View root) {
        return owner.getDisplay()!=null&&root.getDisplay().getDisplayId()==owner.getDisplay().getDisplayId();
    }
    private static boolean safeField(EditText candidate) {
        int type=candidate.getInputType(),variation=type&InputType.TYPE_MASK_VARIATION;
        return !(candidate.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod)&&
            (type&InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT&&
            variation!=InputType.TYPE_TEXT_VARIATION_PASSWORD&&variation!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD&&
            variation!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    }
    private static EditText windowEditor(Activity activity)throws Exception {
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
            if(root==owner||!root.isShown()||!root.hasWindowFocus()||root.getDisplay()==null||owner.getDisplay()==null||
                root.getDisplay().getDisplayId()!=owner.getDisplay().getDisplayId())continue;
            if(!(root.getLayoutParams() instanceof android.view.WindowManager.LayoutParams))continue;
            android.view.WindowManager.LayoutParams params=(android.view.WindowManager.LayoutParams)root.getLayoutParams();
            if(params.type<1||params.type>99)continue;
            android.os.IBinder activityToken=owner.getLayoutParams() instanceof android.view.WindowManager.LayoutParams?
                ((android.view.WindowManager.LayoutParams)owner.getLayoutParams()).token:null;
            // A TYPE_APPLICATION dialog has its own IWindow token. Both windows' layout
            // params still carry the same Activity token; do not confuse these identities.
            boolean token=activityToken!=null&&activityToken.equals(params.token)||
                owner.getApplicationWindowToken()!=null&&owner.getApplicationWindowToken().equals(root.getApplicationWindowToken())||
                owner.getWindowToken()!=null&&owner.getWindowToken().equals(params.token);
            if(!token)continue;
            ArrayDeque<View> queue=new ArrayDeque<>();queue.add(root);int seen=0;
            while(!queue.isEmpty()&&++seen<=96) {
                View view=queue.removeFirst();
                if(view instanceof EditText&&view.isShown()&&view.isFocused()&&view.isEnabled()) {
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
