#include <atomic>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <string>
#define LT_LOGI(...) ((void)0)

struct Component {
    bool measuring = false;
    std::string text = "人格标题";
    int mutations = 0, parses = 0, heading_observations = 0;
};
int measuring_field, text_getter, text_setter;
const void *g_tmp_measuring_field = &measuring_field;
const void *g_tmp_get_text_info = &text_getter, *g_tmp_set_text_info = &text_setter;
thread_local bool g_inside_tmp_parse = false;
std::atomic<uint64_t> g_render_translation_hits{0};
void field(void *o, const void *f, void *value) {
    assert(f == &measuring_field);
    *static_cast<bool *>(value) = static_cast<Component *>(o)->measuring;
}
auto g_field_get_value = field;
void *invoke_object_getter(const void *, void *o) { return &static_cast<Component *>(o)->text; }
std::string translated = "翻译后的标题";
bool change_text = false;
void *prepare_tmp_text(void *o, void *s, bool restore) {
    assert(!restore);
    ++static_cast<Component *>(o)->mutations;
    return change_text ? &translated : s;
}
void finalize_tmp_text(void *o, void *) { ++static_cast<Component *>(o)->mutations; }
void clear_inline_tmp_materials(void *o) { ++static_cast<Component *>(o)->mutations; }
void observe_popup_font(void *, void *, bool) {}
void observe_ego_passive_heading(void *o, void *) {
    auto *c = static_cast<Component *>(o);
    assert(!c->measuring && c->parses > 0);
    ++c->heading_observations;
}
void set_text(void *o, void *s, const void *) { static_cast<Component *>(o)->text = *static_cast<std::string *>(s); }
auto g_original_tmp_set_text = set_text;
void parse(void *o, const void *) { if (o) ++static_cast<Component *>(o)->parses; }
auto g_original_tmp_parse_input = parse;
#include "runtime-parse-under-test.inc"

int main() {
    Component label;
    // Recycled cards and preferred-size queries must not alter the source,
    // retained mesh materials or layout while Unity is measuring them.
    for (int i = 0; i < 100; ++i) {
        label.measuring = true; change_text = true;
        replacement_tmp_parse_input(&label, nullptr);
        assert(label.text == "人格标题" && label.mutations == i * 3 && label.heading_observations == i);
        label.measuring = false; change_text = false;
        replacement_tmp_parse_input(&label, nullptr);
        assert(label.mutations == (i + 1) * 3 && label.heading_observations == i + 1);
    }
    change_text = true;
    replacement_tmp_parse_input(&label, nullptr);
    assert(label.text == translated && label.parses == 201 && !g_inside_tmp_parse);
    g_inside_tmp_parse = true;
    replacement_tmp_parse_input(&label, nullptr);
    assert(label.mutations == 303 && label.parses == 202);
    g_inside_tmp_parse = false;
    g_tmp_measuring_field = nullptr;
    replacement_tmp_parse_input(&label, nullptr);
    assert(label.mutations == 306 && label.parses == 203);
    puts("Production TMP parser: measurement is read-only; display and nested parsing preserved");
}
