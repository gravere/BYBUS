// Runs only on the game render thread. No Android stream settings or audio focus.
namespace game_fmod {
bool ok(Method m,void *self,void **args) {
    int32_t result=-1;
    return self && api.value(m,self,result,args) && result==0;
}
limbus_managed::Ref box(const char *name,void *handle) {
    auto *type=api.klass(name);
    uint32_t alignment=0;
    if(!handle||!type||api.value_size(type,&alignment)!=sizeof(handle))return {};
    auto object=limbus_managed::retain(api.gc,api.object_new(type));
    auto *storage=object?api.unbox(object->get()):nullptr;
    if(!storage)return {};
    memcpy(storage,&handle,sizeof(handle));
    return object;
}

void update_master(bool background) {
    master_output.unavailable();
    static const auto method=[](const char *type,const char *name,const char *args) {
        return api.method(api.klass(type),name,args,"FMOD.RESULT",false);
    };
    static const auto ready=api.method(api.klass("FMODUnity.RuntimeManager"),"get_IsInitialized","","System.Boolean",true);
    static const auto core=api.method(api.klass("FMODUnity.RuntimeManager"),"get_CoreSystem","","FMOD.System",true);
    static const auto master=method("FMOD.System","getMasterChannelGroup","FMOD.ChannelGroup&");
    static const auto get=method("FMOD.ChannelGroup","getMute","System.Boolean&");
    static const auto set=method("FMOD.ChannelGroup","setMute","System.Boolean");
    static const auto level=method("FMOD.ChannelGroup","getAudibility","System.Single&");
    bool initialized=false;
    if(!master||!get||!set||!api.value(ready,nullptr,initialized)||!initialized)return;
    auto system=limbus_managed::retain(api.gc,api.call(core));
    if(!system)return;
    uint32_t alignment=0;
    auto *type=api.klass("FMOD.System");
    auto *groupType=api.klass("FMOD.ChannelGroup");
    void *coreId=nullptr,*groupId=nullptr;
    if(!type||!groupType||api.object_class(system->get())!=type||
       api.value_size(type,&alignment)!=sizeof(coreId)||api.value_size(groupType,&alignment)!=sizeof(groupId))return;
    auto *data=api.unbox(system->get());
    if(!data)return;
    memcpy(&coreId,data,sizeof(coreId));
    void *out[]={&groupId};
    if(!coreId||!ok(master,system->get(),out)||!groupId)return;
    auto group=box("FMOD.ChannelGroup",groupId);
    if(!group)return;
    master_output.update(background,coreId,groupId,
        [&](bool &muted){void *args[]={&muted};return ok(get,group->get(),args);},
        [&](bool muted){void *args[]={&muted};return ok(set,group->get(),args);},
        [&](float &gain){void *args[]={&gain};return level && ok(level,group->get(),args);});
}
} // namespace game_fmod
