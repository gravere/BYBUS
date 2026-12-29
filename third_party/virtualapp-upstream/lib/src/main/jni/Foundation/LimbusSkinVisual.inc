// Presentation only. No changes to controller, skill data, animation timing, shared
// materials or the underlying bundle. Only sprites on a confirmed owner can opt in.
namespace skin_visual {
using hot_portrait::find;
using hot_portrait::ask;
using hot_portrait::Rect;
using hot_portrait::V2;
using limbus_managed::Ref;
using hot_portrait::texture_type;
using hot_portrait::sprite_type;
const char *renderer="UnityEngine.SpriteRenderer";
const char *material="UnityEngine.Material";
std::string nameOf(const Ref &v) {
    if(!v||!get_name)return {};
    auto text=managed_json(api.call(get_name,v->get()),160);
    if(text.size()<3||text.front()!='"'||text.back()!='"')return {};
    return text.substr(1,text.size()-2);
}
std::vector<std::string> split(const std::string &line,char delim='|'){
    std::vector<std::string> result;
    std::istringstream is(line);
    std::string item;
    while(std::getline(is,item,delim))result.push_back(item);
    return result;
}
Ref keep(void *value){return limbus_managed::retain(api.gc,value);}
struct Lease {
    Ref component,original,replacement,image;
    Method read,write;
    std::vector<Ref> loop;
    int64_t started,cycle;
    Ref child,display,owner,skin,mesh;
    bool hiddenMesh,hiddenBody;
    std::string cacheKey;
    size_t bytes;
    float unitScale;
    float localX,localY;
    bool flipped;
    bool layered;
    std::vector<Ref> materialImages;
    float axisX,axisY;
    bool importedGeometry;
    std::string motionKey;
    bool expired;
    uint8_t missedClock;
    bool retired; // pending release from an older resource generation
    bool bodyPose; // prepared whole body, not an imported signed transform
    bool idlePose;
    float plantedBottom;
    struct Trail { Ref sources; int slot=-1; int64_t check=0; } trail;
};
struct Api {
    Method sprite=find(renderer,"get_sprite","",sprite_type),setSprite=find(renderer,"set_sprite",sprite_type,"System.Void");
    Method texture=find(sprite_type,"get_texture","",texture_type);
    Method rect=find(sprite_type,"get_rect","","UnityEngine.Rect"),pivot=find(sprite_type,"get_pivot","","UnityEngine.Vector2");
    Method ppu=find(sprite_type,"get_pixelsPerUnit","","System.Single");
    Method create=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single",sprite_type,true);
    Method extended=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean",sprite_type,true);
    Method full=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean,UnityEngine.SecondarySpriteTexture[]",sprite_type,true);
    Method read=find("System.IO.File","ReadAllBytes","System.String","System.Byte[]",true);
    Method ctor=find(texture_type,".ctor","System.Int32,System.Int32","System.Void");
    Method load=find("UnityEngine.ImageConversion","LoadImage","UnityEngine.Texture2D,System.Byte[],System.Boolean","System.Boolean",true);
    Method brief=find("UnityEngine.ImageConversion","LoadImage","UnityEngine.Texture2D,System.Byte[]","System.Boolean",true);
    Method width=find("UnityEngine.Texture","get_width","","System.Int32");
    Method height=find("UnityEngine.Texture","get_height","","System.Int32");
    Method destroy=find("UnityEngine.Object","Destroy","UnityEngine.Object","System.Void",true);
    Method shared=find("UnityEngine.Renderer","get_sharedMaterial","",material);
    Method bind=find("UnityEngine.Renderer","set_sharedMaterial",material,"System.Void");
    Method copy=find(material,".ctor",material,"System.Void");
    Method prop=find(material,"HasProperty","System.String","System.Boolean");
    Method color=find(material,"SetColor","System.String,UnityEngine.Color","System.Void");
    Method scalar=find(material,"SetFloat","System.String,System.Single","System.Void");
    Method originalImage=find(material,"get_mainTexture","","UnityEngine.Texture");
    Method setTexture=find(material,"SetTexture","System.String,UnityEngine.Texture","System.Void");
    Method setImage=find(material,"set_mainTexture","UnityEngine.Texture","System.Void");
    void dispose(const Ref &v){
        if(!v||!destroy)return;
        void *args[]={v->get()};api.call(destroy,nullptr,args);
    }
    Method rawCtor=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean","System.Void");
    Method rawLinear=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean,System.Boolean","System.Void");
    Method upload=find(texture_type,"LoadRawTextureData","System.Byte[]","System.Void");
    Method impl=find(texture_type,"LoadRawTextureDataImplArray","System.Byte[]","System.Boolean");
    Method apply=find(texture_type,"Apply","System.Boolean,System.Boolean","System.Void");
    Method applyImpl=find(texture_type,"ApplyImpl","System.Boolean,System.Boolean","System.Void");
    Method shorter=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2",sprite_type,true);
    Method directUpload=find(texture_type,"LoadRawTextureData","System.IntPtr,System.Int32","System.Void");
    Ref fromPng(const std::string &file,int w,int h) {
        limbus_skin::DecodedPng data;
        if(!directUpload || !data.decode(file,w,h))return {};
        auto image=keep(api.object_new(api.klass(texture_type)));
        int32_t rgba=4;bool mip=false,discard=true;
        void *size[]={&w,&h,&rgba,&mip,&mip};
        if(!image||!api.perform(rawCtor?rawCtor:rawLinear,image->get(),size))return {};
        void *ptr=data.rgba.get(),*args[]={&ptr,&data.size},*finish[]={&mip,&discard};
        if(api.perform(directUpload,image->get(),args) && api.perform(apply?apply:applyImpl,image->get(),finish))return image;
        dispose(image);return {};
    }
    Ref decode(const std::string &file,int &w,int &h,bool prepared=false) {
        if(!read||!destroy||!api.string_new||file.empty())return {};
        const bool canRaw=(rawCtor||rawLinear)&&(upload||impl)&&(apply||applyImpl);
        if((prepared&&canRaw)||!ctor||(!load&&!brief)||!width||!height) {
            if(!canRaw)return {};
            const auto base=file.substr(file.rfind('/')+1);
            const auto dir=file.substr(0,file.rfind('/')+1);
            auto fields=split(ask(base,prepared&&directUpload?"skin-pixels":"skin-raw"));
            if(fields.size()==3 && fields[0]==file && !dir.empty() && base.size()>=10 &&
                base.compare(0,5,"skin-")==0 && base.compare(base.size()-4,4,".png")==0) {
                w=atoi(fields[1].c_str());h=atoi(fields[2].c_str());
                auto decoded=fromPng(file,w,h);
                static unsigned pngCount=0;
                if(pngCount<8) {
                    ++pngCount;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","on-demand motion pixels %dx%d direct=%d",w,h,!!decoded);
                }
                if(decoded)return decoded;
                // No native decoder on older devices. The fallback is still
                // at source resolution, never a lower-detail neighbour.
                fields=split(ask(base,"skin-raw"));
            }
            if(fields.size()!=3 || dir.empty() || fields[0].find('/',dir.size())!=std::string::npos ||
               fields[0].size()<dir.size()+12 || fields[0].substr(fields[0].size()-5)!=".rgba")return {};
            const bool temporary=fields[0].compare(0,dir.size()+7,dir+".frame-")==0;
            if(!temporary&&fields[0].compare(0,dir.size()+8,dir+".visual-")!=0)return {};
            auto filename=keep(api.string_new(fields[0].c_str()));
            if(!filename)return {};
            void *args[]={filename->get()};
            auto bytes=keep(api.call(read,nullptr,args));
            if(temporary)unlink(fields[0].c_str());
            w=atoi(fields[1].c_str());h=atoi(fields[2].c_str());
            int32_t count=0,rgba=4;bool mip=false,discard=true,ok=false;
            if(!bytes||w<1||w>4096||h<1||h>4096||w*h>4194304||
               !api.value(array_length,bytes->get(),count)||count!=w*h*4)return {};
            auto image=keep(api.object_new(api.klass(texture_type)));
            void *size[]={&w,&h,&rgba,&mip,&mip};
            if(!image||!api.perform(rawCtor?rawCtor:rawLinear,image->get(),size))return {};
            void *data[]={bytes->get()},*finish[]={&mip,&discard};
            if(upload)ok=api.perform(upload,image->get(),data);
            else if(!api.value(impl,image->get(),ok,data))ok=false;
            if(ok&&api.perform(apply?apply:applyImpl,image->get(),finish))return image;
            dispose(image);return {};
        }
        auto fileName=keep(api.string_new(file.c_str()));
        if(!fileName)return {};
        void *args[]={fileName->get()};
        auto bytes=keep(api.call(read,nullptr,args));
        if(!bytes)return {};
        auto image=keep(api.object_new(api.klass(texture_type)));
        int initial=2;void *size[]={&initial,&initial};
        if(!image||!api.perform(ctor,image->get(),size))return {};
        bool discard=true,ok=false;
        void *decodeArgs[]={image->get(),bytes->get(),&discard};
        if(!api.value(load?load:brief,nullptr,ok,decodeArgs)||!ok||
           !api.value(width,image->get(),w)||!api.value(height,image->get(),h)||
           w<1||h<1||w>4096||h>4096||w*h>8388608){dispose(image);return {};}
        return image;
    }
    // An Animator can key SpriteRenderer.sprite every Update, even when it keeps
    // the very same idle sprite. Give presentation its own child transform. Keep
    // reading the stock renderer to follow the exact clip, visibility and pose.
    Method gameCtor=find("UnityEngine.GameObject",".ctor","System.String","System.Void");
    Method emptyCtor=find("UnityEngine.GameObject",".ctor","","System.Void");
    Method transform=find("UnityEngine.GameObject","get_transform","","UnityEngine.Transform");
    Method parent=find("UnityEngine.Transform","SetParent","UnityEngine.Transform,System.Boolean","System.Void");
    Method add=find("UnityEngine.GameObject","AddComponent","System.Type","UnityEngine.Component");
    Method layer=find("UnityEngine.GameObject","get_layer","","System.Int32");
    Method setLayer=find("UnityEngine.GameObject","set_layer","System.Int32","System.Void");
    Method enabled=find("UnityEngine.Renderer","get_enabled","","System.Boolean");
    Method setEnabled=find("UnityEngine.Renderer","set_enabled","System.Boolean","System.Void");
    Method order=find("UnityEngine.Renderer","get_sortingOrder","","System.Int32");
    Method setOrder=find("UnityEngine.Renderer","set_sortingOrder","System.Int32","System.Void");
    Method sorting=find("UnityEngine.Renderer","get_sortingLayerID","","System.Int32");
    Method setSorting=find("UnityEngine.Renderer","set_sortingLayerID","System.Int32","System.Void");
    Method tint=find(renderer,"get_color","","UnityEngine.Color");
    Method setTint=find(renderer,"set_color","UnityEngine.Color","System.Void");
    Method mirror=find(renderer,"get_flipX","","System.Boolean");
    Method setMirror=find(renderer,"set_flipX","System.Boolean","System.Void");
    template<class T> bool sync(Method read,Method write,void *src,void *dst) {
        T value{},prior{};
        if(!read||!write||!api.value(read,src,value))return false;
        if(api.value(read,dst,prior)&&std::memcmp(&value,&prior,sizeof(T))==0)return true;
        void *args[]={&value};return api.perform(write,dst,args);
    }
    bool show(void *renderer,bool value) {
        bool after=!value;void *args[]={&value};
        return api.perform(setEnabled,renderer,args)&&api.value(enabled,renderer,after)&&after==value;
    }
    Method spineMesh=find("CharacterSpineSkin","GetMeshRenderer","","UnityEngine.MeshRenderer");
    Method forced=find("UnityEngine.Renderer","get_forceRenderingOff","","System.Boolean");
    Method setForced=find("UnityEngine.Renderer","set_forceRenderingOff","System.Boolean","System.Void");
    bool hide(Ref &target, bool value) {
        if(!target||!target->get()||!forced||!setForced)return false;
        bool old=false;void *args[]={&value};
        return api.value(forced,target->get(),old)&&(old==value||
            (api.perform(setForced,target->get(),args)&&api.value(forced,target->get(),old)&&value==old));
    }
    // The base SpriteRenderer is still animated on Spine-backed identities,
    // but can be hidden. Follow the exact presentation owner, never a sibling
    // located by atlas alone. No calls to change the character's motion.
    // With split frames the main renderer is an empty root. Only a body layer
    // inside that very appearance may follow its live skeleton. A weapon layer,
    // even on the same atlas, must never take ownership of the mesh.
    Ref layeredOwner(void *component) {
        auto cls=api.klass("SD.CharacterAppearance");
        if(!component||!cls||(!get_canvas&&!get_canvas_with_inactive))return {};
        auto type=keep(api.type_object(api.class_type(cls)));
        if(!type)return {};
        bool inactive=false;
        void *args[]={type->get(),&inactive};
        auto owner=keep(api.call(get_canvas?get_canvas:get_canvas_with_inactive,component,args));
        if(!owner||!live(owner->get()))return {};
        auto main=ref_field(owner->get(),"sprenderer_charactermotion",renderer);
        if(!main||main==component||api.call(sprite,main))return {};
        return owner;
    }
    Ref activeMesh(Lease &l) {
        const auto name=nameOf(l.original);
        if(limbus_skin::layeredBody(name)){
            l.owner=layeredOwner(l.component->get());
            l.layered=!!l.owner;
        }
        if(!l.owner)l.owner=hot_portrait::visualOwner(l.component->get(),"SD.CharacterAppearance",
                                          "sprenderer_charactermotion",renderer);
        if(!l.owner)return {};
        l.skin=keep(ref_field(l.owner->get(),"_currentSpineSkin","CharacterSpineSkin"));
        if(!l.skin)return {};
        auto mesh=meshOf(l.skin);
        bool hidden=false,showing=false;
        if(!mesh||!live(mesh->get())||(forced&&(!api.value(forced,mesh->get(),hidden)||hidden))||
           !api.value(enabled,mesh->get(),showing)||!showing)return {};
        return mesh;
    }
    Ref meshOf(const Ref &skin) {
        auto mesh=keep(ref_field(skin->get(),"_spine_renderer","UnityEngine.MeshRenderer"));
        if(!mesh&&spineMesh)mesh=keep(api.call(spineMesh,skin->get()));
        return mesh;
    }
    bool layerMatches(const Lease &l) {
        auto parent=layeredOwner(l.component->get());
        return parent&&parent->get()==l.owner->get();
    }
    bool currentSkin(const Lease &l) {
        if(!l.mesh||!l.owner||!l.skin||!live(l.mesh->get()))return false;
        // Some appearances swap the renderer while retaining their skin.
        auto mesh=meshOf(l.skin);
        return mesh&&mesh->get()==l.mesh->get()&&
            (l.layered ? layerMatches(l) :
                ref_field(l.owner->get(),"sprenderer_charactermotion",renderer)==l.component->get())&&
            ref_field(l.owner->get(),"_currentSpineSkin","CharacterSpineSkin")==l.skin->get();
    }
    // The duel-win timeline snapshots its own SpriteRenderer array. Hiding
    // the Animator's renderer alone cannot change those delayed silhouettes.
    Method putTrail=find("System.Array","SetValue","System.Object,System.Int32","System.Void");
    bool replaceTrail(void *list,int slot,void *from,void *to) {
        return list&&putTrail&&limbus_skin::swapTrailSource(length(list),slot,from,to,
            [list](int i){return element(list,i);},
            [&](int i,void *value){void *args[]={value,&i};return api.perform(putTrail,list,args);});
    }
    void releaseTrail(Lease &l) {
        auto &trail=l.trail;
        if(trail.sources&&l.display&&l.component)
            replaceTrail(trail.sources->get(),trail.slot,l.display->get(),l.component->get());
        trail={};
    }
    void syncTrail(Lease &l) {
        if(!putTrail||!l.owner||l.layered||!l.bodyPose||!l.hiddenBody)return;
        auto &trail=l.trail;
        const auto now=millis();
        if(now<trail.check)return;
        auto owner=l.owner->get(),body=l.component->get(),display=l.display->get();
        auto effect=ref_field(owner,"_appearanceTrail","CharacterAppearanceTrail");
        void *list=nullptr;
        if(effect&&ref_field(effect,"_appearance","SD.CharacterAppearance")==owner&&
           ref_field(owner,"sprenderer_charactermotion",renderer)==body) {
            list=ref_field(effect,"_sourceRenderers","UnityEngine.SpriteRenderer[]");
            if(!list)list=ref_field(effect,"_sourceRenderers","UnityEngine.Renderer[]");
        }
        if(trail.sources&&list&&trail.sources->get()==list&&element(list,trail.slot)==display){
            trail.check=now+250;return;
        }
        releaseTrail(l);
        trail.check=now+250;
        const int slot=list?limbus_skin::trailSlot(length(list),body,display,
            [list](int i){return element(list,i);}):-1;
        if(slot<0){
            // Log each qualification failure at most once, without asset names.
            static unsigned reasons=0;
            const unsigned flag=!effect?1u:!list?2u:4u;
            if(!(reasons&flag)){
                reasons|=flag;
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-trail skip=%u",flag);
            }
            return;
        }
        auto hold=keep(list);
        if(!hold)return;
        if(!replaceTrail(list,slot,body,display)){
            // Do not leave a write in place if Unity rejected the readback.
            replaceTrail(list,slot,display,body);
            static bool failed=false;
            if(!failed)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-trail skip=8");
            failed=true;
            return;
        }
        trail.sources=std::move(hold);
        trail.slot=slot;
        static unsigned reported=0;
        if(reported++<3)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-trail source=display verified=1");
    }
    void reveal(Lease &l) {
        releaseTrail(l);
        if(l.hiddenBody)hide(l.component,false);
        if(l.hiddenMesh)hide(l.mesh,false);
        l.hiddenBody=l.hiddenMesh=false;
    }
    Method onScreen=find("UnityEngine.Renderer","get_isVisible","","System.Boolean");
    Method localPosition=find("UnityEngine.Transform","get_localPosition","","UnityEngine.Vector3");
    Method setLocalPosition=find("UnityEngine.Transform","set_localPosition","UnityEngine.Vector3","System.Void");
    Method opacity=find("CharacterSpineSkin","get_TransparencyAlpha","","System.Single");
    // Valid only within one render callback. Never retain a renderer from
    // another owner, hidden actor, or selection generation.
    struct Surface { Ref component,child,display; };
    std::vector<Surface> handoffs;
    uint32_t handovers=0,blanks=0,preloaded=0,consumed=0,slowest=0;
    std::map<std::string,bool> warm;
    void retireSurfaces(){
        for(auto &s:handoffs){show(s.display->get(),false);dispose(s.child);}
        handoffs.clear();
    }
    bool follow(Lease &l) {
        struct Color {float r,g,b,a;};
        auto src=l.component->get(),dst=l.display->get();
        if(!src||!dst||!live(dst))return false;
        if(l.mesh&&!currentSkin(l))return false;
        // The same idle Sprite can survive a switch between 2D and Spine.
        // A changed owner/renderer must be rebound even if the motion key did not change.
        if(!l.mesh && l.owner && !l.layered) {
            if(!live(l.owner->get()) ||
               ref_field(l.owner->get(),"sprenderer_charactermotion",renderer)!=src)return false;
            auto current=ref_field(l.owner->get(),"_currentSpineSkin","CharacterSpineSkin");
            if(current!=(l.skin?l.skin->get():nullptr))return false;
            if(l.skin) {
                auto mesh=meshOf(l.skin);
                bool showing=false,off=true;
                if(mesh&&live(mesh->get())&&api.value(enabled,mesh->get(),showing)&&showing&&
                   api.value(forced,mesh->get(),off)&&!off)return false;
            }
        }
        // Unity can reset a pooled child without changing the actor's source sprite.
        // Verify the actual child before hiding the stock renderer, even when the
        // previous camera pass said the child was visible.
        if(!l.replacement || !l.replacement->get())return false;
        if(api.call(sprite,dst)!=l.replacement->get()) {
            void *args[]={l.replacement->get()};
            if(!reusable(l)||!api.perform(setSprite,dst,args)||api.call(sprite,dst)!=l.replacement->get())return false;
        }
        bool enabledNow=false;
        if(!api.value(enabled,dst,enabledNow)||(!enabledNow&&!show(dst,true)))return false;
        auto orderSource=l.mesh?l.mesh->get():src;
        sync<int32_t>(sorting,setSorting,orderSource,dst);
        sync<int32_t>(order,setOrder,orderSource,dst);
        // A Spine idle pose leaves the source sprite intentionally transparent.
        // It is only a motion key, not a source of render state.
        if(!l.mesh && !(l.idlePose && l.owner && l.skin))sync<Color>(tint,setTint,src,dst);
        else {
            Color color{1,1,1,1};
            float fade=1;
            // Opacity of an inactive Spine skin is zero during the hand-off
            // to its live sprite and must not erase the new sprite.
            if(l.mesh&&opacity&&api.value(opacity,l.skin->get(),fade)&&fade>=0&&fade<=1) {
                color.a=fade;
                // A retiring skeleton may still be enabled at zero opacity.
                // Preserve the current sprite's alpha through this hand-off.
                bool enabledSprite=false;
                Color incoming{};
                if(fade==0 && !l.idlePose && api.value(enabled,src,enabledSprite) && enabledSprite &&
                   api.value(tint,src,incoming) && incoming.a>0 && incoming.a<=1)color.a=incoming.a;
            }
            void *args[]={&color};
            Color previous{};
            if(setTint&&(!tint||!api.value(tint,dst,previous)||std::memcmp(&previous,&color,sizeof(color))!=0))
                api.perform(setTint,dst,args);
        }
        sync<bool>(mirror,setMirror,src,dst);
        if(l.localX!=0) {
            bool flipped=false;
            if(!api.value(mirror,dst,flipped))return false;
            if(flipped!=l.flipped) {
                // Preserve vertical Spine alignment when flipX changes.
                auto node=keep(api.call(get_transform,dst));
                Vector p{};
                if(!node||!api.value(localPosition,node->get(),p))return false;
                p.x=flipped?-l.localX:l.localX;
                void *args[]={&p};
                if(!api.perform(setLocalPosition,node->get(),args))return false;
                l.flipped=flipped;
            }
        }
        if(l.plantedBottom>0&&(!l.idlePose||!l.mesh)&&l.owner&&!l.importedGeometry)placeOnFloor(l);
        bool stock=false,skeletal=false;
        if(!api.value(enabled,src,stock)||(l.mesh&&!api.value(enabled,l.mesh->get(),skeletal)))return false;
        if(!stock&&!skeletal)return false;
        // isVisible is the PREVIOUS camera pass. Waiting for it on each newly
        // created renderer stacks the old body over every one-frame attack.
        // Hand off in this frame only with a verified sprite on the same live
        // hierarchy, visible source camera and a nonempty replacement.
        bool drawn=false,active=false;
        Color actual{};
        bool seen=api.value(onScreen,dst,drawn)&&drawn;
        if(!seen && (l.bodyPose || l.importedGeometry ||
                    (!l.hiddenBody&&api.value(onScreen,orderSource,drawn)&&drawn))) {
            Bounds b{};
            seen=api.call(sprite,dst)==l.replacement->get()&&bounds&&api.value(bounds,dst,b)&&
                b.extent.x>0&&b.extent.y>0;
        }
        const bool ready=seen&&api.value(enabled,dst,active)&&active&&
            api.value(tint,dst,actual)&&actual.a>0;
        static unsigned confirmed=0;
        if(ready&&!l.hiddenBody&&confirmed<32) {
            ++confirmed;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-visible mesh=%d loop=%d",!!l.mesh,int(l.loop.size()));
        }
        if(!ready){if(!seen && stock)++blanks;reveal(l);return true;}
        // Animators can restore forceRenderingOff without changing sprite
        // or controller. The lease records ownership, not current visibility.
        if(l.mesh) {
            if(!hide(l.mesh,true))return false;
            l.hiddenMesh=true;
        }
        if(!hide(l.component,true))return false;
        l.hiddenBody=true;
        syncTrail(l);
        return true;
    }
    struct Vector {float x,y,z;};
    struct Bounds {Vector center,extent;};
    Method bounds=find("UnityEngine.Renderer","get_bounds","","UnityEngine.Bounds");
    Method setScale=find("UnityEngine.Transform","set_localScale","UnityEngine.Vector3","System.Void");
    Method position=find("UnityEngine.Transform","get_position","","UnityEngine.Vector3");
    Method setPosition=find("UnityEngine.Transform","set_position","UnityEngine.Vector3","System.Void");
    std::map<std::string,limbus_skin::StandingScale> standing;
    struct RestPose { float scale,localY; };
    std::map<std::string,RestPose> rest;
    struct Sole {int rendererId; Vector local;};
    std::map<int,Sole> soles;
    // A dodge sprite can be keyed well above the pavement. Its own AABB
    // cannot define the ground. Record a foot point in this appearance's
    // moving space from its standing mesh, never in camera or screen space.
    void observeFloor(const Lease &l,const Bounds &base) {
        if(!l.owner||!l.mesh||!l.idlePose||!l.plantedBottom||!(base.extent.y>0.001f))return;
        static const Method inverse=find("UnityEngine.Transform","InverseTransformPoint","UnityEngine.Vector3","UnityEngine.Vector3");
        if(!inverse||!get_transform||!position)return;
        const int id=id_of(l.owner->get()),rendererId=id_of(l.component->get());
        if(!id||!rendererId||(!soles.count(id)&&soles.size()>=48))return;
        auto anchor=keep(api.call(get_transform,l.owner->get()));
        Vector feet{},relative{};
        if(!anchor||!api.value(position,anchor->get(),feet))return;
        feet.y=base.center.y-base.extent.y;
        void *args[]={&feet};
        if(api.value(inverse,anchor->get(),relative,args)&&std::isfinite(relative.x)&&
           std::isfinite(relative.y)&&std::isfinite(relative.z))soles[id]={rendererId,relative};
    }
    void placeOnFloor(const Lease &l) {
        static const Method forward=find("UnityEngine.Transform","TransformPoint","UnityEngine.Vector3","UnityEngine.Vector3");
        if(!forward||!get_transform||!bounds||!setPosition||!position||soles.empty())return;
        const auto it=soles.find(id_of(l.owner->get()));
        if(it==soles.end()||it->second.rendererId!=id_of(l.component->get()))return;
        auto anchor=keep(api.call(get_transform,l.owner->get()));
        Vector target{};
        void *args[]={&it->second.local};
        Bounds drawn{};
        if(!anchor||!api.value(forward,anchor->get(),target,args)||
           !api.value(bounds,l.display->get(),drawn))return;
        const float shift=limbus_skin::plantedShift(target.y,drawn.center.y,drawn.extent.y,l.plantedBottom);
        if(shift==0)return;
        auto node=keep(api.call(get_transform,l.display->get()));
        Vector at{};
        if(!node||!api.value(position,node->get(),at))return;
        at.y+=shift;
        void *move[]={&at};api.perform(setPosition,node->get(),move);
    }
    bool fit(const Lease &l,void *node,const std::string &unit,float foot) {
        auto scaleTo=[&](float k){
            Vector v{k*l.axisX,k*l.axisY,k};void *args[]={&v};
            return (!l.importedGeometry && v.x==1.f && v.y==1.f && k==1.f)||(setScale&&api.perform(setScale,node,args));
        };
        // Some Unity builds only expose Create(Texture2D,Rect,Vector2), whose
        // default PPU ignores our fourth argument. Correct the child, never the actor.
        Bounds base{},drawn{};
        float factor=1.f;
        if(l.importedGeometry){
            auto &calibration=standing[unit];
            if(!calibration.measured && l.mesh && bounds && setScale && scaleTo(l.unitScale) &&
               api.value(bounds,l.mesh->get(),base) && api.value(bounds,l.display->get(),drawn) &&
               calibration.observe(nameOf(l.original),base.extent.y,drawn.extent.y)){
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-standing ref=%.3f raw=%.3f scale=%.3f",
                                    base.extent.y,drawn.extent.y,calibration.factor);
            }
            factor=calibration.factor;
        }
        if(!scaleTo(l.unitScale*factor))return false;
        if(l.localX!=0||l.localY!=0) {
            Vector offset{l.localX*factor,l.localY*factor,0};
            void *args[]={&offset};
            if(!setLocalPosition||!api.perform(setLocalPosition,node,args))return false;
        }
        if(l.importedGeometry||(!l.mesh&&foot==0)||!bounds||!setScale)return true;
        // The hidden 2D idle sprite is often just a placeholder. Keep the
        // measured standing transform for that exact frame/PPU when the game
        // disables Spine to animate a clash. Do not refit to the placeholder.
        if(l.idlePose&&!l.mesh&&l.owner) {
            const auto prior=rest.find(l.cacheKey);
            if(prior!=rest.end()) {
                Vector offset{l.localX,prior->second.localY,0};void *args[]={&offset};
                return scaleTo(prior->second.scale)&&api.perform(setLocalPosition,node,args);
            }
        }
        auto reference=l.mesh?l.mesh->get():l.component->get();
        if(!api.value(bounds,reference,base)||!api.value(bounds,l.display->get(),drawn))return true;
        observeFloor(l,base);
        const float k=l.mesh?limbus_skin::heightFit(base.extent.y,drawn.extent.y):1.f;
        if(k!=1.f||foot>0){
            if(k!=1.f&&!scaleTo(l.unitScale*k))return false;
            Vector p{};
            if(position&&setPosition&&api.value(position,node,p)&&api.value(bounds,l.display->get(),drawn)){
                const float offset=limbus_skin::standingShift(base.center.y,base.extent.y,
                        drawn.center.y,drawn.extent.y,foot>0?foot:1.f);
                if(offset!=0) {
                    p.y+=offset;
                    void *args[]={&p};api.perform(setPosition,node,args);
                }
            }
        }
        static unsigned samples=0;
        if(l.mesh && l.idlePose && base.extent.y>.001f && drawn.extent.y>.001f && rest.size()<48){
            Vector local{};
            if(api.value(localPosition,node,local)&&std::isfinite(local.y))
                rest[l.cacheKey]={l.unitScale*k,local.y};
        }
        if(samples<24&&base.extent.y>0&&drawn.extent.y>0){
            ++samples;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-fit height=%.3f ref=%.3f scale=%.3f",
                                drawn.extent.y,base.extent.y,k);
        }
        return true;
    }
    bool attach(Lease &l,const std::string &unit,float foot) {
        if(!(gameCtor||emptyCtor)||!add||!parent||!transform||!enabled||!setEnabled||!layer||!setLayer)return false;
        auto src=l.component->get();
        bool initial=false;
        bool hidden=true;
        if(!src||!api.value(enabled,src,initial)||!forced||!api.value(forced,src,hidden)||hidden)return false;
        if(!initial&&!l.mesh)return false;
        auto owner=keep(api.call(get_game_object,l.mesh?l.mesh->get():src)),anchor=keep(api.call(get_transform,src));
        auto type=keep(api.type_object(api.class_type(api.klass(renderer))));
        if(!owner||!anchor||!type)return false;
        Ref go;
        const auto prior=std::find_if(handoffs.begin(),handoffs.end(),[&](const Surface &s){
            return s.component->get()==src&&s.display&&live(s.display->get());
        });
        if(prior!=handoffs.end()){
            go=prior->child;l.display=prior->display;
            handoffs.erase(prior);++handovers;
        } else {
            go=keep(api.object_new(api.klass("UnityEngine.GameObject")));
            auto label=keep(api.string_new("BYBUS visual"));
            if(!go||!label)return false;
            void *args[]={label->get()};
            if(!api.perform(gameCtor?gameCtor:emptyCtor,go->get(),args))return false;
        }
        const auto configure=[&](){
            auto node=keep(api.call(transform,go->get()));
            bool world=false;void *anchorArgs[]={anchor->get(),&world};
            void *addArgs[]={type->get()};
            if(!node||!sync<int32_t>(layer,setLayer,owner->get(),go->get()))return false;
            if(l.display) {
                // Previous flips, translated pivots and signed scales belong
                // to the old sprite. Reset all of them before fitting the new one.
                Vector zero{0,0,0},one{1,1,1};void *z[]={&zero},*o[]={&one};
                if(!transform_parent || api.call(transform_parent,node->get())!=anchor->get() ||
                   !api.perform(setLocalPosition,node->get(),z)||!api.perform(setScale,node->get(),o))return false;
            } else {
                if(!api.perform(parent,node->get(),anchorArgs))return false;
                l.display=keep(api.call(add,go->get(),addArgs));
            }
            if(!l.display)return false;
            auto dst=l.display->get();
            // A stock motion material can mask the entire sprite outside its
            // original atlas UVs. Standalone body artwork has its own RGBA atlas.
            // All body sprites use the child renderer's own Sprite material.
            // FX materials are managed separately by SkinFx.
            void *arg[]={l.replacement->get()};
            if(!api.perform(setSprite,dst,arg)||api.call(sprite,dst)!=l.replacement->get()||
                !show(dst,true)||!onScreen||!tint||!fit(l,node->get(),unit,foot))return false;
            return follow(l);
        };
        if(configure()){l.child=go;return true;}
        reveal(l);
        if(l.display){show(l.display->get(),false);l.display={};}
        dispose(go);return false;
    }
    bool set(const Lease &l,bool restore) {
        auto o=l.component->get();
        auto from=(restore?l.replacement:l.original)->get(),to=(restore?l.original:l.replacement)->get();
        if(!o||api.call(l.read,o)!=from)return false;
        void *args[]={to};
        return api.perform(l.write,o,args)&&api.call(l.read,o)==to;
    }
    std::vector<Lease> idle;
    size_t idleBytes=0;
    unsigned loads=0,hits=0;
    const char *stage="init";
    int diagnosticFrames=0;
    // Only report coarse stages and the fixed public motion names. Never
    // record an asset path, account identifier or a user-provided label.
    void pose(const std::string &name,const char *result) {
        if(diagnosticFrames>=48)return;
        ++diagnosticFrames;
        const bool body=(name=="idle"||name=="idle_b"||name=="move"||name=="dmg"||name=="gud"||name=="miss");
        const bool layered=(name.compare(0,6,"idle_f")==0||name.compare(0,6,"move_f")==0)
            &&name.size()<24&&name.find_first_not_of("0123456789_lpb",6)==std::string::npos;
        const bool ordinary=body||layered||name=="Default"||name=="Move"||name=="Cut"||name=="Damaged"||name=="Evade"||name=="Guard";
        const bool skill=name.size()>5&&name.size()<19&&name.compare(0,5,"skill")==0&&name.find_first_not_of("0123456789_,~",5)==std::string::npos;
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-pose kind=%s result=%s",
            ordinary||skill?name.c_str():"other",result);
    }
    std::string staticWire(const std::vector<std::string>& spec,const std::string& canvas){
        return spec[0]+"|"+spec[1]+"|"+spec[2]+"|"+spec[3]+(canvas.empty()?"":"|"+canvas);
    }
    void discard(const Lease &l) {
        for(const auto &v:l.materialImages)dispose(v);
        if(l.loop.empty())dispose(l.replacement);
        else for(auto &f:l.loop)dispose(f);
        dispose(l.image);
    }
    // Texture2D and Sprite are UnityEngine.Objects, NOT Components. Asking
    // either for Component.gameObject invokes the native getter on the wrong
    // receiver. A GC handle alone also survives native resource destruction.
    Method assetAlive=find("UnityEngine.Object","op_Implicit","UnityEngine.Object","System.Boolean",true);
    bool aliveAsset(const Ref &asset) {
        if(!assetAlive||!asset)return false;
        void *args[]={asset->get()};
        bool alive=false;
        return args[0]&&api.value(assetAlive,nullptr,alive,args)&&alive;
    }
    bool reusable(const Lease &l) {
        if(!aliveAsset(l.image))return false;
        if(l.loop.empty())return aliveAsset(l.replacement);
        return l.loop.size()==16&&std::all_of(l.loop.begin(),l.loop.end(),[&](const Ref &f){return aliveAsset(f);});
    }
    void recycle(Lease &l) {
        if(!assetAlive||!l.bytes||l.bytes>limbus_skin::idleBudget){discard(l);return;}
        while(!idle.empty()&&(idleBytes+l.bytes>limbus_skin::idleBudget||idle.size()>=12)){
            idleBytes-=idle.front().bytes;
            warm.erase(idle.front().cacheKey);
            discard(idle.front());idle.erase(idle.begin());
        }
        idleBytes+=l.bytes;
        l.component={};l.original={};l.display={};l.child={};l.mesh={};l.owner={};l.skin={};
        l.motionKey.clear();l.expired=false;
        idle.push_back(std::move(l));
    }
    void release(std::vector<Lease> &leases,bool clear,bool handoff=false) {
        retireSurfaces();
        if(clear){
            for(auto &entry:idle)discard(entry);
            idle.clear();standing.clear();rest.clear();soles.clear();warm.clear();idleBytes=0;hits=loads=0;
        }
        for(auto it=leases.begin();it!=leases.end();) {
            if(clear)it->retired=true;
            const bool keep=!it->retired&&!it->expired;
            void *object=it->component->get();
            if(it->child){
                auto current=object?api.call(it->read,object):nullptr;
                if(keep&&current==it->original->get()&&live(object)&&follow(*it)){++it;continue;}
                reveal(*it);
                if(handoff&&!clear&&!it->retired&&current&&live(object)&&live(it->display->get())&&
                   handoffs.size()<24&&(current!=it->original->get()||it->expired)) {
                    handoffs.push_back({it->component,it->child,it->display});
                } else {
                    show(it->display->get(),false);
                    dispose(it->child);
                }
            }else if(object){
                // A failed getter is not proof that Unity detached our asset.
                // Keep the refs until readback or confirmed destruction.
                void *current=nullptr;
                const auto observe=[&](){
                    if(!it->read)return false;
                    bool invoked=false;void *error=nullptr;
                    current=api.invoke_boxed(it->read,object,nullptr,&error,&invoked);
                    if(invoked&&!error)return true;
                    bool alive=true;void *args[]={object};
                    if(!assetAlive||!api.value(assetAlive,nullptr,alive,args)||alive)return false;
                    current=nullptr;
                    return true;
                };
                const auto replacement=it->replacement?it->replacement->get():nullptr;
                if(!observe()||(current&&!replacement)){++it;continue;}
                if(keep&&current==it->original->get()&&it->read==sprite&&live(object)){
                    // The animator re-emitted the same stock frame. Reuse the
                    // allocation, but recheck ownership even if the setter failed.
                    set(*it,false);
                    if(!observe()){++it;continue;}
                }
                if(replacement&&current==replacement){
                    if(keep&&live(object)){++it;continue;}
                    set(*it,true); // checks the exact binding once more before writing
                    if(!observe()||current==replacement){++it;continue;}
                }
            }
            if(!it->retired&&it->read==sprite)recycle(*it);
            else discard(*it);
            it=leases.erase(it);
        }
    }
    void animate(std::vector<Lease> &leases,int64_t now) {
        for(auto &l:leases) {
            if(l.retired||l.loop.size()!=16||l.cycle<200||now<l.started)continue;
            const auto frame=((now-l.started)%l.cycle)*16/l.cycle;
            auto &next=l.loop[frame];
            if(!next||l.replacement==next)continue;
            auto obj=(l.display?l.display:l.component)->get();
            if(!obj||api.call(l.read,obj)!=l.replacement->get())continue;
            void *args[]={next->get()};
            if(api.perform(l.write,obj,args)&&api.call(l.read,obj)==next->get())l.replacement=next;
        }
    }
    bool frame(std::vector<Lease> &leases,const Ref &obj,const Ref &src,const std::string &wire,int64_t now,const std::string &unit,bool prepare=false,Ref bodyOwner={}) {
        stage="geometry";
        auto spec=split(wire);
        if(!rect||!pivot||!ppu||(!full&&!extended&&!create&&!shorter)||!setSprite)return false;
        Rect r{};V2 v{};float units=0;
        if(!api.value(rect,src->get(),r)||!api.value(pivot,src->get(),v)||!api.value(ppu,src->get(),units)||
           !(r.w>0&&r.h>0&&units>0&&units<=10000))return false;
        float canvasW=r.w,canvasH=r.h;
        std::string canvas;
        std::vector<std::string> placement;
        if(spec.size()==5 && spec.back().compare(0,1,"G")==0){
            placement=split(spec.back().substr(1),',');
            if(placement.size()!=4)return false;
            spec.pop_back();
        }
        float foot=0,actionBottom=0;
        if((spec.size()==6||spec.size()==8)&&
           (spec[spec.size()-2].compare(0,1,"I")==0||spec[spec.size()-2].compare(0,1,"B")==0)){
            const auto marker=spec[spec.size()-2];
            const float value=strtof(marker.c_str()+1,nullptr);
            if(!(value>=.5f&&value<=1.f))return false;
            if(marker[0]=='B')actionBottom=value;
            else foot=value;
            spec.erase(spec.end()-2);
        }
        if(spec.size()==5||spec.size()==7){
            canvas=spec.back();spec.pop_back();
            const auto size=split(canvas,'x');
            if(size.size()!=2)return false;
            canvasW=strtof(size[0].c_str(),nullptr);canvasH=strtof(size[1].c_str(),nullptr);
            if(!(canvasW>0&&canvasW<=4096&&canvasH>0&&canvasH<=4096))return false;
        }
        if(spec.size()!=4&&spec.size()!=6)return false;
        const bool animated=spec.size()==6;
        const int cycle=animated?atoi(spec[5].c_str()):0;
        Lease l{obj,src,{},{},sprite,setSprite,{},now,cycle,{},{},{},{},{},false,false,{},0,1.f,0.f,0.f,false,false,{},1.f,1.f,false,{},false,0,false,false,false,0.f,{}};
        bool visibleBody=false;
        if(!api.value(enabled,obj->get(),visibleBody))return false;
        stage="await-renderer";
        // A Spine-backed motion can have an enabled but fully transparent
        // SpriteRenderer. Bind only its own current mesh, never an FX sibling.
        const auto motion=nameOf(src);
        l.idlePose=motion=="idle"||motion=="Default";
        // Only whole-body grounded PNGs have this mark. Attack arcs, signed
        // prefab geometry, and separate weapon/trail layers retain their pivots.
        l.plantedBottom=foot;
        // A signed renderer placement describes a desktop body too. It can
        // alternate with the same Spine mesh as a canvas-authored pose.
        l.bodyPose=foot>0||animated||!canvas.empty()||!placement.empty();
        // A hit can start with an enabled sprite *and* a lingering Spine mesh.
        // Bind only the exact CharacterAppearance established by directMotion.
        if(!prepare && bodyOwner && l.bodyPose)l.owner=bodyOwner;
        if(l.owner || l.idlePose || !visibleBody || animated || limbus_skin::layeredBody(motion))l.mesh=activeMesh(l);
        if(!visibleBody&&!l.mesh)return false;
        if(prepare&&(placement.empty()||animated))return false;
        // Pool detached Unity assets, never scene objects. A new stock pivot or
        // density requires a new sprite even if the action filename is identical.
        const float geometry[]={r.w,r.h,v.x,v.y,units};
        l.cacheKey=wire;
        if(actionBottom>0)l.cacheKey+=l.owner?"|body":"|layer";
        if(placement.empty())l.cacheKey.append(reinterpret_cast<const char*>(geometry),sizeof(geometry));
        auto cached=std::find_if(idle.begin(),idle.end(),[&](const Lease &old){return old.cacheKey==l.cacheKey;});
        if(cached!=idle.end()&&!reusable(*cached)){
            idleBytes-=cached->bytes;
            discard(*cached);
            idle.erase(cached);
            cached=idle.end(); // reload in this same motion, without a retry gap
        }
        if(cached!=idle.end()){
            if(prepare)return true;
            if(warm.erase(l.cacheKey))++consumed;
            idleBytes-=cached->bytes;
            l.image=std::move(cached->image);
            l.loop=std::move(cached->loop);
            l.replacement=l.loop.empty()?std::move(cached->replacement):l.loop.front();
            l.unitScale=cached->unitScale;l.bytes=cached->bytes;
            l.axisX=cached->axisX;l.axisY=cached->axisY;l.importedGeometry=cached->importedGeometry;
            l.localX=cached->localX;l.localY=cached->localY;
            idle.erase(cached);
            if(++hits<=4)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-reuse hits=%d poolKiB=%d",hits,int(idleBytes/1024));
        } else {
            const auto started=millis();
            int w=0,h=0;
            stage="decode";
            l.image=decode(animated?spec[4]:spec[0],w,h,true);
            if(animated&&(!l.image||w%4||h%4||w>2048||h>2048||cycle<200||cycle>60000)){
                dispose(l.image);
                return frame(leases,obj,src,staticWire(spec,foot>0?"I"+std::to_string(foot)+"|"+canvas:canvas),now,unit,false,bodyOwner);
            }
            if(!l.image)return false;
            l.bytes=size_t(w)*h*4;
            if(animated){w/=4;h/=4;}
            stage="pivot";
            limbus_skin::Metrics shape{};
            l.importedGeometry=!placement.empty();
            const bool valid=l.importedGeometry ? limbus_skin::placement(
                    strtof(placement[0].c_str(),nullptr),strtof(placement[1].c_str(),nullptr),
                    strtof(placement[2].c_str(),nullptr),strtof(placement[3].c_str(),nullptr),w,h,shape,l.axisX,l.axisY)
                : limbus_skin::metrics(r.w,r.h,v.x,v.y,units,canvasW,canvasH,strtof(spec[2].c_str(),nullptr),
                                      strtof(spec[3].c_str(),nullptr),strtof(spec[1].c_str(),nullptr),w,h,shape);
            if(!valid){
                if(diagnosticFrames<16)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-pivot wh=%.1fx%.1f xy=%.2f/%.2f normalized=%.3f/%.3f",r.w,r.h,v.x,v.y,shape.x,shape.y);
                dispose(l.image);return false;
            }
            if(actionBottom>0 && l.owner && !l.importedGeometry && !animated &&
               limbus_skin::registerBody(shape,v.y,r.h,actionBottom,strtof(spec[3].c_str(),nullptr),canvasH)){
                static unsigned registered=0;
                if(registered++<10)__android_log_print(ANDROID_LOG_INFO,"BybusMods",
                    "skin-registration stock=%.4f bottom=%.4f adjusted=%.4f",v.y/r.h,actionBottom,shape.y);
            }
            stage="create";
            v={shape.x,shape.y};units=shape.ppu;
            l.localX=shape.localX;l.localY=shape.localY;
            r={0,0,float(w),float(h)};
            uint32_t extrude=0;int32_t mesh=0;float border[4]={};bool fallback=false;
            void *args[]={l.image->get(),&r,&v,&units,&extrude,&mesh,border,&fallback,nullptr};
            const int count=animated?16:1;
            for(int i=0;i<count;++i) {
                if(animated){r.x=float((i%4)*w);r.y=float((3-i/4)*h);}
                auto f=keep(api.call(full?full:extended?extended:create?create:shorter,nullptr,args));
                if(!f)break;
                if(i==0)l.replacement=f;
                if(animated)l.loop.push_back(f);
            }
            if(l.replacement){
                float actual=0;
                if(!api.value(ppu,l.replacement->get(),actual)||!(actual>0&&actual<=100000)){
                    discard(l);return false;
                }
                l.unitScale=actual/units;
                if(l.importedGeometry && loads<12)__android_log_print(ANDROID_LOG_INFO,"BybusMods",
                    "skin-geometry w=%.3f h=%.3f x=%.3f y=%.3f",w*l.axisX/units,h*l.axisY/units,v.x,v.y);
                slowest=std::max(slowest,uint32_t(millis()-started));
                if(++loads<=5)__android_log_print(ANDROID_LOG_INFO,"BybusMods",
                    "skin-upload %dx%d ms=%lld ppuScale=%.3f",w,h,(long long)(millis()-started),l.unitScale);
            }
        }
        if(l.replacement&&(!animated||l.loop.size()==16)){
            if(prepare){
                if(l.bytes&&l.bytes<=limbus_skin::idleBudget&&assetAlive){
                    warm[l.cacheKey]=true;++preloaded;recycle(l);return true;
                }
                discard(l);return false;
            }
            stage="attach";
            const bool child=attach(l,unit,foot);
            if(child||(!l.mesh&&!l.importedGeometry&&visibleBody&&l.axisX==1.f&&l.axisY==1.f&&l.unitScale==1.f&&l.localX==0&&l.localY==0&&set(l,false))){leases.push_back(std::move(l));return true;}
        }
        discard(l);
        if(animated)return frame(leases,obj,src,staticWire(spec,foot>0?"I"+std::to_string(foot)+"|"+canvas:canvas),now,unit,false,bodyOwner);
        return false;
    }
    bool effect(std::vector<Lease> &leases,const Ref &obj,const std::string &id,const std::string &overrideImage={},const std::string &slots={},const Ref &cachedImage={}) {
        if(!shared||!bind||!copy||!prop||!destroy)return false;
        auto base=keep(api.call(shared,obj->get()));
        const auto name=nameOf(base);
        if(name.empty())return false;
        auto wire=ask(id+"/"+name,"skin-effect");
        if(!slots.empty()){if(!wire.empty())wire+='|';wire+=slots;}
        auto oldTex=originalImage?keep(api.call(originalImage,base->get())):Ref{};
        const auto asset=!overrideImage.empty()?overrideImage:oldTex?ask(id+"/"+nameOf(oldTex),"skin-texture"):std::string();
        if(wire.empty()&&asset.empty())return false;
        auto clone=keep(api.object_new(api.klass(material)));
        void *copyArgs[]={base->get()};
        if(!clone||!api.perform(copy,clone->get(),copyArgs))return false;
        bool changed=false;
        std::vector<Ref> images;
        for(const auto &line:split(wire)){
            const auto parts=split(line,',');
            if(parts.size()!=3&&parts.size()!=6)continue;
            auto key=keep(api.string_new(parts[1].c_str()));if(!key)continue;
            bool exists=false;float value[4]={};
            void *args[]={key->get(),value};
            if(!api.value(prop,clone->get(),exists,args)||!exists)continue;
            if(parts[0]=="t"){
                if(setTexture&&images.size()<4&&(parts[1]!="_MainTex"||asset.empty())){
                    int w=0,h=0;
                    auto img=decode(parts[2],w,h);
                    if(img){
                        void *setArgs[]={key->get(),img->get()};
                        if(api.perform(setTexture,clone->get(),setArgs)){images.push_back(img);changed=true;}
                        else dispose(img);
                    }
                }
                continue;
            }
            for(size_t i=2;i<parts.size();++i)value[i-2]=strtof(parts[i].c_str(),nullptr);
            if(parts[0]=="c"&&color&&parts.size()==6)changed|=api.perform(color,clone->get(),args);
            if(parts[0]=="f"&&scalar&&parts.size()==3)changed|=api.perform(scalar,clone->get(),args);
        }
        Ref img;
        if(setImage&&!asset.empty()){
            int w=0,h=0;img=cachedImage?cachedImage:decode(asset,w,h);
            if(img){void *arg[]={img->get()};changed|=api.perform(setImage,clone->get(),arg);}
        }
        Lease l{obj,base,clone,cachedImage?Ref{}:img,shared,bind,{},0,0,{},{},{},{},{},false,false,{},0,1.f,0.f,0.f,false,false,{},1.f,1.f,false,{},false,0,false,false,false,0.f,{}};
        l.materialImages=std::move(images);
        if(changed&&set(l,false)){leases.push_back(l);return true;}
        discard(l);return false;
    }
};
#include "LimbusSkinFx.inc"
#include "LimbusSkinTimeline.inc"
struct View {
    Api a;
    SkinFx fx;
    std::string generation,visualContent;
    std::vector<std::string> ids;
    int64_t scan=0,check=0;
    bool suspended=false;
    std::vector<Lease> leases;
    struct Actor {
        Ref sprite;
        std::string id;
        Ref appearance,animator;
        Ref effectParent; // the exact character SpriteRenderer, never an atlas-name guess
        mutable MotionTimeline timeline;
        // A source sprite can change just before the bound timeline crosses a key.
        // Keep one confirmed body sample only, never an FX renderer or another clip.
        std::string priorClip,priorKey;
        int64_t priorAt=0;
        double priorTime=-1;
        Actor(Ref component,std::string key,Ref bound={}):
            sprite(std::move(component)),id(std::move(key)),appearance(std::move(bound)){}
    };
    std::vector<Actor> actors;
    std::map<std::string,std::vector<std::string>> poses,visualClips;
    // The source sprite can stay unchanged over several replacement poses.
    // Only query an animator for names explicitly identified as ambiguous.
    bool needsClip(const Actor &actor,const std::string &pose) const {
        const auto found=poses.find(actor.id);
        return found!=poses.end()&&std::find(found->second.begin(),found->second.end(),pose)!=found->second.end();
    }
    struct Ahead {Ref actor;std::string query,key,id;};
    Ahead nextFrame;
    uint32_t resolves=0,unmatched=0,reloads=0,renewals=0,draws=0,layerDraws=0;
    uint32_t missing=0,attachFailures=0,bodyCalls=0,bodyBound=0,reason=0;
    // Numerical signatures of missing built-in animation names only. Never
    // report an arbitrary GameObject name or path.
    uint32_t timelines=0,directed=0,missTag=0,clockTag=0;
    static uint32_t animationTag(const std::string &name) {
        uint32_t tag=2166136261u;
        for(unsigned char c:name)tag=(tag^c)*16777619u;
        return tag;
    }
    int64_t lastTelemetry=0;
    uint32_t lastTraceDraws=0,lastTraceMiss=0,lastTraceClips=0;
    unsigned traceCount=0;
    uint32_t lastUnresolved=0;
    unsigned unresolvedTrace=0;
    // Timed trails use their own SpriteRenderer, often null until the hit
    // frame. The motion clock belongs to the parent CharacterAppearance.
    // Recheck both transform edges after pooling, on bind and lease refresh.
    bool effectOwner(const Ref &body,const Ref &layer) const {
        if(!body||!body->get()||!layer||!layer->get()||!get_transform||!transform_parent)return false;
        auto leaf=keep(api.call(get_transform,layer->get()));
        auto group=leaf?keep(api.call(transform_parent,leaf->get())):Ref{};
        if(!group)return false;
        auto label=nameOf(group);
        if(label!="[Effect]"&&label!="[SpEffect]")return false;
        auto anchor=keep(api.call(get_transform,body->get()));
        return anchor&&api.call(transform_parent,group->get())==anchor->get();
    }
    bool sameEffectOwner(const Actor &actor) const {
        return actor.effectParent&&actor.appearance&&actor.appearance->get()&&
            ref_field(actor.appearance->get(),"sprenderer_charactermotion",renderer)==actor.effectParent->get()&&
            effectOwner(actor.effectParent,actor.sprite);
    }
    void collectLayers(const Ref &body,const Ref &appearance,const Ref &animator,const std::string &id) {
        if(!get_children||!animator||!body||!body->get())return;
        auto klass=api.klass(renderer);
        auto type=klass?keep(api.type_object(api.class_type(klass))):Ref{};
        if(!type)return;
        bool inactive=true;
        void *args[]={type->get(),&inactive};
        auto list=keep(api.call(get_children,body->get(),args));
        if(!list)return;
        int n=length(list->get());
        if(n<=1||n>64)return;
        for(int i=0;i<n&&actors.size()<47;++i){
            auto layer=keep(element(list->get(),i));
            if(!layer||layer->get()==body->get()||!effectOwner(body,layer))continue;
            auto slot=std::find_if(actors.begin(),actors.end(),[&](const Actor &o){
                return o.sprite->get()==layer->get();
            });
            if(slot==actors.end()){
                actors.emplace_back(layer,id);
                slot=actors.end()-1;
            }
            if(slot->id!=id||(slot->appearance&&slot->appearance->get()!=appearance->get()))continue;
            slot->effectParent=body;
            slot->appearance=appearance;
            slot->animator=animator;
        }
    }
    std::string resolvePose(const Actor &actor,const std::string &pose) {
        if(actor.effectParent&&!sameEffectOwner(actor))return {};
        if(!actor.animator||!actor.animator->get()||!actor.appearance||!actor.appearance->get()||
           !live(actor.appearance->get())||
           ref_field(actor.appearance->get(),"_anim","UnityEngine.Animator")!=actor.animator->get()){reason|=1;return {};}
        const auto match=[&](const std::string &name,double t,bool scene=false)->std::string {
            const auto clock=name+"|"+std::to_string(t);
            const auto key=ask(actor.id+"/"+(scene?"__timeline_body":pose)+"|"+clock,"skin-motion");
            if(key.size()<8||key.size()>11||key.compare(0,7,"motion_")!=0||
               key.find_first_not_of("0123456789",7)!=std::string::npos)return {};
            ++resolves;
            if(!nextFrame.actor)nextFrame={actor.sprite,actor.id+"/"+clock,key,actor.id};
            return actor.id+"/"+key;
        };
        // A bound Timeline supplies the actual animation and clip-in. The
        // Animator's state clock may keep ticking idle under that animation.
        const bool authored=!actor.effectParent&&needsClip(actor,"__timeline_body");
        const auto clipsForUnit=visualClips.find(actor.id);
        auto playback=actor.timeline.lookup(actor.animator,timelines,authored,
            clipsForUnit==visualClips.end()?nullptr:&clipsForUnit->second,match);
        if(!playback.empty()){++directed;return playback;}
        static const Method clips=find("UnityEngine.Animator","GetCurrentAnimatorClipInfo","System.Int32","UnityEngine.AnimatorClipInfo[]");
        static const Method clip=find("UnityEngine.AnimatorClipInfo","get_clip","","UnityEngine.AnimationClip");
        static const Method state=find("UnityEngine.Animator","GetCurrentAnimatorStateInfo","System.Int32","UnityEngine.AnimatorStateInfo");
        static const Method time=find("UnityEngine.AnimatorStateInfo","get_normalizedTime","","System.Single");
        static const Method loop=find("UnityEngine.AnimatorStateInfo","get_loop","","System.Boolean");
        if(!clips||!clip||!state||!time){reason|=2;return {};}
        int32_t layer=0;void *args[]={&layer};
        auto list=keep(api.call(clips,actor.animator->get(),args));
        static const Method weight=find("UnityEngine.AnimatorClipInfo","get_weight","","System.Single");
        static const Method transition=find("UnityEngine.Animator","IsInTransition","System.Int32","System.Boolean");
        static const Method nextClips=find("UnityEngine.Animator","GetNextAnimatorClipInfo","System.Int32","UnityEngine.AnimatorClipInfo[]");
        static const Method nextState=find("UnityEngine.Animator","GetNextAnimatorStateInfo","System.Int32","UnityEngine.AnimatorStateInfo");
        const int n=list?length(list->get()):0;
        bool blending=false;
        Ref incoming;
        if(weight && nextClips && nextState && transition &&
           api.value(transition,actor.animator->get(),blending,args) && blending)
            incoming=keep(api.call(nextClips,actor.animator->get(),args));
        const int m=incoming?length(incoming->get()):0;
        if(n<0||m<0||n>8||m>8||n+m<1){reason|=4;return {};}
        int slot=0;
        if(n+m>1){
            if(!weight){reason|=4;return {};}
            limbus_skin::DominantClip dominant;
            for(int i=0;i<n+m;++i) {
                auto candidate=keep(i<n?element(list->get(),i):element(incoming->get(),i-n));
                float value=0;
                if(!candidate || !api.value(weight,candidate->get(),value) || !dominant.push(i,value)){
                    reason|=4;return {};
                }
            }
            slot=dominant.selected();
            if(slot<0){reason|=4;return {};}
        }
        auto item=keep(slot<n?element(list->get(),slot):element(incoming->get(),slot-n));
        auto name=item?nameOf(keep(api.call(clip,item->get()))):std::string{};
        if(name.empty()||name.find('|')!=std::string::npos)return {};
        auto info=keep(api.call(slot<n?state:nextState,actor.animator->get(),args));
        float t=0;bool looping=false;
        if(!info||!api.value(time,info->get(),t)||!std::isfinite(t)||t<0){reason|=8;return {};}
        if(t>=1&&api.value(loop,info->get(),looping)&&looping)t-=std::floor(t);
        auto result=match(name,t);
        if(result.empty()){reason|=16;clockTag=animationTag(name);}
        return result;
    }
    void prepareNext(int64_t now) {
        // Look ahead only on a proven clip, never prefetch a whole pack.
        // Renderer and transforms stay untouched. Signed geometry is complete
        // in the wire, independent of the pose used for the initial read.
        auto next=std::move(nextFrame);nextFrame={};
        if(!next.actor||!next.actor->get()||millis()-now>=4||!live(next.actor->get()))return;
        auto src=keep(api.call(a.sprite,next.actor->get()));if(!src)return;
        for(const auto &key:split(ask(next.query,"skin-ahead"))){
            if(key==next.key||key.size()<8||key.size()>11||key.compare(0,7,"motion_")!=0||
               key.find_first_not_of("0123456789",7)!=std::string::npos)continue;
            const auto name=next.id+"/"+key;
            const auto *wire=frames.lookup(name);
            if(!wire)wire=frames.remember(name,ask(name,"skin-frame"));
            if(!wire)continue;
            if(std::any_of(a.idle.begin(),a.idle.end(),[&](const Lease &l){return l.cacheKey==*wire;}))continue;
            if(millis()-now<4)a.frame(leases,next.actor,src,*wire,now,next.id,true);
            break;
        }
    }
    void refreshMotionLeases() {
        if(poses.empty())return;
        for(auto &lease:leases) {
            if(lease.retired||lease.motionKey.empty())continue;
            auto it=std::find_if(actors.begin(),actors.end(),[&](const Actor &actor){
                return actor.sprite->get()==lease.component->get();
            });
            // When the Animator has already advanced its sprite, querying
            // that new clock with the previous sprite can only be stale.
            if(it==actors.end()||!lease.original||!lease.component->get()||
               api.call(a.sprite,lease.component->get())!=lease.original->get()) {lease.expired=true;continue;}
            const auto resolved=resolvePose(*it,nameOf(lease.original));
            // During a blend the animator can report no dominant clip for a frame.
            // Retain only this exact owner's unchanged body sprite; never bridge a
            // different renderer, effect layer, source pose or asset generation.
            const bool sameBody=lease.owner && it->appearance && !it->effectParent &&
                lease.owner->get()==it->appearance->get() && live(lease.owner->get()) &&
                ref_field(it->appearance->get(),"sprenderer_charactermotion",renderer)==lease.component->get();
            if(resolved.empty() && sameBody && lease.missedClock<2) {
                ++lease.missedClock;
                continue;
            }
            lease.missedClock=0;
            lease.expired=resolved!=lease.motionKey;
        }
    }
    limbus_skin::PoseCache frames;
    std::map<std::string,int64_t> retry;
    int64_t noBattleSince=0;
    std::vector<Actor> last;
    bool reported=false;
    int diagnostic=0;
    std::string owner(const std::string &tag,const std::string &atlas) const {
        std::string result;
        for(auto &id:ids){
            const auto p=tag.find("\""+id+"_");
            const bool local=p!=std::string::npos && tag.find("Appearance",p)<tag.find('"',p+1);
            const bool scoped=atlas.find("-"+id+"_")!=std::string::npos&&atlas.find("_SDAtlas-")!=std::string::npos;
            if(!local&&!scoped)continue;
            if(!result.empty())return {};
            result=id;
        }
        return result;
    }
    std::string appearanceId(const Ref &appearance) const {
        auto id=owner(quote(nameOf(appearance)),"");
        return !id.empty()?id:owner(path(appearance->get()),"");
    }
    // Some motion sprites are loose textures. Discover these via the owning
    // CharacterAppearance, never by matching a generic "idle" sprite or FX node.
    void collectMotions() {
        auto klass=api.klass("SD.CharacterAppearance");
        auto list=klass?objects(klass):ObjectListPtr{};
        int count=length(list);
        if(count<=0||count>96)return;
        int logged=0;
        for(int i=0;i<count&&actors.size()<48;++i){
            auto appearance=keep(element(list,i));
            if(!appearance||!live(appearance->get()))continue;
            auto body=keep(ref_field(appearance->get(),"sprenderer_charactermotion",renderer));
            auto id=appearanceId(appearance);
            if(id.empty())continue;
            fx.attach(a,id,appearance,body);
            if(!body)continue;
            Ref animator;
            if(poses.count(id))animator=keep(ref_field(appearance->get(),"_anim","UnityEngine.Animator"));
            collectLayers(body,appearance,animator,id);
            auto bound=std::find_if(actors.begin(),actors.end(),[&](const Actor &actor){
                return actor.sprite->get()==body->get();
            });
            if(bound!=actors.end()){
                if(bound->id==id){
                    bound->appearance=appearance;
                    bound->animator=animator;
                }
                continue;
            }
            bool activeBody=body&&live(body->get());
            auto src=activeBody?keep(api.call(a.sprite,body->get())):Ref{};
            if(diagnostic<3&&logged++<12){
                __android_log_print(ANDROID_LOG_INFO,"BybusMods",
                    "skin-motion role=%d renderer=%d active=%d sprite=%d spine=%d",i,!!body,activeBody,!!src,
                    !!ref_field(appearance->get(),"_currentSpineSkin","CharacterSpineSkin"));
            }
            // An inactive body can become live for just one frame between two
            // scene scans. Keep its exact owner, check visibility in tick().
            actors.emplace_back(body,id,appearance);
            actors.back().animator=animator;
        }
    }
    void tick(int64_t now) {
        fx.retryExactRestores(a);
        if(now>=check) {
            check=now+1000;
            const auto key=ask("","skin-generation");
            const auto token=ask("","portrait-receipt-token");
            if(token.substr(0,token.find(':'))!=(key.empty()?"off":key)){check=0;return;}
            const bool changed=key!=generation;
            const auto content=changed&&!key.empty()?ask(key,"skin-visual-content"):std::string{};
            if(changed && ask("","portrait-receipt-token")!=token){check=0;return;}
            if(changed && !content.empty() && content==visualContent) {
                // Keep the exact sprite on screen while switching an unrelated
                // archive. Reacquire paths for the new generation on demand.
                generation=key;frames.clear();retry.clear();nextFrame={};
                ++renewals;fx.renewUnchanged(token);scan=0;
            } else if(key==generation && token!=fx.receiptToken) {
                // A new acknowledgement epoch for identical assets is not a
                // content change. Keep live sprite bindings and decoded frames.
                ++renewals;fx.reset(a);fx.load(ids,token);scan=0;
            } else if(key!=generation) {
                ++reloads;layerDraws=0;fx.reset(a);a.release(leases,true);actors.clear();last.clear();frames.clear();retry.clear();reported=false;diagnostic=0;
                noBattleSince=0;
                generation=key;visualContent=content;ids=key.empty()?std::vector<std::string>{}:split(ask("","skin-units"));
                poses.clear();visualClips.clear();
                for(const auto &id:ids){
                    auto names=split(ask(id,"skin-poses"));
                    if(names.empty())continue;
                    poses.emplace(id,std::move(names));
                    auto clips=split(ask(id,"skin-clips"));
                    std::sort(clips.begin(),clips.end());
                    if(!clips.empty())visualClips.emplace(id,std::move(clips));
                }
                fx.load(ids,token);scan=0;
            }
        }
        if(!ids.empty()&&diagnostic==0){
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-bind idCount=%d renderer=%d/%d texture=%d png=%d raw=%d create=%d",
                int(ids.size()),!!a.sprite,!!a.setSprite,!!a.texture,!!(a.ctor&&(a.load||a.brief)),
                !!((a.rawCtor||a.rawLinear)&&(a.upload||a.impl)&&(a.apply||a.applyImpl)),!!(a.full||a.extended||a.create||a.shorter));
            a.diagnosticFrames=0;
            ++diagnostic;
        }
        if(ids.empty()) {
            if(!leases.empty())a.release(leases,false);
            return;
        }
        if(!active||!get_name||!get_transform||!transform_parent||!a.sprite||!a.texture)return;
        nextFrame={};
        refreshMotionLeases();
        // Always retire unclaimed surfaces before returning, including failed
        // lookups and transitions to another scene. No old frame can linger.
        struct Retire {Api &api; ~Retire(){api.retireSurfaces();}} retire{a};
        a.release(leases,false,true);
        a.animate(leases,now);
        // A pooled appearance can replace its motion renderer in the same
        // frame. Resolve the exact owner now, without waiting for a sweep.
        if(now<scan)for(const auto &actor:actors) {
            if(!actor.appearance || actor.effectParent || !actor.appearance->get())continue;
            if(!live(actor.appearance->get()))continue;
            void *body=ref_field(actor.appearance->get(),"sprenderer_charactermotion",renderer);
            if(body && actor.sprite->get()!=body){scan=0;break;}
        }
        if(now>=scan){
            scan=now+(actors.empty()?120:920);
            auto battle=api.klass("BattleUI.Operation.NewOperationController");
            auto activeBattles=battle?objects(battle):ObjectListPtr{};
            // During attacks the selection panel is briefly inactive. Do not tear
            // down healthy presentation objects on one absent controller sample.
            if(!activeBattles||length(activeBattles)==0){
                if(!noBattleSince)noBattleSince=now;
                // Selection UI is not a battle lifetime signal. Keep tracking only
                // previously matched, active battle owners during long animations.
                if(actors.empty()||(now-noBattleSince>1800&&std::none_of(actors.begin(),actors.end(),[](const Actor &p){
                    return p.sprite&&p.sprite->get()&&live(p.sprite->get());
                }))){
                    fx.reset(a);a.release(leases,true);actors.clear();last.clear();retry.clear();return;
                }
                scan=now+300;
            }else noBattleSince=0;
            last.swap(actors);actors.clear();
            auto cls=api.klass(renderer);
            auto list=cls?objects(cls):ObjectListPtr{};
            if(!list){last.swap(actors);}
            int n=list?length(list):0,sd=0,matched=0;
            for(int i=0;i<n&&i<640&&actors.size()<48;++i) {
                auto actor=keep(element(list,i));if(!actor||!live(actor->get()))continue;
                auto src=keep(api.call(a.sprite,actor->get()));if(!src)continue;
                const auto prior=std::find_if(last.begin(),last.end(),[&](const Actor &priorActor){return priorActor.sprite->get()==actor->get();});
                if(prior!=last.end()&&std::any_of(leases.begin(),leases.end(),[&](const Lease &l){
                    return l.read==a.sprite&&l.component->get()==actor->get()&&l.replacement->get()==src->get();
                })){actors.push_back(*prior);continue;}
                auto tex=keep(api.call(a.texture,src->get()));
                const auto atlas=nameOf(tex);
                const bool body=atlas.find("_SDAtlas-")!=std::string::npos;
                if(body)++sd;
                if(!body&&atlas.find("Fx_")==std::string::npos&&
                   atlas.find("FX_")==std::string::npos&&atlas.find("Sprite Atlas")==std::string::npos)continue;
                auto id=owner(path(actor->get()),atlas);
                if(id.empty())continue;
                ++matched;
                bool applied=false;
                for(auto &l:leases)if(l.component->get()==actor->get()&&l.read==a.shared)applied=true;
                if(!applied&&leases.size()<12)a.effect(leases,actor,id);
                if(body)actors.emplace_back(actor,id);
            }
            collectMotions();
            if(actors.empty() && !noBattleSince)scan=now+160;
            // Scans can coincide with the one frame when the appearance list
            // is being rebuilt. Reuse a clock only if the exact body is still
            // owned by that same appearance and Animator. Never cross units.
            for(auto &actor:actors) {
                if(!poses.count(actor.id))continue;
                auto prior=std::find_if(last.begin(),last.end(),[&](const Actor &prev){
                    return prev.id==actor.id && prev.sprite->get()==actor.sprite->get();
                });
                if(prior==last.end() || !prior->appearance || !prior->animator ||
                   !prior->appearance->get() || !prior->animator->get())continue;
                auto owner=prior->appearance->get();
                if((actor.appearance&&actor.appearance->get()!=owner) ||
                   !live(owner) || ref_field(owner,"sprenderer_charactermotion",renderer)!=actor.sprite->get() ||
                   ref_field(owner,"_anim","UnityEngine.Animator")!=prior->animator->get())continue;
                actor.appearance=prior->appearance;
                actor.animator=prior->animator;
                actor.timeline=std::move(prior->timeline);
            }
            if(diagnostic<6){
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-scan renderers=%d body=%d matched=%d actors=%d leases=%d",
                    n,sd,matched,int(actors.size()),int(leases.size()));
                ++diagnostic;
            }
        }
        fx.tick(a,now);
        for(auto &actor:actors){
            if(!live(actor.sprite->get()))continue;
            const auto bound=std::find_if(leases.begin(),leases.end(),[&](const Lease &l){
                return l.read==a.sprite&&l.component->get()==actor.sprite->get();
            });
            if(bound!=leases.end()){
                if(actor.appearance){++bodyCalls;if(!bound->retired&&(!bound->child||bound->hiddenBody))++bodyBound;}
                continue;
            }
            // Keep capacity for a complete party when temporary FX own the first slots.
            if(leases.size()>=(actor.appearance&&!actor.effectParent?36u:24u))continue;
            auto src=keep(api.call(a.sprite,actor.sprite->get()));if(!src)continue;
            auto name=nameOf(src);if(name.empty())continue;
            auto tex=keep(api.call(a.texture,src->get()));
            const auto atlas=nameOf(tex);
            const auto scoped=owner("",atlas);
            if(actor.effectParent) {
                // Never send the body fallback, a generic idle or a foreign
                // atlas into an effect layer. Require its own explicit curve.
                if((!scoped.empty()&&scoped!=actor.id)||!needsClip(actor,name))continue;
            }else if(actor.appearance){
                if(!actor.appearance->get()||!live(actor.appearance->get())||
                   !limbus_skin::directMotion(actor.id,appearanceId(actor.appearance),scoped,
                        ref_field(actor.appearance->get(),"sprenderer_charactermotion",renderer)==actor.sprite->get()))continue;
            }else{
                if(atlas.find("_SDAtlas-")==std::string::npos)continue;
                if(scoped!=actor.id&&(!scoped.empty()||owner(path(actor.sprite->get()),atlas)!=actor.id))continue;
            }
            if(actor.appearance)++bodyCalls;
            const bool timed=needsClip(actor,name);
            auto key=timed?resolvePose(actor,name):actor.id+"/"+name;
            const bool bodyClock=timed && actor.appearance && !actor.effectParent &&
                !actor.timeline.lastName.empty() && actor.timeline.lastTime>=0.;
            const bool bridge=bodyClock && key.empty() && !actor.priorKey.empty() &&
                actor.priorClip==actor.timeline.lastName && now>=actor.priorAt && now-actor.priorAt<=42 &&
                actor.timeline.lastTime>=actor.priorTime && actor.timeline.lastTime-actor.priorTime<=.035;
            if(bridge)key=actor.priorKey;
            actor.priorKey.clear();
            if(key.empty()){
                // An unresolved blend must not select another actor's clip.
                if(timed) {
                    ++unmatched;
                    const auto tag=animationTag(name);
                    if(unresolvedTrace<16&&lastUnresolved!=tag) {
                        ++unresolvedTrace;lastUnresolved=tag;
                        __android_log_print(ANDROID_LOG_INFO,"BybusMods",
                            "skin-interval source=%u clip=%u normalized=%d",tag,
                            animationTag(actor.timeline.lastName),int(actor.timeline.lastTime*1000000));
                    }
                }
                if(timed&&a.diagnosticFrames<12)a.pose(name,"unresolved-clip");
                continue;
            }
            auto wait=retry.find(key);
            if(wait!=retry.end()){
                if(now<wait->second)continue;
                retry.erase(wait);
            }
            const auto *wire=frames.lookup(key);
            if(!wire){
                auto value=ask(key,"skin-frame");
                if(frames.size()<4)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-lookup matched=%d idle=%d",!value.empty(),name=="idle");
                if(value.empty()){
                    if(actor.appearance){++missing;missTag=animationTag(name);}
                    a.pose(name,"missing");
                    // A transient bridge failure must not poison this pose
                    // for the rest of the generation.
                    // A missing preloaded frame can become available on the
                    // very next render. A negative answer is not a 1.5s lease.
                    if(retry.size()<640)retry.emplace(key,now+(timed?16:96));
                    continue;
                }
                wire=frames.remember(key,std::move(value));
            }
            if(wire&&a.frame(leases,actor.sprite,src,*wire,now,actor.id,false,actor.effectParent?Ref{}:actor.appearance)){
                if(actor.effectParent&&layerDraws++==0)
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-timed-layer-bound");
                if(actor.appearance&&(!leases.back().child||leases.back().hiddenBody))++bodyBound;
                ++draws;
                if(timed)leases.back().motionKey=key;
                if(bodyClock && !bridge && leases.back().hiddenBody) {
                    actor.priorClip=actor.timeline.lastName;actor.priorTime=actor.timeline.lastTime;
                    actor.priorKey=key;actor.priorAt=now;
                }
                a.pose(name,leases.back().mesh?"spine":leases.back().localY!=0||leases.back().localX!=0?"offset":leases.back().child?"child":"direct");
                if(!reported){
                    auto &bound=leases.back();
                    bool renderable=false;
                    api.value(a.enabled,bound.component->get(),renderable);
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-sprite-bound child=%d mesh=%d stock=%d loop=%d",
                        !!bound.child,!!bound.mesh,renderable,int(bound.loop.size()));
                }
                reported=true;
            }else if(wire) {
                // Keep the resolved path. The owner/mesh can be temporarily
                // unavailable during a motion transition or camera cut.
                a.pose(name,a.stage);
                // The active renderer can change in a single game frame.
                // Rate-limit expensive file failures, never a renderer hand-off.
                if(retry.size()<640) {
                    const std::string failure(a.stage);
                    if(failure=="attach"){++attachFailures;continue;}
                    if(failure!="await-renderer")retry[key]=now+320;
                    else if(!actor.appearance&&name.compare(0,6,"idle_f")==0)retry[key]=now+120;
                }
            }
        }
        prepareNext(now);
        if(!actors.empty()&&now-lastTelemetry>=1800){
            lastTelemetry=now;
            const auto counters=std::to_string(reloads)+","+std::to_string(renewals)+","+std::to_string(draws)+","+
                std::to_string(resolves)+","+std::to_string(unmatched)+","+std::to_string(a.handovers)+","+
                std::to_string(a.blanks)+","+std::to_string(a.preloaded)+","+std::to_string(a.consumed)+","+
                std::to_string(a.slowest)+","+std::to_string(missing)+","+std::to_string(attachFailures)+","+
                std::to_string(bodyCalls)+","+std::to_string(bodyBound)+","+std::to_string(reason)+","+
                std::to_string(timelines)+","+std::to_string(directed)+","+std::to_string(missTag)+","+
                std::to_string(clockTag);
            ask(counters,"skin-frame-stats");
            // The host overlay may be stopped while the game runs. Keep a
            // bounded transition trace at the producer, independent of the UI.
            if(traceCount<20 && (draws!=lastTraceDraws||missing+unmatched!=lastTraceMiss||directed!=lastTraceClips)){
                ++traceCount;lastTraceDraws=draws;lastTraceMiss=missing+unmatched;lastTraceClips=directed;
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-motion counters=%s",counters.c_str());
            }
        }
    }
};
// The off path never initializes a renderer for translation-only users.
static View *currentView=nullptr;
void poll(int64_t now) {static View view;currentView=&view;view.suspended=false;view.tick(now);}
void suspend(){
    if(!currentView)return;
    auto &view=*currentView;
    view.fx.retryExactRestores(view.a);
    if(!view.suspended){
        view.fx.reset(view.a);view.fx.tables.clear();
        view.a.release(view.leases,true);view.actors.clear();view.last.clear();
        view.retry.clear();view.frames.clear();view.generation.clear();view.visualContent.clear();view.ids.clear();
        view.check=0;view.suspended=true;
    }else if(!view.leases.empty())view.a.release(view.leases,false);
    // An off-selection receipt must not be stamped with the previous mod token.
    // Keep the retained restore queue, but retire expectations for the old mod.
    const auto token=ask("","portrait-receipt-token");
    if(token.substr(0,token.find(':'))=="off"&&token!=view.fx.receiptToken)view.fx.load({},token);
    // Keep ticking release while a verified live renderer still owns our art.
    if(view.leases.empty()&&!view.fx.hasPendingExactRestores())currentView=nullptr;
}
}
