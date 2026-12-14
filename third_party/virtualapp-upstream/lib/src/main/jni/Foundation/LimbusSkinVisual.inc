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
    Ref decode(const std::string &file,int &w,int &h) {
        if(!read||!destroy||!api.string_new||file.empty())return {};
        if(!ctor||(!load&&!brief)||!width||!height) {
            if(!(rawCtor||rawLinear)||!(upload||impl)||!(apply||applyImpl))return {};
            auto fields=split(ask(file.substr(file.rfind('/')+1),"skin-raw"));
            const auto dir=file.substr(0,file.rfind('/')+1);
            if(fields.size()!=3||dir.empty()||fields[0].compare(0,dir.size()+7,dir+".frame-")!=0||
               fields[0].find('/',dir.size())!=std::string::npos||fields[0].substr(fields[0].size()-5)!=".rgba")return {};
            auto filename=keep(api.string_new(fields[0].c_str()));
            if(!filename)return {};
            void *args[]={filename->get()};
            auto bytes=keep(api.call(read,nullptr,args));
            unlink(fields[0].c_str());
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
    Ref activeMesh(Lease &l) {
        l.owner=hot_portrait::visualOwner(l.component->get(),"SD.CharacterAppearance",
                                          "sprenderer_charactermotion",renderer);
        if(!l.owner)return {};
        l.skin=keep(ref_field(l.owner->get(),"_currentSpineSkin","CharacterSpineSkin"));
        if(!l.skin)return {};
        auto mesh=keep(ref_field(l.skin->get(),"_spine_renderer","UnityEngine.MeshRenderer"));
        if(!mesh&&spineMesh)mesh=keep(api.call(spineMesh,l.skin->get()));
        bool hidden=false,showing=false;
        if(!mesh||!live(mesh->get())||(forced&&(!api.value(forced,mesh->get(),hidden)||hidden))||
           !api.value(enabled,mesh->get(),showing)||!showing)return {};
        return mesh;
    }
    bool currentSkin(const Lease &l) {
        return l.mesh&&l.owner&&l.skin&&live(l.mesh->get())&&
            ref_field(l.owner->get(),"sprenderer_charactermotion",renderer)==l.component->get()&&
            ref_field(l.owner->get(),"_currentSpineSkin","CharacterSpineSkin")==l.skin->get();
    }
    void reveal(Lease &l) {
        if(l.hiddenBody)hide(l.component,false);
        if(l.hiddenMesh)hide(l.mesh,false);
        l.hiddenBody=l.hiddenMesh=false;
    }
    Method onScreen=find("UnityEngine.Renderer","get_isVisible","","System.Boolean");
    Method opacity=find("CharacterSpineSkin","get_TransparencyAlpha","","System.Single");
    bool follow(Lease &l) {
        struct Color {float r,g,b,a;};
        auto src=l.component->get(),dst=l.display->get();
        if(!src||!dst||!live(dst))return false;
        if(l.mesh&&!currentSkin(l))return false;
        auto orderSource=l.mesh?l.mesh->get():src;
        sync<int32_t>(sorting,setSorting,orderSource,dst);
        sync<int32_t>(order,setOrder,orderSource,dst);
        // A Spine idle pose leaves the source sprite intentionally transparent.
        // It is only a motion key, not a source of render state.
        if(!l.mesh)sync<Color>(tint,setTint,src,dst);
        else {
            Color color{1,1,1,1};
            float fade=1;
            if(opacity&&api.value(opacity,l.skin->get(),fade)&&fade>=0&&fade<=1)color.a=fade;
            void *args[]={&color};
            if(setTint)api.perform(setTint,dst,args);
        }
        sync<bool>(mirror,setMirror,src,dst);
        bool stock=false,skeletal=false;
        if(!api.value(enabled,src,stock)||(l.mesh&&!api.value(enabled,l.mesh->get(),skeletal)))return false;
        if(!stock&&!skeletal)return false;
        // Unity computes camera visibility after a render. Do not hide the
        // stock presentation while the new sprite is still being culled.
        bool drawn=false;
        Color actual{};
        const bool ready=api.value(onScreen,dst,drawn)&&drawn&&api.value(tint,dst,actual)&&actual.a>0;
        static unsigned confirmed=0;
        if(ready&&!l.hiddenBody&&confirmed<4) {
            ++confirmed;
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-visible mesh=%d loop=%d",!!l.mesh,int(l.loop.size()));
        }
        if(!ready){reveal(l);return true;}
        if(l.mesh&&!l.hiddenMesh&&!(l.hiddenMesh=hide(l.mesh,true)))return false;
        return l.hiddenBody||(l.hiddenBody=hide(l.component,true));
    }
    bool attach(Lease &l) {
        if(!(gameCtor||emptyCtor)||!add||!parent||!transform||!enabled||!setEnabled||!layer||!setLayer)return false;
        auto src=l.component->get();
        bool initial=false;
        bool hidden=true;
        if(!src||!api.value(enabled,src,initial)||!forced||!api.value(forced,src,hidden)||hidden)return false;
        if(!initial&&!l.mesh)return false;
        auto owner=keep(api.call(get_game_object,l.mesh?l.mesh->get():src)),anchor=keep(api.call(get_transform,src));
        auto type=keep(api.type_object(api.class_type(api.klass(renderer))));
        if(!owner||!anchor||!type)return false;
        auto go=keep(api.object_new(api.klass("UnityEngine.GameObject")));
        auto label=keep(api.string_new("BYBUS visual"));
        if(!go||!label)return false;
        void *args[]={label->get()};
        if(!api.perform(gameCtor?gameCtor:emptyCtor,go->get(),args))return false;
        const auto configure=[&](){
            auto node=keep(api.call(transform,go->get()));
            bool world=false;void *anchorArgs[]={anchor->get(),&world};
            void *addArgs[]={type->get()};
            if(!node||!api.perform(parent,node->get(),anchorArgs)||
               !sync<int32_t>(layer,setLayer,owner->get(),go->get()))return false;
            l.display=keep(api.call(add,go->get(),addArgs));
            if(!l.display)return false;
            auto dst=l.display->get();
            if(shared&&bind&&!l.mesh) {
                auto mat=keep(api.call(shared,src));
                if(mat){void *m[]={mat->get()};api.perform(bind,dst,m);}
            }
            void *arg[]={l.replacement->get()};
            if(!api.perform(setSprite,dst,arg)||api.call(sprite,dst)!=l.replacement->get()||
                !show(dst,true)||!onScreen||!tint)return false;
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
    void release(std::vector<Lease> &leases,bool clear) {
        for(auto it=leases.begin();it!=leases.end();) {
            void *object=it->component->get();
            auto current=object?api.call(it->read,object):nullptr;
            if(it->child){
                if(!clear&&current==it->original->get()&&live(object)&&follow(*it)){++it;continue;}
                reveal(*it);
                show(it->display->get(),false);
                dispose(it->child);
            }else if(!clear&&current==it->original->get()&&it->read==sprite&&object&&live(object)&&set(*it,false)){
                // The stock animator re-emitted this frame. Keep the existing
                // allocation even on runtimes without a child-renderer API.
                ++it;continue;
            }else if(object&&current==it->replacement->get()){
                if(!clear&&live(object)){++it;continue;}
                if(!set(*it,true)&&api.call(it->read,object)==it->replacement->get()){++it;continue;}
            }
            if(it->loop.empty())dispose(it->replacement);
            else for(auto &f:it->loop)dispose(f);
            dispose(it->image);it=leases.erase(it);
        }
    }
    void animate(std::vector<Lease> &leases,int64_t now) {
        for(auto &l:leases) {
            if(l.loop.size()!=16||l.cycle<200||now<l.started)continue;
            const auto frame=((now-l.started)%l.cycle)*16/l.cycle;
            auto &next=l.loop[frame];
            if(!next||l.replacement==next)continue;
            auto obj=(l.display?l.display:l.component)->get();
            if(!obj||api.call(l.read,obj)!=l.replacement->get())continue;
            void *args[]={next->get()};
            if(api.perform(l.write,obj,args)&&api.call(l.read,obj)==next->get())l.replacement=next;
        }
    }
    bool frame(std::vector<Lease> &leases,const Ref &obj,const Ref &src,const std::string &wire,int64_t now) {
        const auto spec=split(wire);
        if((spec.size()!=4&&spec.size()!=6)||!rect||!pivot||!ppu||(!full&&!extended&&!create&&!shorter)||!setSprite)return false;
        Rect r{};V2 v{};float units=0;
        if(!api.value(rect,src->get(),r)||!api.value(pivot,src->get(),v)||!api.value(ppu,src->get(),units)||
           !(r.w>0&&r.h>0&&units>0&&units<=10000))return false;
        int w=0,h=0;
        const bool animated=spec.size()==6;
        int cycle=animated?atoi(spec[5].c_str()):0;
        auto img=decode(animated?spec[4]:spec[0],w,h);
        if(animated&&(!img||w%4||h%4||w>1280||h>1280||cycle<200||cycle>60000)){
            dispose(img);
            return frame(leases,obj,src,wire.substr(0,wire.rfind('|',wire.rfind('|')-1)),now);
        }
        if(!img)return false;
        if(animated){w/=4;h/=4;}
        const float zoom=strtof(spec[1].c_str(),nullptr);
        v.x=(v.x-strtof(spec[2].c_str(),nullptr))/r.w;
        v.y=(v.y-strtof(spec[3].c_str(),nullptr))/r.h;
        units*=std::max(w/r.w,h/r.h)/zoom;
        if(!std::isfinite(units)||units<=0||units>100000||!(v.x>=0&&v.x<=1&&v.y>=0&&v.y<=1)){dispose(img);return false;}
        r={0,0,float(w),float(h)};
        uint32_t extrude=0;int32_t mesh=0;float border[4]={};bool fallback=false;
        void *args[]={img->get(),&r,&v,&units,&extrude,&mesh,border,&fallback,nullptr};
        Lease l{obj,src,{},img,sprite,setSprite,{},now,cycle,{},{},{},{},{},false,false};
        const int count=animated?16:1;
        for(int i=0;i<count;++i) {
            if(animated){r.x=float((i%4)*w);r.y=float((3-i/4)*h);}
            auto f=keep(api.call(full?full:extended?extended:create?create:shorter,nullptr,args));
            if(!f)break;
            if(i==0)l.replacement=f;
            if(animated)l.loop.push_back(f);
        }
        if(l.replacement&&(!animated||l.loop.size()==16)){
            bool visibleBody=false;
            const bool known=api.value(enabled,obj->get(),visibleBody);
            if(known&&!visibleBody)l.mesh=activeMesh(l);
            const bool child=attach(l);
            // A disabled renderer may be only an animation key. If we cannot
            // verify the child, leave the live Spine renderer untouched.
            const bool bound=child||(known&&visibleBody&&set(l,false));
            if(bound){leases.push_back(std::move(l));return true;}
        }
        if(animated)for(auto &f:l.loop)dispose(f);
        else dispose(l.replacement);
        dispose(img);
        if(animated)return frame(leases,obj,src,wire.substr(0,wire.rfind('|',wire.rfind('|')-1)),now);
        return false;
    }
    bool effect(std::vector<Lease> &leases,const Ref &obj,const std::string &id) {
        if(!shared||!bind||!copy||!prop||!destroy)return false;
        auto base=keep(api.call(shared,obj->get()));
        const auto name=nameOf(base);
        if(name.empty())return false;
        const auto wire=ask(id+"/"+name,"skin-effect");
        auto oldTex=originalImage?keep(api.call(originalImage,base->get())):Ref{};
        const auto asset=oldTex?ask(id+"/"+nameOf(oldTex),"skin-texture"):std::string();
        if(wire.empty()&&asset.empty())return false;
        auto clone=keep(api.object_new(api.klass(material)));
        void *copyArgs[]={base->get()};
        if(!clone||!api.perform(copy,clone->get(),copyArgs))return false;
        bool changed=false;
        for(const auto &line:split(wire)){
            const auto parts=split(line,',');
            if(parts.size()!=3&&parts.size()!=6)continue;
            auto key=keep(api.string_new(parts[1].c_str()));if(!key)continue;
            bool exists=false;float value[4]={};
            void *args[]={key->get(),value};
            if(!api.value(prop,clone->get(),exists,args)||!exists)continue;
            for(size_t i=2;i<parts.size();++i)value[i-2]=strtof(parts[i].c_str(),nullptr);
            if(parts[0]=="c"&&color&&parts.size()==6)changed|=api.perform(color,clone->get(),args);
            if(parts[0]=="f"&&scalar&&parts.size()==3)changed|=api.perform(scalar,clone->get(),args);
        }
        Ref img;
        if(setImage&&!asset.empty()){
            int w=0,h=0;img=decode(asset,w,h);
            if(img){void *arg[]={img->get()};changed|=api.perform(setImage,clone->get(),arg);}
        }
        Lease l{obj,base,clone,img,shared,bind,{},0,0,{},{},{},{},{},false,false};
        if(changed&&set(l,false)){leases.push_back(l);return true;}
        dispose(clone);dispose(img);return false;
    }
};
struct View {
    Api a;
    std::string generation;
    std::vector<std::string> ids;
    int64_t scan=0,check=0;
    std::vector<Lease> leases;
    std::vector<std::pair<Ref,std::string>> actors;
    std::map<std::string,std::string> frames;
    std::vector<std::pair<Ref,std::string>> last;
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
    void tick(int64_t now) {
        if(now>=check) {
            check=now+1000;
            const auto key=ask("","skin-generation");
            if(key!=generation) {
                a.release(leases,true);actors.clear();last.clear();frames.clear();reported=false;diagnostic=0;
                generation=key;ids=key.empty()?std::vector<std::string>{}:split(ask("","skin-units"));
                scan=0;
            }
        }
        if(!ids.empty()&&diagnostic==0){
            __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-bind idCount=%d renderer=%d/%d texture=%d png=%d raw=%d create=%d",
                int(ids.size()),!!a.sprite,!!a.setSprite,!!a.texture,!!(a.ctor&&(a.load||a.brief)),
                !!((a.rawCtor||a.rawLinear)&&(a.upload||a.impl)&&(a.apply||a.applyImpl)),!!(a.full||a.extended||a.create||a.shorter));
            ++diagnostic;
        }
        if(ids.empty()||!active||!get_name||!get_transform||!transform_parent||!a.sprite||!a.texture)return;
        a.release(leases,false);
        a.animate(leases,now);
        if(now>=scan){
            scan=now+920;last.swap(actors);actors.clear();
            auto battle=api.klass("BattleUI.Operation.NewOperationController");
            auto activeBattles=battle?objects(battle):ObjectListPtr{};
            if(!activeBattles||length(activeBattles)==0){a.release(leases,true);return;}
            auto cls=api.klass(renderer);
            auto list=cls?objects(cls):ObjectListPtr{};
            if(!list)return;
            int n=length(list),sd=0,matched=0;
            for(int i=0;i<n&&i<640&&actors.size()<48;++i) {
                auto actor=keep(element(list,i));if(!actor||!live(actor->get()))continue;
                auto src=keep(api.call(a.sprite,actor->get()));if(!src)continue;
                const auto prior=std::find_if(last.begin(),last.end(),[&](const std::pair<Ref,std::string> &pair){return pair.first->get()==actor->get();});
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
            if(diagnostic<6){
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-scan renderers=%d body=%d matched=%d actors=%d leases=%d",
                    n,sd,matched,int(actors.size()),int(leases.size()));
                ++diagnostic;
            }
        }
        for(auto &actor:actors){
            if(!live(actor.first->get())||leases.size()>=12)continue;
            if(std::any_of(leases.begin(),leases.end(),[&](const Lease &l){
                return l.read==a.sprite&&l.component->get()==actor.first->get();
            }))continue;
            auto src=keep(api.call(a.sprite,actor.first->get()));if(!src)continue;
            auto name=nameOf(src);if(name.empty())continue;
            auto tex=keep(api.call(a.texture,src->get()));
            const auto atlas=nameOf(tex);
            if(atlas.find("_SDAtlas-")==std::string::npos)continue;
            const auto scoped=owner("",atlas);
            if(scoped!=actor.second&&(!scoped.empty()||owner(path(actor.first->get()),atlas)!=actor.second))continue;
            auto key=actor.second+"/"+name;
            if(!frames.count(key)&&frames.size()<640){
                const auto value=ask(key,"skin-frame");
                if(frames.size()<4)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-lookup matched=%d idle=%d",!value.empty(),name=="idle");
                frames.emplace(key,value);
            }
            auto it=frames.find(key);
            if(it!=frames.end()&&!it->second.empty()&&a.frame(leases,actor.first,src,it->second,now)){
                if(!reported){
                    auto &bound=leases.back();
                    bool renderable=false;
                    api.value(a.enabled,bound.component->get(),renderable);
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-sprite-bound child=%d mesh=%d stock=%d loop=%d",
                        !!bound.child,!!bound.mesh,renderable,int(bound.loop.size()));
                }
                reported=true;break;
            }else if(it!=frames.end()&&!it->second.empty()) {
                // A stripped image decoder or unsupported pivot must not allocate every frame.
                if(frames.size()<4)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-frame-upload-rejected");
                it->second.clear();
            }
        }
    }
};
void poll(int64_t now) {static View view;view.tick(now);}
}
