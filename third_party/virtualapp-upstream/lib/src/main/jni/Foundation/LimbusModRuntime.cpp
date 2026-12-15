#include "LimbusModRuntime.h"
#include "LimbusCodeIntegrityCompat.h"
#include "LimbusResourceBridge.h"
#include "LimbusManagedState.h"
#include <android/log.h>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include <algorithm>
#include <dlfcn.h>
#include <fcntl.h>
#include "IoErrno.h"

namespace limbus_mods {
namespace {
std::atomic<bool> enabled{false};
std::atomic<bool> appearance_reads{false};
bool initialized=false;
std::mutex mutex;
jmethodID bridge=nullptr;
limbus_managed::GcApi gc;
int32_t (*string_length)(void *)=nullptr;
const uint16_t *(*string_chars)(void *)=nullptr;
void *(*string_new)(const uint16_t *,int32_t)=nullptr;
using Load = void *(*)(void *,uint32_t,uint64_t);
Load original_sync=nullptr, original_async=nullptr;
// "out Bank" is an opaque by-reference value type; never inspect or change it.
using Bank = int32_t (*)(void *,void *,int32_t,void *,const void *);
Bank original_bank=nullptr;
std::atomic<unsigned> matches{0}, bank_results{0};

// A short Unity thunk is not a safe inline-hook site: its next function may be
// adjacent. Reject early returns and tail branches within the 20-byte patch.
bool qualified(void *pointer) {
#if defined(__aarch64__)
    Dl_info owner{};if(!pointer||reinterpret_cast<uintptr_t>(pointer)%4||reinterpret_cast<uintptr_t>(pointer)%4096>4076||!dladdr(pointer,&owner)||!owner.dli_fname)return false;
    const char *name=strrchr(owner.dli_fname,'/');name=name?name+1:owner.dli_fname;
    if(strcmp(name,"libunity.so")&&strcmp(name,"libil2cpp.so"))return false;
    uint32_t code[5];memcpy(code,pointer,sizeof(code));
    for(auto op:code)if((op&0xfc000000u)==0x14000000u || (op&0xfffffc1fu)==0xd65f0000u || (op&0xfffffc1fu)==0xd61f0000u)return false;
    return true;
#else
    return false;
#endif
}

limbus_managed::Ref replacement_path(void *input,const char *kind) {
    if(!input||!bridge||!string_length||!string_chars||!string_new||!gc.ready())return nullptr;
    auto retained=limbus_managed::retain(gc,input);if(!retained)return nullptr;
    const int n=string_length(input);if(n<=0||n>4096)return nullptr;
    LimbusResourceJniScope jni;if(!jni.valid())return nullptr;
    jstring path=jni.env->NewString(reinterpret_cast<const jchar *>(string_chars(input)),n);
    jstring type=jni.env->NewStringUTF(kind);if(!path||!type||jni.env->ExceptionCheck())return nullptr;
    jstring result=static_cast<jstring>(jni.env->CallStaticObjectMethod(nativeEngineClass,bridge,path,type));
    if(!result||jni.env->ExceptionCheck())return nullptr;
    const int length=jni.env->GetStringLength(result);if(length<=0||length>4096)return nullptr;
    const jchar *chars=jni.env->GetStringChars(result,nullptr);if(!chars)return nullptr;
    void *replacement=string_new(reinterpret_cast<const uint16_t *>(chars),length);
    jni.env->ReleaseStringChars(result,chars);
    auto kept=limbus_managed::retain(gc,replacement);
    if(kept && matches.fetch_add(1)<16)__android_log_print(ANDROID_LOG_INFO,"BybusMods","resource selected kind=%s",kind);
    return kept;
}
void *load_sync(void *path,uint32_t crc,uint64_t offset) {
    auto replacement=offset==0&&crc==0?replacement_path(path,"bundle"):nullptr;
    return original_sync(replacement?replacement->get():path,crc,offset);
}
void *load_async(void *path,uint32_t crc,uint64_t offset) {
    auto replacement=offset==0&&crc==0?replacement_path(path,"bundle"):nullptr;
    return original_async(replacement?replacement->get():path,crc,offset);
}
int32_t load_bank(void *system,void *path,int32_t flags,void *bank,const void *method) {
    auto replacement=replacement_path(path,"bank");
    const auto result=original_bank(system,replacement?replacement->get():path,flags,bank,method);
    if(replacement && bank_results.fetch_add(1)<16)
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","FMOD replacement load result=%d",result);
    return result;
}
}
void configure(bool resources,bool appearances) {
    appearance_reads.store(resources&&appearances,std::memory_order_release);
    enabled.store(resources,std::memory_order_release);
}
bool active() { return enabled.load(std::memory_order_acquire); }

namespace { thread_local unsigned stock_cache_read_depth=0; }
StockCacheReadScope::StockCacheReadScope() { ++stock_cache_read_depth; }
StockCacheReadScope::~StockCacheReadScope() { --stock_cache_read_depth; }

const char *cacheReadPath(const char *path, int flags, char *output, size_t capacity) {
    // Reuse the container's file-open layer for private cosmetic sidecars.
    // No metadata, validation policy, write path, or original bytes are modified.
    #if !defined(BYBUS_LOCAL_CACHE_OVERLAY)
    if (!appearance_reads.load(std::memory_order_acquire)) return path;
    #endif
    if (!enabled.load(std::memory_order_acquire) || stock_cache_read_depth || !path ||
        (flags & (O_ACCMODE | O_CREAT | O_TRUNC | O_APPEND | O_PATH)) != O_RDONLY) return path;
    static const char key[]="/files/UnityCache/Shared/";
    static const char leaf[]="/__data";
    const size_t n=strnlen(path,4096);
    if(n>=4096||n<sizeof(leaf)||memcmp(path+n-(sizeof(leaf)-1),leaf,sizeof(leaf))||
        !strstr(path,key)) return path;
    limbus_io::PreserveErrno preserve_errno;
    StockCacheReadScope original_source;
    LimbusResourceJniScope jni;
    if(!jni.valid()||!nativeEngineClass) return path;
    auto method=jni.env->GetStaticMethodID(nativeEngineClass,"resolveLimbusModResource",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    if(!method||jni.env->ExceptionCheck()) return path;
    auto src=jni.env->NewStringUTF(path);
    #if defined(BYBUS_LOCAL_CACHE_OVERLAY)
    auto kind=jni.env->NewStringUTF("cache-read");
    #else
    auto kind=jni.env->NewStringUTF("appearance-cache");
    #endif
    if(!src||!kind||jni.env->ExceptionCheck()) return path;
    auto replacement=static_cast<jstring>(jni.env->CallStaticObjectMethod(nativeEngineClass,method,src,kind));
    if(!replacement||jni.env->ExceptionCheck()) return path;
    auto size=jni.env->GetStringUTFLength(replacement);
    if(size<=0||static_cast<size_t>(size)>=capacity) return path;
    const char *bytes=jni.env->GetStringUTFChars(replacement,nullptr);
    if(!bytes||jni.env->ExceptionCheck()) return path;
    memcpy(output,bytes,size+1);
    jni.env->ReleaseStringUTFChars(replacement,bytes);
    return output;
}
#if defined(BYBUS_LOCAL_BATTLE_BUNDLE_TRACE)
namespace { std::atomic<unsigned> battleOpens{0}, battleSidecars{0}; }
void observeBattleOpen(const char *path, int flags, bool sidecar) {
    if (!path || (flags & (O_ACCMODE | O_CREAT | O_TRUNC | O_APPEND | O_PATH)) != O_RDONLY) return;
    static const char suffix[]="/files/UnityCache/Shared/8a58254572d83d9e21a8458bba0b166f/49a5821b6328ef1b0057ef20ffee1d26/__data";
    static const char raw[]="/p11009_assets_all_49a5821b6328ef1b0057ef20ffee1d26.bundle";
    const auto n=strnlen(path,4096);
    if(n>=4096) return;
    auto has=[&](const char *s,size_t k){return n>=k && !memcmp(path+n-k,s,k);};
    if (!has(suffix,sizeof(suffix)-1) && !has(raw,sizeof(raw)-1)) return;
    battleOpens.fetch_add(1,std::memory_order_relaxed);
    if (sidecar) battleSidecars.fetch_add(1,std::memory_order_relaxed);
}
unsigned observedBattleOpens() { return battleOpens.load(std::memory_order_relaxed); }
unsigned observedBattleSidecars() { return battleSidecars.load(std::memory_order_relaxed); }
#endif
void initialize(const limbus_runtime::Symbols &symbols) {
    std::lock_guard<std::mutex> guard(mutex);
    if(initialized||!enabled)return;
    initialized=true;
    auto icall=symbols.resolve<void *(*)(const char *)>("il2cpp_resolve_icall");
    if(!icall)return;
    string_length=symbols.resolve<decltype(string_length)>("il2cpp_string_length");
    string_chars=symbols.resolve<decltype(string_chars)>("il2cpp_string_chars");
    string_new=symbols.resolve<decltype(string_new)>("il2cpp_string_new_utf16");
    gc.retain=symbols.resolve<decltype(gc.retain)>("il2cpp_gchandle_new");
    gc.weak=symbols.resolve<decltype(gc.weak)>("il2cpp_gchandle_new_weakref");
    gc.target=symbols.resolve<decltype(gc.target)>("il2cpp_gchandle_get_target");
    gc.release=symbols.resolve<decltype(gc.release)>("il2cpp_gchandle_free");
    if(!gc.ready()||!string_length||!string_chars||!string_new)return;
    { LimbusResourceJniScope jni;if(!jni.valid())return;
      bridge=jni.env->GetStaticMethodID(nativeEngineClass,"resolveLimbusModResource","(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
      if(jni.env->ExceptionCheck()) {bridge=nullptr;return;} }
    void *sync=icall("UnityEngine.AssetBundle::LoadFromFile_Internal(System.String,System.UInt32,System.UInt64)");
    void *async=icall("UnityEngine.AssetBundle::LoadFromFileAsync_Internal(System.String,System.UInt32,System.UInt64)");
    if(qualified(sync))hook_limbus_owned_function(sync,reinterpret_cast<void *>(load_sync),reinterpret_cast<void **>(&original_sync));
    if(async!=sync&&qualified(async))hook_limbus_owned_function(async,reinterpret_cast<void *>(load_async),reinterpret_cast<void **>(&original_async));
    // FMOD for Unity encodes filenames in its managed System.loadBankFile wrapper.
    // The private P/Invoke entry takes byte[], not String. Replace a path only
    // at the public String-taking method and let the vendor wrapper marshal it.
    auto value_type=symbols.resolve<bool (*)(const void *)>("il2cpp_class_is_valuetype");
    auto domain=symbols.resolve<void *(*)()>("il2cpp_domain_get");
    auto assemblies=symbols.resolve<const void **(*)(const void *,size_t *)>("il2cpp_domain_get_assemblies");
    auto image=symbols.resolve<const void *(*)(const void *)>("il2cpp_assembly_get_image");
    auto klass=symbols.resolve<void *(*)(const void *,const char *,const char *)>("il2cpp_class_from_name");
    auto methods=symbols.resolve<const void *(*)(void *,void **)>("il2cpp_class_get_methods");
    auto name=symbols.resolve<const char *(*)(const void *)>("il2cpp_method_get_name");
    auto count=symbols.resolve<uint32_t (*)(const void *)>("il2cpp_method_get_param_count");
    auto param=symbols.resolve<const void *(*)(const void *,uint32_t)>("il2cpp_method_get_param");
    auto returns=symbols.resolve<const void *(*)(const void *)>("il2cpp_method_get_return_type");
    auto flags=symbols.resolve<uint32_t (*)(const void *,uint32_t *)>("il2cpp_method_get_flags");
    auto type=symbols.resolve<char *(*)(const void *)>("il2cpp_type_get_name");
    auto free_=symbols.resolve<void (*)(void *)>("il2cpp_free");
    unsigned bank_candidates=0;
    void *candidate=nullptr;
    if(domain&&assemblies&&image&&klass&&methods&&name&&count&&param&&returns&&flags&&type&&free_&&value_type) {
        size_t n=0;const void **all=assemblies(domain(),&n);
        if(all&&n<=512)for(size_t i=0;i<n;++i) {
            void *c=klass(image(all[i]),"FMOD.Studio","System");if(!c||!value_type(c))continue;
            void *iter=nullptr;std::vector<void *> selected;std::vector<uintptr_t> addresses;
            while(const void *m=methods(c,&iter)) {
                void *p=nullptr;memcpy(&p,m,sizeof(p));if(p)addresses.push_back(reinterpret_cast<uintptr_t>(p));
                const char *method_name=name(m);uint32_t impl=0;
                if(!method_name||strcmp(method_name,"loadBankFile")||count(m)!=3||(flags(m,&impl)&0x10u))continue;
                const char *expected[]={"System.String","FMOD.Studio.LOAD_BANK_FLAGS","FMOD.Studio.Bank&"};
                bool match=true;
                for(unsigned j=0;j<3;++j){char *s=type(param(m,j));match=match&&s&&!strcmp(s,expected[j]);if(s)free_(s);}
                char *r=type(returns(m));match=match&&r&&!strcmp(r,"FMOD.RESULT");if(r)free_(r);
                if(match)selected.push_back(p);
            }
            bank_candidates+=static_cast<unsigned>(selected.size());
            if(selected.size()==1) {
                void *p=selected.front();const auto address=reinterpret_cast<uintptr_t>(p);
                bool room=p!=nullptr;for(auto other:addresses)if(other>address&&other-address<20)room=false;
                if(room&&qualified(p))candidate=p;
            }
        }
    }
    if(bank_candidates==1&&candidate)
        hook_limbus_owned_function(candidate,reinterpret_cast<void *>(load_bank),reinterpret_cast<void **>(&original_bank));
    __android_log_print(ANDROID_LOG_INFO,"BybusMods","hooks bundle=%d/%d bank=%d bankCandidates=%u bankQualified=%d",
        original_sync!=nullptr,original_async!=nullptr,original_bank!=nullptr,bank_candidates,candidate!=nullptr);
}
}
