#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusManagedState.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTermTrie.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusFontProof.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTextProvenance.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusMappedIndex.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusLegacyKeywords.h"
#include <atomic>
#include <cassert>
#include <codecvt>
#include <cstdio>
#include <locale>
#include <mutex>
#include <unordered_set>
#define LT_LOGW(...) ((void)0)

struct FakeHandle { void *object; bool weak; };
std::unordered_map<limbus_managed::Handle, FakeHandle> handles;
// Exercise nonzero upper bits; a 32-bit mock hid the actual ARM64 ABI error.
uintptr_t next_handle = UINT64_C(0x123400000000);
limbus_managed::Handle fake_retain(void *object, bool) {
    auto h = reinterpret_cast<void *>(++next_handle); handles[h] = {object, false}; return h;
}
limbus_managed::Handle fake_weak(void *object, bool) {
    auto h = reinterpret_cast<void *>(++next_handle); handles[h] = {object, true}; return h;
}
void *fake_target(limbus_managed::Handle h) { auto found = handles.find(h); return found == handles.end() ? nullptr : found->second.object; }
void fake_release(limbus_managed::Handle h) { handles.erase(h); }
void collect_object(void *object) { for (auto &entry : handles) if (entry.second.weak && entry.second.object == object) entry.second.object = nullptr; }
limbus_managed::GcApi g_gc{fake_retain, fake_weak, fake_target, fake_release};
limbus_managed::Registry<bool> g_translated_objects(g_gc, 262144);
limbus_managed::RecentOutputs g_recent_font_outputs;
limbus_font_proof::Catalogue g_font_catalogue;
limbus_index::Table g_index, g_contextual_index;
std::unordered_map<std::string, std::string> g_terms;
bool g_live_resources = false;
thread_local std::string g_ui_text_key;
std::atomic<uint64_t> g_contextual_hits{0}, g_acquisition_hits{0};
// Shim the two mutex calls, not the production translation decisions.
std::mutex g_font_state_lock;
#define pthread_mutex_lock(p) (p)->lock()
#define pthread_mutex_unlock(p) (p)->unlock()
#define LT_LOGI(...) ((void)0)
struct ManagedString { std::u16string text; };
std::wstring_convert<std::codecvt_utf8_utf16<char16_t>, char16_t> codec;
int32_t length(void *s) { return static_cast<ManagedString *>(s)->text.size(); }
const uint16_t *chars(void *s) { return reinterpret_cast<const uint16_t *>(static_cast<ManagedString *>(s)->text.data()); }
auto g_string_length = length;
auto g_string_chars = chars;
bool utf16_to_utf8(const uint16_t *s, int32_t length, std::string *out) {
    *out = codec.to_bytes(reinterpret_cast<const char16_t *>(s), reinterpret_cast<const char16_t *>(s) + length);
    return true;
}
bool utf8_to_utf16(const std::string &s, std::u16string *out) { *out = codec.from_bytes(s); return true; }
std::vector<std::unique_ptr<ManagedString>> strings;
void *new_managed_string(const std::string &text) {
    strings.emplace_back(new ManagedString{codec.from_bytes(text)});
    return strings.back().get();
}
bool strip_line_height_tags(const std::string &, std::string *) { return false; }
std::string apply_dante_line_height(const std::string &s) { return s; }
bool is_usable_display_text(const std::string &) { return true; }
bool font_ready = true;
bool ensure_tmp_font() { return font_ready; }
#include "runtime-terms-under-test.inc"

// Generated from the current runtime, not a separate implementation of the algorithm.
void append_native_metadata(const char *, const char *line);
std::string prove_live_skill_original(const std::string &, const char *, const std::string &, std::string_view) { return {}; }
std::string fresh_merge_scope, fresh_merge_source, fresh_merge_release;
bool is_fresh_live_skill_merge(const std::string &scope, const char *field,
                               const std::string &source, std::string_view released) {
    return g_live_resources && field && std::string_view(field) == "desc" &&
        scope == fresh_merge_scope && source == fresh_merge_source && released == fresh_merge_release;
}
#include "runtime-translation-under-test.inc"
using rich_text_one_fn = void *(*)(void *, const void *);
using rich_text_all_fn = void *(*)(void *, bool, const void *);
using rich_text_color_fn = void *(*)(void *, void *, const void *);
rich_text_one_fn g_original_rich_text_one[3] = {};
rich_text_all_fn g_original_rich_text_all = nullptr;
rich_text_color_fn g_original_rich_text_color = nullptr;
rich_text_color_fn g_original_rich_text_event = nullptr;
void *(*g_original_rich_text_skill)(void *, bool, bool, const void *) = nullptr;
#include "runtime-rich-text-under-test.inc"

std::string text(void *s) { std::string result; utf16_to_utf8(chars(s), length(s), &result); return result; }
std::unordered_set<void *> destroyed;
bool native_alive(void *object) { return !destroyed.count(object); }

using ruby_format_fn = void *(*)(void *, void *, const void *);
ruby_format_fn g_original_ruby_format[3] = {};
thread_local bool g_inside_ruby_format = false;
bool ruby_prepared = false;
bool ruby_layout_prepared = false;
void finalize_tmp_text(void *, void *) { ruby_layout_prepared = true; }
void *prepare_tmp_text(void *, void *value) {
    ruby_prepared = true;
    return translate_managed_string(value);
}
#include "runtime-ruby-under-test.inc"
std::string read_text_object_id(void *instance, const char *) { return text(instance); }
#include "runtime-story-assets-under-test.inc"
int story_asset_calls = 0;
const void *story_asset_method = reinterpret_cast<void *>(UINT64_C(0x123400000123));
void *story_asset_original(void *instance, void *key, int32_t language, const void *method) {
    assert(instance == key && method == story_asset_method);
    assert(language >= 0 && language <= 2);
    ++story_asset_calls;
    return new_managed_string(language == 0 ? "ファウスト" : language == 1 ? "Faust" : "파우스트");
}
void tutorial_original(void *, const void *) {
    assert(text(translate_managed_string(new_managed_string("Dashboard"))) == "仪表盘");
    // Explicit identities override the enclosing loader, even for the same bytes.
    assert(text(translate_managed_string(new_managed_string("Dashboard"), "unrelated", "content")) == "Dashboard");
    throw 9;
}

// Replay the independent first-battle presenter with production wrappers and
// production identity matching. Only the IL2CPP/Unity calls are substituted.
int presenter_class, description_class, other_class, target_field, key_field, tutorial_field, tmp_get, tmp_set;
struct Presenter { void *target; };
struct Description { void *key; bool tutorial; };
std::unordered_map<void *, void *> classes;
std::unordered_map<void *, void *> component_text;
auto g_object_get_class = +[](void *object) -> void * { return classes.at(object); };
auto g_field_get_value = +[](void *object, const void *field, void *out) {
    if (field == &target_field) *static_cast<void **>(out) = static_cast<Presenter *>(object)->target;
    else if (field == &key_field) *static_cast<void **>(out) = static_cast<Description *>(object)->key;
    else { assert(field == &tutorial_field); *static_cast<bool *>(out) = static_cast<Description *>(object)->tutorial; }
};
const void *g_tmp_get_text_info = &tmp_get, *g_tmp_set_text_info = &tmp_set;
bool main_thread = true;
bool is_unity_main_thread() { return main_thread; }
std::vector<std::string> tutorial_logs;
std::vector<std::string> legacy_skill_logs;
void append_native_metadata(const char *, const char *line) {
    if (std::string(line).compare(0,19,"legacy_skill_route=")==0) legacy_skill_logs.emplace_back(line);
    else tutorial_logs.emplace_back(line);
}
void *invoke_object_getter(const void *method, void *object) { assert(method == &tmp_get); return component_text.at(object); }
void tmp_original(void *object, void *value, const void *method) { assert(method == &tmp_set); component_text[object] = value; }
auto g_original_tmp_set_text = tmp_original;
void replacement_tmp_set_text(void *object, void *value, const void *method) {
    g_original_tmp_set_text(object, prepare_tmp_text(object, value), method);
    finalize_tmp_text(object, value);
}
#include "runtime-start-tutorial-under-test.inc"

std::string presenter_source;
void *adjacent_button;
int presenter_calls = 0;
bool presenter_throws = false, positioned_calls_set_text = false;
void presenter_original(void *owner, void *, const void *method) {
    assert(method == story_asset_method);
    ++presenter_calls;
    if (presenter_throws) throw 11;
    if (!owner) return;
    auto target = static_cast<Presenter *>(owner)->target;
    if (target) component_text[target] = new_managed_string(presenter_source);
    component_text[adjacent_button] = translate_managed_string(new_managed_string("Dashboard"));
}
void positioned_original(void *owner, void *data, TutorialPosition position, const void *method) {
    assert(position.x == 1.25f && position.y == -3.5f && position.z == 0.125f);
    if (positioned_calls_set_text) replacement_start_tutorial_text(owner, data, method);
    else presenter_original(owner, data, method);
    ruby_layout_prepared = false; // The outer call applies its layout after SetText.
}
void test_start_tutorial_presenter() {
    int target, button;
    adjacent_button = &button;
    Presenter owner{&target};
    Description data{new_managed_string("tuto_00_01_01_02"), true};
    classes[&owner] = &presenter_class; classes[&data] = &description_class;
    g_start_tutorial = {&presenter_class, &description_class, &target_field, &key_field, &tutorial_field};
    g_original_start_tutorial_text = presenter_original;
    g_original_start_tutorial_position = positioned_original;
    const std::string translated = "首先请确认<color=#f8c200>仪表盘<color=#ebcaa2>。\n\n您可以通过<color=#f8c200>仪表盘<color=#ebcaa2>来对罪人们下达命令。";
    g_model_fields["@tutorial:tuto_00_01_01_02\x1f" "content"] = translated;
    const char *sources[] = {"Please direct your attention to the Dashboard here.\n\nYou will be using the Dashboard to relay your commands to the Sinners.",
                            "ダッシュボードから囚人たちに指示を出します。", "대시보드를 통해 수감자들에게 명령을 내립니다."};
    const auto handles_before = handles.size();
    for (const char *source : sources) {
        presenter_source = source;
        // Existing ordinary-loader tests passed even though this entry stayed English.
        presenter_original(&owner, &data, story_asset_method);
        assert(text(component_text[&target]) == source);
        ruby_prepared = ruby_layout_prepared = false;
        replacement_start_tutorial_text(&owner, &data, story_asset_method);
        assert(text(component_text[&target]) == translated);
        assert(ruby_prepared && ruby_layout_prepared);
        assert(text(component_text[&button]) == "Dashboard");
        assert(text(data.key) == "tuto_00_01_01_02");
        for (bool nested : {false, true}) {
            positioned_calls_set_text = nested;
            replacement_start_tutorial_position(&owner, &data, {1.25f, -3.5f, 0.125f}, story_asset_method);
            assert(text(component_text[&target]) == translated);
            assert(text(component_text[&button]) == "Dashboard");
            assert(ruby_layout_prepared);
        }
    }
    assert(!handles.empty() && handles.size() >= handles_before);
    for (const auto &entry : handles) assert(entry.second.object != &owner && entry.second.object != &target);
    auto unchanged = [&] {
        replacement_start_tutorial_text(&owner, &data, story_asset_method);
        assert(text(component_text[&target]) == presenter_source);
    };
    data.tutorial = false; unchanged(); data.tutorial = true;
    data.key = new_managed_string("missing-record"); unchanged();
    data.key = new_managed_string("bad\x1f" "record"); unchanged();
    data.key = new_managed_string(std::string(257, 'x')); unchanged();
    data.key = nullptr; unchanged();
    data.key = new_managed_string("tuto_00_01_01_02");
    classes[&data] = &other_class; unchanged(); classes[&data] = &description_class;
    classes[&owner] = &other_class; unchanged(); classes[&owner] = &presenter_class;
    main_thread = false; unchanged(); main_thread = true;
    font_ready = false; unchanged(); font_ready = true;
    presenter_source.clear(); unchanged();
    owner.target = nullptr;
    replacement_start_tutorial_text(&owner, &data, story_asset_method);
    replacement_start_tutorial_text(nullptr, nullptr, story_asset_method);
    owner.target = &target;
    presenter_source = "Original text before exception";
    presenter_original(&owner, &data, story_asset_method);
    presenter_throws = true;
    try { replacement_start_tutorial_text(&owner, &data, story_asset_method); assert(false); }
    catch (int error) { assert(error == 11); }
    presenter_throws = false;
    assert(text(component_text[&target]) == presenter_source);
    assert(g_ui_text_key.empty());
    for (const auto &entry : handles) assert(entry.second.object != &owner && entry.second.object != &target);
    assert(!tutorial_logs.empty());
    printf("First-battle presenter: JP/EN/KR, direct/positioned/nested, target isolation, fallback and exception checks passed\n");
}
void *format_ruby(void *, void *value, const void *) {
    assert(ruby_prepared); // Font preparation must precede the formatter's measurements.
    assert(ruby_layout_prepared);
    return new_managed_string("<pos=2><size=50%>Fabius</size><voffset=-1>" + text(value));
}

int main() {
    // Multiple gift abilities are formatted independently, then joined by the
    // game. The complete parts must retain identity across this final step.
    const std::string ability1 = "使目标获得<sprite name=\"Burn\"><link=\"Burn\">烧伤</link>。";
    const std::string ability2 = "<style=\"upgradeHighlight\">强化效果</style>\n下回合生效。";
    g_recent_font_outputs.add(ability1);
    g_recent_font_outputs.add(ability2);
    assert(is_translated_managed_string(new_managed_string(ability1 + "\n\n" + ability2)));
    assert(is_translated_managed_string(new_managed_string(ability1 + "<br>" + ability2)));
    assert(!is_translated_managed_string(new_managed_string(ability1 + "\n未知玩家正文")));
    assert(!is_translated_managed_string(new_managed_string("烧伤</link>。\n" + ability2)));
    assert(!is_translated_managed_string(new_managed_string("\n\n")));
    std::string many_abilities = ability1;
    for (int i = 1; i < 32; ++i) many_abilities += "\n" + ability1;
    assert(is_translated_managed_string(new_managed_string(many_abilities)));
    assert(!is_translated_managed_string(new_managed_string(many_abilities + "\n未知效果")));
    {
        std::string scene = "@story:outer";
        try {
            limbus_text_provenance::ScopedTextKey scope(scene, "@story:inner");
            throw 7;
        } catch (int value) {
            assert(value == 7);
        }
        assert(scene == "@story:outer");
    }
    g_index["共通の台詞"] = "全局译文";
    g_contextual_index["@story:A\x1f" "content\x1f" "共通の台詞"] = "剧情译文";
    g_contextual_index["@story:A/dialog:8\x1f" "content\x1f" "共通の台詞"] = "本行译文";
    assert(text(translate_managed_string(new_managed_string("共通の台詞"), "@story:A/dialog:8", "content")) == "本行译文");
    assert(text(translate_managed_string(new_managed_string("共通の台詞"), "@story:A/dialog:9", "content")) == "剧情译文");
    assert(text(translate_managed_string(new_managed_string("共通の台詞"), "@story:B/dialog:9", "content")) == "全局译文");
    g_index["入場"] = "进入战斗";
    g_contextual_index["enter\x1f" "content\x1f" "入場"] = "进入";
    {
        limbus_text_provenance::ScopedTextKey outer(g_ui_text_key, "enter");
        assert(text(translate_managed_string(new_managed_string("入場"))) == "进入");
        {
            limbus_text_provenance::ScopedTextKey inner(g_ui_text_key, "another-button");
            assert(text(translate_managed_string(new_managed_string("入場"))) == "进入战斗");
        }
        assert(g_ui_text_key == "enter");
        assert(text(translate_managed_string(new_managed_string("入場"))) == "进入");
        // Explicit object identities cannot inherit the enclosing UI key.
        assert(text(translate_managed_string(new_managed_string("入場"), "other", "content")) == "进入战斗");
    }
    assert(g_ui_text_key.empty());
    g_model_fields["@tutorial:intro\x1f" "content"] = "仪表盘";
    g_original_tutorial_loader = tutorial_original;
    try { replacement_tutorial_loader(new_managed_string("intro"), nullptr); }
    catch (int error) { assert(error == 9); }
    assert(g_ui_text_key.empty());
    assert(text(translate_managed_string(new_managed_string("Dashboard"))) == "Dashboard");
    test_start_tutorial_presenter();
    g_model_fields["@scenario-model:파우스트\x1f" "name"] = "浮士德";
    g_model_fields["@scenario-model:파우스트\x1f" "nickName"] = "2号罪人";
    g_original_story_asset_name = story_asset_original;
    g_original_story_asset_title = story_asset_original;
    auto story_key = new_managed_string("파우스트");
    for (int language = 0; language < 3; ++language) {
        assert(text(replacement_story_asset_name(story_key, story_key, language, story_asset_method)) == "浮士德");
        assert(text(replacement_story_asset_title(story_key, story_key, language, story_asset_method)) == "2号罪人");
    }
    assert(story_asset_calls == 6);
    // Actual buff templates still resolve with no source-language index. The
    // original formatter receives its placeholders unchanged in every language.
    g_model_fields["@buff-ability:AtkDamageMultiplier\x1f" "desc"] = "造成的伤害{0}%";
    g_model_fields["@buff-ability:AtkDamageMultiplier\x1f" "variation"] = "{0}技能造成的伤害{1}%";
    g_model_fields["@buff-ability:Railway6PowderBuff\x1f" "variation2"] = "- 无生效的效果";
    g_model_fields["@railway-buff:AtkDamageMultiplier\x1f" "content"] = "车站效果";
    for (const auto source : {"与ダメージ量 {0}%", "Damage {0}%", "피해량 {0}%"}) {
        auto input = new_managed_string(source);
        assert(translate_managed_string(input) == input);
        assert(text(translate_managed_string(input, "@buff-ability:AtkDamageMultiplier", "desc")) == "造成的伤害{0}%");
        assert(text(translate_managed_string(input, "@buff-ability:AtkDamageMultiplier", "variation")) == "{0}技能造成的伤害{1}%");
        assert(text(translate_managed_string(input, "@buff-ability:Railway6PowderBuff", "variation2")) == "- 无生效的效果");
        assert(text(translate_managed_string(input, "@railway-buff:AtkDamageMultiplier", "content")) == "车站效果");
        assert(translate_managed_string(input, "@buf:AtkDamageMultiplier", "desc") == input);
        assert(translate_managed_string(input, "@buff-ability:missing", "desc") == input);
    }
    assert(text(translate_story_asset_display(new_managed_string("Faust"), new_managed_string("unknown"), "name")) == "Faust");
    assert(text(translate_story_asset_display(new_managed_string(""), story_key, "name")).empty());
    assert(translate_story_asset_display(nullptr, story_key, "name") == nullptr);
    font_ready = false;
    assert(text(translate_story_asset_display(new_managed_string("Faust"), story_key, "name")) == "Faust");
    font_ready = true;
    assert(text(translate_managed_string(new_managed_string("Faust"))) == "Faust");
    // Identical visible source text has different names in different typed tables.
    g_model_fields["@buf:Charge\x1f" "name"]="充能";
    g_model_fields["@skill:1010601:4\x1f" "desc"]="获得2层充能 ";
    auto legacy_input=new_managed_string("Gain 2 [Charge] Count");
    assert(text(translate_managed_string(legacy_input,"@skill:1010601:4","desc"))=="获得2层[Charge] ");
    auto merged_input=new_managed_string("获得2层[Charge] ");
    assert(!g_translated_objects.find(merged_input));
    assert(translate_managed_string(merged_input,"@skill:1010601:4","desc")==merged_input);
    assert(g_translated_objects.find(merged_input));
    // Identical visible source text has different names in different typed tables.
    // Stable release identity must win even after a previous pass or cache eviction.
    // Exact paired old skill must beat its verified current raw model, without
    // changing the choice made for unknown text, another scope or future Zero.
    const std::string old_skill="@skill:1060201/level:2/coin:0/text:0";
    const std::string old_source="[OnSucceedAttack] Inflict 2 Bleed";
    const std::string old_model="[OnSucceedAttack] 使目标增加2级流血 强度";
    const std::string old_rich="[OnSucceedAttack] 使目标增加2级[Laceration] 强度";
    const auto old_key=old_skill+'\x1f'+"desc";
    const auto old_witness="@legacy-skill-proof:"+old_key;
    const auto old_paired_key="@legacy-skill-paired:"+old_key+'\x1f'+old_source;
    g_model_fields[old_key]=old_model;
    g_model_fields[old_witness]=old_rich;
    g_contextual_index[old_paired_key]=old_rich;
    g_live_resources=true;
    assert(text(translate_managed_string(new_managed_string(old_source),old_skill,"desc"))==old_rich);
    auto old_live=new_managed_string(old_rich);
    assert(translate_managed_string(old_live,old_skill,"desc")==old_live);
    assert(text(translate_managed_string(new_managed_string(old_model),old_skill,"desc"))==old_model);
    assert(text(translate_managed_string(new_managed_string(old_source+" "),old_skill,"desc"))==old_model);
    assert(text(translate_managed_string(new_managed_string(old_source),"@skill:unknown","desc"))==old_source);
    g_model_fields.erase(old_witness);
    assert(text(translate_managed_string(new_managed_string(old_source),old_skill,"desc"))==old_model);
    g_model_fields.erase(old_key);
    g_live_resources=false;
    assert(text(translate_managed_string(new_managed_string(old_source),old_skill,"desc"))==old_rich);
    assert(legacy_skill_logs.size()==3);
    // A live proof can legitimately differ from a static witness. Keeping only
    // the exact Java provenance prevents an unrelated raw/cached model upgrade.
    g_live_resources=true;
    fresh_merge_scope=old_skill;
    fresh_merge_source=old_rich;
    fresh_merge_release=old_model;
    g_model_fields[old_key]=old_model;
    g_model_fields[old_witness]="unrelated witness";
    auto fresh_input=new_managed_string(old_rich);
    assert(translate_managed_string(fresh_input,old_skill,"desc")==fresh_input);
    assert(g_translated_objects.find(fresh_input));
    assert(text(translate_managed_string(new_managed_string(old_model),old_skill,"desc"))==old_model);
    assert(text(translate_managed_string(new_managed_string(old_rich+"!"),old_skill,"desc"))==old_model);
    g_model_fields[old_key]="changed current release";
    assert(text(translate_managed_string(new_managed_string(old_rich),old_skill,"desc"))=="changed current release");
    g_model_fields.erase(old_key);
    g_model_fields.erase(old_witness);
    g_live_resources=false;
    g_model_fields["@skill-tag:X\x1f" "name"] = "技能特性";
    g_model_fields["@battle-keyword:X\x1f" "name"] = "战斗特性";
    for (const auto source : {"特性", "<color=red>特性</color>", "技能特性"}) {
        auto input = new_managed_string(source);
        assert(remember_translated_text(input, source));
        assert(text(translate_managed_string(input, "@skill-tag:X", "name")) == "技能特性");
        assert(text(translate_managed_string(input, "@battle-keyword:X", "name")) == "战斗特性");
    }
    font_ready = false;
    auto blocked = new_managed_string("未翻訳");
    assert(translate_managed_string(blocked, "@skill-tag:X", "name") == blocked);
    font_ready = true;
    assert(text(translate_managed_string(new_managed_string("入場"))) == "进入战斗");
    g_index = {{"ガード", "防御"}, {"防御", "抵御"}};
    g_contextual_index["defense\x1f" "name\x1f" "防御"] = "抵御";
    g_font_catalogue.add("防御"); g_font_catalogue.add("抵御");
    assert(text(translate_managed_string(new_managed_string("防御"), "defense", "name")) == "抵御");
    g_live_resources = true;
    auto merged_label = new_managed_string("防御");
    assert(translate_managed_string(merged_label, "defense", "name") == merged_label);
    g_live_resources = false;
    void *guard = translate_managed_string(new_managed_string("ガード"));
    assert(text(guard) == "防御");
    assert(text(translate_managed_string(new_managed_string("防御"), "defense", "name")) == "抵御");
    assert(translate_managed_string(guard) == guard);
    void *copy = new_managed_string("防御");
    assert(translate_managed_string(copy) == copy); // Never chain a copied Chinese result.

    void *dynamic = new_managed_string("已译字段格式化后的动态显示");
    assert(remember_translated_text(dynamic, text(dynamic)));
    for (int n = 0; n < 6000; ++n) {
        auto value = new_managed_string("计时" + std::to_string(n));
        assert(remember_translated_text(value, text(value)));
    }
    assert(is_translated_managed_string(dynamic)); // No mass eviction of live proof.
    assert(translate_managed_string(dynamic) == dynamic);
    collect_object(dynamic);
    static_cast<ManagedString *>(dynamic)->text = u"ガード"; // Reused address, different object.
    assert(text(translate_managed_string(dynamic)) == "防御");
    font_ready = false;
    auto original = new_managed_string("ガード");
    assert(translate_managed_string(original) == original);

    font_ready = true;
    g_font_catalogue.add("使目标获得2层流血");
    g_original_rich_text_one[0] = [](void *value, const void *) -> void * {
        return new_managed_string("<sprite name=\"Bleeding\"><style=\"highlightConverted\">" + text(value) + "</style>");
    };
    auto rich = replacement_rich_text_one<0>(new_managed_string("使目标获得2层流血"), nullptr);
    assert(!g_font_catalogue.contains(text(rich)) && is_translated_managed_string(rich));
    assert(is_translated_managed_string(new_managed_string(text(rich)))); // copied output retains full-string proof
    // A formatter can clone the translated Chinese result before TMP sees it.
    // Such a copy must not receive another generic glossary pass (#103).
    g_terms = {{"最低", "糟糕"}, {"最高", "绝佳"}};
    rebuild_term_trie();
    for (const auto *rating : {"最低", "最高"}) {
        const std::string description = std::string("使体力") + rating + "的1名人格恢复5%的体力";
        g_font_catalogue.add(description);
        auto formatted = replacement_rich_text_one<0>(new_managed_string(description), nullptr);
        auto cloned = new_managed_string(text(formatted));
        assert(translate_managed_string(cloned) == cloned);
        assert(text(cloned).find(rating) != std::string::npos);
    }
    g_terms.clear(); rebuild_term_trie();
    auto unverified_rich = replacement_rich_text_one<0>(new_managed_string("未知玩家正文"), nullptr);
    assert(!is_translated_managed_string(unverified_rich));
    assert(!is_translated_managed_string(new_managed_string(text(unverified_rich))));
    const std::string ruby = "你已经无处可逃了，<ruby=Fabius>费边</ruby>。";
    g_font_catalogue.add(ruby);
    g_original_ruby_format[0] = format_ruby;
    auto annotated = new_managed_string(ruby);
    auto generated = replacement_ruby_format<0>(&ruby_prepared, annotated, nullptr);
    assert(!g_font_catalogue.contains(text(generated)));
    assert(is_translated_managed_string(generated));
    assert(text(generated) == "<pos=2><size=50%>Fabius</size><voffset=-1>" + ruby);
    assert(!g_inside_ruby_format);
    ruby_prepared = false;
    auto unknown = replacement_ruby_format<0>(&ruby_prepared,
            new_managed_string("<ruby=unknown>未知正文</ruby>"), nullptr);
    assert(!is_translated_managed_string(unknown));
    assert(!g_inside_ruby_format);
    g_original_ruby_format[1] = [](void *, void *, const void *) -> void * { throw 9; };
    try { replacement_ruby_format<1>(&ruby_prepared, annotated, nullptr); assert(false); }
    catch (int value) { assert(value == 9 && !g_inside_ruby_format); }

    int a, b, c, font;
    struct Saved { limbus_managed::Ref font; };
    const auto before = handles.size();
    {
        limbus_managed::Registry<Saved> state(g_gc, 2);
        state.set_alive(native_alive);
        assert(state.put(&a, 1, {limbus_managed::retain(g_gc, &font)}));
        assert(state.put(&b, 2, {limbus_managed::retain(g_gc, &font)}));
        assert(!state.put(&c, 3, {})); // Keep live restoration state at the bound.
        assert(state.find(&a, 1) && state.find(&b, 2));
        destroyed.insert(&a);
        state.collect(); // Unity destroyed, even though the managed wrapper is alive.
        assert(state.size() == 1);
        assert(state.put(&c, 3, {}));
        assert(!state.find(&b, 22)); // Instance ID reuse cannot inherit another style.
        Saved saved;
        assert(state.take(&c, 3, &saved));
        assert(state.size() == 0);
    }
    assert(handles.size() == before); // Weak owners and retained original assets released.
    g_terms = {{"ガード", "防御"}, {"or", "或"}};
    rebuild_term_trie();
    std::string translated;
    assert(translate_embedded_terms("<ガード>", &translated) && translated == "<防御>");
    assert(translate_embedded_terms("<color=red>ガード</color>", &translated));
    assert(translated == "<color=red>防御</color>");
    assert(!translate_embedded_terms("<noparse>ガード</noparse>", &translated));
    assert(!translate_embedded_terms("<color=red></color>", &translated));
    g_terms = {{"Rupture Count", "破裂层数"}, {"진동 폭발", "震颤爆发"}, {"On Hit", "命中时"}};
    rebuild_term_trie();
    assert(translate_embedded_terms("[On Hit] +2 Rupture Count", &translated));
    assert(translated == "[命中时] +2 破裂层数");
    assert(!translate_embedded_terms("Rupture Counter", &translated));
    assert(!translate_embedded_terms("OtherRupture Count", &translated));
    assert(translate_embedded_terms("<color=red>진동 폭발</color>", &translated));
    assert(translated == "<color=red>震颤爆发</color>");
    assert(!translate_embedded_terms("A new mode gains Rupture Count after battle", &translated));
    assert(!translate_embedded_terms("새로운 진동 폭발 효과", &translated));
    assert(translate_embedded_terms("<color=red>Rupture Count</color> +2", &translated));
    assert(translated == "<color=red>破裂层数</color> +2");
    assert(!translate_embedded_terms("<noparse>Rupture Count</noparse>", &translated));
    assert(!translate_embedded_terms("[命中时] +2 破裂层数", &translated));
    g_terms = {{"Laceration", "ChargeRougeAlly"}, {"ChargeRougeAlly", "Laceration"}, {"On Hit", "命中时"}};
    rebuild_term_trie();
    assert(!translate_embedded_terms("若目标的[Laceration]强度不低于7级", &translated));
    assert(!translate_embedded_terms("[ChargeRougeAlly] +1", &translated));
    assert(translate_embedded_terms("[On Hit] [Laceration] +1", &translated));
    assert(translated == "[命中时] [Laceration] +1");
    // Names in the translation source use full-width unknown-name markers.
    // The same bytes in progress counters must not acquire those global rules.
    g_terms = {{"??", "？？"}, {"???", "？？？"}};
    rebuild_term_trie();
    for (const auto *value : {"0/??", "??/??", "<color=#ebcaa2>0</color><color=#a16a3b>/??</color>"}) {
        assert(!translate_embedded_terms(value, &translated));
        auto input = new_managed_string(value);
        g_index[value] = "错误的全局替换"; // Previously compiled cache must also be safe.
        assert(translate_managed_string(input) == input);
    }
    auto unknown_name = new_managed_string("???");
    g_contextual_index["speaker-unknown\x1f" "name\x1f???"] = "？？？";
    assert(text(translate_managed_string(unknown_name, "speaker-unknown", "name")) == "？？？");
    puts("Managed provenance, Ruby formatter boundary, context order, GC/address reuse, native destruction and bounds passed");
}
