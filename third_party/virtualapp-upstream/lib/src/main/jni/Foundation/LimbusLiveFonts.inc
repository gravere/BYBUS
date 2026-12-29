// Called by the already installed Unity player loop after the Canvas pass.
// Never replace a global TMP fallback or unload a face owned by the game.
namespace {
struct FontRebind {
    using Ref = limbus_managed::Ref;
    std::vector<Ref> tmp, legacy;
    Ref body, title;
    bool requested=false;

    bool busy() const { return !tmp.empty() || !legacy.empty(); }
    void finish() {
        body.reset(); title.reset(); g_previous_ui_root.reset();
        limbus_mod_fonts::faces.previous_body=nullptr;
        limbus_mod_fonts::faces.previous_title=nullptr;
    }

    void prepare() {
        using namespace limbus_mod_fonts;
        std::string path(g_active_pointer);
        auto pos=path.find_last_of('/');
        if(pos==std::string::npos)return;
        pos=path.find_last_of('/',pos-1);
        if(pos==std::string::npos)return;
        const auto dir=path.substr(0,pos)+"/runtime-font/";
        const Selection next=read(dir);
        if(next==applied)return;

        // Build both roles before publishing either. Keep a shared atlas when
        // one face covers both roles or the user only adjusts its assignment.
        auto make=[](const std::string &file)->Ref {
            if(file.empty())return {};
            if(file==applied.body && g_body_mod_root)return g_body_mod_root;
            if(file==applied.title && g_title_mod_root)return g_title_mod_root;
            auto name=limbus_managed::retain(g_gc,new_managed_string(file));
            return name?create_localized_tmp_face(name->get()):Ref{};
        };
        Ref next_body=make(next.body);
        Ref next_title=next.title==next.body?next_body:make(next.title);
        if((!next.body.empty() && !next_body) || (!next.title.empty() && !next_title)) {
            LT_LOGW("Mod fonts reload rejected: TMP role unavailable");
            return;
        }
        Ref legacy_face=g_ui_font_root;
        if(next.body!=applied.body && legacy_face) {
            const std::string file=next.body.empty()?dir+"ChineseFont-a56a06f1.ttf":next.body;
            auto name=limbus_managed::retain(g_gc,new_managed_string(file));
            legacy_face=name?load_bundled_ui_font(name->get()):Ref{};
            if(!legacy_face) {
                LT_LOGW("Mod fonts reload rejected: UI role unavailable");
                return;
            }
        }

        pthread_mutex_lock(&g_font_state_lock);
        tmp=g_original_tmp_states.weak_owners();
        if(legacy_face!=g_ui_font_root)legacy=g_original_ui_states.weak_owners();
        pthread_mutex_unlock(&g_font_state_lock);
        body=g_body_mod_root; title=g_title_mod_root; g_previous_ui_root=g_ui_font_root;
        faces.previous_body=faces.body; faces.previous_title=faces.title;
        g_body_mod_root=next_body; g_title_mod_root=next_title;
        faces.body=next_body?next_body->get():nullptr;
        faces.title=next_title?next_title->get():nullptr;
        if(legacy_face!=g_ui_font_root) {
            g_ui_font_root=legacy_face;
            g_ui_font=legacy_face?legacy_face->get():nullptr;
            g_ui_uses_system_font=false;
        }
        applied=next;
        LT_LOGI("Mod font selection changed body=%d title=%d",faces.body!=nullptr,faces.title!=nullptr);
    }

    static void replace_tmp(void *component) {
        if(!g_tmp_set_font || !g_tmp_get_font || !component || !unity_object_alive(component))return;
        TmpComponentState saved;
        if(!find_tmp_component_state(component,&saved))return;
        void *old=g_tmp_get_font(component,g_tmp_get_font_info);
        if(!limbus_mod_fonts::faces.owns(old,g_tmp_font_asset))return;
        void *wanted=localized_face_for(component);
        if(!wanted || old==wanted)return;
        g_tmp_set_font(component,wanted,g_tmp_set_font_info);
        if(g_tmp_get_font(component,g_tmp_get_font_info)!=wanted)return;
        void *material=translated_tmp_material(component,saved.shared_material);
        if(material)invoke_object_setter(g_tmp_set_shared_material_info,component,material);
        refresh_tmp_component_material(component,true);
    }

    static void replace_legacy(void *component) {
        if(!component || !g_ui_font || !g_previous_ui_root || !unity_object_alive(component))return;
        UiComponentState saved;
        if(!find_ui_component_state(component,&saved) ||
           invoke_object_getter(g_ui_get_font_info,component)!=g_previous_ui_root->get())return;
        invoke_object_setter(g_ui_set_font_info,component,g_ui_font);
        if(saved.has_font_style)invoke_int_setter(g_ui_set_font_style_info,component,
            translated_legacy_font_style(saved.font_style,g_ui_uses_system_font));
    }

    void apply() {
        // Do not scan the hierarchy or allocate new handles for old objects.
        // A pooled control can disappear or be rebound between any two passes.
        for(int budget=0;budget<32 && busy();++budget) {
            const bool modern=!tmp.empty();
            auto &queue=modern?tmp:legacy;
            auto ref=std::move(queue.back());queue.pop_back();
            if(!ref)continue;
            if(modern)replace_tmp(ref->get());else replace_legacy(ref->get());
        }
        if(!busy())finish();
    }
};
}

bool update_limbus_font_selection(bool changed) {
    static FontRebind wave;
    wave.requested|=changed;
    if(!g_font_ready || !g_font_gc_validated || !g_tmp_font_asset)return false;
    if(g_inside_font_init || !is_unity_main_thread())return true;
    if(wave.requested && !wave.busy()) {
        if(pthread_mutex_trylock(&g_lock)!=0)return true;
        g_inside_font_init=true;
        wave.requested=false;
        wave.prepare();
        g_inside_font_init=false;
        pthread_mutex_unlock(&g_lock);
    }
    wave.apply();
    return wave.requested || wave.busy();
}
