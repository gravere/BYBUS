#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusModFonts.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTextProvenance.h"
#include <atomic>
#include <cassert>
#include <codecvt>
#include <cstdio>
#include <locale>
#include <map>
#include <vector>
#include <memory>
#include <unordered_map>
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusManagedState.h"
using tmp_parse_input_fn = void (*)(void *, const void *);
struct TmpComponentState {
    limbus_text_provenance::LayoutOverride<int32_t> wrapping;
    limbus_text_provenance::LayoutOverride<int32_t> overflow;
    limbus_text_provenance::LayoutOverride<float> spacing;
    limbus_text_provenance::LayoutOverride<float> line_adjustment;
    limbus_text_provenance::LayoutOverride<float> label_size;
    limbus_text_provenance::LayoutOverride<float> right_margin;
    limbus_text_provenance::LayoutOverride<int32_t> row_alignment;
    limbus_text_provenance::LayoutOverride<float> row_left, row_top, row_bottom;
};
struct UiComponentState { limbus_text_provenance::LayoutOverride<int32_t> horizontal, vertical; };
struct ComponentRect { float width = 300, height = 40; };
enum { Wrap=1, Overflow, Minimum, Maximum, Size, AutoSize, Spacing, Horizontal, Base, FitterEnabled, FitX, FitY, Vertical };
struct Control {
    ComponentRect rect;
    std::map<int,float> values{{Size,30},{Minimum,5},{Maximum,300},{AutoSize,1},{Wrap,0},{Overflow,0},{Spacing,0},{Horizontal,1},{Base,30},{Vertical,256}};
    std::vector<int> writes;
    TmpComponentState tmp;
    UiComponentState ui;
    bool announcer=false,choice=false,ruby=false,fitted=false;
    bool clickable=false,reflection_error=false;
    bool fitter=false,measure_error=false,reenter=false,measuring=false,measure_caption=false,translated_font=true;
    Control *skill_owner=nullptr,*material_owner=nullptr,*exp_owner=nullptr,*label=nullptr,*counter=nullptr,*tutorial_owner=nullptr,*card_owner=nullptr;
    Control *battle_tutorial_owner=nullptr,*announcer_name_owner=nullptr,*mirror_finished_owner=nullptr,*mirror_reward_owner=nullptr;
    Control *frame=nullptr,*body=nullptr;
    float point[3]={};
    float bounds[6]={300,0,0,50,20,0},local_rect[4]={0,-20,400,40};
    float margins[4]={0,0,0,0},preferred[2]={0,0},glyph_em=2;
    int measurements=0;
    Control *parent=nullptr;
    std::string name;
};
std::wstring_convert<std::codecvt_utf8_utf16<char16_t>, char16_t> codec;
int32_t length(void *s) { return static_cast<std::u16string *>(s)->size(); }
const uint16_t *chars(void *s) { return reinterpret_cast<const uint16_t *>(static_cast<std::u16string *>(s)->data()); }
auto g_string_length=length; auto g_string_chars=chars;
bool utf16_to_utf8(const uint16_t *s,int32_t n,std::string *out) { *out=codec.to_bytes(reinterpret_cast<const char16_t *>(s),reinterpret_cast<const char16_t *>(s)+n);return true; }
int g_tmp_get_rect_transform_info=0,g_tmp_set_word_wrapping_info=Wrap,g_tmp_get_word_wrapping_info=Wrap;
int g_tmp_get_wrapping_mode_info=Wrap,g_tmp_set_wrapping_mode_info=Wrap;
int g_tmp_set_overflow_mode_info=Overflow,g_tmp_get_overflow_mode_info=Overflow;
int g_tmp_get_auto_sizing_info=AutoSize,base_field;
const void *g_tmp_base_size_field=&base_field;
int measuring_field,label_field,counter_field,frame_field,body_field,skill_type,material_type,exp_type,tutorial_type,card_type,battle_tutorial_type,announcer_name_type,mirror_finished_type,mirror_reward_type;
int skill_description_types[8], font_asset, g_tmp_get_font_info=0;
void *g_tmp_font_asset=&font_asset;
void *read_font(void *i,int) {return static_cast<Control *>(i)->translated_font?g_tmp_font_asset:nullptr;}
auto g_tmp_get_font=read_font;
bool g_inside_tmp_parse=false;
bool find_tmp_component_state(void *i, TmpComponentState *out) {*out=static_cast<Control *>(i)->tmp;return true;}
void field_get(void *i,const void *field,void *out) {
    auto c=static_cast<Control *>(i);
    if(field==&measuring_field){*static_cast<bool *>(out)=c->measuring;return;}
    if(field==&label_field){*static_cast<void **>(out)=c->label;return;}
    if(field==&counter_field){*static_cast<void **>(out)=c->counter;return;}
    if(field==&frame_field){*static_cast<void **>(out)=c->frame;return;}
    if(field==&body_field){*static_cast<void **>(out)=c->body;return;}
    assert(field==&base_field);*static_cast<float *>(out)=c->values.at(Base);
}
auto g_field_get_value=field_get;
int g_tmp_get_font_size_info=Size,g_tmp_get_line_spacing_info=Spacing,g_tmp_set_line_spacing_info=Spacing;
int g_fixed_label_size_info=Size,g_fixed_label_preferred_info=101,g_fixed_label_margin_info=102;
int g_content_fitter_horizontal_info=FitX,g_content_fitter_vertical_info=FitY;
int g_rect_transform_get_rect_info=106;
int g_component_get_component_info=103,g_behaviour_get_active_info=FitterEnabled,fitter_type;
const void *g_content_fitter_runtime_type=&fitter_type;
int g_ui_get_rect_transform_info=0,g_ui_get_font_size_info=Size;
int g_ui_get_horizontal_overflow_info=Horizontal,g_ui_set_horizontal_overflow_info=Horizontal;
int g_ui_get_vertical_overflow_info=Overflow;
bool invoke_float_getter(int key,void *i,float *out) {*out=static_cast<Control *>(i)->values.at(key);return true;}
bool invoke_int_getter(int key,void *i,int32_t *out) {*out=static_cast<Control *>(i)->values.at(key);return true;}
bool invoke_int_getter(const void *key,void *i,int32_t *out) {return key && invoke_int_getter(static_cast<int>(reinterpret_cast<uintptr_t>(key)),i,out);}
bool invoke_bool_getter(int key,void *i,bool *out) {auto &v=static_cast<Control *>(i)->values;*out=key==FitterEnabled&&!v.count(key)?true:v.at(key)!=0;return true;}
void invoke_float_setter(int key,void *i,float v) {auto &c=*static_cast<Control *>(i);c.values[key]=v;c.writes.push_back(key);}
void invoke_int_setter(int key,void *i,int32_t v) {invoke_float_setter(key,i,v);}
void invoke_int_setter(const void *key,void *i,int32_t v) {if(key)invoke_int_setter(static_cast<int>(reinterpret_cast<uintptr_t>(key)),i,v);}
void invoke_bool_setter(int key,void *i,bool v) {invoke_float_setter(key,i,v);}
#include "runtime-wrapping-under-test.inc"
bool is_announcer_description(void *i) {return static_cast<Control *>(i)->announcer;}
bool is_choice_text(void *i) {return static_cast<Control *>(i)->choice;}
bool is_ruby_text(void *i) {return static_cast<Control *>(i)->ruby;}
bool has_content_fitted_height(void *i) {return static_cast<Control *>(i)->fitted;}
int g_component_get_transform_info=1,g_transform_get_parent_info=2,g_layout_get_component_info=3,click_type;
const void *g_click_handler_runtime_type=&click_type;
void *invoke_object_getter(int key,void *i) {return key==0||key==1?i:static_cast<Control *>(i)->parent;}
void apply_translated_tmp_style(void *,void *,const TmpComponentState &);
void *invoke_component(int key,void *i,void **args,void **error) {
    if(key==107)return static_cast<Control *>(args[1])->bounds;
    auto c=static_cast<Control *>(i);
    if(c->reflection_error){*error=c;return nullptr;}
    if(key==108||key==109){std::copy(static_cast<float *>(args[0]),static_cast<float *>(args[0])+3,c->point);return c->point;}
    if(key==104){if(args[0]==&mirror_finished_type||args[0]==&mirror_reward_type){assert(args[1]&&!*static_cast<bool *>(args[1]));return args[0]==&mirror_finished_type?c->mirror_finished_owner:c->mirror_reward_owner;}assert(args[1]&&*static_cast<bool *>(args[1]));for(int &desc:skill_description_types)if(args[0]==&desc)return c->skill_owner;return args[0]==&announcer_name_type?c->announcer_name_owner:args[0]==&battle_tutorial_type?c->battle_tutorial_owner:args[0]==&skill_type?c->skill_owner:args[0]==&exp_type?c->exp_owner:args[0]==&tutorial_type?c->tutorial_owner:args[0]==&card_type?c->card_owner:c->material_owner;}
    if(key==105){std::copy(static_cast<float *>(args[0]),static_cast<float *>(args[0])+4,c->margins);return nullptr;}
    if(key==106)return c->local_rect;
    if(key==103){assert(args[0]==g_content_fitter_runtime_type);return c->fitter?i:nullptr;}
    if(key==102)return c->margins;
    if(key==101){
        ++c->measurements;
        if(c->measure_error){*error=c;return nullptr;}
        if(c->reenter)apply_translated_tmp_style(i,args[0],c->tmp);
        c->preferred[0]=c->glyph_em*c->values[Size]+c->margins[0]+c->margins[2]+0.01f;
        if(c->measure_caption) {
            const auto &text=*static_cast<std::u16string *>(args[0]);
            float line=0,width=0,scale=1;int lines=1;
            for(size_t i=0;i<text.size();++i) {
                if(text[i]=='<') {auto end=text.find(u'>',i);assert(end!=text.npos);
                    auto tag=text.substr(i,end-i+1);if(tag==u"<size=80%>")scale=.8f;else if(tag==u"</size>")scale=1;
                    i=end;continue;}
                if(text[i]=='\n'){width=std::max(width,line);line=0;++lines;continue;}
                line+=(text[i]<128?.5f:1.f)*scale*c->values[Size];
            }
            c->preferred[0]=std::max(width,line)+std::max(0.f,c->margins[0])+std::max(0.f,c->margins[2]);
            c->preferred[1]=lines*c->values[Size]*1.1f+std::max(0.f,c->margins[1])+std::max(0.f,c->margins[3]);
        }
        return c->preferred;
    }
    assert(key==3 && args[0]==g_click_handler_runtime_type);
    return c->clickable?i:nullptr;
}
void *invoke_component(const void *key,void *i,void **args,void **error) {return invoke_component(static_cast<int>(reinterpret_cast<uintptr_t>(key)),i,args,error);}
struct RuntimeInvoke {explicit operator bool() const {return true;} void *operator()(int k,void *i,void **a,void **e){return invoke_component(k,i,a,e);} void *operator()(const void *k,void *i,void **a,void **e){return invoke_component(k,i,a,e);}} g_runtime_invoke;
void *unbox(void *p){return p;}
auto g_object_unbox=unbox;
#include "runtime-interactive-owner-under-test.inc"
ComponentRect read_component_rect(void *i,int) {return static_cast<Control *>(i)->rect;}
std::string read_unity_object_name(void *i) {return static_cast<Control *>(i)->name;}
size_t count_visible_codepoints(const std::string &s) {return limbus_rich_text::visible_codepoints(s);}
void save_tmp_layout_state(void *i,const TmpComponentState &s) {static_cast<Control *>(i)->tmp=s;}
void save_ui_layout_state(void *i,const UiComponentState &s) {static_cast<Control *>(i)->ui=s;}
std::atomic<uint64_t> g_layout_decisions{0};
#define LT_LOGI(...) ((void)0)
bool font_observation_requested() {return false;}
void append_native_metadata(const char *, const char *) {}
#include "runtime-label-restore-under-test.inc"
void *retain(void *p,bool){return p;} void *ref_target(void *p){return p;} void ref_release(void *){}
limbus_managed::GcApi g_gc{retain,retain,ref_target,ref_release};
#include "runtime-text-row-under-test.inc"
#include "runtime-layout-under-test.inc"
#include "runtime-ui-layout-under-test.inc"
std::unordered_map<std::string,std::string> g_package_line_breaks;
int g_font_state_lock;
void pthread_mutex_lock(int *) {}
void pthread_mutex_unlock(int *) {}
bool remember_translated_text(void *,const std::string &) {return true;}
std::vector<std::unique_ptr<std::u16string>> title_strings;
void *new_managed_string(const std::string &text) {
    title_strings.emplace_back(new std::u16string(codec.from_bytes(text)));return title_strings.back().get();
}
#include "runtime-title-layout-under-test.inc"
void apply(Control &c,const std::string &text) {
    auto s=codec.from_bytes(text);auto before=c.values;const auto first_write=c.writes.size();
    apply_translated_tmp_style(&c,&s,c.tmp);
    for(int key:{Size,Minimum,Maximum,AutoSize}) assert(c.values.at(key)==before.at(key));
    for(size_t i=first_write;i<c.writes.size();++i){int key=c.writes[i];assert(key!=Size&&key!=Minimum&&key!=Maximum&&key!=AutoSize);}
}
void legacy(Control &c,const std::string &text) {
    auto s=codec.from_bytes(text);auto before=c.values;
    apply_translated_ui_style(&c,&s,c.ui);
    for(int key:{Size,Minimum,Maximum,AutoSize,Spacing,Overflow}) assert(c.values.at(key)==before.at(key));
}
int main() {
    g_text_owner_info=reinterpret_cast<void *>(104);
    g_text_margin_set_info=reinterpret_cast<void *>(105);
    g_text_relative_bounds_info=reinterpret_cast<void *>(107);
    g_text_vertical_get_info=g_text_vertical_set_info=reinterpret_cast<void *>(Vertical);
    g_tmp_measuring_field=&measuring_field;
    g_skill_label_owner={&skill_type,&label_field,nullptr};
    g_material_label_owner={&material_type,&label_field,&counter_field};
    g_exp_gain_owner={&exp_type,&label_field,nullptr};
    // A full qualifier belongs in the detail heading. Compact portraits keep
    // a readable name. Width-only fitting previously allowed a 25% font.
    g_announcer_name_owners[0]={&announcer_name_type,&label_field,nullptr};
    Control announcer_owner,announcer_name,announcer_dialogue;
    announcer_owner.label=&announcer_name;
    announcer_name.announcer_name_owner=announcer_dialogue.announcer_name_owner=&announcer_owner;
    announcer_name.values[AutoSize]=0;announcer_name.values[Wrap]=1;
    announcer_name.values[Size]=announcer_name.values[Base]=40;
    announcer_name.rect={300,90};announcer_name.measure_caption=true;
    for(const char *text:{"Angela\n<size=90%>（脑叶公司AI）</size>","安吉拉\r\n<size=90%>（图书馆馆长-初期）</size>","安吉拉<BR />（图书馆馆长-初期）"}) {
        auto input=codec.from_bytes(text);
        auto output=static_cast<std::u16string *>(apply_tmp_component_layout_markup(&announcer_name,&input));
        auto inline_text=codec.to_bytes(*output);
        assert(std::count(inline_text.begin(),inline_text.end(),'\n')==1&&inline_text.find('\r')==std::string::npos);
        assert(inline_text.find("<BR")==std::string::npos&&inline_text.find("（")!=std::string::npos);
        assert(inline_text.find("<size=80%>")!=std::string::npos);
        assert(apply_tmp_component_layout_markup(&announcer_dialogue,&input)==&input);
        assert(apply_tmp_component_layout_markup(&announcer_name,output)==output);
        apply_translated_tmp_style(&announcer_name,output,announcer_name.tmp);
        assert(announcer_name.values[Wrap]==0);
        assert(announcer_name.values[Size]>=30&&announcer_name.values[Size]<=40);
        assert(announcer_name.values[Overflow]==0); // preserve the native caption strip's overflow contract
        assert(announcer_name.values[Vertical]==256); // no anchor/alignment rewriting
    }
    auto long_name=codec.from_bytes("安吉拉\n<size=90%>（图书馆馆长-初期）</size>");
    auto detailed=apply_tmp_component_layout_markup(&announcer_name,&long_name);
    announcer_name.rect.width=120;
    apply_translated_tmp_style(&announcer_name,detailed,announcer_name.tmp);
    assert(announcer_name.values[Size]==30); // narrow layouts must not create a miniature caption
    announcer_name.rect.width=300;
    apply_translated_tmp_style(&announcer_name,detailed,announcer_name.tmp);
    assert(announcer_name.values[Size]>30); // rotation/recycling can grow back
    // Actual detail prefab: the serialized title is only 200 x 50, while
    // its frame and the dialogue below leave a much wider two-line region.
    Control portrait,serif;
    announcer_owner.frame=&portrait;announcer_owner.body=&serif;
    g_announcer_detail_frame=&frame_field;g_announcer_detail_body=&body_field;
    g_text_transform_point=reinterpret_cast<void *>(108);g_text_inverse_point=reinterpret_cast<void *>(109);
    float frame_box[]={-300,25,600,400},body_box[]={-300,-400,600,266},title_box[]={-100,-25,200,50};
    std::copy(frame_box,frame_box+4,portrait.local_rect);
    std::copy(body_box,body_box+4,serif.local_rect);
    std::copy(title_box,title_box+4,announcer_name.local_rect);
    announcer_name.rect={200,50};
    apply_translated_tmp_style(&announcer_name,detailed,announcer_name.tmp);
    assert(announcer_name.values[Size]==40);
    assert(announcer_name.rect.width-announcer_name.margins[0]-announcer_name.margins[2]>550);
    assert(announcer_name.rect.height-announcer_name.margins[1]-announcer_name.margins[3]>120);
    std::vector<float> first_margin(announcer_name.margins,announcer_name.margins+4);
    apply_translated_tmp_style(&announcer_name,detailed,announcer_name.tmp);
    assert(std::equal(first_margin.begin(),first_margin.end(),announcer_name.margins));
    restore_text_row_margin(&announcer_name,announcer_name.tmp);
    for(float m:announcer_name.margins)assert(m==0);
    announcer_name.tmp.row_left.active=announcer_name.tmp.right_margin.active=false;
    announcer_name.tmp.row_top.active=announcer_name.tmp.row_bottom.active=false;
    announcer_name.rect={300,90};
    g_announcer_name_owners[1]=g_announcer_name_owners[0];g_announcer_name_owners[0]={};
    auto compact=static_cast<std::u16string *>(apply_tmp_component_layout_markup(&announcer_name,&long_name));
    assert(codec.to_bytes(*compact)=="安吉拉");
    apply_translated_tmp_style(&announcer_name,compact,announcer_name.tmp);
    assert(announcer_name.values[Size]==40);
    auto english=codec.from_bytes("Angela\n<size=90%>（脑叶公司AI）</size>");
    assert(codec.to_bytes(*static_cast<std::u16string *>(apply_tmp_component_layout_markup(&announcer_name,&english)))=="Angela");
    announcer_name.glyph_em=2;
    auto short_name=codec.from_bytes("但丁");apply_translated_tmp_style(&announcer_name,&short_name,announcer_name.tmp);
    assert(announcer_name.values[Size]==40); // pooled names recover their game size
    announcer_name.values[AutoSize]=1;apply(announcer_name,"安吉拉（图书馆馆长-初期）");
    g_tutorial_label_owner={&tutorial_type,&label_field,nullptr};
    g_card_title_owner={&card_type,&label_field,nullptr};
    Control tutorial_owner,tutorial;
    tutorial_owner.label=&tutorial;tutorial.tutorial_owner=&tutorial_owner;tutorial.rect={580,48};
    tutorial.values[Size]=30;tutorial.values[Base]=30;tutorial.values[AutoSize]=0;tutorial.values[Wrap]=0;
    apply(tutorial,"干得漂亮。现在，按下右侧的齿轮，您的罪人将使用其行动槽中装备的技能参战。");
    assert(tutorial.values[Wrap]==1&&tutorial.values[Size]==30);
    // The first-chapter presenter is not a StartTutorial text object. Both
    // its initially one-line Faust box and popup body must keep wrapping.
    g_battle_tutorial_body_owner={&battle_tutorial_type,&label_field,nullptr};
    g_battle_tutorial_popup_owner={&battle_tutorial_type,&counter_field,nullptr};
    Control battle_owner,battle_body,battle_popup,battle_title;
    battle_owner.label=&battle_body;battle_owner.counter=&battle_popup;
    for(auto c:{&battle_body,&battle_popup,&battle_title}) {
        c->battle_tutorial_owner=&battle_owner;c->values[AutoSize]=0;
        c->values[Size]=40;c->values[Base]=40;c->values[Wrap]=1;c->rect={1035,65};
    }
    apply(battle_body,"请再次长按罪人希斯克利夫的头像图标，打开<E.G.O.>选择窗口。");
    apply(battle_popup,"信息将显示为最大等级。");
    assert(battle_body.values[Wrap]==1&&battle_popup.values[Wrap]==1);
    apply(battle_title,"MAX");assert(battle_title.values[Wrap]==0);
    Control card_owner,card;card_owner.label=&card;card.card_owner=&card_owner;card.rect={180,60};
    card.values[Size]=30;card.values[AutoSize]=0;card.values[Wrap]=1;card.glyph_em=7;
    auto long_card=codec.from_bytes("高级定制::\n红派B2F线团之巢");
    apply_translated_tmp_style(&card,&long_card,card.tmp);
    assert(card.values[Size]>25&&card.values[Size]<26&&card.values[Wrap]==1);
    float fit=card.values[Size];apply_translated_tmp_style(&card,&long_card,card.tmp);
    assert(card.values[Size]==fit); // no repeated shrinking
    card.card_owner=nullptr;apply_translated_tmp_style(&card,&long_card,card.tmp);
    assert(card.values[Size]==30); // recycled outside the title role
    Control skill_owner,skill;
    skill_owner.label=&skill;skill.skill_owner=&skill_owner;
    skill.values[Size]=36;skill.values[AutoSize]=0;skill.values[Wrap]=1;skill.values[Overflow]=3;
    for(float width:{0.f,72.f,185.91f,270.f}) {
        skill.rect={width,55};apply(skill,"切割攻击");
        assert(skill.values[Wrap]==1&&skill.values[Overflow]==3&&skill.measurements==0);
    }
    // Another child of the skill UI is not its dynamic name field.
    skill_owner.label=nullptr;skill.rect={70,40};
    auto skill_text=codec.from_bytes("切割攻击");
    apply_translated_tmp_style(&skill,&skill_text,skill.tmp);assert(skill.measurements==0);
    skill_owner.label=&skill;apply_translated_tmp_style(&skill,&skill_text,skill.tmp);
    assert(skill.values[Size]==36 && !skill.tmp.label_size.active);
    for (int slot=0; slot<8; ++slot) {
        // Four original skill presenters, two height-fitted passive cards,
        // then the separately game-owned scroll/fixed passive panels.
        const bool wrap_before_assignment=slot<6;
        g_skill_description_owners[slot]={{&skill_description_types[slot],&label_field,nullptr},wrap_before_assignment};
        Control desc_owner,desc,unrelated;
        desc_owner.label=&desc;desc.skill_owner=unrelated.skill_owner=&desc_owner;
        desc.values[Overflow]=unrelated.values[Overflow]=3;
        desc.values[Wrap]=slot%2==0?0:3;
        desc.rect={420,94};
        const auto before=desc.values;
        const auto long_desc=codec.to_bytes(u"<link=Bleed>\u6d41\u8840</link>\n\u6280\u80fd\u63cf\u8ff0\u8d85\u51fa\u6587\u672c\u6846");
        prepare_skill_description_layout(&unrelated);
        assert(unrelated.writes.empty()); // same owner, different field
        g_inside_tmp_parse=true;
        prepare_skill_description_layout(&desc);
        g_inside_tmp_parse=false;
        desc.measuring=true;
        prepare_skill_description_layout(&desc);
        desc.measuring=false;
        desc.translated_font=false;
        prepare_skill_description_layout(&desc);
        desc.translated_font=true;
        assert(desc.writes.empty());
        prepare_skill_description_layout(&desc);
        if (wrap_before_assignment) {
            assert(desc.writes==std::vector<int>{Wrap});
            assert(desc.values[Wrap]==(slot%2==0?1:2));
            assert(desc.tmp.wrapping.restore(desc.values[Wrap]) && desc.tmp.wrapping.original==before.at(Wrap));
        } else {
            assert(desc.writes.empty() && desc.values==before);
        }
        apply(desc,long_desc);
        prepare_skill_description_layout(&desc);
        const size_t expected_writes=wrap_before_assignment?1:0;
        assert(desc.writes.size()==expected_writes && desc.values[Overflow]==3 && desc.measurements==0);
        desc.values[Overflow]=5;desc.values[Wrap]=0;
        prepare_skill_description_layout(&desc);
        apply(desc,long_desc);
        assert(desc.writes.size()==expected_writes && desc.values[Wrap]==0 && desc.values[Overflow]==5);
        // Removing the typed binding allows the existing generic path again.
        // Proof must be the exact field, not a long text or the parent node type.
        if (slot==7) {
            desc.values[Overflow]=3;
            desc_owner.label=nullptr;
            apply(desc,long_desc);
            assert(desc.values[Overflow]==0);
        }
        g_skill_description_owners[slot]={};
    }
    Control measurement;measurement.rect={66,40};measurement.values[Size]=50;
    measurement.values[AutoSize]=0;measurement.measuring=true;apply(measurement,"经验");
    assert(measurement.measurements==0 && measurement.writes.empty());
    Control row,name,count;row.label=&name;row.counter=&count;name.material_owner=&row;
    count.values[Vertical]=512;
    name.local_rect[2]=400;name.rect={400,40};name.values[AutoSize]=0;name.values[Size]=30;name.glyph_em=10;
    count.bounds[0]=350;count.bounds[3]=50;
    auto material=codec.from_bytes("第八赛季同步与异想解析专用材料");
    apply_translated_tmp_style(&name,&material,name.tmp);
    assert(name.margins[2]==108 && name.values[Size]>29.1f && name.values[Size]<29.3f);
    assert(name.values[Wrap]==0 && count.writes.empty() && name.tmp.right_margin.original==0);
    assert(name.values[Vertical]==512 && name.tmp.row_alignment.original==256);
    auto margin=name.margins[2];apply_translated_tmp_style(&name,&material,name.tmp);
    assert(name.margins[2]==margin); // no cumulative margin or shrink
    count.bounds[0]=650;apply_translated_tmp_style(&name,&material,name.tmp);
    assert(name.margins[2]==0 && name.values[Size]==30); // resized row no longer overlaps
    count.bounds[0]=350;apply_translated_tmp_style(&name,&material,name.tmp);
    name.margins[2]=20;apply_translated_tmp_style(&name,&material,name.tmp);
    assert(name.tmp.right_margin.original==20); // later game margin wins
    name.material_owner=nullptr;apply_translated_tmp_style(&name,&material,name.tmp);
    assert(name.margins[2]==20 && !name.tmp.right_margin.active);
    assert(name.values[Vertical]==256 && !name.tmp.row_alignment.active);
    row.label=nullptr;name.material_owner=&row;apply(name,"另一条文本");
    assert(name.margins[2]==20); // field identity required
    row.label=&name;name.values[AutoSize]=1;name.values[Size]=18;
    apply(name,"第八赛季同步与异想解析专用材料");
    assert(name.margins[2]==108 && name.values[Size]==18 && name.values[Minimum]==5 && name.values[Maximum]==300);
    assert(name.values[Wrap]==1 && name.values[Vertical]==512);
    // Real auto-sized material heading: preserve the prefab size limits and
    // let the existing fitter wrap the long name inside its reserved region.
    name.rect={350,67.66f};name.local_rect[2]=350;name.local_rect[3]=67.66f;
    name.local_rect[1]=-33.83f;count.rect.height=60;count.bounds[4]=30;count.margins[1]=-10.45f;
    name.values[Minimum]=25;name.values[Maximum]=45;name.values[Size]=25;name.values[Base]=45;
    apply(name,"第8赛季同步&异想解析专用碎片（通用）");
    assert(name.values[Wrap]==1 && name.values[Vertical]==512 && name.margins[2]==58);
    assert(name.values[Minimum]==25 && name.values[Maximum]==45 && count.writes.empty());
    assert(std::fabs(name.margins[1]+5.225f)<.01f && std::fabs(name.margins[3]-5.225f)<.01f);
    apply(name,"第8赛季同步&异想解析专用碎片（通用）");
    assert(std::fabs(name.margins[1]+5.225f)<.01f); // no accumulated vertical shift
    auto aligned=name.tmp;restore_text_row_margin(&name,aligned);
    assert(name.values[Vertical]==256 && name.margins[2]==20 && name.margins[1]==0 && name.margins[3]==0);
    name.rect={400,40};name.local_rect[1]=-20;name.local_rect[2]=400;name.local_rect[3]=40;
    count.values[FitterEnabled]=0;apply(name,"第八赛季同步与异想解析专用材料");
    assert(name.margins[2]==20); // hidden count no longer reserves space
    count.values[FitterEnabled]=1;name.measuring=true;apply(name,"第八赛季同步与异想解析专用材料");
    assert(name.margins[2]==20); // measurement does not change bounds
    name.measuring=false;apply(name,"第八赛季同步与异想解析专用材料");
    assert(name.margins[2]==108);
    restore_text_row_margin(&name,name.tmp);assert(name.margins[2]==20);
    name.margins[2]=25;restore_text_row_margin(&name,name.tmp);assert(name.margins[2]==25);
    Control unknown;row.label=&unknown;unknown.material_owner=&row;unknown.reflection_error=true;
    apply(unknown,"不匹配的材料");assert(unknown.margins[2]==0);
    // Real result prefabs (story / battle / alternate mode): EXP has a fixed
    // 66x40 rectangle, 50pt text, no auto-size or horizontal fitter. Its +value
    // is a separate child. Two full-width CJK glyphs at 50pt cannot fit.
    Control exp;exp.rect={66,40};exp.values[Size]=50;exp.values[AutoSize]=0;exp.reenter=true;
    Control gauge,exp_row,gain;gauge.label=&gain;gain.parent=&exp_row;
    exp.exp_owner=&gauge;exp.parent=&exp_row;exp.name="[Tmpro]ExpTitle";
    auto translated=codec.from_bytes("经验");
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]>32.9f && exp.values[Size]<=33.f && exp.values[Wrap]==0);
    assert(exp.tmp.label_size.active && exp.tmp.label_size.original==50 && exp.measurements==1);
    const auto fitted_size=exp.values[Size];
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==fitted_size); // no cumulative shrink / recursive fit
    assert(exp.values[Minimum]==5 && exp.values[Maximum]==300 && exp.values[AutoSize]==0);
    restore_fixed_label_size(&exp,exp.tmp);assert(exp.values[Size]==50);
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    exp.values[Size]=44;restore_fixed_label_size(&exp,exp.tmp);assert(exp.values[Size]==44);
    exp.values[Size]=fitted_size;exp.values[AutoSize]=1;
    restore_fixed_label_size(&exp,exp.tmp);assert(exp.values[Size]==fitted_size);
    exp.values[AutoSize]=0;
    exp.rect.width=120;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==50 && !exp.tmp.label_size.active); // resized container
    exp.rect.width=66;exp.margins[0]=4;exp.margins[2]=2;
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]>29.9f && exp.values[Size]<=30);
    exp.values[Size]=40;exp.margins[0]=exp.margins[2]=0;
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.tmp.label_size.original==40); // newer game write is authoritative
    exp.rect.height=160;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==40 && !exp.tmp.label_size.active); // reuse as paragraph
    exp.rect.height=40;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    exp.choice=true;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==40 && !exp.tmp.label_size.active); // reuse as managed text flow
    exp.choice=false;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    // Mirror EXP title aligns to the visible sibling gain, without moving the
    // gain, resizing its rect, or affecting the generic EXP gauge fit.
    g_mirror_finished_type=&mirror_finished_type;
    Control mirror_finished;
    exp.choice=false;exp.exp_owner=&gauge;exp.parent=&exp_row;exp.mirror_finished_owner=&mirror_finished;
    exp.local_rect[1]=-20;exp.local_rect[2]=66;exp.local_rect[3]=40;
    gain.parent=&exp_row;gain.local_rect[1]=-14;gain.local_rect[3]=40;gain.margins[1]=4;
    gain.values[Vertical]=512;
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Vertical]==512 && std::fabs(exp.margins[1]+4)<.01f &&
            std::fabs(exp.margins[3]-4)<.01f && gain.margins[1]==4);
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(std::fabs(exp.margins[1]+4)<.01f); // no cumulative drift
    gain.values[FitterEnabled]=0;
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Vertical]==256 && exp.margins[1]==0 && exp.margins[3]==0);
    gain.values[FitterEnabled]=1;exp.mirror_finished_owner=nullptr;
    apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Vertical]==256 && exp.margins[1]==0 && exp.margins[3]==0);
    exp.exp_owner=nullptr;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==40 && !exp.tmp.label_size.active); // reused outside the owning gauge
    exp.exp_owner=&gauge;gain.parent=nullptr;apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==40 && exp.margins[2]==0); // same owner, different row: not a caption
    gain.parent=&exp_row;exp.name="unrelated label";apply_translated_tmp_style(&exp,&translated,exp.tmp);
    assert(exp.values[Size]==40); // same dimensions and parent are insufficient
    // The separate exploration reward popup has neither an ExpGaugeUI nor
    // sibling TMPs: the caption is a child of the popup's numeric field.
    g_mirror_reward_exp_owner={&mirror_reward_type,&label_field,nullptr};
    Control reward_popup,reward_label,reward_number,other_popup_number;
    reward_label.name="[Text]UserExpLabel";reward_number.name=other_popup_number.name="[Text]UserExpCount";
    reward_label.mirror_reward_owner=&reward_popup;reward_popup.label=&reward_number;
    reward_label.parent=&reward_number;
    reward_label.values[Vertical]=1024;reward_number.values[Vertical]=4096;
    reward_label.values[Size]=50;reward_number.values[Size]=60;
    reward_label.values[AutoSize]=reward_number.values[AutoSize]=0;
    reward_label.local_rect[1]=reward_number.local_rect[1]=-42.5f;
    reward_label.local_rect[3]=reward_number.local_rect[3]=85;
    reward_label.rect={150,85};reward_number.rect={180,85};
    reward_number.fitter=true;reward_number.values[FitterEnabled]=1;reward_number.values[FitX]=2;
    apply_translated_tmp_style(&reward_label,&translated,reward_label.tmp);
    assert(reward_label.values[Vertical]==4096 && reward_label.values[Size]==50);
    assert(reward_label.margins[1]==0 && reward_label.margins[3]==0);
    assert(reward_number.values[Vertical]==4096 && reward_number.values[Size]==60 && reward_number.writes.empty());
    apply_translated_tmp_style(&reward_label,&translated,reward_label.tmp);
    assert(reward_label.values[Vertical]==4096 && reward_label.margins[1]==0); // idempotent
    reward_label.parent=&other_popup_number; // identical name is not the bound numeric field
    apply_translated_tmp_style(&reward_label,&translated,reward_label.tmp);
    assert(reward_label.values[Vertical]==1024);
    reward_label.parent=&reward_number;reward_label.mirror_reward_owner=nullptr;
    apply_translated_tmp_style(&reward_label,&translated,reward_label.tmp);
    assert(reward_label.values[Vertical]==1024); // lookalike outside the popup
    reward_label.mirror_reward_owner=&reward_popup;reward_number.values[FitterEnabled]=0;
    apply_translated_tmp_style(&reward_label,&translated,reward_label.tmp);
    assert(reward_label.values[Vertical]==1024); // invisible counter
    // Official UnitInformationPersonalitySkillTypeButton uses 36pt fixed text
    // in a 70.29 x 50 slot and intentionally overflows into a much wider tab.
    // No text-length heuristic may shrink skills 1/2/3 relative to defence.
    for(const char *label:{"技能1","技能2","技能3","守备","E.G.O","通行证任务"}) {
        Control tab;tab.rect={70.29f,50};tab.values[Size]=36;tab.values[AutoSize]=0;
        tab.glyph_em=3;apply(tab,label);
        assert(tab.values[Size]==36 && tab.measurements==0 && tab.values[Overflow]==0);
    }
    // Remove an earlier BYBUS size override once the role no longer matches;
    // a later game-written size still takes precedence.
    Control reused;reused.rect={70.29f,50};reused.values[Size]=24;reused.values[AutoSize]=0;
    reused.tmp.label_size.observe(36);reused.tmp.label_size.record(24);
    auto tab_text=codec.from_bytes("技能1");apply_translated_tmp_style(&reused,&tab_text,reused.tmp);
    assert(reused.values[Size]==36 && !reused.tmp.label_size.active);
    reused.values[Size]=32;apply(reused,"技能2");assert(reused.values[Size]==32);
    for(const char *value:{"+20","50/356","EXP","<size=50>经验</size>","第一行\n第二行"}) {
        Control excluded;excluded.rect={66,40};excluded.values[Size]=50;excluded.values[AutoSize]=0;
        apply(excluded,value);assert(excluded.measurements==0);
    }
    for(int mode:{4,5,6}){Control c;c.rect={66,40};c.values[Size]=50;c.values[AutoSize]=0;c.values[Overflow]=mode;
        apply(c,"经验");assert(c.measurements==0);}
    for(int axis:{FitX,FitY}) {
        Control c;c.rect={66,40};c.values[Size]=50;c.values[AutoSize]=0;c.fitter=true;
        c.values[FitterEnabled]=1;c.values[FitX]=c.values[FitY]=0;c.values[axis]=2;
        apply(c,"经验");assert(c.measurements==0);
    }
    for(int failure=0;failure<3;++failure){Control c;c.rect={66,40};c.values[Size]=50;c.values[AutoSize]=0;
        c.reflection_error=failure==0;c.measure_error=failure==1;if(failure==2)c.glyph_em=10;
        apply(c,"经验");}
    // Actual serialized mirror pack-search configuration: no-wrap, auto 20..45,
    // base 40; HorizontalLayoutGroup stretches its text slot to about 133 x 97.
    Control pack_button,pack_row,pack_text;
    pack_button.clickable=true;pack_row.parent=&pack_button;pack_text.parent=&pack_row;
    pack_text.rect={132.761f,97};pack_text.values[Base]=40;pack_text.values[Size]=34.95f;
    pack_text.values[Minimum]=20;pack_text.values[Maximum]=45;
    apply(pack_text,"主题卡包观测");assert(pack_text.values[Wrap]==0);
    legacy(pack_text,"主题卡包观测");assert(pack_text.values[Horizontal]==1);
    // Resizing, repeated parsing and a fitted small size must not open wrapping.
    pack_text.values[Size]=20;pack_text.rect.height=110;
    apply(pack_text,"主题卡包观测");assert(pack_text.values[Wrap]==0);
    for(const auto *text:{"E.G.O","胜率","伤害","刷新","人格详情","通行证任务"}) {
        Control c;c.parent=&pack_button;c.rect.height=97;apply(c,text);assert(c.values[Wrap]==0);
    }
    // A later explicit game layout change, body/fitter, paging, or line break wins.
    pack_text.values[Wrap]=1;apply(pack_text,"游戏改成多行");assert(pack_text.values[Wrap]==1);
    Control fitted_label;fitted_label.parent=&pack_button;fitted_label.fitted=true;fitted_label.rect.height=100;
    apply(fitted_label,"饰品说明");assert(fitted_label.values[Wrap]==1);
    Control broken_label;broken_label.parent=&pack_button;broken_label.rect.height=100;
    apply(broken_label,"第一段\n第二段");assert(broken_label.values[Wrap]==1);
    for(int mode:{4,5,6}) {Control c;c.parent=&pack_button;c.rect.height=100;c.values[Overflow]=mode;
        apply(c,"分段正文");assert(c.values[Wrap]==0&&c.values[Overflow]==mode);}
    Control whitespace;whitespace.values[Wrap]=2;apply(whitespace,"确认");assert(whitespace.values[Wrap]==3);
    assert(whitespace.tmp.wrapping.restore(3)&&whitespace.tmp.wrapping.original==2);
    whitespace.rect.height=180;apply(whitespace,"包含空白的正文。");assert(whitespace.values[Wrap]==2);
    Control whitespace_button;whitespace_button.parent=&pack_button;whitespace_button.rect.height=97;
    whitespace_button.values[Wrap]=3;apply(whitespace_button,"主题卡包观测");assert(whitespace_button.values[Wrap]==3);
    g_tmp_get_wrapping_mode_info=0;g_tmp_set_wrapping_mode_info=0;
    Control classic;classic.rect.height=97;classic.parent=&pack_button;apply(classic,"旧版按钮");assert(classic.values[Wrap]==0);
    g_tmp_get_wrapping_mode_info=Wrap;g_tmp_set_wrapping_mode_info=Wrap;
    Control outside,a,b,c;outside.clickable=true;a.parent=&outside;b.parent=&a;c.parent=&b;
    Control child;child.parent=&c;assert(!has_interactive_text_owner(&child));
    assert(has_interactive_text_owner(&c));c.reflection_error=true;assert(!has_interactive_text_owner(&c));
    // An ordinary short paragraph with identical dimensions remains multi-line.
    Control paragraph;paragraph.rect={132.761f,97};apply(paragraph,"这里是对话正文。");assert(paragraph.values[Wrap]==1);
    // fontSizeMax can be 10x the actual size: a translated label must not grow.
    for(float size:{8.f,18.f,30.f,46.f}) for(bool automatic:{false,true}) {
        Control c;c.values[Size]=size;c.values[Base]=size;c.values[AutoSize]=automatic;c.rect.height=size*1.3f;
        apply(c,"E.G.O");apply(c,"胜率");assert(c.values[Wrap]==0);
        legacy(c,"伤害");assert(c.values[Horizontal]==1);
    }
    for(const auto *label:{"胜率","伤害","取消","继续当前战斗"}) {
        Control c;c.rect={52,40};c.values[Wrap]=1;apply(c,label);assert(c.values[Wrap]==0);
        // Reuse restores only a value still owned by us.
        assert(c.tmp.wrapping.restore(false)&&c.tmp.wrapping.original);
        assert(!c.tmp.wrapping.restore(true));
    }
    for(int mode:{0,1,2,3}) {
        Control c;c.rect={52,40};c.values[Wrap]=1;c.values[Overflow]=mode;
        apply(c,"胜率");assert(c.values[Wrap]==0&&c.values[Overflow]==mode);
    }
    Control fitted_button;fitted_button.values[Size]=9;fitted_button.values[Wrap]=1;
    apply(fitted_button,"胜率");assert(fitted_button.values[Wrap]==0&&fitted_button.values[Size]==9);
    Control body;body.rect.height=180;body.values[Overflow]=1;
    apply(body,"这段正文应该换行显示，字号范围应当交给游戏自己控制。");
    assert(body.values[Wrap]==1&&body.values[Overflow]==0);
    // A later game write is the new baseline; never replay the first snapshot.
    body.values[Size]=16;body.values[Minimum]=4;body.values[Maximum]=70;
    body.values[Overflow]=2;apply(body,"切换页签后新的正文。");
    assert(body.values[Overflow]==2&&!body.tmp.overflow.active);
    body.rect.height=20;apply(body,"确认"); // Masking remains owned by the game.
    assert(body.values[Overflow]==2);
    Control fitted;fitted.fitted=true;apply(fitted,"饰品内容决定高度。");assert(fitted.values[Wrap]==1);
    Control lines;apply(lines,"第一行<br>第二行");assert(lines.values[Wrap]==1);
    Control title,title_owner;title.name="[Text]GroupName";title.values[Spacing]=4;title.card_owner=&title_owner;title_owner.label=&title;
    apply(title,"第一行\n第二行");assert(title.values[Spacing]==4);
    // Selection/layout updates can change the card's spacing independently of
    // its text. Translating a render pass must not reset that game-owned value,
    // dirty the ContentSizeFitter again, or move the level anchored above it.
    // Exercise both title fields, zero-height fitted cards, recycled cards,
    // and measurement followed by render (the latter was missed by #145).
    g_card_upper_title_owner={&card_type,&counter_field,nullptr};
    Control upper;upper.card_owner=&title_owner;title_owner.counter=&upper;
    for(auto *c:{&title,&upper}) {
        c->fitted=true;c->fitter=true;c->values[FitX]=0;c->values[FitY]=2;
        c->values[AutoSize]=1;c->values[Minimum]=1;c->values[Maximum]=35;
        c->values[Size]=35;c->values[Base]=35;
        for(int round=0;round<100;++round) {
            for(float spacing:{-40.f,-12.f,0.f,4.f}) {
                c->values[Spacing]=spacing;
                c->rect={240,round%2?0.f:75.f};c->writes.clear();
                const auto before=c->values;
                c->measuring=true;apply(*c,"高塔代行者\n绽放E.G.O::\n代行");
                c->measuring=false;apply(*c,"高塔代行者\n绽放E.G.O::\n代行");
                apply(*c,"高塔代行者\n绽放E.G.O::\n代行");
                assert(c->values==before && c->writes.empty() && c->measurements==0);
            }
        }
        // Recycling for a short identity keeps the game's new line spacing.
        c->values[Spacing]=-5;apply(*c,"LCB\n罪人");assert(c->values[Spacing]==-5);
    }
    // Actual b509 phone: despite the authored newline, the fitted portrait
    // picker soft-wrapped the second row inside its rank. Allow auto-size to
    // fit that row whole, even when the presenter passes the row separately.
    const auto split_title = codec.from_bytes("瓦吉特 先锋三队 队长");
    auto prepared_title = split_title;
    auto latin_title = codec.from_bytes("LCA");
    for (auto *c : {&title, &upper}) {
        c->rect = {240, 0}; // a game ContentSizeFitter has not measured yet
        c->values[AutoSize] = 1;
        c->values[Overflow] = 0;
        for (int original : {1, 2}) {
            c->tmp.wrapping = {};
            c->values[Wrap] = original; c->writes.clear();
            c->measuring = true;
            prepare_card_title_soft_wrap(c, &prepared_title);
            c->measuring = false;
            g_inside_tmp_parse = true;
            prepare_card_title_soft_wrap(c, &prepared_title);
            g_inside_tmp_parse = false;
            assert(c->writes.empty());
            prepare_card_title_soft_wrap(c, &prepared_title);
            assert(c->values[Wrap] == (original == 1 ? 0 : 3));
            assert(c->writes == std::vector<int>{Wrap});
            prepare_card_title_soft_wrap(c, &prepared_title);
            c->rect.height = 75;
            apply_translated_tmp_style(c, &prepared_title, c->tmp);
            assert(c->writes == std::vector<int>{Wrap}); // no render feedback
            assert(prepared_title == split_title);
            prepare_card_title_soft_wrap(c, &latin_title);
            assert(c->values[Wrap] == original);
            assert((c->writes == std::vector<int>{Wrap, Wrap}));
            c->rect.height = 0;
        }
        c->fitted = false; // no vertical fitter on this fixed rectangle
        c->values[Wrap] = 1; c->values[AutoSize] = 0; c->writes.clear();
        prepare_card_title_soft_wrap(c, &prepared_title);
        c->values[AutoSize] = 1; c->values[Overflow] = 5;
        prepare_card_title_soft_wrap(c, &prepared_title);
        assert(c->writes.empty()); // fixed-size or managed-flow titles are untouched
        c->values[Overflow] = 0;
        c->values[Wrap] = 0;
    }
    Control unrelated_card;
    unrelated_card.card_owner = &title_owner;
    unrelated_card.values[Wrap] = 1;
    prepare_card_title_soft_wrap(&unrelated_card, &prepared_title);
    assert(unrelated_card.writes.empty());
    title.values[Spacing]=4;title.values[Size]=30;title.values[Base]=30;
    for(const auto *name:{"黎明事务所\n收尾人","高级定制::\n黑派\n品牌经理","<line-height=110%>保留\n原排版", "<LINE-HEIGHT=110%>保留\n原排版"}) {
        auto value=codec.from_bytes(name);
        auto *output=static_cast<std::u16string *>(apply_tmp_component_layout_markup(&title,&value));
        assert(*output==value);assert(title.values[Size]==30);
    }
    g_package_line_breaks["黎明事务所 收尾人"]="黎明事务所\n收尾人";
    auto collapsed=codec.from_bytes("黎明事务所 收尾人");
    auto *restored=static_cast<std::u16string *>(apply_tmp_component_layout_markup(&title,&collapsed));
    assert(codec.to_bytes(*restored)=="黎明事务所\n收尾人");
    // b506 Personalities.title #11114. The former 8.4-em heuristic
    // inserted a third line inside the authored organization/rank line.
    const std::string authored = "LCA\n瓦吉特 先锋三队 队长";
    const std::string flattened = "LCA 瓦吉特 先锋三队 队长";
    g_package_line_breaks[flattened] = authored;
    for (auto *c : {&title, &upper}) {
        for (float width : {160.f, 240.f, 350.f}) {
            c->rect.width = width;
            auto original = codec.from_bytes(authored);
            assert(apply_tmp_component_layout_markup(c, &original) == &original);
            auto flat = codec.from_bytes(flattened);
            auto *once = static_cast<std::u16string *>(apply_tmp_component_layout_markup(c, &flat));
            assert(codec.to_bytes(*once) == authored);
            assert(apply_tmp_component_layout_markup(c, once) == once);
            // A pre-split field must not invent or migrate separators.
            auto lower = codec.from_bytes("瓦吉特 先锋三队 队长");
            assert(apply_tmp_component_layout_markup(c, &lower) == &lower);
        }
        for (const auto *other : {"夜锥组\n队长", "流浪乐队\n老大", "脑叶公司\nE.G.O::\n泪锋之剑"}) {
            auto value = codec.from_bytes(other);
            assert(apply_tmp_component_layout_markup(c, &value) == &value);
        }
    }
    // The same compact card in the lineup and selector. A package break
    // before the name must not erase the group/equipment boundary.
    const std::string card_name = "脑叶公司E.G.O::\n庄严哀悼";
    g_package_line_breaks["脑叶公司E.G.O::庄严哀悼"] = card_name;
    for (auto *c : {&title, &upper}) {
        c->fitted = c->fitter = c->measure_caption = true;
        c->values[FitterEnabled] = c->values[FitY] = 1;
        c->values[FitX] = c->values[AutoSize] = 0;
        c->values[Size] = 30; c->values[Base]=30; c->values[Overflow]=0;
        c->rect={212,0}; c->values[Wrap]=1;
        c->tmp.label_size={}; c->tmp.wrapping={}; c->writes.clear();
        auto check=[&](const std::string &input,const std::string &expected) {
            auto value=codec.from_bytes(input);
            auto *out=static_cast<std::u16string *>(apply_tmp_component_layout_markup(c,&value));
            assert(codec.to_bytes(*out)==expected);
            assert(apply_tmp_component_layout_markup(c,out)==out);
            prepare_card_title_soft_wrap(c,out);
            assert(c->values[Size]==30);
            c->writes.clear();
            apply_translated_tmp_style(c,out,c->tmp);
            assert(c->writes.empty());
        };
        for (auto &name:{"庄严哀悼","以爱与憎之名","余香·孤独","目灯"}) {
            std::string expected=std::string("脑叶公司\nE.G.O::\n")+name;
            check(std::string("脑叶公司E.G.O::\n")+name,expected);
            check(expected,expected);
        }
        check("脑叶公司E.G.O::庄严哀悼","脑叶公司\nE.G.O::\n庄严哀悼");
        check("脑叶公司E.G.O::","脑叶公司\nE.G.O::");
        check("し协会\n东部3科","し协会\n东部3科");
        check("食指 代行者\n绽放E.G.O::\n代行","食指 代行者\n绽放E.G.O::\n代行");
        check("绽放E.G.O::\n山茶花","绽放E.G.O::\n山茶花");
        check("N公司E.G.O::\n凶弹","N公司E.G.O::\n凶弹");
        // First assignment sees the outgoing font and width. Only decide
        // after the new language font and its content size have taken effect.
        auto entering=codec.from_bytes(flattened);
        c->rect.width=360;
        bool pending=false;
        auto *normalized=static_cast<std::u16string *>(apply_tmp_component_layout_markup(c,&entering,&pending));
        assert(pending && codec.to_bytes(*normalized)==authored);
        c->rect.width=212;
        auto *rendered=static_cast<std::u16string *>(apply_tmp_component_layout_markup(c,normalized));
        assert(codec.to_bytes(*rendered)=="LCA\n瓦吉特\n先锋三队 队长");
        c->values[AutoSize]=1;
        assert(*static_cast<std::u16string *>(apply_tmp_component_layout_markup(c,&entering))==*rendered);
        c->values[AutoSize]=0;
        check(authored,"LCA\n瓦吉特\n先锋三队 队长");
        check(flattened,"LCA\n瓦吉特\n先锋三队 队长");
        check("瓦吉特 先锋三队 队长","瓦吉特\n先锋三队 队长");
        check("短名","短名");
        check("且去轻蔑、敬畏吧","且去轻蔑、\n敬畏吧");
        check("背井离乡的那一夜","背井离乡的\n那一夜");
        check("蜘蛛巢之刃","蜘蛛巢之刃");
        c->rect.width=192;
        check("W公司 4级\n清扫人员 - CCA","W公司 4级\n清扫人员\n- CCA");
        c->rect.width=212;
        c->rect.width=360;
        check(authored,authored);
        c->rect.width=212;
        c->measure_error=true;
        check(authored,authored);
        c->measure_error=false;
        c->fitted=c->fitter=c->measure_caption=false;c->values[AutoSize]=1;
    }
    title.name="ordinary";title.card_owner=nullptr;apply(title,"中文正文");assert(title.values[Spacing]==4);
    assert(apply_tmp_component_layout_markup(&title,&collapsed)==&collapsed);
    for(int mode:{0,1,2,3,4,5,6}) {
        Control c;c.rect.height=180;c.values[Overflow]=mode;apply(c,"正文排版。");
        assert(c.values[Overflow]==((mode==1||mode==3)?0:mode));
    }
    for(int type=0;type<3;++type) {
        Control c;c.announcer=type==0;c.choice=type==1;c.ruby=type==2;
        apply(c,"<ruby=Fabius>费边</ruby>");assert(c.writes.empty());
    }
    Control old;old.values[Size]=8;old.rect.height=180;legacy(old,"旧式正文也保持游戏设置的字号。");
    assert(old.values[Horizontal]==0&&old.values[Size]==8&&old.values[Maximum]==300);
    puts("Production layout: fixed-label measured fit, exclusions, reentry, resize/reuse, game auto-size and body layout passed");
}
