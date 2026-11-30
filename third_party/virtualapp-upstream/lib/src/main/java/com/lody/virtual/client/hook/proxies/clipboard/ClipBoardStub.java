package com.lody.virtual.client.hook.proxies.clipboard;

import android.content.ClipData;
import android.content.Context;
import android.os.Build;
import android.os.IInterface;

import com.lody.virtual.client.core.VirtualCore;
import com.lody.virtual.client.hook.base.BinderInvocationProxy;
import com.lody.virtual.client.hook.base.StaticMethodProxy;
import com.lody.virtual.helper.compat.ClipboardMethodCompat;

import java.lang.reflect.Method;

import mirror.android.content.ClipboardManager;
import mirror.android.content.ClipboardManagerOreo;

import com.xdja.zs.IOnPrimaryClipChangedListener;
import com.xdja.zs.VAppPermissionManager;

/**
 * @author Lody
 * @see ClipboardManager
 */
public class ClipBoardStub extends BinderInvocationProxy {
    public ClipBoardStub() {
        super(getInterface(), Context.CLIPBOARD_SERVICE);
    }

    private static IInterface getInterface() {
        // android < 26
        if (ClipboardManager.getService != null) {
            return ClipboardManager.getService.call();
        } else if (ClipboardManagerOreo.mService != null) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    VirtualCore.get().getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            return ClipboardManagerOreo.mService.get(cm);
        } else if (ClipboardManagerOreo.sService != null) {
            //samsung
            return ClipboardManagerOreo.sService.get();
        } else {
            return null;
        }
    }

    @Override
    protected void onBindMethods() {
        super.onBindMethods();
        addMethodProxy(new ClipBoardMethodProxy("getPrimaryClip"));
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.JELLY_BEAN_MR1) {
            addMethodProxy(new ClipBoardMethodProxy("setPrimaryClip"));
            addMethodProxy(new ClipBoardMethodProxy("getPrimaryClipDescription"));
            addMethodProxy(new ClipBoardMethodProxy("hasPrimaryClip"));
            addMethodProxy(new ClipBoardMethodProxy("hasHnPrimaryClip"));
            addMethodProxy(new ClipBoardMethodProxy("clearPrimaryClip"));
            addMethodProxy(new ClipBoardMethodProxy("addPrimaryClipChangedListener"));
            addMethodProxy(new ClipBoardMethodProxy("removePrimaryClipChangedListener"));
            addMethodProxy(new ClipBoardMethodProxy("hasClipboardText"));
        }
    }

    @Override
    public void inject() throws Throwable {
        super.inject();
        if (ClipboardManagerOreo.mService != null) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    VirtualCore.get().getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            ClipboardManagerOreo.mService.set(cm, getInvocationStub().getProxyInterface());
        } else if (ClipboardManagerOreo.sService != null) {
            //samsung 8.0
            ClipboardManagerOreo.sService.set(getInvocationStub().getProxyInterface());
        }
    }

    private class ClipBoardMethodProxy extends StaticMethodProxy {
        public ClipBoardMethodProxy(String name) {
            super(name);
        }

        @Override
        public boolean beforeCall(Object who, Method method, Object... args) {
            String name = method.getName();
            if ("addPrimaryClipChangedListener".equals(name)
                    || "removePrimaryClipChangedListener".equals(name)) {
                ClipboardMethodCompat.rewriteListenerCaller(method, args, getAppPkg(), getHostPkg());
            }
            return true;
        }

        @Override
        public Object call(Object who, Method method, Object... args) throws Throwable {
            String operation = ClipboardMethodCompat.operation(method);
            if (operation == null) return super.call(who, method, args);
            VAppPermissionManager vAppPermissionManager = VAppPermissionManager.get();
            // Keep copy, presence, description and clear on the same virtual clipboard.
            // Do not log ClipData: it can contain login or account-transfer information.
            switch (operation) {
                case "getPrimaryClip":
                    return vAppPermissionManager.getClipData();
                case "setPrimaryClip":
                    if (args == null || args.length == 0 || !(args[0] instanceof ClipData))
                        throw new IllegalArgumentException("ClipData is required");
                    vAppPermissionManager.cacheClipData((ClipData) args[0]);
                    vAppPermissionManager.callPrimaryClipChangedListener();
                    return null;
                case "clearPrimaryClip":
                    vAppPermissionManager.cacheClipData(null);
                    vAppPermissionManager.callPrimaryClipChangedListener();
                    return null;
                case "hasPrimaryClip":
                    return vAppPermissionManager.getClipData() != null;
                case "hasClipboardText":
                    return ClipboardMethodCompat.hasText(vAppPermissionManager.getClipData());
                case "getPrimaryClipDescription":
                    ClipData cd = vAppPermissionManager.getClipData();
                    return cd == null ? null : cd.getDescription();
                case "addPrimaryClipChangedListener":
                    for (Object arg : args) {
                        if (arg == null) {
                            continue;
                        }
                        if (arg instanceof IOnPrimaryClipChangedListener.Stub) {
                            IOnPrimaryClipChangedListener listener = (IOnPrimaryClipChangedListener) arg;
                            vAppPermissionManager.cachePrimaryClipChangedListener(listener);
                        }
                    }
                    return super.call(who, method, args);
                case "removePrimaryClipChangedListener":
                    vAppPermissionManager.removePrimaryClipChangedListener();
                    return super.call(who, method, args);
                default:
                    return super.call(who, method, args);
            }
        }
    }
}
