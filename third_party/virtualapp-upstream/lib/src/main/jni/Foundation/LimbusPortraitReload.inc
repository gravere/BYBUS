// Included inside the auto-UI render namespace. Only this renderer owns Unity
// object calls. Never unload game bundles or mutate gameplay state.
namespace hot_portrait {
struct Rect {float x,y,w,h;};
struct V2 {float x,y;};
using Ref=limbus_managed::Ref;
struct Item {Ref image,original,sprite,texture; bool rawImage,directSprite;Ref owner,overlay;bool retired;size_t pixels;};
std::vector<Item> owned;
std::string generation;
int64_t next=0;
std::string last_trace;
thread_local std::string portrait_receipt_token;
std::string ask(const std::string &input,const char *kind) {
    bool report=std::string_view(kind)=="portrait-report";
    if(report&&portrait_receipt_token.empty())return {};
    const auto key=report?portrait_receipt_token+"|"+input:input;
    LimbusResourceJniScope jni;
    if(!jni.valid()||!nativeEngineClass)return {};
    auto m=jni.env->GetStaticMethodID(nativeEngineClass,"resolveLimbusModResource",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    if(!m||jni.env->ExceptionCheck())return {};
    auto a=jni.env->NewStringUTF(key.c_str()), b=jni.env->NewStringUTF(kind);
    if(!a||!b)return {};
    auto r=static_cast<jstring>(jni.env->CallStaticObjectMethod(nativeEngineClass,m,a,b));
    const std::string_view request(kind);
    const int limit=request=="portrait-targets"?65536:request=="skin-units"?8192:(request=="skin-poses"||request=="skin-clips")?65536:request=="skin-fx-index"?131072:(request=="skin-fx-spec"||request=="skin-effect")?8192:1024;
    if(!r||jni.env->ExceptionCheck()||jni.env->GetStringUTFLength(r)>limit)return {};
    auto v=jni.env->GetStringUTFChars(r,nullptr);
    if(!v)return {};
    std::string out=v;jni.env->ReleaseStringUTFChars(r,v);return out;
}
Method find(const char *type,const char *name,const char *args,const char *ret,bool st=false) {
    return api.method(api.klass(type),name,args,ret,st);
}
const char *image_type="UnityEngine.UI.Image";
const char *sprite_type="UnityEngine.Sprite";
const char *texture_type="UnityEngine.Texture2D";
bool named(const std::string &s) {
    if(s.size()<12||s.size()>42)return false;
    for(int i=0;i<5;++i)if(s[i]<'0'||s[i]>'9')return false;
    auto t=s.substr(5);
    return t=="_normal"||t=="_gacksung"||t=="_normal_info"||t=="_gacksung_info"||t=="_normal_profile"||t=="_gacksung_profile"||t=="_normal_profile_support_personality"||t=="_gacksung_profile_support_personality";
}
#include "LimbusSceneDetailReload.inc"
#include "LimbusStatusGlyphs.inc"
// These views keep an animated CG above the same owner's static image.
// Keep the image's native rect/mask, suppress only the exact linked CG
// while our replacement is bound, and restore it before releasing the lease.
// During asynchronous loads the Image or renderer can be reparented under
// a canvas or a pool. Component ownership is established by the field identity,
// never inferred from a shared atlas name or from a neighbouring object.
Ref visualOwner(void *target,const char *type,const char *name,const char *fieldType) {
    auto cls=api.klass(type);
    if(!target||!cls)return {};
    auto matches=[&](void *candidate){
        return candidate && ref_field(candidate,name,fieldType)==target;
    };
    auto t=limbus_managed::retain(api.gc,api.type_object(api.class_type(cls)));
    if(t&&(get_canvas||get_canvas_with_inactive)){
        bool inactive=false;
        void *args[]={t->get(),&inactive};
        auto owner=api.call(get_canvas?get_canvas:get_canvas_with_inactive,target,args);
        if(matches(owner))return limbus_managed::retain(api.gc,owner);
    }
    auto candidates=objects(cls);
    const int n=length(candidates);
    if(n<=0||n>96)return {};
    Ref matched;
    for(int i=0;i<n;i++){
        auto candidate=element(candidates,i);
        if(!matches(candidate))continue;
        if(matched)return {};
        matched=limbus_managed::retain(api.gc,candidate);
    }
    return matched;
}
void syncIllustration(Item &item,bool release) {
    auto &overlay=item.overlay;
    if(!item.owner&&!release){
        if(item.rawImage||!item.image)return;
        const char *types[]={"BattleUI.Information.UnitInformationLeftSideIllust",
                             "MainUI.MainLobbyPersonalityCard","MainUI.BattleResultUIPanel"};
        for(auto type:types){
            item.owner=visualOwner(item.image->get(),type,"img_illust",image_type);
            if(item.owner)break;
        }
        static int traces=0;
        if(traces<6){
            ++traces;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait owner=%d cg=%d",
                !!item.owner,item.owner&&ref_field(item.owner->get(),"_cgSpineObj","UnityEngine.GameObject")!=nullptr);
        }
    }
    if(!item.owner||!item.owner->get())return;
    auto owner=item.owner->get();
    if(ref_field(owner,"img_illust",image_type)!=item.image->get())return;
    auto cg=ref_field(owner,"_cgSpineObj","UnityEngine.GameObject");
    if(!cg||cg==api.call(get_game_object,item.image->get()))return;
    // The result illustration can acquire a different Spine instance after
    // the first fade frame. Never reactivate an instance no longer owned.
    if(overlay&&cg!=overlay->get()){
        if(release)return;
        overlay={};
    }
    auto self=find("UnityEngine.GameObject","get_activeSelf","","System.Boolean");
    auto toggle=find("UnityEngine.GameObject","SetActive","System.Boolean","System.Void");
    bool showing=false;
    if(!self||!toggle||!api.value(self,cg,showing))return;
    if(release&&!overlay)return;
    if(showing==release)return;
    auto transform=find("UnityEngine.GameObject","get_transform","","UnityEngine.Transform");
    auto node=transform?api.call(transform,cg):nullptr;
    // CG often lives outside the controller transform. Both bindings have
    // already been checked on the same controller. Do not hide an ancestor.
    if(!node||!instance_id||!transform_parent||owned_by(item.image->get(),node))return;
    void *args[]={&release};
    if(!api.perform(toggle,cg,args))return;
    if(!api.value(self,cg,showing)||showing!=release||(!release&&!live(item.image->get()))) {
        if(!release){bool undo=true;void *rev[]={&undo};api.perform(toggle,cg,rev);}
        return;
    }
    if(!release&&!overlay){
        overlay=limbus_managed::retain(api.gc,cg);
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait animated overlay suspended");
    }
}
// Image.overrideSprite survives a change of Image.sprite. In a recycled grid
// that can paint the previous sinner over the new source until the next scan.
// Only inspect our existing overrides (at most eight). Never enumerate UI or
// load images here, even during an input lease. The normal pass owns disposal.
Method cardSource=nullptr,cardOverride=nullptr,clearOverride=nullptr;
void releaseReusedCards(int64_t now) {
    static int64_t check=0;
    if(owned.empty()||now<check||!cardSource||!cardOverride||!clearOverride)return;
    check=now+32;
    for(auto &item:owned) {
        if(item.rawImage||item.directSprite||item.retired)continue;
        auto image=item.image->get();
        if(!image||api.call(cardSource,image)==item.original->get())continue;
        auto ours=item.sprite->get();
        if(ours&&api.call(cardOverride,image)==ours) {
            void *args[]={nullptr};
            if(!api.perform(clearOverride,image,args)||api.call(cardOverride,image)==ours)continue;
        }
        item.retired=true;
    }
}
// The result panel is populated while its CanvasGroup still has zero
// alpha. Observe just that field before uGUI rebuilds; do not run the
// inventory-wide portrait scan on each canvas callback.
struct ResultWatch {
    Ref operation,panel,root;
    int children=-1;
    int64_t until=0,probe=0,retry=0,transition=0;
} resultWatch;

void draw(int64_t now, const Ref &focus={},bool restoring=false) {
    if((!focus&&now<next)||(!restoring&&!limbus_mods::active()))return;
    if(!focus)next=now+1100;
    portrait_receipt_token=ask("","portrait-receipt-token");
    auto wanted=ask("","portrait-generation");
    if(focus&&(wanted.empty()||generation!=wanted))return;
    if(wanted.empty())resultWatch={};
    const auto targets=wanted.empty()?std::string{}:ask("","portrait-targets");
    const bool linkedStatuses=targets.find('@')!=std::string::npos;
    if(!focus)inline_status::poll(now,wanted,targets);
    std::string detail;
    if(!focus) {
        limbus_mods::StockCacheReadScope stock_source;
        detail=ask("","detail-portrait");
    }
    if(wanted.empty()&&owned.empty()&&detail.empty()&&!scene_detail::lease.gradient)return;
    // A battle may only opt into an explicit character profile portrait.
    // Detailed scene overrides and full-size backgrounds remain out of battle.
    auto battle=api.klass("BattleUI.Operation.NewOperationController");
    if(!battle||!active)return;
    const auto active_battles=focus?ObjectListPtr{}:objects(battle);
    if(!focus&&(!active_battles||!active_battles->array)){ask("busy","portrait-report");return;}
    const bool inBattle=focus||length(active_battles)>0;
    if(!focus&&inBattle&&!wanted.empty()){
        resultWatch.until=now+30000;
        auto controller=element(active_battles,0);
        if(controller&&(!resultWatch.operation||resultWatch.operation->get()!=controller))
            resultWatch.operation=limbus_managed::retain(api.gc,controller);
    }
    if(!inBattle)scene_detail::draw(detail);
    if(wanted.empty()&&owned.empty())return;
    auto source=find(image_type,"get_sprite","",sprite_type);
    auto over=find(image_type,"get_overrideSprite","",sprite_type);
    auto set=find(image_type,"set_overrideSprite",sprite_type,"System.Void");
    const char *raw_type="UnityEngine.UI.RawImage";
    auto raw_get=find(raw_type,"get_texture","","UnityEngine.Texture");
    auto raw_set=find(raw_type,"set_texture","UnityEngine.Texture","System.Void");
    cardSource=source;
    cardOverride=over;
    clearOverride=set;
    const bool direct=!over||!set;
    if(direct){over=source;set=find(image_type,"set_sprite",sprite_type,"System.Void");}
    const auto source_set=find(image_type,"set_sprite",sprite_type,"System.Void");
    auto destroy=find("UnityEngine.Object","Destroy","UnityEngine.Object","System.Void",true);
    auto getrect=find(sprite_type,"get_rect","","UnityEngine.Rect");
    auto getpivot=find(sprite_type,"get_pivot","","UnityEngine.Vector2");
    auto gettex=find(sprite_type,"get_texture","","UnityEngine.Texture2D");
    auto getwidth=find("UnityEngine.Texture","get_width","","System.Int32");
    auto getheight=find("UnityEngine.Texture","get_height","","System.Int32");
    auto packed=find(sprite_type,"get_packed","","System.Boolean");
    auto enabled=find("UnityEngine.Behaviour","get_isActiveAndEnabled","","System.Boolean");
    auto getppu=find(sprite_type,"get_pixelsPerUnit","","System.Single");
    auto ctor=find(texture_type,".ctor","System.Int32,System.Int32","System.Void");
    auto raw_ctor=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean","System.Void");
    auto raw_ctor_linear=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean,System.Boolean","System.Void");
    auto raw_upload=find(texture_type,"LoadRawTextureData","System.Byte[]","System.Void");
    auto raw_impl=find(texture_type,"LoadRawTextureDataImplArray","System.Byte[]","System.Boolean");
    auto apply=find(texture_type,"Apply","System.Boolean,System.Boolean","System.Void");
    if(!apply)apply=find(texture_type,"ApplyImpl","System.Boolean,System.Boolean","System.Void");
    const bool use_raw=(raw_ctor||raw_ctor_linear)&&(raw_upload||raw_impl)&&apply;
    auto read=find("System.IO.File","ReadAllBytes","System.String","System.Byte[]",true);
    auto load=find("UnityEngine.ImageConversion","LoadImage","UnityEngine.Texture2D,System.Byte[],System.Boolean","System.Boolean",true);
    auto short_load=find("UnityEngine.ImageConversion","LoadImage","UnityEngine.Texture2D,System.Byte[]","System.Boolean",true);
    auto create=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single",sprite_type,true);
    auto shorter=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2",sprite_type,true);
    auto longest=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean,UnityEngine.SecondarySpriteTexture[]",sprite_type,true);
    auto extended=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean",sprite_type,true);
    if(!source||!over||!set||!destroy||!getrect||!getpivot||!getppu||(!use_raw&&!ctor)||!read||(!use_raw&&!load&&!short_load)||(!create&&!extended&&!longest&&!shorter)||!get_name||!api.string_new) {
        ask("unsupported","portrait-report");
        __android_log_print(ANDROID_LOG_WARN,"BybusMods",
            "portrait unavailable: source=%d over=%d set=%d destroy=%d rect=%d pivot=%d ppu=%d tex=%d read=%d load=%d create=%d name=%d string=%d rawctor=%d upload=%d apply=%d",
            !!source,!!over,!!set,!!destroy,!!getrect,!!getpivot,!!getppu,!!ctor,!!read,!!(load||short_load),
            !!(create||extended||longest||shorter),!!get_name,!!api.string_new,!!(raw_ctor||raw_ctor_linear),!!(raw_upload||raw_impl),!!apply);
        next=now+10000;return;
    }
    auto dispose=[&](const Ref &object){if(object&&object->get()){void *a[]={object->get()};api.call(destroy,nullptr,a);}};
    for(auto it=owned.begin();it!=owned.end();) {
        auto object=it->image->get();
        if(focus&&object!=focus->get()){++it;continue;}
        if(it->rawImage&&(!raw_get||!raw_set)){++it;continue;}
        const auto getter=it->rawImage?raw_get:it->directSprite?source:over;
        const auto setter=it->rawImage?raw_set:it->directSprite?source_set:set;
        if(!getter||!setter){++it;continue;}
        auto replacement=it->rawImage?it->texture->get():it->sprite->get();
        bool replaced=object&&api.call(getter,object)==replacement;
        if(generation==wanted&&replaced&&(it->rawImage||it->directSprite||api.call(source,object)==it->original->get())&&
           (it->owner&&resultWatch.panel&&it->owner->get()==resultWatch.panel->get()?live(object):visible(object))) {
            if(it->owner)syncIllustration(*it,false);
            ++it;continue;
        }
        if(replaced) {
            void *args[]={(it->rawImage||it->directSprite)?it->original->get():nullptr};
            if(!api.perform(setter,object,args)||api.call(getter,object)==replacement){++it;continue;}
            ask("restored","portrait-report");
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait original restored");
        }
        if(it->overlay)syncIllustration(*it,true);
        dispose(it->sprite);dispose(it->texture);
        it=owned.erase(it);
    }
    if(generation!=wanted&&!owned.empty())return;
    generation=wanted;
    // Keep the previous worst-case pixel budget, not the previous eight-card limit.
    constexpr size_t maxPixels=8u*2100000u, maxItems=32;
    size_t resident=0;
    for(const auto &item:owned)resident+=item.pixels;
    if(wanted.empty()||owned.size()>=maxItems||resident>=maxPixels)return;
    bool diagnosed=false;
    auto images=focus?ObjectListPtr{}:objects(api.klass(image_type));
    int candidates=0, matched=0, hidden=0, geometry=0, occupied=0;
    std::string seen, lookups, stage, inline_trace;
    auto put_stage=[&](const std::string &v){if(stage.size()<110&&stage.find(v)==std::string::npos)stage+=" "+v;};
    auto asset_name=[&](void *object) {
        auto encoded=managed_json(api.call(get_name,object),48);
        return encoded.substr(1,encoded.size()-2);
    };
    auto rawImages=!focus&&raw_get&&raw_set?objects(api.klass(raw_type)):ObjectListPtr{};
    auto texture_class=api.klass(texture_type);
    auto image_class=api.klass(image_type);
    auto raw_class=api.klass(raw_type);
    for(int i=0,n=focus?1:length(images),limit=n+length(rawImages);i<limit&&owned.size()<maxItems;++i) {
        const bool rawImage=i>=n;
        auto image=focus?focus:limbus_managed::retain(api.gc,element(rawImage?rawImages:images,rawImage?i-n:i));
        if(!image)continue;
        const auto klass=api.object_class(image->get());
        const auto target_class=rawImage?raw_class:image_class;
        if(klass!=target_class&&(!api.assignable||!api.assignable(target_class,klass)))continue;
        auto original=limbus_managed::retain(api.gc,api.call(rawImage?raw_get:source,image->get()));
        if(!original)continue;
        auto base_texture=rawImage?original:gettex?limbus_managed::retain(api.gc,api.call(gettex,original->get())):Ref{};
        if(rawImage&&(!base_texture||api.object_class(base_texture->get())!=texture_class))continue;
        auto name=base_texture?asset_name(base_texture->get()):std::string();
        if(!rawImage&&!named(name))name=asset_name(original->get());
        // Only full, named status sprites proven by the activated generation.
        // Stock effect textures and generic off/on icons are separate resources.
        const bool statusIcon=linkedStatuses && !focus && !rawImage && !name.empty() && name.size()<=64 &&
            limbus_skin::statusTarget(targets,name) && base_texture &&
            asset_name(base_texture->get())==name;
        if(!statusIcon&&!named(name))continue;
        // Inspect only the known personality detail image. Record the actual
        // renderer input even when the asset is not in the submitted Mod.
        auto hierarchy=path(image->get());
        const bool inline_illustration=hierarchy.find("[Script]UnitInformationController_Renewal")!=std::string::npos&&
            hierarchy.find("[Script]LeftSidePersonalityIllust")!=std::string::npos&&
            hierarchy.find("[Mask]Illust")!=std::string::npos&&hierarchy.find("[Image]Illust")!=std::string::npos;
        if(inline_illustration&&inline_trace.size()<350){
            auto src_name=asset_name(original->get());
            auto tex_name=base_texture?asset_name(base_texture->get()):std::string();
            auto printable=[](const std::string &v){return named(v)?v:(v.empty()?"none":"unqualified");};
            auto main_get=find(rawImage?raw_type:image_type,"get_mainTexture","","UnityEngine.Texture");
            auto effective=main_get?limbus_managed::retain(api.gc,api.call(main_get,image->get())):Ref{};
            const auto effective_name=effective?asset_name(effective->get()):std::string();
            inline_trace+=" inline:"+(rawImage?std::string("raw"):std::string("sprite"))+
                " src="+printable(src_name)+" tex="+printable(tex_name)+" main="+printable(effective_name)+
                " visible="+std::to_string(visible(image->get()));
        }
        ++candidates;
        bool targeted=targets.find(name+":")!=std::string::npos;
        if(targeted)put_stage(name);
        if(seen.size()<1200&&seen.find(name)==std::string::npos)seen+=" "+name;
        const bool boundResult=focus&&resultWatch.panel&&
            ref_field(resultWatch.panel->get(),"img_illust",image_type)==image->get();
        if(focus&&(!boundResult||!targeted||(name.size()!=14&&name.size()!=12)))continue;
        bool rendering=true;
        if((enabled&&(!api.value(enabled,image->get(),rendering)||!rendering))||
           !(boundResult?live(image->get()):visible(image->get()))){++hidden;if(targeted)put_stage("hidden");continue;}
        if(!rawImage&&api.call(over,image->get())!=original->get()){++occupied;if(targeted)put_stage("occupied");continue;}
        const bool profile=name.find("_profile")!=std::string::npos;
        // The result panel is outside live combat but its path contains
        // "Battle". Authorize only its bound character illustration.
        const bool result=boundResult||(!rawImage&&targeted&&(name.size()==14||name.size()==12)&&
            hierarchy.find("Battle")!=std::string::npos&&
            visualOwner(image->get(),"MainUI.BattleResultUIPanel","img_illust",image_type));
        if(hierarchy.empty()||(!result&&(inBattle||hierarchy.find("Battle")!=std::string::npos)&&(!statusIcon && (!profile||!targeted)))){
            if(lookups.size()<1000)lookups+=" "+name+":scene";
            if(targeted)put_stage("scene");
            continue;
        }
        Rect rect{}; V2 pivot{}; float ppu=0; bool atlased=false;
        if(!rawImage&&(!api.value(getrect,original->get(),rect)||!api.value(getpivot,original->get(),pivot)||
           !api.value(getppu,original->get(),ppu)||!(ppu>0&&ppu<10000)||
           !(rect.w>0&&rect.w<=2048&&rect.h>0&&rect.h<=2048)||
           (packed&&(!api.value(packed,original->get(),atlased)||atlased)))){++geometry;if(targeted)put_stage("geometry");continue;}
        int w=static_cast<int>(rect.w),h=static_cast<int>(rect.h);
        bool full_texture=false;
        if(base_texture&&getwidth&&getheight&&asset_name(base_texture->get())==name) {
            int tw=0,th=0;
            full_texture=api.value(getwidth,base_texture->get(),tw)&&api.value(getheight,base_texture->get(),th);
            if(full_texture){w=tw;h=th;}
        }
        if(!full_texture&&(rawImage||w!=rect.w||h!=rect.h||rect.x!=0||rect.y!=0)){++geometry;if(targeted)put_stage("geometry");continue;}
        if(w<32||w>2048||h<32||h>2048||(!rawImage&&
           !(rect.x>=0&&rect.y>=0&&rect.x+rect.w<=w&&rect.y+rect.h<=h&&
             pivot.x>=0&&pivot.x<=rect.w&&pivot.y>=0&&pivot.y<=rect.h))){++geometry;if(targeted)put_stage("geometry");continue;}
        if(statusIcon && (w!=128||h!=128||rect.w!=128.f||rect.h!=128.f||rect.x!=0||rect.y!=0))continue;
        auto query=name+":"+std::to_string(w)+":"+std::to_string(h);
        if(lookups.size()<1000&&lookups.find(query)==std::string::npos)lookups+=" "+query;
        const size_t pixels=size_t(w)*h;
        if(pixels>maxPixels-resident)continue;
        std::string png;
        bool raw=use_raw;
        if(targeted) {
            // Otherwise hashing this original from the guest recursively reads the
            // selected patch through BYBUS's own cosmetic overlay.
            limbus_mods::StockCacheReadScope original_source;
            png=ask(query,raw?(ctor&&(load||short_load)?"portrait-cached":"portrait-raw"):"portrait-reload");
            if(raw&&png.empty()&&ctor&&(load||short_load)) {
                raw=false;
                png=ask(query,"portrait-reload");
            }
        }
        if(targeted)put_stage(std::to_string(w)+"x"+std::to_string(h)+(png.empty()?"-reject":"-bound"));
        if(png.empty())continue;
        ++matched;
        if(ask("","portrait-generation")!=wanted)return;
        auto filename=limbus_managed::retain(api.gc,api.string_new(png.c_str()));
        if(!filename)continue;
        void *file_args[]={filename->get()};
        auto bytes=limbus_managed::retain(api.gc,api.call(read,nullptr,file_args));
        if(!bytes){diagnosed=true;ask("decode","portrait-report");continue;}
        auto texture=limbus_managed::retain(api.gc,api.object_new(api.klass(texture_type)));
        int32_t rgba32=4;bool no_mips=false;
        void *size[]={&w,&h,&rgba32,&no_mips,&no_mips};
        if(!texture||!api.perform(raw?(raw_ctor?raw_ctor:raw_ctor_linear):ctor,texture->get(),size))continue;
        bool mark=true,decoded=false;
        if(raw) {
            void *upload_args[]={bytes->get()},*apply_args[]={&no_mips,&mark};
            int32_t count=0;bool accepted=false;
            if(api.value(array_length,bytes->get(),count)&&count==w*h*4) {
                if(raw_upload)accepted=api.perform(raw_upload,texture->get(),upload_args);
                else if(!api.value(raw_impl,texture->get(),accepted,upload_args))accepted=false;
            }
            decoded=accepted&&api.perform(apply,texture->get(),apply_args);
        } else {
            void *args[]={texture->get(),bytes->get(),&mark};
            if(!api.value(load?load:short_load,nullptr,decoded,args))decoded=false;
        }
        if(!decoded){diagnosed=true;ask("decode","portrait-report");dispose(texture);continue;}
        if(rawImage) {
            void *args[]={texture->get()};
            if(!api.perform(raw_set,image->get(),args)||api.call(raw_get,image->get())!=texture->get()){
                dispose(texture);continue;
            }
            owned.push_back({image,original,{},texture,true,false,{},{},false,pixels});
            resident+=pixels;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait RawImage reloaded name=%s",name.c_str());
            continue;
        }
        pivot.x/=rect.w;pivot.y/=rect.h;
        uint32_t extrude=0;int32_t mesh=0;float border[4]={};bool fallback=false;
        void *create_args[]={texture->get(),&rect,&pivot,&ppu,&extrude,&mesh,border,&fallback,nullptr};
        auto replacement=limbus_managed::retain(api.gc,api.call(longest?longest:extended?extended:create?create:shorter,nullptr,create_args));
        if(!replacement){dispose(texture);continue;}
        // The inline portrait controller can use Image.sprite as its animation
        // input independently of uGUI's overrideSprite. Change only this
        // qualified component's source; retain and restore it on disable.
        const bool inline_cg=source_set&&inline_illustration;
        const bool source_mode=!statusIcon&&(direct||inline_cg);
        auto selected_get=source_mode?source:over;
        auto selected_set=source_mode?source_set:set;
        void *sprite_arg[]={replacement->get()};
        if(!selected_set||!api.perform(selected_set,image->get(),sprite_arg)||api.call(selected_get,image->get())!=replacement->get()){
            dispose(replacement);dispose(texture);continue;
        }
        owned.push_back({image,original,replacement,texture,false,source_mode,{},{},false,pixels});
        resident+=pixels;
        if(boundResult)owned.back().owner=resultWatch.panel;
        if(!statusIcon&&(result||!inBattle)&&(name.size()==14||name.size()==12))syncIllustration(owned.back(),false);
        if(result)__android_log_print(ANDROID_LOG_INFO,"BybusMods","result-art early=%d visible=%d",int(boundResult),int(visible(image->get())));
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait reloaded name=%s mode=%s",name.c_str(),source_mode?"source":"override");
    }
    if(focus&&!matched)return;
    if(owned.empty()) {
        auto trace="images="+std::to_string(length(images))+" raw="+std::to_string(length(rawImages))+" named="+std::to_string(candidates)+
            " match="+std::to_string(matched)+" hidden="+std::to_string(hidden)+
            " geometry="+std::to_string(geometry)+" occupied="+std::to_string(occupied)+seen+" requests="+lookups+inline_trace;
        if(trace!=last_trace) {
            last_trace=trace;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","portrait scan %s",trace.c_str());
        }
    }
    if(!owned.empty())ask("applied","portrait-report");
    else if(!stage.empty())ask("diag:"+stage+(diagnosed?" decode":"")+" / "+targets.substr(0,45),"portrait-report");
    else if(!diagnosed)ask("diag:no UI match / "+targets.substr(0,45),"portrait-report");
}
// Hold at most one exact, typed result owner. The panel may already be
// pooled (inactive) or be instantiated on scene change. A changed child
// count and destruction of a battle controller are inexpensive wakeups.
void beforeCanvas(int64_t now) {
    auto &w=resultWatch;
    if(!w.until)return;
    if(now>=w.until||generation.empty()||!limbus_mods::active()){
        w={};return;
    }
    if(!cardSource||!cardOverride||!get_game_object||!active)return;
    static const auto count=find("UnityEngine.Transform","get_childCount","","System.Int32");
    static const auto locate=find("UnityEngine.GameObject","Find","System.String","UnityEngine.GameObject",true);
    static const auto transform=find("UnityEngine.GameObject","get_transform","","UnityEngine.Transform");
    if(w.operation&&(!w.operation->get()||!api.call(get_game_object,w.operation->get()))){
        w.operation={};w.probe=0;w.transition=now+4000;
    }
    if(w.panel&&(!w.panel->get()||!api.call(get_game_object,w.panel->get()))){
        w.panel={};w.probe=0;
    }
    if(!w.panel){
        int n=0;
        if(w.root&&(!w.root->get()||!api.value(count,w.root->get(),n))){
            w.root={};w.probe=0;w.children=-1;
        }
        if(w.root&&w.children!=n){w.children=n;w.probe=0;}
        if(now<w.probe)return;
        w.probe=now+(now<w.transition?64:550);
        if(!w.root&&count&&locate&&transform&&api.string_new){
            auto pathName=limbus_managed::retain(api.gc,api.string_new("[Canvas]RatioMainUI/[Rect]PanelRoot"));
            if(pathName){
                void *args[]={pathName->get()};
                auto go=limbus_managed::retain(api.gc,api.call(locate,nullptr,args));
                if(go)w.root=limbus_managed::retain(api.gc,api.call(transform,go->get()));
            }
        }
        auto cls=api.klass("MainUI.BattleResultUIPanel");
        if(!cls)return;
        auto panels=objects(cls,true);
        const auto size=length(panels);
        if(size<1||size>8)return;
        for(int i=0;i<size;i++){
            auto p=element(panels,i);
            if(!p||(size!=1&&!live(p)))continue;
            if(w.panel){w.panel={};return;}
            w.panel=limbus_managed::retain(api.gc,p);
        }
        w.retry=0;
    }
    if(!w.panel||!w.panel->get()||!live(w.panel->get()))return;
    auto image=ref_field(w.panel->get(),"img_illust",image_type);
    if(!image||!live(image))return;
    auto original=api.call(cardSource,image);
    if(!original)return;
    for(auto &item:owned)if(!item.retired&&!item.rawImage&&item.image->get()==image &&
        api.call(cardOverride,image)==item.sprite->get()&&
        (item.directSprite||item.original->get()==original)){
        // Spine may be enabled by the asynchronous CG load after assignment.
        if(item.owner&&item.owner->get()==w.panel->get())syncIllustration(item,false);
        return;
    }
    if(now<w.retry)return;
    w.retry=now+100;
    auto focus=limbus_managed::retain(api.gc,image);
    if(focus)draw(now,focus);
}
}
