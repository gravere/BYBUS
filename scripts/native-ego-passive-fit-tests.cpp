#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <string>
#include "LimbusEgoPassiveHeading.h"
#include "LimbusTextProvenance.h"

struct TmpComponentState {
    limbus_text_provenance::LayoutOverride<float> passive_heading_right;
    uint64_t passive_heading_text_key = 0;
};
struct Rect { float width, height; };
struct Box { bool ego = true; };
struct Count { bool active = false; };
struct Heading { Count *count = nullptr; };
struct Text {
    TmpComponentState state;
    std::u16string value = u"這是一條保留原文的混合DEYIYUWEI長被動名稱";
    float margin[4]{30,0,100,0};
    float base=33, glyphs=910;
    Rect rect{735.2f,52.7f};
    bool custom=true, measuring=false, automatic=true, exists=true, write_ok=true;
    int wrap=0,overflow=0;
};
int marker[10], writes=0;
float measured[2];
bool g_inside_tmp_parse=false,g_fitting_fixed_label=false;
const void *g_tmp_measuring_field=marker,*g_tmp_get_font_info=marker+1,*g_tmp_get_text_info=marker+2,
        *g_tmp_base_size_field=marker+3,*g_fixed_label_preferred_info=marker+4,
        *g_tmp_get_overflow_mode_info=marker+5,*g_tmp_get_auto_sizing_info=marker+6,
        *g_tmp_get_rect_transform_info=marker+7,*g_game_object_get_active_info=marker+8,
        *g_component_get_game_object_info=marker+9,*g_ego_passive_skill_count_rect=&writes;
void *g_tmp_font_asset=marker;
bool is_ego_passive_heading_box(void *box){return static_cast<Box*>(box)->ego;}
void field(void *owner,const void *f,void *out){
    if(f==g_tmp_measuring_field)*static_cast<bool*>(out)=static_cast<Text*>(owner)->measuring;
    if(f==g_tmp_base_size_field)*static_cast<float*>(out)=static_cast<Text*>(owner)->base;
    if(f==g_ego_passive_skill_count_rect)*static_cast<Count**>(out)=static_cast<Heading*>(owner)->count;
}
auto g_field_get_value=+field;
void *font(void *o,const void *){return static_cast<Text*>(o)->custom?g_tmp_font_asset:nullptr;}
auto g_tmp_get_font=+font;
bool find_tmp_component_state(void *o,TmpComponentState *s){
    auto &text=*static_cast<Text*>(o);
    if (!text.exists) return false;
    *s=text.state; return true;
}
void save_tmp_layout_state(void *o,const TmpComponentState &s){static_cast<Text*>(o)->state=s;}
bool read_text_margin(void *o,float (&margin)[4]){std::copy_n(static_cast<Text*>(o)->margin,4,margin);return true;}
bool write_text_margin(void *o,float (&margin)[4]){
    auto &text=*static_cast<Text*>(o);
    if(!text.write_ok)return false;
    std::copy_n(margin,4,text.margin); ++writes;return true;
}
void *invoke_object_getter(const void *prop,void *o){
    return prop==g_tmp_get_text_info?static_cast<void*>(&static_cast<Text*>(o)->value):o;
}
bool invoke_bool_getter(const void *prop,void *o,bool *v){
    *v=prop==g_game_object_get_active_info?static_cast<Count*>(o)->active:static_cast<Text*>(o)->automatic; return true;
}
bool invoke_int_getter(const void *,void *o,int32_t *v){*v=static_cast<Text*>(o)->overflow;return true;}
bool read_tmp_wrapping(void *o,int32_t *v){*v=static_cast<Text*>(o)->wrap;return true;}
int len(void *o){return static_cast<int>(static_cast<std::u16string*>(o)->size());}
const char16_t *chars(void *o){return static_cast<std::u16string*>(o)->data();}
auto g_string_length=+len;
auto g_string_chars=+chars;
void *measure(const void *,void *o,void **args,void **){
    assert(g_fitting_fixed_label&&args[0]==&static_cast<Text*>(o)->value);
    auto &text=*static_cast<Text*>(o);
    measured[0]=text.glyphs+text.margin[0]+text.margin[2];
    return measured;
}
auto g_runtime_invoke=+measure;
void *unbox(void *o){return o;}
auto g_object_unbox=+unbox;
Rect read_component_rect(void *o,const void *){return static_cast<Text*>(o)->rect;}
bool font_observation_requested(){return false;}
constexpr auto kEgoPassiveHeadingLog="ego-passive-heading.log";
void append_native_metadata(const char *,const char *){assert(false);}

#include "runtime-ego-passive-fit.inc"

int main(){
    using limbus_ego_passive_heading::fitted_right;
    assert(fitted_right(735.2f,52.7f,33,30,100,100,1040)==30);
    assert(fitted_right(735.2f,52.7f,33,30,30,100,970)==30);
    assert(fitted_right(209.2f,52.7f,33,30,100,100,206)==100);
    assert(fitted_right(735.2f,125,33,30,100,100,1040)==100);
    assert(fitted_right(735.2f,52.7f,33,30,100,100,NAN)==100);
    Box box; Count count; Heading head{&count}; Text t;
    fit_ego_passive_heading(&box,&head,&t);
    assert(t.margin[2]==30&&t.state.passive_heading_right.active&&writes==1);
    restore_ego_passive_before_layout(&box,&t);
    fit_ego_passive_heading(&box,&head,&t);
    assert(t.margin[2]==30&&writes==1);
    t.value=u"沉默";
    restore_ego_passive_before_layout(&box,&t);
    assert(t.margin[2]==100&&writes==2&&!t.state.passive_heading_right.active);
    t.glyphs=75; t.rect.width=209.2f;
    fit_ego_passive_heading(&box,&head,&t);
    assert(t.margin[2]==100&&writes==2);
    t.value=u"這是一條保留原文的長被動名稱"; t.glyphs=910; t.rect.width=735.2f;
    count.active=true; fit_ego_passive_heading(&box,&head,&t); assert(writes==2);
    count.active=false; t.measuring=true; fit_ego_passive_heading(&box,&head,&t); assert(writes==2);
    t.measuring=false; g_inside_tmp_parse=true; fit_ego_passive_heading(&box,&head,&t); assert(writes==2);
    g_inside_tmp_parse=false; t.write_ok=false; fit_ego_passive_heading(&box,&head,&t); assert(!t.state.passive_heading_right.active);
    t.write_ok=true; fit_ego_passive_heading(&box,&head,&t); assert(t.margin[2]==30&&writes==3);
    box.ego=false; t.margin[2]=91; // The game took ownership; don't replace its new value.
    restore_ego_passive_before_layout(&box,&t);
    assert(t.margin[2]==91&&writes==3&&!t.state.passive_heading_right.active);
    fit_ego_passive_heading(&box,&head,&t); assert(writes==3);
    box.ego=true; t.value=u"<b>不改有标记的文字</b>"; fit_ego_passive_heading(&box,&head,&t); assert(writes==3);
    std::puts("Exact E.G.O. passive margin fit: measured bounds, shared controls, idempotence and short-to-long reuse passed");
}
