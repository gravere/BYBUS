#include <dlfcn.h>
#include "LimbusAutomationRuntime.h"
#include "LimbusObservationNumber.h"
#include "LimbusShopSkillTier.h"
#include "LimbusCodeIntegrityCompat.h"
#include "LimbusManagedState.h"
#include "LimbusSpiderExecutionWitness.h"
#include "LimbusSkinMetrics.h"
#include "LimbusSkinPng.h"
#include "LimbusCaptureBudget.h"
#include "LimbusCruiseOutputs.h"
#include <time.h>
#include "LimbusModRuntime.h"
#include "LimbusTranslationRuntime.h"
#if defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
#include "LimbusMusicPlayback.h"
#endif
#if defined(BYBUS_LOCAL_VOICE_SWAP)
#include "LimbusVoiceTransaction.h"
#endif
#include "LimbusResourceBridge.h"
#include <functional>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstring>
#include <map>
#include <mutex>
#include <sstream>
#include <tuple>
#include <vector>
#include <unistd.h>
#include <android/log.h>

namespace limbus_automation {
namespace {
using Method = const void *;
using Clock = std::chrono::steady_clock;
int64_t millis() { return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count(); }
std::atomic<bool> available{false};
std::atomic<bool> background_muted{false};
CruiseMixer<bool> fmod_mixer;
CruiseMixer<float> unity_mixer;
CruiseMasterOutput master_output;
bool last_mute_request=false;
int background_frame_limit=0;
BackgroundCpuBudget cruise_cpu;
int64_t audio_checked=0;
Method audio_get=nullptr,audio_set=nullptr;
Method volume_get=nullptr,volume_set=nullptr;
std::atomic<int64_t> lease_until{0};
// A slot link requests both raycasts in the same Unity frame. Publish the
// pair together so two consecutive gestures cannot mix their endpoints.
std::atomic<uint64_t> requested_pair{0};
std::atomic<int64_t> input_until{0};
std::atomic<int64_t> released_at{0};
std::atomic<bool> fresh_target{false};
std::atomic<int64_t> input_frames{0};
std::atomic<bool> input_frame_ready{false};
int32_t last_input_frame = -1;
std::mutex result_lock;
std::string result = "{\"schema\":1,\"status\":\"waiting_for_game\"}";
void (*original_render)(Method) = nullptr;
int64_t last_capture = 0;
uint64_t generation = 0;
CaptureWalkBudget control_walk_budget;
bool initialized = false;
std::mutex initialization_lock;
limbus_runtime::Symbols deferred_symbols;
std::atomic<bool> refresh_extensions{false};

struct Api {
#if defined(BYBUS_LOCAL_BATTLE_SIDECAR)
    void *(*resolve_battle_qa_icall)(const char *) = nullptr;
#endif
    void *(*domain)();
    const void **(*assemblies)(const void *, size_t *);
    const void *(*image)(const void *);
    size_t (*class_count)(const void *);
    void *(*class_at)(const void *, size_t);
    const char *(*class_name)(void *);
    const char *(*class_namespace)(void *);
    void *(*parent)(void *);
    Method (*methods)(void *, void **);
    const char *(*method_name)(Method);
    void *(*method_class)(Method);
    bool (*is_value_type)(void *);
    uint32_t (*argc)(Method);
    uint32_t (*flags)(Method, uint32_t *);
    bool (*generic)(Method);
    const void *(*param)(Method, uint32_t);
    const void *(*returns)(Method);
    char *(*type_name)(const void *);
    void (*free_)(void *);
    void *(*invoke)(Method, void *, void **, void **);
    void *(*unbox)(void *);
    void *(*object_class)(void *);
    void *(*class_from_type)(const void *);
    void *(*object_new)(void *);
    int32_t (*value_size)(void *, uint32_t *);
    const void *(*class_type)(void *);
    void *(*type_object)(const void *);
    int32_t (*string_length)(void *);
    const uint16_t *(*string_chars)(void *);
    void *(*string_new)(const char *);
    limbus_managed::GcApi gc;
    bool (*assignable)(void *, void *);
    const void *(*field)(void *, const char *);
    const void *(*fields)(void *, void **);
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE)
    const char *(*field_name)(const void *) = nullptr;
#endif
    void *(*declaring_type)(void *) = nullptr;
    uint32_t (*field_flags)(const void *);
    const void *(*field_type)(const void *);
    void (*static_value)(const void *, void *);
    void (*field_value)(void *, const void *, void *);
    void (*set_trail_value)(void *, const void *, void *) = nullptr;
    void *(*field_object)(const void *,void *);
    std::map<std::string, void *> classes;
    std::vector<uintptr_t> entries;

    std::string type(const void *t) {
        char *p = t ? type_name(t) : nullptr;
        std::string s = p ? p : "";
        if (p) free_(p);
        return s;
    }
    Method method(void *c, const char *name, const char *args, const char *ret, bool is_static = false, bool inherited = false) {
        // IL2CPP method metadata is immutable for this runtime. Keep the complete
        // verified signature (including receiver class and flags), never object values.
        using Key=std::tuple<uintptr_t,std::string,std::string,std::string,bool,bool>;
        static thread_local std::map<Key,Method> resolved;
        const Key key{reinterpret_cast<uintptr_t>(c),name,args,ret,is_static,inherited};
        const auto found=resolved.find(key);
        if(found!=resolved.end())return found->second;
        for (int depth=0; c && depth<12; c=inherited ? parent(c) : nullptr, ++depth) {
            void *iter=nullptr;
            while (Method m=methods(c,&iter)) {
                if (strcmp(method_name(m),name) || generic(m)) continue;
                void *body=nullptr;memcpy(&body,m,sizeof(body));
                if(!body)continue; // Stripped metadata can remain without an invokable native body.
                uint32_t impl=0;
                if (((flags(m,&impl)&0x10u)!=0)!=is_static || type(returns(m))!=ret) continue;
                std::string signature;
                for (uint32_t i=0;i<argc(m);++i) { if (i) signature+=','; signature+=type(param(m,i)); }
                if (signature==args) {
                    if(resolved.size()<4096)resolved.emplace(key,m);
                    return m;
                }
            }
        }
        return nullptr;
    }
    void *invoke_boxed(Method m, void *object, void **args, void **error, bool *invoked=nullptr) {
        // All observer objects are boxed managed objects. RuntimeInvoke expects
        // an unboxed receiver only for methods declared on a value type; passing
        // the box shifts every field read by the object header (e.g. EgoGiftUIData).
        // Keep object methods and static methods on their normal calling convention.
        uint32_t impl=0;
        if(object&&!(flags(m,&impl)&0x10u)&&is_value_type(method_class(m))) {
            limbus_managed::Reference hold(gc,object,false);
            if(!hold.get())return nullptr;
            if(invoked)*invoked=true;
            return invoke(m,unbox(hold.get()),args,error);
        }
        if(invoked)*invoked=true;
        return invoke(m,object,args,error);
    }
    void *call(Method m, void *object=nullptr, void **args=nullptr) {
        if (!m) return nullptr;
        void *error=nullptr;
        void *value=invoke_boxed(m,object,args,&error);
        return error ? nullptr : value;
    }
    bool perform(Method m, void *object, void **args=nullptr) {
        if (!m || !object) return false;
        void *error=nullptr; bool invoked=false;
        invoke_boxed(m,object,args,&error,&invoked); return invoked&&error==nullptr;
    }
    template<typename T> bool value(Method m, void *object, T &out, void **args=nullptr) {
        void *boxed=call(m,object,args);
        if (!boxed) return false;
        uint32_t alignment=0;
        if(value_size(object_class(boxed),&alignment)!=sizeof(T))return false;
        void *p=unbox(boxed);
        if (!p) return false;
        memcpy(&out,p,sizeof(T));
        return true;
    }
    void *klass(const char *name) { auto p=classes.find(name); return p==classes.end()?nullptr:p->second; }
} api;

struct ObjectList {
    limbus_managed::Ref array;
    std::vector<int32_t> indices;
    bool filtered=false;
};
using ObjectListPtr=std::shared_ptr<ObjectList>;
struct Root {
    limbus_managed::Ref reference;
    explicit Root(void *p): reference(limbus_managed::retain(api.gc,p)) {}
    explicit Root(std::nullptr_t):Root(static_cast<void *>(nullptr)) {}
    explicit Root(const ObjectListPtr &p):reference(p?p->array:nullptr) {}
    bool valid() const { return reference && reference->get(); }
    Root(const Root&)=delete;
};
std::string quote(const std::string &s) {
    std::ostringstream out; out << '"';
    for (unsigned char c:s) {
        if(c=='"'||c=='\\') out << '\\' << c;
        else if(c<32) { const char *hex="0123456789abcdef"; out << "\\u00" << hex[c>>4] << hex[c&15]; }
        else out << c;
    }
    out << '"'; return out.str();
}
// JSON remains ASCII so JNI NewStringUTF never misinterprets supplementary Unicode.
std::string managed_json(void *s, int limit=160) {
    if(!s) return "\"\"";
    int n=api.string_length(s);
    if(n<0||n>8192) return "\"\"";
    const uint16_t *p=api.string_chars(s);
    const char *hex="0123456789abcdef";
    std::string r="\"";
    for(int i=0;i<std::min(n,limit);++i) {
        uint16_t c=p[i];
        if(c>=32&&c<127) { if(c=='"'||c=='\\') r+='\\'; r+=static_cast<char>(c); }
        else {r+="\\u";r+=hex[c>>12];r+=hex[(c>>8)&15];r+=hex[(c>>4)&15];r+=hex[c&15];}
    }
    return r+'"';
}
Method find_objects=nullptr, find_objects_unsorted=nullptr, array_length=nullptr, array_get=nullptr, get_name=nullptr,
    instance_id=nullptr, get_transform=nullptr, transform_parent=nullptr, get_game_object=nullptr,
    active=nullptr, get_component=nullptr, get_children=nullptr, interactable=nullptr,
    tmp_text=nullptr, screen_width=nullptr, screen_height=nullptr, time_frame_count=nullptr, transform_position=nullptr,
    world_to_screen=nullptr, get_canvas=nullptr, canvas_camera=nullptr,
    get_canvas_with_inactive=nullptr, canvas_mode=nullptr, camera_project=nullptr, camera_main=nullptr,
    rect_value=nullptr, transform_point=nullptr;
Method event_current=nullptr, pointer_ctor=nullptr, pointer_position=nullptr, raycast_all=nullptr,
    hit_list_ctor=nullptr, hit_list_count=nullptr, hit_list_item=nullptr, hit_game_object=nullptr,
    game_object_transform=nullptr;
void *pointer_class=nullptr, *hit_list_class=nullptr;
Method operation_auto=nullptr, operation_end=nullptr, operation_selected=nullptr,
    operation_end_enabled=nullptr, operation_slots=nullptr, selectable_enabled=nullptr,
    behaviour_enabled=nullptr, canvas_group_alpha=nullptr;
const void *win_toggle_field=nullptr, *damage_toggle_field=nullptr;
bool overlay_mode_known=false;
int32_t overlay_mode=0;
bool world_mode_known=false;
int32_t world_mode=0;
bool unsorted_known=false;
int32_t exclude_inactive=0,sort_none=0;

struct CaptureObjectQueries;
thread_local CaptureObjectQueries *capture_queries=nullptr;
// Share a discovery result only within one Unity capture. Never retain a prior
// scene's object list or cache a button's visibility, position or interactability.
struct CaptureObjectQueries {
    CaptureObjectQueries *previous=capture_queries;
    std::map<std::pair<uintptr_t,bool>,ObjectListPtr> arrays;
    limbus_managed::Ref behaviours;
    std::map<void *,std::vector<int32_t>> by_class;
    bool batch_checked=false;
    int queries=0,hits=0,batch_hits=0,batch_count=0;
    CaptureObjectQueries(){capture_queries=this;}
    ~CaptureObjectQueries(){capture_queries=previous;}
};

void *query_objects(void *klass,bool includeInactive) {
    if(!klass) return nullptr;
    if(capture_queries)++capture_queries->queries;
    void *type=api.type_object(api.class_type(klass));
    void *array=nullptr;
    if(!includeInactive&&find_objects_unsorted&&unsorted_known) {
        void *args[]={type,&exclude_inactive,&sort_none};array=api.call(find_objects_unsorted,nullptr,args);
    } else {
        bool include_inactive=includeInactive;
        void *args[]={type,&include_inactive};array=api.call(find_objects,nullptr,args);
    }
    return array;
}
int length(void *array) { int32_t n=0;return api.value(array_length,array,n)&&n>=0&&n<=8192?n:0; }
void *element(void *array,int32_t i) { void *args[]={&i};return api.call(array_get,array,args); }
int length(const ObjectListPtr &list) {
    return !list||!list->array?0:list->filtered?static_cast<int>(list->indices.size()):length(list->array->get());
}
void *element(const ObjectListPtr &list,int32_t index) {
    if(!list||!list->array||index<0||index>=length(list))return nullptr;
    return element(list->array->get(),list->filtered?list->indices[index]:index);
}
ObjectListPtr objects(void *klass,bool includeInactive=false) {
    if(!klass)return nullptr;
    const auto key=std::make_pair(reinterpret_cast<uintptr_t>(klass),includeInactive);
    auto *scope=capture_queries;
    if(scope) {
        const auto cached=scope->arrays.find(key);
        if(cached!=scope->arrays.end()&&cached->second->array&&cached->second->array->get()) {
            ++scope->hits;return cached->second;
        }
    }
    auto list=std::make_shared<ObjectList>();
    void *base=api.klass("UnityEngine.MonoBehaviour");
    // One fresh scene query instead of a complete Unity scene scan for every UI type.
    // Only indices are kept; the shared managed array roots every object until this
    // capture ends. No object, visibility, coordinate or hit result survives the frame.
    if(scope&&!includeInactive&&base&&api.assignable&&api.assignable(base,klass)) {
        if(!scope->batch_checked) {
            scope->batch_checked=true;
            auto all=limbus_managed::retain(api.gc,query_objects(base,false));
            int32_t count=-1;
            if(all&&all->get()&&api.value(array_length,all->get(),count)&&count>=0&&count<=8192) {
                bool complete=true;
                for(int32_t i=0;i<count;++i) {
                    void *object=element(all->get(),i);
                    void *type=object?api.object_class(object):nullptr;
                    if(!type){complete=false;break;}
                    scope->by_class[type].push_back(i);
                }
                if(complete){scope->behaviours=std::move(all);scope->batch_count=count;}
                else scope->by_class.clear();
            }
        }
        if(scope->behaviours&&scope->behaviours->get()) {
            list->array=scope->behaviours;list->filtered=true;++scope->batch_hits;
            for(const auto &entry:scope->by_class)if(api.assignable(klass,entry.first))
                list->indices.insert(list->indices.end(),entry.second.begin(),entry.second.end());
            std::sort(list->indices.begin(),list->indices.end());
        }
    }
    // Inactive queries, unsupported types and an oversized/invalid batch retain the
    // original exact-type query. An incomplete batch is never an empty scene.
    if(!list->array)list->array=limbus_managed::retain(api.gc,query_objects(klass,includeInactive));
    if(!list->array||!list->array->get())return nullptr;
    if(scope&&scope->arrays.size()<128)scope->arrays[key]=list;
    return list;
}
bool live(void *component) {
    bool yes=false;void *go=api.call(get_game_object,component);
    return go&&api.value(active,go,yes)&&yes;
}
// Active pooled UI may still be hidden by a CanvasGroup. Exclude it from scene identity.
bool visible(void *component) {
    if(!live(component))return false;
    if(!canvas_group_alpha||!get_component)return true;
    void *type=api.type_object(api.class_type(api.klass("UnityEngine.CanvasGroup")));
    void *args[]={type};void *current=api.call(get_transform,component);
    for(int depth=0;current&&depth<20;++depth) {
        void *group=api.call(get_component,current,args);float alpha=1;
        if(group&&(!api.value(canvas_group_alpha,group,alpha)||!std::isfinite(alpha)||alpha<=.001f))return false;
        current=api.call(transform_parent,current);
    }
    return current==nullptr;
}
bool event_text_visible(void *text) {
    if(!text||!visible(text))return false;
    struct TextColor {float r,g,b,a;} color{};
    return api.value(api.method(api.object_class(text),"get_color","","UnityEngine.Color",false,true),text,color)&&
        std::isfinite(color.a)&&color.a>.001f;
}
std::string path(void *component) {
    void *t=api.call(get_transform,component);
    std::vector<std::string> pieces;
    for(int i=0;t&&i<16;++i) {
        pieces.push_back(managed_json(api.call(get_name,t),96));
        t=api.call(transform_parent,t);
    }
    std::string out="[";
    for(auto it=pieces.rbegin();it!=pieces.rend();++it) {if(out.size()>1)out+=',';out+=*it;}
    return out+"]";
}
std::string labels(void *component) {
    if(!get_children||!tmp_text) return "[]";
    void *type=api.type_object(api.class_type(api.klass("TMPro.TMP_Text")));
    bool inactive=false;void *args[]={type,&inactive};
    void *texts=api.call(get_children,component,args);Root hold(texts);
    if(!hold.valid())return "[]";
    std::string out="[";
    for(int i=0;i<std::min(length(texts),6);++i) {
        void *text=element(texts,i);
        if(!text||!live(text))continue;
        if(out.size()>1)out+=',';
        out+=managed_json(api.call(tmp_text,text));
    }
    return out+"]";
}
struct Vector3 { float x,y,z; };
struct Vector2 { float x,y; };
struct Rect { float x,y,width,height; };
bool stacked_skill_card(const char *role) {
    return std::strcmp(role,"battle_ego_slot")==0 || std::strcmp(role,"battle_smart_skill")==0;
}
// A graphic may cover only the centre of an otherwise accessible button. Every
// candidate stays inside that button's live RectTransform and must pass the same
// first-hit ownership check. Never click through a covering graphic or modal.
template<class Project,class Hit>
bool find_button_hit(Vector2 &point,int width,int height,bool alternatives,int &samples,Project project,Hit hit,bool stacked_card=false) {
    const auto started=millis();
    const Vector2 fractions[]={{.5f,.5f},{.25f,.5f},{.75f,.5f},{.5f,.25f},{.5f,.75f},
                              {.2f,.2f},{.8f,.2f},{.2f,.8f},{.8f,.8f}};
    // In a long dashboard two skill cards overlap. The exposed central strip
    // at either end can be narrower than a quarter-height, with clipped corners.
    // Resolve those points in the rotated card's own rect, never in screen pixels.
    const Vector2 strips[]={{.5f,.9f},{.5f,.1f},{.37f,.9f},{.63f,.9f},{.37f,.1f},{.63f,.1f}};
    const size_t base=sizeof(fractions)/sizeof(fractions[0]);
    const size_t extra=stacked_card&&alternatives?sizeof(strips)/sizeof(strips[0]):0;
    const size_t count=alternatives?base+extra:1;
    for(size_t i=0;i<count;++i) {
        if(i&&millis()-started>20)break;
        Vector2 candidate=point;
        if(i) {
            // Try the strip centres early, keep every original sample and time limit.
            Vector2 f;
            if(!extra)f=fractions[i];
            else if(i<=2)f=strips[i-1];
            else if(i<base+2)f=fractions[i-2];
            else f=strips[i-base];
            if(!project(f,candidate))continue;
        }
        if(!std::isfinite(candidate.x)||!std::isfinite(candidate.y)||candidate.x<0||candidate.y<0||
           candidate.x>=width||candidate.y>=height)continue;
        ++samples;
        if(hit(candidate)){point=candidate;return true;}
    }
    return false;
}
bool position(void *component,Vector2 &out,bool &centered,float rx=.5f,float ry=.5f) {
    centered=false;
    if(!transform_position||(!get_canvas&&!get_canvas_with_inactive&&!get_component)||!canvas_camera)return false;
    void *t=api.call(get_transform,component);Vector3 pos{};
    if(!t||!api.value(transform_position,t,pos))return false;
    // A UI pivot is not necessarily its touch center. Keep the distinction in the snapshot.
    void *rect_class=api.klass("UnityEngine.RectTransform");
    if(rect_value&&transform_point&&rect_class&&api.assignable(rect_class,api.object_class(t))) {
        Rect rect{};
        if(api.value(rect_value,t,rect)&&std::isfinite(rect.width)&&std::isfinite(rect.height)&&rect.width>0&&rect.height>0) {
            Vector3 local{rect.x+rect.width*rx,rect.y+rect.height*ry,0};void *point_args[]={&local};
            centered=api.value(transform_point,t,pos,point_args);
            if(!centered&&!api.value(transform_position,t,pos))return false;
        }
    }
    void *type=api.type_object(api.class_type(api.klass("UnityEngine.Canvas")));
    void *canvas_args[]={type};void *canvas=api.call(get_canvas,component,canvas_args);
    if(!canvas&&get_canvas_with_inactive) {
        bool include_inactive=false;void *parent_args[]={type,&include_inactive};
        canvas=api.call(get_canvas_with_inactive,component,parent_args);
    }
    if(!canvas&&get_component) {
        void *parent=t;
        for(int depth=0;parent&&depth<24;++depth) {
            canvas=api.call(get_component,parent,canvas_args);
            if(canvas)break;
            parent=api.call(transform_parent,parent);
        }
    }
    if(!canvas)return false;
    void *camera=api.call(canvas_camera,canvas);
    int32_t mode=-1;
    const bool mode_known=api.value(canvas_mode,canvas,mode);
    const bool overlay=overlay_mode_known&&mode_known&&mode==overlay_mode;
    // Match GraphicRaycaster.eventCamera: world-space canvases without an
    // assigned camera use Camera.main. Screen-space canvases must not use it.
    if(!camera&&mode_known&&world_mode_known&&mode==world_mode)camera=api.call(camera_main);
    bool projected=false;
    if(overlay) {out={pos.x,pos.y};projected=true;}
    else if(camera&&world_to_screen) {void *args[]={camera,&pos};projected=api.value(world_to_screen,nullptr,out,args);}
    else if(camera&&camera_project) {
        Vector3 screen{};void *args[]={&pos};
        projected=api.value(camera_project,camera,screen,args)&&screen.z>0;
        if(projected)out={screen.x,screen.y};
    }
    return projected&&std::isfinite(out.x)&&std::isfinite(out.y);
}
std::string geometry_capabilities() {
    const std::pair<const char *,bool> flags[]={
        {"transformPosition",transform_position!=nullptr},{"rect",rect_value!=nullptr},
        {"transformPoint",transform_point!=nullptr},{"worldToScreen",world_to_screen!=nullptr},
        {"canvasLookup",get_canvas!=nullptr},{"canvasLookupWithInactive",get_canvas_with_inactive!=nullptr},
        {"canvasCamera",canvas_camera!=nullptr},{"cameraProjection",camera_project!=nullptr},
        {"canvasMode",canvas_mode!=nullptr},{"overlayLiteral",overlay_mode_known}};
    std::string value="{";
    for(const auto &flag:flags) {if(value.size()>1)value+=',';value+=quote(flag.first)+':'+(flag.second?"true":"false");}
    value+=",\"raycast\":";
    value+=(event_current&&pointer_ctor&&pointer_position&&raycast_all&&hit_list_ctor&&hit_list_count&&hit_list_item&&hit_game_object&&game_object_transform)?"true":"false";
    return value+'}';
}

bool ego_render_layer_path(const std::string &value) {
    return value=="[\"[Transform]CameraManager\",\"[Camera]Blur Canvas\",\"[Script]VNT\"]"||
        value=="[\"[Script]BattleUIRoot\",\"[Script]BattleSkillViewUIController\",\"[Canvas]Canvas\",\"[Script]SkillViewCanvas\",\"Fade\"]";
}
bool ego_render_handler_allowed(const std::string &type,int depth,const char *event) {
    // The game's own VNT image has this click-only background listener. It is
    // not a modal button; accept it only on the already verified first hit.
    return depth==0&&type=="BattleBackGroundInteractor"&&std::strcmp(event,"IPointerClickHandler")==0;
}
bool passive_ego_render_hit(void *hit_transform,const std::string &hit_path,bool strictly_passive=false, int32_t owner_id=0) {
    // Native E.G.O acceleration reads a held pointer, not a button click. These
    // observed cinematic graphics sit above the world-space skill view. Accept
    // only their exact first hit. Reject every interactive component except the
    // observed click-only game background listener, including extra handlers
    // on the same object and all handlers on ancestors.
    if((!strictly_passive&&!ego_render_layer_path(hit_path))||!get_component||!get_game_object||!api.assignable)return false;
    void *graphic=api.klass("UnityEngine.UI.Graphic");if(!graphic)return false;
    void *graphic_type=api.type_object(api.class_type(graphic));void *graphic_args[]={graphic_type};
    if(!owner_id&&!api.call(get_component,hit_transform,graphic_args))return false;
    const char *interfaces[]={"IPointerDownHandler","IPointerUpHandler","IPointerClickHandler",
        "IBeginDragHandler","IDragHandler","IEndDragHandler","IInitializePotentialDragHandler","IScrollHandler","IDropHandler"};
    Method components=api.method(api.klass("UnityEngine.GameObject"),"GetComponents","System.Type","UnityEngine.Component[]",false,true);
    void *component_class=api.klass("UnityEngine.Component");
    if(!components||!component_class)return false;
    void *component_type=api.type_object(api.class_type(component_class));if(!component_type)return false;
    std::vector<void *> types;
    for(const auto *name:interfaces) {
        void *klass=api.klass((std::string("UnityEngine.EventSystems.")+name).c_str());
        if(!klass)return false;types.push_back(klass);
    }
    void *current=hit_transform;
    for(int depth=0;current&&depth<20;++depth) {
        if(owner_id) {
            int32_t id=0;
            if(!api.value(instance_id,current,id))return false;
            if(id==owner_id)return true;
        }
        void *object=api.call(get_game_object,current);Root object_root(object);
        void *args[]={component_type};
        void *values=object_root.valid()?api.call(components,object,args):nullptr;Root values_root(values);
        const int count=values_root.valid()?length(values):-1;if(count<1||count>32)return false;
        for(int i=0;i<count;++i) {
            void *component=element(values,i);if(!component)continue;
            void *klass=api.object_class(component);if(!klass)return false;
            for(size_t event=0;event<types.size();++event)
                if(api.assignable(types[event],klass)&&
                   (strictly_passive||!ego_render_handler_allowed(api.type(api.class_type(klass)),depth,interfaces[event])))return false;
        }
        current=api.call(transform_parent,current);
    }
    return !owner_id&&current==nullptr;
}
bool hit_test(void *button, const Vector2 &point, std::string &hit_path, bool allow_empty=false, std::string *hit_types=nullptr,bool strictly_passive=false,bool reject_nested_input=false,std::string *hit_ancestors=nullptr,bool result_touch=false) {
    if(!event_current||!pointer_ctor||!pointer_position||!raycast_all||!hit_list_ctor||
       !hit_list_count||!hit_list_item||!hit_game_object||!game_object_transform||!pointer_class||!hit_list_class)return false;
    void *system=api.call(event_current);Root hold_system(system);
    if(!system||!hold_system.valid())return false;
    void *pointer=api.object_new(pointer_class);Root hold_pointer(pointer);
    void *list=api.object_new(hit_list_class);Root hold_list(list);
    if(!hold_pointer.valid()||!hold_list.valid())return false;
    void *constructor_args[]={system};Vector2 value=point;void *position_args[]={&value};
    if(!api.perform(pointer_ctor,pointer,constructor_args)||!api.perform(pointer_position,pointer,position_args)||
       !api.perform(hit_list_ctor,list))return false;
    void *raycast_args[]={pointer,list};
    if(!api.perform(raycast_all,system,raycast_args))return false;
    int32_t count=0;
    if(!api.value(hit_list_count,list,count)||count<0||count>8192)return false;
    if(count==0)return allow_empty;
    int32_t first=0;void *item_args[]={&first};
    void *hit=api.call(hit_list_item,list,item_args);Root hold_hit(hit);
    if(!hold_hit.valid()||api.type(api.class_type(api.object_class(hit)))!="UnityEngine.EventSystems.RaycastResult")return false;
    void *object=api.call(hit_game_object,hit);Root hold_object(object);
    if(!hold_object.valid())return false;
    void *target=api.call(get_transform,button);int32_t target_id=0;
    if(!target||!api.value(instance_id,target,target_id))return false;
    void *current=api.call(game_object_transform,object);
    if(current)hit_path=path(current);
    if(current&&hit_types) {
        Method components=api.method(api.klass("UnityEngine.GameObject"),"GetComponents","System.Type","UnityEngine.Component[]",false,true);
        void *kind=api.klass("UnityEngine.Component");
        if(components&&kind) {
            void *type=api.type_object(api.class_type(kind));void *args[]={type};
            void *values=api.call(components,object,args);Root values_root(values);
            if(values_root.valid()&&length(values)<=32) {
                *hit_types="[";
                for(int i=0;i<length(values);++i) {
                    void *component=element(values,i);if(!component)continue;
                    if(hit_types->size()>1)*hit_types+=',';
                    *hit_types+=quote(api.type(api.class_type(api.object_class(component))));
                }
                *hit_types+=']';
            }
        }
    }
    // WaitForTouch... accepts a passive graphic or empty space. Never inherit
    // the ordinary "any descendant is fine" button rule on a screen-wide UI.
    if(result_touch)return current&&passive_ego_render_hit(current,hit_path,true);
    void *hit_transform=current;
    if(hit_ancestors) {
        std::ostringstream ids;ids<<'[';void *ancestor=current;
        for(int depth=0;ancestor&&depth<20;++depth) {
            int32_t id=0;if(!api.value(instance_id,ancestor,id)||!id)break;
            if(depth)ids<<',';ids<<id;ancestor=api.call(transform_parent,ancestor);
        }
        ids<<']';*hit_ancestors=ids.str();
    }
    for(int depth=0;current&&depth<20;++depth) {
        int32_t id=0;
        if(!api.value(instance_id,current,id))return false;
        if(id==target_id) {
            if(reject_nested_input)return passive_ego_render_hit(hit_transform,hit_path,true,target_id);
            return !strictly_passive||passive_ego_render_hit(hit_transform,hit_path,true);
        }
        current=api.call(transform_parent,current);
    }
    return !strictly_passive&&allow_empty&&passive_ego_render_hit(hit_transform,hit_path);
}
bool owned_by(void *component,void *owner) {
    void *target=api.call(get_transform,owner);int32_t target_id=0;
    if(!target||!api.value(instance_id,target,target_id))return false;
    void *current=api.call(get_transform,component);
    for(int depth=0;current&&depth<20;++depth) {
        int32_t id=0;
        if(!api.value(instance_id,current,id))return false;
        if(id==target_id)return true;
        current=api.call(transform_parent,current);
    }
    return false;
}
// During a fold the slot root can be entirely behind the sibling card while its
// own raycast graphics are translated away from the root. Project the live
// graphics in their own local space. Only a top hit under the requested card
// may win. Never use the sibling's centre as a substitute.
template<class Project,class Hit>
bool find_card_graphic_hit(Vector2 &point,int width,int height,int count,int &samples,int64_t started,Project project,Hit hit) {
    if(count<1||count>64)return false;
    Vector2 tried[12];int used=0;
    const Vector2 anchors[]={{.5f,.5f},{.5f,.83f},{.5f,.17f},{.23f,.5f},{.77f,.5f}};
    for(const auto &anchor:anchors)for(int i=0;i<count;++i) {
        if(used==12||millis()-started>20)return false;
        Vector2 p{};
        if(!project(i,anchor,p)||!std::isfinite(p.x)||!std::isfinite(p.y)||
           p.x<0||p.y<0||p.x>=width||p.y>=height)continue;
        bool duplicate=false;
        for(int n=0;n<used;++n)if(std::fabs(p.x-tried[n].x)<1&&std::fabs(p.y-tried[n].y)<1){duplicate=true;break;}
        if(duplicate)continue;
        tried[used++]=p;++samples;
        if(hit(p)){point=p;return true;}
    }
    return false;
}
void publish(const std::string &text) {std::lock_guard<std::mutex> guard(result_lock);result=text;}

// Only a handful of dismissal controls need a foreground check. Active hierarchy
// alone includes panels underneath popups. This reads EventSystem; it sends no input.
bool control_reachable(void *button,bool reject_nested=false) {
    if(!button||!visible(button))return false;
    for(float x:{.5f,.25f,.75f}) {
        Vector2 point{};bool centered=false;std::string hit;
        if(position(button,point,centered,x,.5f)&&centered&&
            hit_test(button,point,hit,false,nullptr,false,reject_nested))return true;
    }
    return false;
}
bool navigation_close_name(const std::string &name) {
    for(const char *v:{"\"[Button]Back\"","\"[Button]Close\"","\"[Button]Cancel\"",
            "\"Button_Back\"","\"Button_Close\"","\"BackButton\"","\"CloseButton\"",
            "\"btn_cancel\"","\"btn_close\"","\"btn_back\""})if(name==v)return true;
    return false;
}

#include "LimbusAutomationModels.inc"
#include "LimbusAutomationTactics.inc"
#include "LimbusAutomationDefense.inc"
#include "LimbusAutomationSpiderExecution.inc"
#include "LimbusAutomationEgo.inc"
#include "LimbusAutomationBranches.inc"
bool card_graphic_hit(void *card,Vector2 &point,int width,int height,int &samples,int64_t started,std::string &hit_path) {
    if(!get_children||millis()-started>20)return false;
    void *graphic=api.klass("UnityEngine.UI.Graphic");if(!graphic)return false;
    void *type=api.type_object(api.class_type(graphic));if(!type)return false;
    bool inactive=false;void *args[]={type,&inactive};
    void *all=api.call(get_children,card,args);Root hold(all);
    if(!hold.valid()||length(all)>64)return false;
    void *views[64];int n=0;
    for(int i=0;i<length(all);++i){
        if(millis()-started>20)return false;
        void *v=element(all,i);bool ray=false,on=false;
        if(v&&get_bool(v,"get_raycastTarget",ray)&&ray&&get_bool(v,"get_isActiveAndEnabled",on)&&on&&
           visible(v)&&owned_by(v,card))views[n++]=v;
    }
    return find_card_graphic_hit(point,width,height,n,samples,started,
        [&](int i,Vector2 f,Vector2 &p){bool centered=false;return position(views[i],p,centered,f.x,f.y)&&centered;},
        [&](Vector2 p){return hit_test(card,p,hit_path);});
}


// ActTypoController owns WaitForTouchForSkipResultAnnouncer. It reads the
// screen touch, not the portrait button (which can also toggle unrelated audio).
// Acquire only this game's live wait. A victory, phase or silent command bar
// on its own never permits input.
limbus_managed::Ref outro_owner;
std::atomic<int32_t> outro_id{0};
bool outro_wait(void *owner,bool &playing,bool &touch) {
    if(!owner||!live(owner)||!bool_field(owner,"_canTouchSkipAnnouncer",touch)||
        !bool_field(owner,"_isPlayBattleResultAnnouncer",playing)||!touch)return false;
    bool result=false;
    if(!playing&&!get_bool(owner,"IsActiveEndTypoUI",result))return false;
    return ResultAnnouncerWait::ready(touch,playing,result);
}
void refresh_outro_wait() {
    bool playing=false,touch=false;
    if(!outro_owner||!outro_wait(outro_owner->get(),playing,touch)) {
        outro_id=0;outro_owner.reset();
    }
}

void capture() {
    const int64_t started=millis();
    CaptureObjectQueries queries;
    reset_link_observation();
    const uint64_t pair=requested_pair.load();
    const int32_t hit_target=static_cast<int32_t>(pair);
    const int32_t hit_end=static_cast<int32_t>(pair >> 32);
    if(hit_target==-1) {
        std::ostringstream light;
        light<<"{\"schema\":1,\"status\":\"inventory\",\"inventory\":"<<capture_inventory()
            <<",\"formations\":"<<capture_formations()<<",\"formationsAt\":"<<formations_sampled_at<<",\"formationNames\":"<<formation_names<<'}';
        publish(light.str());return;
    }
    const bool diagnostic=generation==0;
    if(diagnostic)__android_log_print(ANDROID_LOG_INFO,"LimbusAutomation","first capture begin");
    int32_t width=0,height=0;
    api.value(screen_width,nullptr,width);api.value(screen_height,nullptr,height);
    auto buttons=objects(api.klass("UISlot"));Root hold(buttons);
    if(!buttons||!hold.valid()) {publish("{\"schema\":1,\"status\":\"control_query_failed\"}");return;}
    const int count=length(buttons);
    const bool battle_capable=operation_auto&&operation_end&&operation_selected&&operation_end_enabled&&
        operation_slots&&selectable_enabled&&behaviour_enabled&&win_toggle_field&&damage_toggle_field;
    void *ego_action=battle_capable?ego_window_action():nullptr;Root ego_action_root(ego_action);
    auto operations=battle_capable?objects(api.klass("BattleUI.Operation.NewOperationController"),ego_action!=nullptr):nullptr;
    Root hold_operations(operations);
    if(diagnostic)__android_log_print(ANDROID_LOG_INFO,"LimbusAutomation","first capture controls=%d",count);
    std::ostringstream json;
    json<<"{\"schema\":1,\"status\":\"observing\",\"pid\":"<<getpid()
        <<",\"audioMuteAvailable\":"<<(audio_get&&audio_set?"true":"false")
        <<",\"audioMuteKnown\":"<<(fmod_mixer.known?"true":"false")<<",\"audioMuted\":"<<(fmod_mixer.muted?"true":"false")
        <<",\"unityAudioKnown\":"<<(unity_mixer.known?"true":"false")<<",\"unityAudioMuted\":"<<(unity_mixer.muted?"true":"false")
        <<",\"masterMuteKnown\":"<<(master_output.gate.known?"true":"false")
        <<",\"masterMuted\":"<<(master_output.gate.known&&master_output.gate.muted?"true":"false")
        <<",\"masterMuteOwned\":"<<(master_output.gate.owned?"true":"false")
        <<",\"masterLevelKnown\":"<<(master_output.audibilityKnown?"true":"false")
        <<",\"masterSilent\":"<<(master_output.audibilityKnown&&master_output.inaudible?"true":"false")
        <<",\"backgroundFrameLimit\":"<<background_frame_limit<<",\"backgroundCpuPercent\":"<<cruise_cpu.percent
        <<",\"generation\":"<<++generation<<",\"capturedMs\":"<<started
        <<",\"width\":"<<width<<",\"height\":"<<height<<",\"hitTestTarget\":"<<hit_target<<",\"hitTestEnd\":"<<hit_end
        <<",\"geometry\":"<<geometry_capabilities()<<",\"navigationSchema\":1,\"controls\":[";
    int emitted=0,visited=0;
    std::string visible_paths;
    bool truncated=false;
    // Unity's object query is indivisible and may itself exceed the walking budget. Starting
    // that budget before the query can permanently publish an empty, truncated scene on devices
    // with many loaded objects. Keep the bounded walk separate and expose both timings.
    const int64_t walking_started=millis();
    int64_t hit_test_ms=0;
    int navigation_checks=0,typed_navigation_checks=0;
    const auto lower_menu_slot=api.klass("MainUI.LowerMenuButtonSlot");
    auto open_stage_panel=[&](const char *type) -> void * {
        auto panels=objects(api.klass(type));Root root(panels);
        if(!root.valid()||length(panels)>8)return nullptr;
        void *found=nullptr;
        for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);bool opened=false;
            if(!panel||!bool_field(panel,"_isOpened",opened)||!opened||!visible(panel))continue;
            if(found)return nullptr;
            found=panel;
        }
        return found;
    };
    void *chapter_panel=open_stage_panel("MainUI.ChapterSelectionUIPanel");Root chapter_root(chapter_panel);
    void *map_panel=open_stage_panel("MainUI.StageMapUIPanel");Root map_root(map_panel);
    auto banner_button=[&](const char *field,const char *type,const char *key,bool mirror) -> void * {
        if(!chapter_panel||!chapter_root.valid()||map_panel)return nullptr;
        void *banner=model_field(chapter_panel,field,type);bool enterable=false;
        if(!banner||!visible(banner)||!owned_by(banner,chapter_panel)||
            (mirror&&(!bool_field(banner,"_isEnterable",enterable)||!enterable)))return nullptr;
        void *button=button_field(banner,key);
        return button&&owned_by(button,banner)?button:nullptr;
    };
    void *mirror_entry=banner_button("_mirrorDungeonBanner","MainUI.MirrorDungeonBanner","btn_main",true);Root mirror_entry_root(mirror_entry);
    void *mining_entry=banner_button("_rewardDungeonBanner","MainUI.RewardDungeonBanner","btn_enter",false);Root mining_entry_root(mining_entry);
    void *map_back=map_panel&&map_root.valid()?button_field(map_panel,"_backButton"):nullptr;
    if(map_back&&!owned_by(map_back,map_panel))map_back=nullptr;
    Root map_back_root(map_back);
    int inspection_nav_checks=0;
    std::array<int32_t,5> inspection_buttons{};
    std::array<bool,5> inspection_scanned{};
    auto bound_inspection_close=[&](int32_t id,const std::string &p) {
        // A hierarchy name only avoids unrelated type queries. Authority
        // comes from the exact distinct Close field on its live owner.
        auto binds=[&](unsigned key,const char *type,const char *field,bool needs_open,const char *child_field=nullptr,const char *child_type=nullptr) {
            auto &cached=inspection_buttons[key];
            if(inspection_scanned[key])return id==cached&&id!=0;
            inspection_scanned[key]=true;
            auto owners=objects(api.klass(type));Root root(owners);
            if(!root.valid()||length(owners)>8)return false;
            int32_t matched=0;
            for(int i=0;i<length(owners);++i) {
                void *owner=element(owners,i);bool opened=false;
                if(!owner||!visible(owner)||(needs_open&&(!bool_field(owner,"_isOpened",opened)||!opened)))continue;
                void *panel=child_field?model_field(owner,child_field,child_type):owner;
                if(!panel||!visible(panel)||(child_field&&!owned_by(panel,owner)))continue;
                void *button=button_field(panel,field);
                if(!button||!owned_by(button,panel))continue;
                const int32_t bound_id=id_of(button);
                if(bound_id==0)continue;
                if(std::strcmp(type,"MainUI.AskSettingsPopup")==0) {
                    void *settings=model_field(owner,"_settingsPopup","MainUI.SettingsPopup");
                    bool editing=false;
                    if(settings&&visible(settings)&&(!bool_field(settings,"_isOpened",editing)||editing))continue;
                }
                if(std::strcmp(type,"MainUI.InventoryUIPopup")==0) {
                    const std::pair<const char *,const char *> inventory_overlays[]={
                        {"_itemDescriptionPopup","MainUI.Inventory.ItemDescriptionUIPopup"},
                        {"_usingEnkephalineBoxPopup","MainUI.Inventory.UsingEnkephalineBoxUIPopup"},
                        {"_usingSingleItemPopup","MainUI.Inventory.UsingSingleItemUIPopup"},
                        {"_leapUpTicketPopup","MainUI.Inventory.LeapUpTicketUIPopup"},
                        {"_leapUpTicketPopup_moduleDevice","MainUI.Inventory.LeapUpTicketUIPopup"},
                        {"_currentLeapUpTicketPopup","MainUI.Inventory.LeapUpTicketUIPopup"},
                        {"_egoLeapUpTicketPopup","MainUI.Inventory.LeapUpTicketEGOUIPopup"},
                        {"_identitySelectionUIPopup","MainUI.IdentitySelectionUIPopup"},
                        {"_egoSelectionUIPopup","MainUI.EGOSelectionUIPopup"}
                    };
                    bool blocked=false;
                    for(const auto &entry:inventory_overlays) {
                        void *overlay=model_field(owner,entry.first,entry.second);
                        bool overlay_open=false;
                        if(overlay&&visible(overlay)&&(!bool_field(overlay,"_isOpened",overlay_open)||overlay_open)) {
                            blocked=true;break;
                        }
                    }
                    if(blocked)continue;
                }
                if(matched!=0)return false;
                matched=bound_id;
            }
            cached=matched;
            return id==matched&&id!=0;
        };
        if(p.find("AskSettingsPopup")!=std::string::npos)
            return binds(0,"MainUI.AskSettingsPopup","btn_close",true);
        if(p.find("UISettingsPopup")!=std::string::npos)
            return binds(1,"MainUI.UISettingsPopup","btn_back",true);
        if(p.find("StoryTheater")!=std::string::npos)
            return binds(2,"MainUI.StoryTheaterUIPopup","_closeBtn",true,
                "_storyEnterPopup","StoryTheaterStoryEnterPopup");
        if(p.find("InventoryUIPopup")!=std::string::npos)
            return binds(3,"MainUI.InventoryUIPopup","backbutton",true);
        if(p.find("GachaHistory")!=std::string::npos)
            return binds(4,"MainUI.Gacha.GachaHistoryScrollViewUI","btn_onBackButton",false);
        return false;
    };
    auto emit=[&](void *button,bool enabled,const char *role="",void *geometry=nullptr,void *input_owner=nullptr,const Vector2 *anchor=nullptr) {
        if(!button||!visible(button))return;
        int32_t id=0;if(!api.value(instance_id,button,id))return;
        Vector2 point{};bool centered=false;
        const bool ego_hold=std::string(role)=="battle_ego_hold";
        const bool outro=std::string(role)=="battle_outro";
        const bool opening_dismiss=std::string(role)=="opening_dismiss";
        const bool starting_gift=std::string(role)=="mirror_starting_gift";
        const bool keyword_dismiss=std::string(role)=="mirror_gift_keyword_dismiss";
        const bool opening_gift=std::string(role)=="mirror_opening_gift";
        bool located=ego_hold;
        if(anchor){point=*anchor;located=true;centered=true;}
        else if(ego_hold){point={width*.5f,height*.5f};centered=true;}
        else located=position(geometry?geometry:button,point,centered,opening_gift&&!geometry?.14f:.5f,opening_dismiss?.94f:std::string(role)=="mirror_theme"?.85f:.5f);
        located=located&&point.x>=0&&point.x<width&&point.y>=0&&point.y<height;
        if(emitted++)json<<',';
        const auto control_path=path(button);visible_paths+=control_path;
        json<<"{\"id\":"<<id<<",\"enabled\":"<<(enabled?"true":"false")
            <<",\"role\":"<<quote(role)<<",\"path\":"<<control_path<<",\"labels\":"<<((ego_hold||outro)?"[]":labels(geometry?geometry:button))
            <<",\"located\":"<<(located?"true":"false")<<",\"centered\":"<<(centered?"true":"false");
        if(ego_hold)json<<",\"inputOwnerType\":"<<quote(input_owner?api.type(api.class_type(api.object_class(input_owner))):"");
        const char *tab_phase=lower_menu_slot&&api.object_class(button)==lower_menu_slot?lower_menu_phase(button):nullptr;
        const char *stage_route=button==mirror_entry&&mirror_entry_root.valid()&&button!=mining_entry?"MirrorDirectory":
            button==mining_entry&&mining_entry_root.valid()&&button!=mirror_entry?"MiningDirectory":
            button==map_back&&map_back_root.valid()?"StageMapBack":nullptr;
        // Finishing the daily catalogue leaves the thread level picker open.
        // Its Background is a real button. Only publish it for its one visible
        // owner, never a generic backdrop or a stage button below the picker.
        if(!stage_route&&!*role&&enabled&&control_path==R"ui(["[Canvas]RatioMainUI","[Rect]PanelRoot","[UIPanel]RewardDungeonUIPanel(Clone)","[Script]CheckPopup","Background"])ui") {
            auto pickers=objects(api.klass("MainUI.ThreadDungeonCheckPopup"));Root keep(pickers);
            if(keep.valid()&&length(pickers)<=8) {
                int visible_count=0;int32_t picker_id=0;
                for(int i=0;i<length(pickers);++i) {
                    void *picker=element(pickers,i);
                    if(!picker||!visible(picker))continue;
                    ++visible_count;
                    if(owned_by(button,picker))picker_id=id_of(picker);
                }
                if(visible_count==1&&picker_id!=0) {
                    stage_route="ThreadPickerDismiss";
                    json<<",\"navigationOwner\":"<<picker_id;
                }
            }
        }
        if(!stage_route&&!*role&&enabled&&inspection_nav_checks<5&&bound_inspection_close(id,control_path)) {
            ++inspection_nav_checks;
            stage_route="InspectionClose";
        }
        const bool typed_nav=stage_route||(tab_phase&&std::strcmp(tab_phase,"Personality")!=0);
        if(stage_route) {
            json<<",\"navigationStageRoute\":"<<quote(stage_route)
                <<",\"navigationReachable\":"<<(enabled&&*role=='\0'&&control_reachable(button,true)?"true":"false");
        } else if(tab_phase&&std::strcmp(tab_phase,"Personality")!=0) {
            // A saturated probe budget means unknown, never a reachable tab.
            bool reachable=false;
            if(enabled&&typed_navigation_checks<6) {
                ++typed_navigation_checks;
                reachable=control_reachable(button,true);
            }
            json<<",\"navigationReachable\":"<<(reachable?"true":"false");
        } else if(enabled&&navigation_checks<8&&navigation_close_name(managed_json(api.call(get_name,button),96))) {
            ++navigation_checks;
            json<<",\"navigationReachable\":"<<(enabled&&control_reachable(button)?"true":"false");
        }
        if(id==hit_target||(hit_end&&id==hit_end&&std::string(role)=="battle_defense_target")) {
            const auto hit_started=millis();
            std::string hit_path="[]",centre_hit_path="[]",hit_types="[]",hit_ancestors="[]";int samples=0;
            bool hittable=located&&centered&&enabled&&
                find_button_hit(point,width,height,opening_dismiss||starting_gift||keyword_dismiss||(!*role&&!geometry)||std::string(role)=="battle_ego_slot"||
                    std::string(role)=="battle_smart_skill"||std::string(role)=="battle_defense_skill"||
                    std::string(role)=="battle_defense_portrait"||std::string(role)=="network_retry",samples,
                    [&](Vector2 fraction,Vector2 &candidate) {
                        bool interior=false;
                        return position(button,candidate,interior,fraction.x,fraction.y)&&interior;
                    },[&](Vector2 candidate) {
                        // Only the requested control needs a raycast diagnostic, and
                        // only its centre needs component metadata. Do not reflect
                        // every control on every observation frame.
                        const bool hit=hit_test(button,candidate,hit_path,ego_hold||opening_dismiss||outro,(ego_hold||samples==1)?&hit_types:nullptr,opening_dismiss,starting_gift||keyword_dismiss||opening_gift||typed_nav||std::string(role)=="formation_team_scroll",samples==1?&hit_ancestors:nullptr,outro)||(input_owner&&hit_test(input_owner,candidate,hit_path));
                        if(samples==1)centre_hit_path=hit_path;
                        return hit;
                    },stacked_skill_card(role));
            if(!hittable&&located&&centered&&enabled&&stacked_skill_card(role)&&!geometry&&!anchor&&
               card_graphic_hit(button,point,width,height,samples,hit_started,hit_path)) {
                hittable=true;
                json<<",\"cardGraphicHit\":true";
            }
            json<<",\"hittable\":"<<(hittable?"true":"false")<<",\"hitPath\":"<<hit_path
                <<",\"hitSamples\":"<<samples<<",\"centreHitPath\":"<<centre_hit_path;
            if(ego_hold)json<<",\"hitComponents\":"<<hit_types;
            else json<<",\"centreHitComponents\":"<<hit_types;
            json<<",\"centreHitAncestors\":"<<hit_ancestors;
            hit_test_ms+=millis()-hit_started;
        }
        if(located)json<<",\"x\":"<<point.x<<",\"y\":"<<(height-point.y);
        json<<'}';
    };
    bool battle_found=false,selected_all=false,end_enabled=false,can_start=false;
    std::string defense_json;
    int64_t hand_ms=0;
    int32_t active_slots=0,controller_id=0;
    void *controller=nullptr;
    // Resolve one live controller first. Cached instances can outnumber the live
    // ones during a scene change. Never use array order to break an ambiguity.
    const int operation_count=hold_operations.valid()?length(operations):-1;
    int owners=0,bar_read=0;
    if(operation_count>0&&operation_count<=32) {
        for(int i=0;i<operation_count;++i) {
            void *candidate=element(operations,i);bool enabled=false;
            if(candidate&&(ego_action?ego_controller_owns(candidate,ego_action):
                visible(candidate)&&api.value(behaviour_enabled,candidate,enabled)&&enabled)) {
                if(++owners>1){controller=nullptr;break;}
                controller=candidate;
            }
        }
    }
    if(controller&&ego_action) {
        battle_found=api.value(instance_id,controller,controller_id)&&controller_id!=0;
        get_int(list_field(controller,"_sinActionSlotList","BattleUI.Operation.NewOperationSinActionSlot"),"get_Count",active_slots);
        api.value(operation_selected,controller,selected_all);
        api.value(operation_end_enabled,controller,end_enabled);
    }
    if(!ego_action&&controller&&api.value(operation_selected,controller,selected_all)&&
       api.value(operation_end_enabled,controller,end_enabled)&&api.value(operation_slots,controller,active_slots)&&
       active_slots>0&&active_slots<=64) {
        void *manager=api.call(operation_auto,controller);
        void *end=api.call(operation_end,controller);
        void *win=nullptr,*damage=nullptr;
        if(manager&&api.assignable(api.klass("BattleUI.Operation.NewOperationAutoSelectManager"),api.object_class(manager))) {
            api.field_value(manager,win_toggle_field,&win);api.field_value(manager,damage_toggle_field,&damage);
        }
        // The two automatic selectors and Start bind independently. A missing
        // secondary selector must not erase the other controls or the whole hand.
        bool win_enabled=false,damage_enabled=false,trigger_enabled=false;
        void *toggle_class=api.klass("UnityEngine.UI.Toggle");
        const auto readable=[&](void *toggle,bool &enabled) {
            return toggle && toggle_class && api.assignable(toggle_class,api.object_class(toggle)) &&
                   api.value(selectable_enabled,toggle,enabled);
        };
        if(readable(win,win_enabled))bar_read|=1;
        if(readable(damage,damage_enabled))bar_read|=2;
        if(end&&api.assignable(api.klass("UnityEngine.EventSystems.EventTrigger"),api.object_class(end))&&
           api.value(behaviour_enabled,end,trigger_enabled))bar_read|=4;
        if(bar_read&&api.value(instance_id,controller,controller_id)&&controller_id!=0){
            battle_found=true;
            if(bar_read&1)emit(win,win_enabled,"battle_winrate");
            if(bar_read&2)emit(damage,damage_enabled,"battle_damage");
            can_start=(bar_read&4)&&end_enabled&&trigger_enabled&&selected_all;
            if(bar_read&4)emit(end,can_start,"battle_start");
        }
    }
    defense_json+=capture_ego_animation(emit);
    // Resolve the foreground before constructing the playable hand. The operation
    // controller (and its slots) may outlive the last attack. A real Start action,
    // E.G.O selection or animation still wins, as do any network/choice modals.
    static bool spider_trace_was_on=false;
    const bool spider_trace=(smart_observation.load()&limbus_spider_execution::kObserverMask)!=0;
    const int32_t battle_owner_before_outro=spider_trace&&battle_found?controller_id:0;
    bool spider_outro=false;
    const int previous_outro=outro_id.exchange(0);
    outro_owner.reset();
    if(!ego_action&&!ego_animation_id.load()) {
        auto owners=objects(api.klass("BattleUI.Typo.ActTypoController"));Root hold(owners);
        if(hold.valid()&&length(owners)>0&&length(owners)<=4) {
            ResultAnnouncerWait wait;
            void *eligible=nullptr;bool any_touch=false,any_playing=false;
            for(int i=0;i<length(owners);++i) {
                void *owner=element(owners,i);bool playing=false,touch=false;
                const bool ready=outro_wait(owner,playing,touch);
                any_touch|=touch;any_playing|=playing;
                if(!ready)continue;
                eligible=owner;
                wait.observe_armed(visible(owner)?id_of(owner):0);
            }
            spider_outro=spider_trace&&(any_touch||any_playing);
            defense_json+=std::string(",\"outroTouch\":")+(any_touch?"true":"false")+
                ",\"outroPlaying\":"+(any_playing?"true":"false");
            const int id=wait.target(can_start);
            if(id&&eligible) {
                auto ref=std::make_shared<limbus_managed::Reference>(api.gc,eligible,true);
                if(ref->get()==eligible) {
                    if(id!=previous_outro)__android_log_print(ANDROID_LOG_INFO,"LimbusAutomation",
                        "Announcer result ready bar=%d playing=%d",int(battle_found),int(any_playing));
                    outro_owner=ref;
                    const Vector2 center{width*.5f,height*.5f};
                    emit(eligible,true,"battle_outro",nullptr,nullptr,&center);
                    defense_json+=",\"outro\":"+std::to_string(id);
                    outro_id=id;
                    battle_found=false;controller_id=0;active_slots=0;
                    selected_all=false;end_enabled=false;
                }
            }
        }
    }
    if(battle_found) {
        const auto hand_started=millis();
        defense_json+=capture_defense(controller,selected_all,active_slots,emit,(battle_features.load()&1)!=0,hit_end,width,height);
        defense_json+=capture_ego(controller,emit,ego_action);
        if(smart_observation.load()&kHelmBranches){
            if(!ego_action)defense_json+=branches::capture();
            else {
                auto *stage=defense_stage();
                auto *mgr=get_ref(stage,"get_DanteAbilityManager","DanteAbilityManager");
                bool free_cast=false;
                if(get_bool(mgr,"IsEgoSkillFree",free_cast))
                    defense_json+=free_cast?",\"sapling\":{\"free\":true}":",\"sapling\":{\"free\":false}";
            }
        }
        hand_ms=millis()-hand_started;
        auto announcers=objects(api.klass("BattleUI.Announcer.AnnouncerUIController"));Root hold_announcers(announcers);
        if(hold_announcers.valid()&&length(announcers)<=2)for(int i=0;i<length(announcers);++i) {
            void *owner=element(announcers,i);if(!owner||!visible(owner))continue;
            void *omen=model_field(owner,"_omenUI","BattleChoiceSelectionOmenUI");bool enabled=false;
            // The game's visible IPointerDownHandler owns the child Image/Target that raycasting hits.
            // Resolve its signature only; never invoke its handler or manipulate its state.
            if(omen&&api.value(behaviour_enabled,omen,enabled)&&enabled&&
               api.method(api.object_class(omen),"OnPointerDown","UnityEngine.EventSystems.PointerEventData","System.Void",false,true))
                emit(omen,true,"battle_description");
        }
    }
    // No display/input path consumes this proof. The opt-in sample can see
    // the last completed turn even after the usable command bar retires.
    if(spider_trace||spider_trace_was_on)
        defense_json+=spider_execution_frame(battle_owner_before_outro,spider_outro,started);
    spider_trace_was_on=spider_trace;
    // A network retry can also be a UISlot in the generic walk. Emit it once,
    // with its exact role, before the generic budget can truncate that walk.
    std::vector<int32_t> network_control_ids;
    capture_network_controls([&](void *button,bool enabled,const char *role,void *geometry,void *owner) {
        int32_t id=0;
        if(!visible(button)||!api.value(instance_id,button,id)||!id||
           std::find(network_control_ids.begin(),network_control_ids.end(),id)!=network_control_ids.end())return;
        network_control_ids.push_back(id);
        emit(button,enabled,role,geometry,owner);
    });
    // Battle/defense queries and Unity's indivisible raycast must not consume the
    // bounded generic-control walk before it starts. A requested hit test used to
    // turn an otherwise complete battle frame into a truncated, unusable frame.
    const auto walk_budget_started=millis();
    const auto initial_hit_test_ms=hit_test_ms;
    const auto walk_allowance=control_walk_budget.allowance();
    bool walk_timed_out=false;
    void *starting_gift_class=api.klass("MainUI.SelectEgoGiftScrollViewItem");
    for(int i=0;i<count;++i) {
        if(emitted>=240) {truncated=true;break;}
        if(millis()-walk_budget_started-(hit_test_ms-initial_hit_test_ms)>walk_allowance) {
            truncated=true;walk_timed_out=true;break;
        }
        visited++;
        void *button=element(buttons,i);
        if(!button)continue;
        bool enabled=false;if(!api.value(interactable,button,enabled))continue;
        // Card descriptions can contain their own keyword click handler. The actual
        // input probe must hit the card or a passive child, not that nested handler.
        const bool starting_gift=starting_gift_class&&api.assignable(starting_gift_class,api.object_class(button));
        // The category opening uses another row type: btn_main surrounds both
        // the icon and the description, so the centre can open a keyword link.
        // For the actual touch probe, sample the icon, never the text half.
        bool opening_gift=false;void *icon=nullptr;
        int32_t button_id=0;
        if(!network_control_ids.empty()||hit_target)api.value(instance_id,button,button_id);
        if(std::find(network_control_ids.begin(),network_control_ids.end(),button_id)!=network_control_ids.end())continue;
        if(hit_target&&button_id==hit_target&&
           path(button).find("SelectEgoGift")!=std::string::npos) {
            auto rows=objects(api.klass("EgoGiftUIWithDescriptionObject"));Root hold(rows);
            if(hold.valid()&&length(rows)<=24)for(int j=0;j<length(rows);++j) {
                void *row=element(rows,j);
                if(!visible(row)||button_field(row,"btn_main")!=button||!owned_by(button,row))continue;
                opening_gift=true;
                void *content=model_field(row,"_egoGiftUI","EgoGiftUIWithDescription");
                void *item=model_field(content,"_iconUI","EgoGiftIconUI");
                if(item&&visible(item)&&owned_by(item,row))icon=item;
                break;
            }
        }
        emit(button,enabled,opening_gift?"mirror_opening_gift":starting_gift?"mirror_starting_gift":"",icon);
    }
    const auto walk_elapsed=millis()-walk_budget_started-(hit_test_ms-initial_hit_test_ms);
    control_walk_budget.completed(walk_elapsed,walk_timed_out);
    if(visible_paths.find("SelectEgoGift")!=std::string::npos) {
        auto panels=objects(api.klass("MainUI.SelectEgoGiftCategorySetUIPanel"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=4)for(int i=0;i<length(panels);++i) {
            auto view=opening_category_view(element(panels,i));
            auto viewport=get_ref(view.scroll,"get_viewport","UnityEngine.RectTransform");
            if(view.scroll&&viewport)emit(view.scroll,true,"opening_category_scroll",viewport);
        }
        // The shipped keyword popup dismisses through its inner EventTrigger,
        // not an ordinary close button enumerated by the selectable walk.
        auto popups=objects(api.klass("MainUI.BuffKeywordToolTipUIPopup"));Root hold(popups);
        if(hold.valid()&&length(popups)<=4)for(int i=0;i<length(popups);++i) {
            void *popup=element(popups,i);
            if(!visible(popup))continue;
            void *tooltip=model_field(popup,"_toolTip","BuffKeywordToolTipUI");
            bool showing=false,enabled=false;
            if(!tooltip||!visible(tooltip)||!owned_by(tooltip,popup)||
               !get_bool(tooltip,"IsActive",showing)||!showing)continue;
            void *dismiss=model_field(tooltip,"_closeTrigger","UnityEngine.EventSystems.EventTrigger");
            if(dismiss&&owned_by(dismiss,tooltip)&&api.value(behaviour_enabled,dismiss,enabled)&&enabled)
                emit(dismiss,true,"mirror_gift_keyword_dismiss");
        }
    }
    if(visible_paths.find("SelectTheme")!=std::string::npos) {
        auto cards=objects(api.klass("MirrorDungeonSelectThemeItemUI"));Root hold_cards(cards);
        if(hold_cards.valid()&&length(cards)<=8)for(int i=0;i<length(cards);++i) {
            void *card=element(cards,i);bool exists=false;
            if(get_bool(card,"IsDataExist",exists)&&exists) {
                void *view=ref_field(card,"_viewport","UnityEngine.RectTransform");
                if(view&&owned_by(view,card))emit(card,true,"mirror_theme",view);
            }
        }
    }
    if(visible_paths.find("ThemeListUI")!=std::string::npos) {
        auto lists=objects(api.klass("MainUI.MirrorDungeonThemeListUIPopup"));Root hold(lists);
        if(hold.valid()&&length(lists)<=4)for(int i=0;i<length(lists);++i){
            void *panel=element(lists,i);if(!panel||!visible(panel))continue;
            void *list=model_field(panel,"_cardList","MirrorDungeonThemeListUI");
            void *scroll=list?ref_field(list,"_scroll","UnityEngine.UI.ScrollRect"):nullptr;
            void *viewport=scroll?get_ref(scroll,"get_viewport","UnityEngine.RectTransform"):nullptr;
            if(scroll&&viewport&&owned_by(scroll,list)&&owned_by(list,panel))emit(scroll,true,"theme_observe_scroll",viewport);
        }
    }
    if(visible_paths.find("StartBuffCard")!=std::string::npos) {
        auto panels=objects(api.klass("MirrorDungeonStartBuffCardUIPanel"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=2)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!visible(panel))continue;
            void *modal=model_field(panel,"_purchaseModalUI","MirrorDungeonRestBuffPurchaseModalUI");
            if(!modal||!visible(modal)||!owned_by(modal,panel))continue;
            void *toggle=ref_field(modal,"_changeToCostToggle","UnityEngine.UI.Toggle");bool enabled=false;
            if(toggle&&owned_by(toggle,modal)&&api.value(selectable_enabled,toggle,enabled)) {
                // The Toggle's label/container is wider than its clickable checkbox.
                // Use the actual Selectable graphic, then keep the same raycast gate.
                void *graphic=get_ref(toggle,"get_targetGraphic","UnityEngine.UI.Graphic");bool raycast=false;
                if(!graphic||!visible(graphic)||!owned_by(graphic,toggle)||
                        !get_bool(graphic,"get_raycastTarget",raycast)||!raycast)graphic=nullptr;
                emit(toggle,enabled,"start_buff_conversion",graphic);
            }
        }
    }
    if(!battle_found) {
        auto logins=objects(api.klass("LoginSceneManager"));Root hold_login(logins);
        if(hold_login.valid()&&length(logins)<=2)for(int i=0;i<length(logins);++i) {
            void *login=element(logins,i);if(!login||!visible(login))continue;
            void *trigger=model_field(login,"trigger_gameStart","UnityEngine.EventSystems.EventTrigger");
            void *label=model_field(login,"img_touchToStart","UnityEngine.UI.Image");
            bool enabled=false;
            if(trigger&&label&&visible(label)&&login_input_ready(login)&&get_bool(trigger,"get_enabled",enabled)&&enabled)
                emit(trigger,true,"login_start",label,trigger);
        }
    }
    if(visible_paths.find("Formation")!=std::string::npos) {
        auto items=objects(api.klass("MainUI.FormationUIDeckToggle"));Root hold_items(items);
        if(hold_items.valid()&&length(items)<=40)for(int i=0;i<length(items);++i) {
            void *toggle=ref_field(element(items,i),"_toggle","UnityEngine.UI.Toggle");bool enabled=false;
            if(toggle&&api.value(selectable_enabled,toggle,enabled))emit(toggle,enabled,"formation_team");
        }
        auto names=objects(api.klass("MainUI.FormationNameSettingsPanel"));Root hold_names(names);
        if(hold_names.valid()&&length(names)<=2)for(int i=0;i<length(names);++i) {
            void *panel=element(names,i);if(!visible(panel))continue;
            void *groups=list_field(panel,"_filterContents","FormationFilterContentUI");int32_t count=0;
            if(get_int(groups,"get_Count",count)&&count>=0&&count<=12)for(int32_t j=0;j<count;++j){
                void *group=formation_item(groups,j,"FormationFilterContentUI");void *toggles=list_field(group,"_toggles","FormationListFilterToggleUI");int32_t n=0;
                if(get_int(toggles,"get_Count",n)&&n>=0&&n<=300)for(int32_t k=0;k<n;++k){
                    void *entry=formation_item(toggles,k,"FormationListFilterToggleUI");bool enabled=false;
                    void *toggle=ref_field(entry,"toggle_self","UnityEngine.UI.Toggle");
                    if(toggle&&get_bool(entry,"get_Interactable",enabled))emit(toggle,enabled,"formation_name");}
            }
            void *scroll=ref_field(panel,"_scrollRect","UnityEngine.UI.ScrollRect");
            void *viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");bool vertical=false;
            if(scroll&&viewport&&get_bool(scroll,"get_vertical",vertical)&&vertical&&owned_by(scroll,panel))emit(scroll,true,"formation_name_scroll",viewport);
        }
        auto panels=objects(api.klass("MainUI.FormationUIDeckPanel"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=16)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!panel||!visible(panel))continue;
            void *scroll=formation_team_scroll(panel);
            void *viewport=formation_viewport(scroll);
            Vector2 anchor{};
            if(formation_scroll_point(scroll,viewport,anchor))
                emit(scroll,true,"formation_team_scroll",viewport,nullptr,&anchor);
        }
        auto codes=objects(api.klass("LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup"));Root hold_codes(codes);
        if(hold_codes.valid()&&length(codes)<=16)for(int i=0;i<length(codes);++i) {
            void *popup=element(codes,i);if(!visible(popup))continue;
            void *input=ref_field(popup,"_inputField","TMPro.TMP_InputField");bool enabled=false;
            if(input&&owned_by(input,popup)&&api.value(selectable_enabled,input,enabled))emit(input,enabled,"formation_code_input");
        }
    }
    if(visible_paths.find("Shop")!=std::string::npos) {
        auto portraits=objects(api.klass("MainUI.DungeonShopPersonalityChoiceButtonUI"));Root hold(portraits);
        if(hold.valid()&&length(portraits)<=24)for(int i=0;i<length(portraits);++i) {
            void *portrait=element(portraits,i);bool blocked=true,enabled=false;
            if(!portrait||!visible(portrait)||!get_bool(portrait,"CantSelectButton",blocked)||blocked)continue;
            void *trigger=model_field(portrait,"_trigger","UnityEngine.EventSystems.EventTrigger");
            if(trigger&&owned_by(trigger,portrait)&&api.value(behaviour_enabled,trigger,enabled))
                emit(trigger,enabled,"shop_personality",portrait,trigger);
        }
    }
    if(visible_paths.find("ObservationEgoGift")!=std::string::npos) {
        auto panels=objects(api.klass("MainUI.ObservationEgoGiftUI"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=4)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!visible(panel))continue;
            void *scroll=observation_scroll(panel),*viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
            if(scroll&&viewport)emit(scroll,true,"observation_scroll",viewport);
        }
    }
    if(visible_paths.find("Shop")!=std::string::npos) {
        auto panels=objects(api.klass("Dungeon.Shop.MirrorDungeonShopUIController"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=4)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!visible(panel))continue;
            void *scroll=shop_product_scroll(panel),*viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
            if(scroll&&viewport)emit(scroll,true,"shop_scroll",viewport);
            void *skills=shop_product_scroll(panel,true);
            if(skills&&skills!=scroll) {
                void *skill_view=get_ref(skills,"get_viewport","UnityEngine.RectTransform");
                if(skill_view)emit(skills,true,"shop_scroll",skill_view);
            }
        }
    }
    for(bool sale:{false,true}) {
        if(visible_paths.find(sale?"EgoGiftSellPanelUI":"EgoGiftUpgradePanelUI")==std::string::npos)continue;
        auto panels=objects(api.klass(sale?"EGOGift.EgoGiftSellPanelUI":"EGOGift.EgoGiftUpgradePanelUI"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=4)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!visible(panel))continue;
            void *scroll=shop_gift_scroll(panel,sale),*viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
            if(scroll&&viewport)emit(scroll,true,sale?"shop_sell_scroll":"shop_upgrade_scroll",viewport);
        }
    }
    if(visible_paths.find("Combine")!=std::string::npos) {
        auto panels=objects(api.klass("EGOGift.EgoGiftCombinePanelUI"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=8)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!visible(panel))continue;
            void *scroll=fusion_scroll(panel);
            void *viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
            if(scroll&&viewport)emit(scroll,true,"fusion_scroll",viewport);
        }
        auto items=objects(api.klass("EGOGift.EgoGiftCombineSlot_Owned"));Root hold_items(items);
        if(hold_items.valid()&&length(items)<=160)for(int i=0;i<length(items);++i) {
            void *item=element(items,i);bool allowed=false;
            if(get_bool(item,"get_AllowCombine",allowed)&&
                !api.assignable(api.klass("UISlot"),api.object_class(item)))emit(item,allowed,"fusion_material");
        }
    }
    if(visible_paths.find("ChoiceEvent")!=std::string::npos) {
        auto events=objects(api.klass("ChoiceEvent.ChoiceEventController"));Root hold_events(events);
        if(hold_events.valid()&&length(events)<=4)for(int i=0;i<length(events);++i) {
            void *event=element(events,i);bool activated=false;
            if(!event||!visible(event)||!get_bool(event,"get_IsActivated",activated)||!activated)continue;
            void *section=model_field(event,"_choiceSectionUI","ChoiceEvent.ChoiceSectionUI");
            // Result ScrollRects receive hits themselves; transparent narrative text lets
            // them reach the controller's bound input/background. Both belong to this event.
            // A sibling result viewport must never be mistaken for an unrelated overlay.
            auto emit_dialogue=[&](void *scroll,const char *role) {
                void *button=button_field(scroll,"btn_choiceEventController");bool enabled=false;
                void *input_owner=nullptr;
                if(button&&visible(button)&&owned_by(button,event)&&owned_by(scroll,event)&&
                   api.value(interactable,button,enabled)&&enabled)
                    input_owner=button;
                else {
                    void *background=model_field(event,"_backgroundUI","Dungeon.UI.Event.ChoiceEventBackgroundUI");
                    if(background&&visible(background)&&owned_by(background,event))input_owner=background;
                }
                if(owned_by(scroll,event))emit(scroll,true,role,nullptr,input_owner);
            };
            void *progress=model_field(event,"_eventProgressData","ChoiceEvent.ChoiceEventProgressData");
            void *result_data=get_ref(progress,"get_ResultData","ChoiceEvent.ChoiceResultData");
            void *result=model_field(event,"_resultSectionUI","ChoiceEvent.ResultSectionUI");
            if(result_data&&result&&visible(result)) {
                void *candidate=nullptr;bool result_blocked=true;
                // Completed scenario text stays on the left while the result/reward text
                // waits on the right. Resolve the active result first, rather than treating
                // two visible boxes as ambiguous and reverting to the old choice section.
                for(const char *name:{"_activeResultDesc","_scenarioScrollBox"}) {
                    void *scroll=model_field(result,name,"ChoiceScrollViewBox");bool scroll_blocked=true;
                    void *text=model_field(scroll,"tmp_content","TMPro.TMP_Text");
                    void *content=text?api.call(tmp_text,text):nullptr;
                    if(scroll&&visible(scroll)&&event_text_visible(text)&&content&&api.string_length(content)>0) {
                        if(get_bool(scroll,"IsInputBlocked",scroll_blocked)&&!scroll_blocked)candidate=scroll;
                        break;
                    }
                }
                if(candidate&&get_bool(result,"IsInputBlocked",result_blocked)&&!result_blocked)
                    emit_dialogue(candidate,"event_result_dialogue");
                continue;
            }
            if(!section||!visible(section)||!progress)continue;
            int32_t event_type=0;
            if(!api.value(api.method(api.object_class(progress),"get_CurrentEventType","","CHOICE_EVENT_TYPE"),progress,event_type))continue;
            const bool choice_event=enum_is(event_type,"CHOICE_EVENT_TYPE","EVENT");
            const bool coin_event=enum_is(event_type,"CHOICE_EVENT_TYPE","COIN_EVENT");
            if(!choice_event&&!coin_event)continue;
            // Coin events also start with ordinary narrative; the pooled personality
            // object can be active while its judgement box and portraits are hidden.
            // Prefer a rendered judgement box, otherwise use this event's rendered story.
            // Never advance a transparent placeholder or fall through a blocked live box.
            for(const char *name:{"_behaveScrollBox","_topPanelScrollBox"}) {
                if(!coin_event&&strcmp(name,"_behaveScrollBox")==0)continue;
                void *scroll=model_field(section,name,"ChoiceScrollViewBox");bool blocked=true;
                void *text=model_field(scroll,"tmp_content","TMPro.TMP_Text");
                void *content=text?api.call(tmp_text,text):nullptr;
                if(!scroll||!visible(scroll)||!event_text_visible(text)||!content||api.string_length(content)<=0)continue;
                if(get_bool(scroll,"IsInputBlocked",blocked)&&!blocked)emit_dialogue(scroll,"event_dialogue");
                break;
            }
        }
        // Result panels advance through an EventTrigger, not a UISlot. Expose the actual target
        // only when the typed result UI accepts input; delivery still uses normal touch/raycast.
        auto results=objects(api.klass("ChoiceEvent.ResultSectionUI"));Root hold_results(results);
        if(hold_results.valid()&&length(results)<=4)for(int i=0;i<length(results);++i) {
            void *section=element(results,i);bool blocked=true,enabled=false;
            if(!section||!visible(section)||!get_bool(section,"IsInputBlocked",blocked)||blocked)continue;
            void *next=ref_field(section,"trigger_nextEvent","UnityEngine.EventSystems.EventTrigger");
            if(next&&api.value(behaviour_enabled,next,enabled))emit(next,enabled,"event_continue");
        }
        auto portraits=objects(api.klass("ChoiceEvent.PersonalityChoiceButton"));Root hold_portraits(portraits);
        if(hold_portraits.valid()&&length(portraits)<=24)for(int i=0;i<length(portraits);++i) {
            void *portrait=element(portraits,i);bool blocked=true;
            if(get_bool(portrait,"CantSelectButton",blocked))emit(portrait,!blocked,"event_sinner");
        }
    }
    if(visible_paths.find("ContMine")!=std::string::npos||visible_paths.find("ExpDungeon")!=std::string::npos||visible_paths.find("ThreadDungeon")!=std::string::npos) {
        auto counters=objects(api.klass("MainUI.ContMineCounterUI"));Root hold_counters(counters);
        if(hold_counters.valid()&&length(counters)<=80)for(int i=0;i<length(counters);++i) {
            void *counter=element(counters,i);if(!counter||!visible(counter))continue;
            void *button=button_field(counter,"_mainBtn");
            void *arrow=ref_field(counter,"_dropDownArrow","UnityEngine.RectTransform");bool enabled=false;
            if(button&&arrow&&owned_by(button,counter)&&owned_by(arrow,counter)&&
                api.value(interactable,button,enabled)&&enabled)
                emit(arrow,true,"daily_counter_toggle",nullptr,button);
        }
    }
    if(visible_paths.find("ExpDungeon")!=std::string::npos) {
        auto panels=objects(api.klass("MainUI.ExpDungeonUIPanel"));Root hold_panels(panels);
        if(hold_panels.valid()&&length(panels)<=4)for(int i=0;i<length(panels);++i) {
            void *panel=element(panels,i);if(!panel||!visible(panel))continue;
            void *scroll=ref_field(panel,"_scrollRect","UnityEngine.UI.ScrollRect");
            void *viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");bool horizontal=false;
            if(scroll&&viewport&&visible(scroll)&&get_bool(scroll,"get_horizontal",horizontal)&&horizontal&&owned_by(scroll,panel))
                emit(scroll,true,"daily_scroll",viewport);
        }
    }
    ThreadPickerView thread{};
    if(visible_paths.find("ThreadDungeon")!=std::string::npos&&visible_paths.find("CheckPopup")!=std::string::npos) {
        thread=thread_picker_view();
        if(thread.scroll)emit(thread.scroll,true,"thread_scroll",thread.view);
    }
    const auto controls_done=millis();
    static BattleRosterCadence roster;
    // Do not serialize the whole roster every input in a foreground Helm
    // fight either. Re-sample immediately at transitions and on result screens.
    const bool helm=smart_observation.load()!=0 || (battle_features.load()&1)!=0;
    const bool deferred=roster.defer(background_muted.load()||helm,battle_found?controller_id:0,
        truncated || visible_paths.find("BattleResult")!=std::string::npos ||
        visible_paths.find("Reward")!=std::string::npos || visible_paths.find("Formation")!=std::string::npos,started);
    const auto inventory_json=deferred?"null":capture_inventory();const auto inventory_done=millis();
    const auto formations_json=deferred?"null":capture_formations();const auto formations_done=millis();
    const auto models_json=capture_models(visible_paths,thread);const auto models_done=millis();
    json<<"],\"inventory\":"<<inventory_json<<",\"formations\":"<<formations_json<<",\"formationsAt\":"<<(deferred?0:formations_sampled_at)<<",\"formationNames\":"<<(deferred?"null":formation_names)<<",\"models\":"<<models_json<<",\"totalControls\":"<<count<<",\"visited\":"<<visited
        <<",\"battle\":{\"supported\":"<<(battle_capable?"true":"false")
        <<",\"active\":"<<(battle_found?"true":"false")<<",\"selectedAll\":"<<(selected_all?"true":"false")
        <<",\"controllerCount\":"<<operation_count<<",\"liveControllers\":"<<owners
        <<",\"barRead\":"<<bar_read<<",\"controllerId\":"<<controller_id
        <<",\"endEnabled\":"<<(end_enabled?"true":"false")<<",\"slotCount\":"<<active_slots<<defense_json<<'}'
        <<",\"truncated\":"<<(truncated?"true":"false")<<",\"queryMs\":"<<(walking_started-started)
        <<",\"walkBudgetMs\":"<<walk_allowance<<",\"walkMs\":"<<walk_elapsed
        <<",\"truncatedReason\":"<<quote(!truncated?"":walk_timed_out?"time_budget":"control_limit")
        <<",\"hitTestMs\":"<<hit_test_ms<<",\"captureMs\":"<<(millis()-started)
        <<",\"handMs\":"<<hand_ms<<",\"helmFlags\":"<<smart_observation.load()
        <<",\"battleRosterDeferred\":"<<(deferred?"true":"false")
        <<",\"controlsMs\":"<<(controls_done-started)<<",\"inventoryMs\":"<<(inventory_done-controls_done)
        <<",\"formationsMs\":"<<(formations_done-inventory_done)<<",\"modelsMs\":"<<(models_done-formations_done)
        <<",\"objectQueries\":"<<queries.queries<<",\"objectQueryHits\":"<<queries.hits
        <<",\"batchedTypes\":"<<queries.batch_hits<<",\"batchObjects\":"<<queries.batch_count<<'}';
    publish(json.str());
    if(diagnostic)__android_log_print(ANDROID_LOG_INFO,"LimbusAutomation","first capture end controls=%d",emitted);
}
std::atomic<int> requested_fps{0};
Method fps_get=nullptr, fps_set=nullptr;
// Only the Unity player-loop thread owns or writes the effective target.
int fps_owned=0;
int32_t fps_previous=-1;
int64_t fps_checked=0;
int fps_last_request=-1;
void apply_frame_limit(int64_t now, bool background) {
    const int user=requested_fps.load();
    const int mode=background ? -2 : user;
    if(!background){background_frame_limit=0;cruise_cpu.reset();}
    if((mode==0&&fps_owned==0)||!fps_get||!fps_set)return;
    if(mode==fps_last_request&&now-fps_checked<500)return;
    fps_checked=now;
    fps_last_request=mode;
    background_frame_limit=0;
    int32_t current=0;
    if(!api.value(fps_get,nullptr,current))return;
    // Preserve a newer game-selected target, including on the way to restore.
    if(fps_owned==0||current!=fps_owned)fps_previous=current;
    if(background){
        timespec ts{};
        if(clock_gettime(CLOCK_PROCESS_CPUTIME_ID,&ts)==0)
            cruise_cpu.sample(now,ts.tv_sec*1000LL+ts.tv_nsec/1000000);
    }
    const int request=cruise_frame_target(background,user);
    int32_t desired=request!=0?request:fps_previous;
    if(current!=desired) {
        void *args[]={&desired};void *error=nullptr;
        api.invoke_boxed(fps_set,nullptr,args,&error);
        if(error)return;
        // Retain ownership even if this particular readback fails.
        fps_owned=request;
        if(!api.value(fps_get,nullptr,current)||current!=desired)return;
        __android_log_print(ANDROID_LOG_INFO,"BybusFrameRate","applied requested=%d unityTarget=%d",request,current);
    } else if(fps_owned!=request) {
        fps_owned=request;
        __android_log_print(ANDROID_LOG_INFO,"BybusFrameRate","applied requested=%d unityTarget=%d",request,current);
    }
    if(background)background_frame_limit=current;
}
template<class T>
void update_mixer(CruiseMixer<T>& mixer, Method get, Method set, bool mute, T silent) {
    if(!get||!set)return;
    mixer.reconcile(mute,silent,[get](T& out){return api.value(get,nullptr,out);},
        [set](T desired){
            void *args[]={&desired};void *error=nullptr;
            api.invoke_boxed(set,nullptr,args,&error);
            return !error;
        });
}
#include "LimbusCruiseAudio.inc"
#include "LimbusPortraitReload.inc"
#include "LimbusSkinVisual.inc"
#if defined(BYBUS_LOCAL_BATTLE_SIDECAR)
#include "LimbusBattleSidecarQa.inc"
#endif
#if defined(BYBUS_LOCAL_VOICE_TRACE) || defined(BYBUS_LOCAL_VOICE_SWAP)
#include "LimbusVoiceReadTrace.inc"
#endif
#if defined(BYBUS_LOCAL_VOICE_SWAP)
#include "LimbusVoiceSwapQa.inc"
#endif
#if defined(BYBUS_LOCAL_BATTLE_BUNDLE_TRACE)
#include "LimbusBattleBundleTrace.inc"
#endif
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE) || defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
#include "LimbusMusicSceneTrace.inc"
#endif
#if defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
#include "LimbusTitleMusic.inc"
#include "LimbusSkinVoice.inc"
#endif

void render(Method method) {
    if(hot_portrait::resultWatch.until)hot_portrait::beforeCanvas(millis());
    original_render(method);
    // FMOD belongs to this game's process; Android media volume is untouched.
    const bool mute=background_muted.load();
    const int64_t now=millis();
    apply_frame_limit(now,mute);
    const bool changed=refresh_extensions.exchange(false);
    if(changed) {
        if(limbus_mods::active()) {
            // This is Unity's player loop, never the file observer's thread.
            limbus_runtime::Symbols symbols;
            {std::lock_guard<std::mutex> guard(initialization_lock);symbols=deferred_symbols;}
            if(symbols.ready())limbus_mods::initialize(symbols);
        }
        hot_portrait::next=0;
#if defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
        title_music::next=0;
        title_music::titleConfig.lastConfig=title_music::lobbyConfig.lastConfig=0;
        if(!limbus_mods::active())title_music::poll(now,true);
#endif
    }
    static bool rebinding_fonts=false;
    if(changed || rebinding_fonts)rebinding_fonts=update_limbus_font_selection(changed);
    if(limbus_mods::active()) {
        hot_portrait::releaseReusedCards(now);
        if(now>=input_until.load())hot_portrait::draw(now);
        skin_visual::poll(now);
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE)
        if(now>=input_until.load())music_scene_trace::poll(now);
#endif
#if defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
        title_music::poll(now,mute);
        skin_voice::poll(now,mute);
#endif
#if defined(BYBUS_LOCAL_BATTLE_SIDECAR)
        if(now>=input_until.load()) battle_sidecar_qa::poll(now);
#endif
#if defined(BYBUS_LOCAL_VOICE_TRACE)
        voice_read_trace::poll(now);
#endif
#if defined(BYBUS_LOCAL_VOICE_SWAP)
        voice_swap_qa::poll(now);
#endif
#if defined(BYBUS_LOCAL_BATTLE_BUNDLE_TRACE)
        if(now>=input_until.load())
            battle_bundle_trace::poll(now,limbus_mods::observedBattleOpens(),limbus_mods::observedBattleSidecars());
#endif
    } else {
        if(changed || !hot_portrait::owned.empty() || hot_portrait::scene_detail::lease.gradient || hot_portrait::inline_status::holding())
            hot_portrait::draw(now,{},true);
        skin_visual::suspend();
#if defined(BYBUS_LOCAL_TITLE_MUSIC) || defined(BYBUS_LOCAL_LOBBY_MUSIC)
        skin_voice::suspend(now);
#endif
    }
    // Read the actual device-facing group independently of RuntimeManager's
    // cached event bit. Check sooner during output creation or a missed write.
    const bool masterPending=mute&&(!master_output.gate.known||!master_output.gate.muted);
    if(mute!=last_mute_request||((master_output.needed(mute)||fmod_mixer.owned||unity_mixer.owned)&&
            now-audio_checked>=(masterPending?100:350))) {
        audio_checked=now;
        last_mute_request=mute;
        update_mixer(fmod_mixer,audio_get,audio_set,mute,true);
        update_mixer(unity_mixer,volume_get,volume_set,mute,0.0f);
        if(master_output.needed(mute))game_fmod::update_master(mute);
    }
    if(!available.load()||lease_until.load()==0)return;
    if(now>lease_until.load())return;
    if(ego_animation_id.load())refresh_ego_hold();
    if(outro_id.load())refresh_outro_wait();
    if(now<input_until.load()) {
        // Read Unity's frame number only on its render thread, and only during
        // an authorized touch. Multiple Canvas callbacks are not multiple frames.
        int32_t frame=0;
        if(api.value(time_frame_count,nullptr,frame)&&frame!=last_input_frame) {
            last_input_frame=frame;
            sample_link(input_frames.load()+1);
            input_frames.fetch_add(1);
        }
        // Full discovery can occupy hundreds of milliseconds on large panels.
        // Let Unity consume DOWN / MOVE / UP before the next bounded capture.
        return;
    }
    // Hit tests and the first frame after UP are edge-triggered. Do not
    // rescan the whole Unity hierarchy at high frequency while idle.
    const int64_t released=released_at.load();
    const bool recent= released>0 && now>=released && now-released<850;
    const bool outro=outro_id.load() && static_cast<int32_t>(requested_pair.load())==outro_id.load();
    if(!fresh_target.exchange(false) && !(recent && released>=last_capture) &&
        now-last_capture<(outro?160:recent?220:750))return;
    last_capture=now;
    try {capture();} catch(...) {publish("{\"schema\":1,\"status\":\"observation_failed\"}");lease_until=0;}
}
}

void configure(bool enabled) {
    available.store(enabled);
    if(!enabled){background_muted=false;lease_until=0;input_until=0;return;}
    limbus_runtime::Symbols symbols;
    {std::lock_guard<std::mutex> guard(initialization_lock);symbols=deferred_symbols;}
    if(symbols.ready())initialize(symbols);
    else publish("{\"schema\":1,\"status\":\"engine_symbols_pending\"}");
}
void refresh_mod_resources() {
    limbus_runtime::Symbols symbols;
    {std::lock_guard<std::mutex> guard(initialization_lock);symbols=deferred_symbols;}
    if(!symbols.ready())return; // Normal startup will read the committed configuration.
    refresh_extensions.store(true);
    // Share the same deferred renderer as frame-rate changes. Do not enable
    // cruise, request gameplay observations or acquire an input lease.
    if(limbus_mods::active()) initialize(symbols);
}
void request_frame_limit(int limit) {
    if(limit!=0&&limit!=30&&limit!=60&&limit!=90&&limit!=120)return;
    const int previous=requested_fps.exchange(limit);
    if(limit==0||previous==limit)return;
    limbus_runtime::Symbols symbols;
    {std::lock_guard<std::mutex> guard(initialization_lock);symbols=deferred_symbols;}
    if(symbols.ready())initialize(symbols);
}
void background_audio(bool muted) {background_muted.store(muted&&available.load());}
void battle_feature_flags(int flags,const std::vector<int32_t> &rules) {
    {std::lock_guard<std::mutex> lock(ego_rules_lock);ego_requested_rules=rules.size()<=48?rules:std::vector<int32_t>{};}
    smart_observation.store(available.load()&&(flags&4)?(flags&(28|512|kHelmBranches|kHelmLinksOnly|kHelmSpiderVideo|limbus_spider_execution::kObserverMask)):0);
    battle_features.store(available.load()?(flags&(3|32)):0);if(!(flags&2))ego_animation_id=0;
}
int64_t link_point(int64_t capture,int controller,int round,int action,int rect,int64_t min_frame) {
    if(!available.load()||millis()>=input_until.load())return -1;
    std::lock_guard<std::mutex> lock(link_sample_lock);
    const auto &p=link_sample;
    if(!controller||round<=0||!action||!rect||capture<=0||p.capture!=uint64_t(capture)||
       p.controller!=controller||p.round!=round||p.action!=action||p.rect!=rect||p.frame<min_frame)return -1;
    return p.point;
}
int64_t input_frame(int lease) {
    if(lease==0 && input_until.exchange(0)>0) released_at.store(millis());
    if(!available.load()||!input_frame_ready.load()||millis()>lease_until.load())return -1;
    if(lease==-3)return outro_id.load();
    if(lease==-2)return battle_features.load()&2?ego_animation_id.load():0;
    if(lease>0)input_until=millis()+std::min(lease,3400);
    return input_frames.load();
}
void request_observation(int lease, int target, int endpoint) {
    lease_until.store(available.load()&&lease>0?millis()+std::min(lease,5000):0);
    const int32_t next=available.load()&&lease>0?target:0;
    const uint64_t pair=static_cast<uint32_t>(next) |
        (next&&next!=-1 ? static_cast<uint64_t>(static_cast<uint32_t>(endpoint))<<32 : 0);
    if(requested_pair.exchange(pair)!=pair && next!=0 && next!=-1)fresh_target.store(true);
    if(lease<=0){released_at=0;fresh_target=false;}
}
std::string snapshot() {std::lock_guard<std::mutex> guard(result_lock);return result;}

void initialize(const limbus_runtime::Symbols &symbols) {
    std::lock_guard<std::mutex> guard(initialization_lock);
    deferred_symbols=symbols;
    if((!available.load()&&requested_fps.load()==0&&!limbus_mods::active())||initialized)return;
    // Late enable runs on the Android resume thread. Attach only this call, without
    // resolving game metadata at all while cruise is disabled.
    struct ThreadScope {
        void *thread=nullptr;
        void (*detach)(void *)=nullptr;
        ~ThreadScope(){if(thread&&detach)detach(thread);}
    } scope;
    auto current=symbols.resolve<void *(*)()>("il2cpp_thread_current");
    auto attach=symbols.resolve<void *(*)(void *)>("il2cpp_thread_attach");
    auto domain=symbols.resolve<void *(*)()>("il2cpp_domain_get");
    scope.detach=symbols.resolve<void (*)(void *)>("il2cpp_thread_detach");
    if(!current||!attach||!domain||!scope.detach) {
        publish("{\"schema\":1,\"status\":\"thread_api_unavailable\",\"threadCurrent\":"+std::string(current?"true":"false")+
            ",\"threadAttach\":"+(attach?"true":"false")+",\"domain\":"+(domain?"true":"false")+",\"threadDetach\":"+(scope.detach?"true":"false")+"}");
        return;
    }
    if(!current()){
        void *root=domain();
        if(!root){publish("{\"schema\":1,\"status\":\"domain_pending\"}");return;}
        scope.thread=attach(root);
        if(!scope.thread){publish("{\"schema\":1,\"status\":\"thread_attach_pending\"}");return;}
    }
    initialized=true;
#define LOAD(member,name) api.member=symbols.resolve<decltype(api.member)>(name);if(!api.member){publish("{\"schema\":1,\"status\":\"api_unavailable\"}");return;}
    LOAD(domain,"il2cpp_domain_get") LOAD(assemblies,"il2cpp_domain_get_assemblies")
    LOAD(image,"il2cpp_assembly_get_image") LOAD(class_count,"il2cpp_image_get_class_count") LOAD(class_at,"il2cpp_image_get_class")
    LOAD(class_name,"il2cpp_class_get_name") LOAD(class_namespace,"il2cpp_class_get_namespace") LOAD(parent,"il2cpp_class_get_parent")
    LOAD(methods,"il2cpp_class_get_methods") LOAD(method_name,"il2cpp_method_get_name") LOAD(argc,"il2cpp_method_get_param_count")
    LOAD(method_class,"il2cpp_method_get_class") LOAD(is_value_type,"il2cpp_class_is_valuetype")
    LOAD(flags,"il2cpp_method_get_flags") LOAD(generic,"il2cpp_method_is_generic") LOAD(param,"il2cpp_method_get_param")
    LOAD(returns,"il2cpp_method_get_return_type") LOAD(type_name,"il2cpp_type_get_name") LOAD(free_,"il2cpp_free")
    LOAD(invoke,"il2cpp_runtime_invoke") LOAD(unbox,"il2cpp_object_unbox") LOAD(object_class,"il2cpp_object_get_class")
    LOAD(class_from_type,"il2cpp_class_from_type") LOAD(object_new,"il2cpp_object_new")
    LOAD(value_size,"il2cpp_class_value_size")
    LOAD(class_type,"il2cpp_class_get_type") LOAD(type_object,"il2cpp_type_get_object")
    LOAD(string_length,"il2cpp_string_length") LOAD(string_chars,"il2cpp_string_chars")
    LOAD(gc.retain,"il2cpp_gchandle_new") LOAD(gc.weak,"il2cpp_gchandle_new_weakref")
    LOAD(gc.target,"il2cpp_gchandle_get_target") LOAD(gc.release,"il2cpp_gchandle_free")
    LOAD(assignable,"il2cpp_class_is_assignable_from") LOAD(field,"il2cpp_class_get_field_from_name")
    LOAD(fields,"il2cpp_class_get_fields")
    LOAD(field_flags,"il2cpp_field_get_flags") LOAD(field_type,"il2cpp_field_get_type")
    LOAD(static_value,"il2cpp_field_static_get_value")
    LOAD(field_value,"il2cpp_field_get_value")
    api.set_trail_value=symbols.resolve<decltype(api.set_trail_value)>("il2cpp_field_set_value");
    LOAD(field_object,"il2cpp_field_get_value_object")
#undef LOAD
    // Optional key allocation for bounded, read-only localization lookups.
    api.string_new=symbols.resolve<decltype(api.string_new)>("il2cpp_string_new");
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE)
    api.field_name=symbols.resolve<decltype(api.field_name)>("il2cpp_field_get_name");
#endif
    api.declaring_type=symbols.resolve<decltype(api.declaring_type)>("il2cpp_class_get_declaring_type");
#if defined(BYBUS_LOCAL_BATTLE_SIDECAR)
    api.resolve_battle_qa_icall=symbols.resolve<decltype(api.resolve_battle_qa_icall)>("il2cpp_resolve_icall");
#endif
    size_t n=0;const void **assemblies=api.assemblies(api.domain(),&n);
    if(!assemblies||n>512)return;
    for(size_t a=0;a<n;++a) {
        const void *img=api.image(assemblies[a]);size_t count=api.class_count(img);
        if(count>100000)continue;
        for(size_t i=0;i<count;++i) {
            void *c=api.class_at(img,i);const char *name=api.class_name(c),*ns=api.class_namespace(c);
            if(!name||!ns)continue;
            api.classes.emplace((ns[0]?std::string(ns)+'.':"")+name,c);
            if(!strcmp(name,"Particle")){
                const auto full=api.type(api.class_type(c));
                if(full=="UnityEngine.ParticleSystem+Particle"||full=="UnityEngine.ParticleSystem/Particle"||
                   full=="UnityEngine.ParticleSystem.Particle")api.classes.emplace("BYBUS.UnityParticle",c);
            }
            void *iter=nullptr;
            while(Method m=api.methods(c,&iter)) {void *p=nullptr;memcpy(&p,m,sizeof(p));if(p)api.entries.push_back(reinterpret_cast<uintptr_t>(p));}
        }
    }
    auto method=[](const char *c,const char *n,const char *a,const char *r,bool s=false){return api.method(api.klass(c),n,a,r,s);};
    fps_get=method("UnityEngine.Application","get_targetFrameRate","","System.Int32",true);
    fps_set=method("UnityEngine.Application","set_targetFrameRate","System.Int32","System.Void",true);
    audio_get=method("FMODUnity.RuntimeManager","get_IsMuted","","System.Boolean",true);
    audio_set=method("FMODUnity.RuntimeManager","MuteAllEvents","System.Boolean","System.Void",true);
    volume_get=method("UnityEngine.AudioListener","get_volume","","System.Single",true);
    volume_set=method("UnityEngine.AudioListener","set_volume","System.Single","System.Void",true);
    find_objects=method("UnityEngine.Object","FindObjectsOfType","System.Type,System.Boolean","UnityEngine.Object[]",true);
    find_objects_unsorted=method("UnityEngine.Object","FindObjectsByType","System.Type,UnityEngine.FindObjectsInactive,UnityEngine.FindObjectsSortMode","UnityEngine.Object[]",true);
    auto enum_literal=[](const char *type,const char *name,int32_t &value) {
        void *c=api.klass(type);const void *f=c?api.field(c,name):nullptr;
        uint32_t align=0;
        if(!f||!(api.field_flags(f)&0x10u)||api.type(api.field_type(f))!=type||api.value_size(c,&align)!=sizeof(value))return false;
        api.static_value(f,&value);return true;
    };
    unsorted_known=enum_literal("UnityEngine.FindObjectsInactive","Exclude",exclude_inactive)&&enum_literal("UnityEngine.FindObjectsSortMode","None",sort_none);
    array_length=method("System.Array","get_Length","","System.Int32");
    array_get=method("System.Array","GetValue","System.Int32","System.Object");
    get_name=method("UnityEngine.Object","get_name","","System.String");
    instance_id=method("UnityEngine.Object","GetInstanceID","","System.Int32");
    get_transform=method("UnityEngine.Component","get_transform","","UnityEngine.Transform");
    transform_parent=method("UnityEngine.Transform","get_parent","","UnityEngine.Transform");
    get_game_object=method("UnityEngine.Component","get_gameObject","","UnityEngine.GameObject");
    active=method("UnityEngine.GameObject","get_activeInHierarchy","","System.Boolean");
    get_children=method("UnityEngine.Component","GetComponentsInChildren","System.Type,System.Boolean","UnityEngine.Component[]");
    interactable=method("UISlot","get_interactable","","System.Boolean");
    behaviour_enabled=method("UnityEngine.Behaviour","get_isActiveAndEnabled","","System.Boolean");
    selectable_enabled=method("UnityEngine.UI.Selectable","IsInteractable","","System.Boolean");
    canvas_group_alpha=method("UnityEngine.CanvasGroup","get_alpha","","System.Single");
    operation_auto=method("BattleUI.Operation.NewOperationController","get_AutoSelectManager","","BattleUI.Operation.NewOperationAutoSelectManager");
    operation_end=method("BattleUI.Operation.NewOperationController","get_Trigger_endLine","","UnityEngine.EventSystems.EventTrigger");
    operation_selected=method("BattleUI.Operation.NewOperationController","IsSelectedAll","","System.Boolean");
    operation_end_enabled=method("BattleUI.Operation.NewOperationController","GetEndTriggeActiveState","","System.Boolean");
    operation_slots=method("BattleUI.Operation.NewOperationController","GetActivateSlotCount","","System.Int32");
    if(void *manager=api.klass("BattleUI.Operation.NewOperationAutoSelectManager")) {
        auto toggle_field=[&](const char *name)->const void * {
            const void *field=api.field(manager,name);
            return field&&(api.field_flags(field)&0x10u)==0&&api.type(api.field_type(field))=="UnityEngine.UI.Toggle"?field:nullptr;
        };
        win_toggle_field=toggle_field("toggle_winRate");damage_toggle_field=toggle_field("toggle_damage");
    }
    tmp_text=method("TMPro.TMP_Text","get_text","","System.String");
    screen_width=method("UnityEngine.Screen","get_width","","System.Int32",true);
    time_frame_count=method("UnityEngine.Time","get_frameCount","","System.Int32",true);
    input_frame_ready.store(time_frame_count!=nullptr);
    screen_height=method("UnityEngine.Screen","get_height","","System.Int32",true);
    transform_position=method("UnityEngine.Transform","get_position","","UnityEngine.Vector3");
    world_to_screen=method("UnityEngine.RectTransformUtility","WorldToScreenPoint","UnityEngine.Camera,UnityEngine.Vector3","UnityEngine.Vector2",true);
    get_canvas=method("UnityEngine.Component","GetComponentInParent","System.Type","UnityEngine.Component");
    get_canvas_with_inactive=method("UnityEngine.Component","GetComponentInParent","System.Type,System.Boolean","UnityEngine.Component");
    get_component=method("UnityEngine.Component","GetComponent","System.Type","UnityEngine.Component");
    canvas_camera=method("UnityEngine.Canvas","get_worldCamera","","UnityEngine.Camera");
    canvas_mode=method("UnityEngine.Canvas","get_renderMode","","UnityEngine.RenderMode");
    camera_project=method("UnityEngine.Camera","WorldToScreenPoint","UnityEngine.Vector3","UnityEngine.Vector3");
    camera_main=method("UnityEngine.Camera","get_main","","UnityEngine.Camera",true);
    rect_value=method("UnityEngine.RectTransform","get_rect","","UnityEngine.Rect");
    transform_point=method("UnityEngine.Transform","TransformPoint","UnityEngine.Vector3","UnityEngine.Vector3");
    event_current=method("UnityEngine.EventSystems.EventSystem","get_current","","UnityEngine.EventSystems.EventSystem",true);
    pointer_class=api.klass("UnityEngine.EventSystems.PointerEventData");
    pointer_ctor=method("UnityEngine.EventSystems.PointerEventData",".ctor","UnityEngine.EventSystems.EventSystem","System.Void");
    pointer_position=method("UnityEngine.EventSystems.PointerEventData","set_position","UnityEngine.Vector2","System.Void");
    hit_game_object=method("UnityEngine.EventSystems.RaycastResult","get_gameObject","","UnityEngine.GameObject");
    game_object_transform=method("UnityEngine.GameObject","get_transform","","UnityEngine.Transform");
    raycast_all=method("UnityEngine.EventSystems.EventSystem","RaycastAll",
        "UnityEngine.EventSystems.PointerEventData,System.Collections.Generic.List<UnityEngine.EventSystems.RaycastResult>","System.Void");
    if(!raycast_all)raycast_all=method("UnityEngine.EventSystems.EventSystem","RaycastAll",
        "UnityEngine.EventSystems.PointerEventData,System.Collections.Generic.List`1<UnityEngine.EventSystems.RaycastResult>","System.Void");
    if(raycast_all) {
        hit_list_class=api.class_from_type(api.param(raycast_all,1));
        hit_list_ctor=api.method(hit_list_class,".ctor","","System.Void");
        hit_list_count=api.method(hit_list_class,"get_Count","","System.Int32");
        hit_list_item=api.method(hit_list_class,"get_Item","System.Int32","UnityEngine.EventSystems.RaycastResult");
    }
    void *mode_class=api.klass("UnityEngine.RenderMode");
    if(mode_class) {
        const void *world_literal=api.field(mode_class,"WorldSpace");uint32_t world_alignment=0;
        if(world_literal&&(api.field_flags(world_literal)&0x0050u)==0x0050u&&
            api.type(api.field_type(world_literal))=="UnityEngine.RenderMode"&&api.value_size(mode_class,&world_alignment)==sizeof(int32_t)) {
            api.static_value(world_literal,&world_mode);world_mode_known=true;
        }
        const void *literal=api.field(mode_class,"ScreenSpaceOverlay");uint32_t alignment=0;
        if(literal&&(api.field_flags(literal)&0x0050u)==0x0050u&&
            api.type(api.field_type(literal))=="UnityEngine.RenderMode"&&api.value_size(mode_class,&alignment)==sizeof(int32_t)) {
            api.static_value(literal,&overlay_mode);overlay_mode_known=true;
        }
    }
    Method tick=method("UnityEngine.Canvas","SendWillRenderCanvases","","System.Void",true);
    if(!find_objects||!array_length||!array_get||!get_name||!instance_id||!get_transform||!transform_parent||!get_game_object||!active||!interactable||!tick) {
        publish("{\"schema\":1,\"status\":\"layout_unmatched\"}");return;
    }
    std::sort(api.entries.begin(),api.entries.end());api.entries.erase(std::unique(api.entries.begin(),api.entries.end()),api.entries.end());
    void *pointer=nullptr;memcpy(&pointer,tick,sizeof(pointer));uintptr_t addr=reinterpret_cast<uintptr_t>(pointer);
    auto pos=std::lower_bound(api.entries.begin(),api.entries.end(),addr);
    if(!pointer||pos==api.entries.end()||*pos!=addr||pos+1==api.entries.end()||*(pos+1)-addr<((addr&7u)?20u:16u)) {
        publish("{\"schema\":1,\"status\":\"render_entry_unmatched\"}");return;
    }
    hook_limbus_owned_function(pointer,reinterpret_cast<void *>(render),reinterpret_cast<void **>(&original_render));
    publish(original_render?"{\"schema\":1,\"status\":\"ready\"}":"{\"schema\":1,\"status\":\"render_unavailable\"}");
}
}
