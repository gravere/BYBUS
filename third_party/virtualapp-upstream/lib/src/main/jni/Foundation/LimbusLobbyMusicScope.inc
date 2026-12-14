// Only called for an opted-in, loaded MainUIScene. A title/BGM path on its own
// cannot distinguish the lobby from the jukebox (they share event assets).
namespace lobby_music_scope {
bool uniquelyVisible(const char *type,bool expected) {
    auto *klass=api.klass(type);
    if(!klass)return false;
    auto options=objects(klass);
    Root hold(options);
    if(!hold.valid())return false;
    const auto n=length(options);
    if(n>12)return false;
    int found=0;
    for(int i=0;i<n;++i) {
        Root candidate(element(options,i));
        if(!candidate.valid())return false;
        if(visible(candidate.reference->get()))++found;
    }
    return expected?found==1:found==0;
}
bool eligible() {
    const bool previewClosed=uniquelyVisible("MainUI.JukeboxUIPopup",false);
    const bool content=uniquelyVisible("MainUI.MainLobbyScreenUIContent",true);
    const bool banner=uniquelyVisible("MainUI.MainLobbyBannerUI",true);
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE)
    static int previous=-1;
    const int state=(previewClosed?4:0)|(content?2:0)|(banner?1:0);
    if(previous!=state){
        previous=state;
        __android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner","screen content=%d banner=%d preview-closed=%d",content,banner,previewClosed);
    }
#endif
    return previewClosed&&(content||banner);
}

using limbus_music::LobbySource;
void report(LobbySource source,bool hasInstance) {
    // Log transitions only, never track names, paths, or native addresses.
    static int previous=-1;
    const int key=static_cast<int>(source)*2+hasInstance;
    if(previous==key)return;
    previous=key;
    const char *kind="unknown";
    switch(source) {
        case LobbySource::Stock: kind="stock"; break;
        case LobbySource::Playlist: kind="playlist"; break;
        case LobbySource::Character: kind="character"; break;
        case LobbySource::Preview: kind="preview"; break;
        default: break;
    }
    __android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","lobby-source=%s live-handle=%d",kind,hasInstance);
}
struct Owner {
    LobbySource source;
    limbus_managed::Ref event;
};

// Read the existing manager only. Never initialize a singleton, advance a
// playlist or take the player's cached instance (it may be the *next* song).
Owner current() {
    constexpr auto playerType="LimbusCompany.SoundLibs.LobbyBGMPlayer";
    constexpr auto sourceType="LimbusCompany.SoundLibs.BGMPlaySource";
    Root manager(existing_singleton("SoundManager"));
    if(!manager.valid())return {};
    Root bgm(ref_field(manager.reference->get(),"_currentBGM","LimbusCompany.SoundLibs.CurrentBGM"));
    if(!bgm.valid())return {};
    auto *currentBgm=bgm.reference->get();
    bool held=false;
    if(!bool_field(currentBgm,"_holdPaused",held)||held)return {};
    Root data(ref_field(currentBgm,"_lastBgmData","LimbusCompany.SoundLibs.IBGMData"));
    if(!data.valid())return {};
    auto *provider=data.reference->get();
    auto *klass=api.object_class(provider);
    LobbySource source=LobbySource::Unknown;
    if(klass==api.klass("LimbusCompany.SoundLibs.BGMData")) {
        source=LobbySource::Stock;
    } else if(klass==api.klass(playerType)) {
        bool disposed=false;
        const auto *field=typed_field(provider,"_playSource",sourceType);
        if(!field||!bool_field(provider,"_disposed",disposed)||disposed)return {};
        // Resolve the enum by name and width rather than assuming its ordinal.
        static int32_t lobby=0,character=0,preview=0;
        static const bool known=title_music::literal(sourceType,"PlaylistLobby",lobby)&&
            title_music::literal(sourceType,"PlaylistCharacter",character)&&
            title_music::literal(sourceType,"SelectUI",preview)&&
            lobby!=character&&lobby!=preview&&character!=preview;
        if(!known)return {};
        int32_t value=0;
        api.field_value(provider,field,&value);
        if(value==lobby)source=LobbySource::Playlist;
        else if(value==character)source=LobbySource::Character;
        else if(value==preview)source=LobbySource::Preview;
    }
    if(source==LobbySource::Unknown||source==LobbySource::Preview)return {source,{}};
    auto event=limbus_managed::retain(api.gc,model_field(bgm.reference->get(),"_instance","FMOD.Studio.EventInstance"));
    return {source,event};
}
} // namespace lobby_music_scope
