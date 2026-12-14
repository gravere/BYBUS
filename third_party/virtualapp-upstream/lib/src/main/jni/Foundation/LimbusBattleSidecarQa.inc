/* Opt-in local 11009 metadata-only coexistence check, run on the Unity render thread.
 * This never requests assets, modifies the catalog/cache, or unloads a bundle.
 * The Java bridge must return only a SHA-verified private-generation fixture path.
 */
namespace battle_sidecar_qa {
constexpr const char *stock_name="8a58254572d83d9e21a8458bba0b166f.bundle";
constexpr const char *fixture_name="bybus-70e1766740fbeb0be1aede14be513c8f.bundle";
const std::string_view fixture_leaf="/battle-11009-sidecar.bundle";
constexpr const char *keys[]={
    "assets/resources_moved/prefab/sd/personality/11009_sinclair_philipappearance.prefab",
    "assets/resources_moved/prefab/sd/personality/11009_sinclair_philip_awakenappearance.prefab",
    "assets/resources_moved/prefab/spineillustprefab/11009_gacksung.prefab"
};
using Ref=limbus_managed::Ref;
enum class State { idle, loading, terminal };
State state=State::idle;
Ref request, owned;
int64_t next_poll=0, deadline=0;
int32_t initial_stock=0;
const char *last_stage=nullptr;
std::string publication, token;
bool running=false;

void log_stage(const char *stage,int32_t stock=0,int32_t fixture=0) {
    if (last_stage&&strcmp(stage,last_stage)==0) return;
    last_stage=stage;
    if (!token.empty())
        hot_portrait::ask(token+"|"+stage+"|"+std::to_string(stock)+"|"+std::to_string(fixture),"battle-sidecar-report-v2");
    __android_log_print(ANDROID_LOG_INFO,"BybusBattleSidecar","stage=%s stock=%d fixture=%d",stage,stock,fixture);
}
void stop(const char *reason,int32_t stock=0,int32_t fixture=0) {
    state=State::terminal;
    request.reset();
    log_stage(reason,stock,fixture);
}
bool valid_path(const std::string &s) {
    return s.size()>fixture_leaf.size()&&s.size()<=1024&&s.front()=='/'&&
        s.compare(s.size()-fixture_leaf.size(),fixture_leaf.size(),fixture_leaf)==0&&
        s.find("//")==std::string::npos&&s.find("/../")==std::string::npos&&
        s.find("/./")==std::string::npos&&s.find('\\')==std::string::npos&&
        std::none_of(s.begin(),s.end(),[](unsigned char c){return c<0x20||c==0x7f;});
}
bool read_ascii(void *s,std::string &out,bool fold=false) {
    if(!s||!api.string_length||!api.string_chars) return false;
    auto ref=limbus_managed::retain(api.gc,s);
    if(!ref)return false;
    const int n=api.string_length(ref->get());
    if(n<0||n>1024)return false;
    const auto *chars=api.string_chars(ref->get());
    if(!chars&&n)return false;
    out.clear();
    out.reserve(n);
    for(int i=0;i<n;++i) {
        const auto c=chars[i];
        if(c<0x20||c>0x7e)return false;
        out.push_back(static_cast<char>(fold&&c>='A'&&c<='Z'?c+('a'-'A'):c));
    }
    return true;
}
bool count(void *array,int32_t &n,int32_t max) {
    return array&&api.value(array_length,array,n)&&n>=0&&n<=max;
}
struct Snapshot {bool valid=false;int32_t stock=0,fixture=0;};

Snapshot snapshot(void *klass) {
    auto m=api.method(klass,"GetAllLoadedAssetBundles_Native","","UnityEngine.AssetBundle[]",true);
    if(!m)m=api.method(klass,"GetAllLoadedAssetBundles_Internal","","UnityEngine.AssetBundle[]",true);
    Ref bundles;
    if(m)bundles=limbus_managed::retain(api.gc,api.call(m));
    if(!bundles) {
        auto finder=api.method(api.klass("UnityEngine.Resources"),"FindObjectsOfTypeAll","System.Type","UnityEngine.Object[]",true);
        auto type=limbus_managed::retain(api.gc,api.type_object(api.class_type(klass)));
        if(!finder||!type)return {};
        void *args[]={type->get()};
        bundles=limbus_managed::retain(api.gc,api.call(finder,nullptr,args));
    }
    Snapshot out;
    int32_t n=0;
    if(!bundles||!count(bundles->get(),n,2048))return {};
    for(int32_t i=0;i<n;++i) {
        auto x=limbus_managed::retain(api.gc,element(bundles->get(),i));
        if(!x)return {};
        // Unity may have unrelated non-ASCII names; use exact UTF-16 comparison
        // rather than letting unrelated names invalidate this narrow count.
        auto name=limbus_managed::retain(api.gc,api.call(get_name,x->get()));
        if(!name)return {};
        auto eq=[&](const char *expected) {
            auto n=api.string_length(name->get());
            if(n<0||static_cast<size_t>(n)!=strlen(expected))return false;
            const auto *chars=api.string_chars(name->get());
            if(!chars)return false;
            for(int j=0;j<n;++j)if(chars[j]!=static_cast<unsigned char>(expected[j]))return false;
            return true;
        };
        int32_t *id=eq(stock_name)?&out.stock:eq(fixture_name)?&out.fixture:nullptr;
        if(id&&(*id||!api.value(instance_id,x->get(),*id)||!*id))return {};
    }
    out.valid=true;
    return out;
}
bool metadata(void *array) {
    auto values=limbus_managed::retain(api.gc,array);
    int32_t n=0;
    if(!values||!count(values->get(),n,4096))return false;
    unsigned mask=0;
    std::string key;
    for(int32_t i=0;i<n;++i) {
        auto raw=element(values->get(),i);
        if(!raw)return false;
        if(!read_ascii(raw,key,true))continue;
        for(unsigned j=0;j<3;++j)if(key==keys[j])mask|=1u<<j;
    }
    return mask==7;
}
bool outside_battle() {
    auto c=api.klass("BattleUI.Operation.NewOperationController");
    auto active_controllers=c?limbus_managed::retain(api.gc,query_objects(c,false)):nullptr;
    int32_t n=0;
    return active_controllers&&count(active_controllers->get(),n,64)&&n==0;
}

void finishLoad(void *bundle) {
    int32_t own_id=0;
    std::string own_name;
    if(!api.value(instance_id,owned->get(),own_id)||!own_id||
       !read_ascii(api.call(get_name,owned->get()),own_name)||own_name!=fixture_name)
        return stop("result-identity-unproven",initial_stock,own_id);
    auto seen=snapshot(bundle);
    if(!outside_battle()||!seen.valid||seen.stock!=initial_stock||seen.fixture!=own_id||seen.stock==own_id)
        return stop("same-frame-coexistence-unproven",seen.stock,seen.fixture);
    auto names=api.method(bundle,"GetAllAssetNames","","System.String[]");
    if(names) {
        if(!metadata(api.call(names,owned->get())))return stop("coexistence-only-canonical-keys-unproven",seen.stock,own_id);
        return stop("coexistence-and-canonical-keys",seen.stock,own_id);
    }
    // Exact direct binding only. Do not call any *_Injected ABI or load a prefab.
    Dl_info owner{};
    auto entry=api.resolve_battle_qa_icall?api.resolve_battle_qa_icall("UnityEngine.AssetBundle::GetAllAssetNames()"):nullptr;
    if(entry && dladdr(entry,&owner) && owner.dli_fname) {
        const auto *base=strrchr(owner.dli_fname,'/');
        base=base?base+1:owner.dli_fname;
        if (!strcmp(base,"libunity.so")||!strcmp(base,"libil2cpp.so")) {
            using GetNames=void *(*)(void *);
            if(!metadata(reinterpret_cast<GetNames>(entry)(owned->get())))
                return stop("coexistence-only-canonical-keys-unproven",seen.stock,own_id);
            return stop("coexistence-and-canonical-keys",seen.stock,own_id);
        }
    }
    auto contains=api.method(bundle,"Contains","System.String","System.Boolean");
    if(!contains)return stop("coexistence-only-names-api-unavailable",seen.stock,own_id);
    for(const auto *key:keys) {
        auto text=limbus_managed::retain(api.gc,api.string_new(key));
        void *args[]={text?text->get():nullptr};
        bool present=false;
        if(!text || !api.value(contains,owned->get(),present,args) || !present)
            return stop("coexistence-only-canonical-keys-unproven",seen.stock,own_id);
    }
    stop("coexistence-and-canonical-keys",seen.stock,own_id);
}

struct LoadMethod {
    Method method;
    bool async, fileOnly;
    LoadMethod(Method m=nullptr,bool a=false,bool f=false):method(m),async(a),fileOnly(f) {}
};
LoadMethod pickLoad(void *bundle,bool allowAsync) {
    constexpr const char *wide="System.String,System.UInt32,System.UInt64";
    if (allowAsync) {
        constexpr const char *result="UnityEngine.AssetBundleCreateRequest";
        if(auto m=api.method(bundle,"LoadFromFileAsync",wide,result,true))return {m,true,false};
        if(auto m=api.method(bundle,"LoadFromFileAsync_Internal",wide,result,true))return {m,true,false};
        if(auto m=api.method(bundle,"LoadFromFileAsync","System.String",result,true))return {m,true,true};
    }
    constexpr const char *result="UnityEngine.AssetBundle";
    if(auto m=api.method(bundle,"LoadFromFile",wide,result,true))return {m,false,false};
    if(auto m=api.method(bundle,"LoadFromFile_Internal",wide,result,true))return {m,false,false};
    if(auto m=api.method(bundle,"LoadFromFile","System.String",result,true))return {m,false,true};
    return {};
}

void poll(int64_t now) {
    if(state==State::terminal||now<next_poll||running)return;
    struct Guard { Guard(){running=true;} ~Guard(){running=false;} } guard;
    next_poll=now+(state==State::idle?1000:150);
    const auto bundle=api.klass("UnityEngine.AssetBundle");
    const auto req=api.klass("UnityEngine.AssetBundleCreateRequest");
    if(state==State::idle) {
        const auto wire=hot_portrait::ask("","battle-sidecar-selection-v2");
        const auto delimiter=wire.find('|');
        if(delimiter==std::string::npos||delimiter+1==wire.size())return;
        if(wire!=publication) {
            publication=wire;
            token=wire.substr(0,delimiter);
            last_stage=nullptr;
            log_stage("poll");
        }
        const auto path=wire.substr(delimiter+1);
        if(!valid_path(path))return stop("invalid-fixture-path");
        if(!bundle||!api.gc.ready()||!api.string_new||!api.string_chars||!api.string_length||
           !array_get||!array_length||!get_name||!instance_id)
            return stop("unsupported-api");
        const auto done=api.method(req,"get_isDone","","System.Boolean",false,true);
        const auto result=api.method(req,"get_assetBundle","","UnityEngine.AssetBundle");
        const auto load=pickLoad(bundle,done&&result);
        if(!load.method)return stop("unsupported-load-api");
        if(!outside_battle()) {log_stage("waiting-outside-battle");return;}
        auto seen=snapshot(bundle);
        if(!seen.valid) {log_stage("waiting-bundle-query");return;}
        if(seen.fixture)return stop("fixture-already-present",seen.stock,seen.fixture);
        if(!seen.stock) {log_stage("waiting-stock");return;}
        initial_stock=seen.stock;
        if(hot_portrait::ask("","battle-sidecar-selection-v2")!=publication)return stop("fixture-publication-changed");
        auto file=limbus_managed::retain(api.gc,api.string_new(path.c_str()));
        if(!file)return stop("file-string-failed");
        uint32_t crc=0;
        uint64_t offset=0;
        void *args[]={file->get(),&crc,&offset};
        void *fileArgs[]={file->get()};
        auto started=limbus_managed::retain(api.gc,api.call(load.method,nullptr,load.fileOnly?fileArgs:args));
        if(!started)return stop(load.async?"async-request-failed":"sync-result-null",initial_stock);
        if(!load.async) {
            owned=std::move(started);
            if(hot_portrait::ask("","battle-sidecar-selection-v2")!=publication)return stop("fixture-publication-changed");
            finishLoad(bundle);
            return;
        }
        request=std::move(started);
        deadline=now+12000;
        state=State::loading;
        log_stage("async-requested",initial_stock);
        return;
    }
    if(hot_portrait::ask("","battle-sidecar-selection-v2")!=publication)return stop("fixture-publication-changed");
    if(now>=deadline)return stop("async-timeout-no-retry",initial_stock);
    auto done=api.method(req,"get_isDone","","System.Boolean",false,true);
    auto result=api.method(req,"get_assetBundle","","UnityEngine.AssetBundle");
    bool completed=false;
    if(!request||!api.value(done,request->get(),completed))return stop("async-status-failed",initial_stock);
    if(!completed)return;
    // Never unload even on mismatch; release the request, and keep only our own
    // result rooted until this dedicated guest exits.
    owned=limbus_managed::retain(api.gc,api.call(result,request->get()));
    if(!owned)return stop("async-result-null",initial_stock);
    finishLoad(bundle);
}
}
