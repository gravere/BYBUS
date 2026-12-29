// TMP builds inline <sprite> runs from its own atlas. A UI.Image override
// cannot change those glyphs. Copy the live sheet once on the Unity thread,
// and own only the selected material's texture binding, never its source.
namespace inline_status {
struct Lease {
    Ref asset,material,original,copy;
    std::string generation;
};
Lease current;
struct Glyph {int32_t x,y,w,h;};
struct Change {std::string name; Glyph rect;};
static Ref pin(void *v) {return limbus_managed::retain(api.gc,v);}
static bool invoke(Method method,void **args) {
    if(!method)return false;
    void *error=nullptr;
    api.invoke_boxed(method,nullptr,args,&error);
    return !error;
}
static bool alive(const Ref &ref) {
    if(!ref||!ref->get())return false;
    static const auto m=find("UnityEngine.Object","op_Implicit","UnityEngine.Object","System.Boolean",true);
    bool value=false;void *args[]={ref->get()};
    return m&&api.value(m,nullptr,value,args)&&value;
}
static void dispose(const Ref &object) {
    static const auto m=find("UnityEngine.Object","Destroy","UnityEngine.Object","System.Void",true);
    if(object&&object->get()){void *args[]={object->get()};invoke(m,args);}
}
struct Texture {
    Ref ref;
    ~Texture(){dispose(ref);}
    bool create(int32_t w,int32_t h) {
        static const auto ctor=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean","System.Void");
        static const auto linear=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean,System.Boolean","System.Void");
        if((!ctor&&!linear)||!api.klass(texture_type))return false;
        ref=pin(api.object_new(api.klass(texture_type)));
        int32_t format=4;bool off=false;
        void *args[]={&w,&h,&format,&off,&off};
        return ref&&api.perform(ctor?ctor:linear,ref->get(),args);
    }
};
static bool readSheet(const Ref &original,const Ref &copy,int32_t w,int32_t h) {
    const char *rt="UnityEngine.RenderTexture";
    const auto get=find(rt,"get_active","",rt,true);
    const auto active=find(rt,"set_active",rt,"System.Void",true);
    const auto borrow=find(rt,"GetTemporary","System.Int32,System.Int32,System.Int32,UnityEngine.RenderTextureFormat,UnityEngine.RenderTextureReadWrite",rt,true);
    const auto release=find(rt,"ReleaseTemporary",rt,"System.Void",true);
    const auto blit=find("UnityEngine.Graphics","Blit","UnityEngine.Texture,UnityEngine.RenderTexture","System.Void",true);
    const auto pixels=find(texture_type,"ReadPixels","UnityEngine.Rect,System.Int32,System.Int32,System.Boolean","System.Void");
    if(!get||!active||!borrow||!release||!blit||!pixels)return false;
    void *error=nullptr;
    auto previous=api.invoke_boxed(get,nullptr,nullptr,&error);
    auto saved=pin(previous);
    if(error||(previous&&!saved))return false;
    int32_t zero=0,format=0,sRGB=2;
    void *args[]={&w,&h,&zero,&format,&sRGB};
    auto surface=pin(api.call(borrow,nullptr,args));
    if(!surface)return false;
    // No early returns while the temporary target is selected.
    void *both[]={original->get(),surface->get()},*to[]={surface->get()};
    void *prior[]={saved?saved->get():nullptr};
    Rect region{0,0,float(w),float(h)};bool mips=false;
    void *capture[]={&region,&zero,&zero,&mips};
    const bool copied=invoke(blit,both)&&invoke(active,to)&&api.call(get)==surface->get()&&
        api.perform(pixels,copy->get(),capture);
    const bool restored=invoke(active,prior)&&api.call(get)==prior[0];
    if(restored)invoke(release,to);
    return copied&&restored;
}
static Ref colors(const std::string &name) {
    limbus_mods::StockCacheReadScope stock;
    const auto path=ask(name+":128:128","portrait-raw");
    if(path.empty())return {};
    static const auto read=find("System.IO.File","ReadAllBytes","System.String","System.Byte[]",true);
    static const auto load=find(texture_type,"LoadRawTextureData","System.Byte[]","System.Void");
    static const auto upload=find(texture_type,"LoadRawTextureDataImplArray","System.Byte[]","System.Boolean");
    static const auto get=find(texture_type,"GetPixels32","System.Int32","UnityEngine.Color32[]");
    auto file=pin(api.string_new(path.c_str()));if(!file)return {};
    void *args[]={file->get()};
    auto bytes=pin(api.call(read,nullptr,args));
    int32_t size=0;
    if(!bytes||!api.value(array_length,bytes->get(),size)||size!=128*128*4)return {};
    Texture tex;
    if(!tex.create(128,128))return {};
    bool ok=false;
    void *data[]={bytes->get()};
    if(load)ok=api.perform(load,tex.ref->get(),data);
    else if(!api.value(upload,tex.ref->get(),ok,data))return {};
    if(!ok)return {};
    int32_t mip=0;void *level[]={&mip};
    auto block=pin(api.call(get,tex.ref->get(),level));
    if(!block||!api.value(array_length,block->get(),size)||size!=128*128)return {};
    return block;
}
static bool setTexture(const Ref &material,const Ref &texture) {
    static const auto setter=find("UnityEngine.Material","set_mainTexture","UnityEngine.Texture","System.Void");
    void *args[]={texture->get()};
    return api.perform(setter,material->get(),args)&&
        get_ref(material->get(),"get_mainTexture","UnityEngine.Texture")==texture->get();
}
// uGUI caches both a masked material and a CanvasRenderer texture. Updating
// the asset material alone leaves a live submesh drawing a retired texture.
// Only visit the actual consumers at bind/release, never during steady frames.
static bool rebind(const Lease &lease,bool enable) {
    const Ref &from=enable?lease.original:lease.copy;
    const Ref &to=enable?lease.copy:lease.original;
    static const auto getSheet=find("TMPro.TMP_SubMeshUI","get_spriteAsset","","TMPro.TMP_SpriteAsset");
    static const auto shared=find("TMPro.TMP_SubMeshUI","get_sharedMaterial","","UnityEngine.Material");
    static const auto getRenderer=find("UnityEngine.UI.Graphic","get_canvasRenderer","","UnityEngine.CanvasRenderer");
    static const auto getMaterial=find("UnityEngine.CanvasRenderer","GetMaterial","System.Int32","UnityEngine.Material");
    static const auto set=find("UnityEngine.CanvasRenderer","SetTexture","UnityEngine.Texture","System.Void");
    static const auto dirty=find("UnityEngine.UI.Graphic","SetMaterialDirty","","System.Void");
    static const auto texture=find("UnityEngine.Material","get_mainTexture","","UnityEngine.Texture");
    // Object.FindObjectsOfType omits HideFlags.DontSave, which TMP uses
    // for its generated submeshes. Include those cached children as well.
    auto type=api.klass("TMPro.TMP_SubMeshUI");
    if(!type)return false;
    auto typed=pin(api.type_object(api.class_type(type)));if(!typed)return false;
    void *query[]={typed->get()};
    static const auto findAll=find("UnityEngine.Resources","FindObjectsOfTypeAll","System.Type","UnityEngine.Object[]",true);
    auto views=pin(api.call(findAll,nullptr,query));
    if(!views)return false;
    int hits=0,updated=0,draws=0;
    bool ok=true;
    const auto redirect=[&](const Ref &mat){
        if(!mat||!mat->get())return false;
        void *source=api.call(texture,mat->get());
        if(source==to->get())return true;
        if(source!=from->get())return false;
        if(setTexture(mat,to)){++updated;return true;}
        ok=false;return false;
    };
    for(int i=0,n=length(views->get());i<n;++i) {
        auto view=pin(element(views->get(),i));
        if(!view)continue;
        auto owner=api.call(getSheet,view->get());
        if(owner && owner!=lease.asset->get())continue;
        auto base=pin(api.call(shared,view->get()));
        if(!owner && (!base||(base->get()!=lease.material->get() &&
           api.call(texture,base->get())!=from->get())))continue;
        ++hits;
        const bool ours=redirect(base);
        redirect(pin(ref_field(view->get(),"m_MaskMaterial","UnityEngine.Material")));
        if(!live(view->get()))continue;
        auto renderer=pin(api.call(getRenderer,view->get()));
        int count=0;
        if(renderer && get_int(renderer->get(),"get_materialCount",count) && count==1) {
            int32_t slot=0;void *args[]={&slot};
            auto rendered=pin(api.call(getMaterial,renderer->get(),args));
            if(redirect(rendered)) {
                void *bind[]={to->get()};
                if(api.perform(set,renderer->get(),bind))++draws;
            }
        }
        if(ours)api.perform(dirty,view->get());
    }
    __android_log_print(ANDROID_LOG_INFO,"BybusMods","inline status consumers enabled=%d matched=%d materials=%d renderers=%d",enable,hits,updated,draws);
    return ok;
}
// TMP can retain hidden submeshes and stencil materials beyond a page's
// lifetime. Keep ONE private surface while the game is running. On disable,
// first put the stock pixels back in that same surface. A cached reference must
// never point to a destroyed texture, even if the page cannot be enumerated.
static Lease spare;
static bool holding() {return bool(current.copy);}
static Method gpuCopy() {
    static const auto m=find("UnityEngine.Graphics","CopyTexture",
        "UnityEngine.Texture,System.Int32,System.Int32,UnityEngine.Texture,System.Int32,System.Int32",
        "System.Void",true);
    return m;
}
static bool publishPixels(const Ref &src,const Ref &dst) {
    if(!src||!dst)return false;
    if(src->get()==dst->get())return true;
    // Both surfaces were created here with the same dimensions, format and
    // mip policy. Neither is the game's original compressed texture.
    int32_t zero=0;
    void *args[]={src->get(),&zero,&zero,dst->get(),&zero,&zero};
    return invoke(gpuCopy(),args);
}
static bool finishPixels(const Ref &image) {
    auto method=find(texture_type,"Apply","System.Boolean,System.Boolean","System.Void");
    if(!method)method=find(texture_type,"ApplyImpl","System.Boolean,System.Boolean","System.Void");
    bool mips=false,discard=gpuCopy()!=nullptr;
    void *args[]={&mips,&discard};
    return api.perform(method,image->get(),args);
}
static bool reset(const std::string &wanted) {
    if(!holding())return true;
    const bool attached=alive(current.material)&&
        get_ref(current.material->get(),"get_mainTexture","UnityEngine.Texture")==current.copy->get();
    if(attached&&!wanted.empty()&&current.generation==wanted&&alive(current.asset))return false;
    if(alive(current.original)&&alive(current.copy)) {
        int32_t w=0,h=0;
        if(!get_int(current.original->get(),"get_width",w)||!get_int(current.original->get(),"get_height",h)||
           w<128||h<128||w>2048||h>2048||w*h>1024*1024)return false;
        Texture scratch;
        if(gpuCopy()&&!scratch.create(w,h))return false;
        const auto &write=scratch.ref?scratch.ref:current.copy;
        if(!readSheet(current.original,write,w,h)||!finishPixels(write)||
           !publishPixels(write,current.copy))return false;
        if(attached&&!setTexture(current.material,current.original))return false;
        rebind(current,false);
        if(spare.copy&&spare.copy->get()!=current.copy->get())dispose(spare.copy);
        spare=std::move(current);
        spare.generation.clear();
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","inline status atlas restored preserved=1");
    } else {
        dispose(current.copy);
    }
    current={};
    return true;
}
static bool slots(void *asset,const std::string &targets,int w,int h,std::vector<Change> &changes) {
    auto table=pin(list_field(asset,"m_SpriteCharacterTable","TMPro.TMP_SpriteCharacter"));
    int32_t n=0;
    if(!table||!get_int(table->get(),"get_Count",n)||n<1||n>256)return false;
    auto list=pin(ref_field(table->get(),"_items","TMPro.TMP_SpriteCharacter[]"));
    if(!list||length(list->get())<n)return false;
    static const auto readName=find("TMPro.TMP_SpriteCharacter","get_name","","System.String");
    static const auto getGlyph=find("TMPro.TMP_TextElement","get_glyph","","UnityEngine.TextCore.Glyph");
    static const auto getRect=find("UnityEngine.TextCore.Glyph","get_glyphRect","","UnityEngine.TextCore.GlyphRect");
    if(!readName||!getGlyph||!getRect)return false;
    std::vector<Glyph> rects;
    for(int i=0;i<n;++i) {
        auto entry=pin(element(list->get(),i));if(!entry)return false;
        auto glyph=pin(api.call(getGlyph,entry->get()));
        Glyph r{};
        if(!glyph||!api.value(getRect,glyph->get(),r)||
           !limbus_skin::atlasBounds(r.x,r.y,r.w,r.h,w,h))return false;
        rects.push_back(r);
        auto quoted=managed_json(api.call(readName,entry->get()),66);
        if(quoted.size()<3||quoted.size()>66)continue;
        auto name=quoted.substr(1,quoted.size()-2);
        if(!limbus_skin::statusTarget(targets,name))continue;
        if(r.w!=128||r.h!=128||changes.size()>=8)return false;
        for(const auto &item:changes)if(item.name==name)return false;
        changes.push_back({name,r});
    }
    for(const auto &item:changes) {
        const auto &s=item.rect;
        if(std::count_if(rects.begin(),rects.end(),[&](const Glyph &r){
            return s.x<r.x+r.w&&r.x<s.x+s.w&&s.y<r.y+r.h&&r.y<s.y+s.h;
        })!=1)return false;
    }
    return !changes.empty();
}
// Called from the existing portrait maintenance pass. No scans while no
// linked status is active. A pooled or externally changed material is released
// only if it still points to our replacement.
static void poll(int64_t now,const std::string &wanted,const std::string &targets) {
    if(!reset(wanted)||wanted.empty()||targets.find('@')==std::string::npos||!api.string_new)return;
    static std::string checked;
    static int64_t retry=0;
    static int failures=0;
    if(checked!=wanted){checked=wanted;failures=0;retry=0;}
    if(now<retry)return;
    retry=now+(failures>8?15000:2000);
    auto klass=api.klass("TMPro.TMP_SpriteAsset");
    const auto findAll=find("UnityEngine.Resources","FindObjectsOfTypeAll","System.Type","UnityEngine.Object[]",true);
    const auto index=find("TMPro.TMP_SpriteAsset","GetSpriteIndexFromName","System.String","System.Int32");
    const auto block=find(texture_type,"SetPixels32","System.Int32,System.Int32,System.Int32,System.Int32,UnityEngine.Color32[],System.Int32","System.Void");
    auto apply=find(texture_type,"Apply","System.Boolean,System.Boolean","System.Void");
    if(!apply)apply=find(texture_type,"ApplyImpl","System.Boolean,System.Boolean","System.Void");
    if(!klass||!findAll||!index||!block||!apply){
        if(++failures==1)__android_log_print(ANDROID_LOG_INFO,"BybusMods",
            "inline status unavailable class=%d list=%d index=%d copy=%d apply=%d",
            !!klass,!!findAll,!!index,!!block,!!apply);
        return;
    }
    std::vector<Ref> names;
    for(size_t start=0;start<targets.size();) {
        auto end=targets.find(';',start);
        auto token=targets.substr(start,end==std::string::npos?end:end-start);
        if(!token.empty()&&token[0]=='@'&&token.size()>9) {
            auto name=token.substr(1,token.size()-9);
            if(limbus_skin::statusTarget(targets,name)) {
                auto key=pin(api.string_new(name.c_str()));
                if(key)names.push_back(key);
            }
        }
        if(end==std::string::npos)break;
        start=end+1;
    }
    if(names.empty()||names.size()>8)return;
    auto type=pin(api.type_object(api.class_type(klass)));if(!type)return;
    void *args[]={type->get()};
    auto all=pin(api.call(findAll,nullptr,args));if(!all)return;
    const int n=length(all->get());if(n<=0||n>512)return;
    int stage=0;
    for(int i=0;i<n;++i) {
        auto asset=pin(element(all->get(),i));
        if(!asset||api.object_class(asset->get())!=klass)continue;
        auto label=managed_json(api.call(get_name,asset->get()),48);
        if(label.find("\"New_BufIcon")!=0)continue;
        stage=std::max(stage,1);
        bool match=true;
        for(const auto &name:names){
            int32_t id=-1;void *query[]={name->get()};
            if(!api.value(index,asset->get(),id,query)||id<0){match=false;break;}
        }
        if(!match)continue;
        stage=2;
        auto original=pin(model_field(asset->get(),"spriteSheet","UnityEngine.Texture2D"));
        auto material=pin(get_ref(asset->get(),"get_material","UnityEngine.Material"));
        if(!original||!material||!alive(material)||!alive(original)||
           get_ref(material->get(),"get_mainTexture","UnityEngine.Texture")!=original->get())continue;
        stage=3;
        int32_t w=0,h=0;
        if(!get_int(original->get(),"get_width",w)||!get_int(original->get(),"get_height",h)||
           w<128||w>2048||h<128||h>2048||w*h>1024*1024)continue;
        std::vector<Change> changes;
        if(!slots(asset->get(),targets,w,h,changes)||changes.size()!=names.size())continue;
        stage=4;
        const bool reuse=alive(spare.copy)&&spare.original&&spare.original->get()==original->get()&&
            spare.asset && spare.asset->get()==asset->get() && spare.material && spare.material->get()==material->get();
        Texture scratch;
        if((!reuse||gpuCopy())&&!scratch.create(w,h))break;
        const auto &writeSurface=scratch.ref?scratch.ref:spare.copy;
        if(!readSheet(original,writeSurface,w,h))break;
        stage=5;
        int32_t mip=0;size_t applied=0;
        for(auto &item:changes) {
            auto data=colors(item.name);if(!data)break;
            Glyph &r=item.rect;
            void *write[]={&r.x,&r.y,&r.w,&r.h,data->get(),&mip};
            if(!api.perform(block,writeSurface->get(),write))break;
            ++applied;
        }
        if(applied!=changes.size())break;
        stage=6;
        if(ask("","portrait-generation")!=wanted||
            get_ref(material->get(),"get_mainTexture","UnityEngine.Texture")!=original->get()||
            !finishPixels(writeSurface))break;
        const auto display=reuse?spare.copy:writeSurface;
        if(!publishPixels(writeSurface,display))break;
        const bool bound=setTexture(material,display);
        if(!bound && get_ref(material->get(),"get_mainTexture","UnityEngine.Texture")!=display->get())break;
        if(!reuse){
            scratch.ref.reset();
            if(spare.copy)dispose(spare.copy);
        }
        spare={};
        current={asset,material,original,display,wanted};
        if(!bound) { current.generation.clear();reset({});break; }
        rebind(current,true);
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","inline status atlas applied count=%d reused=%d gpu=%d",int(applied),reuse,!!gpuCopy());
        return;
    }
    if(++failures<=5) __android_log_print(ANDROID_LOG_INFO,"BybusMods","inline status pending stage=%d",stage);
}
} // namespace inline_status
