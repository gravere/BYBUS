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
    Ref decode(const std::string &file,int &w,int &h) {
        if(!read||!ctor||(!load&&!brief)||!width||!height||!destroy||!api.string_new)return {};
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
            if(object&&api.call(it->read,object)==it->replacement->get()){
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
            auto obj=l.component->get();
            if(!obj||api.call(l.read,obj)!=l.replacement->get())continue;
            void *args[]={next->get()};
            if(api.perform(l.write,obj,args)&&api.call(l.read,obj)==next->get())l.replacement=next;
        }
    }
    bool frame(std::vector<Lease> &leases,const Ref &obj,const Ref &src,const std::string &wire,int64_t now) {
        const auto spec=split(wire);
        if((spec.size()!=4&&spec.size()!=6)||!rect||!pivot||!ppu||(!full&&!extended&&!create)||!setSprite)return false;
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
        Lease l{obj,src,{},img,sprite,setSprite,{},now,cycle};
        const int count=animated?16:1;
        for(int i=0;i<count;++i) {
            if(animated){r.x=float((i%4)*w);r.y=float((3-i/4)*h);}
            auto f=keep(api.call(full?full:extended?extended:create,nullptr,args));
            if(!f)break;
            if(i==0)l.replacement=f;
            if(animated)l.loop.push_back(f);
        }
        if(l.replacement&&(!animated||l.loop.size()==16)&&set(l,false)){
            if(animated)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-idle-presented");
            leases.push_back(std::move(l));return true;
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
        Lease l{obj,base,clone,img,shared,bind,{},0,0};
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
                a.release(leases,true);actors.clear();last.clear();frames.clear();reported=false;
                generation=key;ids=key.empty()?std::vector<std::string>{}:split(ask("","skin-units"));
                scan=0;
            }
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
            int n=length(list);
            for(int i=0;i<n&&i<640&&actors.size()<48;++i) {
                auto actor=keep(element(list,i));if(!actor||!live(actor->get()))continue;
                auto src=keep(api.call(a.sprite,actor->get()));if(!src)continue;
                const auto prior=std::find_if(last.begin(),last.end(),[&](const std::pair<Ref,std::string> &pair){return pair.first->get()==actor->get();});
                if(prior!=last.end()&&std::any_of(leases.begin(),leases.end(),[&](const Lease &l){
                    return l.read==a.sprite&&l.component->get()==actor->get()&&l.replacement->get()==src->get();
                })){actors.push_back(*prior);continue;}
                auto tex=keep(api.call(a.texture,src->get()));
                const auto atlas=nameOf(tex);
                if(atlas.find("_SDAtlas-")==std::string::npos&&atlas.find("Fx_")==std::string::npos&&
                   atlas.find("FX_")==std::string::npos&&atlas.find("Sprite Atlas")==std::string::npos)continue;
                auto id=owner(path(actor->get()),atlas);
                if(id.empty())continue;
                bool applied=false;
                for(auto &l:leases)if(l.component->get()==actor->get()&&l.read==a.shared)applied=true;
                if(!applied&&leases.size()<12)a.effect(leases,actor,id);
                if(atlas.find("_SDAtlas-")!=std::string::npos)actors.emplace_back(actor,id);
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
            if(owner("",nameOf(tex))!=actor.second)continue;
            auto key=actor.second+"/"+name;
            if(!frames.count(key)&&frames.size()<640)frames.emplace(key,ask(key,"skin-frame"));
            auto it=frames.find(key);
            if(it!=frames.end()&&!it->second.empty()&&a.frame(leases,actor.first,src,it->second,now)){
                if(!reported)__android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-sprite-presented");
                reported=true;break;
            }else if(it!=frames.end()&&!it->second.empty()) {
                // A stripped image decoder or unsupported pivot must not allocate every frame.
                it->second.clear();
            }
        }
    }
};
void poll(int64_t now) {static View view;view.tick(now);}
}
