/*
 * Included by LimbusAutomationRuntime.cpp only under BYBUS_LOCAL_BATTLE_TRACE.
 * Read-only diagnostic for the exact bundled 11009 appearance fixture, not a
 * reload gate. All Unity calls are made on the existing Canvas callback thread.
 * Object references are released on return; only integer IDs survive a poll.
 */
namespace battle_bundle_trace {
constexpr const char *asset_bundle_name="8a58254572d83d9e21a8458bba0b166f.bundle";
constexpr const char *asset_bundle_file="p11009_assets_all_49a5821b6328ef1b0057ef20ffee1d26.bundle";
constexpr const char *mod_bundle_name="ec0ea49fd06b0c41378123b479a29446.bundle";
constexpr const char *asset_bundle_cab="CAB-e0a45889eb47b183873cf7b50c445abc";
constexpr const char *normal_root="11009_Sinclair_PhilipAppearance";
constexpr const char *awake_root="11009_Sinclair_Philip_AwakenAppearance";
constexpr const char *mod_normal_root="1582_PhilipAppearance";
constexpr const char *mod_awake_root="1587_Philip_AwakenAppearance";
constexpr const char *illust_root="11009_gacksung";

bool exact_root(std::string name,const char *which) {
    static const std::string clone="(Clone)";
    for(int i=0;i<3&&name.size()>clone.size()&&
        name.compare(name.size()-clone.size(),clone.size(),clone)==0;++i)name.resize(name.size()-clone.size());
    return name==which;
}
std::string name_of(void *obj) {
    auto s=managed_json(api.call(get_name,obj),96);
    return s.size()>2?s.substr(1,s.size()-2):std::string();
}
std::string ids(std::vector<int32_t> values) {
    std::sort(values.begin(),values.end());
    values.erase(std::unique(values.begin(),values.end()),values.end());
    std::string out;
    for(auto value:values){if(!out.empty())out.push_back(',');out+=std::to_string(value);}
    return out.empty()?"-":out;
}
int32_t object_id(void *obj) {
    int32_t id=0;
    return obj&&api.value(instance_id,obj,id)?id:0;
}
limbus_managed::Ref all_objects(Method finder,void *klass) {
    if(!finder||!klass)return {};
    auto type=api.type_object(api.class_type(klass));
    if(!type)return {};
    void *arguments[]={type};
    return limbus_managed::retain(api.gc,api.call(finder,nullptr,arguments));
}

void poll(int64_t now,uint64_t reads=0,uint64_t mod_reads=0) {
    static int64_t next=0;
    static std::string previous;
    if(now<next||!api.gc.ready()||!get_name||!instance_id||!array_length||!array_get)return;
    next=now+2500;
    auto bundle=api.klass("UnityEngine.AssetBundle");
    auto animator=api.klass("UnityEngine.Animator");
    auto renderer=api.klass("UnityEngine.Renderer");
    auto transform=api.klass("UnityEngine.Transform");
    auto resources=api.klass("UnityEngine.Resources");
    auto find_all=api.method(resources,"FindObjectsOfTypeAll","System.Type","UnityEngine.Object[]",true);
    auto loaded=api.method(bundle,"GetAllLoadedAssetBundles_Native","","UnityEngine.AssetBundle[]",true);
    if(!loaded)loaded=api.method(bundle,"GetAllLoadedAssetBundles_Internal","","UnityEngine.AssetBundle[]",true);
    auto bundles=loaded?limbus_managed::retain(api.gc,api.call(loaded)):all_objects(find_all,bundle);
    auto animators=all_objects(find_all,animator);
    auto spine=all_objects(find_all,api.klass("Spine.Unity.SkeletonRenderer"));
    auto scan_count=[](const limbus_managed::Ref &items,int32_t cap) {
        int32_t count=-1;
        return items&&items->get()&&api.value(array_length,items->get(),count)&&count>=0&&count<=cap?count:-1;
    };
    const int32_t bn=scan_count(bundles,2048), an=scan_count(animators,768), sn=scan_count(spine,384);
    auto active_scene=api.method(api.klass("UnityEngine.GameObject"),"get_scene","","UnityEngine.SceneManagement.Scene");
    auto scene_is_valid=api.method(api.klass("UnityEngine.SceneManagement.Scene"),"IsValid","","System.Boolean");
    std::vector<int32_t> bundle_ids, mod_bundle_ids, prefab_ids, scene_ids, pooled_ids,
        unknown_ids, render_ids, normal_ids, awakened_ids, mod_normal_ids, mod_awakened_ids;
    bool render_complete=renderer&&get_children;
    for(int i=0;i<bn;++i) {
        auto obj=limbus_managed::retain(api.gc,element(bundles->get(),i));
        if(!obj)continue;
        const auto n=name_of(obj->get());
        if(n!=asset_bundle_name&&n!=asset_bundle_file&&n!=asset_bundle_cab&&n!=mod_bundle_name)continue;
        const auto id=object_id(obj->get());
        auto &snapshot=n==mod_bundle_name?mod_bundle_ids:bundle_ids;
        if(id&&snapshot.size()<12)snapshot.push_back(id);
    }
    auto examine_root=[&](const limbus_managed::Ref &component) {
        if(!component||!get_game_object)return;
        auto go=limbus_managed::retain(api.gc,api.call(get_game_object,component->get()));
        if(!go)return;
        const auto n=name_of(go->get());
        const bool normal=exact_root(n,normal_root), awake=exact_root(n,awake_root);
        const bool mod_normal=exact_root(n,mod_normal_root),mod_awake=exact_root(n,mod_awake_root);
        if(!normal&&!awake&&!mod_normal&&!mod_awake&&!exact_root(n,illust_root))return;
        const int32_t id=object_id(go->get());
        if(!id||prefab_ids.size()+scene_ids.size()+pooled_ids.size()+unknown_ids.size()>=24)return;
        if(normal)normal_ids.push_back(id);
        else if(awake)awakened_ids.push_back(id);
        else if(mod_normal)mod_normal_ids.push_back(id);
        else if(mod_awake)mod_awakened_ids.push_back(id);
        auto scene=limbus_managed::retain(api.gc,api.call(active_scene,go->get()));
        bool valid=false, live_in_scene=false;
        if(!scene||!api.value(scene_is_valid,scene->get(),valid))unknown_ids.push_back(id);
        else if(!valid)prefab_ids.push_back(id);
        else if(!active||!api.value(active,go->get(),live_in_scene))unknown_ids.push_back(id);
        else if(live_in_scene)scene_ids.push_back(id);
        else pooled_ids.push_back(id);
        if(!render_complete)return;
        auto type=api.type_object(api.class_type(renderer));
        if(!type){render_complete=false;return;}
        bool include_inactive=true;
        void *args[]={type,&include_inactive};
        auto rs=limbus_managed::retain(api.gc,api.call(get_children,component->get(),args));
        const int32_t rn=scan_count(rs,64);
        if(rn<0){render_complete=false;return;}
        for(int i=0;i<rn&&render_ids.size()<64;++i) {
            auto object=limbus_managed::retain(api.gc,element(rs->get(),i));
            const auto id=object?object_id(object->get()):0;
            if(id)render_ids.push_back(id);
        }
    };
    for(int i=0;i<an;++i)examine_root(limbus_managed::retain(api.gc,element(animators->get(),i)));
    // The detail-page portrait root is a Transform, not necessarily an Animator.
    // Follow only short parent chains of loaded Spine objects, retaining no roots.
    if(transform&&get_transform&&transform_parent)for(int i=0;i<sn;++i) {
        auto obj=limbus_managed::retain(api.gc,element(spine->get(),i));
        auto node=obj?limbus_managed::retain(api.gc,api.call(get_transform,obj->get())):limbus_managed::Ref{};
        for(int d=0;node&&d<8;++d) {
            const auto n=name_of(node->get());
            if(exact_root(n,illust_root)){examine_root(node);break;}
            node=limbus_managed::retain(api.gc,api.call(transform_parent,node->get()));
        }
    }
    auto ops=objects(api.klass("BattleUI.Operation.NewOperationController"));
    const int32_t battle_count=ops&&ops->array?(int32_t)length(ops):-1;
    auto out="reads="+std::to_string(reads)+" replaced="+std::to_string(mod_reads)+
        " battleControllers="+std::to_string(battle_count)+
        " bundleQuery="+std::string(loaded?"loaded":"resources")+
        " bundleScan="+std::to_string(bn)+" animatorScan="+std::to_string(an)+
        " spineScan="+std::to_string(sn)+" rendererScan="+(render_complete?"ok":"unknown")+
        " bundles="+ids(bundle_ids)+" modNamedBundles="+ids(mod_bundle_ids)+
        " normal="+ids(normal_ids)+" awake="+ids(awakened_ids)+
        " modNormal="+ids(mod_normal_ids)+" modAwake="+ids(mod_awakened_ids)+
        " prefabs="+ids(prefab_ids)+" live="+ids(scene_ids)+
        " pooled="+ids(pooled_ids)+" unknown="+ids(unknown_ids)+" renderers="+ids(render_ids);
    if(out!=previous) {
        previous=std::move(out);
        __android_log_print(ANDROID_LOG_INFO,"BybusBattleTrace","ms=%lld %s",(long long)now,previous.c_str());
    }
}
}
