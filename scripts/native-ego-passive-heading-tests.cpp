#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

struct Field { const char *name, *type; void *declared_class; };
struct Class { const char *name; std::vector<Field> fields; };
Class heading_class{"UnitInformationSkillNameUI", {{"tmp_skillName", "TMPro.TextMeshProUGUI", nullptr}}};
Class combat_class{"SkillAndCoinUI", {{"tmp_skillName", "TMPro.TextMeshProUGUI", nullptr}}};
Class box_class{"UnitInformationNewPassiveBox", {
    {"_passiveNameUI", "UnitInformationSkillNameUI", &heading_class}, {"_isEgoPassive", "System.Boolean", nullptr}}};
Class text_class{"TextMeshProUGUI", {}};
struct Object {
    Class *clazz;
    Object *parent = nullptr, *nested = nullptr;
    bool ego = false;
    int units = 2;
    float size = 31.f;
};
struct TextRowBinding { void *type = nullptr; const void *target = nullptr; };
TextRowBinding g_ego_passive_heading_owner, g_ego_passive_box_owner;
void *g_ego_passive_box_class = nullptr;
const void *g_is_ego_passive_field = nullptr;
const void *g_ego_width_area=nullptr,*g_ego_width_panel=nullptr,*g_ego_width_count=nullptr;
const void *g_ego_width_box=nullptr,*g_ego_width_body=nullptr;
using Hook = void (*)(void *, const void *);
Hook g_original_ego_passive_update_layout = nullptr, g_original_tmp_parse_input = nullptr;
constexpr auto kEgoPassiveHeadingLog = "ego-passive-heading.log";
bool active = false, main_thread = true;
int geometry_calls = 0, game_calls = 0;
std::vector<std::string> logs;
bool font_observation_requested() { return active; }
bool is_unity_main_thread() { return main_thread; }
void append_native_metadata(const char *file, const char *row) {
    assert(!strcmp(file, "ego-passive-heading.log"));
    logs.emplace_back(row);
}
void field(void *owner, const void *f, void *out) {
    auto *o = static_cast<Object *>(owner);
    auto *actual = static_cast<const Field *>(f);
    if (!strcmp(actual->name, "_isEgoPassive")) *static_cast<bool *>(out) = o->ego;
    else *static_cast<void **>(out) = o->nested;
}
auto g_field_get_value = field;
void *object_class(void *o) { return static_cast<Object *>(o)->clazz; }
auto g_object_get_class = object_class;
void *text_layout_owner(void *target, const TextRowBinding &binding) {
    if (!target) return nullptr;
    auto *o = static_cast<Object *>(target);
    auto *owner = o->parent;
    return owner && owner->clazz == binding.type && owner->nested == o ? owner : nullptr;
}
int length(void *s) { return *static_cast<int *>(s); }
auto g_string_length = length;
int property;
const void *g_tmp_get_font_size_info = &property, *g_tmp_get_auto_sizing_info = &property,
           *g_tmp_get_font_size_min_info = &property, *g_tmp_get_font_size_max_info = &property,
           *g_tmp_base_size_field = nullptr, *g_tmp_get_overflow_mode_info = &property,
           *g_tmp_get_rect_transform_info = &property, *g_tmp_get_text_info = &property;
bool invoke_float_getter(const void *, void *o, float *v) { *v = static_cast<Object *>(o)->size; return true; }
bool invoke_bool_getter(const void *, void *, bool *v) { *v = true; return true; }
bool invoke_int_getter(const void *, void *, int32_t *v) { *v = 0; return true; }
void *invoke_object_getter(const void *, void *o) { return &static_cast<Object *>(o)->units; }
bool read_tmp_wrapping(void *, int32_t *v) { *v = 1; return true; }
bool read_text_margin(void *, float (&v)[4]) { v[0] = 2.f; return true; }
struct Rect { float width, height; };
Rect read_component_rect(void *, const void *) { ++geometry_calls; return {408.f, 70.f}; }
void layout(void *box, const void *) {
    ++game_calls;
    auto *o = static_cast<Object *>(box);
    if (o && o->nested && o->nested->nested) o->nested->nested->size = 17.f;
}
int restore_calls=0, fit_calls=0;
void restore_passive_width(void *,void *) { assert(game_calls==restore_calls);++restore_calls; }
void fit_passive_width(void *,void *,void *) { assert(game_calls==fit_calls+1);++fit_calls; }
#include "runtime-ego-passive-heading.inc"

void bind() {
    g_ego_passive_box_class = nullptr;
    g_ego_passive_box_owner = {};
    g_ego_passive_heading_owner = {};
    g_is_ego_passive_field = nullptr;
    Class *assemblies[]{&combat_class, &heading_class, &box_class};
    constexpr size_t assembly_count = 3;
    auto assembly_get_image = [](void *a) { return a; };
    auto class_from_name = [](void *a, const char *ns, const char *name) -> void * {
        return !*ns && !strcmp(static_cast<Class *>(a)->name, name) ? a : nullptr;
    };
    auto choice_field = [](void *klass, const char *name, const char *type) -> const void * {
        if (klass) for (const auto &f : static_cast<Class *>(klass)->fields)
            if (!strcmp(f.name, name) && !strcmp(f.type, type)) return &f;
        return nullptr;
    };
    auto class_from_type = +[](const void *t) -> void * { return const_cast<void *>(t); };
    auto class_get_type = [](void *k) { return k; };
    auto type_get_object = [](void *k) { return k; };
    auto field_get_type = [](const void *f) -> const void * { return static_cast<const Field *>(f)->declared_class; };
#include "runtime-ego-passive-binding.inc"
}
int main() {
    box_class.fields[0].type = "ForeignHeading";
    bind(); assert(!g_ego_passive_box_owner.type && !g_ego_passive_heading_owner.type);
    box_class.fields[0].type = "UnitInformationSkillNameUI";
    heading_class.fields[0].type = "System.String";
    bind(); assert(!g_ego_passive_box_owner.type && !g_ego_passive_heading_owner.type);
    heading_class.fields[0].type = "TMPro.TextMeshProUGUI";
    bind(); assert(g_ego_passive_heading_owner.type == &heading_class && g_ego_passive_box_owner.type == &box_class);
    assert(g_ego_passive_heading_owner.target == &heading_class.fields[0]);
    g_original_ego_passive_update_layout = layout;
    g_original_tmp_parse_input = layout;
    Object box{&box_class}, heading{&heading_class, &box}, target{&text_class, &heading};
    Object sibling{&text_class, &heading}, combat{&combat_class, &box}, combat_target{&text_class, &combat};
    box.nested = &heading; box.ego = true; heading.nested = &target; combat.nested = &combat_target;
    observe_ego_passive_heading(&target, &target.units);
    assert(logs.empty() && geometry_calls == 0);
    active = true; main_thread = false;
    observe_ego_passive_heading(&target, &target.units);
    assert(logs.empty() && geometry_calls == 0);
    main_thread = true;
    observe_ego_passive_heading(&combat_target, &combat_target.units);
    observe_ego_passive_heading(&sibling, &sibling.units);
    box.ego = false;
    observe_ego_passive_heading(&target, &target.units);
    assert(logs.size() == 1 && logs[0].find("box=1 heading=1 ego_flag=1 layout_hook=1 parse_hook=1") != std::string::npos);
    assert(geometry_calls == 0);
    box.ego = true;
    observe_ego_passive_heading(&target, &target.units);
    observe_ego_passive_heading(&target, &target.units);
    assert(logs.size() == 2 && logs.back().find("phase=post_parse units=2") != std::string::npos);
    target.units = 27;
    replacement_ego_passive_update_layout(&box, nullptr);
    assert(game_calls == 1 && logs.back().find("phase=post_box_layout units=27") != std::string::npos &&
           logs.back().find("current=17.0") != std::string::npos);
    target.units = 2;
    replacement_ego_passive_update_layout(&box, nullptr);
    assert(game_calls == 2 && logs.back().find("phase=post_box_layout units=2") != std::string::npos);
    for (int i = 1; i <= 150; ++i) {
        target.units = i;
        replacement_ego_passive_update_layout(&box, nullptr);
    }
    assert(logs.size() == 73 && game_calls == 152 && restore_calls==152 && fit_calls==152);
    // A pooled ordinary passive restores first and then runs stock, without a fit.
    box.ego=false; replacement_ego_passive_update_layout(&box,nullptr);
    assert(restore_calls==153 && game_calls==153 && fit_calls==152);
    std::puts("Exact E.G.O passive ownership, opt-in, phase order and bounded retention passed");
}
