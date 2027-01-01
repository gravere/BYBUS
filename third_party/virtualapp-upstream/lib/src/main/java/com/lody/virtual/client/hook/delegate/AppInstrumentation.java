package com.lody.virtual.client.hook.delegate;

import com.lody.virtual.client.NativeEngine;

import android.app.Activity;
import android.app.Application;
import android.app.Fragment;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebSettings;

import com.lody.virtual.client.VClient;
import com.lody.virtual.client.core.InvocationStubManager;
import com.lody.virtual.client.core.VirtualCore;
import com.lody.virtual.client.fixer.ActivityFixer;
import com.lody.virtual.client.fixer.ContextFixer;
import com.lody.virtual.client.hook.proxies.am.HCallbackStub;
import com.lody.virtual.client.ipc.VActivityManager;
import com.lody.virtual.client.stub.StubManifest;
import com.lody.virtual.client.interfaces.IInjector;
import com.lody.virtual.helper.compat.ActivityManagerCompat;
import com.lody.virtual.helper.compat.ContainerRuntimeEvent;
import com.lody.virtual.helper.compat.BundleCompat;
import com.lody.virtual.helper.compat.MicrogActivityIdentity;
import com.lody.virtual.helper.compat.MicrogAuthUiPolicy;
import com.lody.virtual.os.VUserHandle;
import com.lody.virtual.remote.ClientConfig;
import com.lody.virtual.remote.StubActivityRecord;
import com.xdja.zs.IUiCallback;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.WeakHashMap;

import mirror.android.app.ActivityThread;
import mirror.android.app.LoadedApk;

/**
 * <p>负责在虚拟进程中接管 Android Instrumentation，并在目标 Activity 创建前恢复其包、
 * 主题、调用身份和厂商兼容环境。</p>
 *
 * @author Lody
 */
public final class AppInstrumentation extends InstrumentationDelegate implements IInjector {

    private static final String TAG = AppInstrumentation.class.getSimpleName();
    private static final String LIMBUS_PACKAGE = "com.ProjectMoon.LimbusCompany";
    // compileSdk 35 尚未提供 Android 16 的常量，因此在这里明确保留 API 级别。
    private static final int ANDROID_16_API_LEVEL = 36;
    private static final String GMS_PACKAGE = "com.google.android.gms";
    private static final String MICROG_ASSISTED_SIGN_IN_ACTIVITY =
            "org.microg.gms.auth.signin.AssistedSignInActivity";
    private static final String MICROG_AUTH_SIGN_IN_ACTIVITY =
            "org.microg.gms.auth.signin.AuthSignInActivity";
    private static final String MICROG_LOGIN_ACTIVITY =
            "org.microg.gms.auth.login.LoginActivity";
    private static Object sActivityClientControllerProxy;
    private static boolean sOplusActivityManagerFallbackAttempted;

    private static AppInstrumentation gDefault;
    private final WeakHashMap<Activity, StubActivityRecord> pendingStubRecords = new WeakHashMap<>();

    private AppInstrumentation(Instrumentation base) {
        super(base);
    }

    public static AppInstrumentation getDefault() {
        if (gDefault == null) {
            synchronized (AppInstrumentation.class) {
                if (gDefault == null) {
                    gDefault = create();
                }
            }
        }
        return gDefault;
    }

    private static AppInstrumentation create() {
        Instrumentation instrumentation = ActivityThread.mInstrumentation.get(VirtualCore.mainThread());
        if (instrumentation instanceof AppInstrumentation) {
            return (AppInstrumentation) instrumentation;
        }
        return new AppInstrumentation(instrumentation);
    }


    @Override
    public void inject() {
        base = ActivityThread.mInstrumentation.get(VirtualCore.mainThread());
        Log.i("LimbusVA", "AppInstrumentation inject base=" + base);
        ActivityThread.mInstrumentation.set(VirtualCore.mainThread(), this);
        Log.i("LimbusVA", "AppInstrumentation inject done current="
                + ActivityThread.mInstrumentation.get(VirtualCore.mainThread()));
    }

    @Override
    public boolean isEnvBad() {
        return !checkInstrumentation(ActivityThread.mInstrumentation.get(VirtualCore.mainThread()));
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            Field[] fields = clazz.getDeclaredFields();
            if (fields != null) {
                for (Field field : fields) {
                    if (Instrumentation.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        Object obj;
                        try {
                            obj = field.get(instrumentation);
                        } catch (IllegalAccessException e) {
                            return false;
                        }
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkActivityCallback() {
        InvocationStubManager.getInstance().checkEnv(HCallbackStub.class);
        InvocationStubManager.getInstance().checkEnv(AppInstrumentation.class);
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newApplication(cl, className,
                com.lody.virtual.client.hook.providers.ProviderRouting.wrap(context));
    }

    /**
     * 在目标 Activity 执行 {@code onCreate()} 前恢复虚拟应用上下文，并应用必要的系统兼容修复。
     *
     * @param activity 即将创建的目标 Activity
     * @param icicle Android 传入的已保存实例状态，可为空
     */
    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        if (activity instanceof IncompleteProviderActivity) {
            super.callActivityOnCreate(activity, null);
            return;
        }
        checkActivityCallback();
        ActivityInfo targetInfo = applyStubActivityRecord(activity);
        if (targetInfo == null) {
            targetInfo = getVirtualTargetActivityInfo(activity);
        }
        // Android 9+ HCallback may unwrap the host stub before Instrumentation.newActivity(), so
        // pendingStubRecords is empty even though this is still a client-local virtual Activity.
        restoreVirtualCallingIdentity(activity, targetInfo);
        ContextFixer.fixContext(activity);
        restoreTargetActivityContext(activity, targetInfo);
        applyLimbusThreadContextClassLoader(targetInfo, "callActivityOnCreate");
        ActivityFixer.fixActivity(activity);
        // Unity 会在 Activity.onCreate() 内创建 PhoneWindow。必须在进入目标 Activity 之前完成
        // ColorOS 服务兜底，否则厂商导航栏策略会直接解引用尚未创建的服务并终止主线程。
        installOplusActivityManagerFallbackIfNeeded(activity);
        ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
        if (info != null) {
            if (com.lody.virtual.helper.compat.LimbusGameOrientation.prepare(activity)
                    && Build.VERSION.SDK_INT >= 31) {
                installActivityClientProxyIfNeeded();
            }
            // Restoring guest resources clears the stub theme. Activities without an explicit
            // theme (including microG settings) must inherit their application's theme again.
            int theme = info.getThemeResource();
            if (theme != 0) {
                activity.setTheme(theme);
            }
            if (!com.lody.virtual.helper.compat.LimbusGameOrientation.apply(activity)
                    && activity.getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    && info.screenOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                if (activity.getRequestedOrientation() != info.screenOrientation) {
                    ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
                    boolean needWait;
                    //set orientation
                    Configuration configuration = activity.getResources().getConfiguration();
                    if (isOrientationLandscape(info.screenOrientation)) {
                        needWait = configuration.orientation != Configuration.ORIENTATION_LANDSCAPE;
                        configuration.orientation = Configuration.ORIENTATION_LANDSCAPE;
                    } else {
                        needWait = configuration.orientation != Configuration.ORIENTATION_PORTRAIT;
                        configuration.orientation = Configuration.ORIENTATION_PORTRAIT;
                    }
                    if (needWait) {
                        try {
                            Thread.sleep(800);
                        } catch (Exception e) {
                            //ignore
                        }
                    }
                }
            }
        }
        com.lody.virtual.helper.compat.LimbusAppleAuthBridge.created(activity);
        MicrogActivityIdentity.rememberLogin(activity);
        if (Build.VERSION.SDK_INT >= 31 && GMS_PACKAGE.equals(activity.getPackageName())
                && MICROG_LOGIN_ACTIVITY.equals(activity.getClass().getName())) {
            installActivityClientProxyIfNeeded();
        }
        com.lody.virtual.client.stub.GuestRuntimeService.bindForGuest();
        com.lody.virtual.helper.compat.GoogleAuthDiagnostics.activity(activity, "CREATE");
        super.callActivityOnCreate(activity, icicle);
        com.lody.virtual.helper.compat.LimbusGameOrientation.contentReady(activity);
        com.lody.virtual.helper.compat.LimbusGameOrientation.apply(activity);
        com.lody.virtual.helper.compat.MicrogActivityInsets.apply(activity);
        prepareMicrogLoginWebView(activity);
    }

    /** A sign-in WebView may be attached after onCreate or replaced on resume.
     * Never read its URL, cookies, credentials or DOM. Only correct an actual network
     * block or cache-only policy. The provider owns navigation and consent. */
    private static final class LoginPage {
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final java.lang.ref.WeakReference<Activity> owner;
        int checks;
        LoginPage(Activity activity) { owner=new java.lang.ref.WeakReference<>(activity); }
    }
    private LoginPage currentLogin;
    private void retireLoginPage(Activity activity) {
        LoginPage check=currentLogin;
        if(check==null || check.owner.get()!=activity)return;
        currentLogin=null;
        check.main.removeCallbacksAndMessages(null);
    }

    private void prepareMicrogLoginWebView(Activity activity) {
        if (activity==null || !MICROG_LOGIN_ACTIVITY.equals(activity.getClass().getName()) ||
                !GMS_PACKAGE.equals(VClient.get().getCurrentPackage())) return;
        if (currentLogin!=null) currentLogin.main.removeCallbacksAndMessages(null);
        currentLogin=new LoginPage(activity);
        checkLoginPage(currentLogin);
    }

    private void checkLoginPage(LoginPage check) {
        Activity a=check.owner.get();
        if(currentLogin!=check || a==null || a.isFinishing() || a.isDestroyed())return;
        int attempt=check.checks++;
        int flags=0;
        try {
            WebView web=findDescendantWebView(a.findViewById(android.R.id.content));
            if(web!=null) {
                WebSettings settings=web.getSettings();
                flags=1;
                if(settings.getCacheMode()==WebSettings.LOAD_CACHE_ONLY) {
                    flags|=2;
                    settings.setCacheMode(WebSettings.LOAD_DEFAULT);
                }
                if(settings.getBlockNetworkLoads()) {
                    flags|=4;
                    settings.setBlockNetworkLoads(false);
                }
                if(!settings.getBlockNetworkLoads() && settings.getCacheMode()!=WebSettings.LOAD_CACHE_ONLY) flags|=8;
            }
        } catch (RuntimeException | LinkageError unavailable) { flags|=16; }
        if(attempt==0 || attempt==3 || (flags & 22)!=0)
            com.lody.virtual.helper.compat.GoogleAuthDiagnostics.record(
                com.lody.virtual.helper.compat.GoogleAuthDiagnostics.Event.LOGIN_WEB_COMPONENT, flags, attempt>0);
        if(com.lody.virtual.helper.compat.MicrogAuthUiPolicy.recheckLoginPage(attempt,flags)) {
            long delay=attempt==0 ? 250 : attempt==1 ? 950 : 2500;
            check.main.postDelayed(()->checkLoginPage(check),delay);
        } else if (attempt==3 && (flags & 8)==0 && a.hasWindowFocus()) {
            try {
                android.widget.Toast.makeText(a, (flags & 1)==0 ? "Google 登录页还未就绪，可返回重试" :
                        "Google 网页组件不可用，请检查系统 WebView 后重试", android.widget.Toast.LENGTH_LONG).show();
            } catch (RuntimeException ignored) { }
        }
    }

    /**
     * 从 Activity 内容树中递归查找 microG 创建的登录 WebView。
     *
     * @param view 当前检查的视图节点
     * @return 找到的首个 WebView；视图树中不存在时返回 {@code null}
     */
    private WebView findDescendantWebView(View view) {
        if (view instanceof WebView) {
            return (WebView) view;
        }
        if (!(view instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++) {
            WebView childWebView = findDescendantWebView(group.getChildAt(index));
            if (childWebView != null) {
                return childWebView;
            }
        }
        return null;
    }

    /**
     * 为 Android 16 ColorOS 上无法从虚拟进程创建的 Oplus ActivityManager 服务安装无操作实现。
     *
     * <p>ColorOS 的 {@code isAppInDarkModeDataEntity()} 没有检查服务是否为空。VirtualApp 的
     * ActivityManager 代理不实现厂商扩展事务，因此其私有 Singleton 会返回空值。这里复用厂商
     * AIDL 随框架提供的 Default 实现，使只读的窗口外观查询返回安全默认值。除 Limbus
     * 目标进程外，Google 登录的 PendingIntent 桥接 Activity 运行在容器引擎进程，后者没有
     * 当前虚拟包身份；因此也必须按 Activity 类型识别该桥接场景，否则创建登录窗口时仍会
     * 在 {@code PhoneWindow.installDecor()} 中崩溃。桥接页随后启动的虚拟 GMS 身份选择页
     * 位于另一个槽位进程，也没有可用的厂商扩展服务，因此仅对两个明确的 Google 登录
     * Activity 应用相同兜底。</p>
     *
     * @param activity 即将进入 {@code onCreate()} 的 Activity，用于识别容器登录桥接页面
     */
    public static synchronized void installOplusActivityManagerFallbackIfNeeded(Activity activity) {
        String currentPackage = VClient.get().getCurrentPackage();
        String activityClassName = activity == null ? null : activity.getClass().getName();
        boolean isLimbusProcess = LIMBUS_PACKAGE.equals(currentPackage);
        boolean isPendingIntentBridge = activity != null
                && "com.lody.virtual.client.stub.ShadowPendingActivity"
                .equals(activityClassName);
        boolean isGoogleIdentityActivity = GMS_PACKAGE.equals(currentPackage)
                && (MICROG_ASSISTED_SIGN_IN_ACTIVITY.equals(activityClassName)
                || MICROG_AUTH_SIGN_IN_ACTIVITY.equals(activityClassName)
                || MICROG_LOGIN_ACTIVITY.equals(activityClassName));
        if (sOplusActivityManagerFallbackAttempted
                || Build.VERSION.SDK_INT < ANDROID_16_API_LEVEL
                || (!isLimbusProcess && !isPendingIntentBridge && !isGoogleIdentityActivity)) {
            return;
        }
        sOplusActivityManagerFallbackAttempted = true;

        try {
            Class<?> managerClass = Class.forName("android.app.OplusActivityManager");
            Field singletonField = managerClass.getDeclaredField("IOplusActivityManagerSingleton");
            singletonField.setAccessible(true);
            Object singleton = singletonField.get(null);
            if (singleton == null || mirror.android.util.Singleton.mInstance == null) {
                Log.w("LimbusVA", "ColorOS ActivityManager singleton is unavailable; skip fallback");
                return;
            }

            Object currentService = mirror.android.util.Singleton.mInstance.get(singleton);
            if (currentService != null) {
                // 真正的厂商服务可用时保持原状，避免覆盖正常 binder 能力。
                return;
            }

            Class<?> defaultClass = Class.forName("android.app.IOplusActivityManager$Default");
            Object fallbackService = defaultClass.getDeclaredConstructor().newInstance();
            mirror.android.util.Singleton.mInstance.set(singleton, fallbackService);
            Log.i("LimbusVA", "Installed Android 16 ColorOS ActivityManager fallback");
        } catch (Throwable error) {
            // 不依赖容易被虚拟系统属性干扰的 ROM 标识；非 ColorOS 没有厂商类，会安全进入这里。
            Log.w("LimbusVA", "Unable to install ColorOS ActivityManager fallback", error);
        }
    }

    private ActivityInfo applyStubActivityRecord(Activity activity) {
        StubActivityRecord record = pendingStubRecords.remove(activity);
        if (record == null || record.intent == null || record.info == null) {
            return null;
        }
        try {
            activity.setIntent(record.intent);
            mirror.android.app.Activity.mActivityInfo.set(activity, record.info);
        } catch (Throwable error) {
            Log.e("LimbusVA", "AppInstrumentation failed to apply target activity info name="
                    + record.info.name, error);
        }
        return record.info;
    }

    private void restoreVirtualCallingIdentity(Activity activity, ActivityInfo info) {
        if (info == null || info.packageName == null || info.name == null) {
            return;
        }
        ComponentName callingActivity = null;
        String callingPackage = null;
        if (GMS_PACKAGE.equals(info.packageName)
                && MICROG_AUTH_SIGN_IN_ACTIVITY.equals(info.name)) {
            callingPackage = GMS_PACKAGE;
            callingActivity = new ComponentName(
                    GMS_PACKAGE,
                    MICROG_ASSISTED_SIGN_IN_ACTIVITY);
        }
        Intent intent = activity.getIntent();
        if (intent != null && intent.getBooleanExtra(MicrogAuthUiPolicy.BRIDGED_LOGIN, false)
                && MicrogAuthUiPolicy.isGameIdentityBridge(GMS_PACKAGE, info.packageName,
                info.name, intent.getAction(), intent.getStringExtra("client_package_name"))) {
            callingPackage = LIMBUS_PACKAGE;
            callingActivity = new ComponentName(LIMBUS_PACKAGE, "androidx.credentials.playservices.HiddenActivity");
        }
        if (callingPackage == null || callingActivity == null) {
            return;
        }
        MicrogActivityIdentity.remember(mirror.android.app.Activity.mToken.get(activity), callingActivity);
        if (Build.VERSION.SDK_INT >= 31) installActivityClientProxyIfNeeded();
        try {
            if (mirror.android.app.Activity.mCallingPackage != null) {
                mirror.android.app.Activity.mCallingPackage.set(activity, callingPackage);
            }
            if (mirror.android.app.Activity.mCallingActivity != null) {
                mirror.android.app.Activity.mCallingActivity.set(activity, callingActivity);
            }
        } catch (Throwable error) {
            Log.w("LimbusVA", "Unable to restore virtual calling identity activity="
                    + info.packageName + "/" + info.name, error);
        }
    }

    private static synchronized void installActivityClientProxyIfNeeded() {
        try {
            Class<?> activityClientClass = Class.forName("android.app.ActivityClient");
            Class<?> controllerInterface = Class.forName("android.app.IActivityClientController");
            Method getController = activityClientClass.getDeclaredMethod("getActivityClientController");
            getController.setAccessible(true);
            Object base = getController.invoke(null);
            if (base == null || base == sActivityClientControllerProxy) {
                return;
            }
            InvocationHandler handler = (proxy, method, args) -> {
                String name = method.getName();
                com.lody.virtual.helper.compat.LimbusGameOrientation.rewriteRequest(name, args);
                if ("finishActivity".equals(name) && args != null && args.length == 4
                        && args[0] instanceof IBinder && args[3] instanceof Integer) {
                    args[3] = MicrogActivityIdentity.finishTaskMode((IBinder) args[0], (Integer) args[3]);
                }
                ComponentName caller = args != null && args.length > 0 && args[0] instanceof IBinder
                        ? MicrogActivityIdentity.caller((IBinder) args[0]) : null;
                if (caller != null) {
                    if ("getCallingPackage".equals(name)) {
                        return caller.getPackageName();
                    }
                    if ("getCallingActivity".equals(name)) {
                        return caller;
                    }
                }
                try {
                    return method.invoke(base, args);
                } catch (java.lang.reflect.InvocationTargetException error) {
                    // Keep Binder's original checked/runtime exception contract. A reflection
                    // wrapper otherwise becomes UndeclaredThrowableException at the Proxy boundary.
                    throw error.getTargetException();
                }
            };
            Object proxy = Proxy.newProxyInstance(
                    controllerInterface.getClassLoader(),
                    new Class<?>[]{controllerInterface},
                    handler);
            Method setController = activityClientClass.getDeclaredMethod(
                    "setActivityClientController",
                    controllerInterface);
            setController.setAccessible(true);
            setController.invoke(null, proxy);
            sActivityClientControllerProxy = proxy;
            Log.i("LimbusVA", "Installed token-scoped ActivityClient proxy");
        } catch (Throwable error) {
            Log.w("LimbusVA", "Unable to install ActivityClient proxy", error);
        }
    }

    private ActivityInfo getVirtualTargetActivityInfo(Activity activity) {
        ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
        if (info == null || info.packageName == null) {
            return null;
        }
        if (VirtualCore.get().getHostPkg().equals(info.packageName)) {
            return null;
        }
        if (VirtualCore.get().getInstalledAppInfo(info.packageName, 0) == null) {
            return null;
        }
        return info;
    }

    private void restoreTargetActivityContext(Activity activity, ActivityInfo targetInfo) {
        if (targetInfo == null || targetInfo.packageName == null || targetInfo.packageName.length() == 0) {
            return;
        }
        Context context = activity.getBaseContext();
        int deep = 0;
        while (context instanceof ContextWrapper) {
            context = ((ContextWrapper) context).getBaseContext();
            deep++;
            if (deep >= 10) {
                return;
            }
        }
        try {
            Object loadedApk = VClient.get().getCurrentLoadedApk();
            Resources resources = getTargetActivityResources(activity, targetInfo);
            ClassLoader targetClassLoader = loadedApk == null ? null : LoadedApk.getClassLoader.call(loadedApk);
            if (loadedApk != null && mirror.android.app.ContextImpl.mPackageInfo != null) {
                mirror.android.app.ContextImpl.mPackageInfo.set(context, loadedApk);
            }
            if (targetClassLoader != null && mirror.android.app.ContextImpl.mClassLoader != null) {
                mirror.android.app.ContextImpl.mClassLoader.set(context, targetClassLoader);
            }
            if (resources != null && mirror.android.app.ContextImpl.mResources != null) {
                mirror.android.app.ContextImpl.mResources.set(context, resources);
            }
            if (resources != null && mirror.android.view.ContextThemeWrapper.mResources != null) {
                mirror.android.view.ContextThemeWrapper.mResources.set(activity, resources);
            }
            if (mirror.android.view.ContextThemeWrapper.mInflater != null) {
                LayoutInflater inflater = mirror.android.view.ContextThemeWrapper.mInflater.get(activity);
                if (inflater != null) {
                    // FragmentActivity installs its Factory2 during attachBaseContext. Clearing
                    // the inflater here discards that factory and breaks FragmentContainerView.
                    // Clone against the restored context while retaining the target's factories.
                    mirror.android.view.ContextThemeWrapper.mInflater.set(activity,
                            inflater.cloneInContext(activity));
                }
            }
            if (resources != null && mirror.android.view.ContextThemeWrapper.mTheme != null) {
                mirror.android.view.ContextThemeWrapper.mTheme.set(activity, null);
            }
            if (resources != null && mirror.android.view.ContextThemeWrapper.mThemeResource != null) {
                mirror.android.view.ContextThemeWrapper.mThemeResource.set(activity, 0);
            }
            if (mirror.android.app.ContextImpl.mBasePackageName != null) {
                mirror.android.app.ContextImpl.mBasePackageName.set(context, targetInfo.packageName);
            }
            VClient.get().applyLimbusVisibleContextDirs(context, targetInfo.packageName);
        } catch (Throwable error) {
            Log.e("LimbusVA", "AppInstrumentation failed to restore activity context packageName="
                    + targetInfo.packageName, error);
        }
    }

    private Resources getTargetActivityResources(Activity activity, ActivityInfo targetInfo)
            throws PackageManager.NameNotFoundException {
        return activity.getPackageManager().getResourcesForApplication(targetInfo.applicationInfo);
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        applyLimbusThreadContextClassLoader(mirror.android.app.Activity.mActivityInfo.get(activity), "callActivityOnResume");
        com.lody.virtual.helper.compat.GoogleAuthDiagnostics.activity(activity, "RESUME");
        com.lody.virtual.helper.compat.LimbusAppleAuthBridge.beforeResume(activity);
        super.callActivityOnResume(activity);
        prepareMicrogLoginWebView(activity);
        com.lody.virtual.helper.compat.LimbusAppleAuthBridge.resumed(activity);
        com.lody.virtual.client.automation.LimbusGameResolution.resumed(activity);
        // Do not depend only on callbacks registered on the original guest
        // Application: Instrumentation also covers a replaced Application.
        // resumed() is idempotent when that callback already attached.
        if ("com.ProjectMoon.LimbusCompany".equals(VClient.get().getCurrentPackage())) {
            try {
                NativeEngine.refreshLimbusAutomation();
                if (NativeEngine.isLimbusAutomationEnabled())
                    com.lody.virtual.client.automation.LimbusAutomationGuest.resumed(activity);
            } catch (RuntimeException error) {
                Log.w("LimbusAutomation", "observer=resume_failed type=" + error.getClass().getSimpleName());
            }
        }
        // A newly launched child Activity can replace ActivityClient's known controller.
        if (com.lody.virtual.helper.compat.LimbusGameOrientation.prepare(activity)
                && Build.VERSION.SDK_INT >= 31) {
            installActivityClientProxyIfNeeded();
        }
        com.lody.virtual.helper.compat.LimbusGameOrientation.apply(activity);
        Intent intent = activity.getIntent();
        if (intent != null) {
            Bundle bundle = intent.getBundleExtra("_VA_|_sender_");
            if (bundle != null) {
                IBinder callbackToken = BundleCompat.getBinder(bundle, "_VA_|_ui_callback_");
                IUiCallback callback = IUiCallback.Stub.asInterface(callbackToken);
                if (callback != null) {
                    try {
                        callback.onAppOpened(VClient.get().getCurrentPackage(), VUserHandle.myUserId());
                    } catch (RemoteException e) {
                        e.printStackTrace();
                    }
                }
                intent.removeExtra("_VA_|_sender_");
            }
        }
    }

    private boolean isOrientationLandscape(int requestedOrientation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            return (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                    || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                    || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                    || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
        } else {
            return (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                    || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                    || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE);
        }
    }


    @Override
    public void callActivityOnDestroy(Activity activity) {
        retireLoginPage(activity);
        if (com.lody.virtual.helper.compat.LimbusAppleAuthBridge.destroyed(activity)) {
            // Modern ActivityClient can finish a guest without calling the legacy
            // activityDestroyed proxy. Drop just the finished singleTask owner.
            // The server also accepts a later duplicate destruction notification.
            int outcome = -1;
            try {
                IBinder token = mirror.android.app.Activity.mToken.get(activity);
                if (token != null) outcome = VActivityManager.get().onActivityDestroy(token) ? 1 : 0;
            } catch (RuntimeException unavailable) {
                // A disconnected server must not interrupt Android's onDestroy.
            }
            ContainerRuntimeEvent.APPLE_OWNER_RETIRED.record(outcome);
        }
        try {
            com.lody.virtual.client.automation.LimbusGameResolution.destroyed(activity);
            if (NativeEngine.isLimbusAutomationEnabled())
                com.lody.virtual.client.automation.LimbusAutomationGuest.destroyed(activity);
            com.lody.virtual.helper.compat.GoogleAuthDiagnostics.activity(activity,
                    activity.isChangingConfigurations() ? "RECREATE" : "FINISH");
            super.callActivityOnDestroy(activity);
        } finally {
            MicrogActivityIdentity.forget(mirror.android.app.Activity.mToken.get(activity));
            com.lody.virtual.helper.compat.LimbusGameOrientation.forget(mirror.android.app.Activity.mToken.get(activity));
        }
    }

    @Override
    public void callActivityOnPause(Activity activity) {
        retireLoginPage(activity);
        com.lody.virtual.helper.compat.LimbusAppleAuthBridge.paused(activity);
        super.callActivityOnPause(activity);
        com.lody.virtual.client.automation.LimbusEmbedded.paused(activity);
        if (NativeEngine.isLimbusAutomationEnabled())
            com.lody.virtual.client.automation.LimbusAutomationGuest.paused(activity);
    }

    @Override
    public void callActivityOnStop(Activity activity) {
        if (NativeEngine.isLimbusAutomationEnabled())
            com.lody.virtual.client.automation.LimbusAutomationGuest.stopped(activity);
        super.callActivityOnStop(activity);
        com.lody.virtual.client.automation.LimbusEmbedded.stopped(activity);
    }

    @Override
    public void callActivityOnUserLeaving(Activity activity) {
        if (NativeEngine.isLimbusAutomationEnabled())
            com.lody.virtual.client.automation.LimbusAutomationGuest.leaving(activity);
        super.callActivityOnUserLeaving(activity);
    }


    @Override
    public void callApplicationOnCreate(Application app) {
        checkActivityCallback();
        super.callApplicationOnCreate(app);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, Activity activity, Intent intent, int i, Bundle bundle) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, activity, intent, i, bundle);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, String str, Intent intent, int i, Bundle bundle) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, str, intent, i, bundle);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, Fragment fragment, Intent intent, int i) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, fragment, intent, i);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, Activity activity, Intent intent, int i) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, activity, intent, i);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, Fragment fragment, Intent intent, int i, Bundle bundle) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, fragment, intent, i, bundle);
    }

    @Override
    public ActivityResult execStartActivity(Context context, IBinder iBinder, IBinder iBinder2, Activity activity, Intent intent, int i, Bundle bundle, UserHandle userHandle) throws Throwable {
        return super.execStartActivity(context, iBinder, iBinder2, activity, intent, i, bundle, userHandle);
    }
	
	public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        Log.i("LimbusVA", "AppInstrumentation newActivity className=" + className
                + " intent=" + com.lody.virtual.helper.compat.LimbusAppleAuthBridge.forLog(intent)
                + " isStub=" + StubManifest.isStubActivity(className)
                + " appRunning=" + VClient.get().isAppRunning());
        if (intent != null && StubManifest.isStubActivity(className)) {
            StubActivityRecord record = new StubActivityRecord(intent);
            Log.i("LimbusVA", "AppInstrumentation stub record targetIntent=" + com.lody.virtual.helper.compat.LimbusAppleAuthBridge.forLog(record.intent)
                    + " info=" + record.info
                    + " userId=" + record.userId
                    + " token=" + record.virtualToken);
            if (record.intent != null && record.info != null) {
                // Android 16/ColorOS 可能在 ContentProvider 预热进程被回收后，直接用同名新进程
                // 承接已经排队的 Activity 事务。此时 Stub 记录仍然有效，但 VClient 配置已随旧
                // 进程丢失，必须先用记录中的准确虚拟用户重新向服务端登记当前进程。
                recoverClientConfigIfNeeded(record.info, record.userId);
                if (!VClient.get().isAppRunning()) {
                    Log.i("LimbusVA", "AppInstrumentation bind application before target activity package="
                            + record.info.packageName + " process=" + record.info.processName);
                    VClient.get().bindApplication(record.info.packageName, record.info.processName);
                }
                ClassLoader appClassLoader = getTargetActivityClassLoader(record.info.applicationInfo);
                record.intent.setExtrasClassLoader(appClassLoader);
                Activity failure = providerFailure(record.intent);
                if (failure != null) return failure;
                try {
                    appClassLoader.loadClass(record.info.name);
                } catch (ClassNotFoundException error) {
                    intent.putExtra("_VA_|_target_class_missing_", true);
                    Log.e("LimbusVA", "AppInstrumentation target activity class missing; keep stub for diagnostic className="
                            + record.info.name, error);
                    return super.newActivity(cl, className, intent);
                }
                setThreadContextClassLoader(appClassLoader, "newActivity");
                Activity activity = super.newActivity(appClassLoader, record.info.name, record.intent);
                pendingStubRecords.put(activity, record);
                return activity;
            }
        }
        Activity failure = providerFailure(intent);
        if (failure != null) return failure;
        try {
            return super.newActivity(cl, className, intent);
        } catch (ClassNotFoundException e) {
            return root.newActivity(cl, className, intent);
        }
    }

    // Only an explicit host launch carries this one-shot return channel. An unrelated
    // service, sign-in window or already running battle cannot request a restart.
    private static Activity providerFailure(Intent intent) {
        if (!VClient.get().hasIncompleteGameProvider() || intent == null || intent.getComponent() == null
                || !LIMBUS_PACKAGE.equals(intent.getComponent().getPackageName())
                || !LIMBUS_PACKAGE.equals(VClient.get().getCurrentPackage())) return null;
        Bundle sender = intent.getBundleExtra("_VA_|_sender_");
        if (sender == null) return null;
        IUiCallback result = IUiCallback.Stub.asInterface(BundleCompat.getBinder(sender, "_VA_|_ui_callback_"));
        if (result == null) return null;
        intent.removeExtra("_VA_|_sender_");
        return new IncompleteProviderActivity(result);
    }

    private static final class IncompleteProviderActivity extends Activity {
        private final IUiCallback reply;

        IncompleteProviderActivity(IUiCallback reply) {
            this.reply = reply;
        }

        @Override protected void onCreate(Bundle state) {
            super.onCreate(null);
            finish();
            try {
                reply.onGameProviderClassMissing(LIMBUS_PACKAGE, VUserHandle.myUserId());
            } catch (RemoteException error) {
                Log.w("LimbusVA", "Host closed during game initialization");
            }
        }
    }

    /**
     * 在目标 Activity 实例化前恢复当前 Stub 进程的虚拟客户端配置。
     *
     * <p>服务端最初会通过 ShadowContentProvider 初始化进程，但部分 Android 16 厂商系统
     * 会在 Activity 已入队后回收该预热进程，并以相同进程名启动一个全新的 Activity
     * 进程。新进程没有旧进程内存中的 {@link ClientConfig}，因此这里使用 Stub 记录携带的
     * 虚拟用户 ID 重新登记，避免把正常的系统重启误判为 “Unrecorded process”。</p>
     *
     * @param activityInfo 即将实例化的虚拟目标 Activity 信息
     * @param userId Stub 启动记录中的虚拟用户 ID
     */
    private void recoverClientConfigIfNeeded(ActivityInfo activityInfo, int userId) {
        VClient client = VClient.get();
        if (client.getClientConfig() != null) {
            return;
        }

        String processName = activityInfo.processName != null
                ? activityInfo.processName
                : activityInfo.packageName;
        Log.w("LimbusVA", "Recovering missing client config before activity creation package="
                + activityInfo.packageName + " process=" + processName + " userId=" + userId);

        ClientConfig recovered = VActivityManager.get().initProcess(
                activityInfo.packageName,
                processName,
                userId,
                VActivityManager.PROCESS_TYPE_ACTIVITY
        );

        // 正常情况下 Provider 调用已在当前进程写入配置；此赋值只兜底处理厂商系统
        // 将 Provider 调用转交到其他线程或返回值先于本地状态可见的异常时序。
        if (client.getClientConfig() == null && recovered != null) {
            client.initProcess(recovered);
        }
        if (client.getClientConfig() == null) {
            throw new RuntimeException("Unable to recover virtual process: " + processName);
        }
    }

    private ClassLoader getTargetActivityClassLoader(android.content.pm.ApplicationInfo appInfo) {
        ClassLoader classLoader = null;
        if (VClient.get().isAppRunning()) {
            try {
                classLoader = VClient.get().getClassLoader();
            } catch (Throwable error) {
                Log.w("LimbusVA", "AppInstrumentation unable to use bound LoadedApk classloader", error);
            }
        }
        if (classLoader == null) {
            classLoader = VClient.get().getClassLoader(appInfo);
        }
        return classLoader;
    }

    private void applyLimbusThreadContextClassLoader(ActivityInfo activityInfo, String reason) {
        if (activityInfo == null || activityInfo.applicationInfo == null
                || !"com.ProjectMoon.LimbusCompany".equals(activityInfo.packageName)) {
            return;
        }
        ClassLoader classLoader = getTargetActivityClassLoader(activityInfo.applicationInfo);
        setThreadContextClassLoader(classLoader, reason);
    }

    private void setThreadContextClassLoader(ClassLoader classLoader, String reason) {
        if (classLoader == null) {
            return;
        }
        try {
            Thread thread = Thread.currentThread();
            ClassLoader oldLoader = thread.getContextClassLoader();
            if (oldLoader != classLoader) {
                thread.setContextClassLoader(classLoader);
            }
        } catch (Throwable error) {
            Log.w("LimbusVA", "Failed to set Limbus activity thread context classloader reason=" + reason, error);
        }
    }
}
