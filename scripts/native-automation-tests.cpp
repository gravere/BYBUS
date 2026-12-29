// Runs the observer's real scoped retain/release with pointer-sized Unity 6 handles.
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusAutomationRuntime.cpp"
#include <cassert>
#include <cstdio>
#include <cstdlib>

// This standalone executable has no Android launcher or active visual overrides.
// Model the same inactive dependencies used by a plain automation session.
JavaVM *vm = nullptr;
jclass nativeEngineClass = nullptr;
namespace limbus_mods {
bool active() { return false; }
StockCacheReadScope::StockCacheReadScope() = default;
StockCacheReadScope::~StockCacheReadScope() = default;
}
void hook_limbus_owned_function(void *, void *, void **) {}

namespace {
using limbus_managed::Handle;
uintptr_t next_handle = UINT64_C(0x123400000000);
std::map<Handle, void *> roots;
int releases = 0;
bool valid_target = true;
Handle retain(void *object, bool) {
    auto handle = reinterpret_cast<Handle>(++next_handle);
    roots.emplace(handle, object);
    return handle;
}
void *target(Handle handle) {
    auto found = roots.find(handle);
    return valid_target && found != roots.end() ? found->second : nullptr;
}
void release(Handle handle) {
    // Truncating the upper bits used to crash at the end of the first capture.
    assert(roots.erase(handle) == 1);
    ++releases;
}
struct FakeMethod {void *body;const char *name;const char *argument;const char *result;bool is_static;};
FakeMethod getter{reinterpret_cast<void *>(1),"GetCount","","System.Int32",false};
FakeMethod overload{reinterpret_cast<void *>(2),"GetCount","System.Int32","System.Int32",false};
FakeMethod static_getter{reinterpret_cast<void *>(3),"GetCount","","System.Int32",true};
FakeMethod query{reinterpret_cast<void *>(4),"Find","","UnityEngine.Object[]",true};
int class_a=0,class_b=0,iterations=0,queries=0,object_array=0;
bool metadata_ready=true;
const void *next_method(void *klass,void **cursor) {
    ++iterations;
    auto i=reinterpret_cast<uintptr_t>(*cursor);*cursor=reinterpret_cast<void *>(i+1);
    if(!metadata_ready||klass!=&class_a||i>=3)return nullptr;
    return i==0?&getter:i==1?&overload:&static_getter;
}
void lookup_cache_tests() {
    using namespace limbus_automation;
    api.methods=next_method;api.parent=[](void *)->void *{return nullptr;};
    api.method_name=[](const void *m){return static_cast<const FakeMethod *>(m)->name;};
    api.generic=[](const void *){return false;};
    api.flags=[](const void *m,uint32_t *)->uint32_t{return static_cast<const FakeMethod *>(m)->is_static?0x10:0;};
    api.returns=[](const void *m)->const void *{return static_cast<const FakeMethod *>(m)->result;};
    api.type_name=[](const void *p)->char *{return strdup(static_cast<const char *>(p));};api.free_=std::free;
    api.argc=[](const void *m)->uint32_t{return *static_cast<const FakeMethod *>(m)->argument?1:0;};
    api.param=[](const void *m,uint32_t)->const void *{return static_cast<const FakeMethod *>(m)->argument;};
    assert(api.method(&class_a,"GetCount","","System.Int32")==&getter);
    const int before=iterations;
    for(int i=0;i<1000;++i)assert(api.method(&class_a,"GetCount","","System.Int32")==&getter);
    assert(iterations==before);
    assert(api.method(&class_a,"GetCount","System.Int32","System.Int32")==&overload);
    assert(api.method(&class_a,"GetCount","","System.Int32",true)==&static_getter);
    assert(!api.method(&class_b,"GetCount","","System.Int32"));
    assert(!api.method(&class_a,"GetCount","","System.Boolean"));
    metadata_ready=false;
    assert(!api.method(&class_a,"GetCount","","System.Int32",false,true));
    metadata_ready=true;
    assert(api.method(&class_a,"GetCount","","System.Int32",false,true)==&getter);
    std::puts("Observer metadata cache: repeated lookups reused, full signatures separated, misses retried");

    api.class_type=[](void *p)->const void *{return p;};
    api.type_object=[](const void *p)->void *{return const_cast<void *>(p);};
    api.invoke=[](const void *m,void *,void **,void **error)->void *{
        assert(m==&query);*error=nullptr;++queries;return &object_array;
    };
    find_objects=&query;find_objects_unsorted=&query;unsorted_known=true;valid_target=true;
    {
        CaptureObjectQueries capture;
        assert(objects(&class_a)->array->get()==&object_array);assert(objects(&class_a)->array->get()==&object_array);
        assert(queries==1&&capture.hits==1&&roots.size()==1);
        assert(objects(&class_a,true)->array->get()==&object_array);assert(queries==2&&roots.size()==2);
        assert(objects(&class_b)->array->get()==&object_array);assert(queries==3&&roots.size()==3);
    }
    assert(roots.empty()&&!capture_queries);
    {CaptureObjectQueries next;objects(&class_a);assert(queries==4&&next.hits==0);}
    assert(roots.empty());
    std::puts("Observer discovery cache: one query per capture and type; all retained arrays released");
}
void batch_discovery_tests() {
    using namespace limbus_automation;
    const auto saved=api;
    static int mono=0,first=0,derived=0,second=0,empty=0,boxed=0;
    static FakeMethod countMethod{reinterpret_cast<void *>(5),"Length","","System.Int32",false};
    static FakeMethod itemMethod{reinterpret_cast<void *>(6),"Item","System.Int32","UnityEngine.Object",false};
    struct Object {void *type;};
    static Object a{&first},b{&second},c{&derived};
    static std::vector<void *> all{&a,&b,&c},exact{&a};
    static int scans=0;static bool oversized=false;
    api.classes["UnityEngine.MonoBehaviour"]=&mono;
    api.assignable=[](void *base,void *type){return base==type||base==&mono||(base==&first&&type==&derived);};
    api.object_class=[](void *object)->void *{return object==&boxed?&boxed:static_cast<Object *>(object)->type;};
    api.value_size=[](void *,uint32_t *){return int32_t(sizeof(int32_t));};
    api.unbox=[](void *object){return object;};
    api.invoke=[](Method method,void *object,void **args,void **error)->void *{
        *error=nullptr;
        if(method==&query){++scans;return args[0]==&mono?&all:&exact;}
        if(method==&countMethod){boxed=object==&all&&oversized?8193:static_cast<int>(static_cast<std::vector<void *> *>(object)->size());return &boxed;}
        if(method==&itemMethod)return static_cast<std::vector<void *> *>(object)->at(*static_cast<int32_t *>(args[0]));
        assert(false);return nullptr;
    };
    const auto priorLength=array_length,priorItem=array_get;array_length=&countMethod;array_get=&itemMethod;
    {
        CaptureObjectQueries scope;
        auto one=objects(&first),two=objects(&second),none=objects(&empty);
        assert(length(one)==2&&element(one,0)==&a&&element(one,1)==&c);
        assert(length(two)==1&&element(two,0)==&b&&length(none)==0);
        assert(scans==1&&scope.batch_hits==3&&roots.size()==1);
        assert(objects(&first)==one&&scope.hits==1);
        auto inactive=objects(&first,true);assert(length(inactive)==1&&scans==2&&roots.size()==2);
        Root held(one);assert(held.valid());
    }
    assert(roots.empty());
    all={&b};
    {CaptureObjectQueries scope;assert(length(objects(&first))==0&&length(objects(&second))==1&&scans==3);}
    assert(roots.empty());
    oversized=true;
    {CaptureObjectQueries scope;assert(length(objects(&first))==1&&scans==5&&scope.batch_hits==0);}
    assert(roots.empty());oversized=false;all={&a,&b,&c};
    array_length=priorLength;array_get=priorItem;api=saved;
    std::puts("Batched discovery: one scan, inheritance, inactive fallback, new scene, bounded size, all roots released");
}
void input_frame_tests() {
    using namespace limbus_automation;
    static int32_t frame=100;
    static int rendered=0;
    original_render=[](const void *){++rendered;};
    time_frame_count=&static_getter;
    api.invoke=[](const void *m,void *,void **,void **error)->void * {
        assert(m==&static_getter);*error=nullptr;return &frame;
    };
    api.object_class=[](void *)->void *{return &class_a;};
    api.value_size=[](void *,uint32_t *)->int32_t{return sizeof(int32_t);};
    api.unbox=[](void *p)->void *{return p;};
    configure(true);request_observation(5000,0,0);input_frame_ready=true;
    input_frames=0;last_input_frame=-1;
    const auto before=snapshot();
    assert(input_frame(2000)==0);
    assert(input_until.load()-millis()<=2000);
    const auto drag_start=millis();
    assert(input_frame(10000)==0);
    // The bounded lease must cover the full 3 s drag and dispatch margin.
    assert(input_until.load()>=drag_start+3400 && input_until.load()-millis()<=3400);
    render(nullptr);render(nullptr);
    assert(input_frame(-1)==1); // Two canvases in one Unity frame count once.
    frame=101;render(nullptr);render(nullptr);
    assert(input_frame(-1)==2&&rendered==4&&snapshot()==before);
    input_frame(0);assert(input_until.load()==0);
    configure(false);assert(input_frame(2000)==-1&&input_until.load()==0);
    render(nullptr);assert(rendered==5);
    std::puts("Gesture frame clock passed: real frames, duplicate canvases, bounded capture deferral and opt-out");
}
void shop_price_tests() {
    using namespace limbus_automation;
    struct Price {int32_t amount;bool hidden,question;} price{149,false,false};
    static const char *priceFields[]={"_price","_isHidePrice","_isPriceQuestion"};
    api.object_class=[](void *o)->void *{return o;};
    api.field=[](void *,const char *name)->const void *{
        for(const auto f:priceFields)if(!strcmp(f,name))return f;return nullptr;
    };
    api.field_flags=[](const void *)->uint32_t{return 0;};
    api.field_type=[](const void *f)->const void *{return !strcmp(static_cast<const char *>(f),"_price")?"System.Int32":"System.Boolean";};
    api.field_value=[](void *o,const void *f,void *out) {
        auto p=static_cast<Price *>(o);auto n=static_cast<const char *>(f);
        if(!strcmp(n,"_price"))memcpy(out,&p->amount,sizeof(p->amount));
        else {bool v=!strcmp(n,"_isHidePrice")?p->hidden:p->question;memcpy(out,&v,sizeof(v));}
    };
    int32_t amount=-1;
    assert(shop_price_value(&price,amount)&&amount==149);
    price.amount=0;assert(shop_price_value(&price,amount)&&amount==0);
    price.amount=INT32_MAX;assert(!shop_price_value(&price,amount));
    price.amount=-1;assert(!shop_price_value(&price,amount));
    price.amount=149;price.hidden=true;assert(!shop_price_value(&price,amount));
    price.hidden=false;price.question=true;assert(!shop_price_value(&price,amount));
    assert(!shop_price_value(nullptr,amount));
    std::puts("Shop price regression: real quote, free price, INT_MAX, hidden and unknown prices");
}
void mirror_difficulty_tests() {
    using namespace limbus_automation;
    const auto saved=api;
    static int save_class=0,phase=0;
    static bool boxed=false,failed=false;
    static FakeMethod getters[]={
        {reinterpret_cast<void *>(7),"IsHardMode","","System.Boolean",false},
        {reinterpret_cast<void *>(8),"IsHardModeOrHigher","","System.Boolean",false},
        {reinterpret_cast<void *>(9),"IsInfinityOrHigher","","System.Boolean",false}
    };
    api.methods=[](void *,void **cursor)->Method {
        const auto i=reinterpret_cast<uintptr_t>(*cursor);*cursor=reinterpret_cast<void *>(i+1);
        return i<3?&getters[i]:nullptr;
    };
    api.object_class=[](void *)->void *{return &save_class;};
    api.value_size=[](void *,uint32_t *)->int32_t{return sizeof(bool);};
    api.field=[](void *,const char *)->const void *{return nullptr;};
    api.unbox=[](void *p)->void *{return p;};
    api.invoke=[](Method m,void *,void **,void **error)->void * {
        *error=nullptr;
        if(m==&getters[1]&&failed){*error=&save_class;return nullptr;}
        boxed=m==&getters[0]?phase==1:m==&getters[1]?phase>=1:phase>=2;
        return &boxed;
    };
    // The real fifth-floor receipt is hard-only=false, infinity=true. Higher
    // stages remain in the hard family for progress, resume and reward checks.
    for(phase=0;phase<=3;++phase) {
        std::ostringstream out;add_mirror_save(out,&save_class);
        assert(out.str().find(phase==0?"\"hard\":false":"\"hard\":true")!=std::string::npos);
        assert(out.str().find(phase>=2?"\"infinity\":true":"\"infinity\":false")!=std::string::npos);
    }
    failed=true;
    std::ostringstream out;add_mirror_save(out,&save_class);
    assert(out.str().find("\"hard\":")==std::string::npos);
    api=saved;
    std::puts("Mirror difficulty: normal, hard, infinity, extreme and unavailable getter passed");
}
void mirror_theme_difficulty_tests() {
    using namespace limbus_automation;
    const auto saved=api;
    static int enum_class=0;
    struct Literal {const char *name;int32_t value;};
    static Literal literals[]={{"NONE",0},{"NORMAL",10},{"HARD",50},{"INFINITY",30},{"EXTREME",40}};
    api.classes["Dungeon.Mirror.MIRROR_DUNGEON_DIFFICULTY_TYPEINDEX"]=&enum_class;
    api.field=[](void *c,const char *name)->const void * {
        if(c!=&enum_class)return nullptr;
        for(const auto &literal:literals)if(!strcmp(literal.name,name))return &literal;
        return nullptr;
    };
    api.field_flags=[](const void *)->uint32_t{return 0x10;};
    api.field_type=[](const void *)->const void *{return "Dungeon.Mirror.MIRROR_DUNGEON_DIFFICULTY_TYPEINDEX";};
    api.value_size=[](void *,uint32_t *)->int32_t{return sizeof(int32_t);};
    api.static_value=[](const void *f,void *out){*static_cast<int32_t *>(out)=static_cast<const Literal *>(f)->value;};
    for(int32_t value:{0,10,50,30,40,999}) {
        std::ostringstream out;add_mirror_theme_difficulty(out,value);
        const bool hard=value==50||value==30||value==40;
        assert(out.str().find(hard?"\"hard\":true":"\"hard\":false")!=std::string::npos);
        assert(out.str().find(value==10?"\"normal\":true":"\"normal\":false")!=std::string::npos);
        assert(out.str().find(value==30||value==40?"\"infinity\":true":"\"infinity\":false")!=std::string::npos);
    }
    api=saved;
    std::puts("Theme difficulty: explicit normal/hard/infinity/extreme literals, none and unknown passed");
}
}

void button_hit_tests() {
    using namespace limbus_automation;
    Vector2 point{50,50};int samples=0;
    {
        // A folded ordinary hand: all root hits land on the neighbouring card.
        const auto projectChild=[](int i,Vector2 f,Vector2 &p){
            p={i==0?-1.f:42.f,120+f.y*50};return true;};
        int count=15;
        assert(find_card_graphic_hit(point,100,200,3,count,millis(),projectChild,[](Vector2 p){return p.y>159;}));
        assert(point.x==42&&point.y>159&&count==17);
        count=15;point={50,50};
        assert(!find_card_graphic_hit(point,100,200,3,count,millis(),projectChild,[](Vector2){return false;}));
        assert(count==18&&point.x==50&&point.y==50);
        assert(!find_card_graphic_hit(point,100,200,3,count,millis()-50,projectChild,[](Vector2){return true;}));
        assert(!find_card_graphic_hit(point,100,200,65,count,millis(),projectChild,[](Vector2){return true;}));
    }
    const auto project=[](Vector2 f,Vector2 &p){p={100*f.x,100*f.y};return true;};
    assert(find_button_hit(point,100,100,true,samples,project,[](Vector2 p){return p.x==25&&p.y==50;}));
    assert(point.x==25&&point.y==50&&samples==2);
    point={50,50};samples=0;
    assert(!find_button_hit(point,100,100,true,samples,project,[](Vector2){return false;}));
    assert(samples==9&&point.x==50&&point.y==50); // A full modal never becomes clickable.
    samples=0;
    assert(!find_button_hit(point,100,100,false,samples,project,[](Vector2 p){return p.x==25;}));
    assert(samples==1); // Semantic drag targets retain their prescribed starting point.
    samples=0;
    assert(!find_button_hit(point,100,100,true,samples,[](Vector2,Vector2 &p){p={-1,200};return true;},[](Vector2){return false;}));
    assert(samples==1); // Offscreen alternatives are rejected before raycasting.
    for(const float y:{10.f,90.f}) {
        auto strip=[y](Vector2 p){return p.x==50&&std::abs(y-p.y)<.1f;};
        samples=0;point={50,50};
        assert(!find_button_hit(point,100,100,true,samples,project,strip));
        samples=0;
        for(const char *role:{"battle_ego_slot","battle_smart_skill"}) {
            samples=0;point={50,50};
            assert(find_button_hit(point,100,100,true,samples,project,strip,stacked_skill_card(role)));
            assert(strip(point)&&samples<=3);
        }
        assert(!stacked_skill_card("battle_defense_skill"));
        assert(!stacked_skill_card("battle_defense_target"));
    }
    samples=0;point={50,50};
    assert(!find_button_hit(point,100,100,true,samples,project,[](Vector2){return false;},true));
    assert(samples==15&&point.x==50&&point.y==50);
    samples=0;
    assert(!find_button_hit(point,100,100,false,samples,project,[](Vector2 p){return p.y<15;},true));
    assert(samples==1);
    std::puts("Button hit testing: partial occlusion, full obstruction, fixed targets and bounds passed");
}

void world_canvas_position_tests() {
    using namespace limbus_automation;
    const auto saved=api;
    static FakeMethod calls[9]{};
    static int transform=0,canvas=0,rect_type=0,vec_type=0,point_type=0,int_type=0,canvas_type=0,camera=0;
    static Rect rect{-50,-25,100,50};static Vector3 world{100,200,3};static Vector2 screen{400,300};
    static int32_t mode=2;static bool assigned=false,has_main=true;static int main_calls=0;
    const Method prior[]={get_transform,transform_position,get_canvas,canvas_camera,canvas_mode,camera_main,rect_value,transform_point,world_to_screen};
    const bool prior_overlay_known=overlay_mode_known,prior_world_known=world_mode_known;
    const int prior_overlay=overlay_mode,prior_world=world_mode;
    get_transform=&calls[0];transform_position=&calls[1];get_canvas=&calls[2];canvas_camera=&calls[3];
    canvas_mode=&calls[4];camera_main=&calls[5];rect_value=&calls[6];transform_point=&calls[7];world_to_screen=&calls[8];
    overlay_mode_known=world_mode_known=true;overlay_mode=0;world_mode=2;
    api.classes["UnityEngine.RectTransform"]=&rect_type;api.classes["UnityEngine.Canvas"]=&canvas_type;
    api.is_value_type=[](void *){return false;};api.flags=[](Method,uint32_t *)->uint32_t{return 0;};
    api.class_type=[](void *p)->const void *{return p;};api.type_object=[](const void *p)->void *{return const_cast<void *>(p);};
    api.assignable=[](void *a,void *b){return a==b;};
    api.object_class=[](void *p)->void *{
        if(p==&world)return &vec_type;if(p==&screen)return &point_type;if(p==&mode)return &int_type;return &rect_type;
    };
    api.value_size=[](void *p,uint32_t *)->int32_t{
        if(p==&vec_type)return sizeof(Vector3);if(p==&point_type)return sizeof(Vector2);if(p==&int_type)return sizeof(int32_t);return sizeof(Rect);
    };
    api.unbox=[](void *p){return p;};
    api.invoke=[](Method m,void *,void **args,void **error)->void *{
        *error=nullptr;
        if(m==&calls[0])return &transform;if(m==&calls[1]||m==&calls[7])return &world;
        if(m==&calls[2])return &canvas;if(m==&calls[3])return assigned?&camera:nullptr;
        if(m==&calls[4])return &mode;if(m==&calls[5]){++main_calls;return has_main?&camera:nullptr;}
        if(m==&calls[6])return &rect;
        if(m==&calls[8]){assert(args[0]==&camera);return &screen;}
        assert(false);return nullptr;
    };
    Vector2 point{};bool centered=false;
    assert(position(&transform,point,centered)&&centered&&point.x==400&&point.y==300&&main_calls==1);
    mode=0;assert(position(&transform,point,centered)&&point.x==100&&main_calls==1);
    mode=1;assert(!position(&transform,point,centered)&&main_calls==1);
    mode=2;assigned=true;assert(position(&transform,point,centered)&&main_calls==1);
    assigned=false;has_main=false;assert(!position(&transform,point,centered)&&main_calls==2);
    get_transform=prior[0];transform_position=prior[1];get_canvas=prior[2];canvas_camera=prior[3];canvas_mode=prior[4];
    camera_main=prior[5];rect_value=prior[6];transform_point=prior[7];world_to_screen=prior[8];
    overlay_mode_known=prior_overlay_known;world_mode_known=prior_world_known;overlay_mode=prior_overlay;world_mode=prior_world;api=saved;
    std::puts("World-space target projection: main camera fallback, explicit camera, overlay and unknown camera passed");
}

static void network_slot_binding_tests() {
    using namespace limbus_automation;
    const auto saved=api;
    static int network=0, retryField=0, slotClass=0, unityButtonClass=0, otherClass=0;
    static int slot=0, unityButton=0, other=0;
    static void *value=nullptr;
    static bool isStatic=false;
    api.classes["UISlot"]=&slotClass;
    api.classes["UnityEngine.UI.Button"]=&unityButtonClass;
    api.object_class=[](void *o)->void * {
        return o==&slot?&slotClass:o==&unityButton?&unityButtonClass:o==&other?&otherClass:&network;
    };
    api.field=[](void *c,const char *name)->const void * {
        return c==&network&&std::strcmp(name,"btn_retry")==0?&retryField:nullptr;
    };
    api.field_flags=[](const void *)->uint32_t {return isStatic?0x10u:0u;};
    api.field_object=[](const void *field,void *owner)->void * {
        assert(field==&retryField&&owner==&network);return value;
    };
    api.assignable=[](void *expected,void *actual){return expected==actual;};
    value=&slot;assert(network_button_field(&network,"btn_retry")==&slot);
    assert(!network_button_field(&network,"btn_update"));
    value=&unityButton;assert(network_button_field(&network,"btn_retry")==&unityButton);
    value=&other;assert(!network_button_field(&network,"btn_retry"));
    value=nullptr;assert(!network_button_field(&network,"btn_retry"));
    value=&slot;isStatic=true;assert(!network_button_field(&network,"btn_retry"));
    api=saved;
    std::puts("Network retry binding: exact UISlot and Unity Button accepted; other fields rejected");
}

int main() {
    network_slot_binding_tests();
    using namespace limbus_automation;
    static_assert(sizeof(void *) == 8, "Run the ARM64/64-bit handle regression on a 64-bit target");
    api.gc = {retain, retain, target, release};
    api.method_class=[](Method)->void *{return &class_a;};
    api.is_value_type=[](void *){return false;};
    int array = 1;
    {
        Root controls(&array);
        assert(controls.valid());
        {
            Root labels(&array);
            assert(labels.valid() && roots.size() == 2);
        }
        assert(roots.size() == 1);
    }
    assert(roots.empty() && releases == 2);
    {
        Root absent(nullptr);
        assert(!absent.valid());
    }
    assert(roots.empty() && releases == 2);
    valid_target = false;
    {
        Root rejected(&array);
        assert(!rejected.valid());
    }
    assert(roots.empty() && releases == 3);
    lookup_cache_tests();
    batch_discovery_tests();
    auto number=[](const std::u16string &text,int expected,int total=-1) {
        int32_t value=-1;
        const bool ok=formation_number_text(reinterpret_cast<const uint16_t *>(text.data()),text.size(),value,total);
        assert(ok==(expected>=0));if(ok)assert(value==expected);
    };
    number(u"0",0);number(u"11",11);number(u" 0 / ",0,11);number(u"7 / 11",7,11);
    number(u"7 / 12",-1,11);number(u"13",-1);number(u"1.0",-1);number(u"",-1);
    number(u"参战 7",-1);number(u"<color=red>0</color>",-1);number(u"//",-1,11);
    number(u"1/2/3",-1,3);number(u"1 /",-1);number(u"007",-1);
    std::puts("Formation label numbers passed: zero, totals, separators and invalid text");
    std::puts("Observer handle lifecycle passed: high bits, nested arrays, null and invalid retain");
    {
        CaptureWalkBudget budget;
        // A 55 ms scene never completed with the former fixed 20 ms restart.
        int completed=0;
        for(int retry=0;retry<3;++retry) {
            const bool timeout=55>budget.allowance();
            budget.completed(timeout?budget.allowance()+1:55,timeout);
            if(!timeout)++completed;
        }
        assert(completed==1&&budget.allowance()>=55&&budget.allowance()<=80);
        for(int i=0;i<100;++i)budget.completed(500,true);
        assert(budget.allowance()==80); // A hung scene cannot grow the render budget indefinitely.
        budget.completed(5,false);
        assert(budget.allowance()==20); // A fast scene immediately recovers its small budget.
        std::puts("Control capture: slow scenes complete after bounded retries; fast scenes reset");
    }
    input_frame_tests();
    shop_price_tests();
    mirror_difficulty_tests();
    mirror_theme_difficulty_tests();
    button_hit_tests();
    world_canvas_position_tests();
    {
        const std::string vignette="[\"[Transform]CameraManager\",\"[Camera]Blur Canvas\",\"[Script]VNT\"]";
        const std::string fade="[\"[Script]BattleUIRoot\",\"[Script]BattleSkillViewUIController\",\"[Canvas]Canvas\",\"[Script]SkillViewCanvas\",\"Fade\"]";
        assert(ego_render_layer_path(vignette)&&ego_render_layer_path(fade));
        assert(!ego_render_layer_path("[\"NetworkPopup\",\"Fade\"]"));
        assert(!ego_render_layer_path(vignette.substr(0,vignette.size()-1)+",\"Confirm\"]"));
        assert(!ego_render_layer_path("[\"Modal\",\"[Transform]CameraManager\",\"[Camera]Blur Canvas\",\"[Script]VNT\"]"));
        assert(!passive_ego_render_hit(nullptr,"[]"));
        assert(ego_render_handler_allowed("BattleBackGroundInteractor",0,"IPointerClickHandler"));
        assert(!ego_render_handler_allowed("BattleBackGroundInteractor",1,"IPointerClickHandler"));
        assert(!ego_render_handler_allowed("BattleBackGroundInteractor",0,"IPointerDownHandler"));
        assert(!ego_render_handler_allowed("UnityEngine.UI.Button",0,"IPointerClickHandler"));
        assert(!ego_render_handler_allowed("UnityEngine.EventSystems.EventTrigger",0,"IPointerClickHandler"));
        std::puts("E.G.O hold: exact cinematic layers only; dialog, child button and unknown surfaces excluded");
    }
}
