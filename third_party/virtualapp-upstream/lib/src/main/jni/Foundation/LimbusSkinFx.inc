// Only render metadata is accepted here. Never instantiate a prefab or copy
// scripts out of a user bundle. Each binding belongs to a battle and generation.
struct SkinFx {
    using Vec = Api::Vector;
    struct Rgba { float r,g,b,a; };
    using Values=std::vector<float>;
    // BEGIN EXACT_PROPERTY_TRANSACTION (also replayed without Unity)
    struct ExactTransaction {
        enum Read { Ok, Missing, Failed };
        struct Operation {
            Values before,after;
            std::function<Read(Values&)> read;
            std::function<bool(const Values&)> write;
        };
        struct Pending {
            Operation op;
            Values observed;
            bool known;
            // A field was witnessed but not safely attributable to a write.
            // It may clear only when the source value is observed or its owner dies.
            bool observeOnly=false;
            size_t operation=size_t(-1);

            // Default member initializers preclude aggregate construction in C++11.
            Pending() = default;
            Pending(const Operation &opValue,const Values &values,bool knownValue,
                    bool observeOnlyValue=false,size_t operationValue=size_t(-1))
                : op(opValue),observed(values),known(knownValue),observeOnly(observeOnlyValue),operation(operationValue) {}
        };
        static bool valid(const Values &v) {
            return !v.empty()&&std::all_of(v.begin(),v.end(),[](float x){return std::isfinite(x);});
        }
        static bool curveWire(const Values &v) {
            if(v.size()!=6||!valid(v)||std::signbit(v[0])||std::signbit(v[3])||
                (v[0]!=0&&v[0]!=3)||(v[3]!=0&&v[3]!=3))return false;
            for(auto i:{1,2,4,5})if(v[i]<0||v[i]>256)return false;
            return true;
        }
        static bool vectorWire(const Values &v) {
            return v.size()==6&&valid(v)&&std::all_of(v.begin(),v.end(),[](float n){return n>= -64.f&&n<=64.f;});
        }
        static bool boolWire(const Values &v) {
            return v.size()==2&&valid(v)&&std::all_of(v.begin(),v.end(),[](float n){return !std::signbit(n)&&(n==0||n==1);});
        }
        static bool wireContract(const std::map<std::string,Values> &props) {
            const auto version=props.find("exact_v1");
            if(version==props.end()||version->second.size()!=2||version->second[0]!=1.f||
                props.size()<2||props.size()>7||version->second[1]!=float(props.size()-1))return false;
            for(const auto &row:props) {
                const auto &key=row.first;
                if(key=="exact_v1")continue;
                if(key=="exact_size_3d") {if(!boolWire(row.second))return false;}
                else if(key=="exact_size_x"||key=="exact_size_y"||key=="exact_size_z") {
                    if(!props.count("exact_size_3d")||!curveWire(row.second))return false;
                } else if(key=="exact_shape_position"||key=="exact_local_position") {
                    if(!vectorWire(row.second))return false;
                } else return false;
            }
            return true;
        }
        static bool same(const Values &a,const Values &b) {
            if(a.size()!=b.size())return false;
            for(size_t i=0;i<a.size();++i)if(a[i]!=b[i]||(a[i]==0&&std::signbit(a[i])!=std::signbit(b[i])))return false;
            return true;
        }
        static bool restore(Pending &p,bool &sourceConfirmed) {
            sourceConfirmed=false;
            Values now;
            auto state=p.op.read(now);
            if(state==Missing)return true;
            if(state!=Ok)return false;
            if(same(now,p.op.before)){sourceConfirmed=true;return true;}
            if(p.observeOnly)return false;
            // Do not overwrite later game/other-owner changes. When the first
            // readback failed, retain the obligation until ownership is known.
            if(p.known&&!same(now,p.observed))return true;
            if(!p.known&&!same(now,p.op.after))return false;
            if(!p.op.write(p.op.before))return false;
            Values back;
            sourceConfirmed=p.op.read(back)==Ok&&same(back,p.op.before);
            return sourceConfirmed;
        }
        static void settle(Pending &p,std::vector<Pending> &pending,std::vector<Pending> &proofs) {
            bool confirmed=false;
            if(!restore(p,confirmed))pending.emplace_back(std::move(p));
            else if(confirmed)proofs.emplace_back(std::move(p));
        }
        static void recheckRestores(std::vector<Pending> &proofs,std::vector<Pending> &pending,size_t before) {
            std::vector<Pending> checked;
            for(auto &p:proofs) {
                Values now;
                const auto state=p.op.read(now);
                if(state==Missing)continue;
                // Another undo may have changed the just-confirmed source.
                // Keep a watch, but no authority for another write.
                p.observeOnly=true;
                if(state!=Ok||!same(now,p.op.before))pending.emplace_back(std::move(p));
                else checked.emplace_back(std::move(p));
            }
            // While this set still owes a readback, any retry may affect
            // earlier confirmations. Retain them only until the set settles.
            if(pending.size()>before)for(auto &p:checked)pending.emplace_back(std::move(p));
        }
        static void retry(std::vector<Pending> &pending) {
            if(pending.empty())return;
            auto outstanding=std::move(pending);pending.clear();
            std::vector<Pending> proofs;
            for(auto &p:outstanding)settle(p,pending,proofs);
            recheckRestores(proofs,pending,0);
        }
        static void retire(std::vector<Pending> &active,std::vector<Pending> &pending) {
            std::vector<Pending> proofs;
            const auto before=pending.size();
            for(auto it=active.rbegin();it!=active.rend();++it)settle(*it,pending,proofs);
            active.clear();
            recheckRestores(proofs,pending,before);
        }
        static bool apply(std::vector<Operation> operations,std::vector<Pending> &active,std::vector<Pending> &pending) {
            if(operations.empty()||!active.empty()||!pending.empty())return false;
            // All getters and exact source values must pass before any setter.
            for(const auto &op:operations) {
                Values current;
                if(!op.read||!op.write||!valid(op.before)||!valid(op.after)||op.before.size()!=op.after.size()||
                    op.read(current)!=Ok||!same(current,op.before))return false;
            }
            auto abort=[&]() {
                const bool attempted=!active.empty();
                retire(active,pending);
                if(attempted)for(size_t i=0;i<operations.size();++i) {
                    if(std::any_of(pending.begin(),pending.end(),[i](const Pending &p){return p.operation==i;}))continue;
                    const auto &op=operations[i];
                    Values observed;
                    const auto state=op.read(observed);
                    // A setter or its undo may also change a previously
                    // verified axis or an unwritten guard. Do not invent
                    // ownership or report these as already restored.
                    if(state!=Missing&&(state!=Ok||!same(observed,op.before)))
                        pending.push_back({op,{},false,true,i});
                }
                return false;
            };
            for(size_t i=0;i<operations.size();++i) {
                const auto &op=operations[i];
                Values current;
                if(op.read(current)!=Ok||!same(current,op.before))return abort();
                if(same(op.before,op.after))continue;
                Pending p{op,{},false,false,i};
                bool sent=p.op.write(p.op.after);
                auto state=p.op.read(p.observed);
                p.known=state==Ok&&same(p.observed,p.op.after);
                bool accepted=sent&&p.known;
                active.emplace_back(std::move(p));
                if(!accepted)return abort();
            }
            // An immediate receipt is not the final state. Validate all
            // fields, including the guards that deliberately were not written.
            for(const auto &op:operations) {
                Values current;
                if(op.read(current)!=Ok||!same(current,op.after))return abort();
            }
            if(!active.empty())for(size_t i=0;i<operations.size();++i) {
                const auto &op=operations[i];
                // No setter was issued for a guard. The original proof lets
                // us watch it while rolling the owned fields back; a later
                // value owned by the game is never overwritten.
                if(same(op.before,op.after))active.push_back({op,op.before,true,false,i});
            }
            return true;
        }
    };
    // END EXACT_PROPERTY_TRANSACTION
    struct Recipe {
        std::map<std::string,Values> props;
        std::vector<std::string> images;
        std::string slots;
        std::vector<Values> bursts;
        bool malformed=false;
        const Values &get(const char *key) const {
            static const Values empty;
            auto it=props.find(key);
            return it==props.end()?empty:it->second;
        }
        bool has(const char *key) const {return !get(key).empty();}
        float number(const char *key,float fallback=0) const {
            const auto &v=get(key);return v.empty()?fallback:v[0];
        }
        Vec vector(const char *key,Vec fallback={}) const {
            const auto &v=get(key);return v.size()==3?Vec{v[0],v[1],v[2]}:fallback;
        }
        static float sample(const Values &v,int stride,int column,float t,float fallback=1.f){
            if(stride<=column||v.size()<size_t(stride)||v.size()%stride)return fallback;
            if(t<=v[0])return v[column];
            for(size_t i=stride;i<v.size();i+=stride){
                if(t>v[i])continue;
                float k=(t-v[i-stride])/std::max(0.00001f,v[i]-v[i-stride]);
                return v[i-stride+column]*(1-k)+v[i+column]*k;
            }
            return v[v.size()-stride+column];
        }
        void parse(const std::string &spec){
            for(const auto &row:split(spec)){
                auto v=split(row,',');if(v.size()<2){malformed=true;continue;}
                if(v[0]=="slot"&&v.size()==3){
                    if(!slots.empty())slots+='|';
                    slots+="t,"+v[1]+","+v[2];continue;
                }
                if(v[0]=="tex"){if(v.size()==2&&images.size()<8)images.push_back(v[1]);else malformed=true;continue;}
                Values a;
                for(size_t i=1;i<v.size();i++){
                    char *end=nullptr;const auto n=strtof(v[i].c_str(),&end);
                    if(!end||*end||!std::isfinite(n)){a.clear();break;}
                    if(end==v[i].c_str())malformed=true;
                    a.push_back(n);
                }
                if(a.empty()){malformed=true;continue;}
                if(v[0]=="burst"){if(a.size()==4)bursts.push_back(std::move(a));else malformed=true;}
                else if(!props.emplace(v[0],std::move(a)).second)malformed=true;
            }
        }
    };
    struct Spec {
        std::string key,path;
        char kind;
        Recipe recipe;
        bool loaded;
        const Recipe &read(){
            if(!loaded){recipe.parse(ask(key,"skin-fx-spec"));loaded=true;}
            return recipe;
        }
    };
    // Only ordinary Unity public properties with a complete signature are
    // callable. In particular, nested struct names differ between players.
    static Method nested(void *cls,const char *method,const char *type,bool write=false){
        for(auto sep:{"+","/","."}){
            auto name=std::string("UnityEngine.ParticleSystem")+sep+type;
            auto m=api.method(cls,method,write?name.c_str():"",write?"System.Void":name.c_str());
            if(m)return m;
        }
        return nullptr;
    }
    Method fromArray=find("System.Array","CreateInstance","System.Type,System.Int32","System.Array",true);
    Method putValue=find("System.Array","SetValue","System.Object,System.Int32","System.Void");
    Method gradientCtor=find("UnityEngine.Gradient",".ctor","","System.Void");
    Method gradientKeys=find("UnityEngine.Gradient","SetKeys","UnityEngine.GradientColorKey[],UnityEngine.GradientAlphaKey[]","System.Void");
    Method gradRgb=find("UnityEngine.Gradient","get_colorKeys","","UnityEngine.GradientColorKey[]");
    Method gradAlpha=find("UnityEngine.Gradient","get_alphaKeys","","UnityEngine.GradientAlphaKey[]");
    Method rgbCtor=find("UnityEngine.GradientColorKey",".ctor","UnityEngine.Color,System.Single","System.Void");
    Method alphaCtor=find("UnityEngine.GradientAlphaKey",".ctor","System.Single,System.Single","System.Void");
    Method overLife=nested(api.klass("UnityEngine.ParticleSystem"),"get_colorOverLifetime","ColorOverLifetimeModule");
    Method custom=nested(api.klass("UnityEngine.ParticleSystem"),"get_customData","CustomDataModule");
    Method start=find("UnityEngine.ParticleSystem","get_startColor","","UnityEngine.Color");
    Method setStart=find("UnityEngine.ParticleSystem","set_startColor","UnityEngine.Color","System.Void");
    Method size=find("UnityEngine.ParticleSystem","get_startSize","","System.Single");
    Method setSize=find("UnityEngine.ParticleSystem","set_startSize","System.Single","System.Void");
    Method getLocal=find("UnityEngine.Transform","get_localPosition","","UnityEngine.Vector3");
    Method setLocal=find("UnityEngine.Transform","set_localPosition","UnityEngine.Vector3","System.Void");
    Method getScale=find("UnityEngine.Transform","get_localScale","","UnityEngine.Vector3");
    Method getEuler=find("UnityEngine.Transform","get_localEulerAngles","","UnityEngine.Vector3");
    Method setEuler=find("UnityEngine.Transform","set_localEulerAngles","UnityEngine.Vector3","System.Void");
    Method gameClock=find("UnityEngine.Time","get_time","","System.Single",true);
    static Ref component(const Ref &target,const char *type){
        auto c=api.klass(type);if(!target||!c||!get_component)return {};
        auto t=keep(api.type_object(api.class_type(c)));if(!t)return {};
        void *args[]={t->get()};return keep(api.call(get_component,target->get(),args));
    }
    Ref keys(const Values &v,bool rgb){
        const int stride=rgb?4:2;
        if(!fromArray||!putValue||v.size()%stride||v.size()<size_t(stride*2)||v.size()>size_t(stride*8))return {};
        auto cls=api.klass(rgb?"UnityEngine.GradientColorKey":"UnityEngine.GradientAlphaKey");
        if(!cls)return {};
        auto t=keep(api.type_object(api.class_type(cls)));if(!t)return {};
        int count=int(v.size()/stride);
        void *a[]={t->get(),&count};
        auto result=keep(api.call(fromArray,nullptr,a));
        if(!result||length(result->get())!=count)return {};
        for(int i=0;i<count;i++){
            auto key=keep(element(result->get(),i));if(!key)return {};
            int k=i*stride;float time=v[k];Rgba value{v[k+1],rgb?v[k+2]:0.f,rgb?v[k+3]:0.f,1.f};
            void *init[]={&value,&time};
            if(!api.perform(rgb?rgbCtor:alphaCtor,key->get(),init))return {};
            void *put[]={key->get(),&i};
            if(!api.perform(putValue,result->get(),put))return {};
        }
        return result;
    }
    using Undo=std::vector<std::function<void()>>;
    template<class T> bool change(Undo &undo,const Ref &obj,Method read,Method write,T value){
        T old{},after{};
        if(!obj||!read||!write||!api.value(read,obj->get(),old))return false;
        if(std::memcmp(&old,&value,sizeof(T))==0)return true;
        void *args[]={&value};
        if(!api.perform(write,obj->get(),args))return false;
        if(!api.value(read,obj->get(),after)){void *back[]={&old};api.perform(write,obj->get(),back);return false;}
        undo.emplace_back([obj,read,write,old,after]()mutable{
            T now{};
            if(obj->get()&&api.value(read,obj->get(),now)&&std::memcmp(&now,&after,sizeof(T))==0){
                T restore=old;void *back[]={&restore};api.perform(write,obj->get(),back);
            }
        });
        return true;
    }
    bool colors(Undo &undo,const Ref &ps,const Recipe &r){
        if(!gradientCtor||!gradientKeys||!overLife||(!r.has("rgb")&&!r.has("alpha")))return false;
        auto module=keep(api.call(overLife,ps->get()));if(!module)return false;
        auto cls=api.object_class(module->get());
        auto read=nested(cls,"get_color","MinMaxGradient"),write=nested(cls,"set_color","MinMaxGradient",true);
        auto enabled=api.method(cls,"get_enabled","","System.Boolean");
        auto enable=api.method(cls,"set_enabled","System.Boolean","System.Void");
        auto old=keep(api.call(read,module->get()));if(!old||!write)return false;
        auto gradientClass=api.klass("UnityEngine.Gradient");
        auto valueClass=api.object_class(old->get());
        auto ctor=api.method(valueClass,".ctor","UnityEngine.Gradient","System.Void");
        if(!ctor||!gradientClass||!api.is_value_type(valueClass))return false;
        auto previous=keep(api.call(api.method(valueClass,"get_gradient","","UnityEngine.Gradient"),old->get()));
        auto rgb=r.has("rgb")?keys(r.get("rgb"),true):previous?keep(api.call(gradRgb,previous->get())):Ref{};
        auto alpha=r.has("alpha")?keys(r.get("alpha"),false):previous?keep(api.call(gradAlpha,previous->get())):Ref{};
        if(!rgb||!alpha)return false;
        auto grad=keep(api.object_new(gradientClass));
        auto box=keep(api.object_new(valueClass));
        if(!grad||!box||!api.perform(gradientCtor,grad->get()))return false;
        void *arr[]={rgb->get(),alpha->get()},*init[]={grad->get()};
        if(!api.perform(gradientKeys,grad->get(),arr)||!api.perform(ctor,box->get(),init))return false;
        void *args[]={api.unbox(box->get())};
        if(!args[0]||!api.perform(write,module->get(),args))return false;
        undo.emplace_back([old,module,write](){
            void *back[]={api.unbox(old->get())};if(back[0])api.perform(write,module->get(),back);
        });
        return change(undo,module,enabled,enable,true);
    }
    // Custom1.z is the dissolve/width stream in v2. Never enable a new
    // stream on an unrelated material; retain the original curve for unload.
    bool stream(Undo &undo,const Ref &ps,const Recipe &r){
        if(!r.has("v02")||!custom)return false;
        auto m=keep(api.call(custom,ps->get()));if(!m)return false;
        auto c=api.object_class(m->get());
        const std::string e="UnityEngine.ParticleSystemCustomData";
        auto components=api.method(c,"GetVectorComponentCount",e.c_str(),"System.Int32");
        bool on=false;int count=0,channel=0,slot=2;
        void *args[]={&channel,&slot,nullptr};
        if(!api.value(api.method(c,"get_enabled","","System.Boolean"),m->get(),on)||!on||
           !api.value(components,m->get(),count,args)||count<3)return false;
        for(auto sep:{"+","/","."}){
            const auto curve=std::string("UnityEngine.ParticleSystem")+sep+"MinMaxCurve";
            auto read=api.method(c,"GetVector",(e+",System.Int32").c_str(),curve.c_str());
            auto write=api.method(c,"SetVector",(e+",System.Int32,"+curve).c_str(),"System.Void");
            if(!read||!write)continue;
            auto old=keep(api.call(read,m->get(),args)),v=keep(api.call(read,m->get(),args));
            if(!old||!v||!api.is_value_type(api.object_class(v->get())))return false;
            float value=r.number("v02");
            auto setter=api.method(api.object_class(v->get()),r.has("cv")?"set_curveMultiplier":"set_constant","System.Single","System.Void");
            void *set[]={&value};
            if(!api.perform(setter,v->get(),set))return false;
            args[2]=api.unbox(v->get());if(!args[2]||!api.perform(write,m->get(),args))return false;
            undo.emplace_back([m,old,write](){int ch=0,k=2;void *back[]={&ch,&k,api.unbox(old->get())};api.perform(write,m->get(),back);});
            return true;
        }
        return false;
    }
    using Exact=ExactTransaction;
    std::vector<Exact::Pending> retiredExact;
    bool hasPendingExactRestores() const { return !retiredExact.empty(); }
    void retryExactRestores(Api &) {
        const auto count=retiredExact.size();Exact::retry(retiredExact);
        if(count!=retiredExact.size())reportEffects();
    }
    static Exact::Read exactOwner(Api &a,const Ref &owner) {
        if(!owner||!owner->get())return Exact::Missing;
        if(!a.assetAlive)return Exact::Failed;
        bool alive=false;void *args[]={owner->get()};
        if(!api.value(a.assetAlive,nullptr,alive,args))return Exact::Failed;
        return alive?Exact::Ok:Exact::Missing;
    }
    static bool curveConstants(const Ref &box,Values &out) {
        if(!box||!box->get())return false;
        auto cls=api.object_class(box->get());
        int mode=-1;float max=0,min=0;
        if(!api.is_value_type(cls)||
           !api.value(api.method(cls,"get_mode","","UnityEngine.ParticleSystemCurveMode"),box->get(),mode)||
           !api.value(api.method(cls,"get_constantMax","","System.Single"),box->get(),max)||
           !api.value(api.method(cls,"get_constantMin","","System.Single"),box->get(),min)||
           (mode!=0&&mode!=3)||!std::isfinite(max)||!std::isfinite(min)||max<0||min<0)return false;
        out={float(mode),max,min};return true;
    }
    bool exactCurve(Api &a,std::vector<Exact::Operation> &ops,const Ref &ps,const char *property,const Values &v) {
        if(!Exact::curveWire(v)||!ps||!a.assetAlive)return false;
        auto getter=nested(api.klass("UnityEngine.ParticleSystem"),"get_main","MainModule");
        auto module=keep(api.call(getter,ps->get()));if(!module)return false;
        auto cls=api.object_class(module->get());
        auto get=nested(cls,(std::string("get_")+property).c_str(),"MinMaxCurve");
        auto set=nested(cls,(std::string("set_")+property).c_str(),"MinMaxCurve",true);
        auto probe=keep(api.call(get,module->get()));Values initial;
        if(!set||!curveConstants(probe,initial))return false;
        auto c=api.object_class(probe->get());
        auto setMode=api.method(c,"set_mode","UnityEngine.ParticleSystemCurveMode","System.Void");
        auto setMax=api.method(c,"set_constantMax","System.Single","System.Void");
        auto setMin=api.method(c,"set_constantMin","System.Single","System.Void");
        if(!setMode||!setMax||!setMin)return false;
        ops.push_back({Values(v.begin(),v.begin()+3),Values(v.begin()+3,v.end()),
            [&a,ps,module,get](Values &out) {
                auto alive=exactOwner(a,ps);if(alive!=Exact::Ok)return alive;
                if(!module||!module->get())return Exact::Failed;
                return curveConstants(keep(api.call(get,module->get())),out)?Exact::Ok:Exact::Failed;
            },
            [ps,module,get,set,setMode,setMax,setMin](const Values &value) {
                if(value.size()!=3||!ps->get()||!module->get())return false;
                // Copy the current boxed public value type: dormant curves and
                // all other fields remain unchanged. No private layout writes.
                auto box=keep(api.call(get,module->get()));if(!box)return false;
                int mode=int(value[0]);float max=value[1],min=value[2];
                void *m[]={&mode},*x[]={&max},*n[]={&min};
                if(!api.perform(setMode,box->get(),m)||!api.perform(setMax,box->get(),x)||!api.perform(setMin,box->get(),n))return false;
                Values check;if(!curveConstants(box,check)||!Exact::same(check,value))return false;
                void *args[]={api.unbox(box->get())};
                return args[0]&&api.perform(set,module->get(),args);
            }});
        return true;
    }
    bool exactVector(Api &a,std::vector<Exact::Operation> &ops,const Ref &owner,const Ref &object,
                     Method get,Method set,const Values &v) {
        if(!Exact::vectorWire(v)||!owner||!object||!get||!set||!a.assetAlive)return false;
        ops.push_back({Values(v.begin(),v.begin()+3),Values(v.begin()+3,v.end()),
            [&a,owner,object,get](Values &out) {
                auto alive=exactOwner(a,owner);if(alive!=Exact::Ok)return alive;
                if(!object||!object->get())return Exact::Failed;
                Vec p{};if(!api.value(get,object->get(),p))return Exact::Failed;
                out={p.x,p.y,p.z};return Exact::valid(out)?Exact::Ok:Exact::Failed;
            },
            [object,set](const Values &v) {
                if(v.size()!=3||!object->get())return false;
                Vec p{v[0],v[1],v[2]};void *args[]={&p};
                return api.perform(set,object->get(),args);
            }});
        return true;
    }
    bool exactApply(Api &a,const Ref &node,const Recipe &r,std::vector<Exact::Pending> &active) {
        if(r.malformed||!Exact::wireContract(r.props)||!r.images.empty()||!r.slots.empty()||!r.bursts.empty())return false;
        std::vector<Exact::Operation> ops;
        auto ps=component(node,"UnityEngine.ParticleSystem");
        if(r.has("exact_size_3d")) {
            const auto &v=r.get("exact_size_3d");
            if(!ps||!Exact::boolWire(v)||!a.assetAlive)return false;
            auto module=keep(api.call(nested(api.klass("UnityEngine.ParticleSystem"),"get_main","MainModule"),ps->get()));
            if(!module)return false;
            auto cls=api.object_class(module->get());
            auto get=api.method(cls,"get_startSize3D","","System.Boolean");
            auto set=api.method(cls,"set_startSize3D","System.Boolean","System.Void");
            if(!get||!set)return false;
            ops.push_back({Values{v[0]},Values{v[1]},
                [&a,ps,module,get](Values &out) {
                    auto alive=exactOwner(a,ps);if(alive!=Exact::Ok)return alive;
                    if(!module||!module->get())return Exact::Failed;
                    bool flag=false;if(!api.value(get,module->get(),flag))return Exact::Failed;
                    out={flag?1.f:0.f};return Exact::Ok;
                },
                [module,set](const Values &v) {
                    if(v.size()!=1||!module->get())return false;
                    bool flag=v[0]==1;void *args[]={&flag};return api.perform(set,module->get(),args);
                }});
        }
        for(auto axis:{"x","y","z"}) {
            auto key=std::string("exact_size_")+axis;
            auto property=std::string("startSize")+char(axis[0]-'a'+'A');
            if(r.has(key.c_str())&&!exactCurve(a,ops,ps,property.c_str(),r.get(key.c_str())))return false;
        }
        if(r.has("exact_shape_position")) {
            if(!ps)return false;
            auto get=nested(api.klass("UnityEngine.ParticleSystem"),"get_shape","ShapeModule");
            auto shape=keep(api.call(get,ps->get()));if(!shape)return false;
            auto cls=api.object_class(shape->get());
            if(!exactVector(a,ops,ps,shape,api.method(cls,"get_position","","UnityEngine.Vector3"),
                api.method(cls,"set_position","UnityEngine.Vector3","System.Void"),r.get("exact_shape_position")))return false;
        }
        if(r.has("exact_local_position")&&!exactVector(a,ops,node,node,getLocal,setLocal,r.get("exact_local_position")))return false;
        if(ask("","portrait-receipt-token")!=receiptToken)return false;
        if(!Exact::apply(std::move(ops),active,retiredExact))return false;
        if(ask("","portrait-receipt-token")==receiptToken)return true;
        Exact::retire(active,retiredExact);
        return false;
    }
    // V2 clone nodes can be authored on a PC with a shader which does not
    // exist on the phone. Render the pack's own transparent sprites at the
    // authored parent instead of cloning a template and its MonoBehaviours.
    struct Picture {Ref sprite,texture;float aspect;};
    std::map<std::string,Picture> pictures;
    size_t bytes=0;
    Picture *picture(Api &a,const std::string &file){
        auto it=pictures.find(file);if(it!=pictures.end())return &it->second;
        if(!a.destroy||!(a.full||a.extended||a.create||a.shorter)||pictures.size()>=32||bytes>=24*1024*1024)return nullptr;
        int w=0,h=0;auto tex=a.decode(file,w,h);if(!tex)return nullptr;
        if(w<=0||h<=0||size_t(w)*h*4+bytes>24*1024*1024){a.dispose(tex);return nullptr;}
        Rect rect{0,0,float(w),float(h)};V2 pivot{.5f,.5f};
        float units=float(std::max(w,h));uint32_t ext=0;int mode=0;float border[4]={};bool fallback=false;
        void *args[]={tex->get(),&rect,&pivot,&units,&ext,&mode,border,&fallback,nullptr};
        auto sp=keep(api.call(a.full?a.full:a.extended?a.extended:a.create?a.create:a.shorter,nullptr,args));
        float ppu=0.f;
        if(!sp||!api.value(a.ppu,sp->get(),ppu)||!(ppu>0.f)){a.dispose(sp);a.dispose(tex);return nullptr;}
        bytes+=size_t(w)*h*4;
        return &pictures.emplace(file,Picture{sp,tex,ppu/units}).first->second;
    }
    struct Particle {
        Ref go,node,draw;
        float born=0,life=0,angle=0,spin=0,w=1,h=1;
        Vec p{},v{};Rgba tint{};
        bool visible=false;
    };
    int allocated=0,spawned=0,touched=0,gradients=0,matched=0,mapped=0;
    struct Emitter {
        Ref anchor,source,body;
        bool tracked=false;
        const Recipe *r=nullptr;
        bool running=false;
        int64_t nextCheck=0;
        float start=0,previous=-1;
        std::vector<Particle> pool;
        unsigned seed=1234567;
        float random(){seed=1664525u*seed+1013904223u;return float(seed>>8)/16777216.f;}
        float pick(const char *key,float fallback=0){
            const auto &v=r->get(key);return v.size()<2?fallback:v[0]+(v[1]-v[0])*random();
        }
    };
    template<class T> static bool assign(Method m,const Ref &dest,T v){
        void *args[]={&v};return dest&&dest->get()&&api.perform(m,dest->get(),args);
    }
    bool create(Api &a,Emitter &e,Particle &p,Picture &asset){
        if(allocated>=(e.tracked?160:64)||!a.gameCtor||!a.add||!a.transform||!a.parent||!a.setSprite||!setLocal||!a.setScale||!a.setTint)return false;
        auto go=keep(api.object_new(api.klass("UnityEngine.GameObject")));
        auto name=keep(api.string_new("BYBUS particle"));if(!go||!name)return false;
        void *ctor[]={name->get()};if(!api.perform(a.gameCtor,go->get(),ctor))return false;
        auto node=keep(api.call(a.transform,go->get()));
        auto type=keep(api.type_object(api.class_type(api.klass(renderer))));
        auto owner=keep(api.call(get_game_object,e.anchor->get()));
        if(!node||!owner||!type){a.dispose(go);return false;}
        bool world=false;
        void *parent[]={e.anchor->get(),&world},*args[]={type->get()};
        auto draw=keep(api.call(a.add,go->get(),args));
        void *spriteArg[]={asset.sprite->get()};
        if(!draw||!api.perform(a.parent,node->get(),parent)||
           !a.sync<int32_t>(a.layer,a.setLayer,owner->get(),go->get())||
           !api.perform(a.setSprite,draw->get(),spriteArg)||api.call(a.sprite,draw->get())!=asset.sprite->get()){
            a.dispose(go);return false;
        }
        if(e.body&&e.body->get()){
            a.sync<int32_t>(a.sorting,a.setSorting,e.body->get(),draw->get());
            a.sync<int32_t>(a.order,a.setOrder,e.body->get(),draw->get());
        }
        if(e.r->has("order"))assign(a.setOrder,draw,int(e.r->number("order")));
        a.show(draw->get(),false);
        p.go=go;p.node=node;p.draw=draw;++allocated;return true;
    }
    void emit(Api &a,Emitter &e,float born,int count,float time,int &budget){
        const auto &r=*e.r;
        const int limit=std::min(32,int(r.number("cap",24)));
        for(int index=0;index<count&&budget>0;index++){
            float life=e.pick("life",1);if(time-born>=life)continue;
            auto it=std::find_if(e.pool.begin(),e.pool.end(),[&](const Particle &p){return time-p.born>=p.life;});
            if(it==e.pool.end()&&int(e.pool.size())>=limit)break;
            auto asset=picture(a,r.images[e.seed%r.images.size()]);if(!asset)return;
            if(it==e.pool.end()){
                Particle p;if(!create(a,e,p,*asset))return;
                e.pool.push_back(p);it=e.pool.end()-1;
            }else if(r.images.size()>1){
                void *args[]={asset->sprite->get()};api.perform(a.setSprite,it->draw->get(),args);
            }
            --budget;
            auto &p=*it;
            p.born=born;p.life=life;
            auto pos=r.vector("pos"),origin=r.vector("origin"),area=r.vector("region");
            auto scale=r.vector("scale",{1,1,1});
            p.p={pos.x+origin.x+(e.random()-.5f)*area.x,pos.y+origin.y+(e.random()-.5f)*area.y,pos.z+origin.z+(e.random()-.5f)*area.z};
            float dir=e.random()*6.2831853f,speed=e.pick("speed");
            p.v={e.pick("x")+speed*std::cos(dir),e.pick("y")+speed*std::sin(dir),e.pick("z")};
            p.angle=r.vector("angle").z+e.pick("rot")*57.29578f;p.spin=e.pick("spin")*57.29578f;
            float s=e.pick("size",1.f);
            p.w=scale.x*s*asset->aspect;p.h=scale.y*e.pick("height",s)*asset->aspect;
            auto &ca=r.get("ca"),&cb=r.get("cb"),&base=r.get("start");
            float mix=e.random();
            auto ch=[&](int k){return ca.size()==4&&cb.size()==4?ca[k]+(cb[k]-ca[k])*mix:base.size()==4?base[k]:1.f;};
            p.tint={ch(0),ch(1),ch(2),ch(3)};
        }
    }
    void update(Api &a,Emitter &e,float now,int &budget){
        auto &r=*e.r;
        if(!e.anchor||!e.anchor->get()||!live(e.anchor->get())){
            if(e.running)for(auto &p:e.pool){
                if(p.visible&&p.draw->get())a.show(p.draw->get(),false);
                p.visible=false;p.life=0;
            }
            e.running=false;return;
        }
        if(!e.running||now<e.start){
            e.running=true;e.start=now;e.previous=-.001f;
            if(r.has("warm")&&r.has("loop"))e.start-=std::min(4.f,r.number("life",1.f));
        }
        const float t=now-e.start;
        for(const auto &v:r.bursts)for(int k=0;k<int(v[2]);k++){
            float when=v[0]+v[3]*k;if(when>e.previous&&when<=t)emit(a,e,when,int(v[1]),t,budget);
        }
        auto rate=r.number("rate");
        if(rate>0&&(r.has("loop")||t<r.number("duration",5.f))){
            int end=int(t*rate);
            for(int k=std::max(end-31,int(std::floor(e.previous*rate))+1);k<=end;k++)emit(a,e,float(k)/rate,1,t,budget);
        }
        e.previous=t;
        const auto &rgb=r.get("rgb"),&alpha=r.get("alpha");
        for(auto &p:e.pool){
            if(!p.draw->get())continue;
            float age=t-p.born;
            if(age<0||age>=p.life){
                if(p.visible)a.show(p.draw->get(),false);
                p.visible=false;continue;
            }
            float ratio=age/p.life;
            float sx=Recipe::sample(r.get("sx"),2,1,ratio);
            float sy=Recipe::sample(r.get("sy"),2,1,ratio,sx);
            auto col=p.tint;
            col.r*=Recipe::sample(rgb,4,1,ratio);col.g*=Recipe::sample(rgb,4,2,ratio);
            col.b*=Recipe::sample(rgb,4,3,ratio);col.a*=Recipe::sample(alpha,2,1,ratio);
            Vec pos{p.p.x+p.v.x*age,p.p.y+p.v.y*age,p.p.z+p.v.z*age};
            Vec scale{std::max(-64.f,std::min(64.f,sx*p.w)),std::max(-64.f,std::min(64.f,sy*p.h)),1.f};
            if(!assign(setLocal,p.node,pos)||!assign(a.setScale,p.node,scale)||!assign(a.setTint,p.draw,col))continue;
            if(setEuler)assign(setEuler,p.node,Vec{0,0,p.angle+p.spin*age});
            if(!p.visible&&a.show(p.draw->get(),true)){p.visible=true;spawned++;}
        }
    }
    // A sheet with several external sprites is not a main-texture override.
    // Sample existing particles in one bounded, read-only call. The engine keeps
    // ownership of velocity, noise, collisions and simulation space. Never write
    // into the game's particle buffer. Use the seed rather than the array slot,
    // because the particle list is compacted on every death.
    struct Multi {
        Emitter emitter;
        bool hidden=false;
    };
    std::map<void*,Multi> sheets;
    Ref sampleArray;
    Method particles=nullptr,samplePosition=nullptr,seed=nullptr,life=nullptr,remaining=nullptr;
    Method count=find("UnityEngine.ParticleSystem","get_particleCount","","System.Int32");
    Method space=find("UnityEngine.ParticleSystem","get_simulationSpace","","UnityEngine.ParticleSystemSimulationSpace");
    bool sampleTried=false;
    static constexpr int maxSamples=96;
    bool prepareSamples(){
        if(sampleArray)return true;
        if(sampleTried||!fromArray||!count||!space)return false;
        sampleTried=true;
        auto cl=api.klass("BYBUS.UnityParticle");
        if(!cl||!api.is_value_type(cl))return false;
        auto name=api.type(api.class_type(cl))+"[]";
        particles=find("UnityEngine.ParticleSystem","GetParticles",name.c_str(),"System.Int32");
        samplePosition=api.method(cl,"get_position","","UnityEngine.Vector3");
        life=api.method(cl,"get_startLifetime","","System.Single");
        remaining=api.method(cl,"get_remainingLifetime","","System.Single");
        seed=api.method(cl,"get_randomSeed","","System.UInt32");
        if(!particles||!samplePosition||!life||!remaining||!seed)return false;
        auto t=keep(api.type_object(api.class_type(cl)));if(!t)return false;
        int cap=maxSamples;void *args[]={t->get(),&cap};
        auto buf=keep(api.call(fromArray,nullptr,args));
        if(!buf||length(buf->get())!=cap)return false;
        sampleArray=buf;return true;
    }
    void revealSheet(Api &a,Multi &m,bool release){
        auto &e=m.emitter;
        if(m.hidden&&a.aliveAsset(e.body))a.hide(e.body,false);
        m.hidden=false;
        for(auto &p:e.pool){
            if(p.visible&&a.aliveAsset(p.draw))a.show(p.draw->get(),false);
            p.visible=false;
            if(release){if(a.aliveAsset(p.go))a.dispose(p.go);--allocated;}
        }
        if(release)e.pool.clear();
    }
    bool drawSheet(Api &a,Multi &m,int &budget){
        auto &e=m.emitter;const auto &r=*e.r;
        int n=0,mode=-1,got=0;
        if(!e.source->get()||!e.body->get()||!live(e.source->get())||
           !api.value(count,e.source->get(),n)||n<=0||n>maxSamples||
           !api.value(space,e.source->get(),mode)||(mode!=0&&mode!=1))return false;
        bool enabledNow=false,forcedOff=false;
        if(!api.value(a.enabled,e.body->get(),enabledNow)||!enabledNow||
           !api.value(a.forced,e.body->get(),forcedOff)||forcedOff!=m.hidden)return false;
        void *args[]={sampleArray->get()};
        if(!api.value(particles,e.source->get(),got,args)||n!=got)return false;
        for(int i=0;i<got;i++){
            auto q=keep(element(sampleArray->get(),i));uint32_t key=0;Vec pos{};float ttl=0,left=0;
            if(!q||!api.value(seed,q->get(),key)||!api.value(samplePosition,q->get(),pos)||
               !api.value(life,q->get(),ttl)||!api.value(remaining,q->get(),left)||
               !(ttl>0)||!std::isfinite(ttl)||!std::isfinite(left))return false;
            e.seed=key;
            const auto ix=std::min(size_t(e.random()*r.images.size()),r.images.size()-1);
            auto pic=picture(a,r.images[ix]);if(!pic)return false;
            if(size_t(i)==e.pool.size()){
                Particle p;if(budget<=0||!create(a,e,p,*pic))return false;
                --budget;e.pool.push_back(p);
            }
            auto &p=e.pool[i];
            auto draw=p.draw->get();if(!draw||!p.node->get())return false;
            if(api.call(a.sprite,draw)!=pic->sprite->get()){
                void *spriteArgs[]={pic->sprite->get()};
                if(!api.perform(a.setSprite,draw,spriteArgs)||api.call(a.sprite,draw)!=pic->sprite->get())return false;
            }
            const float t=std::max(0.f,std::min(1.f,1.f-left/ttl));
            float w=e.pick("size",1)*pic->aspect,h=e.pick("height",w/pic->aspect)*pic->aspect;
            const auto &rgb=r.get("rgb"),&alpha=r.get("alpha"),&base=r.get("start");
            auto channel=[&](int k){return (base.size()==4?base[k]:1.f)*
                (k==3?Recipe::sample(alpha,2,1,t):Recipe::sample(rgb,4,k+1,t));};
            float x=Recipe::sample(r.get("sx"),2,1,t),y=Recipe::sample(r.get("sy"),2,1,t,x);
            const float z=(e.pick("rot")+e.pick("spin")*(ttl-left))*57.29578f;
            if(!assign(mode==0?setLocal:a.setPosition,p.node,pos)||
               !assign(a.setScale,p.node,Vec{std::min(w*x,64.f),std::min(h*y,64.f),1.f})||
               !assign(a.setTint,p.draw,Rgba{channel(0),channel(1),channel(2),channel(3)}))return false;
            if(setEuler)assign(setEuler,p.node,Vec{0.f,0.f,z});
        }
        // Only switch the visual after every current particle has an image.
        // A failed upload, a busy frame or a missing API leaves the emitter visible.
        for(size_t i=0;i<e.pool.size();i++){
            bool show=i<size_t(got);
            auto &p=e.pool[i];
            if(p.visible!=show){
                if(!a.show(p.draw->get(),show))return false;
                p.visible=show;if(show)++spawned;
            }
        }
        if(!m.hidden)m.hidden=a.hide(e.body,true);
        return m.hidden;
    }
    using Table=std::map<std::string,std::vector<Spec>>;
    std::map<std::string,Table> tables;
    struct Target {
        Ref node,root;
        std::string id;
        Undo restore;
        std::vector<Lease> materials;
        std::vector<Exact::Pending> exact;
    };
    std::vector<Target> targets;
    // A portable appearance can contain hundreds of stock particle systems.
    // Keep these strictly local to that actor, out of the shared FX budget.
    struct PendingColor { Ref node,root; Spec *spec; };
    std::vector<PendingColor> pendingColors;
    std::vector<Target> colorTargets;
    std::vector<Emitter> emitters;
    std::map<std::string,Ref> roots;
    int64_t nextLookup=0,nextShared=0,nextDraw=0;
    int lastReport=-1;
    std::map<std::string,bool> exactExpected,exactObserved,exactRejected;
    std::string lastEffectsReport,receiptToken;
    void reportEffects() {
        const auto wire=std::to_string(roots.size())+","+std::to_string(matched)+","+std::to_string(touched)+","+
            std::to_string(gradients)+","+std::to_string(mapped)+","+std::to_string(spawned)+","+
            std::to_string(exactExpected.size())+","+std::to_string(exactObserved.size())+","+
            std::to_string(exactRejected.size())+","+std::to_string(retiredExact.size());
        if(wire==lastEffectsReport)return;
        lastEffectsReport=wire;
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-fx receipt owners,matched,bound,gradients,textures,drawn,exactExpected,exactObserved,exactRejected,restorePending=%s",wire.c_str());
        if(!receiptToken.empty())ask(receiptToken+"|"+wire,"skin-fx-report");
    }
    static std::string normalized(std::string key){
        if(key.size()>=7&&key.compare(key.size()-7,7,"(Clone)")==0){
            key.resize(key.size()-7);if(!key.empty()&&key.back()==' ')key.pop_back();
        }
        return key;
    }
    static bool suffix(const std::string &actual,const std::string &requested){
        const auto a=actual.size(),b=requested.size();
        return b&&b<=a&&(a==b||actual[a-b-1]=='/')&&actual.compare(a-b,b,requested)==0;
    }
    // The renderer independently checked the complete visual content key.
    // Keep current emitters alive, but do not attribute a previous observation
    // to the new selection.
    void renewUnchanged(const std::string &token) {
        receiptToken=token;
        exactObserved.clear();exactRejected.clear();lastEffectsReport.clear();
        nextShared=nextLookup=0;
    }
    void load(const std::vector<std::string> &ids,const std::string &token){
        receiptToken=token;
        pendingColors.clear();
        tables.clear();lastReport=-1;exactExpected.clear();exactObserved.clear();exactRejected.clear();lastEffectsReport.clear();
        for(const auto &id:ids){
            const auto wire=ask(id,"skin-fx-index");
            for(const auto &line:split(wire,'\n')){
                const auto row=split(line);
                if(row.size()!=3||row[0].size()!=1||row[2].empty())continue;
                const auto leaf=row[2].substr(row[2].rfind('/')+1);
                auto key=id+"/"+row[1];
                tables[id][leaf].push_back({key,row[2],row[0][0],{},false});
                if(row[0]=="E")exactExpected.emplace(key,true);
            }
        }
        reportEffects();
    }
    static std::string hierarchy(const Ref &anchor,const Ref &root){
        std::string path;
        for(auto cur=anchor;cur&&cur->get()&&path.size()<512;cur=keep(api.call(transform_parent,cur->get()))){
            if(root&&root->get()==cur->get())return path;
            auto part=normalized(nameOf(cur));
            if(part.empty()||part.find('/')!=std::string::npos)break;
            path=part+(path.empty()?"":"/"+path);
        }
        return root?std::string():path;
    }
    // Bind exactly one rendering component. Only the fixed numeric trail
    // properties below are writable. The manifest cannot name a field.
    template<class T> bool trailField(Target &t,const Ref &trail,const char *key,const char *type,T value){
        if(!api.set_trail_value||!api.field||!api.field_flags||!api.field_type||!api.field_value)return false;
        const auto f=api.field(api.object_class(trail->get()),key);
        if(!f||(api.field_flags(f)&0x70u)||api.type(api.field_type(f))!=type)return false;
        T old{},after{};
        api.field_value(trail->get(),f,&old);
        if(std::memcmp(&old,&value,sizeof(T))==0)return true;
        api.set_trail_value(trail->get(),f,&value);
        api.field_value(trail->get(),f,&after);
        if(std::memcmp(&after,&value,sizeof(T))!=0){api.set_trail_value(trail->get(),f,&old);return false;}
        t.restore.emplace_back([trail,f,old,after](){
            if(!trail->get())return;
            T current{},back=old;api.field_value(trail->get(),f,&current);
            if(!std::memcmp(&current,&after,sizeof(T)))api.set_trail_value(trail->get(),f,&back);
        });
        return true;
    }
    bool trailValues(Target &t,const Recipe &r){
        auto trail=component(t.node,"VfxObjectZigZagTrail");
        if(!trail||api.object_class(trail->get())!=api.klass("VfxObjectZigZagTrail"))return false;
        for(auto k:{"_speedMin","_speedMax","_straightDistanceMin","_straightDistanceMax",
                   "_targetDistanceMin","_targetDistanceMax","_ratePerSecond","_widthMin","_widthMax",
                   "_trailTimeMin","_trailTimeMax","_diagonalAngle"})
            if(r.has(k))trailField(t,trail,k,"System.Single",r.number(k));
        for(auto k:{"_spawnRangeMin","_spawnRangeMax","_straightDirection"})
            if(r.get(k).size()==3)trailField(t,trail,k,"UnityEngine.Vector3",r.vector(k));
        return !t.restore.empty();
    }
    bool bind(Api &a,const Ref &node,const Ref &root,const Ref &body,const std::string &id,Spec &s){
        const auto &r=s.read();
        if(s.kind=='C'){
            if(emitters.size()>=512||r.images.empty()||(!r.has("rate")&&r.bursts.empty()))return false;
            Emitter e;
            e.anchor=node;e.source=root;e.body=body;e.r=&r;
            e.seed^=unsigned(emitters.size()+1)*2654435761u;
            emitters.emplace_back(std::move(e));return true;
        }
        if(targets.size()>=256) {
            if(s.kind=='E'){exactRejected.emplace(s.key,true);reportEffects();}
            return false;
        }
        if(s.kind=='E'||r.has("exact_v1")) {
            // Pending restoration is a transient gate, not a permanent reject.
            if(!retiredExact.empty()||ask("","portrait-receipt-token")!=receiptToken)return false;
            Target target{node,root,id,{},{},{}};
            if(!exactApply(a,node,r,target.exact)) {
                exactRejected.emplace(s.key,true);reportEffects();
                __android_log_print(ANDROID_LOG_WARN,"BybusMods","skin-fx exact patch rejected: %s",s.key.c_str());
                return false;
            }
            exactObserved.emplace(s.key,true);
            targets.emplace_back(std::move(target));reportEffects();return true;
        }
        if(r.has("_ratePerSecond")){
            Target target{node,root,id,{},{}};
            if(!trailValues(target,r))return false;
            targets.emplace_back(std::move(target));return true;
        }
        auto ps=component(node,"UnityEngine.ParticleSystem");
        auto render=component(node,"UnityEngine.ParticleSystemRenderer");
        if(!ps||!render)return false;
        Target target{node,root,id,{},{}};
        auto &undo=target.restore;
        bool linked=false;
        if(r.has("hidden"))change(undo,render,a.enabled,a.setEnabled,false);
        else {
            if(colors(undo,ps,r))++gradients;
            stream(undo,ps,r);
            const auto &v=r.get("start");
            if(v.size()==4)change(undo,ps,start,setStart,Rgba{v[0],v[1],v[2],v[3]});
            if(r.has("size")&&r.get("size").back()==r.number("size"))change(undo,ps,size,setSize,r.number("size"));
            if(r.has("pos"))change(undo,node,getLocal,setLocal,r.vector("pos"));
            if(r.has("angle"))change(undo,node,getEuler,setEuler,r.vector("angle"));
            if(r.has("scale"))change(undo,node,getScale,a.setScale,r.vector("scale"));
            if(r.images.size()>1 && sheets.size()<8 && a.forced && a.setForced && prepareSamples()){
                auto &e=sheets[node->get()].emitter;
                e.anchor=node;e.source=ps;e.body=render;e.r=&r;e.tracked=true;linked=true;
            }else{
                const auto source=r.images.size()==1?picture(a,r.images.front()):nullptr;
                if((source||!r.slots.empty()) && a.effect(target.materials,render,id,
                    source?r.images.front():"",r.slots,source?source->texture:Ref{}))++mapped;
            }
        }
        const bool ok=linked||!undo.empty()||!target.materials.empty();
        if(ok)targets.emplace_back(std::move(target));
        return ok;
    }
    void attach(Api &a,const std::string &id,const Ref &appearance,const Ref &body){
        auto table=tables.find(id);if(table==tables.end()||!get_children||!get_component)return;
        auto root=keep(api.call(get_transform,appearance->get()));
        if(!root)return;
        auto prev=roots.find(id);
        if(prev!=roots.end()){
            if(prev->second->get()==root->get()||live(prev->second->get()))return;
            reset(a); // A recycled identity must not retain another actor's FX.
        }
        auto klass=api.klass("UnityEngine.Transform");
        if(!root||!klass)return;
        auto type=keep(api.type_object(api.class_type(klass)));if(!type)return;
        bool all=true;void *args[]={type->get(),&all};
        auto transforms=keep(api.call(get_children,appearance->get(),args));
        if(!transforms)return;
        const int count=length(transforms->get());
        if(count<=0||count>4096)return;
        roots.emplace(id,root);
        std::map<Spec*,Ref> unique;
        for(int i=0;i<count;i++){
            auto node=keep(element(transforms->get(),i));if(!node)continue;
            auto it=table->second.find(normalized(nameOf(node)));if(it==table->second.end())continue;
            const auto path=hierarchy(node,root);
            for(auto &spec:it->second)if(spec.kind!='S'&&spec.kind!='E'&&
                    (spec.kind=='P'?path==spec.path:suffix(path,spec.path))){
                if(!unique.emplace(&spec,node).second)unique[&spec]={};
            }
        }
        for(const auto &pair:unique)if(pair.second){
            ++matched;
            if(pair.first->kind=='P'){
                if(colorTargets.size()+pendingColors.size()<1024)
                    pendingColors.push_back({pair.second,root,pair.first});
            }else if(bind(a,pair.second,root,body,id,*pair.first))++touched;
        }
    }
    // Shared prefabs have to be explicitly named by the pack AND used by
    // exactly one currently present identity. A leaf such as "Fire1" is never
    // enough to color an enemy, another skin, or the background.
    void sharedEffects(Api &a){
        const auto klass=api.klass("UnityEngine.ParticleSystem");
        if(!klass||roots.empty())return;
        std::map<std::string,std::vector<Spec*>> leaves;
        for(const auto &item:roots){
            if(!item.second->get()||!live(item.second->get()))continue;
            for(auto &leaf:tables.at(item.first))for(auto &s:leaf.second)if(s.kind=='S'||s.kind=='E')leaves[leaf.first].push_back(&s);
        }
        if(leaves.empty())return;
        bool trail=false;
        for(const auto &entry:leaves)for(auto spec:entry.second)
            if(spec->read().has("_ratePerSecond"))trail=true;
        for(auto kind:{klass,trail?api.klass("VfxObjectZigZagTrail"):nullptr}){
        if(!kind)continue;
        auto arr=objects(kind);
        for(int i=0,n=std::min(640,length(arr));i<n;i++){
            auto ps=keep(element(arr,i));if(!ps)continue;
            auto node=keep(api.call(get_transform,ps->get()));
            // A changed Transform may be the emission parent's container, not
            // the ParticleSystem GameObject. Walk only real particle ancestors
            // and still require the entire declared prefab path and one owner.
            for(int depth=0;node&&node->get()&&depth<18;++depth,node=keep(api.call(transform_parent,node->get()))) {
                const auto found=leaves.find(normalized(nameOf(node)));if(found==leaves.end())continue;
                if(std::any_of(targets.begin(),targets.end(),[&](const Target &t){return t.node->get()==node->get();}))continue;
                auto tag=hierarchy(node,{});
                Spec *winner=nullptr;
                for(auto s:found->second)if(suffix(tag,s->path)){
                    if(depth>0&&!s->read().has("exact_local_position"))continue;
                    if(winner){winner=nullptr;break;}
                    winner=s;
                }
                if(winner){
                    ++matched;
                    if(bind(a,node,{},{},winner->key.substr(0,winner->key.find('/')),*winner))++touched;
                }
            }
        }
        }
    }
    void release(Api &a,Target &t){
        Exact::retire(t.exact,retiredExact);
        auto m=sheets.find(t.node->get());
        if(m!=sheets.end()){revealSheet(a,m->second,true);sheets.erase(m);}
        if(a.aliveAsset(t.node)){
            for(auto it=t.restore.rbegin();it!=t.restore.rend();++it)(*it)();
        }
        for(auto &l:t.materials){
            if(a.aliveAsset(l.component)&&api.call(l.read,l.component->get())==l.replacement->get()&&!a.set(l,true))continue;
            a.discard(l);
        }
    }
    void reset(Api &a){
        retryExactRestores(a);
        for(auto &e:emitters)for(auto &p:e.pool)if(a.aliveAsset(p.go))a.dispose(p.go);
        emitters.clear();
        pendingColors.clear();
        for(auto &t:colorTargets)release(a,t);
        colorTargets.clear();
        for(auto &t:targets)release(a,t);
        targets.clear();roots.clear();exactObserved.clear();exactRejected.clear();
        for(auto &pair:sheets)revealSheet(a,pair.second,true);
        sheets.clear();allocated=0;
        for(auto &im:pictures){a.dispose(im.second.sprite);a.dispose(im.second.texture);}
        pictures.clear();bytes=0;
        touched=gradients=matched=mapped=spawned=0;
        nextShared=nextDraw=nextLookup=0;
        reportEffects();
    }
    void applyPendingColors(Api &a){
        if(pendingColors.empty())return;
        const auto began=millis();
        for(int left=8;left>0&&!pendingColors.empty()&&millis()-began<2;--left){
            auto item=std::move(pendingColors.back());
            pendingColors.pop_back();
            if(!a.aliveAsset(item.node)||!a.aliveAsset(item.root)||
                    hierarchy(item.node,item.root)!=item.spec->path)continue;
            auto ps=component(item.node,"UnityEngine.ParticleSystem");
            if(!ps)continue;
            Target target{item.node,item.root,item.spec->key,{},{},{}};
            const auto &r=item.spec->read();
            if(colors(target.restore,ps,r))++gradients;
            const auto &v=r.get("start");
            if(v.size()==4)change(target.restore,ps,start,setStart,Rgba{v[0],v[1],v[2],v[3]});
            if(!target.restore.empty()){
                colorTargets.emplace_back(std::move(target));
                ++touched;
            }
        }
    }
    void tick(Api &a,int64_t now){
        retryExactRestores(a);
        if(tables.empty()||roots.empty())return;
        if(now>=nextLookup){
            nextLookup=now+850;
            for(auto &pair:roots)if(!a.aliveAsset(pair.second)){reset(a);return;}
        }
        applyPendingColors(a);
        if(now>=nextShared){
            nextShared=now+280;
            for(auto it=targets.begin();it!=targets.end();){
                if(!it->root&&(!a.aliveAsset(it->node)||!live(it->node->get()))){release(a,*it);it=targets.erase(it);}
                else ++it;
            }
            sharedEffects(a);
            reportEffects();
        }
        if(now<nextDraw||(emitters.empty()&&sheets.empty()))return;
        nextDraw=now+25;
        int budget=12;
        for(auto &pair:sheets)if(!drawSheet(a,pair.second,budget))revealSheet(a,pair.second,false);
        if(emitters.empty())return;
        float time=0;
        if(!api.value(gameClock,nullptr,time)||!std::isfinite(time))return;
        for(auto &e:emitters){
            if(!e.running && now<e.nextCheck)continue;
            update(a,e,time,budget);
            if(!e.running)e.nextCheck=now+60;
        }
    }
};
