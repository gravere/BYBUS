
// VirtualApp Native Project
//
#include <Foundation/IORelocator.h>
#include <Foundation/ExecLaunchTrace.h>
#include <Foundation/StartupProcReader.h>
#include <Foundation/LimbusTranslationRuntime.h>
#include <Foundation/LimbusAutomationRuntime.h>
#include <Foundation/LimbusModRuntime.h>
#include <Foundation/Log.h>
#include <sys/ptrace.h>
#include <unistd.h>
#include <sys/wait.h>
#include "VAJni.h"
#include<sys/prctl.h>

#include <utils/controllerManagerNative.h>
#include <utils/zJNIEnv.h>
#include <utils/utils.h>
extern jbyteArray unpack_limbus_crunch(JNIEnv *,jbyteArray,jint,jint,jint,jboolean);
static jbyteArray jni_unpackLimbusCrunch(JNIEnv *env,jclass,jbyteArray data,jint width,jint height,jint levels,jboolean dxt5) {
    return unpack_limbus_crunch(env,data,width,height,levels,dxt5);
}

static void jni_nativeLaunchEngine(JNIEnv *env, jclass clazz, jobjectArray javaMethods,
                                   jstring packageName,
                                   jboolean isArt, jint apiLevel, jint cameraMethodType,
                                   jint audioRecordMethodType) {
    hookAndroidVM(env, javaMethods, packageName, isArt, apiLevel, cameraMethodType,
                  audioRecordMethodType);
}

static void jni_nativeHookLimbusProcessExit(JNIEnv *env, jclass clazz) {
    hookLimbusProcessExit(env);
}

static jlongArray jni_nativeReadExecLaunchTrace(JNIEnv *env, jclass) {
    int64_t values[container_exec::LaunchTrace::kEntries * container_exec::LaunchTrace::kFields]{};
    const int count = container_exec::launchTrace().snapshot(values, sizeof(values) / sizeof(values[0]));
    jlongArray result = env->NewLongArray(count);
    if (result && count) env->SetLongArrayRegion(result, 0, count, reinterpret_cast<const jlong *>(values));
    return result;
}

static jstring jni_nativeReadStartupProc(JNIEnv *env, jclass, jint pid, jint tid, jint kind) {
    std::string out;
    if (container_exec::readStartupProcFromKernel(pid, tid, kind, out))
        return env->NewStringUTF(out.c_str());
    return nullptr;
}

static void jni_nativeHookLimbusFindClass(JNIEnv *env, jclass clazz) {
    hookLimbusFindClass(env);
}

static void jni_nativeScanLimbusNativeSyscalls(JNIEnv *env, jclass clazz, jstring nativeLibraryDir) {
    ScopeUtfString dir(nativeLibraryDir);
    scanLimbusNativeSyscalls(dir.c_str());
}

static jint jni_nativeMaintainLimbusAppSealingPatches(JNIEnv *env, jclass clazz) {
    return maintainLimbusAppSealingPatches();
}

static void jni_nativeConfigureLimbusTranslationRuntime(JNIEnv *env, jclass clazz,
                                                        jstring activeIndexPointer, jboolean liveResources) {
    ScopeUtfString pointer(activeIndexPointer);
    configure_limbus_translation_runtime(pointer.c_str(), liveResources == JNI_TRUE);
}


static void jni_nativeConfigureLimbusAutomation(JNIEnv *, jclass, jboolean enabled) {
    limbus_automation::configure(enabled == JNI_TRUE);
}
static void jni_nativeConfigureLimbusMods(JNIEnv *, jclass, jboolean resources, jboolean appearances) {
    const bool requested=resources==JNI_TRUE;
    const bool had_resources=limbus_mods::active();
    limbus_mods::configure(requested, appearances==JNI_TRUE);
    if(requested || had_resources)limbus_automation::refresh_mod_resources();
}
static void jni_nativeRequestLimbusFrameLimit(JNIEnv *, jclass, jint limit) {
    limbus_automation::request_frame_limit(limit);
}
static void jni_nativeLimbusBackgroundAudio(JNIEnv *, jclass, jboolean muted) {
    limbus_automation::background_audio(muted == JNI_TRUE);
}
static jstring jni_nativeReadLimbusAutomation(JNIEnv *env, jclass, jint leaseMillis, jint targetId, jint endpointId) {
    limbus_automation::request_observation(leaseMillis, targetId, endpointId);
    const std::string state = limbus_automation::snapshot();
    return env->NewStringUTF(state.c_str());
}
static jlong jni_nativeLimbusAutomationLinkPoint(JNIEnv *, jclass, jlong capture, jint controller,
                                                jint round, jint action, jint rect, jlong frame) {
    return limbus_automation::link_point(capture,controller,round,action,rect,frame);
}
static jlong jni_nativeLimbusAutomationInputFrame(JNIEnv *, jclass, jint leaseMillis) {
    return limbus_automation::input_frame(leaseMillis);
}
static void jni_nativeLimbusBattleFeatures(JNIEnv *env, jclass, jint flags,jintArray selected) {
    std::vector<int32_t> rules;
    const auto n=selected?env->GetArrayLength(selected):0;
    if(n>0&&n<=48&&n%2==0){rules.resize(n);env->GetIntArrayRegion(selected,0,n,rules.data());}
    limbus_automation::battle_feature_flags(flags,rules);
}

static void
jni_nativeEnableIORedirect(JNIEnv *env, jclass, jstring soPath, jstring soPath64,
                           jstring nativePath, jint apiLevel,
                           jint preview_api_level) {
    ScopeUtfString so_path(soPath);
    ScopeUtfString so_path_64(soPath64);
    ScopeUtfString native_path(nativePath);
    IOUniformer::startUniformer(so_path.c_str(), so_path_64.c_str(), native_path.c_str(), apiLevel,
                                preview_api_level);
}

static void jni_nativeIOWhitelist(JNIEnv *env, jclass jclazz, jstring _path) {
    ScopeUtfString path(_path);
    IOUniformer::whitelist(path.c_str());
}

static void jni_nativeIOForbid(JNIEnv *env, jclass jclazz, jstring _path) {
    ScopeUtfString path(_path);
    IOUniformer::forbid(path.c_str());
}

static void jni_nativeIOReadOnly(JNIEnv *env, jclass jclazz, jstring _path) {
    ScopeUtfString path(_path);
    IOUniformer::readOnly(path.c_str());
}


static void jni_nativeIORedirect(JNIEnv *env, jclass jclazz, jstring origPath, jstring newPath) {
    ScopeUtfString orig_path(origPath);
    ScopeUtfString new_path(newPath);
    IOUniformer::relocate(orig_path.c_str(), new_path.c_str());

}

static jstring jni_nativeGetRedirectedPath(JNIEnv *env, jclass jclazz, jstring origPath) {
    ScopeUtfString orig_path(origPath);
    char buffer[PATH_MAX];
    const char *redirected_path = IOUniformer::query(orig_path.c_str(), buffer, sizeof(buffer));
    if (redirected_path != NULL) {
        return env->NewStringUTF(redirected_path);
    }
    return NULL;
}

static jstring jni_nativeReverseRedirectedPath(JNIEnv *env, jclass jclazz, jstring redirectedPath) {
    ScopeUtfString redirected_path(redirectedPath);
    char buffer[PATH_MAX];
    const char *orig_path = IOUniformer::reverse(redirected_path.c_str(), buffer, sizeof(buffer));
    return env->NewStringUTF(orig_path);
}

static void jni_bypassHiddenAPIEnforcementPolicy(JNIEnv *env, jclass jclazz, jint apiLevel, jint previewApiLevel) {
    bypassHiddenAPIEnforcementPolicy(apiLevel, previewApiLevel);
}

static jboolean jni_nativeCloseAllSocket(JNIEnv *env, jclass jclazz){
    return (jboolean)closeAllSockets();
}
static void jni_nativeChangeDecryptState(JNIEnv *env,jclass jclazz,jboolean state){
    changeDecryptState(state,0);
}
static jboolean jni_nativeGetDecryptState(JNIEnv *env,jclass jclazz){
    return getDecryptState();
}

static void jni_nativeAddEncryptPkgName(JNIEnv *env,jclass jclazz, jstring name) {
    ScopeUtfString packageName(name);
    addEncryptPkgName(packageName.c_str());
}

static void jni_nativeDelEncryptPkgName(JNIEnv *env,jclass jclazz, jstring name) {
    ScopeUtfString packageName(name);
    delEncryptPkgName(packageName.c_str());
}
static jboolean jni_nativeConfigEncryptPkgName(JNIEnv *env, jclass jclazz, jobjectArray pkgName) {
    jboolean  ret = 1;

    if (pkgName == nullptr) {
        return ret;
    }
    int count = env->GetArrayLength(pkgName);
    char const** namesUTF = (char const**)malloc(sizeof(char*) * count);
    for(int i = 0 ; i < count; i++) {
        namesUTF[i] = env->GetStringUTFChars((jstring)env->GetObjectArrayElement(pkgName, i), NULL);
    }

    ret = static_cast<jboolean>(configSafePkgName(namesUTF, count));

    for (int i = 0; i < count; i++) {
        env->ReleaseStringUTFChars((jstring) env->GetObjectArrayElement(pkgName, i), namesUTF[i]);
    }
    free(namesUTF);
    return ret;
}

static jboolean jni_nativeConfigNetStrategy(JNIEnv *env, jclass jclazz, jobjectArray netStrategy,jint type) {
    jboolean ret = 1;
    if(netStrategy == nullptr) {
        return ret;
    }
    int count = env->GetArrayLength(netStrategy);
    char const** strategyUTF = (char const**)malloc(sizeof(char*) * count);
    for(int i = 0; i < count; i++) {
        strategyUTF[i] = env->GetStringUTFChars((jstring)env->GetObjectArrayElement(netStrategy, i), NULL);
    }
    ret = static_cast<jboolean>(configNetStrategy(strategyUTF,type,count));
    for(int i = 0; i < count; i++) {
        env->ReleaseStringUTFChars((jstring) env->GetObjectArrayElement(netStrategy, i), strategyUTF[i]);
    }
    free(strategyUTF);
    return ret;
}

static void jni_nativeConfigNetworkState(JNIEnv *env, jclass jclazz, jboolean netonOroff) {
    configNetworkState(netonOroff);
}

static void jni_nativeConfigWhiteOrBlack(JNIEnv *env, jclass jclazz, jboolean isWhiteOrBlack) {
    configWhiteOrBlack(isWhiteOrBlack);
}

static void jni_nativeConfigDomainToIp(JNIEnv *env, jclass jclazz) {
    cofingDomainToIp();
}

jclass nativeEngineClass;
JavaVM *vm;

jclass vskmClass;
jclass vsckmsClass;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *_vm, void *) {
    vm = _vm;
    JNIEnv *env;
    _vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    nativeEngineClass = (jclass) env->NewGlobalRef(env->FindClass(JNI_CLASS_NAME));
    static JNINativeMethod methods[] = {
            {"nativeLaunchEngine",                     "([Ljava/lang/Object;Ljava/lang/String;ZIII)V",                (void *) jni_nativeLaunchEngine},
            {"nativeHookLimbusProcessExit",            "()V",                                                         (void *) jni_nativeHookLimbusProcessExit},
            {"nativeReadExecLaunchTrace",             "()[J",                                                       (void *) jni_nativeReadExecLaunchTrace},
            {"nativeReadStartupProc",                 "(III)Ljava/lang/String;",                                    (void *) jni_nativeReadStartupProc},
            {"nativeHookLimbusFindClass",              "()V",                                                         (void *) jni_nativeHookLimbusFindClass},
            {"nativeScanLimbusNativeSyscalls",         "(Ljava/lang/String;)V",                                       (void *) jni_nativeScanLimbusNativeSyscalls},
            {"nativeMaintainLimbusAppSealingPatches",  "()I",                                                        (void *) jni_nativeMaintainLimbusAppSealingPatches},
            {"nativeConfigureLimbusTranslationRuntime", "(Ljava/lang/String;Z)V",                                     (void *) jni_nativeConfigureLimbusTranslationRuntime},
            {"nativeConfigureLimbusMods", "(ZZ)V", (void *) jni_nativeConfigureLimbusMods},
            {"nativeRequestLimbusFrameLimit", "(I)V", (void *) jni_nativeRequestLimbusFrameLimit},
            {"unpackLimbusCrunch", "([BIIIZ)[B", (void *) jni_unpackLimbusCrunch},
            {"nativeConfigureLimbusAutomation", "(Z)V", (void *) jni_nativeConfigureLimbusAutomation},
            {"nativeLimbusBackgroundAudio", "(Z)V", (void *) jni_nativeLimbusBackgroundAudio},
            {"nativeReadLimbusAutomation", "(III)Ljava/lang/String;", (void *) jni_nativeReadLimbusAutomation},
            {"nativeLimbusAutomationInputFrame", "(I)J", (void *) jni_nativeLimbusAutomationInputFrame},
            {"nativeLimbusAutomationLinkPoint", "(JIIIIJ)J", (void *) jni_nativeLimbusAutomationLinkPoint},
            {"nativeLimbusBattleFeatures", "(I[I)V", (void *) jni_nativeLimbusBattleFeatures},
            {"nativeReverseRedirectedPath",            "(Ljava/lang/String;)Ljava/lang/String;",                      (void *) jni_nativeReverseRedirectedPath},
            {"nativeGetRedirectedPath",                "(Ljava/lang/String;)Ljava/lang/String;",                      (void *) jni_nativeGetRedirectedPath},
            {"nativeIORedirect",                       "(Ljava/lang/String;Ljava/lang/String;)V",                     (void *) jni_nativeIORedirect},
            {"nativeIOWhitelist",                      "(Ljava/lang/String;)V",                                       (void *) jni_nativeIOWhitelist},
            {"nativeIOForbid",                         "(Ljava/lang/String;)V",                                       (void *) jni_nativeIOForbid},
            {"nativeIOReadOnly",                       "(Ljava/lang/String;)V",                                       (void *) jni_nativeIOReadOnly},
            {"nativeEnableIORedirect",                 "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;II)V", (void *) jni_nativeEnableIORedirect},
            {"nativeBypassHiddenAPIEnforcementPolicy", "(II)V",                                                         (void *) jni_bypassHiddenAPIEnforcementPolicy},
            {"nativeGetDecryptState",                  "()Z",                                                         (void *) jni_nativeGetDecryptState},
            {"nativeChangeDecryptState",               "(Z)V",                                                        (void *) jni_nativeChangeDecryptState},
            {"nativeCloseAllSocket",                   "()Z",                                                         (void *) jni_nativeCloseAllSocket},
            {"nativeConfigEncryptPkgName",             "([Ljava/lang/String;)Z",                                      (void *)jni_nativeConfigEncryptPkgName},
            {"nativeAddEncryptPkgName",                "(Ljava/lang/String;)V",                                       (void *) jni_nativeAddEncryptPkgName},
            {"nativeDelEncryptPkgName",                "(Ljava/lang/String;)V",                                       (void *) jni_nativeDelEncryptPkgName},
            {"nativeConfigNetStrategy",                 "([Ljava/lang/String;I)Z",                                    (void *) jni_nativeConfigNetStrategy},
            {"nativeConfigNetworkState",                "(Z)V",                                                       (void *) jni_nativeConfigNetworkState},
            {"nativeConfigWhiteOrBlack",                "(Z)V",                                                       (void *) jni_nativeConfigWhiteOrBlack},
            {"nativeConfigDomainToIp",                  "()V",                                                         (void *) jni_nativeConfigDomainToIp},
    };

    if (env->RegisterNatives(nativeEngineClass, methods, sizeof(methods) / sizeof(methods[0])) < 0) {
        return JNI_ERR;
    }

    jclass VSKMClass = env->FindClass("com/xdja/zs/VSafekeyManager");
    vskmClass = (jclass) env->NewGlobalRef(VSKMClass);
    env->DeleteLocalRef(VSKMClass);

    jclass VSCKMSClass = env->FindClass("com/xdja/zs/VSafekeyCkmsManager");
    vsckmsClass = (jclass)env->NewGlobalRef(VSCKMSClass);
    env->DeleteLocalRef(VSCKMSClass);

    zJNIEnv::initial(vm);
    controllerManagerNative::initial();

    return JNI_VERSION_1_6;
}

JNIEnv *getEnv() {
    JNIEnv *env;
    vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    return env;
}

JNIEnv *ensureEnvCreated() {
    JNIEnv *env = getEnv();
    if (env == NULL) {
        vm->AttachCurrentThread(&env, NULL);
    }
    return env;
}

extern "C" __attribute__((constructor)) void _init(void) {
    IOUniformer::init_env_before_all();
}
