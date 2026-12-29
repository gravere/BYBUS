#include "LimbusTranslationRuntime.h"
#include "LimbusAutomationRuntime.h"
#include "LimbusModRuntime.h"
#include "LimbusCodeIntegrityCompat.h"
#include "LimbusUiLabels.h"
#include "LimbusTextProvenance.h"
#include "LimbusEgoPassiveWidth.h"
#if !defined(__EXCEPTIONS) && !defined(__cpp_exceptions)
#error "Localization scopes require C++ exception cleanup across game calls"
#endif
#include "LimbusFontProof.h"
#include "LimbusModFonts.h"
#include "LimbusTermTrie.h"
#include "LimbusMappedIndex.h"
#include "LimbusLegacyKeywords.h"
#include "LimbusTerminationTrace.h"
#include "LimbusNetworkTrace.h"
#include "LimbusFlowTextProof.h"
#include "LimbusManagedState.h"
#include "LimbusFontMaterials.h"
#include "LimbusFontScale.h"
#include "LimbusMethodFlags.h"
#include "LimbusRuntimeSymbols.h"
#include "LimbusResourceBridge.h"
#include "RuntimePage.h"
#include "../Substrate/SubstrateHook.h"
#if defined(__aarch64__)
#include "../Substrate/And64InlineHook.hpp"
#include "LimbusLoaderImport.h"
#endif

#include <android/log.h>
#include <algorithm>
#include <arpa/inet.h>
#include <atomic>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <mutex>
#include <initializer_list>
#include <sys/mman.h>
#include <sys/stat.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>
#include <time.h>
#include <unordered_map>
#include <unordered_set>
#include <vector>
#include <unistd.h>

#define LT_TAG "LimbusTranslation"
#define LT_LOGI(...) __android_log_print(ANDROID_LOG_INFO, LT_TAG, __VA_ARGS__)
#define LT_LOGW(...) __android_log_print(ANDROID_LOG_WARN, LT_TAG, __VA_ARGS__)

namespace limbus_termination { Trace trace; }

namespace {

const unsigned char kIndexMagic[] = {'L', 'Z', 'T', 'I', '1', 0};
const uint32_t kIndexSchema = 11;
const uint32_t kMaxEntries = 1000000;
const uint32_t kMaxStringBytes = 16 * 1024 * 1024;

pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
pthread_mutex_t g_font_state_lock = PTHREAD_MUTEX_INITIALIZER;
char g_active_pointer[PATH_MAX] = {};
bool g_live_resources = false;
jmethodID g_resource_bridge_method = nullptr;
jmethodID g_skill_proof_bridge_method = nullptr;
jmethodID g_fresh_skill_merge_bridge_method = nullptr;
jmethodID g_notice_bridge_method = nullptr;
jmethodID g_language_observer_method = nullptr;
std::unordered_map<int32_t, const char *> g_language_codes;
std::atomic<int32_t> g_observed_language{INT32_MIN};
std::atomic<int32_t> g_font_language{INT32_MIN};
thread_local void *g_language_font_update_target = nullptr;

void observe_localization_language(int32_t language) {
    const auto code = g_language_codes.find(language);
    if (!g_language_observer_method || code == g_language_codes.end() ||
        g_observed_language.load() == language) return;
    LimbusResourceJniScope jni;
    if (!jni.valid()) return;
    jstring value = jni.env->NewStringUTF(code->second);
    if (value) jni.env->CallStaticVoidMethod(nativeEngineClass, g_language_observer_method, value);
    const bool failed = jni.env->ExceptionCheck();
    if (failed) jni.env->ExceptionClear();
    if (value) jni.env->DeleteLocalRef(value);
    if (value && !failed) {
        g_observed_language.store(language);
        LT_LOGI("Observed game text language=%s", code->second);
    }
}
std::atomic<uint64_t> g_live_resource_hits{0};
std::atomic<uint64_t> g_live_resource_errors{0};
thread_local bool g_inside_resource_read = false;
pthread_mutex_t g_diagnostic_lock = PTHREAD_MUTEX_INITIALIZER;

// Only fixed native metadata calls this writer. No displayed text is accepted.
void append_native_metadata(const char *name, const char *entry) {
    std::string root(g_active_pointer);
    const auto slash = root.rfind('/');
    if (slash == std::string::npos || strlen(entry) > 2048) return;
    root.resize(slash);
    pthread_mutex_lock(&g_diagnostic_lock);
    FILE *file = fopen((root + "/" + name).c_str(), "a+");
    if (file != nullptr) {
        if (fseek(file, 0, SEEK_END) == 0) {
            long size = ftell(file);
            std::string tail;
            const long limit = !strcmp(name, "font-observe.log") ? 131072 : 32768;
            if (size >= 0 && size + static_cast<long>(strlen(entry)) + 128 > limit) {
                // Keep recent complete rows; stopping at the cap hid later game pages.
                char buffer[16384];
                if (fseek(file, std::max(0L, size - static_cast<long>(sizeof(buffer))), SEEK_SET) == 0) {
                    size_t count = fread(buffer, 1, sizeof(buffer), file);
                    tail.assign(buffer, count);
                    const auto newline = tail.find('\n');
                    tail = newline == tail.npos ? std::string{} : tail.substr(newline + 1);
                    if (ftruncate(fileno(file), 0) == 0) { rewind(file); size = 0; }
                }
            }
            if (size >= 0 && size + static_cast<long>(strlen(entry)) + 128 <= limit) {
                if (size == 0) {
                    char request[80] = {};
                    FILE *token = fopen((root + "/launch.request").c_str(), "r");
                    if (token != nullptr) { fgets(request, sizeof(request), token); fclose(token); }
                    request[strcspn(request, "\r\n")] = 0;
                    if (strlen(request) != 36 || strspn(request, "0123456789abcdef-") != 36) request[0] = 0;
                    fprintf(file, "request=%s pid=%d\n", request, getpid());
                    if (!tail.empty()) fwrite(tail.data(), 1, tail.size(), file);
                }
                fprintf(file, "%s\n", entry);
            }
        }
        fclose(file);
    }
    pthread_mutex_unlock(&g_diagnostic_lock);
}
struct NativeStartupTiming {
    const char *phase;
    int64_t started;
    static int64_t now() {
        timespec time{};
        clock_gettime(CLOCK_MONOTONIC, &time);
        return time.tv_sec * 1000LL + time.tv_nsec / 1000000;
    }
    explicit NativeStartupTiming(const char *value) : phase(value), started(now()) {}
    ~NativeStartupTiming() {
        const auto ended = now();
        char line[160];
        snprintf(line, sizeof(line), "pid=%d phase=%s atMs=%lld elapsedMs=%lld", getpid(), phase,
                 static_cast<long long>(ended), static_cast<long long>(ended - started));
        append_native_metadata("startup-timing.log", line);
    }
};
limbus_index::Table g_index;
std::shared_ptr<limbus_index::File> g_index_mapping, g_live_mapping;
std::unordered_map<std::string, std::string> g_terms;
limbus_index::Table g_contextual_index;
thread_local std::string g_ui_text_key;
thread_local std::string g_story_scene_key;
void *g_skill_text_class = nullptr;
void *g_passive_text_class = nullptr;
void *g_voice_text_class = nullptr;
void *g_ego_gift_text_class = nullptr;
void *g_ego_gift_ability_class = nullptr;
void *g_action_event_text_class = nullptr;
void *g_event_option_text_class = nullptr;
void *g_abnormality_guide_class = nullptr;
void *g_abnormality_story_class = nullptr;
void *g_rpg_dialogue_class = nullptr;
void *g_rpg_dialogue_text_class = nullptr;
void *g_buf_text_class = nullptr;
void *g_buff_ability_text_class = nullptr;
void *g_railway_buff_text_class = nullptr;
void *g_start_buff_text_class = nullptr;
void *g_battle_keyword_text_class = nullptr;
void *g_skill_tag_text_class = nullptr;
void *g_gift_category_text_class = nullptr;
void *g_character_text_class = nullptr;
void *g_scenario_model_text_class = nullptr;
std::atomic<uint64_t> g_contextual_hits{0};
// 部分人格列表会把汉化包标题中的换行压成空格或直接移除；该索引只保存由包内译文
// 推导出的原始分行，让运行时兼容不同页面，而无需硬编码任何人格名称或译文。
std::unordered_map<std::string, std::string> g_package_line_breaks;
limbus_font_proof::Catalogue g_font_catalogue;
limbus_terms::Trie g_term_trie;
limbus_index::Table g_model_fields;
bool g_configured = false;
bool g_resolver_reported = false;
bool g_probe_started = false;
bool g_hook_installed = false;
bool g_font_ready = false;
unsigned g_font_attempts = 0;
bool g_font_gc_validated = false;
thread_local bool g_inside_font_init = false;
void write_runtime_receipt(const char *state);
pthread_t g_unity_init_thread{};
void *g_tmp_font_asset = nullptr;
void *g_ui_font = nullptr;
bool g_ui_uses_system_font = true;
limbus_managed::GcApi g_gc;
limbus_managed::Registry<bool> g_translated_objects(g_gc, 262144);
limbus_managed::RecentOutputs g_recent_font_outputs;
limbus_managed::Ref g_tmp_font_root, g_body_mod_root, g_title_mod_root;
limbus_managed::Ref g_ui_font_root;
limbus_managed::Ref g_previous_ui_root;
bool is_owned_ui_face(void *face) {
    return face && (face==g_ui_font || (g_previous_ui_root && face==g_previous_ui_root->get()));
}
// Called with g_font_state_lock held. Identity survives GC safely and content
// evidence is used only for styling copies, never to veto another source.
bool remember_translated_text(void *object, const std::string &text) {
    if (!g_translated_objects.put(object, 0, true)) return false;
    g_recent_font_outputs.add(text);
    return true;
}
struct TmpComponentState {
    limbus_text_provenance::LayoutOverride<int32_t> wrapping;
    limbus_text_provenance::LayoutOverride<int32_t> overflow;
    limbus_text_provenance::LayoutOverride<float> spacing;
    limbus_text_provenance::LayoutOverride<float> line_adjustment;
    limbus_text_provenance::LayoutOverride<float> label_size;
    limbus_text_provenance::LayoutOverride<float> right_margin;
    limbus_ego_passive_width::Owned passive_width;
    limbus_ego_passive_width::Owned passive_panel_width, passive_text_width;
    limbus_text_provenance::LayoutOverride<int32_t> row_alignment;
    limbus_text_provenance::LayoutOverride<float> row_left, row_top, row_bottom;
    void *font = nullptr;
    void *shared_material = nullptr;
    limbus_managed::Ref font_root;
    limbus_managed::Ref material_root;
    limbus_font_materials::Lease converted_material;
    void *padded_material = nullptr;
    uint32_t padded_crc = 0;
    bool has_padded_crc = false;
};
limbus_managed::Registry<TmpComponentState> g_original_tmp_states(g_gc, 8192);
struct UiComponentState {
    limbus_text_provenance::LayoutOverride<int32_t> horizontal, vertical;
    void *font = nullptr;
    limbus_managed::Ref font_root;
    int32_t font_style = 0;
    bool has_font_style = false;
};
limbus_managed::Registry<UiComponentState> g_original_ui_states(g_gc, 4096);
uint64_t g_translation_hits = 0;
char g_il2cpp_path[PATH_MAX] = {};

struct Il2CppStringLayout {
    void *klass;
    void *monitor;
    int32_t length;
    uint16_t chars[1];
};

typedef int32_t (*string_length_fn)(void *);
typedef const uint16_t *(*string_chars_fn)(void *);
typedef void *(*string_new_utf16_fn)(const uint16_t *, int32_t);
typedef void *(*create_dynamic_font_fn)(void *, int32_t, const void *);
typedef void *(*create_tmp_font_fn)(void *, const void *);
typedef void *(*runtime_invoke_fn)(const void *, void *, void **, void **);
typedef void *(*object_get_class_fn)(void *);
typedef void *(*object_unbox_fn)(void *);
typedef const void *(*class_get_method_global_fn)(void *, const char *, int);
typedef void *(*il2cpp_init_fn)(const char *);
typedef void *(*dlsym_fn)(void *, const char *);
typedef void (*tmp_set_font_fn)(void *, void *, const void *);
typedef void *(*tmp_get_font_fn)(void *, const void *);
typedef void (*tmp_set_material_fn)(void *, void *, const void *);
typedef void (*tmp_set_text_fn)(void *, void *, const void *);
typedef void (*tmp_set_text_string_fn)(void *, void *, bool, const void *);
typedef void (*tmp_parse_input_fn)(void *, const void *);
typedef void *(*ruby_format_fn)(void *, void *, const void *);
ruby_format_fn g_original_ruby_format[3] = {};
void *g_ruby_text_classes[3] = {};
thread_local bool g_inside_ruby_format = false;
typedef void *(*rich_text_one_fn)(void *, const void *);
typedef void *(*rich_text_all_fn)(void *, bool, const void *);
typedef void *(*rich_text_color_fn)(void *, void *, const void *);
typedef void *(*rich_text_skill_fn)(void *, bool, bool, const void *);
rich_text_one_fn g_original_rich_text_one[3] = {};
rich_text_all_fn g_original_rich_text_all = nullptr;
rich_text_color_fn g_original_rich_text_color = nullptr;
rich_text_color_fn g_original_rich_text_event = nullptr;
rich_text_skill_fn g_original_rich_text_skill = nullptr;
tmp_parse_input_fn g_original_material_write = nullptr;
const void *g_material_writer_get_text_info = nullptr;
typedef void *(*class_get_parent_fn)(void *);
typedef const void *(*class_get_fields_fn)(void *, void **);
typedef const char *(*field_get_name_fn)(const void *);
typedef const void *(*field_get_type_fn)(const void *);
typedef void (*field_get_value_fn)(void *, const void *, void *);
typedef void (*field_set_value_fn)(void *, const void *, void *);

string_length_fn g_string_length = nullptr;
string_chars_fn g_string_chars = nullptr;
string_new_utf16_fn g_string_new_utf16 = nullptr;
create_dynamic_font_fn g_create_dynamic_font = nullptr;
create_tmp_font_fn g_create_tmp_font = nullptr;
runtime_invoke_fn g_runtime_invoke = nullptr;
object_get_class_fn g_object_get_class = nullptr;
object_unbox_fn g_object_unbox = nullptr;
void *(*g_object_new)(void *) = nullptr;
void *g_unity_font_class = nullptr;
const void *g_font_path_constructor_info = nullptr;
const void *g_font_dynamic_info = nullptr;
const void *g_font_has_character_info = nullptr;
const void *g_destroy_object_info = nullptr;
const void *g_current_thread_is_main_info = nullptr;
class_get_method_global_fn g_class_get_method = nullptr;
const void *(*g_class_get_methods)(void *, void **) = nullptr;
const char *(*g_method_get_name)(const void *) = nullptr;
uint32_t (*g_method_get_param_count)(const void *) = nullptr;
const void *(*g_method_get_param)(const void *, uint32_t) = nullptr;
tmp_set_font_fn g_tmp_set_font = nullptr;
tmp_get_font_fn g_tmp_get_font = nullptr;
tmp_set_material_fn g_original_tmp_set_shared_material = nullptr;
tmp_set_material_fn g_original_tmp_set_material = nullptr;
tmp_set_text_fn g_original_tmp_set_text = nullptr;
tmp_set_text_fn g_original_tmp_set_text_one = nullptr;
tmp_set_text_fn g_original_ui_set_text = nullptr;
tmp_set_text_fn g_original_announcer_set_description = nullptr;
const void *g_announcer_description_field = nullptr;
const void *g_object_get_instance_id_info = nullptr;
const void *g_object_is_alive_info = nullptr;
std::unordered_map<void *, int32_t> g_announcer_text_ids;
typedef void *(*choice_read_fn)(void *, void *, void *, const void *);
choice_read_fn g_original_choice_read_string = nullptr;
choice_read_fn g_original_choice_read_list = nullptr;
choice_read_fn g_original_choice_read_gift = nullptr;
tmp_set_text_fn g_original_choice_set_total = nullptr;
tmp_set_text_fn g_original_choice_set_text = nullptr;
tmp_set_text_fn g_original_notice_set_data = nullptr;
const void *g_notice_body_field = nullptr;
const void *g_notice_format_field = nullptr;
const void *g_notice_extra_fields[6] = {};
tmp_set_text_fn g_original_notice_extra[6] = {};
const void *g_notice_preferred_info = nullptr;
const void *g_notice_set_extent_info = nullptr;
void *g_notice_rect_class = nullptr;
struct NoticeTextState {
    int32_t id; std::string translated;
    std::string formatted, source;
    bool dynamic = false, body = true, mail = false;
    limbus_managed::Ref retained;
    NoticeTextState(int32_t value = 0, std::string text = {}) : id(value), translated(std::move(text)) {}
};
std::unordered_map<void *, NoticeTextState> g_notice_texts;
void prepare_notice_body(void *target);
void *translate_notice_component(void *target, void *source);
const void *g_choice_content_field = nullptr;
tmp_parse_input_fn g_original_choice_clear = nullptr;
tmp_parse_input_fn g_original_choice_disable = nullptr;
typedef void *(*choice_content_fn)(void *, void *, bool, const void *);
choice_content_fn g_original_choice_content[3] = {};
void *g_choice_result_log_class = nullptr;
const void *g_choice_result_log_field = nullptr;
const void *g_choice_button_text_field = nullptr;
const void *g_choice_button_result_field = nullptr;
typedef void (*choice_button_fn)(void *, int32_t, void *, void *, const void *);
choice_button_fn g_original_choice_button = nullptr;
struct ChoiceFlowState {
    int32_t id = 0;
    void *owner = nullptr;
    int32_t owner_id = 0;
    limbus_font_proof::FlowProof proof;
};
std::unordered_map<void *, ChoiceFlowState> g_choice_owners;
std::unordered_map<void *, ChoiceFlowState> g_choice_targets;
tmp_set_text_string_fn g_original_tmp_set_text_string = nullptr;
tmp_parse_input_fn g_original_tmp_parse_input = nullptr;
const void *g_tmp_get_text_info = nullptr;
const void *g_tmp_set_text_info = nullptr;
thread_local bool g_inside_tmp_parse = false;
std::atomic<uint64_t> g_render_translation_hits{0};
const void *g_create_dynamic_font_info = nullptr;
const void *g_create_tmp_font_info = nullptr;
const void *g_tmp_set_font_info = nullptr;
const void *g_tmp_get_font_info = nullptr;
const void *g_get_fallback_fonts_info = nullptr;
const void *g_tmp_font_get_material_info = nullptr;
const void *g_tmp_get_font_material_info = nullptr;
const void *g_get_fallback_material_info = nullptr;
const void *g_retain_fallback_material_info = nullptr;
const void *g_release_fallback_material_info = nullptr;
limbus_font_materials::Pool g_converted_font_materials(g_gc);
const void *g_tmp_get_shared_material_info = nullptr;
const void *g_tmp_set_shared_material_info = nullptr;
const void *g_tmp_get_line_spacing_info = nullptr;
const void *g_tmp_set_line_spacing_info = nullptr;
struct TmpLineSpacingBinding {
    const void *get = nullptr, *set = nullptr;
    void (*original)(void *, float, const void *) = nullptr;
};
TmpLineSpacingBinding g_tmp_line_spacing[2];
const void *g_tmp_get_font_size_info = nullptr;
const void *g_tmp_base_size_field = nullptr;
const void *g_tmp_set_font_size_info = nullptr;
const void *g_tmp_get_font_size_min_info = nullptr;
const void *g_tmp_set_font_size_min_info = nullptr;
const void *g_tmp_get_font_size_max_info = nullptr;
const void *g_tmp_set_font_size_max_info = nullptr;
const void *g_tmp_get_auto_sizing_info = nullptr;
const void *g_tmp_set_auto_sizing_info = nullptr;
const void *g_tmp_get_word_wrapping_info = nullptr;
const void *g_tmp_get_wrapping_mode_info = nullptr;
const void *g_tmp_set_wrapping_mode_info = nullptr;
const void *g_tmp_set_word_wrapping_info = nullptr;
const void *g_tmp_get_overflow_mode_info = nullptr;
const void *g_tmp_set_overflow_mode_info = nullptr;
const void *g_tmp_get_rect_transform_info = nullptr;
const void *g_ui_get_font_info = nullptr;
const void *g_ui_set_font_info = nullptr;
const void *g_ui_get_font_style_info = nullptr;
const void *g_ui_set_font_style_info = nullptr;
const void *g_ui_get_line_spacing_info = nullptr;
const void *g_ui_set_line_spacing_info = nullptr;
const void *g_ui_get_font_size_info = nullptr;
const void *g_ui_set_font_size_info = nullptr;
const void *g_ui_get_resize_min_size_info = nullptr;
const void *g_ui_set_resize_min_size_info = nullptr;
const void *g_ui_get_resize_max_size_info = nullptr;
const void *g_ui_set_resize_max_size_info = nullptr;
const void *g_ui_get_resize_best_fit_info = nullptr;
const void *g_ui_set_resize_best_fit_info = nullptr;
const void *g_ui_get_horizontal_overflow_info = nullptr;
const void *g_ui_set_horizontal_overflow_info = nullptr;
const void *g_ui_get_vertical_overflow_info = nullptr;
const void *g_ui_set_vertical_overflow_info = nullptr;
const void *g_ui_get_rect_transform_info = nullptr;
const void *g_rect_transform_get_rect_info = nullptr;
const void *g_object_get_name_info = nullptr;
const void *g_component_get_transform_info = nullptr;
const void *g_transform_get_parent_info = nullptr;
const void *g_transform_get_child_info = nullptr;
const void *g_transform_get_child_count_info = nullptr;
const void *g_component_get_component_info = nullptr;
const void *g_behaviour_get_active_info = nullptr;
const void *g_component_get_game_object_info = nullptr;
const void *g_game_object_get_active_info = nullptr;
const void *g_tmp_runtime_type = nullptr;
const void *g_content_fitter_runtime_type = nullptr;
const void *g_content_fitter_vertical_info = nullptr;
const void *g_content_fitter_horizontal_info = nullptr;
const void *g_fixed_label_preferred_info = nullptr;
const void *g_fixed_label_margin_info = nullptr;
const void *g_fixed_label_size_info = nullptr;
const void *g_click_handler_runtime_type = nullptr;
const void *g_layout_get_component_info = nullptr;
const void *g_material_get_float_info = nullptr;
const void *g_material_set_float_info = nullptr;
const void *g_material_get_texture_info = nullptr;
const void *g_material_compute_crc_info = nullptr;
const void *g_material_keyword_info = nullptr;
const void *g_font_face_info = nullptr;
const void *g_face_point_size_info = nullptr;
const void *g_face_line_height_info = nullptr, *g_face_ascent_info = nullptr;
const void *g_face_descent_info = nullptr, *g_face_scale_info = nullptr;
const void *g_font_atlas_padding_info = nullptr;
il2cpp_init_fn g_original_il2cpp_init = nullptr;
dlsym_fn g_original_unity_dlsym = nullptr;
limbus_runtime::Symbols g_il2cpp_symbols;
class_get_parent_fn g_class_get_parent = nullptr;
class_get_fields_fn g_class_get_fields = nullptr;
field_get_name_fn g_field_get_name = nullptr;
field_get_type_fn g_field_get_type = nullptr;
field_get_value_fn g_field_get_value = nullptr;
field_set_value_fn g_field_set_value = nullptr;
typedef char *(*type_get_name_owned_fn)(const void *);
typedef void (*il2cpp_free_owned_fn)(void *);
type_get_name_owned_fn g_type_get_name = nullptr;
il2cpp_free_owned_fn g_il2cpp_free = nullptr;
std::atomic<uint64_t> g_acquisition_hits{0};
std::atomic<uint64_t> g_nested_list_hits{0};
std::atomic<uint64_t> g_tmp_primary_font_switches{0};
std::atomic<uint64_t> g_ui_primary_font_switches{0};
std::atomic<uint64_t> g_layout_decisions{0};

bool append_utf8(uint32_t codepoint, std::string *output) {
    if (codepoint <= 0x7f) {
        output->push_back(static_cast<char>(codepoint));
    } else if (codepoint <= 0x7ff) {
        output->push_back(static_cast<char>(0xc0 | (codepoint >> 6)));
        output->push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else if (codepoint <= 0xffff) {
        output->push_back(static_cast<char>(0xe0 | (codepoint >> 12)));
        output->push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
        output->push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else if (codepoint <= 0x10ffff) {
        output->push_back(static_cast<char>(0xf0 | (codepoint >> 18)));
        output->push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3f)));
        output->push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
        output->push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else {
        return false;
    }
    return true;
}

bool utf16_to_utf8(const uint16_t *input, int32_t length, std::string *output) {
    if (input == nullptr || length < 0) return false;
    output->clear();
    output->reserve(static_cast<size_t>(length));
    for (int32_t i = 0; i < length; ++i) {
        uint32_t codepoint = input[i];
        if (codepoint >= 0xd800 && codepoint <= 0xdbff) {
            if (++i >= length || input[i] < 0xdc00 || input[i] > 0xdfff) return false;
            codepoint = 0x10000 + ((codepoint - 0xd800) << 10) + (input[i] - 0xdc00);
        } else if (codepoint >= 0xdc00 && codepoint <= 0xdfff) {
            return false;
        }
        if (!append_utf8(codepoint, output)) return false;
    }
    return true;
}

bool utf8_to_utf16(const std::string &input, std::u16string *output) {
    output->clear();
    for (size_t i = 0; i < input.size();) {
        unsigned char first = static_cast<unsigned char>(input[i++]);
        uint32_t codepoint = 0;
        int continuation = 0;
        if (first <= 0x7f) codepoint = first;
        else if ((first & 0xe0) == 0xc0) { codepoint = first & 0x1f; continuation = 1; }
        else if ((first & 0xf0) == 0xe0) { codepoint = first & 0x0f; continuation = 2; }
        else if ((first & 0xf8) == 0xf0) { codepoint = first & 0x07; continuation = 3; }
        else return false;
        if (i + continuation > input.size()) return false;
        for (int j = 0; j < continuation; ++j) {
            unsigned char next = static_cast<unsigned char>(input[i++]);
            if ((next & 0xc0) != 0x80) return false;
            codepoint = (codepoint << 6) | (next & 0x3f);
        }
        if ((continuation == 1 && codepoint < 0x80) ||
            (continuation == 2 && codepoint < 0x800) ||
            (continuation == 3 && codepoint < 0x10000) ||
            codepoint > 0x10ffff || (codepoint >= 0xd800 && codepoint <= 0xdfff)) return false;
        if (codepoint <= 0xffff) {
            output->push_back(static_cast<char16_t>(codepoint));
        } else {
            codepoint -= 0x10000;
            output->push_back(static_cast<char16_t>(0xd800 + (codepoint >> 10)));
            output->push_back(static_cast<char16_t>(0xdc00 + (codepoint & 0x3ff)));
        }
    }
    return true;
}

bool is_usable_display_text(const std::string &value) {
    std::u16string utf16;
    if (value.empty() || !utf8_to_utf16(value, &utf16)) return false;
    for (char16_t character : utf16) {
        // U+FFFD 与非法控制字符都说明资源在进入索引前已经损坏。
        // 保持日文原文比继续渲染方框、不可见控制符或乱码更安全。
        if (character == 0xfffd ||
            (character < 0x20 && character != u'\n' && character != u'\r' &&
             character != u'\t') ||
            (character >= 0x7f && character <= 0x9f)) {
            return false;
        }
    }
    return true;
}

bool contains_japanese_kana(const std::string &value) {
    std::u16string utf16;
    if (!utf8_to_utf16(value, &utf16)) return false;
    return std::any_of(utf16.begin(), utf16.end(), [](char16_t character) {
        // 覆盖平假名、片假名、片假名扩展与半角片假名。日文汉字与中文共用码位，
        // 不能单凭汉字判定，否则会误伤“振動 -> 震颤”一类合法术语。
        return (character >= 0x3040 && character <= 0x30ff) ||
               (character >= 0x31f0 && character <= 0x31ff) ||
               (character >= 0xff66 && character <= 0xff9f);
    });
}

void *new_managed_string(const std::string &value) {
    std::u16string utf16;
    if (g_string_new_utf16 == nullptr || !utf8_to_utf16(value, &utf16)) return nullptr;
    return g_string_new_utf16(reinterpret_cast<const uint16_t *>(utf16.data()),
                              static_cast<int32_t>(utf16.size()));
}

void rebuild_term_trie() {
    g_term_trie.clear();
    std::vector<limbus_terms::Trie::Value> values;
    values.reserve(g_terms.size());
    for (const auto &entry : g_terms) {
        if (!is_usable_display_text(entry.first) ||
            !is_usable_display_text(entry.second) ||
            limbus_font_proof::numeric_display(entry.first) ||
            entry.first == entry.second) {
            continue;
        }
        values.emplace_back(&entry.first, &entry.second);
    }
    if (!g_term_trie.build(std::move(values))) LT_LOGW("Unable to build bounded term index");
}

bool translate_embedded_terms(const std::string &source, std::string *output) {
    if (g_term_trie.size() <= 1) return false;
    output->clear();
    output->reserve(source.size());
    bool changed = false;
    std::string unmatched;
    for (size_t offset = 0; offset < source.size();) {
        // TMP rich-text markup is control data, not display text.  In
        // particular, an ASCII term such as "or" must never rewrite the tail
        // of <color> into <col或>, which makes TMP display the broken tag.
        size_t tag_end = limbus_rich_text::protected_end(source, offset);
        if (tag_end > offset) {
            output->append(source, offset, tag_end - offset);
            offset = tag_end;
            continue;
        }
        uint32_t node = 0;
        size_t best_end = offset;
        const std::string *best_source = nullptr;
        const std::string *best = nullptr;
        for (size_t cursor = offset; cursor < source.size(); ++cursor) {
            unsigned char byte = static_cast<unsigned char>(source[cursor]);
            const uint32_t child = g_term_trie.child(node, byte);
            if (child == limbus_terms::Trie::missing) break;
            node = child;
            if (const auto *value = g_term_trie.value(node)) {
                best_source = value->source;
                best = value->translation;
                best_end = cursor + 1;
            }
        }
        if (best != nullptr && best_source != nullptr) {
            // “呼吸 -> 呼吸法”“以上 -> 或以上”这类包内正式词条必须保留。
            // 若当前命中本来就位于完整译文内部，则跳过，保证对象获取层与 TMP 层
            // 多次经过同一字符串时不会不断追加前后缀。
            size_t translated_offset = best->find(*best_source);
            bool already_translated = false;
            while (translated_offset != std::string::npos) {
                if (offset >= translated_offset) {
                    size_t translated_start = offset - translated_offset;
                    if (source.compare(translated_start, best->size(), *best) == 0) {
                        already_translated = true;
                        break;
                    }
                }
                translated_offset = best->find(*best_source, translated_offset + 1);
            }
            if (already_translated) {
                best = nullptr;
                best_source = nullptr;
            }
        }
        if (best != nullptr) {
            auto is_ascii_word_byte = [](unsigned char byte) {
                return (byte >= '0' && byte <= '9') ||
                       (byte >= 'A' && byte <= 'Z') ||
                       (byte >= 'a' && byte <= 'z') || byte == '_';
            };
            // A verified name can contain spaces ("Rupture Count"). Check its
            // outer word boundaries independently, including mixed-script names.
            if ((is_ascii_word_byte(static_cast<unsigned char>(source[offset])) &&
                  offset > 0 && is_ascii_word_byte(
                        static_cast<unsigned char>(source[offset - 1]))) ||
                (is_ascii_word_byte(static_cast<unsigned char>(source[best_end - 1])) &&
                  best_end < source.size() && is_ascii_word_byte(
                        static_cast<unsigned char>(source[best_end])))) {
                best = nullptr;
            }
        }
        if (best != nullptr) {
            output->append(*best);
            offset = best_end;
            changed = true;
        } else {
            unmatched.push_back(source[offset]);
            output->push_back(source[offset++]);
        }
    }
    // 短术语只作为格式化后文本的补充通道。若替换后仍残留假名，说明当前文本
    // 只命中了局部词条；拒绝输出半中文半日文的碎片，等待完整映射或后续词表覆盖。
    std::u16string remaining;
    const bool unreadable = changed && !utf8_to_utf16(unmatched, &remaining);
    const bool foreign_words = std::any_of(remaining.begin(), remaining.end(), [](char16_t c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
            (c >= 0xac00 && c <= 0xd7af) || (c >= 0x1100 && c <= 0x11ff) || (c >= 0x3130 && c <= 0x318f);
    });
    if (changed && (unreadable || foreign_words || (contains_japanese_kana(source) && contains_japanese_kana(*output)))) {
        output->clear();
        return false;
    }
    return changed;
}

bool strip_line_height_tags(const std::string &source, std::string *output) {
    output->clear();
    output->reserve(source.size());
    bool changed = false;
    for (size_t offset = 0; offset < source.size();) {
        if (source.compare(offset, 13, "<line-height=") == 0) {
            size_t end = source.find('>', offset + 13);
            if (end != std::string::npos) {
                offset = end + 1;
                changed = true;
                continue;
            }
        }
        output->push_back(source[offset++]);
    }
    return changed;
}

std::string apply_dante_line_height(const std::string &translation) {
    std::string output;
    output.reserve(translation.size() + 64);
    for (size_t offset = 0; offset < translation.size(); ++offset) {
        if (translation[offset] != '\n') {
            output.push_back(translation[offset]);
            continue;
        }
        output += "<line-height=170%>\n";
        if (offset + 1 < translation.size() && translation[offset + 1] == '-') {
            output.push_back('-');
            output += "<line-height=100%>";
            ++offset;
        } else {
            output += "<line-height=100%>";
        }
    }
    return output;
}

bool ensure_tmp_font();

bool is_fresh_live_skill_merge(const std::string &id, const char *field,
                               const std::string &source, std::string_view model) {
    if (!g_live_resources || !g_fresh_skill_merge_bridge_method ||
        !g_live_resource_hits.load(std::memory_order_relaxed) ||
        !limbus_legacy_keywords::status_model_field(id, field) || id.size() > 256 ||
        source.find('[') == std::string::npos ||
        source.size() > limbus_legacy_keywords::max_fresh_status_proof_bytes ||
        model.empty() || model.size() > limbus_legacy_keywords::max_fresh_status_proof_bytes || source == model) return false;
    LimbusResourceJniScope jni;
    if (!jni.valid()) return false;
    auto *env = jni.env;
    auto to_java = [&](std::string_view value) -> jstring {
        std::u16string utf16;
        if (env->ExceptionCheck() || !utf8_to_utf16(std::string(value), &utf16) || utf16.empty()) return nullptr;
        return env->NewString(reinterpret_cast<const jchar *>(utf16.data()), static_cast<jsize>(utf16.size()));
    };
    auto scope_arg = to_java(id);
    auto source_arg = to_java(source);
    auto model_arg = to_java(model);
    auto field_arg = to_java(field);
    if (!scope_arg || !source_arg || !model_arg || !field_arg || env->ExceptionCheck()) return false;
    const auto proved = env->CallStaticBooleanMethod(nativeEngineClass, g_fresh_skill_merge_bridge_method,
                                                     scope_arg, source_arg, model_arg, field_arg);
    return !env->ExceptionCheck() && proved == JNI_TRUE;
}

std::string prove_live_skill_original(const std::string &id, const char *field,
                                      const std::string &source, std::string_view model) {
    if (!g_live_resources || !g_skill_proof_bridge_method || !limbus_legacy_keywords::status_model_field(id, field) ||
        id.size() > 256 ||
        source.empty() || source.size() > limbus_legacy_keywords::max_skill_proof_bytes ||
        model.empty() || model.size() > limbus_legacy_keywords::max_skill_proof_bytes ||
        model == source) return {};
    const auto expected = limbus_legacy_keywords::expected_live_original(
        id,field,source,std::string(model),g_model_fields);
    if (expected.empty()) return {};
    LimbusResourceJniScope jni;
    if (!jni.valid()) return {};
    auto *env = jni.env;
    auto to_java = [&](const std::string &value) -> jstring {
        std::u16string utf16;
        if (env->ExceptionCheck() || !utf8_to_utf16(value,&utf16) || utf16.empty()) return nullptr;
        return env->NewString(reinterpret_cast<const jchar *>(utf16.data()), static_cast<jsize>(utf16.size()));
    };
    const auto scope_arg = to_java(id);
    const auto original_arg = to_java(source);
    const auto model_arg = to_java(std::string(model));
    const auto field_arg = to_java(field);
    if (!scope_arg || !original_arg || !model_arg || !field_arg || env->ExceptionCheck()) return {};
    const auto result = static_cast<jstring>(env->CallStaticObjectMethod(nativeEngineClass,
        g_skill_proof_bridge_method, scope_arg, original_arg, model_arg, field_arg));
    if (!result || env->ExceptionCheck()) return {};
    const auto length = env->GetStringLength(result);
    if (length <= 0 || static_cast<std::size_t>(length) > limbus_legacy_keywords::max_skill_proof_bytes) return {};
    const auto *chars = env->GetStringChars(result, nullptr);
    if (!chars) return {};
    std::string candidate;
    const bool decoded = utf16_to_utf8(reinterpret_cast<const uint16_t *>(chars), length, &candidate);
    env->ReleaseStringChars(result, chars);
    // The runtime must still see the exact current-release witness. Neither
    // a stale/missing witness nor a callback's unverified result can win.
    return decoded && candidate.size() <= limbus_legacy_keywords::max_skill_proof_bytes &&
        limbus_legacy_keywords::matches_live_original(candidate,expected) ?
        candidate : std::string{};
}

void *translate_managed_string(void *managed_text, const std::string &stable_id = {},
                               const char *display_field = nullptr) {
    if (managed_text == nullptr || g_string_length == nullptr || g_string_chars == nullptr) {
        return managed_text;
    }
    int32_t length = g_string_length(managed_text);
    std::string source;
    if (length < 0 || length > 1024 * 1024 ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &source)) {
        return managed_text;
    }
    // A previously produced translation can cross multiple setters and render
    // passes. Preserve that exact result instead of applying another term pass.
    pthread_mutex_lock(&g_font_state_lock);
    bool already_translated = g_translated_objects.find(managed_text) != nullptr;
    pthread_mutex_unlock(&g_font_state_lock);
    const bool scoped_ui = stable_id.empty() && display_field == nullptr && !g_ui_text_key.empty();
    const std::string &context_id = scoped_ui ? g_ui_text_key : stable_id;
    const char *context_field = scoped_ui ? "content" : display_field;
    // Typed models and scoped loaders use the same released identity, including
    // before a complete source-language index can be built.
    auto model = context_id.empty() || !context_field ? g_model_fields.end() :
            g_model_fields.find(context_id + '\x1f' + context_field);
    auto paired_skill = limbus_legacy_keywords::proved_skill_pair(context_id, context_field, source,
            g_contextual_index, g_model_fields, g_live_resources);
    bool cached_skill_proved = false;
    if (g_live_resources && paired_skill.empty() && model != g_model_fields.end() && model->second == source) {
        paired_skill = limbus_legacy_keywords::proved_cached_skill(context_id,context_field,source,
                g_contextual_index,g_model_fields);
        cached_skill_proved = !paired_skill.empty();
    }
    const bool current_live_witness = g_live_resources && model != g_model_fields.end() &&
            (limbus_legacy_keywords::is_proved_live_skill(context_id, context_field, source, g_model_fields) ||
             limbus_legacy_keywords::is_proved_indexed_status_output(context_id, context_field, source,
                 g_contextual_index, g_model_fields));
    const bool fresh_skill_merge = paired_skill.empty() && !current_live_witness &&
            model != g_model_fields.end() && is_fresh_live_skill_merge(context_id, context_field, source, model->second);
    bool live_original_proved = false;
    if (paired_skill.empty() && !fresh_skill_merge && !current_live_witness &&
        model != g_model_fields.end() && !already_translated) {
        paired_skill = prove_live_skill_original(context_id,context_field,source,model->second);
        live_original_proved = !paired_skill.empty();
    }
    if (already_translated && model == g_model_fields.end() && paired_skill.empty()) return managed_text;
    auto match = g_index.find(source);
    std::string translated;
    auto context = context_id.empty() || context_field == nullptr ? g_contextual_index.end() :
            g_contextual_index.find(context_id + '\x1f' + context_field + '\x1f' + source);
    if (context == g_contextual_index.end() && context_field != nullptr) {
        const auto scene = limbus_text_provenance::story_parent_key(context_id);
        if (!scene.empty()) context = g_contextual_index.find(scene + '\x1f' + context_field + '\x1f' + source);
    }
    // Copies of released Chinese strings are stable independent of lookup order.
    // Compiler contexts disambiguate original JP fields that share those bytes.
    if (paired_skill.empty() && model == g_model_fields.end() && (g_live_resources || context == g_contextual_index.end())) {
        pthread_mutex_lock(&g_font_state_lock);
        bool released_output = g_recent_font_outputs.contains(source) || g_font_catalogue.contains(source);
        pthread_mutex_unlock(&g_font_state_lock);
        if (released_output) return managed_text;
    }
    // An unscoped numeric UI value is data, not a global glossary label. In
    // particular, a floor-name rule must never turn a timer's :30 into :30层.
    if (model == g_model_fields.end() && context == g_contextual_index.end() &&
        limbus_font_proof::numeric_display(source)) return managed_text;
    // Anonymous one-line route samples: each path logs at most once per process.
    if (limbus_legacy_keywords::status_model_field(context_id, context_field)) {
        static std::atomic<bool> live_seen{false}, paired_seen{false}, witness_only_seen{false};
        if (fresh_skill_merge) {
            static std::atomic<bool> fresh_seen{false};
            if (!fresh_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=fresh_verified_resource_merge");
        } else if (current_live_witness) {
            if (!live_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=live_enriched_input");
        } else if (live_original_proved) {
            static std::atomic<bool> original_seen{false};
            if (!original_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=live_original_validated");
        } else if (cached_skill_proved) {
            static std::atomic<bool> cached_seen{false};
            if (!cached_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=exact_cached_release");
        } else if (!paired_skill.empty()) {
            if (!paired_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=exact_paired_source");
        } else if (g_live_resources && g_model_fields.count("@legacy-skill-proof:" + context_id + '\x1f' + context_field)) {
            if (!witness_only_seen.exchange(true, std::memory_order_relaxed))
                append_native_metadata("font-state.log", "legacy_skill_route=witness_without_proved_input");
        }
    }
    if (current_live_witness || fresh_skill_merge) {
        translated = source;
    } else if (!paired_skill.empty()) {
        translated = paired_skill;
    } else if (context != g_contextual_index.end() && context_id.compare(0,7,"@story:")==0) {
        // The same numeric ID can be shared by two lines (or by a missing
        // OriginalId and line zero). The matched source is the stronger key.
        translated = context->second;
    } else if (model != g_model_fields.end()) {
        translated = model->second;
    } else if (context != g_contextual_index.end()) {
        translated = context->second;
        uint64_t hits = g_contextual_hits.fetch_add(1, std::memory_order_relaxed) + 1;
        if (hits == 1 || hits % 100 == 0) {
            LT_LOGI("Contextual translation hits=%llu", static_cast<unsigned long long>(hits));
        }
    } else if (limbus_legacy_keywords::skill_coin_summary(context_id, context_field)) {
        // Missing scoped summary evidence cannot borrow an unrelated glossary
        // value or summary with equal text.
        return managed_text;
    } else if (match != g_index.end()) {
        translated = match->second;
    } else {
        std::string normalized;
        bool line_height_normalized = strip_line_height_tags(source, &normalized);
        if (line_height_normalized) {
            match = g_index.find(normalized);
        }
        if (line_height_normalized && match != g_index.end()) {
            translated = apply_dante_line_height(std::string(match->second));
        } else if (!translate_embedded_terms(source, &translated)) {
            return managed_text;
        }
    }
    if (!fresh_skill_merge) translated = limbus_legacy_keywords::restore(source, translated, context_field, g_model_fields);
    if (!is_usable_display_text(translated)) return managed_text;
    if (translated == source) {
        // Live JSON merging may already have restored these exact tokens. Keep
        // font provenance for this proved field when its formatter runs next.
        if(model!=g_model_fields.end()&&translated!=std::string(model->second)&&ensure_tmp_font()) {
            pthread_mutex_lock(&g_font_state_lock);
            remember_translated_text(managed_text,translated);
            pthread_mutex_unlock(&g_font_state_lock);
        }
        return managed_text;
    }
    if (!ensure_tmp_font()) return managed_text;
    void *replacement = new_managed_string(translated);
    if (replacement != nullptr) {
        pthread_mutex_lock(&g_font_state_lock);
        // 只登记接管层确实生成过的完整译文，不能按“含非 ASCII”泛化为中文主字体。
        bool retained = remember_translated_text(replacement, translated);
        pthread_mutex_unlock(&g_font_state_lock);
        if (!retained) return managed_text;
        uint64_t hits = g_acquisition_hits.fetch_add(1, std::memory_order_relaxed) + 1;
        if (hits == 1 || hits % 500 == 0) {
            LT_LOGI("Text acquisition translation hits=%llu",
                    static_cast<unsigned long long>(hits));
        }
    }
    return replacement == nullptr ? managed_text : replacement;
}

bool is_translated_managed_string(void *managed_text) {
    if (managed_text == nullptr || g_string_length == nullptr || g_string_chars == nullptr) {
        return false;
    }
    int32_t length = g_string_length(managed_text);
    std::string text;
    if (length < 0 || length > 1024 * 1024 ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &text)) {
        return false;
    }
    pthread_mutex_lock(&g_font_state_lock);
    bool translated = g_translated_objects.find(managed_text) != nullptr ||
            g_recent_font_outputs.contains(text);
    if (!translated) translated = g_font_catalogue.contains(text);
    if (!translated) translated = limbus_font_proof::complete_paragraphs(text, [](const std::string &part) {
        return g_recent_font_outputs.contains(part) || g_font_catalogue.contains_atomic(part);
    });
    pthread_mutex_unlock(&g_font_state_lock);
    return translated;
}

bool is_display_string_field(const char *name) {
    if (name == nullptr) return false;
    static const char *const fields[] = {
            "content", "dialog", "dlg", "teller", "name", "nameWithTitle",
            "desc", "description", "title", "summary", "flavor", "place",
            "shortName", "abName", "simpleDesc", "successDesc", "failureDesc",
            "message", "messageDesc", "result", "text", "subText", "mainText",
            "rawDesc", "acquisitionMethod", "skinItemTitle", "skinItemDesc",
            "oneLineTitle", "nickName", "longName", "specialName",
            "abnormalityName", "panicName", "behaveDesc", "eventDesc", "prevDesc",
            "subDesc", "panicDescription", "lowMoraleDescription", "codeName", "clue",
            "sentence", "story", "openCondition", "openConditionNumber",
            "relatedChapterText", "askLevelUp", "company", "area", "chapter",
            "chapterNumber", "chaptertitle", "parttitle", "timeline", "teacher",
            "add", "min", "variation", "variation2", "speaker", "displayName", "statText",
            "goalDescription1", "goalDescription2", "goalDescription3",
            "goalDescription4", "goalDescription5", "goalDescription6",
            "goalDescription7", "goalDescription8"
    };
    for (const char *field : fields) {
        if (strcmp(name, field) == 0) return true;
    }
    return false;
}

// Read identity through IL2CPP metadata. No guessed offsets, resource-wide id
// replacement, or guessed layout: a match also requires field and full source.
std::string read_text_object_id(void *instance, const char *identity_name = "id") {
    for (void *klass = g_object_get_class(instance); klass != nullptr;
         klass = g_class_get_parent(klass)) {
        void *iterator = nullptr;
        const void *field = nullptr;
        while ((field = g_class_get_fields(klass, &iterator)) != nullptr) {
            const char *name = g_field_get_name(field);
            if (name == nullptr || strcmp(name, identity_name) != 0) continue;
            char *type = g_type_get_name(g_field_get_type(field));
            std::string id;
            if (type != nullptr && strcmp(type, "System.String") == 0) {
                void *value = nullptr;
                g_field_get_value(instance, field, &value);
                int32_t length = value == nullptr ? 0 : g_string_length(value);
                if (length > 0 && length <= 256) {
                    utf16_to_utf8(g_string_chars(value), length, &id);
                }
            } else if (type != nullptr && strcmp(type, "System.Int32") == 0) {
                int32_t value = 0;
                g_field_get_value(instance, field, &value);
                id = std::to_string(value);
            } else if (type != nullptr && strcmp(type, "System.Int64") == 0) {
                int64_t value = 0;
                g_field_get_value(instance, field, &value);
                id = std::to_string(value);
            }
            if (type != nullptr) g_il2cpp_free(type);
            if (std::any_of(id.begin(), id.end(), [](unsigned char c) { return c < 32; })) id.clear();
            return id;
        }
    }
    return {};
}

const void *find_collection_method(void *klass, const char *name,
                                   std::initializer_list<const char *> parameters) {
    if (g_class_get_methods == nullptr || g_method_get_name == nullptr ||
        g_method_get_param_count == nullptr || g_method_get_param == nullptr) return nullptr;
    for (; klass != nullptr; klass = g_class_get_parent(klass)) {
        void *iterator = nullptr;
        while (const void *method = g_class_get_methods(klass, &iterator)) {
            const char *actual_name = g_method_get_name(method);
            if (actual_name == nullptr || strcmp(actual_name, name) != 0 ||
                g_method_get_param_count(method) != parameters.size()) continue;
            bool matches = true;
            uint32_t index = 0;
            for (const char *expected : parameters) {
                char *actual = g_type_get_name(g_method_get_param(method, index++));
                matches &= actual != nullptr && strcmp(actual, expected) == 0;
                if (actual != nullptr) g_il2cpp_free(actual);
            }
            if (matches) return method;
        }
    }
    return nullptr;
}

struct StringCollectionMethods {
    const void *count = nullptr;
    const void *get = nullptr;
    const void *set = nullptr;
};
// Text-data formatters can also run on loading workers. Keep their two known
// collection types per thread rather than sharing a mutable metadata cache.
thread_local std::unordered_map<void *, StringCollectionMethods> g_string_collection_methods;
std::atomic<uint64_t> g_string_collection_hits{0};

void translate_display_string_collection(void *collection, bool array, const std::string &stable_id,
                                         const char *display_field, std::vector<std::string> *translated_fields) {
    if (collection == nullptr || g_runtime_invoke == nullptr || g_object_unbox == nullptr) return;
    void *klass = g_object_get_class(collection);
    auto found = g_string_collection_methods.find(klass);
    if (found == g_string_collection_methods.end()) {
        StringCollectionMethods methods;
        methods.count = find_collection_method(klass, array ? "get_Length" : "get_Count", {});
        methods.get = find_collection_method(klass, array ? "GetValue" : "get_Item", {"System.Int32"});
        methods.set = array ? find_collection_method(klass, "SetValue", {"System.Object", "System.Int32"}) :
                find_collection_method(klass, "set_Item", {"System.Int32", "System.String"});
        found = g_string_collection_methods.emplace(klass, methods).first;
    }
    const auto methods = found->second;
    if (methods.count == nullptr || methods.get == nullptr || methods.set == nullptr) return;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(methods.count, collection, nullptr, &exception);
    int32_t *count_value = exception == nullptr && boxed != nullptr ?
            static_cast<int32_t *>(g_object_unbox(boxed)) : nullptr;
    const int32_t count = count_value == nullptr ? 0 : *count_value;
    if (count < 0 || count > 512) return;
    for (int32_t index = 0; index < count; ++index) {
        void *get_args[] = {&index};
        exception = nullptr;
        void *source = g_runtime_invoke(methods.get, collection, get_args, &exception);
        if (exception != nullptr || source == nullptr) continue;
        void *translated = translate_managed_string(source, stable_id, display_field);
        if (translated != source) {
            void *set_args[] = {array ? translated : static_cast<void *>(&index),
                               array ? static_cast<void *>(&index) : translated};
            g_runtime_invoke(methods.set, collection, set_args, &exception);
            if (exception != nullptr) continue;
            uint64_t hits = g_string_collection_hits.fetch_add(1, std::memory_order_relaxed) + 1;
            if (hits == 1 || hits % 250 == 0) LT_LOGI("Display string collection translations=%llu field=%s",
                    static_cast<unsigned long long>(hits), display_field);
        }
        if (translated_fields != nullptr && translated_fields->size() < 64 &&
            is_translated_managed_string(translated)) {
            int32_t length = g_string_length(translated);
            std::string text;
            if (length > 0 && length <= 4096 && utf16_to_utf8(g_string_chars(translated), length, &text))
                translated_fields->push_back(std::move(text));
        }
    }
}

std::unordered_map<void *, const void *> g_localized_validators;
bool missing_localized_model(void *instance) {
    if (!instance || !g_object_get_class || !g_runtime_invoke || !g_object_unbox) return false;
    const auto binding = g_localized_validators.find(g_object_get_class(instance));
    if (binding == g_localized_validators.end()) return false;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(binding->second, instance, nullptr, &exception);
    const auto value = boxed && !exception ? static_cast<bool *>(g_object_unbox(boxed)) : nullptr;
    return !value || !*value;
}

std::string localized_model_context(void *instance, const std::string &id);

// A character's voice model can be deserialized before its localized JSON
// becomes visible. The key comes from this exact model; never match phrases.
void *voice_line(const std::string &id) {
    if(id.empty()||id.size()>128||!nativeEngineClass||!g_string_new_utf16||
       id.find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789-")!=id.npos)return nullptr;
    LimbusResourceJniScope jni;
    if(!jni.valid())return nullptr;
    auto env=jni.env;
    auto bridge=env->GetStaticMethodID(nativeEngineClass,"resolveLimbusModResource",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    if(!bridge||env->ExceptionCheck())return nullptr;
    auto key=env->NewStringUTF(id.c_str()),kind=env->NewStringUTF("skin-dialogue");
    if(!key||!kind)return nullptr;
    auto value=static_cast<jstring>(env->CallStaticObjectMethod(nativeEngineClass,bridge,key,kind));
    if(!value||env->ExceptionCheck())return nullptr;
    int size=env->GetStringLength(value);
    if(size<1||size>4096)return nullptr;
    auto chars=env->GetStringChars(value,nullptr);if(!chars)return nullptr;
    auto line=g_string_new_utf16(reinterpret_cast<const uint16_t *>(chars),size);
    env->ReleaseStringChars(value,chars);
    if(line){
        static std::atomic<unsigned> shown{0};
        if(shown.fetch_add(1)<3)__android_log_print(ANDROID_LOG_INFO,"BybusMods","voice dialogue selected");
    }
    return line;
}
void translate_object_string_fields(void *instance, bool story_dialog = false,
                                    std::vector<std::string> *translated_fields = nullptr,
                                    const std::string &object_context = {}) {
    if (instance == nullptr || missing_localized_model(instance) || g_object_get_class == nullptr || g_class_get_parent == nullptr ||
        g_class_get_fields == nullptr || g_field_get_name == nullptr ||
        g_field_get_type == nullptr || g_field_get_value == nullptr ||
        g_field_set_value == nullptr || g_type_get_name == nullptr || g_il2cpp_free == nullptr) {
        return;
    }
    const bool has_scopes = !g_contextual_index.empty() || !g_model_fields.empty();
    std::string stable_id = !object_context.empty() ? object_context : !has_scopes ? std::string() :
            read_text_object_id(instance, story_dialog ? "OriginalId" : "id");
    if (story_dialog && !g_story_scene_key.empty()) {
        const auto scoped = limbus_text_provenance::story_dialog_key(g_story_scene_key, stable_id);
        stable_id = scoped.empty() ? g_story_scene_key : scoped;
    }
    if (!story_dialog && stable_id.empty() && has_scopes) {
        stable_id = read_text_object_id(instance, "key");
    }
    if (!story_dialog && object_context.empty() && !stable_id.empty()) {
        void *klass = g_object_get_class(instance);
        if (g_buf_text_class && klass == g_buf_text_class) stable_id = "@buf:" + stable_id;
        // Resolve templates before the game's formatter substitutes numbers or
        // keyword names. A formatted sentence no longer has a stable source key.
        else if (g_buff_ability_text_class && klass == g_buff_ability_text_class)
            stable_id = "@buff-ability:" + stable_id;
        else if (g_start_buff_text_class && klass == g_start_buff_text_class)
            stable_id = "@start-buff:" + stable_id;
        else if (g_railway_buff_text_class && klass == g_railway_buff_text_class)
            stable_id = "@railway-buff:" + stable_id;
        else if (g_battle_keyword_text_class && klass == g_battle_keyword_text_class)
            stable_id = "@battle-keyword:" + stable_id;
        else if (g_skill_tag_text_class && klass == g_skill_tag_text_class)
            stable_id = "@skill-tag:" + stable_id;
        else if (g_gift_category_text_class && klass == g_gift_category_text_class)
            stable_id = "@gift-category:" + stable_id;
        else if (g_character_text_class && klass == g_character_text_class)
            stable_id = "@character:" + stable_id;
        else if (g_scenario_model_text_class && klass == g_scenario_model_text_class)
            stable_id = "@scenario-model:" + stable_id;
        else {
            const auto context = localized_model_context(instance, stable_id);
            if (!context.empty()) stable_id = context;
        }
    }
    for (void *klass = g_object_get_class(instance); klass != nullptr;
         klass = g_class_get_parent(klass)) {
        void *iterator = nullptr;
        const void *field = nullptr;
        while ((field = g_class_get_fields(klass, &iterator)) != nullptr) {
            const char *field_name = g_field_get_name(field);
            const char *display_name = field_name;
            if (story_dialog) {
                display_name = field_name == nullptr ? nullptr :
                    strcmp(field_name, "Content") == 0 ? "content" :
                    strcmp(field_name, "Title") == 0 ? "title" :
                    strcmp(field_name, "Teller") == 0 ? "teller" :
                    strcmp(field_name, "Place") == 0 ? "place" : nullptr;
            }
            if (!is_display_string_field(display_name)) continue;
            char *type_name = g_type_get_name(g_field_get_type(field));
            bool is_string = type_name != nullptr && strcmp(type_name, "System.String") == 0;
            bool array_field = strcmp(display_name, "successDesc") == 0 ||
                    strcmp(display_name, "failureDesc") == 0 || strcmp(display_name, "result") == 0;
            bool is_array = type_name != nullptr && strcmp(type_name, "System.String[]") == 0;
            bool is_list = type_name != nullptr && (strcmp(type_name, "System.Collections.Generic.List<System.String>") == 0 ||
                    strcmp(type_name, "System.Collections.Generic.List`1<System.String>") == 0);
            if (type_name != nullptr) g_il2cpp_free(type_name);
            if (array_field && (is_array || is_list)) {
                void *collection = nullptr;
                g_field_get_value(instance, field, &collection);
                translate_display_string_collection(collection, is_array, stable_id, display_name, translated_fields);
                continue;
            }
            if (!is_string) continue;
            void *value = nullptr;
            g_field_get_value(instance, field, &value);
            void *replacement = nullptr;
            if(g_voice_text_class&&g_object_get_class(instance)==g_voice_text_class&&
               strcmp(display_name,"dlg")==0&&limbus_mods::active()) {
                replacement=voice_line(stable_id);
            }
            if(!replacement)replacement=translate_managed_string(value, stable_id, display_name);
            if (replacement != value) g_field_set_value(instance, field, replacement);
            if (translated_fields != nullptr && translated_fields->size() < 64 &&
                replacement != nullptr && is_translated_managed_string(replacement)) {
                int32_t length = g_string_length(replacement);
                std::string text;
                if (length > 0 && length <= 4096 &&
                    utf16_to_utf8(g_string_chars(replacement), length, &text)) {
                    translated_fields->push_back(std::move(text));
                }
            }
        }
    }
}

typedef void (*story_dialog_ctor_fn)(void *, int32_t, int32_t, void *, void *, float, const void *);
bool font_observation_requested();
bool is_unity_main_thread();
void observe_story_acquisition(const std::string &identity,int language) {
    static unsigned count=0;
    if(count>=64||!is_unity_main_thread()||!font_observation_requested()||identity.empty()||identity.size()>96)return;
    for(unsigned char c:identity)if(!((c>='A'&&c<='Z')||(c>='a'&&c<='z')||(c>='0'&&c<='9')||c=='_'||c=='-'))return;
    ++count;
    append_native_metadata("story-acquisition.log",("scenario="+identity+" language="+std::to_string(language)).c_str());
}
typedef void *(*story_scenario_fn)(void *, void *, int32_t, const void *);
story_scenario_fn g_original_story_scenario = nullptr;
void *replacement_story_scenario(void *instance, void *scenario_id, int32_t language, const void *method) {
    std::string identity;
    const int32_t length = scenario_id && g_string_length ? g_string_length(scenario_id) : 0;
    if (length > 0 && length <= 120 && g_string_chars)
        utf16_to_utf8(g_string_chars(scenario_id), length, &identity);
    limbus_text_provenance::ScopedTextKey scope(g_story_scene_key,
            limbus_text_provenance::story_scene_key(identity));
    observe_story_acquisition(identity,language);
    return g_original_story_scenario(instance, scenario_id, language, method);
}
story_dialog_ctor_fn g_original_story_dialog_ctor = nullptr;
std::atomic<uint64_t> g_story_dialog_hits{0};

void replacement_story_dialog_ctor(void *instance, int32_t arg0, int32_t arg1,
                                   void *script, void *effects, float time, const void *method) {
    g_original_story_dialog_ctor(instance, arg0, arg1, script, effects, time, method);
    translate_object_string_fields(instance, true);
    uint64_t hits = g_story_dialog_hits.fetch_add(1, std::memory_order_relaxed) + 1;
    if (hits == 1 || hits % 100 == 0) {
        LT_LOGI("Story dialog acquisition hits=%llu", static_cast<unsigned long long>(hits));
    }
}

bool is_nested_text_field(const char *name) {
    if (name == nullptr) return false;
    static const char *const fields[] = {
            "levelList", "levellist", "coinList", "coinlist",
            "coinDescs", "coindescs", "options"
    };
    for (const char *field : fields) {
        if (strcmp(name, field) == 0) return true;
    }
    return false;
}

void translate_object_graph_impl(void *instance, int depth,
                                 std::unordered_set<void *> *visited,
                                 std::vector<std::string> *translated_fields,
                                 const std::string &object_context = {}) {
    if (instance == nullptr || depth > 4 || visited == nullptr ||
        !visited->insert(instance).second) {
        return;
    }
    std::string scope = object_context;
    if (scope.empty() && g_skill_text_class && g_object_get_class &&
        g_object_get_class(instance) == g_skill_text_class) {
        scope = limbus_text_provenance::skill_root_key(read_text_object_id(instance));
    }
    if (scope.empty() && g_passive_text_class && g_object_get_class &&
        g_object_get_class(instance) == g_passive_text_class) {
        const auto passive = "@passive:" + read_text_object_id(instance);
        if (limbus_legacy_keywords::status_model_scope(passive) &&
            (g_model_fields.count(passive + '\x1f' + "desc") ||
             g_model_fields.count(passive + '\x1f' + "summary"))) scope = passive;
    }
    const bool gift = g_ego_gift_text_class && g_object_get_class &&
            g_object_get_class(instance) == g_ego_gift_text_class;
    if (scope.empty() && gift)
        scope = limbus_text_provenance::gift_root_key(read_text_object_id(instance));
    const bool action_event = g_action_event_text_class && g_object_get_class &&
            g_object_get_class(instance) == g_action_event_text_class;
    const bool guide = g_abnormality_guide_class && g_object_get_class &&
            g_object_get_class(instance) == g_abnormality_guide_class;
    const bool rpg_dialogue = g_rpg_dialogue_class && g_object_get_class &&
            g_object_get_class(instance) == g_rpg_dialogue_class;
    if (scope.empty() && action_event)
        scope = limbus_text_provenance::event_root_key(read_text_object_id(instance));
    if (scope.empty() && guide)
        scope = limbus_text_provenance::guide_root_key(read_text_object_id(instance));
    if (scope.empty() && rpg_dialogue)
        scope = limbus_text_provenance::rpg_dialogue_root_key(read_text_object_id(instance, "key"));
    translate_object_string_fields(instance, false, translated_fields, scope);
    if (g_object_get_class == nullptr || g_class_get_parent == nullptr ||
        g_class_get_fields == nullptr || g_field_get_name == nullptr ||
        g_field_get_value == nullptr || g_class_get_method == nullptr ||
        g_runtime_invoke == nullptr || g_object_unbox == nullptr) {
        return;
    }
    for (void *klass = g_object_get_class(instance); klass != nullptr;
         klass = g_class_get_parent(klass)) {
        void *iterator = nullptr;
        const void *field = nullptr;
        while ((field = g_class_get_fields(klass, &iterator)) != nullptr) {
            const char *field_name = g_field_get_name(field);
            const bool gift_abilities = gift && field_name && strcmp(field_name, "simpleDesc") == 0;
            const bool guide_stories = guide && field_name && strcmp(field_name, "storyList") == 0;
            const bool event_options = action_event && field_name && strcmp(field_name, "options") == 0;
            const bool rpg_lines = rpg_dialogue && field_name && strcmp(field_name, "texts") == 0;
            if (!is_nested_text_field(field_name) && !gift_abilities && !guide_stories && !rpg_lines) continue;
            void *list = nullptr;
            g_field_get_value(instance, field, &list);
            void *list_class = list == nullptr ? nullptr : g_object_get_class(list);
            const void *count_method = list_class == nullptr ? nullptr :
                    g_class_get_method(list_class, "get_Count", 0);
            const void *item_method = list_class == nullptr ? nullptr :
                    g_class_get_method(list_class, "get_Item", 1);
            if (count_method == nullptr || item_method == nullptr) continue;
            void *exception = nullptr;
            void *boxed_count = g_runtime_invoke(count_method, list, nullptr, &exception);
            int32_t *count_value = exception == nullptr && boxed_count != nullptr ?
                    static_cast<int32_t *>(g_object_unbox(boxed_count)) : nullptr;
            int32_t count = count_value == nullptr ? 0 : *count_value;
            if (count < 0 || count > 512) continue;
            uint64_t nested_hits = g_nested_list_hits.fetch_add(1, std::memory_order_relaxed) + 1;
            if (nested_hits == 1 || nested_hits % 1000 == 0) {
                LT_LOGI("Nested text list traversal hits=%llu field=%s count=%d depth=%d",
                        static_cast<unsigned long long>(nested_hits), field_name, count, depth);
            }
            for (int32_t index = 0; index < count; ++index) {
                void *args[] = {&index};
                exception = nullptr;
                void *child = g_runtime_invoke(item_method, list, args, &exception);
                if (exception == nullptr && child != nullptr) {
                    const bool is_level = strcmp(field_name, "levelList") == 0 || strcmp(field_name, "levellist") == 0;
                    auto child_scope = limbus_text_provenance::skill_child_key(scope, field_name,
                            is_level ? read_text_object_id(child, "level") : std::string(), index);
                    if (gift_abilities) {
                        if (!g_ego_gift_ability_class || g_object_get_class(child) != g_ego_gift_ability_class)
                            continue;
                        child_scope = limbus_text_provenance::gift_ability_key(scope,
                                read_text_object_id(child, "abilityID"));
                    }
                    if (event_options) {
                        if (!g_event_option_text_class || g_object_get_class(child) != g_event_option_text_class)
                            continue;
                        child_scope = limbus_text_provenance::event_option_key(scope, index);
                    }
                    if (guide_stories) {
                        if (!g_abnormality_story_class || g_object_get_class(child) != g_abnormality_story_class)
                            continue;
                        child_scope = limbus_text_provenance::guide_story_key(scope,
                                read_text_object_id(child, "level"));
                    }
                    if (rpg_lines) {
                        if (!g_rpg_dialogue_text_class || g_object_get_class(child) != g_rpg_dialogue_text_class)
                            continue;
                        child_scope = limbus_text_provenance::rpg_dialogue_text_key(scope,
                                read_text_object_id(child, "index"));
                    }
                    translate_object_graph_impl(child, depth + 1, visited, translated_fields, child_scope);
                }
            }
        }
    }
}

void translate_object_graph(void *instance, std::vector<std::string> *translated_fields,
                            const std::string &object_context = {}) {
    std::unordered_set<void *> visited;
    translate_object_graph_impl(instance, 0, &visited, translated_fields, object_context);
}

// Typed table retrieval precedes tiny getters, formatting and every UI consumer.
// Shared generic native bodies also serve non-localization callers: only the
// closed classes discovered from TextDataSet may opt into this boundary.
struct LocalizedTableHook {
    void *original = nullptr;
    std::unordered_set<void *> owners;
};
constexpr size_t kLocalizedTableSlots = 32;
LocalizedTableHook g_localized_tables[3][kLocalizedTableSlots]; // reference, int32, list
std::unordered_set<void *> g_localized_models;
enum class LocalizedModelScope : uint8_t { Generic, Tutorial, UserInterface, RailwayBuff };
limbus_managed::Registry<LocalizedModelScope> g_prepared_models(g_gc, 131072);
limbus_managed::Registry<LocalizedModelScope> g_localized_table_scopes(g_gc, 256);
struct LocalizedTableLoad {
    const void *field; void *owner; const void *get_list;
    LocalizedModelScope scope;
    LocalizedTableLoad(const void *field, void *owner, const void *get_list,
                       LocalizedModelScope scope = LocalizedModelScope::Generic)
        : field(field), owner(owner), get_list(get_list), scope(scope) {}
};
std::vector<LocalizedTableLoad> g_localized_loads;
struct LocalizedModelLookup {
    void *model = nullptr, *table = nullptr;
    const void *field = nullptr, *get_data = nullptr, *get_list = nullptr;
} g_tutorial_model_lookup, g_ui_model_lookup, g_railway_model_lookup;
thread_local bool g_resolving_model_context = false;
LocalizedModelScope discover_localized_table_scope(void *table);

LocalizedModelScope localized_table_scope(void *table) {
    pthread_mutex_lock(&g_font_state_lock);
    const auto saved = g_localized_table_scopes.find(table);
    const bool known = saved != nullptr;
    const auto scope = saved ? *saved : LocalizedModelScope::Generic;
    pthread_mutex_unlock(&g_font_state_lock);
    return known ? scope : discover_localized_table_scope(table);
}

void prepare_localized_model(void *value, LocalizedModelScope scope = LocalizedModelScope::Generic) {
    // A membership-only GetData query may enter a patched getter. Do not write
    // its result until the caller has verified the exact current table owner.
    if (g_resolving_model_context) return;
    if (!value || !g_object_get_class || !g_localized_models.count(g_object_get_class(value))) return;
    pthread_mutex_lock(&g_font_state_lock);
    const auto previous = g_prepared_models.find(value);
    const bool prepared = previous && (*previous == scope || scope == LocalizedModelScope::Generic);
    pthread_mutex_unlock(&g_font_state_lock);
    if (prepared || !ensure_tmp_font()) return;
    auto root = limbus_managed::retain(g_gc, value);
    if (!root) return;
    const auto id = scope == LocalizedModelScope::Generic ? std::string() : read_text_object_id(value);
    const char *prefix = scope == LocalizedModelScope::Tutorial ? "@tutorial:" :
                         scope == LocalizedModelScope::UserInterface ? "@ui:" : "@railway-buff:";
    translate_object_graph(value, nullptr, id.empty() ? std::string() : prefix + id);
    pthread_mutex_lock(&g_font_state_lock);
    g_prepared_models.put(value, 0, scope);
    pthread_mutex_unlock(&g_font_state_lock);
    static std::atomic<uint64_t> prepared_count{0};
    const auto count = prepared_count.fetch_add(1) + 1;
    if (count == 1 || count % 1000 == 0) {
        char event[80]; snprintf(event, sizeof(event), "localized_models_prepared=%llu", static_cast<unsigned long long>(count));
        append_native_metadata("font-state.log", event);
    }
}

void prepare_localized_list(void *value, LocalizedModelScope scope = LocalizedModelScope::Generic) {
    if (!value || !g_object_get_class || !g_class_get_method || !g_runtime_invoke || !g_object_unbox) return;
    if (!ensure_tmp_font()) return;
    auto root = limbus_managed::retain(g_gc, value);
    if (!root) return;
    void *klass = g_object_get_class(value);
    const void *count_method = g_class_get_method(klass, "get_Count", 0);
    const void *item_method = g_class_get_method(klass, "get_Item", 1);
    if (!count_method || !item_method) return;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(count_method, value, nullptr, &exception);
    if (!boxed || exception) return;
    const auto count_value = static_cast<int32_t *>(g_object_unbox(boxed));
    if (!count_value) return;
    const int32_t count = *count_value;
    if (count < 0 || count > 100000) return;
    for (int32_t i = 0; i < count; ++i) {
        void *args[] = {&i}; exception = nullptr;
        void *model = g_runtime_invoke(item_method, value, args, &exception);
        if (exception) return;
        prepare_localized_model(model, scope);
    }
}

void prepare_loaded_localization(void *data_set) {
    if (!data_set || !g_field_get_value || !g_runtime_invoke || !g_object_get_class || !ensure_tmp_font()) return;
    auto root = limbus_managed::retain(g_gc, data_set);
    if (!root) return;
    struct LoadedTable { const LocalizedTableLoad *binding; LocalizedModelScope scope; };
    std::unordered_map<void *, LoadedTable> tables;
    for (const auto &entry : g_localized_loads) {
        void *table = nullptr;
        g_field_get_value(data_set, entry.field, &table);
        if (!table || g_object_get_class(table) != entry.owner) continue;
        auto added = tables.emplace(table, LoadedTable{&entry, entry.scope});
        // A table aliased by unrelated fields has no unambiguous namespace.
        if (!added.second && added.first->second.scope != entry.scope)
            added.first->second.scope = LocalizedModelScope::Generic;
    }
    for (const auto &item : tables) {
        void *table = item.first;
        const auto &entry = *item.second.binding;
        const auto scope = item.second.scope;
        pthread_mutex_lock(&g_font_state_lock);
        g_localized_table_scopes.put(table, 0, scope);
        pthread_mutex_unlock(&g_font_state_lock);
        void *exception = nullptr;
        // Calling a verified getter through runtime_invoke is safe even when
        // its native body is too short to patch. Direct list consumers see the
        // same prepared models as GetData/Find consumers.
        void *list = g_runtime_invoke(entry.get_list, table, nullptr, &exception);
        if (!exception) prepare_localized_list(list, scope);
    }
}

// Empty startup tables are recovered through the game's own loader, never by
// substituting a display placeholder or inventing a language/record.
struct StartupLocalizationBinding {
    struct Table { const void *field = nullptr; void *owner = nullptr;
        const void *list = nullptr; const void *count = nullptr; } tables[2];
    const void *data_instance = nullptr, *game_instance = nullptr;
    void *data_class = nullptr, *game_class = nullptr;
    const void *remote_loaded = nullptr, *language = nullptr, *load = nullptr, *custom = nullptr;
    void (*static_value)(const void *, void *) = nullptr;
    bool ready = false;
} g_startup_localization;
bool is_unity_main_thread();
LocalizedModelScope discover_localized_table_scope(void *table) {
    // Remote / in-game loads can replace a table after LoadLocalize returned.
    // Resolve the live field identity at retrieval, before shared JP text loses
    // its tutorial namespace. Never infer the table from its generic class alone.
    const auto &binding = g_startup_localization;
    if (!table || !binding.data_instance || !binding.data_class || !binding.static_value ||
            !g_object_get_class || !g_field_get_value || !is_unity_main_thread())
        return LocalizedModelScope::Generic;
    void *owner = g_object_get_class(table);
    bool candidate = false;
    for (const auto &entry : g_localized_loads)
        candidate |= entry.owner == owner && entry.scope != LocalizedModelScope::Generic;
    if (!candidate) return LocalizedModelScope::Generic;
    void *data = nullptr;
    binding.static_value(binding.data_instance, &data);
    if (!data || g_object_get_class(data) != binding.data_class) return LocalizedModelScope::Generic;
    auto root = limbus_managed::retain(g_gc, data);
    if (!root) return LocalizedModelScope::Generic;
    bool found = false, ambiguous = false;
    auto scope = LocalizedModelScope::Generic;
    for (const auto &entry : g_localized_loads) {
        if (entry.owner != owner) continue;
        void *value = nullptr;
        g_field_get_value(root->get(), entry.field, &value);
        if (value != table) continue;
        if (found && scope != entry.scope) ambiguous = true;
        scope = entry.scope;
        found = true;
    }
    if (!found || ambiguous) return LocalizedModelScope::Generic;
    pthread_mutex_lock(&g_font_state_lock);
    const auto previous = g_localized_table_scopes.find(table);
    const bool changed = !previous || *previous != scope;
    g_localized_table_scopes.put(table, 0, scope);
    pthread_mutex_unlock(&g_font_state_lock);
    if (changed && scope == LocalizedModelScope::Tutorial)
        append_native_metadata("font-state.log", "tutorial_table_scope=resolved_live");
    return scope;
}

std::string localized_model_context(void *instance, const std::string &id) {
    // A model can reach op_Implicit/GetText without passing a patched generic
    // table getter (e.g. a caller retaining a model during remote loading).
    // Recover its namespace at the common model boundary, not from JP text or
    // an id prefix: tutorial, event/healing UI and railway tables use the very
    // same TextData_UI class. Also reject a model shared across distinct scopes.
    struct Candidate { const LocalizedModelLookup *lookup; LocalizedModelScope scope;
        const char *prefix; } candidates[] = {
        {&g_tutorial_model_lookup, LocalizedModelScope::Tutorial, "@tutorial:"},
        {&g_ui_model_lookup, LocalizedModelScope::UserInterface, "@ui:"},
        {&g_railway_model_lookup, LocalizedModelScope::RailwayBuff, "@railway-buff:"}
    };
    const auto &binding = g_startup_localization;
    if (g_resolving_model_context || !instance || id.empty() || !binding.data_instance ||
            !binding.data_class || !binding.static_value || !g_object_get_class ||
            !g_field_get_value || !g_runtime_invoke || !is_unity_main_thread()) return {};
    const auto klass = g_object_get_class(instance);
    bool has_translation = false;
    for (const auto &candidate : candidates) {
        const auto &lookup = *candidate.lookup;
        if (klass == lookup.model && lookup.table && lookup.field && lookup.get_data &&
                g_model_fields.count(candidate.prefix + id + '\x1f' + "content"))
            has_translation = true;
    }
    if (!has_translation) return {};
    struct Guard { bool &active; explicit Guard(bool &value) : active(value) { active = true; }
        ~Guard() { active = false; } } guard(g_resolving_model_context);
    auto model = limbus_managed::retain(g_gc, instance);
    void *data = nullptr;
    binding.static_value(binding.data_instance, &data);
    if (!model || !data || g_object_get_class(data) != binding.data_class) return {};
    auto data_root = limbus_managed::retain(g_gc, data);
    if (!data_root) return {};
    auto key = limbus_managed::retain(g_gc, new_managed_string(id));
    if (!key) return {};
    std::string context;
    std::vector<std::pair<const Candidate *, limbus_managed::Ref>> observed;
    for (const auto &candidate : candidates) {
        const auto &lookup = *candidate.lookup;
        if (klass != lookup.model || !lookup.table || !lookup.field || !lookup.get_data) continue;
        void *table = nullptr;
        g_field_get_value(data_root->get(), lookup.field, &table);
        if (!table) { observed.push_back({&candidate, nullptr}); continue; }
        if (g_object_get_class(table) != lookup.table) return {};
        auto table_root = limbus_managed::retain(g_gc, table);
        // Recheck current field identity, including aliases, rather than reuse
        // negative/obsolete cached scope after a remote-resource reload.
        if (!table_root || discover_localized_table_scope(table_root->get()) != candidate.scope)
            return {};
        observed.push_back({&candidate, table_root});
        void *args[] = {key->get()}, *exception = nullptr;
        void *found = g_runtime_invoke(lookup.get_data, table_root->get(), args, &exception);
        if (exception) return {};
        if (found != model->get()) continue;
        const auto proven = candidate.prefix + id;
        if (!context.empty() && context != proven) return {};
        context = proven;
    }
    if (context.empty() || !g_model_fields.count(context + '\x1f' + "content")) return {};
    // A getter can synchronously trigger a resource reload. All examined
    // fields, including absent siblings, must still belong to this snapshot.
    binding.static_value(binding.data_instance, &data);
    if (data != data_root->get()) return {};
    for (const auto &entry : observed) {
        void *current = nullptr;
        g_field_get_value(data_root->get(), entry.first->lookup->field, &current);
        if (current != (entry.second ? entry.second->get() : nullptr) ||
                (current && discover_localized_table_scope(current) != entry.first->scope)) return {};
    }
    static std::atomic<uint64_t> recovered{0};
    const auto count = recovered.fetch_add(1) + 1;
    if (count == 1 || count % 100 == 0) {
        char event[96];
        snprintf(event, sizeof(event), "localized_model_scope=verified count=%llu",
                 static_cast<unsigned long long>(count));
        append_native_metadata("font-state.log", event);
    }
    return context;
}

void prepare_current_tutorial_localization() {
    // Tutorial processes can copy content directly into their StringBuilder,
    // without calling a patchable model formatter. Prepare the actual current
    // tutorial table before any process is initialized, while IDs still exist.
    // Only this table is visited; no file reads, reloads or changes to game flow.
    static thread_local bool preparing = false;
    const auto &lookup = g_tutorial_model_lookup;
    const auto &binding = g_startup_localization;
    if (preparing || !g_live_resources || !is_unity_main_thread() ||
            !lookup.field || !lookup.table || !lookup.get_list || !binding.data_instance ||
            !binding.data_class || !binding.static_value || !g_field_get_value ||
            !g_object_get_class || !g_runtime_invoke || !ensure_tmp_font()) return;
    struct Guard { bool &active; explicit Guard(bool &value) : active(value) { active = true; }
        ~Guard() { active = false; } } guard(preparing);
    void *data = nullptr;
    binding.static_value(binding.data_instance, &data);
    if (!data || g_object_get_class(data) != binding.data_class) return;
    auto data_root = limbus_managed::retain(g_gc, data);
    if (!data_root) return;
    void *table = nullptr;
    g_field_get_value(data_root->get(), lookup.field, &table);
    if (!table || g_object_get_class(table) != lookup.table) return;
    auto table_root = limbus_managed::retain(g_gc, table);
    if (!table_root || discover_localized_table_scope(table_root->get()) != LocalizedModelScope::Tutorial)
        return;
    void *exception = nullptr;
    void *list = g_runtime_invoke(lookup.get_list, table_root->get(), nullptr, &exception);
    if (exception || !list) return;
    prepare_localized_list(list, LocalizedModelScope::Tutorial);
    static std::atomic<uint32_t> records{0};
    if (records.fetch_add(1) < 8)
        append_native_metadata("font-state.log", "tutorial_preflight=current_table");
}
typedef void (*tutorial_init_fn)(void *, int32_t, void *, const void *);
tutorial_init_fn g_original_tutorial_init = nullptr;
void replacement_tutorial_init(void *instance, int32_t stage, void *camera, const void *method) {
    auto owner = limbus_managed::retain(g_gc, instance);
    auto camera_root = limbus_managed::retain(g_gc, camera);
    // Do not introduce managed calls while an original argument cannot be
    // retained. Preserve the original null/exception behavior in that case.
    if (!owner || (camera && !camera_root)) {
        g_original_tutorial_init(instance, stage, camera, method);
        return;
    }
    prepare_current_tutorial_localization();
    g_original_tutorial_init(owner->get(), stage,
            camera_root ? camera_root->get() : camera, method);
}
thread_local unsigned g_localization_load_depth = 0;
struct LocalizationLoadScope {
    LocalizationLoadScope() { ++g_localization_load_depth; }
    ~LocalizationLoadScope() { --g_localization_load_depth; }
};
thread_local bool g_startup_localization_recovering = false;
limbus_managed::Registry<std::unordered_set<int32_t>> g_startup_localization_attempts(g_gc, 8);

void *retry_empty_startup_table(void *queried) {
    const auto &binding = g_startup_localization;
    if (!binding.ready || !g_live_resources || !is_unity_main_thread() ||
            g_localization_load_depth || g_startup_localization_recovering || !g_gc.ready()) return nullptr;
    if (queried && g_object_get_class(queried) != binding.tables[0].owner &&
            g_object_get_class(queried) != binding.tables[1].owner) return nullptr;
    struct Guard {
        Guard() { g_startup_localization_recovering = true; }
        ~Guard() { g_startup_localization_recovering = false; }
    } guard;
    void *data = nullptr, *game = nullptr;
    binding.static_value(binding.data_instance, &data);
    binding.static_value(binding.game_instance, &game);
    if (!data || !game || g_object_get_class(data) != binding.data_class ||
            g_object_get_class(game) != binding.game_class) return nullptr;
    auto data_root = limbus_managed::retain(g_gc, data);
    auto game_root = limbus_managed::retain(g_gc, game);
    auto table_root = queried ? limbus_managed::retain(g_gc, queried) : limbus_managed::Ref{};
    if (!data_root || !game_root || (queried && !table_root)) return nullptr;
    bool remote = true;
    g_field_get_value(data, binding.remote_loaded, &remote);
    if (remote) return nullptr;
    auto scalar = [&](const void *method, void *owner, void *&value) {
        void *exception = nullptr;
        void *boxed = g_runtime_invoke(method, owner, nullptr, &exception);
        value = boxed && !exception ? g_object_unbox(boxed) : nullptr;
        return value != nullptr;
    };
    void *value = nullptr;
    if (!scalar(binding.custom, nullptr, value) || *static_cast<bool *>(value)) return nullptr;
    if (!scalar(binding.language, game, value)) return nullptr;
    const int32_t language = *static_cast<int32_t *>(value);
    if (!g_language_codes.count(language)) return nullptr;
    auto attempted = g_startup_localization_attempts.find(data);
    if (attempted && attempted->count(language)) return nullptr;
    int selected = queried ? -1 : 0; // Verified UI loaders may run before any table getter.
    for (int i = 0; i < 2; ++i) {
        const auto &entry = binding.tables[i];
        void *table = nullptr;
        g_field_get_value(data, entry.field, &table);
        if (!table || g_object_get_class(table) != entry.owner) return nullptr;
        if (table == queried) selected = i;
        void *exception = nullptr;
        void *list = g_runtime_invoke(entry.list, table, nullptr, &exception);
        if (exception || !list || !scalar(entry.count, list, value) ||
                *static_cast<int32_t *>(value) != 0) return nullptr;
    }
    if (selected < 0) return nullptr;
    if (!attempted) {
        if (!g_startup_localization_attempts.put(data, 0, {})) return nullptr;
        attempted = g_startup_localization_attempts.find(data);
    }
    attempted->insert(language); // An exception/empty retry must not loop on every label.
    append_native_metadata("font-state.log", "startup_localization_retry=begin");
    void *exception = nullptr;
    int32_t argument = language;
    void *args[] = {&argument};
    g_runtime_invoke(binding.load, data, args, &exception);
    if (exception) {
        append_native_metadata("font-state.log", "startup_localization_retry=exception");
        return nullptr;
    }
    const auto &entry = binding.tables[selected];
    void *table = nullptr;
    g_field_get_value(data, entry.field, &table);
    if (!table || g_object_get_class(table) != entry.owner) return nullptr;
    void *list = g_runtime_invoke(entry.list, table, nullptr, &exception);
    const bool populated = !exception && list && scalar(entry.count, list, value) &&
            *static_cast<int32_t *>(value) > 0;
    append_native_metadata("font-state.log", populated ? "startup_localization_retry=populated" :
                                                       "startup_localization_retry=empty");
    return populated ? table : nullptr;
}

template<size_t Slot> void *replacement_table_ref(void *instance, void *key, const void *method) {
    auto &hook = g_localized_tables[0][Slot];
    const bool owned = instance && hook.owners.count(g_object_get_class(instance));
    void *source = instance;
    auto key_root = owned && key ? limbus_managed::retain(g_gc, key) : limbus_managed::Ref{};
    if (owned) {
        if (!key || key_root) {
            if (void *retry = retry_empty_startup_table(instance)) source = retry;
        }
    }
    auto result = reinterpret_cast<void *(*)(void *, void *, const void *)>(hook.original)(source, key, method);
    if (owned) prepare_localized_model(result, localized_table_scope(source));
    return result;
}
template<size_t Slot> void *replacement_table_int(void *instance, int32_t key, const void *method) {
    auto &hook = g_localized_tables[1][Slot];
    const bool owned = instance && hook.owners.count(g_object_get_class(instance));
    void *source = instance;
    if (owned) if (void *retry = retry_empty_startup_table(instance)) source = retry;
    auto result = reinterpret_cast<void *(*)(void *, int32_t, const void *)>(hook.original)(source, key, method);
    if (owned) prepare_localized_model(result, localized_table_scope(source));
    return result;
}
template<size_t Slot> void *replacement_table_list(void *instance, const void *method) {
    auto &hook = g_localized_tables[2][Slot];
    auto result = reinterpret_cast<void *(*)(void *, const void *)>(hook.original)(instance, method);
    if (instance && hook.owners.count(g_object_get_class(instance)))
        prepare_localized_list(result, localized_table_scope(instance));
    return result;
}
#define LOCALIZED_TABLE_SLOTS(X) \
    X(0) X(1) X(2) X(3) X(4) X(5) X(6) X(7) X(8) X(9) X(10) X(11) X(12) X(13) X(14) X(15) \
    X(16) X(17) X(18) X(19) X(20) X(21) X(22) X(23) X(24) X(25) X(26) X(27) X(28) X(29) X(30) X(31)
#define TABLE_REF_ENTRY(N) reinterpret_cast<void *>(replacement_table_ref<N>),
#define TABLE_INT_ENTRY(N) reinterpret_cast<void *>(replacement_table_int<N>),
#define TABLE_LIST_ENTRY(N) reinterpret_cast<void *>(replacement_table_list<N>),
void *const kTableRefHooks[] = {LOCALIZED_TABLE_SLOTS(TABLE_REF_ENTRY)};
void *const kTableIntHooks[] = {LOCALIZED_TABLE_SLOTS(TABLE_INT_ENTRY)};
void *const kTableListHooks[] = {LOCALIZED_TABLE_SLOTS(TABLE_LIST_ENTRY)};
#undef TABLE_REF_ENTRY
#undef TABLE_INT_ENTRY
#undef TABLE_LIST_ENTRY
#undef LOCALIZED_TABLE_SLOTS

void *finish_formatted_translation(void *result, const std::vector<std::string> &fields) {
    void *translated = translate_managed_string(result);
    if (translated == nullptr || fields.empty() || is_translated_managed_string(translated)) {
        return translated;
    }
    int32_t length = g_string_length(translated);
    std::string text;
    if (length <= 0 || length > 65536 ||
        !utf16_to_utf8(g_string_chars(translated), length, &text)) return translated;
    for (const std::string &field : fields) {
        if (limbus_text_provenance::contains_translated_field(text, field)) {
            pthread_mutex_lock(&g_font_state_lock);
            remember_translated_text(translated, text);
            pthread_mutex_unlock(&g_font_state_lock);
            break;
        }
    }
    return translated;
}

typedef void *(*acquisition0_fn)(void *, const void *);
acquisition0_fn g_original_event_options = nullptr;
acquisition0_fn g_original_guide_stories = nullptr;
acquisition0_fn g_original_guide_dictionary = nullptr;
void *replacement_event_options(void *instance, const void *method) {
    translate_object_graph(instance, nullptr);
    return g_original_event_options(instance, method);
}
void *replacement_guide_stories(void *instance, const void *method) {
    translate_object_graph(instance, nullptr);
    return g_original_guide_stories(instance, method);
}
void *replacement_guide_dictionary(void *instance, const void *method) {
    translate_object_graph(instance, nullptr);
    return g_original_guide_dictionary(instance, method);
}
typedef void *(*skill_level_fn)(void *, int32_t, const void *);
skill_level_fn g_original_rpg_dialogue_data = nullptr;
void *replacement_rpg_dialogue_data(void *instance, int32_t index, const void *method) {
    translate_object_graph(instance, nullptr);
    return g_original_rpg_dialogue_data(instance, index, method);
}
skill_level_fn g_original_skill_level = nullptr;
void *replacement_skill_level(void *instance, int32_t level, const void *method) {
    std::vector<std::string> fields;
    translate_object_graph(instance, &fields);
    return g_original_skill_level(instance, level, method);
}
// Static conversion has one explicit reference argument, not an instance plus
// that argument. Preserve identity before the UI model becomes an unscoped string.
// Resolve the full line at acquisition, before the karaoke renderer starts
// revealing prefixes. The stock lookup must run first to retain vocal selection.
using LyricsLookup = void *(*)(void *,void *,int32_t,int32_t *,const void *);
LyricsLookup g_original_lyrics_lookup = nullptr;
void *replacement_lyrics_lookup(void *self,void *song,int32_t index,int32_t *vocal,const void *method) {
    auto *line=g_original_lyrics_lookup(self,song,index,vocal,method);
    if(!line||!song||index<0||index>65535||!g_string_length||!g_string_chars||
       g_string_length(line)<=0||!ensure_tmp_font())return line;
    std::string name;
    const auto n=g_string_length(song);
    if(n<=0||n>160||!utf16_to_utf8(g_string_chars(song),n,&name))return line;
    const std::string prefix="BgmLyrics_";
    if(name.compare(0,prefix.size(),prefix)==0)name.erase(0,prefix.size());
    if(name.empty()||name.find_first_of("/\\\x1f")!=std::string::npos)return line;
    auto *translated=translate_managed_string(line,"@lyrics:"+name+"/"+std::to_string(index),"content");
    static std::atomic<bool> hit{false};
    if(translated!=line&&!hit.exchange(true))append_native_metadata("font-state.log","lyrics=resolved_before_display");
    return translated;
}

acquisition0_fn g_original_ui_text_implicit = nullptr;
void *replacement_ui_text_implicit(void *data, const void *method) {
    if (!data || missing_localized_model(data)) {
        static std::atomic<bool> missing_recorded{false};
        if (!missing_recorded.exchange(true)) append_native_metadata("font-state.log", "startup_ui_model=missing");
        // A missing optional record is a sentinel used by the caller, not a
        // localized model. Preserve its exact value (including null) so game
        // presence checks run before the eventual display-text boundary.
        return g_original_ui_text_implicit(data, method);
    }
    std::vector<std::string> fields;
    translate_object_graph(data, &fields);
    return finish_formatted_translation(g_original_ui_text_implicit(data, method), fields);
}
typedef void (*ui_loader_fn)(void *, const void *);
ui_loader_fn g_original_ui_loader = nullptr, g_original_ui_parameter_loader = nullptr;
ui_loader_fn g_original_tutorial_loader = nullptr;
void replacement_tutorial_loader(void *instance, const void *method) {
    const auto key = read_text_object_id(instance, "key");
    limbus_text_provenance::ScopedTextKey scope(g_ui_text_key, key.empty() ? std::string() : "@tutorial:" + key);
    g_original_tutorial_loader(instance, method);
}

typedef void *(*story_asset_name_fn)(void *, void *, int32_t, const void *);
story_asset_name_fn g_original_story_asset_name = nullptr, g_original_story_asset_title = nullptr;
void *translate_story_asset_display(void *result, void *model_key, const char *field) {
    if (!result || !model_key || !g_string_length || !g_string_chars || g_string_length(result) <= 0)
        return result;
    const auto length = g_string_length(model_key);
    std::string key;
    if (length <= 0 || length > 256 || !utf16_to_utf8(g_string_chars(model_key), length, &key) ||
        key.find('\x1f') != std::string::npos) return result;
    key = "@scenario-model:" + key;
    if (!g_model_fields.count(key + '\x1f' + field)) return result;
    return translate_managed_string(result, key, field);
}
void *replacement_story_asset_name(void *instance, void *key, int32_t language, const void *method) {
    void *result = g_original_story_asset_name(instance, key, language, method);
    return translate_story_asset_display(result, key, "name");
}
void *replacement_story_asset_title(void *instance, void *key, int32_t language, const void *method) {
    void *result = g_original_story_asset_title(instance, key, language, method);
    return translate_story_asset_display(result, key, "nickName");
}
void replacement_ui_loader(void *instance, const void *method) {
    retry_empty_startup_table(nullptr);
    limbus_text_provenance::ScopedTextKey scope(g_ui_text_key, read_text_object_id(instance, "key"));
    g_original_ui_loader(instance, method);
}
void replacement_ui_parameter_loader(void *instance, const void *method) {
    retry_empty_startup_table(nullptr);
    limbus_text_provenance::ScopedTextKey scope(g_ui_text_key, read_text_object_id(instance, "key"));
    g_original_ui_parameter_loader(instance, method);
}
typedef void *(*rpg_format_fn)(void *, void *, const void *);
rpg_format_fn g_original_rpg_format = nullptr;

void *replacement_rpg_format(void *format, void *arguments, const void *method) {
    void *translated = translate_managed_string(format);
    std::vector<std::string> fields;
    if (translated != nullptr && is_translated_managed_string(translated)) {
        int32_t length = g_string_length(translated);
        std::string text;
        if (length > 0 && length <= 4096 && utf16_to_utf8(g_string_chars(translated), length, &text)) {
            fields.push_back(std::move(text));
        }
    }
    return finish_formatted_translation(g_original_rpg_format(translated, arguments, method), fields);
}

typedef void (*localization_load_fn)(void *, int32_t, const void *);
localization_load_fn g_original_localization_load[2] = {};
std::atomic<uint32_t> g_localization_load_records{0};
template<size_t Slot>
void replacement_localization_load(void *instance, int32_t language, const void *method) {
    LocalizationLoadScope loading;
    // Font owners can run inside LoadLocal/LoadRemote, before the host receipt
    // is saved. Use the verified call argument, independently of JNI storage.
    g_font_language.store(g_language_codes.count(language) ? language : INT32_MIN);
    const bool record = g_localization_load_records.fetch_add(1) < 8;
    if (record) {
        char status[96];
        snprintf(status, sizeof(status), "localization_enter slot=%zu language=%d known=%d", Slot,
                 language, g_language_codes.count(language) != 0);
        append_native_metadata("font-state.log", status);
    }
    if (g_live_resources) {
        const bool ready = ensure_tmp_font();
        char status[64];
        snprintf(status, sizeof(status), "localization_preflight slot=%zu ready=%d", Slot, ready);
        append_native_metadata("font-state.log", status);
    }
    g_original_localization_load[Slot](instance, language, method);
    if (record) {
        char status[64];
        snprintf(status, sizeof(status), "localization_return slot=%zu", Slot);
        append_native_metadata("font-state.log", status);
    }
    observe_localization_language(language);
    if (g_live_resources) prepare_loaded_localization(instance);
}
acquisition0_fn g_original_gift_text_data = nullptr;
void *replacement_gift_text_data(void *instance, const void *method) {
    void *data = g_original_gift_text_data(instance, method);
    if (data && g_object_get_class && g_object_get_class(data) == g_ego_gift_text_class)
        translate_object_graph(data, nullptr);
    return data;
}

typedef void *(*acquisition1_fn)(void *, void *, const void *);
typedef void *(*acquisition2_fn)(void *, void *, void *, const void *);
const size_t kAcquisitionSlots = 64;
acquisition0_fn g_acquisition0[kAcquisitionSlots] = {};
acquisition1_fn g_acquisition1[kAcquisitionSlots] = {};
acquisition2_fn g_acquisition2[kAcquisitionSlots] = {};

void *invoke_acquisition0(size_t slot, void *instance, const void *method) {
    if (missing_localized_model(instance)) return g_acquisition0[slot](instance, method);
    std::vector<std::string> fields;
    translate_object_graph(instance, &fields);
    return finish_formatted_translation(g_acquisition0[slot](instance, method), fields);
}
void *invoke_acquisition1(size_t slot, void *instance, void *arg0, const void *method) {
    if (missing_localized_model(instance)) return g_acquisition1[slot](instance, arg0, method);
    std::vector<std::string> fields;
    translate_object_graph(instance, &fields);
    return finish_formatted_translation(g_acquisition1[slot](instance, arg0, method), fields);
}
void *invoke_acquisition2(size_t slot, void *instance, void *arg0, void *arg1,
                          const void *method) {
    if (missing_localized_model(instance)) return g_acquisition2[slot](instance, arg0, arg1, method);
    std::vector<std::string> fields;
    translate_object_graph(instance, &fields);
    return finish_formatted_translation(g_acquisition2[slot](instance, arg0, arg1, method), fields);
}

#define ACQUISITION_SLOTS(X) \
    X(0) X(1) X(2) X(3) X(4) X(5) X(6) X(7) \
    X(8) X(9) X(10) X(11) X(12) X(13) X(14) X(15) \
    X(16) X(17) X(18) X(19) X(20) X(21) X(22) X(23) \
    X(24) X(25) X(26) X(27) X(28) X(29) X(30) X(31) \
    X(32) X(33) X(34) X(35) X(36) X(37) X(38) X(39) \
    X(40) X(41) X(42) X(43) X(44) X(45) X(46) X(47) \
    X(48) X(49) X(50) X(51) X(52) X(53) X(54) X(55) \
    X(56) X(57) X(58) X(59) X(60) X(61) X(62) X(63)
#define DEFINE_ACQUISITION_WRAPPERS(N) \
    void *replacement_acquisition0_##N(void *i, const void *m) { \
        return invoke_acquisition0(N, i, m); \
    } \
    void *replacement_acquisition1_##N(void *i, void *a, const void *m) { \
        return invoke_acquisition1(N, i, a, m); \
    } \
    void *replacement_acquisition2_##N(void *i, void *a, void *b, const void *m) { \
        return invoke_acquisition2(N, i, a, b, m); \
    }
ACQUISITION_SLOTS(DEFINE_ACQUISITION_WRAPPERS)
#undef DEFINE_ACQUISITION_WRAPPERS
#define ACQUISITION0_ENTRY(N) replacement_acquisition0_##N,
#define ACQUISITION1_ENTRY(N) replacement_acquisition1_##N,
#define ACQUISITION2_ENTRY(N) replacement_acquisition2_##N,
acquisition0_fn const kAcquisition0Replacements[] = {ACQUISITION_SLOTS(ACQUISITION0_ENTRY)};
acquisition1_fn const kAcquisition1Replacements[] = {ACQUISITION_SLOTS(ACQUISITION1_ENTRY)};
acquisition2_fn const kAcquisition2Replacements[] = {ACQUISITION_SLOTS(ACQUISITION2_ENTRY)};
#undef ACQUISITION0_ENTRY
#undef ACQUISITION1_ENTRY
#undef ACQUISITION2_ENTRY
#undef ACQUISITION_SLOTS

bool unity_object_alive(void *instance);
bool invoke_bool_getter(const void *method_info, void *instance, bool *value);

limbus_managed::Ref load_bundled_ui_font(void *font_path) {
    if (!font_path || !g_object_new || !g_unity_font_class || !g_font_path_constructor_info ||
        !g_font_dynamic_info || !g_font_has_character_info || !g_destroy_object_info ||
        !g_runtime_invoke || !g_object_unbox) return {};
    void *font = g_object_new(g_unity_font_class);
    auto root = limbus_managed::retain(g_gc, font);
    if (!root) return {};
    void *args[] = {font_path}, *exception = nullptr;
    g_runtime_invoke(g_font_path_constructor_info, font, args, &exception);
    bool dynamic = false;
    bool valid = !exception && unity_object_alive(font) &&
            invoke_bool_getter(g_font_dynamic_info, font, &dynamic) && dynamic;
    // Missing glyphs would silently use another face. Check representative
    // simplified Chinese characters before exposing this Font to legacy UI.
    for (int32_t glyph : {0x6c49, 0x8bd1, 0x8111, 0x9176}) {
        if (!valid) break;
        void *glyph_args[] = {&glyph};
        void *result = g_runtime_invoke(g_font_has_character_info, font, glyph_args, &exception);
        void *unboxed = !exception && result ? g_object_unbox(result) : nullptr;
        valid = unboxed && *static_cast<uint8_t *>(unboxed);
    }
    if (valid) return root;
    if (unity_object_alive(font)) {
        void *destroy_args[] = {font}, *destroy_exception = nullptr;
        g_runtime_invoke(g_destroy_object_info, nullptr, destroy_args, &destroy_exception);
    }
    return {};
}

int32_t translated_legacy_font_style(int32_t original_style, bool system_font) {
    // Unity FontStyle: Normal=0, Bold=1, Italic=2, BoldAndItalic=3.
    return system_font && original_style >= 0 && original_style <= 3 ? original_style | 1 : original_style;
}

bool is_unity_main_thread() {
    if (!g_current_thread_is_main_info) return pthread_equal(pthread_self(), g_unity_init_thread);
    if (!g_runtime_invoke || !g_object_unbox) return false;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(g_current_thread_is_main_info, nullptr, nullptr, &exception);
    void *value = !exception && boxed ? g_object_unbox(boxed) : nullptr;
    return value && *static_cast<uint8_t *>(value) != 0;
}

limbus_managed::Ref create_localized_tmp_face(void *font_path) {
    if (!font_path) return {};
    // Match the shipped Japanese body/title SDF assets (34pt, padding 5).
    // Keeping only the material's numeric effects while changing this ratio
    // enlarged shadows/outlines relative to the Chinese glyphs.
    int32_t face_index = 0, sampling_size = 34, atlas_padding = 5;
    int32_t render_mode = 4169; // GlyphRenderMode.SDFAA.
    // Sarasa CJK needs this capacity; a 1024 atlas lost previously visible glyphs.
    int32_t atlas_width = 4096, atlas_height = 4096;
    int32_t population_mode = 1; // AtlasPopulationMode.Dynamic.
    uint8_t multi_atlas = 1;
    void *args[] = {font_path, &face_index, &sampling_size, &atlas_padding, &render_mode,
                    &atlas_width, &atlas_height, &population_mode, &multi_atlas};
    void *exception = nullptr;
    void *asset = g_create_tmp_font_info ? g_runtime_invoke(g_create_tmp_font_info, nullptr, args, &exception) : nullptr;
    if (exception || !asset) return {};
    auto root = limbus_managed::retain(g_gc, asset);
    if (!root) {
        if (g_destroy_object_info) {
            void *destroy_args[] = {asset};
            g_runtime_invoke(g_destroy_object_info, nullptr, destroy_args, &exception);
        }
        return {};
    }
    return root;
}

// Called only on Unity's main thread, under g_lock and a reentrancy guard.
bool prepare_tmp_font(void *fallback_list) {
    if (!g_font_gc_validated) {
        void *probe = new_managed_string("BYBUS font ownership");
        auto first = limbus_managed::retain(g_gc, probe);
        auto weak = std::make_shared<limbus_managed::Reference>(g_gc, probe, true);
        auto second = limbus_managed::retain(g_gc, probe);
        g_font_gc_validated = probe && first && second &&
                first->get() == probe && weak->get() == probe && second->get() == probe;
        LT_LOGI("Managed font ownership round-trip=%d handleBits=%zu", g_font_gc_validated, sizeof(limbus_managed::Handle) * 8);
        if (!g_font_gc_validated) return false;
    }
    std::string font_file(g_active_pointer);
    size_t separator = font_file.find_last_of('/');
    if (separator != std::string::npos) font_file.resize(separator);
    separator = font_file.find_last_of('/');
    if (separator != std::string::npos) font_file.resize(separator);
    font_file += "/runtime-font/ChineseFont-a56a06f1.ttf";
    auto path_root = limbus_managed::retain(g_gc, new_managed_string(font_file));
    void *font_path = path_root ? path_root->get() : nullptr;
    if (!font_path) return false;
    if (!g_tmp_font_root) {
        g_tmp_font_root=create_localized_tmp_face(font_path);
        if (!g_tmp_font_root) return false;
        g_tmp_font_asset = g_tmp_font_root->get();
    }
    // Keep a successfully created asset rooted if TMP settings are not ready
    // yet. A retry must not allocate another large atlas or another UI font.
    void *list_class = g_object_get_class(fallback_list);
    const void *add_method = list_class ? g_class_get_method(list_class, "Add", 1) : nullptr;
    if (!add_method) return false;
    const void *contains_method = g_class_get_method(list_class, "Contains", 1);
    void *args[] = {g_tmp_font_asset}, *exception = nullptr;
    void *boxed = contains_method ? g_runtime_invoke(contains_method, fallback_list, args, &exception) : nullptr;
    void *contained = !exception && boxed ? g_object_unbox(boxed) : nullptr;
    if (exception) return false;
    if (!contained || !*static_cast<uint8_t *>(contained)) {
        g_runtime_invoke(add_method, fallback_list, args, &exception);
        if (exception) return false;
    }
    // Always register Sarasa first, including when both roles are replaced. TMP
    // uses it for glyphs absent from a selected face and for stock-only labels.
    const auto selected=limbus_mod_fonts::read(font_file.substr(0,font_file.find_last_of('/')+1));
    limbus_mod_fonts::applied=selected;
    auto load_mod = [&](const std::string &path, bool body) -> limbus_managed::Ref {
        if (path.empty()) return {};
        auto ref=limbus_managed::retain(g_gc,new_managed_string(path));
        if (!ref) return {};
        auto face=create_localized_tmp_face(ref->get());
        if (face && body && !g_ui_font_root) g_ui_font_root=load_bundled_ui_font(ref->get());
        return face;
    };
    if (!selected.body.empty() || !selected.title.empty()) {
        g_body_mod_root=load_mod(selected.body,true);
        g_title_mod_root=selected.title==selected.body ? g_body_mod_root : load_mod(selected.title,false);
        auto &faces=limbus_mod_fonts::faces;
        faces.body=g_body_mod_root ? g_body_mod_root->get() : nullptr;
        faces.title=g_title_mod_root ? g_title_mod_root->get() : nullptr;
        append_native_metadata("font-state.log",faces.body ? "mod_body=ready" : "mod_body=bundled");
        append_native_metadata("font-state.log",faces.title ? "mod_title=ready" : "mod_title=bundled");
        LT_LOGI("Mod fonts loaded body=%d title=%d shared=%d",faces.body!=nullptr,faces.title!=nullptr,
                faces.body && faces.body==faces.title);
        if (g_ui_font_root) {
            g_ui_font=g_ui_font_root->get();
            g_ui_uses_system_font=false;
            append_native_metadata("font-state.log","legacy_font=mod-validated");
        }
    }
    if (!g_ui_font_root) {
        g_ui_font_root = load_bundled_ui_font(font_path);
        g_ui_uses_system_font = !g_ui_font_root;
        if (!g_ui_font_root) {
            auto name_root = limbus_managed::retain(g_gc, new_managed_string("sans-serif"));
            void *name = name_root ? name_root->get() : nullptr;
            int32_t size = 32;
            void *ui_args[] = {name, &size};
            void *font = name && g_create_dynamic_font_info ?
                    g_runtime_invoke(g_create_dynamic_font_info, nullptr, ui_args, &exception) : nullptr;
            if (!exception) g_ui_font_root = limbus_managed::retain(g_gc, font);
        }
        g_ui_font = g_ui_font_root ? g_ui_font_root->get() : nullptr;
        append_native_metadata("font-state.log", !g_ui_font ? "legacy_font=unavailable" :
                g_ui_uses_system_font ? "legacy_font=system-bold-fallback" : "legacy_font=bundled-validated");
    }
    return true;
}

bool ensure_tmp_font() {
    if (g_inside_font_init) return false;
    struct InitScope {
        InitScope() { g_inside_font_init = true; pthread_mutex_lock(&g_lock); }
        ~InitScope() { pthread_mutex_unlock(&g_lock); g_inside_font_init = false; }
    } scope;
    if (g_font_ready) return true;
    if (g_font_attempts >= 3 || !is_unity_main_thread() || !g_runtime_invoke ||
        !g_get_fallback_fonts_info || !g_object_get_class || !g_class_get_method || !g_object_unbox) return false;
    void *exception = nullptr;
    void *fallback_list = g_runtime_invoke(g_get_fallback_fonts_info, nullptr, nullptr, &exception);
    // Early resource workers / unavailable TMP settings do not spend the retry budget.
    if (exception || !fallback_list) return false;
    ++g_font_attempts;
    { NativeStartupTiming timing("chinese_font"); g_font_ready = prepare_tmp_font(fallback_list); }
    LT_LOGI("CJK font attempt=%u ready=%d threadCheck=%s", g_font_attempts, g_font_ready,
            g_current_thread_is_main_info ? "unity-api" : "init-thread-fallback");
    write_runtime_receipt((g_index.empty() && !g_live_resources) ? "no_index" :
            g_hook_installed ? "hooks_installed" : "hook_setup_incomplete");
    return g_font_ready;
}

bool invoke_float_getter(const void *method_info, void *instance, float *value) {
    if (method_info == nullptr || instance == nullptr || value == nullptr ||
        g_runtime_invoke == nullptr || g_object_unbox == nullptr) {
        return false;
    }
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(method_info, instance, nullptr, &exception);
    void *unboxed = exception == nullptr && boxed != nullptr ? g_object_unbox(boxed) : nullptr;
    if (unboxed == nullptr) return false;
    memcpy(value, unboxed, sizeof(*value));
    return true;
}

void invoke_float_setter(const void *method_info, void *instance, float value) {
    if (method_info == nullptr || instance == nullptr || g_runtime_invoke == nullptr) return;
    void *args[] = {&value};
    void *exception = nullptr;
    g_runtime_invoke(method_info, instance, args, &exception);
}

bool invoke_bool_getter(const void *method_info, void *instance, bool *value) {
    if (method_info == nullptr || instance == nullptr || value == nullptr ||
        g_runtime_invoke == nullptr || g_object_unbox == nullptr) {
        return false;
    }
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(method_info, instance, nullptr, &exception);
    void *unboxed = exception == nullptr && boxed != nullptr ? g_object_unbox(boxed) : nullptr;
    if (unboxed == nullptr) return false;
    uint8_t raw = 0;
    memcpy(&raw, unboxed, sizeof(raw));
    *value = raw != 0;
    return true;
}

void invoke_bool_setter(const void *method_info, void *instance, bool value) {
    if (method_info == nullptr || instance == nullptr || g_runtime_invoke == nullptr) return;
    uint8_t raw = value ? 1 : 0;
    void *args[] = {&raw};
    void *exception = nullptr;
    g_runtime_invoke(method_info, instance, args, &exception);
}

bool invoke_int_getter(const void *method_info, void *instance, int32_t *value) {
    if (method_info == nullptr || instance == nullptr || value == nullptr ||
        g_runtime_invoke == nullptr || g_object_unbox == nullptr) {
        return false;
    }
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(method_info, instance, nullptr, &exception);
    void *unboxed = exception == nullptr && boxed != nullptr ? g_object_unbox(boxed) : nullptr;
    if (unboxed == nullptr) return false;
    memcpy(value, unboxed, sizeof(*value));
    return true;
}

void invoke_int_setter(const void *method_info, void *instance, int32_t value) {
    if (method_info == nullptr || instance == nullptr || g_runtime_invoke == nullptr) return;
    void *args[] = {&value};
    void *exception = nullptr;
    g_runtime_invoke(method_info, instance, args, &exception);
}

void *invoke_object_getter(const void *method_info, void *instance) {
    if (method_info == nullptr || instance == nullptr || g_runtime_invoke == nullptr) return nullptr;
    void *exception = nullptr;
    void *result = g_runtime_invoke(method_info, instance, nullptr, &exception);
    return exception == nullptr ? result : nullptr;
}

void invoke_object_setter(const void *method_info, void *instance, void *value) {
    if (method_info == nullptr || instance == nullptr || g_runtime_invoke == nullptr) return;
    void *args[] = {value};
    void *exception = nullptr;
    g_runtime_invoke(method_info, instance, args, &exception);
}

bool read_tmp_wrapping(void *instance, int32_t *mode) {
    if (g_tmp_get_wrapping_mode_info && g_tmp_set_wrapping_mode_info)
        return invoke_int_getter(g_tmp_get_wrapping_mode_info, instance, mode) && *mode >= 0 && *mode <= 3;
    bool enabled = false;
    if (!invoke_bool_getter(g_tmp_get_word_wrapping_info, instance, &enabled)) return false;
    *mode = enabled ? 1 : 0;
    return true;
}

int32_t tmp_wrapping_mode(int32_t original, bool enabled) {
    return original >= 2 ? (enabled ? 2 : 3) : (enabled ? 1 : 0);
}

void write_tmp_wrapping(void *instance, int32_t mode) {
    if (g_tmp_get_wrapping_mode_info && g_tmp_set_wrapping_mode_info)
        invoke_int_setter(g_tmp_set_wrapping_mode_info, instance, mode);
    else invoke_bool_setter(g_tmp_set_word_wrapping_info, instance, mode == 1 || mode == 2);
}

struct ComponentRect {
    float width = 0.0f;
    float height = 0.0f;
    bool valid = false;
};

ComponentRect read_component_rect(void *instance, const void *get_rect_transform_info) {
    ComponentRect result;
    if (instance == nullptr || get_rect_transform_info == nullptr ||
        g_rect_transform_get_rect_info == nullptr || g_runtime_invoke == nullptr ||
        g_object_unbox == nullptr) {
        return result;
    }
    void *rect_transform = invoke_object_getter(get_rect_transform_info, instance);
    if (rect_transform == nullptr) return result;
    void *exception = nullptr;
    void *boxed_rect = g_runtime_invoke(
            g_rect_transform_get_rect_info, rect_transform, nullptr, &exception);
    void *unboxed_rect = exception == nullptr && boxed_rect != nullptr ?
            g_object_unbox(boxed_rect) : nullptr;
    if (unboxed_rect == nullptr) return result;
    // UnityEngine.Rect 的顺序为 x、y、width、height；这里只读取排版需要的后两个值。
    float rect_values[4] = {};
    memcpy(rect_values, unboxed_rect, sizeof(rect_values));
    result.width = rect_values[2];
    result.height = rect_values[3];
    result.valid = result.width > 0.0f && result.height > 0.0f &&
            result.width < 100000.0f && result.height < 100000.0f;
    return result;
}

std::string read_unity_object_name(void *instance) {
    std::string name;
    void *managed_name = invoke_object_getter(g_object_get_name_info, instance);
    if (managed_name == nullptr || g_string_length == nullptr || g_string_chars == nullptr) {
        return name;
    }
    int32_t length = g_string_length(managed_name);
    if (length < 0 || length > 1024 ||
        !utf16_to_utf8(g_string_chars(managed_name), length, &name)) {
        name.clear();
    }
    return name;
}


// Both paths keep the original loader/download semantics, then translate display JSON in memory.
void *translate_resource_json(const std::string &key, void *original) {
    if (!g_live_resources || !g_resource_bridge_method || g_inside_resource_read || !original ||
        key.empty() || key.size() > 1024 || !g_string_length || !g_string_chars) return original;
    const auto file = key.substr(key.rfind('/') == std::string::npos ? 0 : key.rfind('/') + 1);
    if (is_unity_main_thread() && font_observation_requested() && file.size() <= 128 &&
        (file.compare(0, 8, "rpg-loc-") == 0 ||
         (file.size() > 11 && file[2] == '_' && file.compare(3, 8, "rpg-loc-") == 0)) &&
        file.find_first_not_of("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-") == file.npos) {
        static std::unordered_set<std::string> observed;
        if (observed.size() < 64 && observed.insert(file).second)
            append_native_metadata("story-acquisition.log", ("resource=" + file).c_str());
    }
    if (file.compare(0, 3, "JP_") != 0 && file.compare(0, 3, "EN_") != 0 &&
            file.compare(0, 3, "KR_") != 0) return original;
    const int32_t length = g_string_length(original);
    if (length <= 0 || length > 16 * 1024 * 1024) return original;
    const uint16_t *chars = g_string_chars(original);
    int32_t first = 0;
    while (first < length && (chars[first] == 0xfeff || chars[first] == ' ' || chars[first] == '\r' ||
                             chars[first] == '\n' || chars[first] == '\t')) ++first;
    if (first == length || (chars[first] != '{' && chars[first] != '[')) return original;
    struct ReadScope { ReadScope() { g_inside_resource_read = true; } ~ReadScope() { g_inside_resource_read = false; } } reading;
    if (!ensure_tmp_font()) return original;
    auto retained = limbus_managed::retain(g_gc, original);
    if (!retained) return original;
    LimbusResourceJniScope jni;
    if (!jni.valid()) return original;
    auto env = jni.env;
    jstring resource = env->NewStringUTF(key.c_str()); // manifest keys are ASCII/UTF-8 asset identifiers
    jstring source = env->NewString(reinterpret_cast<const jchar *>(g_string_chars(retained->get())), length);
    if (!resource || !source || env->ExceptionCheck()) return original;
    auto output = static_cast<jstring>(env->CallStaticObjectMethod(nativeEngineClass, g_resource_bridge_method, resource, source));
    if (env->ExceptionCheck()) {
        const auto failures = g_live_resource_errors.fetch_add(1) + 1;
        if (failures == 1 || failures % 100 == 0) LT_LOGW("Live resource merge rejected count=%llu", static_cast<unsigned long long>(failures));
        return original;
    }
    if (!output) return original;
    const jsize size = env->GetStringLength(output);
    if (size <= 0 || size > 16 * 1024 * 1024) return original;
    const jchar *result = env->GetStringChars(output, nullptr);
    if (!result) return original;
    void *translated = g_string_new_utf16(reinterpret_cast<const uint16_t *>(result), size);
    env->ReleaseStringChars(output, result);
    if (!translated) return original;
    const auto hits = g_live_resource_hits.fetch_add(1) + 1;
    if (hits == 1 || hits % 100 == 0) {
        char event[100];
        snprintf(event, sizeof(event), "live_resource_merges=%llu", static_cast<unsigned long long>(hits));
        append_native_metadata("font-state.log", event);
        LT_LOGI("Live resource JSON merged count=%llu", static_cast<unsigned long long>(hits));
        pthread_mutex_lock(&g_lock);
        write_runtime_receipt(g_hook_installed ? "hooks_installed" : "index_loaded");
        pthread_mutex_unlock(&g_lock);
    }
    return translated;
}

typedef void *(*localize_resource_fn)(void *, void *, const void *);
localize_resource_fn g_original_localize_resource = nullptr;
localize_resource_fn g_original_rpg_localize_resource = nullptr;
acquisition0_fn g_original_text_asset_text = nullptr;
void *replacement_localize_resource(void *instance, void *path, const void *method) {
    void *original = g_original_localize_resource(instance, path, method);
    std::string key;
    const int32_t length = path && g_string_length ? g_string_length(path) : 0;
    if (length <= 0 || length > 1024 || !utf16_to_utf8(g_string_chars(path), length, &key)) return original;
    return translate_resource_json(key, original);
}
// RPG localization has its own file reader. Join the whole table while its
// exact locale, route file and line identities still exist, before registration
// discards the filename and identical lines become ambiguous across routes.
void *replacement_rpg_localize_resource(void *instance, void *path, const void *method) {
    void *original = g_original_rpg_localize_resource(instance, path, method);
    std::string key;
    const int32_t length = path && g_string_length ? g_string_length(path) : 0;
    if (length <= 0 || length > 1024 || !utf16_to_utf8(g_string_chars(path), length, &key)) return original;
    return translate_resource_json(key, original);
}
void *replacement_text_asset_text(void *instance, const void *method) {
    void *original = g_original_text_asset_text(instance, method);
    if (g_inside_resource_read || !is_unity_main_thread()) return original;
    return translate_resource_json(read_unity_object_name(instance), original);
}

std::string read_unity_parent_name(void *component) {
    void *transform = invoke_object_getter(g_component_get_transform_info, component);
    void *parent = invoke_object_getter(g_transform_get_parent_info, transform);
    return read_unity_object_name(parent);
}

float read_material_number(void *material, const char *property) {
    if (!material || !g_material_get_float_info || !g_object_unbox) return -999.0f;
    void *key = new_managed_string(property), *exception = nullptr;
    if (!key) return -999.0f;
    void *args[] = {key};
    void *boxed = g_runtime_invoke(g_material_get_float_info, material, args, &exception);
    void *raw = !exception && boxed ? g_object_unbox(boxed) : nullptr;
    float value = -999.0f;
    if (raw) memcpy(&value, raw, sizeof(value));
    return value;
}

// Only fixed UI glyphs survive; numeric values, tag arguments and other text
// (including possible user-generated names) are never written to diagnostics.
std::string popup_text_shape(const std::string &text) {
    const std::string allowed = "在后恢复脑啡肽制作模块要补充吗最大上限拥有使用狂气盒子取消确认。？：，";
    std::string shape;
    for (size_t i = 0; i < text.size() && shape.size() < 512;) {
        if (text[i] == '<') {
            auto end = text.find('>', i + 1);
            if (end != text.npos) {
                auto name_end = text.find_first_of("= >", i + 1);
                auto name = text.substr(i + 1, name_end - i - 1);
                auto bare = !name.empty() && name[0] == '/' ? name.substr(1) : name;
                bool known = bare == "font" || bare == "sprite" || bare == "nobr" ||
                        bare == "br" || bare == "noparse" || limbus_font_proof::decorative(name);
                shape += known ? "<" + name + ">" : "<?>";
                i = end + 1;
                continue;
            }
        }
        unsigned char c = text[i];
        size_t count = c < 128 ? 1 : ((c & 0xe0) == 0xc0 ? 2 : ((c & 0xf0) == 0xe0 ? 3 : 4));
        auto glyph = text.substr(i, count);
        if (c >= '0' && c <= '9') shape += '#';
        else if (c == ' ' || c == '\t' || c == '\n' || c == '\r') shape += '_';
        else if (c == ':' || c == '.' || c == '{' || c == '}' || c == '/') shape += c;
        else if (c >= 128 && allowed.find(glyph) != allowed.npos) shape += glyph;
        else shape += '?';
        i += count;
    }
    return shape;
}

bool is_translated_tmp_fragment(void *instance, void *managed_text, std::vector<void *> *literal_components = nullptr) {
    if (!instance || !managed_text || !g_string_length || !g_string_chars ||
        !g_transform_get_child_info || !g_transform_get_child_count_info ||
        !g_component_get_component_info || !g_behaviour_get_active_info || !g_tmp_runtime_type ||
        !g_component_get_game_object_info || !g_game_object_get_active_info) return false;
    auto length = g_string_length(managed_text);
    std::string text;
    if (length < 1 || length > 256 || !utf16_to_utf8(g_string_chars(managed_text), length, &text) ||
        !g_font_catalogue.fragment_candidate(text)) return false;
    static thread_local bool reading_group = false;
    if (reading_group) return false;
    struct Guard { bool &value; explicit Guard(bool &v) : value(v) { value = true; } ~Guard() { value = false; } } guard(reading_group);
    auto rejected = [&](const char *stage, int value) {
        if (text == "脑啡肽。") {
            auto row = std::string("fragment_group reject=") + stage + " value=" + std::to_string(value);
            static std::unordered_set<std::string> seen;
            if (seen.size() < 16 && seen.insert(row).second) append_native_metadata("font-state.log", row.c_str());
        }
        return false;
    };
    void *transform = invoke_object_getter(g_component_get_transform_info, instance);
    void *parent = invoke_object_getter(g_transform_get_parent_info, transform);
    int32_t count = 0;
    if (!parent || !invoke_int_getter(g_transform_get_child_count_info, parent, &count) || count < 3 || count > 17) return rejected("child_count", count);
    std::vector<std::string> parts;
    std::vector<void *> components;
    size_t target = 17;
    for (int32_t i = 0; i < count; ++i) {
        void *exception = nullptr;
        void *index_args[] = {&i};
        void *child = g_runtime_invoke(g_transform_get_child_info, parent, index_args, &exception);
        if (exception || !child) return rejected("child", i);
        void *game_object = invoke_object_getter(g_component_get_game_object_info, child);
        bool active_self = false;
        if (!game_object || !invoke_bool_getter(g_game_object_get_active_info, game_object, &active_self)) return rejected("active_self", i);
        // Ignore inactive pool templates, but allow a fully configured group
        // whose parent popup has not been enabled yet.
        if (!active_self) continue;
        void *type_args[] = {const_cast<void *>(g_tmp_runtime_type)};
        void *component = g_runtime_invoke(g_component_get_component_info, child, type_args, &exception);
        bool active = false;
        if (exception || !component) return rejected("text_component", i);
        if (!invoke_bool_getter(g_behaviour_get_active_info, component, &active)) return rejected("enabled", i);
        if (!active) continue;
        void *value = component == instance ? managed_text : invoke_object_getter(g_tmp_get_text_info, component);
        if (!value) return rejected("text", i);
        auto size = g_string_length(value);
        std::string part;
        if (size < 1 || size > 256 || !utf16_to_utf8(g_string_chars(value), size, &part)) return rejected("text_size", i);
        if (component == instance) target = parts.size();
        parts.push_back(std::move(part));
        components.push_back(component);
    }
    bool proven = g_font_catalogue.contains_fragments(parts, target);
    if (proven && literal_components) {
        for (size_t i = 0; i < parts.size(); i += 2) {
            if (g_font_catalogue.fragment_candidate(parts[i])) literal_components->push_back(components[i]);
        }
    }
    if (text == "脑啡肽。") {
        std::string row = "fragment_group count=" + std::to_string(count) + " match=" + (proven ? "1" : "0") + " parts=";
        for (const auto &part : parts) row += "[" + popup_text_shape(part) + "]";
        static std::string last;
        if (last != row) { last = row; append_native_metadata("font-state.log", row.c_str()); }
    }
    return proven;
}

bool is_announcer_description(void *instance) {
    int32_t expected = 0;
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_announcer_text_ids.find(instance);
    if (found != g_announcer_text_ids.end()) expected = found->second;
    pthread_mutex_unlock(&g_font_state_lock);
    int32_t current = 0;
    return expected && invoke_int_getter(g_object_get_instance_id_info, instance, &current) && current == expected;
}

// Only the verified NoticeUI body owns this identity. Never add notice prose to global terms/font catalogues.
bool is_notice_text(void *instance, void *managed = nullptr, bool require_translation = false) {
    pthread_mutex_lock(&g_font_state_lock);
    const bool registered = g_notice_texts.count(instance) != 0;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!registered) return false;
    int32_t id = 0;
    if (!invoke_int_getter(g_object_get_instance_id_info, instance, &id) || !id) return false;
    std::string text;
    if (require_translation) {
        if (!managed || !g_string_length || !g_string_chars) return false;
        auto length = g_string_length(managed);
        if (length < 1 || length > 256 * 1024 || !utf16_to_utf8(g_string_chars(managed), length, &text)) return false;
    }
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_notice_texts.find(instance);
    const bool valid = found != g_notice_texts.end() && found->second.id == id &&
        (!require_translation || (!found->second.translated.empty() && (found->second.translated == text || found->second.formatted == text)));
    pthread_mutex_unlock(&g_font_state_lock);
    return valid;
}

bool read_flow_text(void *managed, std::string *text) {
    if (!managed || !g_string_length || !g_string_chars) return false;
    const auto length = g_string_length(managed);
    return length >= 0 && length <= 16384 &&
            utf16_to_utf8(g_string_chars(managed), length, text) && text->size() <= 16384;
}

bool is_choice_text(void *instance, void *managed = nullptr) {
    // Do not call a Unity API for every TMP component; only registered event
    // targets need the instance-ID check. Native addresses alone are not IDs.
    pthread_mutex_lock(&g_font_state_lock);
    const bool registered = g_choice_targets.count(instance) != 0;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!registered) return false;
    int32_t id = 0;
    if (!invoke_int_getter(g_object_get_instance_id_info, instance, &id) || !id) return false;
    std::string text;
    if (managed && !read_flow_text(managed, &text)) return false;
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_choice_targets.find(instance);
    bool valid = found != g_choice_targets.end() && found->second.id == id &&
            (!managed || found->second.proof.matches(text));
    pthread_mutex_unlock(&g_font_state_lock);
    return valid;
}

void clear_choice_flow(void *owner) {
    pthread_mutex_lock(&g_font_state_lock);
    g_choice_owners.erase(owner);
    for (auto it = g_choice_targets.begin(); it != g_choice_targets.end();) {
        if (it->second.owner == owner) it = g_choice_targets.erase(it);
        else ++it;
    }
    pthread_mutex_unlock(&g_font_state_lock);
}

bool read_choice_list(void *list, std::string *complete, bool *verified) {
    if (!list || !g_object_get_class || !g_choice_result_log_class || !g_choice_result_log_field ||
        !g_field_get_value || !g_field_set_value) return false;
    void *klass = g_object_get_class(list);
    const void *count_method = find_collection_method(klass, "get_Count", {});
    const void *get_method = find_collection_method(klass, "get_Item", {"System.Int32"});
    int32_t count = 0;
    if (!get_method || !invoke_int_getter(count_method, list, &count) || count < 1 || count > 128) return false;
    *verified = true;
    const bool font_ready = ensure_tmp_font();
    for (int32_t i = 0; i < count; ++i) {
        void *args[] = {&i}, *exception = nullptr;
        void *log = g_runtime_invoke(get_method, list, args, &exception);
        if (exception || !log || g_object_get_class(log) != g_choice_result_log_class) return false;
        void *part = nullptr;
        g_field_get_value(log, g_choice_result_log_field, &part);
        // A reward-only log may have no text. Its reward identifier is outside
        // this display pass; continue validating the remaining textual logs.
        if (!part) continue;
        void *translated = font_ready ? translate_managed_string(part) : part;
        if (translated != part) g_field_set_value(log, g_choice_result_log_field, translated);
        part = translated;
        std::string text;
        if (exception || !read_flow_text(part, &text)) return false;
        if (i) *complete += '\n';
        *complete += text;
        if (complete->size() > 16384) return false;
        if (!limbus_font_proof::canonical(text).empty())
            *verified &= is_translated_managed_string(part);
    }
    if (!*verified) {
        pthread_mutex_lock(&g_font_state_lock);
        *verified = g_font_catalogue.contains(*complete) || g_recent_font_outputs.contains(*complete);
        pthread_mutex_unlock(&g_font_state_lock);
    }
    return true;
}

void bind_choice_target(void *owner, void *target, const std::string &text, bool verified, bool reflow = true) {
    int32_t owner_id = 0, target_id = 0;
    if (!owner || !target || !invoke_int_getter(g_object_get_instance_id_info, owner, &owner_id) ||
        !invoke_int_getter(g_object_get_instance_id_info, target, &target_id) || !owner_id || !target_id) return;
    ChoiceFlowState state;
    state.id = target_id;
    state.owner = owner;
    state.owner_id = owner_id;
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_choice_owners.find(owner);
    if (found != g_choice_owners.end() && found->second.id == owner_id && found->second.proof.matches(text))
        state.proof = found->second.proof;
    else state.proof.assign(text, verified, reflow);
    if (g_choice_targets.size() >= 32 && !g_choice_targets.count(target))
        g_choice_targets.erase(g_choice_targets.begin());
    g_choice_targets[target] = std::move(state);
    pthread_mutex_unlock(&g_font_state_lock);
}

void *prepare_tmp_text(void *instance, void *managed_text, bool restore_untranslated);
void prepare_choice_font(void *target, const std::string &text, bool verified);

void replacement_choice_set_total(void *instance, void *list, const void *method) {
    // Only the exact ChoiceEventResultLog display field is touched. Reward IDs
    // and the list's ordering/identity remain owned by the game.
    std::string text;
    bool verified = false;
    int32_t id = 0;
    const bool readable = read_choice_list(list, &text, &verified);
    if (invoke_int_getter(g_object_get_instance_id_info, instance, &id) && id) {
        ChoiceFlowState state;
        state.id = id;
        state.proof.assign(text, readable && verified, true);
        pthread_mutex_lock(&g_font_state_lock);
        // Coroutine factories can bind their target before SetTotalContent
        // executes. Refresh those bindings instead of discarding their role.
        for (auto it = g_choice_targets.begin(); it != g_choice_targets.end();) {
            if (it->second.owner != instance) { ++it; continue; }
            if (it->second.owner_id != id) it = g_choice_targets.erase(it);
            else { it->second.proof = state.proof; ++it; }
        }
        if (g_choice_owners.size() >= 32 && !g_choice_owners.count(instance))
            g_choice_owners.erase(g_choice_owners.begin());
        g_choice_owners[instance] = std::move(state);
        pthread_mutex_unlock(&g_font_state_lock);
    } else clear_choice_flow(instance);
    if (g_choice_content_field) {
        void *target = nullptr;
        g_field_get_value(instance, g_choice_content_field, &target);
        bind_choice_target(instance, target, text, readable && verified);
        prepare_choice_font(target, text, readable && verified);
    }
    g_original_choice_set_total(instance, list, method);
}

void prepare_choice_font(void *target, const std::string &text, bool verified) {
    if (!target || !verified || text.empty()) return;
    // The coroutine can measure the whole text before assigning its first line.
    // Bind proof first, then select the primary font before that measurement.
    void *managed = new_managed_string(text);
    if (managed) prepare_tmp_text(target, managed, false);
}

void replacement_choice_set_text(void *instance, void *source, const void *method) {
    void *translated = translate_managed_string(source);
    if (translated != source && !ensure_tmp_font()) translated = source;
    void *target = nullptr;
    g_field_get_value(instance, g_choice_content_field, &target);
    // Skip/instant display can bypass the coroutine factories entirely.
    std::string text;
    read_flow_text(translated, &text);
    bind_choice_target(instance, target, text, is_translated_managed_string(translated));
    prepare_choice_font(target, text, is_translated_managed_string(translated));
    g_original_choice_set_text(instance, translated, method);
}

void *replacement_choice_read_string(void *instance, void *target, void *source, const void *method) {
    void *translated = translate_managed_string(source);
    if (translated != source && !ensure_tmp_font()) translated = source;
    std::string text;
    read_flow_text(translated, &text);
    bind_choice_target(instance, target, text, is_translated_managed_string(translated));
    prepare_choice_font(target, text, is_translated_managed_string(translated));
    return g_original_choice_read_string(instance, target, translated, method);
}

void *replacement_choice_read_list(void *instance, void *target, void *list, const void *method) {
    std::string text;
    bool verified = false;
    if (!read_choice_list(list, &text, &verified)) { text.clear(); verified = false; }
    bind_choice_target(instance, target, text, verified);
    prepare_choice_font(target, text, verified);
    return g_original_choice_read_list(instance, target, list, method);
}

void *replacement_choice_read_gift(void *instance, void *target, void *list, const void *method) {
    std::string text;
    bool verified = false;
    if (!read_choice_list(list, &text, &verified)) { text.clear(); verified = false; }
    bind_choice_target(instance, target, text, verified);
    prepare_choice_font(target, text, verified);
    return g_original_choice_read_gift(instance, target, list, method);
}

void replacement_choice_button(void *instance, int32_t selection, void *message,
                                void *result_description, const void *method) {
    void *translated = translate_managed_string(message);
    void *translated_result = translate_managed_string(result_description);
    if ((translated != message || translated_result != result_description) && !ensure_tmp_font()) {
        translated = message;
        translated_result = result_description;
    }
    void *button = nullptr, *description = nullptr;
    g_field_get_value(instance, g_choice_button_text_field, &button);
    g_field_get_value(instance, g_choice_button_result_field, &description);
    std::string text, result;
    read_flow_text(translated, &text);
    bind_choice_target(instance, button, text, is_translated_managed_string(translated), false);
    prepare_choice_font(button, text, is_translated_managed_string(translated));
    read_flow_text(translated_result, &result);
    bind_choice_target(instance, description, result, is_translated_managed_string(translated_result), false);
    prepare_choice_font(description, result, is_translated_managed_string(translated_result));
    g_original_choice_button(instance, selection, translated, translated_result, method);
}

template<size_t Slot>
void *replacement_choice_content(void *instance, void *source, bool add_line_break, const void *method) {
    // This is the complete input before the game inserts automatic line breaks
    // and before its iterator factories can be inlined into MoveNext.
    void *prepared = source;
    std::string text;
    bool verified = false;
    if (Slot == 0) {
        prepared = translate_managed_string(source);
        verified = read_flow_text(prepared, &text) && is_translated_managed_string(prepared);
    } else if (!read_choice_list(source, &text, &verified)) { text.clear(); verified = false; }
    clear_choice_flow(instance);
    int32_t id = 0;
    if (invoke_int_getter(g_object_get_instance_id_info, instance, &id) && id) {
        ChoiceFlowState state;
        state.id = id; state.proof.assign(text, verified, true);
        pthread_mutex_lock(&g_font_state_lock);
        if (g_choice_owners.size() >= 32) g_choice_owners.erase(g_choice_owners.begin());
        g_choice_owners[instance] = std::move(state);
        pthread_mutex_unlock(&g_font_state_lock);
    }
    void *target = nullptr;
    g_field_get_value(instance, g_choice_content_field, &target);
    bind_choice_target(instance, target, text, verified);
    prepare_choice_font(target, text, verified);
    return g_original_choice_content[Slot](instance, prepared, add_line_break, method);
}

void replacement_choice_disable(void *instance, const void *method) {
    clear_choice_flow(instance);
    g_original_choice_disable(instance, method);
}

void replacement_choice_clear(void *instance, const void *method) {
    clear_choice_flow(instance);
    g_original_choice_clear(instance, method);
}

// Observation only: these labels select metadata; they do not grant font provenance.
bool find_tmp_component_state(void *instance, TmpComponentState *state);
void *material_main_texture(void *material);

float font_point_size(void *font) {
    if (!font || !g_font_face_info || !g_face_point_size_info || !g_runtime_invoke || !g_object_unbox) return -1;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(g_font_face_info, font, nullptr, &exception);
    auto root = !exception && boxed ? limbus_managed::retain(g_gc, boxed) : limbus_managed::Ref{};
    void *face = root ? g_object_unbox(root->get()) : nullptr;
    float point_size = -1;
    // runtime_invoke takes the unboxed receiver for a value-type instance method.
    if (face) invoke_float_getter(g_face_point_size_info, face, &point_size);
    return point_size;
}

int material_keyword(void *material, const char *keyword) {
    if (!material || !g_material_keyword_info || !g_runtime_invoke || !g_object_unbox) return -1;
    auto key = limbus_managed::retain(g_gc, new_managed_string(keyword));
    if (!key) return -1;
    void *args[] = {key->get()}, *exception = nullptr;
    void *boxed = g_runtime_invoke(g_material_keyword_info, material, args, &exception);
    void *unboxed = !exception && boxed ? g_object_unbox(boxed) : nullptr;
    return unboxed ? (*static_cast<uint8_t *>(unboxed) ? 1 : 0) : -1;
}

// Explicit, short-lived own-app diagnostics. Never collect displayed strings,
// account fields or persist an always-on UI walk in ordinary game sessions.
bool font_observation_requested() {
    timespec clock{};
    clock_gettime(CLOCK_BOOTTIME, &clock);
    const uint64_t now = clock.tv_sec * 1000ull + clock.tv_nsec / 1000000;
    static uint64_t next = 0, until = 0;
    if (now >= next) {
        next = now + 1000;
        until = 0;
        std::string path(g_active_pointer);
        const auto slash = path.rfind('/');
        if (slash != path.npos) {
            path.resize(slash);
            FILE *file = fopen((path + "/font-observe.until").c_str(), "r");
            if (file) {
                unsigned long long value = 0;
                if (fscanf(file, "%llu", &value) == 1 && value > now && value - now <= 300000)
                    until = value;
                fclose(file);
            }
        }
    }
    return now < until;
}

void observe_popup_font(void *instance, void *managed_text, bool legacy) {
    if (!instance || !managed_text || !g_string_length || !g_string_chars || !g_class_get_method) return;
    const auto length = g_string_length(managed_text);
    std::string text;
    const bool choice_text = !legacy && is_choice_text(instance);
    if (length < 0 || length > (choice_text ? 16384 : 512) ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &text)) return;
    int kind = 0;
    if (text.find("恢复") != text.npos && text.find("脑啡肽") != text.npos) kind = 1;
    else if (text.find("脑啡肽") != text.npos) kind = 2;
    else if (text.find("拥有") != text.npos) kind = 3;
    else if (text == "制作模块" || text == "使用狂气" || text == "使用盒子") kind = 4;
    else if (text == "取消" || text == "确认") kind = 5;
    else if (text == "在" || text == "后恢复") kind = 6;
    else if (text.find("■■■■■") != text.npos) kind = 7;
    else if (text == "实力" || text == "手" || text == "红派" || text == "瓦吉特" ||
             text == "指令" || text == "哔哔大人" || text == "火光" ||
             text == "学习" || text == "雨声") kind = 8;
    else if (text.find("镜") != text.npos || text.find("迷宫") != text.npos ||
             text.find("星芒") != text.npos || text.find("恩惠") != text.npos ||
             text.find("饰品") != text.npos || text.find("投影") != text.npos ||
             text.find("每周") != text.npos) kind = 9;
    else if (!legacy && is_announcer_description(instance)) kind = 10;
    else if (text == "经验" || text == "纺锤" || text == "有利属性" ||
             text == "难度" || text.find("采光") != text.npos || text.find("推荐等级") != text.npos ||
             text.find("额外奖励") != text.npos || text.find("每日加成") != text.npos) kind = 12;
    if (choice_text) kind = 11;
    const bool requested = font_observation_requested();
    if (!kind && requested) kind = 13;
    if (!kind) return;
    const auto shape = popup_text_shape(text);
    const bool proof = is_translated_managed_string(managed_text) ||
            (choice_text && is_choice_text(instance, managed_text)) ||
            (!legacy && is_translated_tmp_fragment(instance, managed_text));
    struct Sample { uint64_t next_ms = 0; std::string input; std::string last; };
    static std::unordered_map<void *, Sample> samples;
    if (samples.size() >= 128 && !samples.count(instance)) samples.erase(samples.begin());
    timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    uint64_t millis = now.tv_sec * 1000ull + now.tv_nsec / 1000000;
    auto &sample = samples[instance];
    const auto input = shape + (proof ? "+" : "-");
    // Event typing changes its input every frame. Keep metadata sampling off
    // that hot path even when the next visible character changes the shape.
    if (millis < sample.next_ms && (choice_text || requested || sample.input == input)) return;
    sample.input = input;
    sample.next_ms = millis + 5000;
    TmpComponentState saved;
    const bool saved_state = !legacy && find_tmp_component_state(instance, &saved);
    void *font = invoke_object_getter(legacy ? g_ui_get_font_info : g_tmp_get_font_info, instance);
    void *material = legacy ? nullptr : invoke_object_getter(g_tmp_get_shared_material_info, instance);
    auto font_name = read_unity_object_name(font);
    font_name.resize(std::min<size_t>(font_name.size(), 96));
    for (auto &c : font_name) if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ||
            (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.')) c = '_';
    void *klass = g_object_get_class(instance);
    int32_t style = -1, weight = -1;
    invoke_int_getter(g_class_get_method(klass, "get_fontStyle", 0), instance, &style);
    if (!legacy) invoke_int_getter(g_class_get_method(klass, "get_fontWeight", 0), instance, &weight);
    int32_t overflow = -1;
    bool wrapping = false;
    if (!legacy) {
        invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &overflow);
        invoke_bool_getter(g_tmp_get_word_wrapping_info, instance, &wrapping);
    }
    ComponentRect rect = read_component_rect(instance, legacy ? g_ui_get_rect_transform_info : g_tmp_get_rect_transform_info);
    void *source_material = saved_state ? saved.shared_material : material;
    void *source_font = saved_state ? saved.font : font;
    float font_size = -1, font_min = -1, font_max = -1;
    bool auto_size = false;
    int32_t padding = -1, source_padding = -1;
    if (!legacy) {
        invoke_float_getter(g_tmp_get_font_size_info, instance, &font_size);
        invoke_float_getter(g_tmp_get_font_size_min_info, instance, &font_min);
        invoke_float_getter(g_tmp_get_font_size_max_info, instance, &font_max);
        invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &auto_size);
        invoke_int_getter(g_font_atlas_padding_info, font, &padding);
        invoke_int_getter(g_font_atlas_padding_info, source_font, &source_padding);
    }
    void *atlas = legacy ? nullptr : material_main_texture(material);
    void *font_material = !legacy && font ? invoke_object_getter(g_tmp_font_get_material_info, font) : nullptr;
    const bool atlas_matches = atlas && atlas == material_main_texture(font_material);
    uint64_t text_hash = 14695981039346656037ull;
    for (unsigned char c : text) text_hash = (text_hash ^ c) * 1099511628211ull;
    char row[3072];
    snprintf(row, sizeof(row), "kind=%d type=%s component=%p proof=%d primary=%d font=%s style=%d weight=%d material=%p converted=%d dilate=%.4f normal=%.4f bold=%.4f outline=%.4f scale=%.4f gradient=%.4f shadow_x=%.4f shadow_y=%.4f shadow_softness=%.4f shadow_dilate=%.4f tags_font=%d tags_sprite=%d wrap=%d overflow=%d rect=%.1fx%.1f breaks=%zu text_hash=%016llx size=%.2f auto=%d min=%.2f max=%.2f point=%.2f padding=%d source_point=%.2f source_padding=%d atlas_match=%d underlay_on=%d underlay_inner=%d scale_c=%.4f source_material=%p source_gradient=%.4f source_shadow_x=%.4f source_shadow_y=%.4f source_shadow_softness=%.4f source_shadow_dilate=%.4f shape=%s",
            kind, legacy ? "ui" : "tmp", instance, proof,
            font && (legacy ? font == g_ui_font : limbus_mod_fonts::faces.owns(font,g_tmp_font_asset)), font_name.c_str(), style, weight,
            material, g_converted_font_materials.find(material) != nullptr,
            read_material_number(material, "_FaceDilate"), read_material_number(material, "_WeightNormal"),
            read_material_number(material, "_WeightBold"), read_material_number(material, "_OutlineWidth"),
            read_material_number(material, "_ScaleRatioA"), read_material_number(material, "_GradientScale"),
            read_material_number(material, "_UnderlayOffsetX"), read_material_number(material, "_UnderlayOffsetY"),
            read_material_number(material, "_UnderlaySoftness"), read_material_number(material, "_UnderlayDilate"),
            text.find("<font") != text.npos, text.find("<sprite") != text.npos,
            wrapping, overflow, rect.width, rect.height,
            static_cast<size_t>(std::count(text.begin(), text.end(), '\n')),
            static_cast<unsigned long long>(text_hash), font_size, auto_size, font_min, font_max,
            legacy ? -1 : font_point_size(font), padding, legacy ? -1 : font_point_size(source_font), source_padding,
            atlas_matches, material_keyword(material, "UNDERLAY_ON"), material_keyword(material, "UNDERLAY_INNER"),
            read_material_number(material, "_ScaleRatioC"), source_material,
            read_material_number(source_material, "_GradientScale"), read_material_number(source_material, "_UnderlayOffsetX"),
            read_material_number(source_material, "_UnderlayOffsetY"), read_material_number(source_material, "_UnderlaySoftness"),
            read_material_number(source_material, "_UnderlayDilate"), shape.c_str());
    if (requested) {
        auto clean_name = [](std::string value) {
            value.resize(std::min<size_t>(value.size(), 80));
            for (char &c : value) if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ||
                    (c >= '0' && c <= '9') || strchr("_-.[]", c))) c = '_';
            return value;
        };
        const auto node = clean_name(read_unity_object_name(instance));
        const auto parent = clean_name(read_unity_parent_name(instance));
        char identity[256];
        snprintf(identity, sizeof(identity), "component=%p node=%s parent=%s source_wrap=%d source_overflow=%d",
                instance, node.c_str(), parent.c_str(), saved_state ? saved.wrapping.original : -1,
                saved_state ? saved.overflow.original : -1);
        append_native_metadata("font-observe.log", identity);
        append_native_metadata("font-observe.log", row);
    }
    if (sample.last == row) return;
    sample.last = row;
    if (kind != 13) append_native_metadata("font-state.log", row);
}

bool unity_object_alive(void *instance) {
    if (!instance || !g_object_is_alive_info) return false;
    void *args[] = {instance}, *exception = nullptr;
    void *boxed = g_runtime_invoke(g_object_is_alive_info, nullptr, args, &exception);
    return !exception && boxed && *static_cast<uint8_t *>(g_object_unbox(boxed));
}

int32_t component_id(void *instance) {
    int32_t id = 0;
    if (!invoke_int_getter(g_object_get_instance_id_info, instance, &id)) return 0;
    return id;
}

bool capture_tmp_component_state(void *instance, void *font, TmpComponentState *state) {
    int32_t id = component_id(instance);
    if (!id || !g_object_is_alive_info) return false;
    TmpComponentState candidate;
    candidate.font = font;
    candidate.font_root = limbus_managed::retain(g_gc, font);
    if (font && !candidate.font_root) return false;
    candidate.shared_material = invoke_object_getter(g_tmp_get_shared_material_info, instance);
    candidate.material_root = limbus_managed::retain(g_gc, candidate.shared_material);
    if (candidate.shared_material && !candidate.material_root) return false;
    pthread_mutex_lock(&g_font_state_lock);
    if (auto previous = g_original_tmp_states.find(instance, id)) {
        candidate.wrapping = previous->wrapping; candidate.overflow = previous->overflow;
        candidate.spacing = previous->spacing;
        candidate.line_adjustment = previous->line_adjustment;
        candidate.label_size = previous->label_size;
        candidate.right_margin = previous->right_margin;
        // Changing the font/material must not adopt our fitted rectangle as
        // the game's authored layout. Keep its restore ownership across capture.
        candidate.passive_width = previous->passive_width;
        candidate.passive_panel_width = previous->passive_panel_width;
        candidate.passive_text_width = previous->passive_text_width;
        candidate.row_left = previous->row_left;
        candidate.row_top = previous->row_top; candidate.row_bottom = previous->row_bottom;
        candidate.row_alignment = previous->row_alignment;
    }
    bool saved = g_original_tmp_states.put(instance, id, candidate);
    pthread_mutex_unlock(&g_font_state_lock);
    if (saved && state) *state = candidate;
    return saved;
}

bool find_tmp_component_state(void *instance, TmpComponentState *state) {
    int32_t id = component_id(instance);
    if (!id) return false;
    pthread_mutex_lock(&g_font_state_lock);
    // Also collect when a page reuses existing components without new captures.
    static uint32_t reads = 0;
    if ((++reads & 63) == 0) g_original_tmp_states.collect(16);
    auto saved = g_original_tmp_states.find(instance, id);
    bool found = saved != nullptr;
    if (found && state != nullptr) *state = *saved;
    pthread_mutex_unlock(&g_font_state_lock);
    return found;
}

bool retain_tmp_material(void *material) {
    if (!g_runtime_invoke || !g_retain_fallback_material_info || !g_release_fallback_material_info) return false;
    void *args[] = {material}, *exception = nullptr;
    g_runtime_invoke(g_retain_fallback_material_info, nullptr, args, &exception);
    return exception == nullptr;
}

void *material_main_texture(void *material) {
    if (!material || !g_material_get_texture_info || !g_runtime_invoke) return nullptr;
    auto name = limbus_managed::retain(g_gc, new_managed_string("_MainTex"));
    if (!name) return nullptr;
    void *args[] = {name->get()}, *exception = nullptr;
    void *texture = g_runtime_invoke(g_material_get_texture_info, material, args, &exception);
    return exception ? nullptr : texture;
}

bool material_crc(void *material, uint32_t *value) {
    if (!material || !value || !g_material_compute_crc_info || !g_runtime_invoke || !g_object_unbox) return false;
    void *exception = nullptr;
    void *boxed = g_runtime_invoke(g_material_compute_crc_info, material, nullptr, &exception);
    void *unboxed = !exception && boxed ? g_object_unbox(boxed) : nullptr;
    if (!unboxed) return false;
    memcpy(value, unboxed, sizeof(*value));
    return true;
}

limbus_managed::Registry<limbus_font_scale::Basis> g_material_scales(g_gc, 16384);
typedef void (*shader_ratios_fn)(void *, const void *);
shader_ratios_fn g_original_shader_ratios = nullptr;
const void *g_shader_ratios_info = nullptr;

void replacement_shader_ratios(void *material, const void *method) {
    g_original_shader_ratios(material, method);
    if (!material || !g_material_set_float_info) return;
    limbus_font_scale::Basis basis;
    pthread_mutex_lock(&g_font_state_lock);
    if (const auto saved = g_material_scales.find(material, component_id(material))) basis = *saved;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!basis.valid()) return;
    const float gradient = read_material_number(material, "_GradientScale");
    if (!std::isfinite(gradient) || gradient <= 1) return;
    limbus_font_scale::Style style;
    style.face = read_material_number(material, "_FaceDilate");
    style.outline = read_material_number(material, "_OutlineWidth");
    style.softness = read_material_number(material, "_OutlineSoftness");
    style.glow_offset = read_material_number(material, "_GlowOffset");
    style.glow_outer = read_material_number(material, "_GlowOuter");
    style.shadow_x = read_material_number(material, "_UnderlayOffsetX");
    style.shadow_y = read_material_number(material, "_UnderlayOffsetY");
    style.shadow_dilate = read_material_number(material, "_UnderlayDilate");
    style.shadow_softness = read_material_number(material, "_UnderlaySoftness");
    style.ratios_off = material_keyword(material, "RATIOS_OFF") == 1;
    const auto ratios = limbus_font_scale::calculate(basis, style, gradient);
    if (!std::isfinite(ratios.a) || !std::isfinite(ratios.b) || !std::isfinite(ratios.c)) return;
    const char *names[] = {"_ScaleRatioA", "_ScaleRatioB", "_ScaleRatioC"};
    float values[] = {ratios.a, ratios.b, ratios.c};
    for (size_t i = 0; i < 3; ++i) {
        auto name = limbus_managed::retain(g_gc, new_managed_string(names[i]));
        if (!name) return;
        void *args[] = {name->get(), &values[i]}, *exception = nullptr;
        g_runtime_invoke(g_material_set_float_info, material, args, &exception);
        if (exception) return;
    }
}

void bind_tmp_material_scale(void *material, void *source, const TmpComponentState &state) {
    if (!material || !source || !state.font || !g_original_shader_ratios) return;
    const auto id = component_id(material);
    if (!id) return;
    limbus_font_scale::Basis basis;
    pthread_mutex_lock(&g_font_state_lock);
    if (auto saved = g_material_scales.find(material, id)) basis = *saved;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!basis.valid()) {
        void *original = invoke_object_getter(g_tmp_font_get_material_info, state.font);
        void *source_atlas = material_main_texture(source);
        // For a game-owned Chinese-atlas clone the saved original preset is the
        // source of units. Unknown foreign inline fonts are never guessed.
        if (!original || !source_atlas || source_atlas != material_main_texture(original)) return;
        basis = {font_point_size(state.font), read_material_number(source, "_GradientScale"),
                 read_material_number(source, "_WeightNormal"), read_material_number(source, "_WeightBold"),
                 font_point_size(g_tmp_font_asset)};
        if (!basis.valid()) return;
        pthread_mutex_lock(&g_font_state_lock);
        g_material_scales.collect(8);
        const bool saved = g_material_scales.put(material, id, basis);
        pthread_mutex_unlock(&g_font_state_lock);
        if (!saved) return;
    }
    replacement_shader_ratios(material, g_shader_ratios_info);
}

void release_tmp_material(void *material) {
    if (!g_runtime_invoke || !g_release_fallback_material_info) return;
    void *args[] = {material}, *exception = nullptr;
    // TMP defers destruction to its own render-loop cleanup. It is safe to
    // release the old lease immediately before assigning the new material.
    g_runtime_invoke(g_release_fallback_material_info, nullptr, args, &exception);
}

void *translated_tmp_material(void *instance, void *requested_material) {
    TmpComponentState state;
    if (!instance || instance==g_language_font_update_target || !g_tmp_get_font) return requested_material;
    void *face=g_tmp_get_font(instance,g_tmp_get_font_info);
    if (!limbus_mod_fonts::faces.owns(face,g_tmp_font_asset)) {
        return requested_material;
    }
    // 游戏会在页签选择、E.G.O 等级切换和角色刷新时重新写入原日文字体材质。
    // 材质仍指向旧图集时，即使文本和中文字体正确，也会随机显示成黑块、黄块或碎字。
    void *font_material = invoke_object_getter(
            g_tmp_font_get_material_info, face);
    if (font_material == nullptr) return requested_material;
    // Losing restoration metadata must never bind the Japanese atlas to a
    // Chinese font. The matching default is safer than corrupt glyph sampling.
    if (!find_tmp_component_state(instance, &state)) return font_material;
    int32_t id = component_id(instance);
    auto assign_lease = [&](limbus_font_materials::Lease lease) {
        pthread_mutex_lock(&g_font_state_lock);
        auto saved = g_original_tmp_states.find(instance, id);
        if (saved) {
            // Sharing a converted preset must carry its real source too. A
            // Chinese-atlas instance is styling input, never a Japanese restore preset.
            if (lease && lease->restores_source() && lease->source()) {
                saved->shared_material = lease->source();
                saved->material_root = lease->source_root();
            }
            saved->converted_material = std::move(lease);
        }
        pthread_mutex_unlock(&g_font_state_lock);
    };
    if (requested_material == nullptr || requested_material == font_material) {
        assign_lease({});
        return font_material;
    }
    if (auto lease = g_converted_font_materials.find(requested_material)) {
        if (material_main_texture(requested_material)==material_main_texture(font_material)) {
            assign_lease(std::move(lease));
            return requested_material;
        }
        // A pooled component can move from a body to a title atlas. Convert
        // the original game preset, never use a lease backed by the other face.
        requested_material=lease->source();
        if (!requested_material) return font_material;
    }
    // Keep the latest game preset for recycled components, including selection
    // and disabled states. TMP's material manager copies style but replaces the
    // atlas and its metrics, preventing a Japanese atlas or lost outline.
    const bool known_source = state.converted_material &&
            state.converted_material->source() == requested_material;
    void *source_atlas = material_main_texture(requested_material);
    void *chinese_atlas = material_main_texture(font_material);
    if (source_atlas && chinese_atlas && source_atlas == chinese_atlas) {
        // TMP's fontMaterial getter creates a game-owned instance without going
        // through either setter. It already samples our atlas. Converting it
        // again renders a snapshot while the game animates the original, and
        // the next getter can create another needless copy. Keep its identity
        // and leave the original-font restoration preset intact.
        bind_tmp_material_scale(requested_material, state.shared_material, state);
        assign_lease({});
        return requested_material;
    }
    auto material_root = known_source ? state.converted_material->source_root() :
            (state.shared_material == requested_material && state.material_root ? state.material_root :
             limbus_managed::retain(g_gc, requested_material));
    if (!material_root) { assign_lease({}); return font_material; }
    bool restores_source = known_source && state.converted_material->restores_source();
    if (!known_source) {
        restores_source = source_atlas && chinese_atlas && source_atlas != chinese_atlas;
    }
    if (restores_source) {
        pthread_mutex_lock(&g_font_state_lock);
        auto saved = g_original_tmp_states.find(instance, id);
        if (saved) { saved->shared_material = requested_material; saved->material_root = material_root; }
        pthread_mutex_unlock(&g_font_state_lock);
    }
    if (g_get_fallback_material_info == nullptr || g_retain_fallback_material_info == nullptr ||
        g_release_fallback_material_info == nullptr) { assign_lease({}); return font_material; }
    void *args[] = {requested_material, font_material};
    void *exception = nullptr;
    // Even a known source preset may have changed in place. Let TMP refresh its
    // own cached conversion instead of returning our previous material blindly.
    void *converted = g_runtime_invoke(g_get_fallback_material_info, nullptr, args, &exception);
    if (exception != nullptr || converted == nullptr) { assign_lease({}); return font_material; }
    bind_tmp_material_scale(converted, requested_material, state);
    auto lease = g_converted_font_materials.acquire(converted, retain_tmp_material, release_tmp_material,
            std::move(material_root), restores_source);
    if (!lease) { assign_lease({}); return font_material; }
    // Only live component records hold strong leases. New presets retain their
    // own style even after more than 128 materials have been visited.
    assign_lease(std::move(lease));
    return converted;
}

void refresh_tmp_component_material(void *instance, bool schedule_mesh = false) {
    TmpComponentState state;
    if (!g_tmp_get_shared_material_info || !find_tmp_component_state(instance, &state)) return;
    void *current = invoke_object_getter(g_tmp_get_shared_material_info, instance);
    void *source = current;
    if (state.converted_material && state.converted_material->get() == current &&
        state.converted_material->source()) source = state.converted_material->source();
    void *converted = translated_tmp_material(instance, source);
    if (!converted) return;
    if (converted != current) invoke_object_setter(g_tmp_set_shared_material_info, instance, converted);
    uint32_t checksum = 0;
    const bool known_crc = material_crc(converted, &checksum);
    if (state.padded_material == converted &&
        (!known_crc || (state.has_padded_crc && state.padded_crc == checksum))) return;
    // A Unity version without ComputeCRC still gets padding on material changes,
    // but cannot enter a perpetual dirty/reparse loop on the same material.
    // The source can change in place while the converted pointer stays equal.
    // TMP's public setter then short-circuits, leaving old outline/shadow padding.
    // Resolve the concrete override: TMP_Text's base UpdateMeshPadding is empty.
    if (!g_object_get_class || !g_class_get_method || !g_runtime_invoke) return;
    void *klass = g_object_get_class(instance);
    if (!klass) return;
    const void *padding = g_class_get_method(klass, "UpdateMeshPadding", 0);
    if (!padding) return;
    void *exception = nullptr;
    g_runtime_invoke(padding, instance, nullptr, &exception);
    if (!exception) {
        // GetPadding can update shader ratios; remember the post-update CRC so
        // an unchanged parse does not mark this component dirty again.
        const bool padded_crc = material_crc(converted, &checksum);
        const auto id = component_id(instance);
        pthread_mutex_lock(&g_font_state_lock);
        auto saved = g_original_tmp_states.find(instance, id);
        if (saved) {
            saved->padded_material = converted;
            saved->padded_crc = checksum;
            saved->has_padded_crc = padded_crc;
        }
        pthread_mutex_unlock(&g_font_state_lock);
        // Outside ParseInputText, changing padding alone does not enqueue a
        // Canvas rebuild. Enqueue once after recording the new CRC, avoiding
        // reparse loops while keeping widened outlines/shadows inside the mesh.
        if (schedule_mesh) {
            const void *dirty = g_class_get_method(klass, "SetVerticesDirty", 0);
            if (dirty) g_runtime_invoke(dirty, instance, nullptr, &exception);
        }
    }
}

void replacement_material_write(void *instance, const void *method) {
    g_original_material_write(instance, method);
    if (!instance || !g_tmp_font_asset || !g_tmp_get_font || !g_material_writer_get_text_info) return;
    void *text = invoke_object_getter(g_material_writer_get_text_info, instance);
    if (text && text != g_language_font_update_target &&
        limbus_mod_fonts::faces.owns(g_tmp_get_font(text, g_tmp_get_font_info),g_tmp_font_asset))
        refresh_tmp_component_material(text, true);
}

void replacement_tmp_set_shared_material(void *instance, void *material, const void *method) {
    g_original_tmp_set_shared_material(
            instance, translated_tmp_material(instance, material), method);
}

void replacement_tmp_set_material(void *instance, void *material, const void *method) {
    g_original_tmp_set_material(
            instance, translated_tmp_material(instance, material), method);
}

// Inline TMP styles bypass both material setters. Keep conversion local to
// this component's parser; never replace a globally cached game material.
thread_local void *g_inline_material_target = nullptr;
limbus_managed::Registry<std::vector<limbus_font_materials::Lease>> g_inline_materials(g_gc, 16384);
typedef bool (*tmp_validate_tag_fn)(void *, void *, int32_t, int32_t *, const void *);
typedef int32_t (*tmp_add_material_fn)(void *, void *, void **, void *, const void *);
tmp_validate_tag_fn g_original_tmp_validate_tag = nullptr;
tmp_add_material_fn g_original_tmp_add_material = nullptr;
const void *g_tmp_current_font_field = nullptr;
const void *g_tmp_current_material_field = nullptr;

void clear_inline_tmp_materials(void *instance) {
    std::vector<limbus_font_materials::Lease> previous;
    pthread_mutex_lock(&g_font_state_lock);
    g_inline_materials.take(instance, component_id(instance), &previous);
    g_inline_materials.collect(8);
    pthread_mutex_unlock(&g_font_state_lock);
    // Release outside the registry lock. TMP defers destruction to render cleanup.
}

void *inline_tmp_material(void *instance, void *material) {
    TmpComponentState state;
    if (!instance || !material || !g_tmp_font_asset ||
        !find_tmp_component_state(instance, &state) || !g_get_fallback_material_info) return material;
    void *face=g_tmp_get_font ? g_tmp_get_font(instance,g_tmp_get_font_info) : nullptr;
    if (!limbus_mod_fonts::faces.owns(face,g_tmp_font_asset)) return material;
    void *font_material = invoke_object_getter(g_tmp_font_get_material_info, face);
    if (!font_material || material == font_material) return material;
    void *source_atlas = material_main_texture(material), *target_atlas = material_main_texture(font_material);
    if (!source_atlas || !target_atlas || source_atlas == target_atlas) return material;
    const int32_t id = component_id(instance);
    if (!id) return material;
    pthread_mutex_lock(&g_font_state_lock);
    const auto saved = g_inline_materials.find(instance, id);
    const bool full = saved && saved->size() >= 64 && std::none_of(saved->begin(), saved->end(),
            [&](const limbus_font_materials::Lease &lease) { return lease->source() == material; });
    pthread_mutex_unlock(&g_font_state_lock);
    if (full) return material;
    auto root = limbus_managed::retain(g_gc, material);
    if (!root) return material;
    void *args[] = {material, font_material}, *exception = nullptr;
    void *converted = g_runtime_invoke(g_get_fallback_material_info, nullptr, args, &exception);
    if (exception || !converted) return material;
    bind_tmp_material_scale(converted, material, state);
    auto lease = g_converted_font_materials.acquire(converted, retain_tmp_material, release_tmp_material,
            std::move(root), true);
    if (!lease) return material;
    pthread_mutex_lock(&g_font_state_lock);
    auto leases = g_inline_materials.find(instance, id);
    bool retained = true;
    if (!leases) retained = g_inline_materials.put(instance, id, {lease});
    else if (std::none_of(leases->begin(), leases->end(),
            [&](const limbus_font_materials::Lease &value) { return value->get() == converted; })) leases->push_back(lease);
    pthread_mutex_unlock(&g_font_state_lock);
    return retained ? converted : material;
}

int32_t replacement_tmp_add_material(void *material, void *font, void **references, void *lookup, const void *method) {
    void *converted = font && limbus_mod_fonts::faces.owns(font,g_tmp_font_asset) && g_inline_material_target ?
            inline_tmp_material(g_inline_material_target, material) : material;
    return g_original_tmp_add_material(converted, font, references, lookup, method);
}

bool replacement_tmp_validate_tag(void *instance, void *text, int32_t start, int32_t *end, const void *method) {
    struct Scope {
        void *previous;
        explicit Scope(void *target) : previous(g_inline_material_target) { g_inline_material_target = target; }
        ~Scope() { g_inline_material_target = previous; }
    } scope(instance);
    const bool valid = g_original_tmp_validate_tag(instance, text, start, end, method);
    if (valid && instance && g_field_get_value && g_field_set_value &&
        g_tmp_current_font_field && g_tmp_current_material_field) {
        void *font = nullptr, *material = nullptr;
        g_field_get_value(instance, g_tmp_current_font_field, &font);
        g_field_get_value(instance, g_tmp_current_material_field, &material);
        if (font && limbus_mod_fonts::faces.owns(font,g_tmp_font_asset)) {
            void *converted = inline_tmp_material(instance, material);
            // IL2CPP reference fields receive the object, not its address.
            // Passing &converted stores a dangling stack pointer in TMP's
            // m_currentMaterial, which its later mesh/animation pass dereferences.
            if (converted != material) g_field_set_value(instance, g_tmp_current_material_field, converted);
        }
    }
    return valid;
}

void restore_fixed_label_size(void *instance, const TmpComponentState &state) {
    float current = 0;
    bool automatic = true;
    if (invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &automatic) && !automatic &&
            invoke_float_getter(g_tmp_get_font_size_info, instance, &current) && state.label_size.restore(current))
        invoke_float_setter(g_fixed_label_size_info, instance, state.label_size.original);
}

struct TextRowBinding {
    void *type = nullptr;
    const void *target = nullptr, *counter = nullptr;
};
TextRowBinding g_skill_label_owner, g_material_label_owner, g_exp_gain_owner, g_mirror_reward_exp_owner;
struct SkillDescriptionBinding {
    TextRowBinding row;
    bool wrap_before_assignment = false;
};
SkillDescriptionBinding g_skill_description_owners[8];
void *g_mirror_finished_type = nullptr;
TextRowBinding g_tutorial_label_owner, g_card_title_owner, g_card_upper_title_owner;
TextRowBinding g_battle_tutorial_body_owner, g_battle_tutorial_popup_owner;
TextRowBinding g_observation_balance_owner;
TextRowBinding g_ego_passive_heading_owner, g_ego_passive_box_owner;
constexpr const char *kEgoPassiveHeadingLog = "ego-passive-heading.log";
void *g_ego_passive_box_class = nullptr;
const void *g_is_ego_passive_field = nullptr;
const void *g_ego_width_area=nullptr, *g_ego_width_panel=nullptr, *g_ego_width_count=nullptr;
const void *g_ego_width_box=nullptr, *g_ego_width_body=nullptr;
const void *g_ego_width_pivot=nullptr, *g_ego_width_get_position=nullptr, *g_ego_width_set_position=nullptr;
void restore_passive_width(void *heading, void *target);
void fit_passive_width(void *box, void *heading, void *target);
tmp_parse_input_fn g_original_ego_passive_update_layout = nullptr;
TextRowBinding g_announcer_name_owners[5];
const void *g_announcer_detail_frame = nullptr, *g_announcer_detail_body = nullptr;
const void *g_text_transform_point = nullptr, *g_text_inverse_point = nullptr;
const void *g_text_owner_info = nullptr, *g_text_margin_set_info = nullptr;
const void *g_text_relative_bounds_info = nullptr;
const void *g_text_vertical_get_info = nullptr, *g_text_vertical_set_info = nullptr;
const void *g_tmp_measuring_field = nullptr;

// Match the actual field on a typed owner, not a node name, a translated word,
// or an ancestor's presence alone. Other text in the same panel is unaffected.
void *text_layout_owner(void *target, const TextRowBinding &binding) {
    if (!target || !binding.type || !binding.target || !g_text_owner_info ||
            !g_runtime_invoke || !g_field_get_value) return nullptr;
    // The shipped Unity player retains the Type + includeInactive overload;
    // its one-argument Type overload can be stripped from IL2CPP metadata.
    bool include_inactive = true;
    void *args[] = {binding.type, &include_inactive}, *error = nullptr;
    void *owner = g_runtime_invoke(g_text_owner_info, target, args, &error);
    if (error || !owner) return nullptr;
    void *actual = nullptr;
    g_field_get_value(owner, binding.target, &actual);
    return actual == target ? owner : nullptr;
}

bool is_announcer_name(void *target) {
    for (const auto &binding : g_announcer_name_owners)
        if (text_layout_owner(target, binding)) return true;
    return false;
}

const SkillDescriptionBinding *skill_description_binding(void *target) {
    for (const auto &binding : g_skill_description_owners)
        if (text_layout_owner(target, binding.row)) return &binding;
    return nullptr;
}

bool read_text_margin(void *target, float (&margin)[4]) {
    if (!g_fixed_label_margin_info || !g_runtime_invoke || !g_object_unbox) return false;
    void *error = nullptr;
    void *boxed = g_runtime_invoke(g_fixed_label_margin_info, target, nullptr, &error);
    const auto *value = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
    if (!value) return false;
    for (int i = 0; i < 4; ++i) { if (!std::isfinite(value[i])) return false; margin[i] = value[i]; }
    return true;
}

bool write_text_margin(void *target, float (&margin)[4]) {
    if (!g_text_margin_set_info || !g_runtime_invoke) return false;
    void *args[] = {margin}, *error = nullptr;
    g_runtime_invoke(g_text_margin_set_info, target, args, &error);
    return !error;
}

void restore_text_row_margin(void *target, const TmpComponentState &state) {
    int32_t alignment = 0;
    if (state.row_alignment.active && invoke_int_getter(g_text_vertical_get_info, target, &alignment) &&
            state.row_alignment.restore(alignment))
        invoke_int_setter(g_text_vertical_set_info, target, state.row_alignment.original);
    if (!state.row_left.active && !state.right_margin.active && !state.row_top.active && !state.row_bottom.active) return;
    float margin[4];
    if (!read_text_margin(target, margin)) return;
    bool changed = false;
    if (state.row_left.restore(margin[0])) { margin[0] = state.row_left.original; changed = true; }
    if (state.right_margin.restore(margin[2])) { margin[2] = state.right_margin.original; changed = true; }
    if (state.row_top.restore(margin[1])) { margin[1] = state.row_top.original; changed = true; }
    if (state.row_bottom.restore(margin[3])) { margin[3] = state.row_bottom.original; changed = true; }
    if (changed) write_text_margin(target, margin);
}

void restore_tmp_component_state(void *instance) {
    // A pooled title can become untranslated without another box layout call.
    // Restore its rectangle before removing the state used to identify it.
    if (void *heading = text_layout_owner(instance, g_ego_passive_heading_owner))
        restore_passive_width(heading, instance);
    TmpComponentState state;
    int32_t id = component_id(instance);
    if (!id) return;
    pthread_mutex_lock(&g_font_state_lock);
    bool restore = g_original_tmp_states.take(instance, id, &state);
    pthread_mutex_unlock(&g_font_state_lock);
    if (!restore) return;
    if (g_tmp_get_font == nullptr ||
        !limbus_mod_fonts::faces.owns(g_tmp_get_font(instance, g_tmp_get_font_info),g_tmp_font_asset)) return;
    if (g_tmp_set_font != nullptr) g_tmp_set_font(instance, state.font, g_tmp_set_font_info);
    if (state.shared_material != nullptr)
        invoke_object_setter(g_tmp_set_shared_material_info, instance, state.shared_material);
    restore_fixed_label_size(instance, state);
    restore_text_row_margin(instance, state);
    int32_t wrap = 0, overflow = 0; float spacing = 0;
    if (read_tmp_wrapping(instance, &wrap) && state.wrapping.restore(wrap))
        write_tmp_wrapping(instance, state.wrapping.original);
    if (invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &overflow) && state.overflow.restore(overflow))
        invoke_int_setter(g_tmp_set_overflow_mode_info, instance, state.overflow.original);
    if (invoke_float_getter(g_tmp_get_line_spacing_info, instance, &spacing) && state.spacing.restore(spacing))
        invoke_float_setter(g_tmp_set_line_spacing_info, instance, state.spacing.original);
    if (invoke_float_getter(g_tmp_line_spacing[1].get, instance, &spacing) && state.line_adjustment.restore(spacing))
        invoke_float_setter(g_tmp_line_spacing[1].set, instance, state.line_adjustment.original);

}

bool capture_ui_component_state(void *instance) {
    int32_t id = component_id(instance);
    if (!id || !g_object_is_alive_info) return false;
    UiComponentState candidate;
    candidate.font = invoke_object_getter(g_ui_get_font_info, instance);
    candidate.font_root = limbus_managed::retain(g_gc, candidate.font);
    if (candidate.font && !candidate.font_root) return false;
    candidate.has_font_style = invoke_int_getter(g_ui_get_font_style_info, instance, &candidate.font_style);
    pthread_mutex_lock(&g_font_state_lock);
    bool saved = g_original_ui_states.put(instance, id, candidate);
    pthread_mutex_unlock(&g_font_state_lock);
    return saved;
}

bool find_ui_component_state(void *instance, UiComponentState *state) {
    int32_t id = component_id(instance);
    if (!id) return false;
    pthread_mutex_lock(&g_font_state_lock);
    static uint32_t reads = 0;
    if ((++reads & 63) == 0) g_original_ui_states.collect(16);
    auto saved = g_original_ui_states.find(instance, id);
    bool found = saved != nullptr;
    if (found && state != nullptr) *state = *saved;
    pthread_mutex_unlock(&g_font_state_lock);
    return found;
}

void restore_ui_component_state(void *instance) {
    UiComponentState state;
    int32_t id = component_id(instance);
    if (!id) return;
    pthread_mutex_lock(&g_font_state_lock);
    bool restore = g_original_ui_states.take(instance, id, &state);
    pthread_mutex_unlock(&g_font_state_lock);
    if (!restore) return;
    if (!is_owned_ui_face(invoke_object_getter(g_ui_get_font_info, instance))) return;
    if (state.font != nullptr) invoke_object_setter(g_ui_set_font_info, instance, state.font);
    if (state.has_font_style) invoke_int_setter(g_ui_set_font_style_info, instance, state.font_style);
    int32_t value = 0;
    if (invoke_int_getter(g_ui_get_horizontal_overflow_info, instance, &value) && state.horizontal.restore(value))
        invoke_int_setter(g_ui_set_horizontal_overflow_info, instance, state.horizontal.original);
    if (invoke_int_getter(g_ui_get_vertical_overflow_info, instance, &value) && state.vertical.restore(value))
        invoke_int_setter(g_ui_set_vertical_overflow_info, instance, state.vertical.original);

}

size_t count_visible_codepoints(const std::string &text) {
    return limbus_rich_text::visible_codepoints(text);
}

bool is_ruby_text(void *instance) {
    if (!instance || !g_object_get_class) return false;
    void *klass = g_object_get_class(instance);
    for (size_t i = 0; i < 3; ++i)
        if (g_original_ruby_format[i] && klass == g_ruby_text_classes[i]) return true;
    return false;
}

bool has_content_fitted_height(void *instance) {
    if (!instance || !g_content_fitter_runtime_type || !g_content_fitter_vertical_info ||
        !g_component_get_component_info || !g_behaviour_get_active_info || !g_runtime_invoke) return false;
    void *args[] = {const_cast<void *>(g_content_fitter_runtime_type)}, *exception = nullptr;
    void *fitter = g_runtime_invoke(g_component_get_component_info, instance, args, &exception);
    bool enabled = false;
    int32_t fit = 0;
    return !exception && fitter && invoke_bool_getter(g_behaviour_get_active_info, fitter, &enabled) &&
            enabled && invoke_int_getter(g_content_fitter_vertical_info, fitter, &fit) && (fit == 1 || fit == 2);
}

bool has_interactive_text_owner(void *instance) {
    if (!instance || !g_click_handler_runtime_type || !g_layout_get_component_info ||
        !g_component_get_transform_info || !g_transform_get_parent_info || !g_runtime_invoke) return false;
    void *node = invoke_object_getter(g_component_get_transform_info, instance);
    // Include the text node and at most three ancestors, never an unrelated page overlay.
    for (int depth = 0; node && depth <= 3; ++depth) {
        void *args[] = {const_cast<void *>(g_click_handler_runtime_type)}, *exception = nullptr;
        void *handler = g_runtime_invoke(g_layout_get_component_info, node, args, &exception);
        if (exception) return false;
        if (handler) return true;
        node = invoke_object_getter(g_transform_get_parent_info, node);
    }
    return false;
}

void save_tmp_layout_state(void *instance, const TmpComponentState &state) {
    const auto id = component_id(instance);
    pthread_mutex_lock(&g_font_state_lock);
    if (auto saved = g_original_tmp_states.find(instance, id)) {
        saved->wrapping = state.wrapping; saved->overflow = state.overflow; saved->spacing = state.spacing;
        saved->line_adjustment = state.line_adjustment;
        saved->label_size = state.label_size;
        saved->right_margin = state.right_margin;
        saved->passive_width = state.passive_width;
        saved->row_left = state.row_left;
        saved->row_alignment = state.row_alignment;
        saved->row_top = state.row_top; saved->row_bottom = state.row_bottom;
    }
    pthread_mutex_unlock(&g_font_state_lock);
}

struct TmpLineMetrics {
    float point = 0, scale = 0, height = 0, ascent = 0, descent = 0;
    bool valid() const {
        return std::isfinite(point) && std::isfinite(scale) && std::isfinite(height) &&
                std::isfinite(ascent) && std::isfinite(descent) && point > 0 && point <= 4096 &&
                scale > 0 && scale <= 16 && height > 0 && height <= point * 4 &&
                ascent > descent && ascent - descent <= point * 4 &&
                std::isfinite(point / (100.0f * scale)) && point / (100.0f * scale) > 0;
    }
    void fit(float *spacing, float *adjustment) const {
        // TMP uses em-percent for lineSpacing and face units for the auto-size
        // reduction. They share one budget: only the face's empty line gap may
        // be removed, never its ascender/descender span. Do not clamp them as
        // two independent gaps, which would still allow double compression.
        const float gap = height - (ascent - descent);
        const float face_per_percent = point / (100.0f * scale);
        *spacing = std::max(*spacing, -gap / face_per_percent);
        *adjustment = std::max(*adjustment, -std::max(0.0f, gap + *spacing * face_per_percent));
    }
};

bool read_tmp_line_metrics(void *font, TmpLineMetrics *metrics) {
    if (!font || !metrics || !g_font_face_info || !g_face_point_size_info ||
            !g_face_scale_info || !g_face_line_height_info || !g_face_ascent_info ||
            !g_face_descent_info || !g_runtime_invoke || !g_object_unbox) return false;
    static void *cached_font = nullptr;
    static TmpLineMetrics cached;
    if (font == cached_font && cached.valid()) { *metrics = cached; return true; }
    void *error = nullptr;
    void *boxed = g_runtime_invoke(g_font_face_info, font, nullptr, &error);
    auto root = !error && boxed ? limbus_managed::retain(g_gc, boxed) : limbus_managed::Ref{};
    void *face = root ? g_object_unbox(root->get()) : nullptr;
    TmpLineMetrics value;
    if (!face || !invoke_float_getter(g_face_point_size_info, face, &value.point) ||
            !invoke_float_getter(g_face_scale_info, face, &value.scale) ||
            !invoke_float_getter(g_face_line_height_info, face, &value.height) ||
            !invoke_float_getter(g_face_ascent_info, face, &value.ascent) ||
            !invoke_float_getter(g_face_descent_info, face, &value.descent) || !value.valid()) return false;
    cached_font = font; cached = *metrics = value;
    char row[192];
    snprintf(row, sizeof(row), "title_face_metrics point=%.3f scale=%.3f height=%.3f ascent=%.3f descent=%.3f",
            value.point, value.scale, value.height, value.ascent, value.descent);
    append_native_metadata("font-state.log", row);
    return true;
}

bool prepare_tmp_line_spacing(void *instance, int assigned = -1, float requested = 0) {
    // Run at input/property assignment, before ContentSizeFitter measures.
    // Neither preferred-size queries nor a render parser may dirty this layout.
    if (!instance || g_inside_tmp_parse || !g_tmp_measuring_field || !g_field_get_value ||
            !g_tmp_get_font || !g_tmp_line_spacing[0].original || !g_tmp_line_spacing[1].original ||
            (assigned >= 0 && !std::isfinite(requested))) return false;
    bool measuring = false;
    g_field_get_value(instance, g_tmp_measuring_field, &measuring);
    if (measuring) return false;
    TmpComponentState state;
    if (!find_tmp_component_state(instance, &state)) return false;
    const bool title = limbus_mod_fonts::faces.owns(g_tmp_get_font(instance, g_tmp_get_font_info),g_tmp_font_asset) &&
            (text_layout_owner(instance, g_card_title_owner) ||
             text_layout_owner(instance, g_card_upper_title_owner));
    if (!title && !state.spacing.active && !state.line_adjustment.active) return false;
    float current[2];
    if (!invoke_float_getter(g_tmp_line_spacing[0].get, instance, &current[0]) ||
            !invoke_float_getter(g_tmp_line_spacing[1].get, instance, &current[1]) ||
            !std::isfinite(current[0]) || !std::isfinite(current[1])) return false;
    limbus_text_provenance::LayoutOverride<float> *overrides[] = {&state.spacing, &state.line_adjustment};
    float desired[2];
    for (int slot = 0; slot < 2; ++slot) {
        desired[slot] = overrides[slot]->observe(current[slot]);
        if (assigned == slot) {
            // A new game assignment replaces the previous source setting,
            // even if its value happens to equal our last fitted value.
            desired[slot] = overrides[slot]->original = requested;
        }
    }
    if (title) {
        TmpLineMetrics metrics;
        if (!read_tmp_line_metrics(g_tmp_get_font(instance,g_tmp_get_font_info), &metrics)) return false;
        metrics.fit(&desired[0], &desired[1]);
    }
    for (int slot = 0; slot < 2; ++slot) overrides[slot]->record(desired[slot]);
    save_tmp_layout_state(instance, state);
    for (int slot = 0; slot < 2; ++slot)
        if (slot == assigned || desired[slot] != current[slot])
            g_tmp_line_spacing[slot].original(instance, desired[slot], g_tmp_line_spacing[slot].set);
    return true;
}

template<size_t Slot>
void replacement_tmp_line_spacing(void *instance, float value, const void *method) {
    const auto original = g_tmp_line_spacing[Slot].original;
    if (original && !prepare_tmp_line_spacing(instance, Slot, value)) original(instance, value, method);
}

void prepare_card_title_soft_wrap(void *instance, void *managed_text);
void (*g_original_title_size_check)(void *, void *, const void *) = nullptr;
void replacement_title_size_check(void *instance, void *text, const void *method) {
    g_original_title_size_check(instance, text, method);
    // IL2CPP may inline a property setter into the game's line-count checker.
    // Reconcile at that completed input operation too, never in mesh rendering.
    if (text && !g_inside_tmp_parse && g_tmp_get_text_info &&
            (text_layout_owner(text, g_card_title_owner) || text_layout_owner(text, g_card_upper_title_owner))) {
        prepare_card_title_soft_wrap(text, invoke_object_getter(g_tmp_get_text_info, text));
    }
    prepare_tmp_line_spacing(text);
}

void save_ui_layout_state(void *instance, const UiComponentState &state) {
    const auto id = component_id(instance);
    pthread_mutex_lock(&g_font_state_lock);
    if (auto saved = g_original_ui_states.find(instance, id)) {
        saved->horizontal = state.horizontal; saved->vertical = state.vertical;
    }
    pthread_mutex_unlock(&g_font_state_lock);
}

// Boilerplate initialization and geometry rows use a separate bounded file:
// the generic font trace can rotate repeatedly while the selected tab is open.
bool ego_passive_heading_observation_enabled() {
    if (!font_observation_requested() || !is_unity_main_thread()) return false;
    static bool reported = false;
    if (!reported) {
        reported = true;
        char row[192];
        snprintf(row, sizeof(row), "ego_passive_heading_binding box=%d heading=%d ego_flag=%d layout_hook=%d parse_hook=%d",
                g_ego_passive_box_owner.type && g_ego_passive_box_owner.target,
                g_ego_passive_heading_owner.type && g_ego_passive_heading_owner.target,
                g_is_ego_passive_field != nullptr, g_original_ego_passive_update_layout != nullptr,
                g_original_tmp_parse_input != nullptr);
        append_native_metadata(kEgoPassiveHeadingLog, row);
    }
    return g_field_get_value && g_is_ego_passive_field && g_ego_passive_box_owner.type &&
            g_ego_passive_box_owner.target && g_ego_passive_heading_owner.type &&
            g_ego_passive_heading_owner.target;
}

bool is_ego_passive_heading_box(void *box) {
    bool is_ego = false;
    if (box && g_field_get_value && g_is_ego_passive_field)
        g_field_get_value(box, g_is_ego_passive_field, &is_ego);
    return is_ego;
}

// Both completed call boundaries are observations only. A box layout sample
// can still precede a later mesh rebuild; preserve the explicit phase label.
void sample_ego_passive_heading(void *instance, void *managed_text, bool after_layout) {
    if (!instance || !managed_text || !g_string_length) return;
    const auto chars = g_string_length(managed_text);
    if (chars < 1 || chars > 512) return;
    bool autosize = false;
    int32_t wrap = -1, overflow = -1;
    float size = -1, min = -1, max = -1, base = -1, margin[4]{};
    if (!invoke_float_getter(g_tmp_get_font_size_info, instance, &size) ||
            !invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &autosize)) return;
    if (g_tmp_base_size_field) g_field_get_value(instance, g_tmp_base_size_field, &base);
    invoke_float_getter(g_tmp_get_font_size_min_info, instance, &min);
    invoke_float_getter(g_tmp_get_font_size_max_info, instance, &max);
    read_tmp_wrapping(instance, &wrap);
    invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &overflow);
    const bool has_margin = read_text_margin(instance, margin);
    const auto rect = read_component_rect(instance, g_tmp_get_rect_transform_info);
    const char *phase = after_layout ? "post_box_layout" : "post_parse";
    char row[384];
    snprintf(row, sizeof(row), "ego_passive_heading phase=%s units=%d rect=%.1fx%.1f current=%.1f base=%.1f range=%.1f:%.1f auto=%d wrap=%d overflow=%d margin_known=%d margin=%.1f,%.1f,%.1f,%.1f",
            phase, chars, rect.width, rect.height, size, base, min, max, autosize, wrap, overflow,
            has_margin, margin[0], margin[1], margin[2], margin[3]);
    static std::string last[2];
    static unsigned int written = 0;
    const size_t slot = after_layout ? 1 : 0;
    if (last[slot] == row || written >= 72) return;
    last[slot] = row;
    ++written;
    append_native_metadata(kEgoPassiveHeadingLog, row);
}

void observe_ego_passive_heading(void *instance, void *managed_text) {
    if (!ego_passive_heading_observation_enabled()) return;
    void *heading = text_layout_owner(instance, g_ego_passive_heading_owner);
    void *box = text_layout_owner(heading, g_ego_passive_box_owner);
    if (is_ego_passive_heading_box(box)) sample_ego_passive_heading(instance, managed_text, false);
}

void replacement_ego_passive_update_layout(void *box, const void *method) {
    static thread_local bool in_layout = false;
    if (in_layout || !box || !is_unity_main_thread() || !g_field_get_value || !g_object_get_class ||
            g_object_get_class(box) != g_ego_passive_box_class || !g_ego_passive_box_owner.target ||
            !g_ego_passive_heading_owner.target) {
        g_original_ego_passive_update_layout(box, method); return;
    }
    struct Scope { bool &flag; explicit Scope(bool &f):flag(f){flag=true;} ~Scope(){flag=false;} } scope(in_layout);
    void *heading = nullptr, *text = nullptr;
    g_field_get_value(box, g_ego_passive_box_owner.target, &heading);
    if (heading) g_field_get_value(heading, g_ego_passive_heading_owner.target, &text);
    if (text) restore_passive_width(heading,text);
    // Stock must never measure the preceding title's widened transform.
    g_original_ego_passive_update_layout(box, method);
    heading=nullptr; text=nullptr;
    g_field_get_value(box, g_ego_passive_box_owner.target, &heading);
    if (heading) g_field_get_value(heading, g_ego_passive_heading_owner.target, &text);
    if (!text || !is_ego_passive_heading_box(box)) return;
    fit_passive_width(box,heading,text);
    if (ego_passive_heading_observation_enabled())
        sample_ego_passive_heading(text,invoke_object_getter(g_tmp_get_text_info,text),true);
}

float read_tmp_layout_size(void *instance) {
    float size = 0;
    if (!invoke_float_getter(g_tmp_get_font_size_info, instance, &size)) return 0;
    bool automatic = false;
    if (g_tmp_base_size_field && g_field_get_value &&
        invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &automatic) && automatic) {
        float base = 0;
        g_field_get_value(instance, g_tmp_base_size_field, &base);
        // TMP keeps its configured base separately from the fitted live size.
        // This is a read-only layout hint, never the auto-sizing upper bound.
        if (std::isfinite(base) && base > 0 && base <= 4096) size = base;
    }
    return std::isfinite(size) && size > 0 ? size : 0;
}

// The fitter owns either dimension, or its contract is unknown: leave sizing to it.
bool fixed_label_dimensions(void *instance, bool width_only = false) {
    if (!g_content_fitter_runtime_type || !g_content_fitter_horizontal_info ||
            !g_content_fitter_vertical_info || !g_component_get_component_info ||
            !g_behaviour_get_active_info || !g_runtime_invoke) return false;
    void *args[] = {const_cast<void *>(g_content_fitter_runtime_type)}, *exception = nullptr;
    void *fitter = g_runtime_invoke(g_component_get_component_info, instance, args, &exception);
    if (exception) return false;
    if (!fitter) return true;
    bool enabled = true;
    if (!invoke_bool_getter(g_behaviour_get_active_info, fitter, &enabled)) return false;
    if (!enabled) return true;
    int32_t horizontal = -1, vertical = -1;
    return invoke_int_getter(g_content_fitter_horizontal_info, fitter, &horizontal) &&
            horizontal == 0 && (width_only ||
            (invoke_int_getter(g_content_fitter_vertical_info, fitter, &vertical) && vertical == 0));
}

// Measure only the referenced graphic's own rectangle. RelativeRectTransformBounds
// includes descendants (including this caption), which would feed our last layout
// back into the next measurement and grow the region repeatedly.
bool text_own_rect_in(void *reference, void *component, float (&bounds)[4]) {
    if (!reference || !component || !g_text_transform_point || !g_text_inverse_point ||
        !g_rect_transform_get_rect_info || !g_runtime_invoke || !g_object_unbox) return false;
    void *transform = invoke_object_getter(g_component_get_transform_info, component);
    if (!transform) return false;
    void *error = nullptr;
    void *boxed = g_runtime_invoke(g_rect_transform_get_rect_info, transform, nullptr, &error);
    const auto *value = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
    float rect[4];
    if (!value) return false;
    std::copy(value, value + 4, rect);
    if (!std::all_of(rect, rect + 4, [](float x) { return std::isfinite(x); }) || rect[2] <= 0 || rect[3] <= 0) return false;
    for (int corner = 0; corner < 4; ++corner) {
        float point[3] = {rect[0] + (corner & 1 ? rect[2] : 0), rect[1] + (corner & 2 ? rect[3] : 0), 0};
        void *args[] = {point}; error = nullptr;
        boxed = g_runtime_invoke(g_text_transform_point, transform, args, &error);
        value = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
        if (!value) return false;
        std::copy(value, value + 3, point); error = nullptr;
        boxed = g_runtime_invoke(g_text_inverse_point, reference, args, &error);
        value = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
        if (!value || !std::isfinite(value[0]) || !std::isfinite(value[1])) return false;
        if (!corner) { bounds[0] = bounds[2] = value[0]; bounds[1] = bounds[3] = value[1]; }
        else {
            bounds[0] = std::min(bounds[0], value[0]); bounds[2] = std::max(bounds[2], value[0]);
            bounds[1] = std::min(bounds[1], value[1]); bounds[3] = std::max(bounds[3], value[1]);
        }
    }
    return true;
}

extern thread_local bool g_fitting_fixed_label;

void *ego_width_field(void *owner, const void *field) {
    void *value=nullptr;
    if (owner && field && g_field_get_value) g_field_get_value(owner,field,&value);
    return value;
}
bool ego_width_descendant(void *node, void *root) {
    for (int i=0; node && i<12; ++i) {
        if (node==root) return true;
        node=invoke_object_getter(g_transform_get_parent_info,node);
    }
    return false;
}
bool ego_width_vec2(void *target,const void *getter,float (&v)[2]) {
    if (!target || !getter || !g_runtime_invoke || !g_object_unbox) return false;
    void *error=nullptr,*box=g_runtime_invoke(getter,target,nullptr,&error);
    const float *raw=!error && box ? static_cast<const float*>(g_object_unbox(box)) : nullptr;
    if (!raw || !std::isfinite(raw[0]) || !std::isfinite(raw[1])) return false;
    v[0]=raw[0];v[1]=raw[1];return true;
}
bool ego_width_set(void *area,float width,float x,float y) {
    if (!area || !g_notice_set_extent_info || !g_ego_width_set_position || !g_runtime_invoke ||
            !std::isfinite(width) || width<=0 || !std::isfinite(x) || !std::isfinite(y)) return false;
    int32_t axis=0;void *extent_args[]={&axis,&width},*error=nullptr;
    g_runtime_invoke(g_notice_set_extent_info,area,extent_args,&error);
    if (error) return false;
    float pos[2]={x,y};void *pos_args[]={pos};
    g_runtime_invoke(g_ego_width_set_position,area,pos_args,&error);
    return !error;
}
bool ego_width_active(void *component,bool *active) {
    void *obj=invoke_object_getter(g_component_get_game_object_info,component);
    return obj && invoke_bool_getter(g_game_object_get_active_info,obj,active);
}
void *ego_width_title_row(void *heading,void *target) {
    void *text=invoke_object_getter(g_tmp_get_rect_transform_info,target);
    void *panel=ego_width_field(heading,g_ego_width_panel);
    void *image=invoke_object_getter(g_component_get_transform_info,panel);
    return limbus_ego_passive_width::shared_row(text,image,[](void *node) {
        return invoke_object_getter(g_transform_get_parent_info,node);
    });
}
void restore_passive_width(void *heading,void *target) {
    TmpComponentState state;
    if (!find_tmp_component_state(target,&state) || !state.passive_width.id) return;
    void *area=ego_width_title_row(heading,target);
    void *panel=invoke_object_getter(g_component_get_transform_info,ego_width_field(heading,g_ego_width_panel));
    void *text=invoke_object_getter(g_tmp_get_rect_transform_info,target);
    auto restore=[&](void *node,const limbus_ego_passive_width::Owned &owned) {
        if (!owned.id) return true;
        const auto rect=read_component_rect(node,g_component_get_transform_info);
        float pos[2];
        if (!rect.valid || !ego_width_vec2(node,g_ego_width_get_position,pos) ||
            !owned.matches(component_id(node),rect.width,pos[0])) return true;
        return ego_width_set(node,owned.width,owned.x,pos[1]);
    };
    // Child baselines were captured after their parent was fitted. Restore in
    // reverse order so fixed and stretched anchors both return to stock bounds.
    if (!restore(text,state.passive_text_width) || !restore(panel,state.passive_panel_width) ||
        !restore(area,state.passive_width)) return;
    state.passive_width={};
    state.passive_panel_width={};state.passive_text_width={};
    save_tmp_layout_state(target,state);
}
void fit_passive_width(void *box,void *heading,void *target) {
    if (!g_tmp_measuring_field || !g_tmp_get_font || !g_tmp_font_asset || g_inside_tmp_parse ||
        g_fitting_fixed_label || !g_notice_set_extent_info || !g_field_get_value) return;
    bool measuring=false;
    g_field_get_value(target,g_tmp_measuring_field,&measuring);
    if (measuring || !limbus_mod_fonts::faces.owns(g_tmp_get_font(target, g_tmp_get_font_info),g_tmp_font_asset)) return;
    TmpComponentState state;
    if (!find_tmp_component_state(target,&state) || state.passive_width.id) return;
    float preferred=0,stock=0,planned=0,free=0,parent_right=0,body_right=0;
    unsigned topology=0;
    auto observe=[&](const char *result) {
        static unsigned int rows=0;
        static std::string prior;
        if (rows>=40 || !font_observation_requested()) return;
        char line[240];
        snprintf(line,sizeof(line),"ego_passive_width result=%s topology=%u text=%.1f preferred=%.1f area_add=%.1f free=%.1f parent_right=%.1f body_right=%.1f",
            result,topology,stock,preferred,planned,free,parent_right,body_right);
        if (prior!=line){ prior=line;++rows;append_native_metadata(kEgoPassiveHeadingLog,line); }
    };
    // rect_area can reference the entire passive box, including its body. Find
    // the real shared title row; the topology checks below exclude the body.
    void *area=ego_width_title_row(heading,target),*panel=ego_width_field(heading,g_ego_width_panel),
        *count=ego_width_field(heading,g_ego_width_count),*box_rect=ego_width_field(box,g_ego_width_box),
        *body=ego_width_field(box,g_ego_width_body);
    bool count_active=false;
    if (!g_ego_width_count || (count && (!ego_width_active(count,&count_active) || count_active))) {
        observe("count");return;
    }
    void *parent=invoke_object_getter(g_transform_get_parent_info,area);
    void *text_rect=invoke_object_getter(g_tmp_get_rect_transform_info,target);
    void *image_rect=invoke_object_getter(g_component_get_transform_info,panel);
    void *body_rect=invoke_object_getter(g_tmp_get_rect_transform_info,body);
    topology=(area?1u:0u)|(panel?2u:0u)|(box_rect?4u:0u)|(body?8u:0u)|
        (parent&&box_rect&&ego_width_descendant(parent,box_rect)?16u:0u)|
        (text_rect&&area&&ego_width_descendant(text_rect,area)?32u:0u)|
        (image_rect&&area&&ego_width_descendant(image_rect,area)?64u:0u)|
        (body_rect&&box_rect&&ego_width_descendant(body_rect,box_rect)?128u:0u)|
        (body_rect&&area&&!ego_width_descendant(body_rect,area)?256u:0u);
    if (topology!=511) {
        observe("topology");return;
    }
    int32_t wrap=-1,overflow=-1;
    bool auto_size=false,han=false,plain=true;
    void *managed=invoke_object_getter(g_tmp_get_text_info,target);
    const int32_t length=managed&&g_string_length?g_string_length(managed):0;
    const auto *u=length>0&&length<=128&&g_string_chars?g_string_chars(managed):nullptr;
    for(int32_t i=0;u && i<length;++i) {
        const uint16_t c=u[i];
        han|=(c>=0x3400&&c<=0x9fff)||(c>=0xf900&&c<=0xfaff);
        plain&=c>=32&&c!='<'&&c!='>'&&c!='\\'&&c!=0x2028&&c!=0x2029;
    }
    if (!u || !han || !plain || !read_tmp_wrapping(target,&wrap) || wrap!=0 ||
        !invoke_int_getter(g_tmp_get_overflow_mode_info,target,&overflow) || overflow!=0 ||
        !invoke_bool_getter(g_tmp_get_auto_sizing_info,target,&auto_size) || !auto_size ||
        !g_tmp_base_size_field || !g_fixed_label_preferred_info || !g_runtime_invoke || !g_object_unbox) return;
    float margins[4],base=0,max_size=0,pivot[2],pos[2];
    const ComponentRect area_rect=read_component_rect(area,g_component_get_transform_info);
    const ComponentRect title_rect=read_component_rect(target,g_tmp_get_rect_transform_info);
    if (!area_rect.valid || !title_rect.valid || !read_text_margin(target,margins) ||
        !invoke_float_getter(g_tmp_get_font_size_max_info,target,&max_size) ||
        !ego_width_vec2(area,g_ego_width_pivot,pivot) || !ego_width_vec2(area,g_ego_width_get_position,pos) ||
        pivot[0]<0 || pivot[0]>1 || margins[0]<0 || margins[2]<0) {
        observe("metrics");return;
    }
    stock=title_rect.width;
    g_field_get_value(target,g_tmp_base_size_field,&base);
    if (!std::isfinite(base) || title_rect.height<base || title_rect.height>1.85f*base) return;
    {
        struct Scope { Scope(){g_fitting_fixed_label=true;}~Scope(){g_fitting_fixed_label=false;} } scope;
        void *args[]={managed},*error=nullptr;
        void *value=g_runtime_invoke(g_fixed_label_preferred_info,target,args,&error);
        const float *measured=!error&&value?static_cast<const float*>(g_object_unbox(value)):nullptr;
        if (!measured) {observe("preferred");return;}
        preferred=measured[0];
    }
    if (!std::isfinite(preferred) || preferred<=stock+.25f*base) return;
    float a[4],p[4],b[4],t[4],image[4],body_bounds[4];
    if (!text_own_rect_in(parent,area,a) || !text_own_rect_in(parent,parent,p) ||
        !text_own_rect_in(parent,box_rect,b) || !text_own_rect_in(parent,target,t) ||
        !text_own_rect_in(parent,panel,image) || !text_own_rect_in(parent,body,body_bounds)) {
        observe("bounds");return;
    }
    // Reject unexpected axis/pivot geometry before writing. The rects must
    // already share this heading row; compare their projected widths/heights.
    const float sx=(a[2]-a[0])/area_rect.width, tx=(t[2]-t[0])/title_rect.width;
    if (!std::isfinite(sx)||!std::isfinite(tx)||sx<.25f||sx>4||std::fabs(tx-sx)>.06f*sx||
        std::fabs((a[3]-a[1])/area_rect.height-sx)>.07f*sx ||
        t[0]<a[0]-base*sx||t[2]>a[2]+base*sx||
        std::fabs(image[2]-a[2])>1.5f*base*sx || body_bounds[0]>a[0]+base*sx*3) {
        observe("axis_or_row");return;
    }
    const float gap=std::max(8.f,.35f*base*sx);
    parent_right=p[2];body_right=body_bounds[2];
    float right=std::min({p[2],b[2],body_bounds[2]})-gap;
    int32_t child_count=0;
    if (!g_transform_get_child_info || !invoke_int_getter(g_transform_get_child_count_info,parent,&child_count) ||
            child_count<1||child_count>24) {observe("siblings");return;}
    for (int32_t i=0;i<child_count;++i) {
        void *args[]={&i},*error=nullptr;
        void *child=g_runtime_invoke(g_transform_get_child_info,parent,args,&error);
        if (!child || error) {observe("sibling_missing");return;}
        if (child==area) continue;
        bool active=false;
        if (!ego_width_active(child,&active)) {observe("sibling_active");return;}
        if (!active) continue;
        float occupied[4];
        if (!text_own_rect_in(parent,child,occupied)) continue;
        if (occupied[1]<a[3]&&occupied[3]>a[1] && occupied[0]>a[0]+.60f*(a[2]-a[0]))
            right=std::min(right,occupied[0]-gap);
    }
    free=right-std::max({a[2],image[2],t[2]});
    planned=limbus_ego_passive_width::addition(area_rect.width,stock,preferred,margins[0]+margins[2],
            base,max_size,sx,free);
    const auto id=component_id(area);
    if (!id || planned<6.f) {observe("no_safe_width");return;}
    const float next_width=area_rect.width+planned, next_x=pos[0]+planned*pivot[0]*sx;
    if (!ego_width_set(area,next_width,next_x,pos[1])) {
        ego_width_set(area,area_rect.width,pos[0],pos[1]);observe("setter_failed");return;
    }
    limbus_ego_passive_width::Owned panel_owned,text_owned;
    auto restore_child=[&](void *node,const limbus_ego_passive_width::Owned &owned) {
        float pos_child[2];
        if (owned.id && ego_width_vec2(node,g_ego_width_get_position,pos_child))
            ego_width_set(node,owned.width,owned.x,pos_child[1]);
    };
    auto rollback=[&]() {
        restore_child(text_rect,text_owned);restore_child(image_rect,panel_owned);
        ego_width_set(area,area_rect.width,pos[0],pos[1]);
    };
    // These exact references can use fixed-width anchors. Fit their own
    // rectangles to the same measured right edge instead of assuming the row
    // automatically stretches them. No anchors, margins or font limits change.
    auto fit_child=[&](void *node,const float (&before)[4],limbus_ego_passive_width::Owned &owned) {
        if (node==area) return true;
        void *node_parent=invoke_object_getter(g_transform_get_parent_info,node);
        const auto own_rect=read_component_rect(node,g_component_get_transform_info);
        const auto parent_rect=read_component_rect(node_parent,g_component_get_transform_info);
        float own_bounds[4],parent_bounds[4],child_pos[2],child_pivot[2];
        if (!own_rect.valid || !parent_rect.valid || !text_own_rect_in(parent,node,own_bounds) ||
            !text_own_rect_in(parent,node_parent,parent_bounds) ||
            !ego_width_vec2(node,g_ego_width_get_position,child_pos) ||
            !ego_width_vec2(node,g_ego_width_pivot,child_pivot)) return false;
        const float child_scale=(own_bounds[2]-own_bounds[0])/own_rect.width;
        const float parent_scale=(parent_bounds[2]-parent_bounds[0])/parent_rect.width;
        const auto fit=limbus_ego_passive_width::fit_rect(own_rect.width,child_pos[0],child_pivot[0],
                child_scale,parent_scale,own_bounds[0],before[0],before[2]+planned*sx);
        if (!fit.valid || std::fabs(own_bounds[3]-before[3])>1.f ||
            std::fabs((own_bounds[3]-own_bounds[1])/own_rect.height-child_scale)>.07f*child_scale) return false;
        if (std::fabs(fit.width-own_rect.width)<.1f && std::fabs(fit.x-child_pos[0])<.1f) return true;
        const auto child_id=component_id(node);
        if (!child_id) return false;
        owned={child_id,own_rect.width,child_pos[0],fit.width,fit.x};
        return ego_width_set(node,fit.width,fit.x,child_pos[1]);
    };
    if (!fit_child(image_rect,image,panel_owned) ||
        (text_rect!=image_rect && !fit_child(text_rect,t,text_owned))) {
        rollback();observe("graphic_geometry");return;
    }
    // Read back all three rectangles. If any game layout/fitter overrides them,
    // roll back this entire update rather than retaining a partial mutation.
    float a2[4],t2[4],image2[4],pos2[2];
    const auto actual=read_component_rect(area,g_component_get_transform_info);
    if (!actual.valid || std::fabs(actual.width-next_width)>.25f ||
            !ego_width_vec2(area,g_ego_width_get_position,pos2) || std::fabs(pos2[0]-next_x)>.25f ||
        !text_own_rect_in(parent,area,a2)||!text_own_rect_in(parent,target,t2)||!text_own_rect_in(parent,panel,image2)||
        std::fabs(a2[0]-a[0])>1.f||std::fabs(t2[0]-t[0])>1.f||std::fabs(image2[0]-image[0])>1.f||
        std::fabs(a2[3]-a[3])>1.f||std::fabs(t2[3]-t[3])>1.f||std::fabs(image2[3]-image[3])>1.f||
        a2[2]>right+1.f||t2[2]>right+1.f||image2[2]>right+1.f||
        t2[2]-t[2]<planned*sx*.8f||image2[2]-image[2]<planned*sx*.8f) {
        rollback();observe("nonparticipating_anchor");return;
    }
    state.passive_width={id,area_rect.width,pos[0],actual.width,pos2[0]};
    state.passive_panel_width=panel_owned;state.passive_text_width=text_owned;
    save_tmp_layout_state(target,state);
    observe("applied");
}

bool layout_announcer_detail(void *instance, TmpComponentState &state) {
    void *owner = text_layout_owner(instance, g_announcer_name_owners[0]);
    if (!owner || !g_announcer_detail_frame || !g_announcer_detail_body) return false;
    void *frame = nullptr, *body = nullptr;
    g_field_get_value(owner, g_announcer_detail_frame, &frame);
    g_field_get_value(owner, g_announcer_detail_body, &body);
    void *rect = invoke_object_getter(g_tmp_get_rect_transform_info, instance);
    float frame_bounds[4], body_bounds[4], own[4], margin[4];
    if (!rect || !text_own_rect_in(rect, frame, frame_bounds) || !text_own_rect_in(rect, body, body_bounds) ||
        !text_own_rect_in(rect, instance, own) || !read_text_margin(instance, margin)) return false;
    const float live_size = read_tmp_layout_size(instance);
    const float size = state.label_size.restore(live_size) ? state.label_size.original : live_size;
    const float gap = size * .2f;
    const float left = frame_bounds[0] + gap, right = frame_bounds[2] - gap;
    const float top = frame_bounds[1] - gap, bottom = body_bounds[3] + gap;
    static void *observed_detail = nullptr;
    if (observed_detail != instance && font_observation_requested()) {
        observed_detail = instance;
        char row[256];
        snprintf(row, sizeof(row), "announcer_detail_bounds size=%.1f own=%.1f,%.1f,%.1f,%.1f frame=%.1f,%.1f,%.1f,%.1f body=%.1f,%.1f,%.1f,%.1f",
            size,own[0],own[1],own[2],own[3],frame_bounds[0],frame_bounds[1],frame_bounds[2],frame_bounds[3],
            body_bounds[0],body_bounds[1],body_bounds[2],body_bounds[3]);
        append_native_metadata("font-observe.log", row);
    }
    if (size <= 0 || right - left < size * 6 || right - left > size * 40 ||
        top - bottom < size * 1.8f || top - bottom > size * 12) return false;
    limbus_text_provenance::LayoutOverride<float> *overrides[] = {&state.row_left, &state.row_top, &state.right_margin, &state.row_bottom};
    float desired[4] = {left - own[0], own[3] - top, own[2] - right, bottom - own[1]};
    bool changed = false;
    for (int i = 0; i < 4; ++i) { overrides[i]->observe(margin[i]); changed |= margin[i] != desired[i]; }
    if (changed && !write_text_margin(instance, desired)) return false;
    for (int i = 0; i < 4; ++i) overrides[i]->record(desired[i]);
    if (changed && font_observation_requested()) {
        char row[384];
        snprintf(row, sizeof(row), "announcer_detail_region width=%.1f height=%.1f margin=%.1f,%.1f,%.1f,%.1f frame=%.1f,%.1f,%.1f,%.1f body=%.1f,%.1f,%.1f,%.1f",
            right-left, top-bottom, desired[0], desired[1], desired[2], desired[3],
            frame_bounds[0],frame_bounds[1],frame_bounds[2],frame_bounds[3],body_bounds[0],body_bounds[1],body_bounds[2],body_bounds[3]);
        append_native_metadata("font-observe.log", row);
    }
    return true;
}

bool reserve_material_counter(void *instance, TmpComponentState &state) {
    if (is_announcer_name(instance)) return false;
    void *owner = text_layout_owner(instance, g_material_label_owner);
    if (!owner && !state.right_margin.active && !state.row_alignment.active &&
            !state.row_top.active && !state.row_bottom.active) return false;
    // The name and count form the same heading. The original name is top
    // aligned, so automatic shrinking pulls a long translation above the
    // count. Copy only the count's vertical alignment; keep horizontal layout.
    int32_t alignment = 0;
    if (g_text_vertical_get_info && g_text_vertical_set_info &&
            invoke_int_getter(g_text_vertical_get_info, instance, &alignment)) {
        int32_t desired_alignment = state.row_alignment.observe(alignment);
        void *counter = nullptr;
        if (owner && g_material_label_owner.counter)
            g_field_get_value(owner, g_material_label_owner.counter, &counter);
        if (counter) invoke_int_getter(g_text_vertical_get_info, counter, &desired_alignment);
        if (desired_alignment != alignment)
            invoke_int_setter(g_text_vertical_set_info, instance, desired_alignment);
        state.row_alignment.record(desired_alignment);
    }
    float margin[4];
    if (!read_text_margin(instance, margin)) return false;
    const float baseline = state.right_margin.observe(margin[2]);
    float desired = baseline;
    const float top = state.row_top.observe(margin[1]), bottom = state.row_bottom.observe(margin[3]);
    float desired_top = top, desired_bottom = bottom;
    if (owner && g_material_label_owner.counter && g_text_relative_bounds_info &&
            g_rect_transform_get_rect_info && g_object_unbox) {
        auto root = limbus_managed::retain(g_gc, owner);
        void *counter = nullptr;
        if (root) g_field_get_value(root->get(), g_material_label_owner.counter, &counter);
        auto counter_root = limbus_managed::retain(g_gc, counter);
        bool enabled = false;
        void *rect = invoke_object_getter(g_tmp_get_rect_transform_info, instance);
        void *counter_rect = counter_root ? invoke_object_getter(g_tmp_get_rect_transform_info, counter_root->get()) : nullptr;
        if (rect && counter_rect && invoke_bool_getter(g_behaviour_get_active_info, counter, &enabled) && enabled) {
            void *error = nullptr;
            void *boxed = g_runtime_invoke(g_rect_transform_get_rect_info, rect, nullptr, &error);
            const auto *r = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
            float box[4] = {};
            if (r) std::copy(r, r + 4, box);
            void *args[] = {rect, counter_rect}; error = nullptr;
            boxed = r ? g_runtime_invoke(g_text_relative_bounds_info, nullptr, args, &error) : nullptr;
            // Unity Bounds: center xyz followed by extents xyz, in the name's
            // coordinate system. This also handles differently scaled parents.
            const auto *b = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
            if (b && std::all_of(box, box + 4, [](float v) { return std::isfinite(v); }) &&
                    std::all_of(b, b + 6, [](float v) { return std::isfinite(v); }) &&
                    box[2] > 0 && box[3] > 0 && b[3] > 0 && b[4] > 0 &&
                    b[1] + b[4] > box[1] && b[1] - b[4] < box[1] + box[3]) {
                const float left = b[0] - b[3];
                const float counter_center_y = b[1], counter_height = 2.0f * b[4];
                const float gap = std::min(8.0f, box[3] * .2f);
                const float available = left - box[0] - margin[0] - gap;
                if (left > box[0] && left < box[0] + box[2] && available >= box[2] * .35f)
                    desired = std::max(baseline, box[0] + box[2] - left + gap);
                // Middle alignment alone is insufficient: the two prefab
                // rectangles have different heights and the count has its own
                // top margin. Align their content centers in the same local
                // coordinates, preserving height and the count's placement.
                float counter_margin[4];
                const auto counter_size = read_component_rect(counter, g_tmp_get_rect_transform_info);
                if (g_text_vertical_get_info && g_text_vertical_set_info &&
                        counter_size.height > 0 && std::isfinite(counter_size.height) &&
                        read_text_margin(counter, counter_margin)) {
                    const float scale_y = counter_height / counter_size.height;
                    const float center = counter_center_y + (counter_margin[3] - counter_margin[1]) * scale_y * .5f;
                    const float delta = center - (box[1] + (box[3] - top + bottom) * .5f);
                    if (std::isfinite(delta) && std::fabs(delta) <= box[3] * .25f) {
                        desired_top = top - delta; desired_bottom = bottom + delta;
                    }
                }
            }
        }
    }
    if (margin[2] != desired || margin[1] != desired_top || margin[3] != desired_bottom) {
        margin[2] = desired; margin[1] = desired_top; margin[3] = desired_bottom;
        if (!write_text_margin(instance, margin)) return false;
    }
    state.right_margin.record(desired);
    state.row_top.record(desired_top); state.row_bottom.record(desired_bottom);
    return owner != nullptr;
}

thread_local bool g_fitting_fixed_label = false;

// These descriptions live in game-managed, height-fitted cards/scroll views.
// Install word wrapping at assignment time, before SetSkillDescription /
// SetText returns and the owner measures its dynamic height. Do not rewrite
// overflow, sizing or the text itself: the game owns clipping and scrolling.
void prepare_skill_description_wrap(void *instance, TmpComponentState &state) {
    int32_t wrap = 0, overflow = 0;
    if (!read_tmp_wrapping(instance, &wrap) ||
            !invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &overflow) ||
            overflow < 0 || overflow >= 4 || wrap < 0 || wrap > 3) return;
    const int32_t original = state.wrapping.observe(wrap);
    const int32_t desired = tmp_wrapping_mode(original, true);
    if (wrap != desired) write_tmp_wrapping(instance, desired);
    state.wrapping.record(desired);
    save_tmp_layout_state(instance, state);
}

void prepare_skill_description_layout(void *instance) {
    const auto *binding = !g_inside_tmp_parse ? skill_description_binding(instance) : nullptr;
    if (binding && binding->wrap_before_assignment) {
        bool measuring = true;
        if (g_tmp_measuring_field && g_field_get_value)
            g_field_get_value(instance, g_tmp_measuring_field, &measuring);
        TmpComponentState state;
        if (!measuring && find_tmp_component_state(instance, &state) &&
                g_tmp_get_font && limbus_mod_fonts::faces.owns(g_tmp_get_font(instance, g_tmp_get_font_info),g_tmp_font_asset))
            prepare_skill_description_wrap(instance, state);
    }
}

// This static caption has no serialized field of its own. Identify its role
// through the game's typed gauge and gain-value field, then require the exact
// sibling relationship of the shipped prefab. A small text rect alone is not
// a clipping contract: skill tabs deliberately overflow into their wider button.
void *exp_caption_gain(void *target) {
    if (!target || !g_exp_gain_owner.type || !g_exp_gain_owner.target ||
            !g_text_owner_info || !g_runtime_invoke || !g_field_get_value ||
            !g_component_get_transform_info || !g_transform_get_parent_info ||
            read_unity_object_name(target) != "[Tmpro]ExpTitle") return nullptr;
    bool inactive = true;
    void *args[] = {g_exp_gain_owner.type, &inactive}, *error = nullptr;
    void *owner = g_runtime_invoke(g_text_owner_info, target, args, &error);
    if (error || !owner) return nullptr;
    void *gain = nullptr;
    g_field_get_value(owner, g_exp_gain_owner.target, &gain);
    if (!gain || gain == target) return nullptr;
    void *caption_transform = invoke_object_getter(g_component_get_transform_info, target);
    void *gain_transform = invoke_object_getter(g_component_get_transform_info, gain);
    void *parent = caption_transform ? invoke_object_getter(g_transform_get_parent_info, caption_transform) : nullptr;
    return parent && gain_transform && parent == invoke_object_getter(g_transform_get_parent_info, gain_transform) ? gain : nullptr;
}

bool is_exp_counter_caption(void *target) { return exp_caption_gain(target) != nullptr; }

// Scope layout correction to the Mirror results panel's typed gain row. The
// shared ExpGaugeUI also occurs on ordinary battle and story screens.
void *mirror_exp_caption_gain(void *target) {
    if (!g_mirror_finished_type || !g_text_owner_info || !g_runtime_invoke) return nullptr;
    void *gain = exp_caption_gain(target);
    if (!gain) return nullptr;
    bool inactive = false;
    void *args[] = {g_mirror_finished_type, &inactive}, *error = nullptr;
    return g_runtime_invoke(g_text_owner_info, target, args, &error) && !error ? gain : nullptr;
}

// The reward popup uses a different prefab from the results panel. Its
// static label is a child of the exact numeric TMP field, not an ExpGaugeUI.
void *mirror_reward_exp_caption_gain(void *target) {
    const auto &binding = g_mirror_reward_exp_owner;
    if (!target || !binding.type || !binding.target || !g_text_owner_info ||
            !g_runtime_invoke || !g_field_get_value || !g_component_get_transform_info ||
            !g_transform_get_parent_info || read_unity_object_name(target) != "[Text]UserExpLabel") return nullptr;
    bool inactive = false;
    void *args[] = {binding.type, &inactive}, *error = nullptr;
    void *owner = g_runtime_invoke(g_text_owner_info, target, args, &error);
    if (error || !owner) return nullptr;
    void *gain = nullptr;
    g_field_get_value(owner, binding.target, &gain);
    if (!gain || gain == target || read_unity_object_name(gain) != "[Text]UserExpCount") return nullptr;
    void *caption_transform = invoke_object_getter(g_component_get_transform_info, target);
    void *parent = caption_transform ? invoke_object_getter(g_transform_get_parent_info, caption_transform) : nullptr;
    return parent && parent == invoke_object_getter(g_component_get_transform_info, gain) ? gain : nullptr;
}

bool align_mirror_exp_caption(void *caption, void *gain, TmpComponentState &state, bool reward_popup) {
    int32_t previous_alignment = 0, gain_alignment = 0;
    if (!g_text_vertical_set_info ||
            !invoke_int_getter(g_text_vertical_get_info, caption, &previous_alignment) ||
            !invoke_int_getter(g_text_vertical_get_info, gain, &gain_alignment)) return false;
    // TMP Top / Middle / Bottom; baseline and geometry-dependent alignments
    // are intentionally unchanged because margins alone cannot reconcile them.
    float anchor;
    switch (gain_alignment) {
        case 256: anchor = 1; break;
        case 512: anchor = .5f; break;
        case 1024: anchor = 0; break;
        case 4096: // TMP Geometry/Midline: center the visible glyphs, not the font line box.
            if (!reward_popup) return false;
            anchor = .5f;
            break;
        default: return false;
    }
    bool gain_active = false;
    if (!invoke_bool_getter(g_behaviour_get_active_info, gain, &gain_active) || !gain_active ||
            !fixed_label_dimensions(caption) || (!reward_popup && !fixed_label_dimensions(gain))) return false;
    float own[4], sibling[4], margin[4], gain_margin[4];
    void *rect = invoke_object_getter(g_tmp_get_rect_transform_info, caption);
    if (!text_own_rect_in(rect, caption, own) || !text_own_rect_in(rect, gain, sibling) ||
            !read_text_margin(caption, margin) || !read_text_margin(gain, gain_margin)) return false;
    const auto gain_size = read_component_rect(gain, g_tmp_get_rect_transform_info);
    const float height = own[3] - own[1], gain_height = sibling[3] - sibling[1];
    if (height <= 0 || gain_height <= 0 || gain_size.height <= 0 ||
            sibling[3] <= own[1] || sibling[1] >= own[3]) return false;
    const float top = state.row_top.observe(margin[1]), bottom = state.row_bottom.observe(margin[3]);
    const float gain_scale = gain_height / gain_size.height;
    const float delta = sibling[1] + gain_margin[3] * gain_scale +
            anchor * (gain_height - (gain_margin[1] + gain_margin[3]) * gain_scale) -
            (own[1] + bottom + anchor * (height - top - bottom));
    if (!std::isfinite(delta) || std::fabs(delta) > height * .25f ||
            height <= top + bottom || gain_height <= (gain_margin[1] + gain_margin[3]) * gain_scale) return false;
    const float desired_top = top - delta, desired_bottom = bottom + delta;
    if (margin[1] != desired_top || margin[3] != desired_bottom) {
        margin[1] = desired_top; margin[3] = desired_bottom;
        if (!write_text_margin(caption, margin)) return false;
    }
    state.row_alignment.observe(previous_alignment);
    if (previous_alignment != gain_alignment) invoke_int_setter(g_text_vertical_set_info, caption, gain_alignment);
    state.row_alignment.record(gain_alignment);
    state.row_top.record(desired_top); state.row_bottom.record(desired_bottom);
    return true;
}
void fit_fixed_tmp_label(void *instance, void *managed_text, const std::string &text,
                         bool single, bool material_name, ComponentRect rect, TmpComponentState &state,
                         bool before_card_measure = false, bool *row_fits = nullptr) {
    if (g_fitting_fixed_label) return;
    bool automatic = true;
    float current = 0;
    if (!invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &automatic) ||
            !invoke_float_getter(g_tmp_get_font_size_info, instance, &current)) return;
    if (automatic) { state.label_size.active = false; return; }
    const float baseline = state.label_size.observe(current);
    if (!std::isfinite(baseline) || baseline <= 0 || !std::isfinite(current) || current <= 0) return;
    bool han = false;
    const auto *chars = g_string_chars(managed_text);
    const int32_t length = g_string_length(managed_text);
    for (int32_t i = 0; chars && i < length; ++i)
        han |= (chars[i] >= 0x3400 && chars[i] <= 0x9fff) || (chars[i] >= 0xf900 && chars[i] <= 0xfaff);
    float desired = baseline;
    const bool card_title = text_layout_owner(instance, g_card_title_owner) ||
            text_layout_owner(instance, g_card_upper_title_owner);
    const bool announcer_name = is_announcer_name(instance);
    const bool plain_label = single && text.find_first_of("<\r\n") == std::string::npos;
    // A vertical fitter derives the level anchor from the title after assignment.
    // Fit its fixed width once before that measurement. Never dirty it at render.
    if (card_title && !before_card_measure && has_content_fitted_height(instance)) return;
    const bool eligible = (material_name || card_title || announcer_name || is_exp_counter_caption(instance)) &&
            (plain_label || card_title || announcer_name) && han && count_visible_codepoints(text) <= (card_title || material_name || announcer_name ? 128 : 12) &&
            (before_card_measure || rect.height > 0) && (card_title || announcer_name || rect.height <= baseline * 1.8f) && rect.width >= baseline &&
            std::isfinite(rect.width) && fixed_label_dimensions(instance, before_card_measure && card_title);
    if (eligible && g_fixed_label_preferred_info && g_fixed_label_margin_info &&
            g_fixed_label_size_info && g_runtime_invoke && g_object_unbox) {
        struct Guard { Guard() { g_fitting_fixed_label = true; } ~Guard() { g_fitting_fixed_label = false; } } guard;
        // TMP measurements can re-enter ParseInputText; nested fitting is inert.
        void *error = nullptr;
        void *boxed = g_runtime_invoke(g_fixed_label_margin_info, instance, nullptr, &error);
        const auto *m = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
        if (m && std::isfinite(m[0]) && std::isfinite(m[2]) && (announcer_name || card_title || (m[0] >= 0 && m[2] >= 0))) {
            // The gold border is not usable text area. Do not count negative TMP
            // margins as extra room inside a portrait.
            const float margins = std::max(0.f, m[0]) + std::max(0.f, m[2]);
            // Reserve the left frame/outline on the right-aligned name strip.
            // The extra inset is proportional to one glyph, not to title length.
            const float inset = before_card_measure ? std::min(baseline * .45f, rect.width * .07f) : 0;
            const float available = card_title ? rect.width - margins - inset : rect.width - m[0] - m[2];
            const float available_height = rect.height - m[1] - m[3];
            const float vertical_margins = std::max(0.f, m[1]) + std::max(0.f, m[3]);
            void *args[] = {managed_text}; error = nullptr;
            boxed = g_runtime_invoke(g_fixed_label_preferred_info, instance, args, &error);
            const auto *preferred = !error && boxed ? static_cast<float *>(g_object_unbox(boxed)) : nullptr;
            // TMP includes positive margins in preferred width. Do not scale
            // them with glyphs, or infer widths from byte/character counts.
            if (preferred && std::isfinite(preferred[0]) && preferred[0] > margins && available > 0) {
                float fitted = current * available / (preferred[0] - margins);
                if (announcer_name && text.find('\n') != std::string::npos &&
                    std::isfinite(preferred[1]) && preferred[1] > 0 &&
                    std::isfinite(available_height) && available_height > 0 && preferred[1] > vertical_margins)
                    fitted = std::min(fitted, current * available_height / (preferred[1] - vertical_margins));
                // Small labels may shrink modestly, never enlarge or become
                // unreadably tiny. Rich text and paragraphs are excluded above.
                if (std::isfinite(fitted) && fitted > 0) {
                    if (announcer_name) desired = std::max(baseline * 0.75f, std::min(baseline, fitted));
                    else if (fitted >= baseline * (before_card_measure && card_title ? .90f : .50f)) desired = std::min(baseline, fitted);
                }
                if (std::fabs(desired - current) < 0.05f) desired = current;
                if (row_fits) *row_fits = std::isfinite(fitted) && desired <= fitted + .05f;
            }
        }
    }
    if (desired != current) {
        invoke_float_setter(g_fixed_label_size_info, instance, desired);
        if (row_fits) {
            float assigned = 0;
            if (!invoke_float_getter(g_tmp_get_font_size_info, instance, &assigned) ||
                    !std::isfinite(assigned) || std::fabs(assigned-desired) > .05f) *row_fits = false;
        }
    }
    state.label_size.record(desired);
}

// The portrait picker's TMP may wrap inside an authored title line,
// including after the game splits its upper/lower fields. Let that label's
// existing auto-sizer fit each hard line instead. Change the wrapping mode
// only at assignment, never while measuring or drawing the fitted card.
void prepare_card_title_soft_wrap(void *instance, void *managed_text) {
    if (!instance || g_fitting_fixed_label || g_inside_tmp_parse || !g_tmp_measuring_field || !g_field_get_value ||
            !g_tmp_get_font || !g_tmp_font_asset ||
            !limbus_mod_fonts::faces.owns(g_tmp_get_font(instance, g_tmp_get_font_info),g_tmp_font_asset)) return;
    TmpComponentState state;
    if (!find_tmp_component_state(instance, &state) ||
            (!text_layout_owner(instance, g_card_title_owner) &&
             !text_layout_owner(instance, g_card_upper_title_owner))) return;
    bool measuring = true;
    g_field_get_value(instance, g_tmp_measuring_field, &measuring);
    if (measuring) return;
    int32_t wrap = 0, overflow = -1;
    if (!read_tmp_wrapping(instance, &wrap)) return;
    bool automatic = false, han = false, plain = true;
    const int32_t count = managed_text && g_string_length ? g_string_length(managed_text) : 0;
    const auto *chars = count > 0 && count <= 128 && g_string_chars ? g_string_chars(managed_text) : nullptr;
    for (int32_t i = 0; chars && i < count; ++i) {
        const uint16_t c = chars[i];
        han |= (c >= 0x3400 && c <= 0x9fff) || (c >= 0xf900 && c <= 0xfaff);
        plain &= c != '<' && c != '>';
    }
    const bool owned_plain = han && plain &&
            invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &automatic) &&
            invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &overflow) &&
            overflow >= 0 && overflow < 4;
    bool fit_title = owned_plain && automatic;
    if (owned_plain && !automatic && has_content_fitted_height(instance)) {
        std::string name;
        if (utf16_to_utf8(chars,count,&name)) {
            fit_fixed_tmp_label(instance, managed_text, name, false, false,
                    read_component_rect(instance, g_tmp_get_rect_transform_info), state, true, &fit_title);
            save_tmp_layout_state(instance, state);
        }
    }
    if (!fit_title && !state.wrapping.active) return;
    const int32_t original = state.wrapping.observe(wrap);
    const int32_t desired = fit_title ? tmp_wrapping_mode(original, false) : original;
    if (desired != wrap) write_tmp_wrapping(instance, desired);
    state.wrapping.record(desired);
    save_tmp_layout_state(instance, state);
}

void apply_translated_tmp_style(void *instance, void *managed_text,
                                const TmpComponentState &previous) {
    if (g_fitting_fixed_label) return;
    // Preferred-size queries re-enter ParseInputText before layout is complete.
    // Do not change any layout property while TMP is measuring the game UI.
    bool measuring = false;
    if (g_tmp_measuring_field && g_field_get_value) g_field_get_value(instance, g_tmp_measuring_field, &measuring);
    if (measuring) return;
    if (!managed_text || !g_string_length || !g_string_chars) return;
    const int32_t length = g_string_length(managed_text);
    std::string text;
    if (length < 0 || length > 1024 * 1024 ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &text)) return;
    if (is_announcer_description(instance) || is_choice_text(instance) ||
        (is_ruby_text(instance) && limbus_text_provenance::positioned_ruby(text))) {
        auto state = previous;
        restore_fixed_label_size(instance, state);
        restore_text_row_margin(instance, state);
        state.label_size.active = state.right_margin.active = state.row_alignment.active = false;
        state.row_left.active = state.row_top.active = state.row_bottom.active = false;
        save_tmp_layout_state(instance, state);
        return;
    }
    auto state = previous;
    // Preserve the same layout policy for measurement and drawing; running
    // the generic "body -> Overflow" heuristic here can let skill/passive text paint
    // outside the very area that the game computed for the card.
    if (skill_description_binding(instance)) return;
    if (text_layout_owner(instance, g_skill_label_owner)) {
        // SkillAndCoinUI calculates width and size repeatedly during clashes.
        // Font replacement must not participate in that size feedback loop.
        restore_fixed_label_size(instance, state);
        restore_text_row_margin(instance, state);
        state.label_size.active = state.right_margin.active = state.row_alignment.active = false;
        state.row_left.active = state.row_top.active = state.row_bottom.active = false;
        int32_t mode = 0;
        if (read_tmp_wrapping(instance, &mode) && state.wrapping.restore(mode))
            write_tmp_wrapping(instance, state.wrapping.original);
        if (invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &mode) && state.overflow.restore(mode))
            invoke_int_setter(g_tmp_set_overflow_mode_info, instance, state.overflow.original);
        state.wrapping.active = state.overflow.active = false;
        save_tmp_layout_state(instance, state);
        return;
    }
    // Keep the material-row restoration out of a matched mirror EXP row.
    // If the row is unavailable or the geometry is unsafe, it restores only
    // values still equal to our old override.
    void *exp_gain = mirror_reward_exp_caption_gain(instance);
    const bool reward_popup = exp_gain != nullptr;
    if (!exp_gain) exp_gain = mirror_exp_caption_gain(instance);
    const bool exp_aligned = exp_gain && align_mirror_exp_caption(instance, exp_gain, state, reward_popup);
    const bool material_name = !exp_aligned && reserve_material_counter(instance, state);
    const bool announcer_name = is_announcer_name(instance);
    if (announcer_name) layout_announcer_detail(instance, state);
    const float live_size = read_tmp_layout_size(instance);
    bool automatic = true;
    invoke_bool_getter(g_tmp_get_auto_sizing_info, instance, &automatic);
    const float size = !automatic && state.label_size.restore(live_size) ? state.label_size.original : live_size;
    if (size <= 0) return;
    int32_t current_wrap = 0, current_overflow = 0;
    const bool has_wrap = read_tmp_wrapping(instance, &current_wrap);
    const bool has_overflow = invoke_int_getter(g_tmp_get_overflow_mode_info, instance, &current_overflow);
    const int32_t original_mode = has_wrap ? state.wrapping.observe(current_wrap) : -1;
    const bool original_wrap = original_mode == 1 || original_mode == 2;
    const int32_t original_overflow = has_overflow ? state.overflow.observe(current_overflow) : -1;
    const bool managed_flow = original_overflow >= 4;
    const auto visible = count_visible_codepoints(text);
    const bool explicit_break = limbus_text_provenance::explicit_line_break(text);
    const auto rect = read_component_rect(instance, g_tmp_get_rect_transform_info);
    const bool fitted = has_content_fitted_height(instance);
    const bool interactive = has_wrap && !original_wrap && !fitted && !explicit_break && visible <= 48 &&
            original_overflow < 4 && rect.height > size * 1.8f && has_interactive_text_owner(instance);
    const bool tutorial = text_layout_owner(instance, g_tutorial_label_owner) ||
            text_layout_owner(instance, g_battle_tutorial_body_owner) ||
            text_layout_owner(instance, g_battle_tutorial_popup_owner);
    // Give the material's existing auto-sizer both dimensions. A long name
    // cannot fit the header on one line at its game-defined minimum size.
    const bool material_body = material_name && automatic;
    const bool single = announcer_name || (!tutorial && !material_body && ((material_name && !explicit_break && !managed_flow) || limbus_text_provenance::single_line_label(visible, explicit_break,
            has_wrap && !original_wrap, rect.height, size, original_overflow, fitted, interactive)));
    const bool title = !managed_flow && (text_layout_owner(instance, g_card_title_owner) ||
            text_layout_owner(instance, g_card_upper_title_owner));
    const bool body = tutorial || material_body || fitted || explicit_break || visible > 48 || rect.height > size * 1.8f || original_wrap;
    // Card wrapping belongs to the assignment boundary; do not restore the
    // original mode here during TMP's later render/measurement passes.
    if (has_wrap && !title) {
        const int32_t desired = managed_flow && !announcer_name ? original_mode :
                tmp_wrapping_mode(original_mode, !single && body);
        if (current_wrap != desired) write_tmp_wrapping(instance, desired);
        state.wrapping.record(desired);
    }
    if (has_overflow) {
        const int32_t desired = announcer_name ? original_overflow : (!title && !single && body &&
                (original_overflow == 1 || original_overflow == 3)) ? 0 : original_overflow;
        if (current_overflow != desired) invoke_int_setter(g_tmp_set_overflow_mode_info, instance, desired);
        state.overflow.record(desired);
    }
    // Do not write spacing during rendering. PersonalitySlotTextInfo's fitted title is
    // also the anchor for its upper title and level. Resetting spacing here
    // invalidates a height already measured by ContentSizeFitter; repeated
    // selection/render passes can then alternate between two layouts. The
    // measurement guard alone cannot prevent a later render-time write. The
    // input/property boundary handles font-metric compression before measuring.
    fit_fixed_tmp_label(instance, managed_text, text, single, material_name, rect, state);
    // Auto-sizing and its bounds remain game-owned. Only proven fixed short
    // labels have a reversible, measured width fit; there is no page/name rule.
    save_tmp_layout_state(instance, state);
    const auto decisions = g_layout_decisions.fetch_add(1, std::memory_order_relaxed) + 1;
    if (decisions <= 20 || decisions % 500 == 0)
        LT_LOGI("TMP layout decision=%llu chars=%zu rect=%.1fx%.1f font=%.1f single=%d fitted=%d labelSize=%.1f",
                static_cast<unsigned long long>(decisions), visible, rect.width, rect.height, size, single, fitted,
                state.label_size.active ? state.label_size.applied : size);
}

void *apply_tmp_component_layout_markup(void *instance, void *managed_text, bool *defer_card = nullptr) {
    if (instance == nullptr || managed_text == nullptr ||
        g_string_length == nullptr || g_string_chars == nullptr) {
        return managed_text;
    }
    int32_t length = g_string_length(managed_text);
    std::string text;
    if (length < 0 || length > 4096 ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &text)) {
        return managed_text;
    }
    auto markup = text;
    for (char &c : markup) if (c >= 'A' && c <= 'Z') c += 'a' - 'A';
    // Full qualifiers belong in the detail heading. The portrait name strip
    // retains a readable name instead of shrinking every glyph to one quarter.
    // Match the exact owned name field; the scrolling dialogue is untouched.
    if (is_announcer_name(instance)) {
        auto formatted = limbus_text_provenance::announcer_caption(text,
            text_layout_owner(instance, g_announcer_name_owners[0]) != nullptr);
        if (formatted == text) return managed_text;
        void *replacement = new_managed_string(formatted);
        if (!replacement) return managed_text;
        pthread_mutex_lock(&g_font_state_lock);
        const bool retained = remember_translated_text(replacement, formatted);
        pthread_mutex_unlock(&g_font_state_lock);
        return retained ? replacement : managed_text;
    }
    if (markup.find("<line-height=") != std::string::npos) return managed_text;
    if (!text_layout_owner(instance, g_card_title_owner) && !text_layout_owner(instance, g_card_upper_title_owner)) {
        return managed_text;
    }
    // A language-pack newline is a required boundary, not a maximum line
    // count. Never compact an already laid-out title into a lookup key.
    if (g_fitting_fixed_label || length > 128 ||
            text.find_first_of("<>\r") != std::string::npos) return managed_text;
    std::string formatted = text;
    if (text.find('\n') == std::string::npos) {
        const auto package_layout = g_package_line_breaks.find(text);
        if (package_layout != g_package_line_breaks.end()) formatted = package_layout->second;
    }
    if (formatted.find_first_of("<>\r") != std::string::npos) return managed_text;

    // Both the complete title and a separately assigned upper field occur.
    // Group a company's attached equipment label independently of the item's
    // name. A qualifier such as 绽放 belongs to the label, not an organization.
    if (std::count(formatted.begin(), formatted.end(), '\n') < 2) {
        const auto boundary = formatted.find("公司E.G.O::");
        if (boundary != std::string::npos) {
            const size_t pos = boundary + sizeof("公司") - 1;
            const size_t end = pos + sizeof("E.G.O::") - 1;
            if ((end == formatted.size() || formatted[end] == '\n') &&
                    count_visible_codepoints(formatted.substr(0, pos)) >= 4) formatted.insert(pos, 1, '\n');
        }
    }
    // Measure with the chosen language font and localized margins. The first
    // pass can still restore a pack break for the language/ownership checks.
    const bool phrase = formatted.find('\n') == std::string::npos &&
            (formatted.find("、") != std::string::npos || formatted.find("，") != std::string::npos ||
             formatted.find("的") != std::string::npos);
    const auto spaces = std::count(formatted.begin(), formatted.end(), ' ');
    const bool word_fit = !g_inside_tmp_parse && (phrase || spaces > 0) && spaces <= 6 &&
            std::count(formatted.begin(), formatted.end(), '\n') < 2;
    if (defer_card) *defer_card = word_fit;
    if (word_fit && !defer_card && g_fixed_label_preferred_info &&
            g_fixed_label_margin_info && g_runtime_invoke && g_object_unbox &&
            g_tmp_measuring_field && g_field_get_value) {
        bool measuring = true;
        g_field_get_value(instance, g_tmp_measuring_field, &measuring);
        const auto rect = read_component_rect(instance, g_tmp_get_rect_transform_info);
        const float current = read_tmp_layout_size(instance);
        if (!measuring && current > 0 && std::isfinite(rect.width) && rect.width >= current &&
                fixed_label_dimensions(instance, true)) {
            struct Guard { Guard() { g_fitting_fixed_label = true; } ~Guard() { g_fitting_fixed_label = false; } } guard;
            float live = 0;
            TmpComponentState state;
            float base = current;
            if (find_tmp_component_state(instance, &state) && state.label_size.active)
                base = state.label_size.observe(current);
            void *err = nullptr;
            void *box = g_runtime_invoke(g_fixed_label_margin_info, instance, nullptr, &err);
            auto *m = !err && box ? static_cast<float *>(g_object_unbox(box)) : nullptr;
            if (m && std::isfinite(m[0]) && std::isfinite(m[2]) &&
                    invoke_float_getter(g_tmp_get_font_size_info, instance, &live) && live > 0) {
                const float margins = std::max(0.f, m[0]) + std::max(0.f, m[2]);
                const float room = rect.width - margins - std::min(base * .45f, rect.width * .07f);
                auto width = [&](void *s) {
                    if (!s) return 0.f;
                    void *args[] = {s}, *error = nullptr;
                    void *value = g_runtime_invoke(g_fixed_label_preferred_info, instance, args, &error);
                    auto *v = !error && value ? static_cast<float *>(g_object_unbox(value)) : nullptr;
                    return v && std::isfinite(v[0]) ? (v[0] - margins) * base / live : 0.f;
                };
                float best = width(formatted == text ? managed_text : new_managed_string(formatted));
                if (room > 0 && best > room) {
                    // Keep both the equipment name and any suffix whole. On
                    // unspaced Chinese lines prefer a clause boundary to
                    // arbitrarily breaking between the last two characters.
                    std::string winner;
                    auto consider = [&](size_t at, size_t remove) {
                        auto candidate = formatted;
                        candidate.replace(at, remove, 1, '\n');
                        const float measured = width(new_managed_string(candidate));
                        if (measured > 0 && measured < best) {
                            best = measured;
                            winner = std::move(candidate);
                        }
                    };
                    for (size_t at = formatted.find(' '); at != std::string::npos; at = formatted.find(' ', at+1)) {
                        if (!at || at + 1 == formatted.size() || formatted[at-1] == '\n' ||
                                formatted[at+1] == '\n' || formatted[at-1] == '-' ||
                                formatted[at-1] == ' ' || formatted[at+1] == ' ') continue;
                        // Keep a hyphen with its suffix if the entire phrase fits at near-normal size.
                        if (formatted[at+1] == '-' && best * .90f <= room) continue;
                        consider(at, 1);
                    }
                    if (phrase && winner.empty()) {
                        for (const char *mark : {"、", "，", "的"}) {
                            const size_t at = formatted.find(mark);
                            if (at == std::string::npos) continue;
                            const size_t next = at + strlen(mark);
                            if (count_visible_codepoints(formatted.substr(0, at)) >= 2 &&
                                    count_visible_codepoints(formatted.substr(next)) >= 2) consider(next, 0);
                        }
                    }
                    if (!winner.empty()) formatted = std::move(winner);
                }
            }
        }
    }
    if (formatted == text) return managed_text;
    void *replacement = new_managed_string(formatted);
    if (replacement == nullptr) return managed_text;
    pthread_mutex_lock(&g_font_state_lock);
    bool retained = remember_translated_text(replacement, formatted);
    pthread_mutex_unlock(&g_font_state_lock);
    return retained ? replacement : managed_text;
}

struct LocalizedLayoutBinding {
    const void *target = nullptr, *profiles = nullptr, *language = nullptr;
    const void *count = nullptr, *item = nullptr, *method = nullptr;
    void *original = nullptr;
};
LocalizedLayoutBinding g_localized_layout_bindings[2];
struct LocalizedLayoutOwner {
    limbus_managed::Ref owner;
    int32_t id = 0, language = INT32_MIN, applied = INT32_MIN;
};
struct LocalizedLayoutState { LocalizedLayoutOwner owners[2]; };
limbus_managed::Registry<LocalizedLayoutState> g_localized_layout_targets(g_gc, 16384);
thread_local void *g_localized_layout_replaying = nullptr;

bool is_proven_chinese_layout(void *target, void *text) {
    if (!g_live_resources || !g_font_ready || !text || !g_string_length || !g_string_chars) return false;
    int32_t count = g_string_length(text);
    if (count <= 0 || count > 65536) return false;
    const auto *chars = g_string_chars(text);
    bool han = false;
    for (int32_t i = 0; chars && i < count; ++i) {
        const uint16_t c = chars[i];
        if ((c >= 0x3400 && c <= 0x9fff) || (c >= 0xf900 && c <= 0xfaff)) { han = true; break; }
    }
    return han && (is_translated_managed_string(text) || is_choice_text(target, text)
            || is_translated_tmp_fragment(target, text));
}

bool has_localized_layout_profile(void *owner, const LocalizedLayoutBinding &binding, int32_t language) {
    if (!owner || !binding.profiles || !binding.language || !binding.count || !binding.item ||
            !g_field_get_value || !g_runtime_invoke || !g_object_unbox) return false;
    void *list = nullptr; g_field_get_value(owner, binding.profiles, &list);
    if (!list) return false;
    void *error = nullptr;
    void *boxed = g_runtime_invoke(binding.count, list, nullptr, &error);
    const auto *value = !error && boxed ? static_cast<int32_t *>(g_object_unbox(boxed)) : nullptr;
    if (!value || *value < 1 || *value > 16) return false;
    const int32_t count = *value;
    for (int32_t index = 0; index < count; ++index) {
        void *args[] = {&index}; error = nullptr;
        void *item = g_runtime_invoke(binding.item, list, args, &error);
        if (error || !item) return false;
        int32_t item_language = INT32_MIN;
        g_field_get_value(item, binding.language, &item_language);
        if (item_language == language) return true;
    }
    return false;
}

int32_t localized_layout_language(void *owner, size_t slot, int32_t language, bool chinese) {
    const auto found = g_language_codes.find(language);
    if (!chinese || found == g_language_codes.end() || strcmp(found->second, "en") != 0) return language;
    // Select the game's existing CJK layout, never a guessed font size or global language change.
    for (const auto &entry : g_language_codes) {
        if (strcmp(entry.second, "jp") == 0 &&
                has_localized_layout_profile(owner, g_localized_layout_bindings[slot], entry.first)) return entry.first;
    }
    return language;
}

void apply_localized_layout(void *owner, size_t slot, int32_t language) {
    const auto &binding = g_localized_layout_bindings[slot];
    if (!binding.original || !owner) return;
    struct Scope {
        void *previous;
        explicit Scope(void *owner) : previous(g_localized_layout_replaying) { g_localized_layout_replaying = owner; }
        ~Scope() { g_localized_layout_replaying = previous; }
    } scope(owner);
    reinterpret_cast<void (*)(void *, int32_t, const void *)>(binding.original)(owner, language, binding.method);
}

void refresh_localized_layout(void *target, void *text) {
    // A size or margin setter can invalidate the same TMP mesh. Do not let a
    // nested refresh read its previous text and restore the other profile.
    if (!target || g_localized_layout_replaying) return;
    LocalizedLayoutState state;
    const int32_t id = component_id(target);
    pthread_mutex_lock(&g_font_state_lock);
    const auto *saved = g_localized_layout_targets.find(target, id);
    const bool found = saved != nullptr;
    if (saved) state = *saved;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!found) return;
    const bool chinese = is_proven_chinese_layout(target, text);
    for (size_t slot = 0; slot < 2; ++slot) {
        auto &entry = state.owners[slot];
        void *owner = entry.owner ? entry.owner->get() : nullptr;
        if (!owner || owner == g_localized_layout_replaying || !unity_object_alive(owner) ||
                component_id(owner) != entry.id) continue;
        bool enabled = false;
        if (!invoke_bool_getter(g_behaviour_get_active_info, owner, &enabled) || !enabled) continue;
        void *actual_target = nullptr;
        g_field_get_value(owner, g_localized_layout_bindings[slot].target, &actual_target);
        if (actual_target != target) continue;
        const int32_t chosen = localized_layout_language(owner, slot, entry.language, chinese);
        if (chosen == entry.applied) continue;
        apply_localized_layout(owner, slot, chosen);
        pthread_mutex_lock(&g_font_state_lock);
        auto *current = g_localized_layout_targets.find(target, id);
        if (current && current->owners[slot].owner == entry.owner) current->owners[slot].applied = chosen;
        pthread_mutex_unlock(&g_font_state_lock);
    }
}

template<size_t Slot>
void replacement_localized_layout(void *owner, int32_t language, const void *method) {
    auto &binding = g_localized_layout_bindings[Slot];
    if (owner == g_localized_layout_replaying) {
        reinterpret_cast<void (*)(void *, int32_t, const void *)>(binding.original)(owner, language, method);
        return;
    }
    void *target = nullptr;
    if (owner && binding.target && g_field_get_value) g_field_get_value(owner, binding.target, &target);
    const int32_t id = target && g_live_resources ? component_id(target) : 0;
    const int32_t owner_id = owner && id ? component_id(owner) : 0;
    LocalizedLayoutState state;
    if (id && owner_id) {
        pthread_mutex_lock(&g_font_state_lock);
        if (auto saved = g_localized_layout_targets.find(target, id)) state = *saved;
        auto ref = std::make_shared<limbus_managed::Reference>(g_gc, owner, true);
        auto &entry = state.owners[Slot];
        entry.owner = ref;
        entry.id = owner_id;
        entry.language = entry.applied = language;
        bool retained = ref->get() == owner && g_localized_layout_targets.put(target, id, state);
        pthread_mutex_unlock(&g_font_state_lock);
        if (!retained) target = nullptr;
    } else target = nullptr;
    // The game's requested profile is always applied first. Replay only for verified Chinese;
    // manual later layout writes remain untouched until a new text/profile change requires it.
    apply_localized_layout(owner, Slot, language);
    if (target) refresh_localized_layout(target, invoke_object_getter(g_tmp_get_text_info, target));
}

limbus_managed::Registry<bool> g_language_font_targets(g_gc, 16384);
struct LanguageFontBinding {
    const void *target = nullptr;
    const void *category = nullptr;
    const void *use_category = nullptr;
    const void *language = nullptr;
    std::unordered_set<int32_t> categories, title_categories;
    const void *is_title = nullptr;
    void *original = nullptr;
};
constexpr size_t kLanguageFontBindingCount = 6;
LanguageFontBinding g_language_font_bindings[kLanguageFontBindingCount];

bool is_language_font_target(void *target) {
    if (!g_live_resources) return false;
    const int32_t id = component_id(target);
    if (!id) return false;
    pthread_mutex_lock(&g_font_state_lock);
    const bool owned = g_language_font_targets.find(target, id) != nullptr;
    pthread_mutex_unlock(&g_font_state_lock);
    return owned;
}

bool explicit_title_role(void *target) {
    const auto id=component_id(target);
    if (!id) return false;
    pthread_mutex_lock(&g_font_state_lock);
    const auto value=g_language_font_targets.find(target,id);
    const bool heading=value && *value;
    pthread_mutex_unlock(&g_font_state_lock);
    return heading;
}

void *bind_language_font_target(void *owner, size_t slot, int32_t language = INT32_MIN) {
    if (slot >= kLanguageFontBindingCount) return nullptr;
    auto &binding = g_language_font_bindings[slot];
    if (!g_live_resources || !owner || !binding.target || !g_field_get_value) return nullptr;
    void *target = nullptr;
    g_field_get_value(owner, binding.target, &target);
    if (!target) return nullptr;
    if (binding.language) g_field_get_value(owner, binding.language, &language);
    else if (language == INT32_MIN) language = g_font_language.load();
    bool use_category = binding.category != nullptr;
    if (binding.use_category) g_field_get_value(owner, binding.use_category, &use_category);
    bool owned = g_language_codes.count(language) != 0;
    bool heading=false;
    if (binding.is_title) g_field_get_value(owner,binding.is_title,&heading);
    if (use_category) {
        int32_t category = -1;
        g_field_get_value(owner, binding.category, &category);
        owned &= binding.categories.count(category) != 0;
        heading = binding.title_categories.count(category) != 0;
    }
    // The language components also support explicitly assigned numeric fonts.
    // Their identity is independent of the current label or selection history.
    void *font = invoke_object_getter(g_tmp_get_font_info, target);
    TmpComponentState saved;
    if (limbus_mod_fonts::faces.owns(font,g_tmp_font_asset) && find_tmp_component_state(target, &saved)) font = saved.font;
    const auto name = read_unity_object_name(font);
    if (name.find("ExcelsiorSans") != std::string::npos || name.find("BebasKai") != std::string::npos) owned = false;
    const int32_t id = component_id(target);
    if (!id) return nullptr;
    pthread_mutex_lock(&g_font_state_lock);
    bool retained = owned && g_language_font_targets.put(target, id, heading);
    if (!owned) { bool previous = false; g_language_font_targets.take(target, id, &previous); }
    pthread_mutex_unlock(&g_font_state_lock);
    return retained ? target : nullptr;
}

void refresh_language_font_target(void *target) {
    if (!target) return;
    void *text = invoke_object_getter(g_tmp_get_text_info, target);
    if (!text) text = new_managed_string("");
    if (text) prepare_tmp_text(target, text, false);
}

template<class Update>
void update_language_font_owner(void *owner, size_t slot, int32_t language, Update update) {
    void *target = nullptr;
    const auto &binding = g_language_font_bindings[slot];
    if (owner && binding.target && g_field_get_value) g_field_get_value(owner, binding.target, &target);
    {
        // The original writes font, material and selection state separately.
        // Capture only the final state, not a half-updated preset. Nested calls
        // restore the previous target; unrelated TMP components stay active.
        struct Scope {
            void *previous;
            explicit Scope(void *value) : previous(g_language_font_update_target) { g_language_font_update_target = value; }
            ~Scope() { g_language_font_update_target = previous; }
        } scope(target);
        update();
    }
    if (auto owned = bind_language_font_target(owner, slot, language)) refresh_language_font_target(owned);
    else if (target) restore_tmp_component_state(target);
}

void replacement_language_font(void *owner, int32_t language, const void *method) {
    update_language_font_owner(owner, 0, language, [&] {
        reinterpret_cast<void (*)(void *, int32_t, const void *)>(g_language_font_bindings[0].original)(owner, language, method);
    });
}
template<size_t Slot> void replacement_language_font_state(void *owner, const void *method) {
    update_language_font_owner(owner, Slot, INT32_MIN, [&] {
        reinterpret_cast<void (*)(void *, const void *)>(g_language_font_bindings[Slot].original)(owner, method);
    });
}

limbus_managed::Registry<limbus_text_provenance::LayoutOverride<int32_t>> g_counter_layout_states(g_gc, 256);

void prepare_numeric_counter_layout(void *instance, const std::string &text) {
    const bool numeric_deduction = text.find('-') != std::string::npos &&
            !limbus_text_provenance::explicit_line_break(text) &&
            limbus_font_proof::numeric_display(text);
    if (!numeric_deduction) {
        pthread_mutex_lock(&g_font_state_lock);
        const bool retained = g_counter_layout_states.may_contain(instance);
        pthread_mutex_unlock(&g_font_state_lock);
        if (!retained) return;
    }
    const auto id = component_id(instance);
    if (!id) return;
    bool measuring = false;
    if (g_tmp_measuring_field && g_field_get_value)
        g_field_get_value(instance, g_tmp_measuring_field, &measuring);
    if (measuring) return;
    limbus_text_provenance::LayoutOverride<int32_t> state;
    pthread_mutex_lock(&g_font_state_lock);
    const auto previous = g_counter_layout_states.find(instance, id);
    const bool saved = previous != nullptr;
    if (previous) state = *previous;
    pthread_mutex_unlock(&g_font_state_lock);
    // The original observation header combines balance and a smaller red
    // deduction in one auto-sized field. Wrapping at the minus sign lets a
    // three-digit deduction drop below the balance instead of fitting the row.
    // Keep its original font, rich text, rect and auto-size limits.
    const bool deduction = numeric_deduction &&
            text_layout_owner(instance, g_observation_balance_owner);
    if (!deduction && !saved) return;
    int32_t current = 0;
    if (!read_tmp_wrapping(instance, &current)) return;
    if (deduction) {
        state.observe(current);
        const auto desired = tmp_wrapping_mode(current, false);
        state.record(desired);
        pthread_mutex_lock(&g_font_state_lock);
        g_counter_layout_states.collect(8);
        const bool retained = g_counter_layout_states.put(instance, id, state);
        pthread_mutex_unlock(&g_font_state_lock);
        if (retained && desired != current) write_tmp_wrapping(instance, desired);
    } else {
        pthread_mutex_lock(&g_font_state_lock);
        g_counter_layout_states.take(instance, id, &state);
        pthread_mutex_unlock(&g_font_state_lock);
        if (state.restore(current)) write_tmp_wrapping(instance, state.original);
    }
}


struct MirrorConfirmTextBinding {
    void *owner = nullptr;
    const void *runtime_type = nullptr, *caption = nullptr, *description = nullptr;
};
MirrorConfirmTextBinding g_mirror_confirm_text[2];

void *translate_mirror_confirm_caption(void *instance, void *source, const std::string &text) {
    if (text != "Confirm" || !g_model_fields.count("@mirror-confirm:mainui_ok\x1f" "content") ||
            !g_component_get_component_info || !g_component_get_transform_info ||
            !g_transform_get_parent_info || !g_tmp_get_text_info || !g_object_get_class ||
            !g_field_get_value || !g_runtime_invoke || !is_unity_main_thread()) return source;
    auto label_root = limbus_managed::retain(g_gc, instance);
    auto source_root = limbus_managed::retain(g_gc, source);
    if (!label_root || !source_root) return source;
    void *node = invoke_object_getter(g_component_get_transform_info, label_root->get());
    for (int depth = 0; node && depth < 10; ++depth) {
        for (const auto &binding : g_mirror_confirm_text) {
            if (!binding.runtime_type || !binding.caption || !binding.description) continue;
            void *args[] = {const_cast<void *>(binding.runtime_type)}, *exception = nullptr;
            void *owner = g_runtime_invoke(g_component_get_component_info, node, args, &exception);
            if (exception || !owner || g_object_get_class(owner) != binding.owner) continue;
            auto popup = limbus_managed::retain(g_gc, owner);
            if (!popup) return source_root->get();
            void *caption = nullptr, *description = nullptr;
            g_field_get_value(popup->get(), binding.caption, &caption);
            if (caption != label_root->get()) return source_root->get();
            g_field_get_value(popup->get(), binding.description, &description);
            auto body = limbus_managed::retain(g_gc, description);
            if (!body) return source_root->get();
            void *actual = invoke_object_getter(g_tmp_get_text_info, body->get());
            std::string displayed;
            if (!actual || g_string_length(actual) <= 0 || g_string_length(actual) > 256 ||
                    !utf16_to_utf8(g_string_chars(actual), g_string_length(actual), &displayed) ||
                    !limbus_ui_labels::mirror_confirm_caption(text, displayed, [](const char *id) {
                        const auto value = g_model_fields.find(std::string("@mirror-confirm:") + id + '\x1f' + "content");
                        return value == g_model_fields.end() ? std::string() : std::string(value->second);
                    })) return source_root->get();
            void *result = translate_managed_string(source_root->get(), "@mirror-confirm:mainui_ok", "content");
            if (result != source_root->get()) {
                static std::atomic<bool> observed{false};
                if (!observed.exchange(true)) append_native_metadata("font-state.log", "mirror_confirm_caption=scoped");
            }
            return result;
        }
        node = invoke_object_getter(g_transform_get_parent_info, node);
    }
    return source_root->get();
}

void *localized_face_for(void *target) {
    const auto &faces=limbus_mod_fonts::faces;
    // No additional hierarchy reads for the default or a shared face.
    if (faces.title==faces.body) return faces.for_role(false,g_tmp_font_asset);
    const bool title=explicit_title_role(target) || text_layout_owner(target,g_card_title_owner) ||
            text_layout_owner(target,g_card_upper_title_owner) || text_layout_owner(target,g_ego_passive_heading_owner);
    return faces.for_role(title,g_tmp_font_asset);
}

void *prepare_tmp_text(void *instance, void *managed_text, bool restore_untranslated = true) {
    bool defer_card = false;
    void *replacement = managed_text;
    if (instance != nullptr && managed_text != nullptr && g_string_length != nullptr &&
        g_string_chars != nullptr && g_string_new_utf16 != nullptr) {
        int32_t length = g_string_length(managed_text);
        std::string source;
        if (length >= 0 && length <= 1024 * 1024 &&
            utf16_to_utf8(g_string_chars(managed_text), length, &source)) {
            prepare_numeric_counter_layout(instance, source);
            // TextData formatter hooks can translate before the value reaches
            // TMP_Text.  In that case the setter sees an already-Chinese string
            // and cannot use pointer inequality to know that a fallback font is
            // required.  Prepare the fallback before any non-ASCII text is laid
            // out; it remains fallback-only, so Japanese/Latin primary styling
            // is unchanged.
            bool needs_fallback = std::any_of(source.begin(), source.end(),
                    [](unsigned char byte) { return (byte & 0x80) != 0; });
            if (needs_fallback) ensure_tmp_font();
            // Event typewriter fragments are already translated. Do not run a
            // second glossary pass over an in-progress sentence.
            const bool notice = is_notice_text(instance);
            const bool choice_proof = is_choice_text(instance, managed_text);
            replacement = notice ? translate_notice_component(instance, managed_text) : choice_proof ? managed_text : translate_managed_string(managed_text);
            if (!notice && !choice_proof && replacement == managed_text && g_ui_text_key.empty())
                replacement = translate_mirror_confirm_caption(instance, managed_text, source);
            const bool notice_proof = notice && is_notice_text(instance, replacement, true);
            if (!notice && replacement == managed_text) {
                const std::string status = limbus_ui_labels::translate_status(source);
                if (!status.empty() && ensure_tmp_font()) {
                    void *label = new_managed_string(status);
                    if (label != nullptr) {
                        pthread_mutex_lock(&g_font_state_lock);
                        if (remember_translated_text(label, status)) replacement = label;
                        pthread_mutex_unlock(&g_font_state_lock);
                    }
                }
            }
            if (replacement != managed_text && !ensure_tmp_font()) {
                return managed_text;
            }
            if (!notice) replacement = apply_tmp_component_layout_markup(instance, replacement, &defer_card);
            if (instance == g_language_font_update_target) return replacement;
            if (!notice && !choice_proof && replacement == managed_text &&
                    ((!source.empty() && !needs_fallback) || limbus_font_proof::numeric_display(source))) {
                // Unchanged Latin decorations (E.G.O, Lv, etc.) and counters
                // retain the game's face, widths and layout. Language ownership
                // alone must not turn these into wider Chinese-font labels.
                restore_tmp_component_state(instance);
                refresh_localized_layout(instance, replacement);
                return replacement;
            }
            bool translated = notice ? notice_proof : (is_language_font_target(instance) || choice_proof || is_translated_managed_string(replacement));
            std::vector<void *> font_targets;
            if (!translated && !notice) translated = is_translated_tmp_fragment(instance, replacement, &font_targets);
            if (translated && ensure_tmp_font() && g_tmp_get_font != nullptr &&
                g_tmp_set_font != nullptr) {
                if (font_targets.empty()) font_targets.push_back(instance);
                for (void *font_target : font_targets) {
                    void *current_font = g_tmp_get_font(font_target, g_tmp_get_font_info);
                    void *desired=localized_face_for(font_target);
                    if (current_font != desired) {
                        if (limbus_mod_fonts::faces.owns(current_font,g_tmp_font_asset)) {
                            restore_tmp_component_state(font_target);
                            current_font=g_tmp_get_font(font_target,g_tmp_get_font_info);
                            if (limbus_mod_fonts::faces.owns(current_font,g_tmp_font_asset)) continue;
                        }
                        TmpComponentState original_style;
                        if (!capture_tmp_component_state(font_target, current_font, &original_style)) {
                            if (font_target == instance) return managed_text;
                            continue;
                        }
                        g_tmp_set_font(font_target, desired, g_tmp_set_font_info);
                        if (desired != g_tmp_font_asset) {
                            // Record the first actual assignment per face. No component text, file or identity.
                            static bool body_seen=false, title_seen=false;
                            const bool heading=desired==limbus_mod_fonts::faces.title;
                            bool &seen=heading ? title_seen : body_seen;
                            if (!seen && g_tmp_get_font(font_target,g_tmp_get_font_info)==desired) {
                                seen=true;
                                LT_LOGI("Mod font bound role=%s",limbus_mod_fonts::faces.title==limbus_mod_fonts::faces.body ?
                                        "shared" : heading ? "title" : "body");
                            }
                        }
                        // TMP 组件可能保留旧字体的共享材质；字体图集与材质不匹配时会把
                        // 正确字形采样成碎片或白块，因此在字体切换后显式绑定中文字体材质。
                        void *font_material = translated_tmp_material(font_target, original_style.shared_material);
                        if (font_material != nullptr) {
                            invoke_object_setter(
                                    g_tmp_set_shared_material_info, font_target, font_material);
                        }
                        uint64_t switches = g_tmp_primary_font_switches.fetch_add(
                                1, std::memory_order_relaxed) + 1;
                        if (switches == 1 || switches % 500 == 0) {
                            // 周期日志会保留到较晚导出的诊断包，便于确认主字体切换确实发生。
                            LT_LOGI("TMP Chinese primary font switches=%llu font=%p",
                                    static_cast<unsigned long long>(switches), desired);
                        }
                    } else {
                        // Font identity does not prove that its material still
                        // uses the right atlas or the latest selected/disabled style.
                        refresh_tmp_component_material(font_target);
                    }
                }
            } else if (!translated && restore_untranslated) {
                restore_tmp_component_state(instance);
            }
            if (notice) prepare_notice_body(instance);
            if (replacement != managed_text) {
                uint64_t hits = __atomic_add_fetch(&g_translation_hits, 1, __ATOMIC_RELAXED);
                if (hits == 1 || hits % 500 == 0) {
                    LT_LOGI("TMP translation hits=%llu", static_cast<unsigned long long>(hits));
                }
            }
        }
    }
    refresh_localized_layout(instance, replacement);
    if (defer_card) replacement = apply_tmp_component_layout_markup(instance, replacement);
    prepare_card_title_soft_wrap(instance, replacement);
    prepare_tmp_line_spacing(instance);
    prepare_skill_description_layout(instance);
    return replacement;
}

void replacement_tmp_set_font(void *instance, void *requested, const void *method) {
    // The trampoline is also used by our own switch/restore calls, avoiding
    // recursion. A game assignment alone can rebuild the mesh without parsing.
    g_tmp_set_font(instance, requested, method);
    if (!limbus_mod_fonts::faces.owns(requested,g_tmp_font_asset)) prepare_tmp_line_spacing(instance);
    static thread_local bool refreshing = false;
    if (refreshing || !instance || instance == g_language_font_update_target ||
        !g_font_ready || limbus_mod_fonts::faces.owns(requested,g_tmp_font_asset)) return;
    void *text = invoke_object_getter(g_tmp_get_text_info, instance);
    if (!text || !(is_language_font_target(instance) || is_translated_managed_string(text) || is_choice_text(instance, text) || is_notice_text(instance, text, true) ||
                  is_translated_tmp_fragment(instance, text))) return;
    struct Guard { bool &value; Guard(bool &v) : value(v) { value = true; } ~Guard() { value = false; } } guard(refreshing);
    prepare_tmp_text(instance, text, false);
}

void finalize_tmp_text(void *instance, void *managed_text) {
    if (is_notice_text(instance)) { prepare_notice_body(instance); return; }
    if (instance == nullptr || instance == g_language_font_update_target || managed_text == nullptr ||
        !(is_translated_managed_string(managed_text) || is_choice_text(instance, managed_text))) {
        return;
    }
    TmpComponentState state;
    if (find_tmp_component_state(instance, &state)) {
        // Classify the current text after the game setter, without replacing its size policy.
        apply_translated_tmp_style(instance, managed_text, state);
    }
}

template<class Format>
void *carry_rich_text_provenance(void *input, Format format) {
    // A small getter can bypass acquisition hooks. Translate its complete raw
    // text BEFORE the game's formatter expands status tokens into sprites/links.
    // That transformed JP text would no longer match a whole source entry.
    void *prepared = translate_managed_string(input);
    const bool translated = prepared && is_translated_managed_string(prepared);
    void *result = format(prepared);
    if (!translated || !result || !g_string_length || !g_string_chars) return result;
    const auto length = g_string_length(result);
    std::string text;
    if (length > 0 && length <= 65536 && utf16_to_utf8(g_string_chars(result), length, &text)) {
        pthread_mutex_lock(&g_font_state_lock);
        remember_translated_text(result, text);
        pthread_mutex_unlock(&g_font_state_lock);
    }
    return result;
}

template<size_t Slot>
void *replacement_rich_text_one(void *text, const void *method) {
    return carry_rich_text_provenance(text, [&](void *prepared) { return g_original_rich_text_one[Slot](prepared, method); });
}

void *replacement_rich_text_all(void *text, bool gray, const void *method) {
    return carry_rich_text_provenance(text, [&](void *prepared) { return g_original_rich_text_all(prepared, gray, method); });
}

void *replacement_rich_text_color(void *text, void *color, const void *method) {
    return carry_rich_text_provenance(text, [&](void *prepared) { return g_original_rich_text_color(prepared, color, method); });
}

void *replacement_rich_text_event(void *text, void *arguments, const void *method) {
    return carry_rich_text_provenance(text, [&](void *prepared) { return g_original_rich_text_event(prepared, arguments, method); });
}

void *replacement_rich_text_skill(void *text, bool gray, bool highlight, const void *method) {
    return carry_rich_text_provenance(text, [&](void *prepared) { return g_original_rich_text_skill(prepared, gray, highlight, method); });
}

template<size_t Slot>
void *replacement_ruby_format(void *instance, void *managed_text, const void *method) {
    auto original = g_original_ruby_format[Slot];
    if (!instance || !managed_text || g_inside_ruby_format) return original(instance, managed_text, method);
    struct RubyScope {
        RubyScope() { g_inside_ruby_format = true; }
        ~RubyScope() { g_inside_ruby_format = false; }
    } scope;
    // Ruby measures the main text before replacing annotations with positioning
    // tags. Prepare the font before measurement, and carry proof through that
    // exact formatter invocation, rather than stripping arbitrary <ruby> tags.
    void *prepared = prepare_tmp_text(instance, managed_text);
    const bool translated = is_translated_managed_string(prepared);
    if (translated) finalize_tmp_text(instance, prepared);
    void *result = original(instance, prepared, method);
    if (!translated || !result || !g_string_length || !g_string_chars) return result;
    const auto length = g_string_length(result);
    std::string text;
    if (length > 0 && length <= 65536 && utf16_to_utf8(g_string_chars(result), length, &text)) {
        pthread_mutex_lock(&g_font_state_lock);
        remember_translated_text(result, text);
        pthread_mutex_unlock(&g_font_state_lock);
    }
    return result;
}

void apply_translated_ui_style(void *instance, void *managed_text,
                               const UiComponentState &previous) {
    if (!managed_text || !g_string_length || !g_string_chars) return;
    const auto length = g_string_length(managed_text);
    std::string text;
    int32_t size = 0;
    if (length < 0 || length > 1024 * 1024 ||
        !utf16_to_utf8(g_string_chars(managed_text), length, &text) ||
        !invoke_int_getter(g_ui_get_font_size_info, instance, &size) || size <= 0) return;
    auto state = previous;
    int32_t horizontal = 0, vertical = 0;
    const bool has_horizontal = invoke_int_getter(g_ui_get_horizontal_overflow_info, instance, &horizontal);
    const bool has_vertical = invoke_int_getter(g_ui_get_vertical_overflow_info, instance, &vertical);
    const auto original_horizontal = has_horizontal ? state.horizontal.observe(horizontal) : 0;
    if (has_vertical) state.vertical.observe(vertical);
    const auto visible = count_visible_codepoints(text);
    const bool explicit_break = limbus_text_provenance::explicit_line_break(text);
    const auto rect = read_component_rect(instance, g_ui_get_rect_transform_info);
    const bool fitted = has_content_fitted_height(instance);
    const bool interactive = original_horizontal == 1 && !fitted && !explicit_break && visible <= 48 &&
            rect.height > static_cast<float>(size) * 1.8f && has_interactive_text_owner(instance);
    const bool single = limbus_text_provenance::single_line_label(visible, explicit_break,
            original_horizontal == 1, rect.height, static_cast<float>(size), -1, fitted, interactive);
    const bool body = fitted || explicit_break || visible > 48 || rect.height > size * 1.8f;
    if (has_horizontal) {
        const auto desired = single ? 1 : body ? 0 : original_horizontal;
        if (horizontal != desired) invoke_int_setter(g_ui_set_horizontal_overflow_info, instance, desired);
        state.horizontal.record(desired);
    }
    // Preserve the game's vertical mask/overflow, best-fit limits, spacing and size.
    save_ui_layout_state(instance, state);
}

void *prepare_ui_text(void *instance, void *managed_text) {
    void *replacement = translate_managed_string(managed_text);
    bool translated = replacement != nullptr && is_translated_managed_string(replacement);
    if (!translated) {
        restore_ui_component_state(instance);
        return replacement;
    }
    ensure_tmp_font();
    if (instance == nullptr || g_ui_font == nullptr) return managed_text;
    void *current_font = invoke_object_getter(g_ui_get_font_info, instance);
    if (current_font != g_ui_font) {
        // Never recapture the previous Mod face as the user’s stock font.
        if (!is_owned_ui_face(current_font) && !capture_ui_component_state(instance)) return managed_text;
        invoke_object_setter(g_ui_set_font_info, instance, g_ui_font);
        uint64_t switches = g_ui_primary_font_switches.fetch_add(
                1, std::memory_order_relaxed) + 1;
        if (switches == 1 || switches % 500 == 0) {
            LT_LOGI("UI.Text Chinese primary font switches=%llu font=%p",
                    static_cast<unsigned long long>(switches), g_ui_font);
        }
    }
    UiComponentState state;
    if (find_ui_component_state(instance, &state) && state.has_font_style) {
        invoke_int_setter(g_ui_set_font_style_info, instance,
                         translated_legacy_font_style(state.font_style, g_ui_uses_system_font));
    }
    return replacement;
}

void finalize_ui_text(void *instance, void *managed_text) {
    if (instance == nullptr || managed_text == nullptr ||
        !is_translated_managed_string(managed_text)) {
        return;
    }
    UiComponentState state;
    if (find_ui_component_state(instance, &state)) {
        apply_translated_ui_style(instance, managed_text, state);
    }
}

void replacement_tmp_set_text(void *instance, void *managed_text, const void *method) {
    void *replacement = prepare_tmp_text(instance, managed_text);
    g_original_tmp_set_text(instance, replacement, method);
    finalize_tmp_text(instance, replacement);
    observe_popup_font(instance, replacement, false);
}

// The first battle uses this separate presenter, not TutorialTextDataLoader.
// Only its description target belongs to the tutorial record. Do not put a
// tutorial key in the global UI scope while the game updates adjacent controls.
struct StartTutorialBinding {
    void *owner_class = nullptr, *data_class = nullptr;
    const void *target = nullptr, *key = nullptr, *from_tutorial = nullptr;
} g_start_tutorial;
struct TutorialPosition { float x, y, z; };
static_assert(sizeof(TutorialPosition) == 12, "Unity Vector3 has three float components");
using start_tutorial_text_fn = void (*)(void *, void *, const void *);
using start_tutorial_position_fn = void (*)(void *, void *, TutorialPosition, const void *);
start_tutorial_text_fn g_original_start_tutorial_text = nullptr;
start_tutorial_position_fn g_original_start_tutorial_position = nullptr;

std::string start_tutorial_key(void *owner, void *data) {
    const auto &binding = g_start_tutorial;
    if (!owner || !data || !binding.target || !binding.key || !binding.from_tutorial ||
            !g_object_get_class || !g_field_get_value || !g_string_length || !g_string_chars ||
            g_object_get_class(owner) != binding.owner_class ||
            g_object_get_class(data) != binding.data_class || !is_unity_main_thread()) return {};
    bool from_tutorial = false;
    g_field_get_value(data, binding.from_tutorial, &from_tutorial);
    if (!from_tutorial) return {}; // Other descriptions can use a different table.
    void *value = nullptr;
    g_field_get_value(data, binding.key, &value);
    if (!value) return {};
    const int32_t length = g_string_length(value);
    std::string key;
    if (length <= 0 || length > 256 || !utf16_to_utf8(g_string_chars(value), length, &key) ||
            std::any_of(key.begin(), key.end(), [](unsigned char c) { return c < 32; })) return {};
    return "@tutorial:" + key;
}

void apply_start_tutorial_text(void *owner, const std::string &key) {
    if (!owner || key.empty() || !g_tmp_get_text_info || !g_tmp_set_text_info || !g_original_tmp_set_text) return;
    auto translation = g_model_fields.find(key + '\x1f' + "content");
    if (translation == g_model_fields.end()) {
        static std::atomic<bool> missing{false};
        if (!missing.exchange(true)) append_native_metadata("font-state.log", "start_tutorial_text=missing_record");
        return;
    }
    void *target = nullptr;
    g_field_get_value(owner, g_start_tutorial.target, &target);
    auto target_root = limbus_managed::retain(g_gc, target);
    if (!target_root) return;
    void *source = invoke_object_getter(g_tmp_get_text_info, target);
    if (!source || g_string_length(source) <= 0) return;
    void *translated = translate_managed_string(source, key, "content");
    // Use the same provenance/font/material path as other translated TMP text.
    // The game's data object, position, animation and progress are unchanged.
    if (translated != source) replacement_tmp_set_text(target, translated, g_tmp_set_text_info);
    if (is_translated_managed_string(translated)) {
        // SetTextAndPosition can restore a no-wrap preset after its nested
        // SetText call. Reapply the target's layout even when text is unchanged.
        finalize_tmp_text(target, translated);
        static std::atomic<uint64_t> applied{0};
        const auto count = applied.fetch_add(1) + 1;
        if (count == 1 || count % 50 == 0) {
            char status[80];
            snprintf(status, sizeof(status), "start_tutorial_text=applied count=%llu", static_cast<unsigned long long>(count));
            append_native_metadata("font-state.log", status);
        }
    }
}

template<class Update>
void update_start_tutorial_text(void *owner, void *data, Update update) {
    const auto key = start_tutorial_key(owner, data);
    auto owner_root = key.empty() ? limbus_managed::Ref{} : limbus_managed::retain(g_gc, owner);
    update(); // Preserve the game's exception and original calls, including null arguments.
    if (owner_root) apply_start_tutorial_text(owner_root->get(), key);
}
void replacement_start_tutorial_text(void *owner, void *data, const void *method) {
    update_start_tutorial_text(owner, data, [&] { g_original_start_tutorial_text(owner, data, method); });
}
void replacement_start_tutorial_position(void *owner, void *data, TutorialPosition position, const void *method) {
    update_start_tutorial_text(owner, data, [&] { g_original_start_tutorial_position(owner, data, position, method); });
}

void prepare_notice_body(void *target) {
    if (!target) return;
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_notice_texts.find(target);
    const bool registered = found != g_notice_texts.end() && !found->second.mail;
    pthread_mutex_unlock(&g_font_state_lock);
    if (!registered) return;
    // Run before SetData measures preferredHeight, including after TMP restores an original style.
    // No font size, link, colour or unrelated component is changed.
    int32_t wrapping = 0;
    if (read_tmp_wrapping(target, &wrapping)) write_tmp_wrapping(target, tmp_wrapping_mode(wrapping, true));
    int32_t mode = 0;
    if (invoke_int_getter(g_tmp_get_overflow_mode_info, target, &mode) && (mode == 1 || mode == 3))
        invoke_int_setter(g_tmp_set_overflow_mode_info, target, 0);
}

// Re-measure only verified body components. Keep the scroll viewport and title/date layout intact.
void reflow_notice_body(void *target) {
    if (!target || !g_notice_preferred_info || !g_notice_set_extent_info || !g_runtime_invoke || !g_object_unbox) return;
    auto rect = read_component_rect(target, g_tmp_get_rect_transform_info);
    void *transform = invoke_object_getter(g_tmp_get_rect_transform_info, target);
    if (!rect.valid || !transform) return;
    float width = rect.width;
    void *parent = invoke_object_getter(g_transform_get_parent_info, transform);
    if (parent && g_object_get_class && g_object_get_class(parent) == g_notice_rect_class) {
        auto available = read_component_rect(parent, g_component_get_transform_info);
        if (available.valid) width = std::min(width, available.width);
    }
    void *exception = nullptr;
    if (width < rect.width) {
        int32_t axis = 0; void *args[] = {&axis, &width};
        g_runtime_invoke(g_notice_set_extent_info, transform, args, &exception);
        if (exception) return;
    }
    float max_height = 100000.0f;
    void *args[] = {&width, &max_height};
    void *boxed = g_runtime_invoke(g_notice_preferred_info, target, args, &exception);
    if (exception || !boxed) return;
    auto values = static_cast<float *>(g_object_unbox(boxed));
    if (!values || !std::isfinite(values[1]) || values[1] <= 0 || values[1] >= max_height) return;
    float height = std::ceil(values[1]);
    if (std::fabs(height - rect.height) < .5f) return;
    int32_t axis = 1; void *height_args[] = {&axis, &height};
    g_runtime_invoke(g_notice_set_extent_info, transform, height_args, &exception);
}

void *translated_notice_body(void *source, bool mail = false) {
    if (!source || !g_live_resources || !g_notice_bridge_method || !g_string_length || !g_string_chars || !g_string_new_utf16) return source;
    const auto code = g_language_codes.find(g_observed_language.load());
    const int32_t length = g_string_length(source);
    if (code == g_language_codes.end() || length <= 0 || length > 128 * 1024) return source;
    auto retained = limbus_managed::retain(g_gc, source);
    if (!retained) return source;
    LimbusResourceJniScope jni;
    if (!jni.valid()) return source;
    const std::string channel = std::string(mail ? "MAIL:" : "") + code->second;
    auto language = jni.env->NewStringUTF(channel.c_str());
    auto original = jni.env->NewString(reinterpret_cast<const jchar *>(g_string_chars(retained->get())), length);
    if (!language || !original || jni.env->ExceptionCheck()) return source;
    auto result = static_cast<jstring>(jni.env->CallStaticObjectMethod(nativeEngineClass, g_notice_bridge_method, language, original));
    if (jni.env->ExceptionCheck() || !result) return source;
    const auto size = jni.env->GetStringLength(result);
    if (size <= 0 || size > 256 * 1024 || !ensure_tmp_font()) return source;
    const auto chars = jni.env->GetStringChars(result, nullptr);
    if (!chars) return source;
    auto translated = g_string_new_utf16(reinterpret_cast<const uint16_t *>(chars), size);
    jni.env->ReleaseStringChars(result, chars);
    return translated ? translated : source;
}

void *translate_notice_component(void *target, void *source) {
    if (!is_notice_text(target) || !source || !g_string_length || !g_string_chars) return source;
    pthread_mutex_lock(&g_font_state_lock);
    const NoticeTextState state = g_notice_texts[target];
    pthread_mutex_unlock(&g_font_state_lock);
    if (!state.dynamic) return source;
    std::string raw;
    const int32_t length = g_string_length(source);
    if (length <= 0 || length > 128 * 1024 || !utf16_to_utf8(g_string_chars(source), length, &raw)) return source;
    if (raw == state.translated) return source;
    if (raw == state.source) return state.retained ? state.retained->get() : source;
    void *replacement = translated_notice_body(source, state.mail);
    auto retained = replacement != source ? limbus_managed::retain(g_gc, replacement) : nullptr;
    std::string translated;
    if (retained && !utf16_to_utf8(g_string_chars(retained->get()), g_string_length(retained->get()), &translated)) retained.reset();
    pthread_mutex_lock(&g_font_state_lock);
    auto found = g_notice_texts.find(target);
    if (found != g_notice_texts.end() && found->second.id == state.id) {
        found->second.source = raw; found->second.translated = retained ? translated : ""; found->second.retained = retained;
    }
    pthread_mutex_unlock(&g_font_state_lock);
    return retained ? retained->get() : source;
}

template<size_t Slot>
void replacement_notice_extra(void *instance, void *source, const void *method) {
    void *target = nullptr;
    if (instance && g_notice_extra_fields[Slot] && g_field_get_value) g_field_get_value(instance, g_notice_extra_fields[Slot], &target);
    int32_t id = 0;
    if (target && invoke_int_getter(g_object_get_instance_id_info, target, &id) && id) {
        pthread_mutex_lock(&g_font_state_lock);
        if (g_notice_texts.size() >= 256 && !g_notice_texts.count(target)) g_notice_texts.erase(g_notice_texts.begin());
        NoticeTextState state(id); state.dynamic = true; state.body = Slot == 2; state.mail = Slot >= 3;
        g_notice_texts[target] = std::move(state);
        pthread_mutex_unlock(&g_font_state_lock);
    }
    prepare_notice_body(target);
    g_original_notice_extra[Slot](instance, source, method);
    prepare_notice_body(target);
    if (Slot == 2) reflow_notice_body(target);
}

void replacement_notice_set_data(void *instance, void *source, const void *method) {
    void *target = nullptr;
    if (instance && g_notice_body_field && g_field_get_value)
        g_field_get_value(instance, g_notice_body_field, &target);
    void *replacement = source;
    limbus_managed::Ref notice_root;
    int32_t id = 0;
    if (target && invoke_int_getter(g_object_get_instance_id_info, target, &id) && id) {
        replacement = translated_notice_body(source);
        if (replacement != source) {
            notice_root = limbus_managed::retain(g_gc, replacement);
            if (!notice_root) replacement = source;
        }
        std::string translated;
        if (replacement != source && g_string_length && g_string_chars)
            utf16_to_utf8(g_string_chars(replacement), g_string_length(replacement), &translated);
        std::string formatted;
        void *format = nullptr;
        if (!translated.empty() && g_notice_format_field) g_field_get_value(instance, g_notice_format_field, &format);
        if (format && g_string_length(format) <= 4096 && utf16_to_utf8(g_string_chars(format), g_string_length(format), &formatted)) {
            auto at = formatted.find("{0}");
            if (at != std::string::npos && formatted.find("{0}", at + 3) == std::string::npos) formatted.replace(at, 3, translated);
            else formatted.clear();
        }
        pthread_mutex_lock(&g_font_state_lock);
        if (g_notice_texts.size() >= 256 && !g_notice_texts.count(target)) g_notice_texts.erase(g_notice_texts.begin());
        g_notice_texts[target] = {id, translated};
        g_notice_texts[target].formatted = formatted;
        pthread_mutex_unlock(&g_font_state_lock);
    }
    prepare_notice_body(target);
    g_original_notice_set_data(instance, replacement, method);
    prepare_notice_body(target);
    reflow_notice_body(target);
}

void replacement_tmp_parse_input(void *instance, const void *method) {
    if (g_original_tmp_parse_input == nullptr) return;
    if (instance == nullptr || g_inside_tmp_parse || g_tmp_get_text_info == nullptr ||
        g_original_tmp_set_text == nullptr) {
        g_original_tmp_parse_input(instance, method);
        return;
    }
    bool measuring = false;
    if (g_tmp_measuring_field && g_field_get_value)
        g_field_get_value(instance, g_tmp_measuring_field, &measuring);
    if (measuring) {
        // GetPreferredValues shares this parser with rendering. Mutating text,
        // font/material or localized layout here dirties the very layout being
        // measured (notably ContentSizeFitter-driven recycled roster labels).
        // The display setters/render pass prepare the text outside measurement.
        g_original_tmp_parse_input(instance, method);
        return;
    }
    // Serialized prefab text and char-buffer inputs can bypass all string
    // setters. Read through TMP's getter at its common parsing boundary, never
    // through a guessed IL2CPP field offset. Font/layout APIs may re-enter this
    // method while measuring text; nested calls must retain Unity's own path.
    struct ParseGuard {
        ParseGuard() { g_inside_tmp_parse = true; }
        ~ParseGuard() { g_inside_tmp_parse = false; }
    } guard;
    void *source = invoke_object_getter(g_tmp_get_text_info, instance);
    // Parsing also runs for numeric buffers and recycled objects that never
    // passed through a translated setter. It must not restore stale layout.
    void *replacement = prepare_tmp_text(instance, source, false);
    if (replacement != source) {
        g_original_tmp_set_text(instance, replacement, g_tmp_set_text_info);
        uint64_t hits = g_render_translation_hits.fetch_add(1, std::memory_order_relaxed) + 1;
        if (hits == 1 || hits % 500 == 0) {
            LT_LOGI("TMP render-boundary translation hits=%llu",
                    static_cast<unsigned long long>(hits));
        }
    }
    finalize_tmp_text(instance, replacement);
    clear_inline_tmp_materials(instance);
    g_original_tmp_parse_input(instance, method);
    observe_ego_passive_heading(instance, replacement);
    observe_popup_font(instance, replacement, false);
}

void replacement_tmp_set_text_one(void *instance, void *managed_text, const void *method) {
    void *replacement = prepare_tmp_text(instance, managed_text);
    g_original_tmp_set_text_one(instance, replacement, method);
    finalize_tmp_text(instance, replacement);
    observe_popup_font(instance, replacement, false);
}

void replacement_ui_set_text(void *instance, void *managed_text, const void *method) {
    void *replacement = prepare_ui_text(instance, managed_text);
    g_original_ui_set_text(instance, replacement, method);
    finalize_ui_text(instance, replacement);
    observe_popup_font(instance, replacement, true);
}

void replacement_announcer_set_description(void *instance, void *managed_text, const void *method) {
    void *description = nullptr;
    if (instance && g_announcer_description_field && g_field_get_value)
        g_field_get_value(instance, g_announcer_description_field, &description);
    int32_t id = 0;
    if (description && invoke_int_getter(g_object_get_instance_id_info, description, &id) && id) {
        pthread_mutex_lock(&g_font_state_lock);
        if (g_announcer_text_ids.size() >= 32 && !g_announcer_text_ids.count(description)) g_announcer_text_ids.clear();
        g_announcer_text_ids[description] = id;
        pthread_mutex_unlock(&g_font_state_lock);
    }
    // Translate before the original method measures text and starts scrolling.
    void *translated = translate_managed_string(managed_text);
    if (translated != managed_text && !ensure_tmp_font()) translated = managed_text;
    g_original_announcer_set_description(instance, translated, method);
}

void replacement_tmp_set_text_string(void *instance, void *managed_text, bool sync_input,
                                     const void *method) {
    void *replacement = prepare_tmp_text(instance, managed_text);
    g_original_tmp_set_text_string(instance, replacement, sync_input, method);
    finalize_tmp_text(instance, replacement);
    observe_popup_font(instance, replacement, false);
}

bool read_exact(FILE *file, void *buffer, size_t size) {
    return size == 0 || fread(buffer, 1, size, file) == size;
}

bool read_u32(FILE *file, uint32_t *value) {
    uint32_t encoded = 0;
    if (!read_exact(file, &encoded, sizeof(encoded))) return false;
    *value = ntohl(encoded);
    return true;
}

bool read_string(FILE *file, std::string *value) {
    uint32_t size = 0;
    if (!read_u32(file, &size) || size > kMaxStringBytes) return false;
    value->resize(size);
    return read_exact(file, size == 0 ? nullptr : &(*value)[0], size);
}

void rebuild_package_line_break_index(
        const limbus_index::Table &translations,
        const std::unordered_set<std::string> *identity_labels = nullptr) {
    g_package_line_breaks.clear();
    std::unordered_set<std::string> ambiguous;
    const auto register_variant = [&ambiguous](const std::string &variant,
                                               const std::string &translation) {
        if (variant == translation || ambiguous.find(variant) != ambiguous.end()) return;
        auto existing = g_package_line_breaks.find(variant);
        if (existing == g_package_line_breaks.end()) {
            g_package_line_breaks.emplace(variant, translation);
        } else if (existing->second != translation) {
            // 展平形式有歧义时宁可保留游戏文本，也不能恢复成另一个人格的换行结构。
            g_package_line_breaks.erase(existing);
            ambiguous.insert(variant);
        }
    };
    const auto register_translation = [&register_variant](const std::string &translation) {
        if (translation.find('\n') == std::string::npos) return;
        std::string spaced = translation;
        std::replace(spaced.begin(), spaced.end(), '\n', ' ');
        register_variant(spaced, translation);
        std::string compact = translation;
        compact.erase(std::remove(compact.begin(), compact.end(), '\n'), compact.end());
        register_variant(compact, translation);
    };
    if (identity_labels) for (const auto &label : *identity_labels) register_translation(label);
    for (const auto &entry : translations) {
        // The previous merged map inserted identity labels first. Preserve that
        // key precedence and one shared ambiguity set without copying the map.
        if (!identity_labels || identity_labels->count(std::string(entry.first)) == 0)
            register_translation(std::string(entry.second));
    }
}

// Bounded metadata only: never includes game text, account information or resource contents.
void write_runtime_receipt(const char *state) {
    std::string root(g_active_pointer);
    const size_t slash = root.rfind('/');
    if (slash == std::string::npos) return;
    root.resize(slash);
    char request[80] = {};
    FILE *token = fopen((root + "/launch.request").c_str(), "r");
    if (token == nullptr) return;
    const bool read = fgets(request, sizeof(request), token) != nullptr;
    fclose(token);
    request[strcspn(request, "\r\n")] = 0;
    if (!read || strlen(request) != 36 || strspn(request, "0123456789abcdef-") != 36) return;
    const char *profile = getenv("V_LIMBUS_NATIVE_PROFILE");
    if (profile == nullptr || strlen(profile) > 64 || strspn(profile, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-") != strlen(profile)) profile = "";
    const std::string target = root + "/runtime-state.properties";
    const std::string temporary = target + "." + std::to_string(getpid()) + ".tmp";
    FILE *output = fopen(temporary.c_str(), "w");
    if (output == nullptr) return;
    fprintf(output, "request=%s\nstate=%s\npid=%d\nentries=%zu\nterms=%zu\nnativeProfile=%s\n",
            request, state, getpid(), g_index.size(), g_terms.size(), profile);
    fprintf(output, "liveResources=%d\nliveResourceMerges=%llu\n", g_live_resources, static_cast<unsigned long long>(g_live_resource_hits.load()));
    fprintf(output, "indexBacking=read_only_file_pages\nindexMappedBytes=%zu\nliveMappedBytes=%zu\n",
            g_index_mapping ? g_index_mapping->size() : 0, g_live_mapping ? g_live_mapping->size() : 0);
    fprintf(output, "fontState=%s\nfontAttempts=%u\n",
            g_font_ready ? "ready" : g_font_attempts >= 3 ? "failed" : "pending", g_font_attempts);
    fflush(output);
    fsync(fileno(output));
    fclose(output);
    if (rename(temporary.c_str(), target.c_str()) != 0) unlink(temporary.c_str());
}

bool load_index_file(const char *path) {
    auto backing = limbus_index::File::open(path);
    if (!backing) {
        LT_LOGW("Index file is not readable path=%s errno=%d", path, errno);
        return false;
    }
    limbus_index::Reader file(backing);
    unsigned char magic[sizeof(kIndexMagic)] = {};
    uint32_t schema = 0;
    uint32_t count = 0;
    uint32_t term_count = 0;
    uint32_t contextual_count = 0;
    bool valid = read_exact(file, magic, sizeof(magic)) &&
                 memcmp(magic, kIndexMagic, sizeof(magic)) == 0 &&
                 read_u32(file, &schema) && schema == kIndexSchema &&
                 read_u32(file, &count) && count <= kMaxEntries &&
                 read_u32(file, &term_count) && term_count <= kMaxEntries &&
                 read_u32(file, &contextual_count) && contextual_count <= kMaxEntries;
    limbus_index::Table loaded;
    std::unordered_map<std::string, std::string> loaded_terms;
    limbus_index::Table loaded_contextual;
    if (valid) {
        loaded.reserve(count);
        for (uint32_t i = 0; i < count; ++i) {
            std::string_view source;
            std::string_view translation;
            if (!read_string(file, &source) || !read_string(file, &translation) || source.empty()) {
                valid = false;
                break;
            }
            loaded[source] = translation;
        }
        loaded_terms.reserve(term_count);
        for (uint32_t i = 0; valid && i < term_count; ++i) {
            std::string source;
            std::string translation;
            if (!read_string(file, &source) || !read_string(file, &translation) || source.empty()) {
                valid = false;
                break;
            }
            loaded_terms[source] = translation;
        }
        loaded_contextual.reserve(contextual_count);
        for (uint32_t i = 0; valid && i < contextual_count; ++i) {
            std::string_view key;
            std::string_view translation;
            if (!read_string(file, &key) || !read_string(file, &translation) || key.empty()) {
                valid = false;
                break;
            }
            loaded_contextual[key] = translation;
        }
    }
    valid = valid && file.at_end();
    if (!valid || loaded.size() != count || loaded_terms.size() != term_count ||
        loaded_contextual.size() != contextual_count) {
        LT_LOGW("Reject invalid translation index path=%s schema=%u declared=%u/%u/%u loaded=%zu/%zu/%zu",
                path, schema, count, term_count, contextual_count,
                loaded.size(), loaded_terms.size(), loaded_contextual.size());
        return false;
    }
    g_font_catalogue.clear();
    g_index.swap(loaded);
    g_terms.swap(loaded_terms);
    g_contextual_index.swap(loaded_contextual);
    g_index_mapping = std::move(backing);
    for (const auto *table : {&g_index, &g_contextual_index}) {
        for (const auto &entry : *table) {
            const auto separator = entry.first.rfind('\x1f');
            const std::string source(table == &g_contextual_index && separator != std::string::npos
                    ? entry.first.substr(separator + 1) : entry.first);
            // Identity guards may contain untranslated kana or placeholder
            // metadata. They block a wrong replacement, not authorize a font.
            if (source != entry.second || !contains_japanese_kana(source))
                g_font_catalogue.add(std::string(entry.second));
        }
    }
    LT_LOGI("Font provenance catalogue labels=%zu templates=%zu",
            g_font_catalogue.label_count(), g_font_catalogue.pattern_count());
    rebuild_package_line_break_index(g_index);
    rebuild_term_trie();
    LT_LOGI("Loaded multilingual full-text translation index entries=%zu terms=%zu contexts=%zu lineBreaks=%zu path=%s",
            g_index.size(), g_terms.size(), g_contextual_index.size(), g_package_line_breaks.size(), path);
    return true;
}

bool load_active_index() {
    FILE *pointer = fopen(g_active_pointer, "r");
    if (pointer == nullptr) {
        LT_LOGI("No active translation index pointer path=%s", g_active_pointer);
        return false;
    }
    char index_path[PATH_MAX] = {};
    bool valid = fgets(index_path, sizeof(index_path), pointer) != nullptr;
    fclose(pointer);
    if (!valid) {
        LT_LOGW("Active translation index pointer is empty path=%s", g_active_pointer);
        return false;
    }
    index_path[strcspn(index_path, "\r\n")] = 0;
    if (index_path[0] != '/') {
        LT_LOGW("Reject non-absolute translation index path=%s", index_path);
        return false;
    }
    std::string allowed(g_active_pointer);
    allowed.resize(allowed.rfind('/') + 1);
    allowed += "versions/";
    char canonical[PATH_MAX] = {};
    char canonical_root[PATH_MAX] = {};
    if (realpath(allowed.c_str(), canonical_root) == nullptr) return false;
    allowed = std::string(canonical_root) + "/";
    if (realpath(index_path, canonical) == nullptr || strncmp(canonical, allowed.c_str(), allowed.size()) != 0) {
        LT_LOGW("Reject translation index outside generation directory");
        return false;
    }
    return load_index_file(canonical);
}

bool load_live_font_catalogue() {
    std::string path(g_active_pointer);
    path.resize(path.rfind('/') + 1);
    path += "live-fonts.bin";
    auto backing = limbus_index::File::open(path.c_str());
    if (!backing) return false;
    limbus_index::Reader file(backing);
    const unsigned char expected[] = {'L', 'Z', 'F', 'C', '2', 0};
    unsigned char magic[sizeof(expected)] = {};
    uint32_t count = 0;
    bool valid = read_exact(file, magic, sizeof(magic)) && memcmp(magic, expected, sizeof(magic)) == 0 &&
            read_u32(file, &count) && count <= kMaxEntries;
    std::unordered_set<std::string> labels;
    if (valid) labels.reserve(count);
    size_t bytes = 0;
    for (uint32_t n = 0; valid && n < count; ++n) {
        std::string text;
        valid = read_string(file, &text) && is_usable_display_text(text) && !text.empty() &&
                (bytes += text.size()) <= 64u * 1024u * 1024u;
        if (valid) labels.emplace(std::move(text));
    }
    uint32_t model_count = 0;
    limbus_index::Table models;
    valid = valid && labels.size() == count && read_u32(file, &model_count) && model_count <= kMaxEntries;
    if (valid) models.reserve(model_count);
    for (uint32_t n = 0; valid && n < model_count; ++n) {
        std::string_view key, value;
        valid = read_string(file, &key) && read_string(file, &value);
        const auto separator = key.find('\x1f');
        valid = valid && !key.empty() && key.front() == '@' && key.size() <= 320 &&
                separator != std::string::npos && separator == key.rfind('\x1f') &&
                is_display_string_field(std::string(key.substr(separator + 1)).c_str()) &&
                is_usable_display_text(std::string(value)) && !value.empty() &&
                (bytes += key.size() + value.size()) <= 64u * 1024u * 1024u &&
                models.emplace(key, value).second;
    }
    valid = valid && file.at_end();
    if (!valid) return false;
    g_model_fields = std::move(models);
    g_live_mapping = std::move(backing);
    for (const auto &label : labels) g_font_catalogue.add(label);
    rebuild_package_line_break_index(g_index, &labels);
    LT_LOGI("Prepared live resource font catalogue labels=%u models=%u", count, model_count);
    return true;
}

bool locate_runtime_symbol(const void *symbol, limbus_runtime::ModuleOwner &owner) {
    Dl_info info = {};
    if (dladdr(symbol, &info) == 0) return false;
    owner = {info.dli_fbase, info.dli_fname};
    return true;
}

bool report_il2cpp_resolver(const limbus_runtime::Symbols &resolver, bool query_domain) {
#if defined(__aarch64__)
    struct HookMetricsReceipt {
        A64HookMetrics before{};
        HookMetricsReceipt() { A64ReadHookMetrics(&before); }
        ~HookMetricsReceipt() {
            A64HookMetrics after{}; A64ReadHookMetrics(&after);
            char line[240];
            snprintf(line, sizeof(line), "pid=%d phase=hook_mapping calls=%llu mapsUs=%llu protectionUs=%llu reads=%llu pages=%llu reused=%llu",
                    getpid(), (unsigned long long)(after.calls-before.calls),
                    (unsigned long long)(after.maps_us-before.maps_us),
                    (unsigned long long)(after.protection_us-before.protection_us),
                    (unsigned long long)(after.protection_reads-before.protection_reads),
                    (unsigned long long)(after.relay_pages-before.relay_pages),
                    (unsigned long long)(after.reused_slots-before.reused_slots));
            append_native_metadata("startup-timing.log", line);
        }
    } hook_metrics_receipt;
#endif
    typedef void *(*domain_get_fn)();
    typedef const void **(*domain_get_assemblies_fn)(const void *, size_t *);
    typedef const void *(*assembly_get_image_fn)(const void *);
    typedef size_t (*image_get_class_count_fn)(const void *);
    typedef void *(*image_get_class_fn)(const void *, size_t);
    typedef const char *(*class_get_name_fn)(void *);
    typedef void *(*class_from_name_fn)(const void *, const char *, const char *);
    typedef const void *(*class_get_method_from_name_fn)(void *, const char *, int);
    typedef const void *(*class_get_methods_fn)(void *, void **);
    typedef const char *(*method_get_name_fn)(const void *);
    typedef uint32_t (*method_get_param_count_fn)(const void *);
    typedef uint32_t (*method_get_flags_fn)(const void *, uint32_t *);
    typedef const void *(*method_get_param_fn)(const void *, uint32_t);
    typedef const void *(*method_get_return_type_fn)(const void *);
    typedef char *(*type_get_name_fn)(const void *);
    typedef void (*il2cpp_free_fn)(void *);

    domain_get_fn domain_get = resolver.resolve<domain_get_fn>("il2cpp_domain_get");
    domain_get_assemblies_fn domain_get_assemblies =
            resolver.resolve<domain_get_assemblies_fn>("il2cpp_domain_get_assemblies");
    assembly_get_image_fn assembly_get_image =
            resolver.resolve<assembly_get_image_fn>("il2cpp_assembly_get_image");
    image_get_class_count_fn image_get_class_count =
            resolver.resolve<image_get_class_count_fn>("il2cpp_image_get_class_count");
    image_get_class_fn image_get_class =
            resolver.resolve<image_get_class_fn>("il2cpp_image_get_class");
    class_get_name_fn class_get_name =
            resolver.resolve<class_get_name_fn>("il2cpp_class_get_name");
    class_get_name_fn class_get_namespace =
            resolver.resolve<class_get_name_fn>("il2cpp_class_get_namespace");
    class_from_name_fn class_from_name =
            resolver.resolve<class_from_name_fn>("il2cpp_class_from_name");
    class_get_method_from_name_fn class_get_method_from_name =
            resolver.resolve<class_get_method_from_name_fn>("il2cpp_class_get_method_from_name");
    class_get_methods_fn class_get_methods =
            resolver.resolve<class_get_methods_fn>("il2cpp_class_get_methods");
    method_get_name_fn method_get_name =
            resolver.resolve<method_get_name_fn>("il2cpp_method_get_name");
    method_get_param_count_fn method_get_param_count =
            resolver.resolve<method_get_param_count_fn>("il2cpp_method_get_param_count");
    method_get_flags_fn method_get_flags =
            resolver.resolve<method_get_flags_fn>("il2cpp_method_get_flags");
    method_get_param_fn method_get_param =
            resolver.resolve<method_get_param_fn>("il2cpp_method_get_param");
    method_get_return_type_fn method_get_return_type =
            resolver.resolve<method_get_return_type_fn>("il2cpp_method_get_return_type");
    auto method_get_class = resolver.resolve<void *(*)(const void *)>("il2cpp_method_get_class");
    auto method_is_generic = resolver.resolve<bool (*)(const void *)>("il2cpp_method_is_generic");
    auto class_from_type = resolver.resolve<void *(*)(const void *)>("il2cpp_class_from_type");
    auto class_is_enum = resolver.resolve<bool (*)(void *)>("il2cpp_class_is_enum");
    auto class_get_field_from_name = resolver.resolve<const void *(*)(void *, const char *)>(
            "il2cpp_class_get_field_from_name");
    auto field_get_flags = resolver.resolve<int (*)(const void *)>("il2cpp_field_get_flags");
    auto field_static_get_value = resolver.resolve<void (*)(const void *, void *)>(
            "il2cpp_field_static_get_value");
    type_get_name_fn type_get_name = resolver.resolve<type_get_name_fn>("il2cpp_type_get_name");
    il2cpp_free_fn il2cpp_free = resolver.resolve<il2cpp_free_fn>("il2cpp_free");
    string_length_fn string_length = resolver.resolve<string_length_fn>("il2cpp_string_length");
    string_chars_fn string_chars = resolver.resolve<string_chars_fn>("il2cpp_string_chars");
    string_new_utf16_fn string_new_utf16 =
            resolver.resolve<string_new_utf16_fn>("il2cpp_string_new_utf16");
    runtime_invoke_fn runtime_invoke = resolver.resolve<runtime_invoke_fn>("il2cpp_runtime_invoke");
    auto object_new = resolver.resolve<void *(*)(void *)>("il2cpp_object_new");
    object_get_class_fn object_get_class =
            resolver.resolve<object_get_class_fn>("il2cpp_object_get_class");
    object_unbox_fn object_unbox = resolver.resolve<object_unbox_fn>("il2cpp_object_unbox");
    limbus_managed::GcApi gc;
    gc.retain = resolver.resolve<decltype(gc.retain)>("il2cpp_gchandle_new");
    gc.weak = resolver.resolve<decltype(gc.weak)>("il2cpp_gchandle_new_weakref");
    gc.target = resolver.resolve<decltype(gc.target)>("il2cpp_gchandle_get_target");
    gc.release = resolver.resolve<decltype(gc.release)>("il2cpp_gchandle_free");
    class_get_parent_fn class_get_parent =
            resolver.resolve<class_get_parent_fn>("il2cpp_class_get_parent");
    class_get_fields_fn class_get_fields =
            resolver.resolve<class_get_fields_fn>("il2cpp_class_get_fields");
    field_get_name_fn field_get_name =
            resolver.resolve<field_get_name_fn>("il2cpp_field_get_name");
    field_get_type_fn field_get_type =
            resolver.resolve<field_get_type_fn>("il2cpp_field_get_type");
    field_get_value_fn field_get_value =
            resolver.resolve<field_get_value_fn>("il2cpp_field_get_value");
    field_set_value_fn field_set_value =
            resolver.resolve<field_set_value_fn>("il2cpp_field_set_value");
    if (domain_get == nullptr || domain_get_assemblies == nullptr || assembly_get_image == nullptr ||
        class_from_name == nullptr || class_get_method_from_name == nullptr) {
        LT_LOGW("IL2CPP exports missing domain=%p assemblies=%p image=%p class=%p method=%p",
                reinterpret_cast<void *>(domain_get), reinterpret_cast<void *>(domain_get_assemblies),
                reinterpret_cast<void *>(assembly_get_image), reinterpret_cast<void *>(class_from_name),
                reinterpret_cast<void *>(class_get_method_from_name));
        return false;
    }
    if (!query_domain) return false;
    void *domain = domain_get();
    size_t assembly_count = 0;
    const void **assemblies = domain == nullptr ? nullptr : domain_get_assemblies(domain, &assembly_count);
    if (assemblies == nullptr || assembly_count == 0) return false;
    const void *tmp_method = nullptr;
    const void *ui_method = nullptr;
    const void *tmp_set_font_method = nullptr;
    const void *tmp_get_font_method = nullptr;
    const void *create_tmp_font_method = nullptr;
    const void *create_dynamic_font_method = nullptr;
    const void *tmp_set_text_one_method = nullptr;
    const void *tmp_set_text_string_method = nullptr;
    void *tmp_text_class = nullptr;
    void *tmp_wrapping_class = nullptr;
    void *rich_text_matcher_class = nullptr, *material_writer_class = nullptr, *material_reference_class = nullptr;
    void *story_dialog_class = nullptr;
    void *story_data_class = nullptr;
    void *story_asset_loader_class = nullptr, *tutorial_loader_class = nullptr, *battle_tutorial_class = nullptr;
    void *text_data_set_class = nullptr, *gift_popup_data_class = nullptr;
    void *text_data_manager_class = nullptr, *custom_localize_class = nullptr;
    void *localize_model_base = nullptr;
    void *language_font_classes[kLanguageFontBindingCount] = {};
    const char *language_font_names[] = {"TextMeshProLanguageSetter", "TextMeshProLanguageSetterWithStatus",
                                        "FontSetter", "FontTypesCategorySetter", "FixedFontSetter", "PretendardFontSetter"};
    void *localized_layout_classes[2] = {}, *localized_layout_item_classes[2] = {};
    void *skill_label_class = nullptr, *material_label_class = nullptr, *rect_utility_class = nullptr, *card_title_class = nullptr;
    void *title_size_checker_class = nullptr;
    void *observation_class = nullptr;
    void *exp_gauge_class = nullptr, *mirror_finished_class = nullptr, *mirror_reward_popup_class = nullptr;
    void *mirror_confirm_classes[2] = {};
    const char *localized_layout_names[] = {"TextSizeByLocalize", "TextMarginByLocalize"};
    const char *localized_layout_item_names[] = {"TextChangeInfoByLocalize", "TextMarginInfoByLocalize"};
    void *announcer_ui_class = nullptr;
    void *choice_scroll_class = nullptr;
    void *choice_gift_class = nullptr;
    void *choice_button_class = nullptr;
    void *notice_body_class = nullptr;
    void *notice_extra_classes[6] = {};
    void *ui_text_class = nullptr;
    void *tmp_font_class = nullptr;
    void *unity_font_class = nullptr;
    void *unity_object_class = nullptr;
    void *component_class = nullptr;
    void *transform_class = nullptr;
    void *behaviour_class = nullptr;
    void *content_fitter_class = nullptr;
    void *click_handler_class = nullptr;
    void *game_object_class = nullptr;
    void *rect_transform_class = nullptr;
    void *material_class = nullptr;
    void *tmp_settings_class = nullptr;
    void *tmp_material_manager_class = nullptr, *tmp_shader_utilities_class = nullptr;
    void *ruby_text_classes[3] = {};
    const char *ruby_class_names[] = {"CustomRubyTextMeshProUGUI", "RubyTextMeshProUGUI", "RubyTextMeshPro"};
    void *rpg_format_class = nullptr;
    void *ui_text_data_class = nullptr;
    void *lyrics_table_class = nullptr;
    void *ui_loader_class = nullptr, *ui_parameter_loader_class = nullptr;
    void *localize_resource_class = nullptr, *text_asset_class = nullptr, *rpg_localize_resource_class = nullptr;
    const void *get_language_method = nullptr;
    const void *get_global_language_method = nullptr;
    void *get_language_class = nullptr;
    void *get_global_language_class = nullptr;
    struct AcquisitionTarget {
        std::string name;
        void *klass;
    };
    std::vector<AcquisitionTarget> acquisition_targets;
    std::unordered_set<void *> acquisition_classes;
    std::vector<uintptr_t> managed_method_addresses;
    for (size_t i = 0; assemblies != nullptr && i < assembly_count; ++i) {
        const void *image = assembly_get_image(assemblies[i]);
        if (image == nullptr) continue;
        if (image_get_class_count != nullptr && image_get_class != nullptr &&
            class_get_name != nullptr) {
            size_t class_count = image_get_class_count(image);
            for (size_t class_index = 0; class_index < class_count; ++class_index) {
                void *klass = image_get_class(image, class_index);
                const char *name = klass == nullptr ? nullptr : class_get_name(klass);
                if (klass != nullptr && class_get_methods != nullptr) {
                    void *method_iterator = nullptr;
                    const void *known_method = nullptr;
                    while ((known_method = class_get_methods(klass, &method_iterator)) != nullptr) {
                        void *address = nullptr;
                        memcpy(&address, known_method, sizeof(address));
                        if (address != nullptr) managed_method_addresses.push_back(reinterpret_cast<uintptr_t>(address));
                    }
                }
                const char *space = klass == nullptr || class_get_namespace == nullptr ? nullptr :
                        class_get_namespace(klass);
                bool rpg_localized_model = name != nullptr && space != nullptr &&
                        strcmp(space, "RPGSystem") == 0 &&
                        (strncmp(name, "RpgLocText_", 11) == 0 ||
                         strcmp(name, "RpgLocDialogueText") == 0 ||
                         strcmp(name, "RpgLocNarrationText") == 0 ||
                         strcmp(name, "RpgLocQuestStep") == 0);
                if (name != nullptr && (strncmp(name, "TextData_", 9) == 0 || rpg_localized_model) &&
                    acquisition_classes.insert(klass).second) {
                    acquisition_targets.push_back({name, klass});
                }
            }
        }
        if (tmp_method == nullptr) {
            void *klass = class_from_name(image, "TMPro", "TMP_Text");
            if (klass != nullptr) {
                tmp_text_class = klass;
                tmp_method = class_get_method_from_name(klass, "set_text", 1);
            }
        }
        if (story_dialog_class == nullptr) {
            story_dialog_class = class_from_name(image, "StorySystem", "Dialog");
        }
        if (story_data_class == nullptr)
            story_data_class = class_from_name(image, "StorySystem", "StoryData");
        if (!story_asset_loader_class)
            story_asset_loader_class = class_from_name(image, "StorySystem", "StoryAssetLoader");
        if (!tutorial_loader_class)
            tutorial_loader_class = class_from_name(image, "", "TutorialTextDataLoader");
        if (!battle_tutorial_class)
            battle_tutorial_class = class_from_name(image, "", "TutorialUIManager");
        if (!g_start_tutorial.owner_class)
            g_start_tutorial.owner_class = class_from_name(image, "StartTutorial", "StartTutorialDescriptionTextObject");
        if (!g_start_tutorial.data_class)
            g_start_tutorial.data_class = class_from_name(image, "StartTutorial", "StartTutorialDescriptionTextData");
        if (ui_text_data_class == nullptr)
            ui_text_data_class = class_from_name(image, "", "TextData_UI");
        if (g_skill_text_class == nullptr)
            g_skill_text_class = class_from_name(image, "", "TextData_Skill");
        if (!g_voice_text_class) g_voice_text_class = class_from_name(image, "", "TextData_PersonalityVoice");
        if (g_passive_text_class == nullptr)
            g_passive_text_class = class_from_name(image, "", "TextData_Passive");
        if (g_ego_gift_text_class == nullptr)
            g_ego_gift_text_class = class_from_name(image, "", "TextData_EgoGift");
        if (g_ego_gift_ability_class == nullptr)
            g_ego_gift_ability_class = class_from_name(image, "", "TextData_EgoGiftAbility");
        if (g_action_event_text_class == nullptr)
            g_action_event_text_class = class_from_name(image, "", "TextData_ActionEvents");
        if (g_event_option_text_class == nullptr)
            g_event_option_text_class = class_from_name(image, "", "TextData_DungeonEvents_Options");
        if (g_abnormality_guide_class == nullptr)
            g_abnormality_guide_class = class_from_name(image, "", "TextData_AbnormalityContents");
        if (g_abnormality_story_class == nullptr)
            g_abnormality_story_class = class_from_name(image, "", "AbnormalityStoryStaticData");
        if (g_rpg_dialogue_class == nullptr)
            g_rpg_dialogue_class = class_from_name(image, "RPGSystem", "RpgLocText_Dialogue");
        if (!rpg_localize_resource_class)
            rpg_localize_resource_class = class_from_name(image, "RPGSystem", "RpgLocalizationManager");
        if (g_rpg_dialogue_text_class == nullptr)
            g_rpg_dialogue_text_class = class_from_name(image, "RPGSystem", "RpgLocDialogueText");
        if (g_buf_text_class == nullptr)
            g_buf_text_class = class_from_name(image, "", "TextData_Buf");
        if (!g_buff_ability_text_class)
            g_buff_ability_text_class = class_from_name(image, "", "TextData_BuffAbility");
        if (!lyrics_table_class)
            lyrics_table_class = class_from_name(image, "", "BgmLyricsJsonDataList");
        if (!g_start_buff_text_class)
            g_start_buff_text_class = class_from_name(image, "", "TextData_DungeonStartBuffs");
        if (!g_railway_buff_text_class)
            g_railway_buff_text_class = class_from_name(image, "", "TextData_RailwayDungeonBuff");
        if (g_battle_keyword_text_class == nullptr)
            g_battle_keyword_text_class = class_from_name(image, "", "TextData_BattleKeywords");
        if (!g_skill_tag_text_class) g_skill_tag_text_class = class_from_name(image, "", "TextData_SkillTag");
        if (!g_gift_category_text_class) g_gift_category_text_class = class_from_name(image, "", "TextData_EgoGiftCategory");
        if (!g_character_text_class) g_character_text_class = class_from_name(image, "", "TextData_Character");
        if (!g_scenario_model_text_class) g_scenario_model_text_class = class_from_name(image, "", "TextData_ScenarioModelCode");
        if (!localize_model_base) localize_model_base = class_from_name(image, "", "LocalizeTextData");
        for (size_t slot = 0; slot < kLanguageFontBindingCount; ++slot)
            if (!language_font_classes[slot]) language_font_classes[slot] = class_from_name(image, "UtilityUI", language_font_names[slot]);
        if (!skill_label_class) skill_label_class = class_from_name(image, "BattleUI.BattleUnit.SkillInfoUI", "SkillAndCoinUI");
        if (!material_label_class) material_label_class = class_from_name(image, "MainUI", "GrowthIngredientsItem");
        if (!card_title_class) card_title_class = class_from_name(image, "MainUI", "PersonalitySlotTextInfo");
        if (!title_size_checker_class) title_size_checker_class = class_from_name(image, "", "TextSizeCheckerByTextLine");
        if (!observation_class) observation_class = class_from_name(image, "MainUI", "ObservationEgoGiftUI");
        if (!exp_gauge_class) exp_gauge_class = class_from_name(image, "MainUI", "ExpGaugeUI");
        if (!mirror_finished_class) mirror_finished_class = class_from_name(image, "MainUI", "MirrorDungeonFinishedPanel");
        if (!mirror_reward_popup_class) mirror_reward_popup_class =
                class_from_name(image, "MainUI", "MirrorDungeonRewardPopup_Season4");
        if (!rect_utility_class) rect_utility_class = class_from_name(image, "UnityEngine", "RectTransformUtility");
        for (size_t slot = 0; slot < 2; ++slot) {
            if (!localized_layout_classes[slot]) localized_layout_classes[slot] =
                    class_from_name(image, "UtilityUI", localized_layout_names[slot]);
            if (!localized_layout_item_classes[slot]) localized_layout_item_classes[slot] =
                    class_from_name(image, "UtilityUI", localized_layout_item_names[slot]);
        }
        if (!text_data_set_class) text_data_set_class = class_from_name(image, "", "TextDataSet");
        if (!text_data_manager_class) text_data_manager_class = class_from_name(image, "", "TextDataManager");
        if (!custom_localize_class) custom_localize_class = class_from_name(image, "ProjectMoon.CustomLocalization", "CustomLocalizeManager");
        if (!gift_popup_data_class) gift_popup_data_class = class_from_name(image, "MainUI", "EgoGiftPopupData");
        if (!localize_resource_class)
            localize_resource_class = class_from_name(image, "TextAssetPatch", "TextAssetPatchManager");
        if (!text_asset_class)
            text_asset_class = class_from_name(image, "UnityEngine", "TextAsset");
        if (ui_loader_class == nullptr)
            ui_loader_class = class_from_name(image, "", "UITextDataLoader");
        if (ui_parameter_loader_class == nullptr)
            ui_parameter_loader_class = class_from_name(image, "", "UITextDataLoaderWithParameters");
        if (!rich_text_matcher_class)
            rich_text_matcher_class = class_from_name(image, "UI.Utility", "TMProStringMatcher");
        if (!material_reference_class)
            material_reference_class = class_from_name(image, "TMPro", "MaterialReference");
        if (!material_writer_class)
            material_writer_class = class_from_name(image, "", "TextMeshProMaterialSetter");
        if (announcer_ui_class == nullptr)
            announcer_ui_class = class_from_name(image, "BattleUI.Announcer", "BattleAnnouncerUI");
        if (choice_scroll_class == nullptr)
            choice_scroll_class = class_from_name(image, "", "ChoiceScrollViewBox");
        if (!choice_gift_class)
            choice_gift_class = class_from_name(image, "", "ChoiceScrollViewBoxWithEgoGift");
        if (!notice_body_class)
            notice_body_class = class_from_name(image, "MainUI.NoticeUI", "NoticeUIContentText");
        if (!notice_extra_classes[0]) notice_extra_classes[0] = class_from_name(image, "", "NoticeUITitleButtonScrollViewItem");
        if (!notice_extra_classes[1]) notice_extra_classes[1] = class_from_name(image, "MainUI.NoticeUI", "NoticeUITitleButton");
        if (!notice_extra_classes[2]) notice_extra_classes[2] = class_from_name(image, "MainUI.NoticeUI", "NoticeUIContentHyperLink");
        if (!notice_extra_classes[3]) notice_extra_classes[3] = class_from_name(image, "MainUI", "MailWaitingItem");
        if (!notice_extra_classes[4]) notice_extra_classes[4] = class_from_name(image, "", "MailHistoryDetailView");
        if (!notice_extra_classes[5]) notice_extra_classes[5] = class_from_name(image, "MainUI.MailUI", "MailHistoryItem");
        if (!mirror_confirm_classes[0]) mirror_confirm_classes[0] = class_from_name(image, "MainUI", "TextOkUIPopup");
        if (!mirror_confirm_classes[1]) mirror_confirm_classes[1] = class_from_name(image, "MainUI", "MinimalTextOkUIPopup");
        if (!content_fitter_class)
            content_fitter_class = class_from_name(image, "UnityEngine.UI", "ContentSizeFitter");
        if (!tmp_wrapping_class)
            tmp_wrapping_class = class_from_name(image, "TMPro", "TextWrappingModes");
        if (!click_handler_class)
            click_handler_class = class_from_name(image, "UnityEngine.EventSystems", "IPointerClickHandler");
        if (choice_button_class == nullptr)
            choice_button_class = class_from_name(image, "", "ActionChoiceButton");
        if (g_choice_result_log_class == nullptr)
            g_choice_result_log_class = class_from_name(image, "", "ChoiceEventResultLog");
        if (ui_method == nullptr) {
            void *klass = class_from_name(image, "UnityEngine.UI", "Text");
            if (klass != nullptr) {
                ui_text_class = klass;
                ui_method = class_get_method_from_name(klass, "set_text", 1);
            }
        }
        if (tmp_font_class == nullptr) {
            tmp_font_class = class_from_name(image, "TMPro", "TMP_FontAsset");
        }
        if (unity_font_class == nullptr) {
            unity_font_class = class_from_name(image, "UnityEngine", "Font");
        }
        if (unity_object_class == nullptr) {
            unity_object_class = class_from_name(image, "UnityEngine", "Object");
        }
        if (component_class == nullptr) {
            component_class = class_from_name(image, "UnityEngine", "Component");
        }
        if (transform_class == nullptr) {
            transform_class = class_from_name(image, "UnityEngine", "Transform");
        }
        if (behaviour_class == nullptr) {
            behaviour_class = class_from_name(image, "UnityEngine", "Behaviour");
        }
        if (game_object_class == nullptr) {
            game_object_class = class_from_name(image, "UnityEngine", "GameObject");
        }
        if (rect_transform_class == nullptr) {
            rect_transform_class = class_from_name(image, "UnityEngine", "RectTransform");
        }
        if (material_class == nullptr) {
            material_class = class_from_name(image, "UnityEngine", "Material");
        }
        if (tmp_settings_class == nullptr) {
            tmp_settings_class = class_from_name(image, "TMPro", "TMP_Settings");
        }
        if (tmp_material_manager_class == nullptr) {
            tmp_material_manager_class = class_from_name(image, "TMPro", "TMP_MaterialManager");
        }
        if (!tmp_shader_utilities_class)
            tmp_shader_utilities_class = class_from_name(image, "TMPro", "ShaderUtilities");
        for (size_t ruby = 0; ruby < 3; ++ruby)
            if (!ruby_text_classes[ruby]) ruby_text_classes[ruby] = class_from_name(image, "TMPro", ruby_class_names[ruby]);
        if (rpg_format_class == nullptr) {
            rpg_format_class = class_from_name(image, "RPGSystem", "RpgLocFormat");
        }
        if (get_language_method == nullptr) {
            void *klass = class_from_name(image, "LocalSave", "LocalGameOptionData");
            if (klass != nullptr) {
                get_language_method = class_get_method_from_name(klass, "GetLanguage", 0);
                get_language_class = klass;
            }
        }
        if (get_global_language_method == nullptr) {
            void *klass = class_from_name(image, "", "GlobalGameManager");
            if (klass != nullptr) {
                get_global_language_method = class_get_method_from_name(klass, "get_Lang", 0);
                get_global_language_class = klass;
            }
        }
    }
    struct TableTarget { void *owner; void *declaring; const void *method; int abi; };
    std::vector<TableTarget> table_targets;
    std::vector<std::pair<const void *, void *>> table_fields;
    std::unordered_map<void *, void *> table_models;
    if (text_data_set_class && localize_model_base && class_get_fields && field_get_type && field_get_name &&
        field_get_flags && class_from_type && class_get_parent && class_get_methods &&
        method_get_name && method_get_class && method_get_flags && method_get_return_type &&
        method_get_param_count && method_get_param && method_is_generic && type_get_name && il2cpp_free) {
        std::unordered_set<void *> seen;
        void *fields = nullptr;
        while (const void *field = class_get_fields(text_data_set_class, &fields)) {
            if (field_get_flags(field) & 0x0010u) continue;
            void *owner = class_from_type(field_get_type(field));
            if (owner) table_fields.emplace_back(field, owner);
            if (!owner || !seen.insert(owner).second) continue;
            void *table = owner;
            for (int depth = 0; table && depth < 8; ++depth) {
                const char *name = class_get_name(table);
                if (name && strcmp(name, "JsonDataList`1") == 0) break;
                table = class_get_parent(table);
            }
            if (!table || !class_get_name(table) || strcmp(class_get_name(table), "JsonDataList`1") != 0) continue;
            void *model = nullptr;
            std::vector<const void *> methods;
            void *it = nullptr;
            while (const void *entry = class_get_methods(table, &it)) {
                methods.push_back(entry);
                void *pointer = nullptr; memcpy(&pointer, entry, sizeof(pointer));
                if (pointer) managed_method_addresses.push_back(reinterpret_cast<uintptr_t>(pointer));
                const char *name = method_get_name(entry);
                if (name && strcmp(name, "GetData") == 0) {
                    void *candidate = class_from_type(method_get_return_type(entry));
                    for (void *parent = candidate; parent; parent = class_get_parent(parent)) {
                        if (parent == localize_model_base) { model = candidate; break; }
                    }
                }
            }
            if (!model) continue;
            g_localized_models.insert(model);
            const void *valid = class_get_method_from_name(model, "IsValid", 0);
            uint32_t valid_flags = 0;
            if (valid && !method_is_generic(valid) && method_get_param_count(valid) == 0 &&
                    !(method_get_flags(valid, &valid_flags) & 0x0010u)) {
                char *result = type_get_name(method_get_return_type(valid));
                if (result && strcmp(result, "System.Boolean") == 0)
                    g_localized_validators.emplace(model, valid);
                if (result) il2cpp_free(result);
            }
            table_models.emplace(owner, model);
            for (const void *entry : methods) {
                uint32_t flags = 0;
                if (method_is_generic(entry) || method_get_class(entry) != table ||
                    (method_get_flags(entry, &flags) & 0x0010u)) continue;
                const char *name = method_get_name(entry);
                if (!name) continue;
                const uint32_t argc = method_get_param_count(entry);
                int abi = -1;
                if (argc == 1 && (strcmp(name, "GetData") == 0 || strcmp(name, "Find") == 0) &&
                    class_from_type(method_get_return_type(entry)) == model) {
                    char *arg = type_get_name(method_get_param(entry, 0));
                    if (arg && strcmp(name, "GetData") == 0) {
                        if (strcmp(arg, "System.Int32") == 0) abi = 1;
                        else if (strcmp(arg, "System.String") == 0) abi = 0;
                    } else if (arg && strcmp(name, "Find") == 0) {
                        const std::string a(arg), m(class_get_name(model));
                        if (a == "System.Predicate<" + m + ">" || a == "System.Predicate`1<" + m + ">") abi = 0;
                    }
                    if (arg) il2cpp_free(arg);
                } else if (argc == 0 && strcmp(name, "GetList") == 0) {
                    char *result = type_get_name(method_get_return_type(entry));
                    if (limbus_text_provenance::text_collection_type(result, class_get_name(model), false)) abi = 2;
                    if (result) il2cpp_free(result);
                }
                if (abi >= 0) table_targets.push_back({owner, table, entry, abi});
            }
        }
        for (const auto &field : table_fields) {
            for (const auto &target : table_targets) {
                if (target.abi == 2 && target.owner == field.second) {
                    const char *field_name = field_get_name(field.first);
                    const bool tutorial = field_name && strcmp(field_name, "_tutorialDesc") == 0 &&
                            table_models.at(target.owner) == ui_text_data_class;
                    // Multiple tables instantiate the same generic TextData_UI.
                    // Qualify each record by its owning TextDataSet field, never by id alone.
                    auto scope = tutorial ? LocalizedModelScope::Tutorial : LocalizedModelScope::Generic;
                    if (field_name && table_models.at(target.owner) == ui_text_data_class) {
                        if (!strcmp(field_name,"_uiList")) scope=LocalizedModelScope::UserInterface;
                        if (!strcmp(field_name,"_railwayDungeonBuffText")) scope=LocalizedModelScope::RailwayBuff;
                    }
                    g_localized_loads.push_back({field.first, target.owner, target.method, scope});
                    LocalizedModelLookup *lookup = scope == LocalizedModelScope::Tutorial ? &g_tutorial_model_lookup :
                            scope == LocalizedModelScope::UserInterface ? &g_ui_model_lookup :
                            scope == LocalizedModelScope::RailwayBuff ? &g_railway_model_lookup : nullptr;
                    if (lookup) {
                        // table_targets already checks the closed model return,
                        // instance ABI and exact System.String GetData argument.
                        for (const auto &getter : table_targets) {
                            if (getter.owner == target.owner && getter.abi == 0 &&
                                    !strcmp(method_get_name(getter.method), "GetData")) {
                                lookup->model = ui_text_data_class;
                                lookup->table = target.owner;
                                lookup->field = field.first;
                                lookup->get_data = getter.method;
                                lookup->get_list = target.method;
                                break;
                            }
                        }
                    }
                    break;
                }
            }
        }
    }
    std::sort(managed_method_addresses.begin(), managed_method_addresses.end());
    managed_method_addresses.erase(std::unique(managed_method_addresses.begin(), managed_method_addresses.end()),
                                   managed_method_addresses.end());
    std::sort(acquisition_targets.begin(), acquisition_targets.end(),
              [](const AcquisitionTarget &left, const AcquisitionTarget &right) {
                  return left.name < right.name;
              });
    LT_LOGI("Discovered TextData formatter classes=%zu", acquisition_targets.size());
    void *tmp_pointer = nullptr;
    void *ui_pointer = nullptr;
    if (tmp_method != nullptr) memcpy(&tmp_pointer, tmp_method, sizeof(tmp_pointer));
    if (ui_method != nullptr) memcpy(&ui_pointer, ui_method, sizeof(ui_pointer));
    LT_LOGI("IL2CPP diagnostic assemblies=%zu TMP_Text.set_text info=%p pointer=%p"
            " UI.Text.set_text info=%p pointer=%p indexEntries=%zu",
            assembly_count, tmp_method, tmp_pointer, ui_method, ui_pointer, g_index.size());
    if (class_get_methods != nullptr && method_get_name != nullptr &&
        method_get_param_count != nullptr && method_get_param != nullptr &&
        type_get_name != nullptr && il2cpp_free != nullptr) {
        struct TargetClass { const char *label; void *klass; };
        TargetClass targets[] = {
                {"TMP_Text", tmp_text_class},
                {"TMP_FontAsset", tmp_font_class},
                {"UnityEngine.Font", unity_font_class},
                {"StorySystem.Dialog", story_dialog_class},
        };
        const char *interesting[] = {
                "set_font", "get_font", "CreateFontAsset", "CreateDynamicFontFromOSFont",
                "SetText", "SetCharArray", ".ctor", "SetData"
        };
        for (const TargetClass &target : targets) {
            void *iterator = nullptr;
            const void *method = nullptr;
            while (target.klass != nullptr && (method = class_get_methods(target.klass, &iterator)) != nullptr) {
                const char *method_name = method_get_name(method);
                bool matched = false;
                for (const char *name : interesting) {
                    if (method_name != nullptr && strcmp(method_name, name) == 0) matched = true;
                }
                if (!matched) continue;
                uint32_t parameter_count = method_get_param_count(method);
                std::string signature;
                for (uint32_t parameter = 0; parameter < parameter_count; ++parameter) {
                    char *type_name = type_get_name(method_get_param(method, parameter));
                    if (parameter > 0) signature += ",";
                    signature += type_name == nullptr ? "?" : type_name;
                    if (type_name != nullptr) il2cpp_free(type_name);
                }
                void *pointer = nullptr;
                memcpy(&pointer, method, sizeof(pointer));
                LT_LOGI("IL2CPP method inventory class=%s method=%s params=(%s) info=%p pointer=%p",
                        target.label, method_name, signature.c_str(), method, pointer);
                if (target.klass == tmp_font_class && strcmp(method_name, "CreateFontAsset") == 0 &&
                    signature.find("System.String,") == 0 && parameter_count == 9) {
                    create_tmp_font_method = method;
                }
                if (target.klass == unity_font_class &&
                    strcmp(method_name, "CreateDynamicFontFromOSFont") == 0 &&
                    signature == "System.String,System.Int32") {
                    create_dynamic_font_method = method;
                }
                if (target.klass == tmp_text_class && strcmp(method_name, "SetText") == 0 &&
                    signature == "System.String") {
                    tmp_set_text_one_method = method;
                }
                if (target.klass == tmp_text_class && strcmp(method_name, "SetText") == 0 &&
                    signature == "System.String,System.Boolean") {
                    tmp_set_text_string_method = method;
                }
            }
        }
    }
    if (tmp_text_class != nullptr) {
        tmp_set_font_method = class_get_method_from_name(tmp_text_class, "set_font", 1);
        tmp_get_font_method = class_get_method_from_name(tmp_text_class, "get_font", 0);
    }
    auto find_method_by_signature = [&](void *klass, const char *expected_name,
                                        const char *expected_signature) -> const void * {
        if (klass == nullptr || class_get_methods == nullptr || method_get_name == nullptr ||
            method_get_param_count == nullptr || method_get_param == nullptr ||
            type_get_name == nullptr || il2cpp_free == nullptr) {
            return nullptr;
        }
        void *iterator = nullptr;
        const void *method = nullptr;
        while ((method = class_get_methods(klass, &iterator)) != nullptr) {
            const char *method_name = method_get_name(method);
            if (method_name == nullptr || strcmp(method_name, expected_name) != 0) continue;
            std::string signature;
            uint32_t parameter_count = method_get_param_count(method);
            for (uint32_t parameter = 0; parameter < parameter_count; ++parameter) {
                char *type_name = type_get_name(method_get_param(method, parameter));
                if (parameter > 0) signature += ",";
                signature += type_name == nullptr ? "?" : type_name;
                if (type_name != nullptr) il2cpp_free(type_name);
            }
            if (signature == expected_signature) return method;
        }
        return nullptr;
    };
    const void *tmp_get_font_material_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_fontMaterial", 0);
    const void *tmp_set_font_material_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_fontMaterial", 1);
    const void *tmp_font_get_material_method = tmp_font_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_font_class, "get_material", 0);
    const void *tmp_get_shared_material_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_fontSharedMaterial", 0);
    const void *tmp_set_shared_material_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_fontSharedMaterial", 1);
    const void *tmp_get_line_spacing_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_lineSpacing", 0);
    const void *tmp_set_line_spacing_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_lineSpacing", 1);
    const void *tmp_get_font_size_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_fontSize", 0);
    const void *tmp_set_font_size_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_fontSize", 1);
    const void *tmp_get_font_size_min_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_fontSizeMin", 0);
    const void *tmp_set_font_size_min_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_fontSizeMin", 1);
    const void *tmp_get_font_size_max_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_fontSizeMax", 0);
    const void *tmp_set_font_size_max_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_fontSizeMax", 1);
    const void *tmp_get_auto_sizing_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_enableAutoSizing", 0);
    const void *tmp_set_auto_sizing_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_enableAutoSizing", 1);
    const void *tmp_get_word_wrapping_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_enableWordWrapping", 0);
    const void *tmp_set_word_wrapping_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_enableWordWrapping", 1);
    const void *tmp_get_overflow_mode_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_overflowMode", 0);
    const void *tmp_set_overflow_mode_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "set_overflowMode", 1);
    const void *tmp_get_rect_transform_method = tmp_text_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_text_class, "get_rectTransform", 0);
    const void *ui_get_font_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_font", 0);
    const void *ui_set_font_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_font", 1);
    const void *ui_get_font_style_method = find_method_by_signature(ui_text_class, "get_fontStyle", "");
    const void *ui_set_font_style_method = find_method_by_signature(ui_text_class, "set_fontStyle", "UnityEngine.FontStyle");
    const void *ui_get_line_spacing_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_lineSpacing", 0);
    const void *ui_set_line_spacing_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_lineSpacing", 1);
    const void *ui_get_font_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_fontSize", 0);
    const void *ui_set_font_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_fontSize", 1);
    const void *ui_get_resize_min_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_resizeTextMinSize", 0);
    const void *ui_set_resize_min_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_resizeTextMinSize", 1);
    const void *ui_get_resize_max_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_resizeTextMaxSize", 0);
    const void *ui_set_resize_max_size_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_resizeTextMaxSize", 1);
    const void *ui_get_resize_best_fit_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_resizeTextForBestFit", 0);
    const void *ui_set_resize_best_fit_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_resizeTextForBestFit", 1);
    const void *ui_get_horizontal_overflow_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_horizontalOverflow", 0);
    const void *ui_set_horizontal_overflow_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_horizontalOverflow", 1);
    const void *ui_get_vertical_overflow_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_verticalOverflow", 0);
    const void *ui_set_vertical_overflow_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "set_verticalOverflow", 1);
    const void *ui_get_rect_transform_method = ui_text_class == nullptr ? nullptr :
            class_get_method_from_name(ui_text_class, "get_rectTransform", 0);
    const void *rect_transform_get_rect_method = rect_transform_class == nullptr ? nullptr :
            class_get_method_from_name(rect_transform_class, "get_rect", 0);
    const void *object_get_name_method = unity_object_class == nullptr ? nullptr :
            class_get_method_from_name(unity_object_class, "get_name", 0);
    const void *component_get_transform_method = component_class == nullptr ? nullptr :
            class_get_method_from_name(component_class, "get_transform", 0);
    const void *transform_get_parent_method = transform_class == nullptr ? nullptr :
            class_get_method_from_name(transform_class, "get_parent", 0);
    const void *material_get_float_method = find_method_by_signature(
            material_class, "GetFloat", "System.String");
    const void *material_get_texture_method = find_method_by_signature(
            material_class, "GetTexture", "System.String");
    const void *material_compute_crc_method = find_method_by_signature(material_class, "ComputeCRC", "");
    auto diagnostic_method = [&](void *klass, const char *name, const char *parameters,
                                 const char *return_type, bool inherited, bool is_static = false) -> const void * {
        if (!method_get_flags || !method_is_generic || !method_get_return_type || !type_get_name || !il2cpp_free)
            return nullptr;
        for (unsigned depth = 0; klass && depth < 8; ++depth) {
            const void *candidate = find_method_by_signature(klass, name, parameters);
            if (candidate) {
                uint32_t implementation = 0;
                char *actual = type_get_name(method_get_return_type(candidate));
                bool valid = actual && strcmp(actual, return_type) == 0 && !method_is_generic(candidate) &&
                        ((method_get_flags(candidate, &implementation) & 0x0010u) != 0) == is_static;
                if (actual) il2cpp_free(actual);
                return valid ? candidate : nullptr;
            }
            if (!inherited || !class_get_parent) break;
            klass = class_get_parent(klass);
        }
        return nullptr;
    };
    const void *material_keyword_method = diagnostic_method(material_class, "IsKeywordEnabled",
            "System.String", "System.Boolean", false);
    const void *font_face_method = diagnostic_method(tmp_font_class, "get_faceInfo", "",
            "UnityEngine.TextCore.FaceInfo", true);
    void *face_info_class = font_face_method && class_from_type ?
            class_from_type(method_get_return_type(font_face_method)) : nullptr;
    const void *face_point_method = diagnostic_method(face_info_class, "get_pointSize", "", "System.Single", false);
    const void *face_scale_method = diagnostic_method(face_info_class, "get_scale", "", "System.Single", false);
    const void *face_height_method = diagnostic_method(face_info_class, "get_lineHeight", "", "System.Single", false);
    const void *face_ascent_method = diagnostic_method(face_info_class, "get_ascentLine", "", "System.Single", false);
    const void *face_descent_method = diagnostic_method(face_info_class, "get_descentLine", "", "System.Single", false);
    const void *line_spacing_getters[] = {
        diagnostic_method(tmp_text_class, "get_lineSpacing", "", "System.Single", false),
        diagnostic_method(tmp_text_class, "get_lineSpacingAdjustment", "", "System.Single", false)
    };
    const void *line_spacing_setters[] = {
        diagnostic_method(tmp_text_class, "set_lineSpacing", "System.Single", "System.Void", false),
        diagnostic_method(tmp_text_class, "set_lineSpacingAdjustment", "System.Single", "System.Void", false)
    };
    const void *font_padding_method = diagnostic_method(tmp_font_class, "get_atlasPadding", "", "System.Int32", true);
    const void *get_fallback_fonts_method = tmp_settings_class == nullptr ? nullptr :
            class_get_method_from_name(tmp_settings_class, "get_fallbackFontAssets", 0);
    const void *get_fallback_material_method = find_method_by_signature(
            tmp_material_manager_class, "GetFallbackMaterial", "UnityEngine.Material,UnityEngine.Material");
    const void *retain_fallback_material_method = find_method_by_signature(
            tmp_material_manager_class, "AddFallbackMaterialReference", "UnityEngine.Material");
    const void *release_fallback_material_method = find_method_by_signature(
            tmp_material_manager_class, "ReleaseFallbackMaterial", "UnityEngine.Material");
    const void *font_path_constructor = find_method_by_signature(unity_font_class, ".ctor", "System.String");
    const void *font_dynamic = find_method_by_signature(unity_font_class, "get_dynamic", "");
    const void *font_has_character = find_method_by_signature(unity_font_class, "HasCharacter", "System.Int32");
    const void *destroy_object = find_method_by_signature(unity_object_class, "Destroy", "UnityEngine.Object");
    const void *current_thread_is_main = find_method_by_signature(unity_object_class, "CurrentThreadIsMainThread", "");
    // Thread-safe Unity API. Validate its static ABI and exact declaring class;
    // older players without it keep the previously used init-thread fallback.
    if (current_thread_is_main) {
        uint32_t implementation = 0;
        char *return_name = method_get_return_type && type_get_name ?
                type_get_name(method_get_return_type(current_thread_is_main)) : nullptr;
        const bool valid = method_get_flags && method_get_class && method_is_generic &&
                method_get_class(current_thread_is_main) == unity_object_class &&
                !method_is_generic(current_thread_is_main) &&
                (method_get_flags(current_thread_is_main, &implementation) & 0x0010u) != 0 &&
                return_name && strcmp(return_name, "System.Boolean") == 0;
        if (return_name && il2cpp_free) il2cpp_free(return_name);
        if (!valid) current_thread_is_main = nullptr;
    }
    LT_LOGI("TMP fallback getter class=%p method=%p", tmp_settings_class, get_fallback_fonts_method);
    LT_LOGI("TMP style methods material=%p fontAssetMaterial=%p fontMaterial=%p/%p shared=%p/%p spacing=%p/%p"
            " fontSize=%p/%p min=%p/%p max=%p/%p auto=%p/%p wrap=%p/%p overflow=%p/%p"
            " rect=%p/%p materialRead=%p/%p/%p",
            material_class, tmp_font_get_material_method,
            tmp_get_font_material_method, tmp_set_font_material_method,
            tmp_get_shared_material_method,
            tmp_set_shared_material_method, tmp_get_line_spacing_method,
            tmp_set_line_spacing_method, tmp_get_font_size_method, tmp_set_font_size_method,
            tmp_get_font_size_min_method, tmp_set_font_size_min_method,
            tmp_get_font_size_max_method, tmp_set_font_size_max_method,
            tmp_get_auto_sizing_method, tmp_set_auto_sizing_method,
            tmp_get_word_wrapping_method, tmp_set_word_wrapping_method,
            tmp_get_overflow_mode_method, tmp_set_overflow_mode_method,
            tmp_get_rect_transform_method, rect_transform_get_rect_method,
            material_get_float_method, material_get_texture_method, material_compute_crc_method);
    LT_LOGI("UI.Text style methods font=%p/%p spacing=%p/%p fontSize=%p/%p min=%p/%p"
            " max=%p/%p bestFit=%p/%p horizontal=%p/%p vertical=%p/%p rect=%p/%p",
            ui_get_font_method, ui_set_font_method,
            ui_get_line_spacing_method, ui_set_line_spacing_method,
            ui_get_font_size_method, ui_set_font_size_method,
            ui_get_resize_min_size_method, ui_set_resize_min_size_method,
            ui_get_resize_max_size_method, ui_set_resize_max_size_method,
            ui_get_resize_best_fit_method, ui_set_resize_best_fit_method,
            ui_get_horizontal_overflow_method, ui_set_horizontal_overflow_method,
            ui_get_vertical_overflow_method, ui_set_vertical_overflow_method,
            ui_get_rect_transform_method, rect_transform_get_rect_method);
    LT_LOGI("Unity hierarchy methods name=%p transform=%p parent=%p",
            object_get_name_method, component_get_transform_method,
            transform_get_parent_method);
    if (tmp_font_class != nullptr && create_tmp_font_method == nullptr) {
        create_tmp_font_method = class_get_method_from_name(tmp_font_class, "CreateFontAsset", 9);
    }
    if (unity_font_class != nullptr && create_dynamic_font_method == nullptr) {
        create_dynamic_font_method =
                class_get_method_from_name(unity_font_class, "CreateDynamicFontFromOSFont", 2);
    }
    void *tmp_set_font_pointer = nullptr;
    void *tmp_get_font_pointer = nullptr;
    void *create_tmp_font_pointer = nullptr;
    void *create_dynamic_font_pointer = nullptr;
    void *get_language_pointer = nullptr;
    void *get_global_language_pointer = nullptr;
    if (tmp_set_font_method != nullptr) memcpy(&tmp_set_font_pointer, tmp_set_font_method, sizeof(void *));
    if (tmp_get_font_method != nullptr) memcpy(&tmp_get_font_pointer, tmp_get_font_method, sizeof(void *));
    if (create_tmp_font_method != nullptr) memcpy(&create_tmp_font_pointer, create_tmp_font_method, sizeof(void *));
    if (create_dynamic_font_method != nullptr) memcpy(&create_dynamic_font_pointer, create_dynamic_font_method, sizeof(void *));
    if (get_language_method != nullptr) memcpy(&get_language_pointer, get_language_method, sizeof(void *));
    if (get_global_language_method != nullptr) {
        memcpy(&get_global_language_pointer, get_global_language_method, sizeof(void *));
    }
    bool hook_ready = gc.ready() &&
            tmp_pointer != nullptr && tmp_set_font_pointer != nullptr &&
            tmp_get_font_pointer != nullptr &&
            create_tmp_font_pointer != nullptr && create_dynamic_font_pointer != nullptr &&
            get_global_language_pointer != nullptr &&
            string_length != nullptr && string_chars != nullptr && string_new_utf16 != nullptr &&
            runtime_invoke != nullptr && object_get_class != nullptr && object_unbox != nullptr;
    if (hook_ready && !g_hook_installed) {
        g_gc = gc;
        g_string_length = string_length;
        g_string_chars = string_chars;
        g_string_new_utf16 = string_new_utf16;
        g_runtime_invoke = runtime_invoke;
        g_object_get_class = object_get_class;
        g_object_unbox = object_unbox;
        g_object_new = object_new;
        g_unity_font_class = unity_font_class;
        g_font_path_constructor_info = font_path_constructor;
        g_font_dynamic_info = font_dynamic;
        g_font_has_character_info = font_has_character;
        g_destroy_object_info = destroy_object;
        g_current_thread_is_main_info = current_thread_is_main;
        append_native_metadata("font-state.log", current_thread_is_main ?
                "main_thread_check=unity-api" : "main_thread_check=init-thread-fallback");
        g_class_get_method = class_get_method_from_name;
        g_class_get_methods = class_get_methods;
        g_method_get_name = method_get_name;
        g_method_get_param_count = method_get_param_count;
        g_method_get_param = method_get_param;
        g_class_get_parent = class_get_parent;
        g_class_get_fields = class_get_fields;
        g_field_get_name = field_get_name;
        g_field_get_type = field_get_type;
        g_field_get_value = field_get_value;
        g_field_set_value = field_set_value;
        g_type_get_name = type_get_name;
        g_il2cpp_free = il2cpp_free;
        g_create_dynamic_font = reinterpret_cast<create_dynamic_font_fn>(create_dynamic_font_pointer);
        g_create_tmp_font = reinterpret_cast<create_tmp_font_fn>(create_tmp_font_pointer);
        g_tmp_set_font = reinterpret_cast<tmp_set_font_fn>(tmp_set_font_pointer);
        g_tmp_get_font = reinterpret_cast<tmp_get_font_fn>(tmp_get_font_pointer);
        g_create_dynamic_font_info = create_dynamic_font_method;
        g_create_tmp_font_info = create_tmp_font_method;
        g_tmp_set_font_info = tmp_set_font_method;
        g_tmp_get_font_info = tmp_get_font_method;
        g_get_fallback_fonts_info = get_fallback_fonts_method;
        g_tmp_font_get_material_info = tmp_font_get_material_method;
        g_tmp_get_font_material_info = tmp_get_font_material_method;
        g_get_fallback_material_info = get_fallback_material_method;
        g_retain_fallback_material_info = retain_fallback_material_method;
        g_release_fallback_material_info = release_fallback_material_method;
        g_tmp_get_shared_material_info = tmp_get_shared_material_method;
        g_tmp_set_shared_material_info = tmp_set_shared_material_method;
        g_tmp_get_line_spacing_info = tmp_get_line_spacing_method;
        g_tmp_set_line_spacing_info = tmp_set_line_spacing_method;
        g_tmp_get_font_size_info = tmp_get_font_size_method;
        if (tmp_wrapping_class && class_is_enum && class_is_enum(tmp_wrapping_class) &&
            class_get_field_from_name && field_get_type && field_get_flags && field_static_get_value &&
            class_from_type && type_get_name && il2cpp_free) {
            const void *value_field = class_get_field_from_name(tmp_wrapping_class, "value__");
            char *value_name = value_field ? type_get_name(field_get_type(value_field)) : nullptr;
            bool valid = value_name && strcmp(value_name, "System.Int32") == 0;
            if (value_name) il2cpp_free(value_name);
            const char *names[] = {"NoWrap", "Normal", "PreserveWhitespace", "PreserveWhitespaceNoWrap"};
            for (int32_t i = 0; valid && i < 4; ++i) {
                const void *field = class_get_field_from_name(tmp_wrapping_class, names[i]);
                int32_t actual = -1;
                valid = field && (field_get_flags(field) & 0x0050u) == 0x0050u &&
                        class_from_type(field_get_type(field)) == tmp_wrapping_class;
                if (valid) { field_static_get_value(field, &actual); valid = actual == i; }
            }
            if (valid) {
                g_tmp_get_wrapping_mode_info = diagnostic_method(tmp_text_class, "get_textWrappingMode", "", "TMPro.TextWrappingModes", false);
                g_tmp_set_wrapping_mode_info = diagnostic_method(tmp_text_class, "set_textWrappingMode", "TMPro.TextWrappingModes", "System.Void", false);
            }
        }
        g_tmp_set_font_size_info = tmp_set_font_size_method;
        g_tmp_get_font_size_min_info = tmp_get_font_size_min_method;
        g_tmp_set_font_size_min_info = tmp_set_font_size_min_method;
        g_tmp_get_font_size_max_info = tmp_get_font_size_max_method;
        g_tmp_set_font_size_max_info = tmp_set_font_size_max_method;
        g_tmp_get_auto_sizing_info = tmp_get_auto_sizing_method;
        g_tmp_set_auto_sizing_info = tmp_set_auto_sizing_method;
        g_tmp_get_word_wrapping_info = tmp_get_word_wrapping_method;
        g_tmp_set_word_wrapping_info = tmp_set_word_wrapping_method;
        g_tmp_get_overflow_mode_info = tmp_get_overflow_mode_method;
        g_tmp_set_overflow_mode_info = tmp_set_overflow_mode_method;
        g_tmp_get_rect_transform_info = tmp_get_rect_transform_method;
        g_ui_get_font_info = ui_get_font_method;
        g_ui_set_font_info = ui_set_font_method;
        g_ui_get_font_style_info = ui_get_font_style_method;
        g_ui_set_font_style_info = ui_set_font_style_method;
        g_ui_get_line_spacing_info = ui_get_line_spacing_method;
        g_ui_set_line_spacing_info = ui_set_line_spacing_method;
        g_ui_get_font_size_info = ui_get_font_size_method;
        g_ui_set_font_size_info = ui_set_font_size_method;
        g_ui_get_resize_min_size_info = ui_get_resize_min_size_method;
        g_ui_set_resize_min_size_info = ui_set_resize_min_size_method;
        g_ui_get_resize_max_size_info = ui_get_resize_max_size_method;
        g_ui_set_resize_max_size_info = ui_set_resize_max_size_method;
        g_ui_get_resize_best_fit_info = ui_get_resize_best_fit_method;
        g_ui_set_resize_best_fit_info = ui_set_resize_best_fit_method;
        g_ui_get_horizontal_overflow_info = ui_get_horizontal_overflow_method;
        g_ui_set_horizontal_overflow_info = ui_set_horizontal_overflow_method;
        g_ui_get_vertical_overflow_info = ui_get_vertical_overflow_method;
        g_ui_set_vertical_overflow_info = ui_set_vertical_overflow_method;
        g_ui_get_rect_transform_info = ui_get_rect_transform_method;
        g_rect_transform_get_rect_info = rect_transform_get_rect_method;
        g_object_get_name_info = object_get_name_method;
        g_object_get_instance_id_info = find_method_by_signature(unity_object_class, "GetInstanceID", "");
        g_object_is_alive_info = find_method_by_signature(unity_object_class, "op_Implicit", "UnityEngine.Object");
        g_original_tmp_states.set_alive(unity_object_alive);
        g_counter_layout_states.set_alive(unity_object_alive);
        g_original_ui_states.set_alive(unity_object_alive);
        g_component_get_transform_info = component_get_transform_method;
        g_transform_get_parent_info = transform_get_parent_method;
        g_transform_get_child_info = find_method_by_signature(transform_class, "GetChild", "System.Int32");
        g_transform_get_child_count_info = find_method_by_signature(transform_class, "get_childCount", "");
        g_component_get_component_info = find_method_by_signature(component_class, "GetComponent", "System.Type");
        g_behaviour_get_active_info = find_method_by_signature(behaviour_class, "get_enabled", "");
        g_component_get_game_object_info = find_method_by_signature(component_class, "get_gameObject", "");
        g_game_object_get_active_info = find_method_by_signature(game_object_class, "get_activeSelf", "");
        auto class_get_type = resolver.resolve<const void *(*)(void *)>("il2cpp_class_get_type");
        auto type_get_object = resolver.resolve<void *(*)(const void *)>("il2cpp_type_get_object");
        if (class_get_type && type_get_object && tmp_text_class) g_tmp_runtime_type = type_get_object(class_get_type(tmp_text_class));
        if (class_get_type && type_get_object && class_get_field_from_name && field_get_type &&
                field_get_flags && class_from_type && class_get_parent && tmp_text_class) {
            auto tmp_field = [&](void *owner, const char *name) -> const void * {
                const auto field = class_get_field_from_name(owner, name);
                if (!field || (field_get_flags(field) & 0x0010u)) return nullptr;
                for (void *klass = class_from_type(field_get_type(field)); klass; klass = class_get_parent(klass))
                    if (klass == tmp_text_class) return field;
                return nullptr;
            };
            for (int i = 0; i < 2; ++i) {
                void *owner = mirror_confirm_classes[i];
                if (!owner) continue;
                const auto caption = tmp_field(owner, i == 0 ? "tmp_okText" : "tmp_ok");
                const auto description = tmp_field(owner, "tmp_description");
                if (caption && description) {
                    auto &binding = g_mirror_confirm_text[i];
                    binding.owner = owner;
                    binding.runtime_type = type_get_object(class_get_type(owner));
                    binding.caption = caption;
                    binding.description = description;
                }
            }
        }
        if (class_get_type && type_get_object && content_fitter_class)
            g_content_fitter_runtime_type = type_get_object(class_get_type(content_fitter_class));
        if (class_get_type && type_get_object && click_handler_class) {
            g_layout_get_component_info = diagnostic_method(component_class, "GetComponent", "System.Type", "UnityEngine.Component", false);
            if (g_layout_get_component_info)
                g_click_handler_runtime_type = type_get_object(class_get_type(click_handler_class));
        }
        append_native_metadata("font-state.log", g_click_handler_runtime_type && g_layout_get_component_info ?
                "interactive_label_apis=1" : "interactive_label_apis=0");
        for (const char *fit_type : {"UnityEngine.UI.ContentSizeFitter.FitMode", "UnityEngine.UI.ContentSizeFitter/FitMode"}) {
            if (!g_content_fitter_vertical_info)
                g_content_fitter_vertical_info = diagnostic_method(content_fitter_class, "get_verticalFit", "", fit_type, false);
            if (!g_content_fitter_horizontal_info)
                g_content_fitter_horizontal_info = diagnostic_method(content_fitter_class, "get_horizontalFit", "", fit_type, false);
        }
        g_fixed_label_preferred_info = diagnostic_method(tmp_text_class, "GetPreferredValues", "System.String", "UnityEngine.Vector2", false);
        g_fixed_label_margin_info = diagnostic_method(tmp_text_class, "get_margin", "", "UnityEngine.Vector4", false);
        g_fixed_label_size_info = diagnostic_method(tmp_text_class, "set_fontSize", "System.Single", "System.Void", false);
        append_native_metadata("font-state.log", g_fixed_label_preferred_info && g_fixed_label_margin_info &&
                g_fixed_label_size_info && g_content_fitter_horizontal_info && g_content_fitter_vertical_info ?
                "fixed_label_fit_apis=1" : "fixed_label_fit_apis=0");
        append_native_metadata("font-state.log", g_transform_get_child_info && g_transform_get_child_count_info &&
                g_component_get_component_info && g_behaviour_get_active_info && g_tmp_runtime_type &&
                g_component_get_game_object_info && g_game_object_get_active_info ?
                "fragment_group_apis=1" : "fragment_group_apis=0");
        g_material_get_float_info = material_get_float_method;
        g_material_get_texture_info = material_get_texture_method;
        g_material_compute_crc_info = material_compute_crc_method;
        g_material_keyword_info = material_keyword_method;
        g_font_face_info = font_face_method;
        g_face_point_size_info = face_point_method;
        g_face_scale_info = face_scale_method;
        g_face_line_height_info = face_height_method;
        g_face_ascent_info = face_ascent_method;
        g_face_descent_info = face_descent_method;
        g_font_atlas_padding_info = font_padding_method;
        auto has_inline_hook_space = [&](void *klass, void *pointer) {
            if (klass == nullptr || pointer == nullptr) return false;
            uintptr_t address = reinterpret_cast<uintptr_t>(pointer);
            auto position = std::lower_bound(managed_method_addresses.begin(), managed_method_addresses.end(), address);
            return position != managed_method_addresses.end() && *position == address &&
                    position + 1 != managed_method_addresses.end() &&
                    *(position + 1) - address >= ((address & 7u) ? 20u : 16u);
        };
        // The core setters need the same bounds check as optional formatters.
        // IL2CPP may shorten a setter to a thunk in a later build; writing a
        // 16/20-byte branch must never overwrite the next managed entry.
        if (has_inline_hook_space(tmp_text_class, tmp_pointer)) {
            hook_limbus_owned_function(tmp_pointer, reinterpret_cast<void *>(replacement_tmp_set_text),
                           reinterpret_cast<void **>(&g_original_tmp_set_text));
        } else {
            // ParseInputText still needs the original callable setter when its
            // entry is too short to hook. Do not confuse it with a trampoline.
            g_original_tmp_set_text = reinterpret_cast<tmp_set_text_fn>(tmp_pointer);
            LT_LOGW("Skip unsafe adjacent TMP text setter; retain parser fallback");
        }
        const bool core_setter_hooked = g_original_tmp_set_text != nullptr &&
                reinterpret_cast<void *>(g_original_tmp_set_text) != tmp_pointer;
        std::unordered_map<void *, std::pair<int, size_t>> table_addresses;
        size_t table_counts[3] = {};
        for (const auto &target : table_targets) {
            void *pointer = nullptr; memcpy(&pointer, target.method, sizeof(pointer));
            if (!has_inline_hook_space(target.declaring, pointer)) continue;
            auto found = table_addresses.find(pointer);
            if (found != table_addresses.end()) {
                if (found->second.first == target.abi)
                    g_localized_tables[target.abi][found->second.second].owners.insert(target.owner);
                continue;
            }
            const size_t slot = table_counts[target.abi];
            if (slot >= kLocalizedTableSlots) continue;
            auto &hook = g_localized_tables[target.abi][slot];
            void *replacement = target.abi == 0 ? kTableRefHooks[slot] :
                    target.abi == 1 ? kTableIntHooks[slot] : kTableListHooks[slot];
            hook.owners.insert(target.owner);
            hook_limbus_owned_function(pointer, replacement, &hook.original);
            if (!hook.original) { hook.owners.clear(); continue; }
            table_addresses.emplace(pointer, std::make_pair(target.abi, slot));
            ++table_counts[target.abi];
        }
        char table_status[144];
        snprintf(table_status, sizeof(table_status), "localized_tables candidates=%zu models=%zu ref=%zu int=%zu list=%zu load=%zu",
                table_targets.size(), g_localized_models.size(), table_counts[0], table_counts[1], table_counts[2], g_localized_loads.size());
        append_native_metadata("font-state.log", table_status);
        if (method_get_class && method_is_generic && method_get_flags && method_get_return_type) {
            auto verified_entry = [&](void *klass, const char *name, const char *parameters,
                                      const char *returns, bool is_static) -> const void * {
                const void *entry = find_method_by_signature(klass, name, parameters);
                uint32_t implementation = 0;
                if (!klass || !entry || method_get_class(entry) != klass || method_is_generic(entry) ||
                    ((method_get_flags(entry, &implementation) & 0x0010u) != 0) != is_static) return nullptr;
                char *result = type_get_name(method_get_return_type(entry));
                const bool valid = result && strcmp(result, returns) == 0;
                if (result) il2cpp_free(result);
                return valid ? entry : nullptr;
            };
            auto hook_verified = [&](void *klass, const char *name, const char *params, const char *returns,
                                     void *replacement, void **original) {
                const void *entry = verified_entry(klass, name, params, returns, false);
                void *pointer = nullptr;
                if (entry) memcpy(&pointer, entry, sizeof(pointer));
                if (has_inline_hook_space(klass, pointer)) hook_limbus_owned_function(pointer, replacement, original);
            };
            auto inline_field = [&](const char *name, const char *expected) -> const void * {
                if (!class_get_field_from_name || !field_get_type || !field_get_flags) return nullptr;
                const void *field = class_get_field_from_name(tmp_text_class, name);
                if (!field || (field_get_flags(field) & 0x0010u)) return nullptr;
                char *type = type_get_name(field_get_type(field));
                const bool valid = type && strcmp(type, expected) == 0;
                if (type) il2cpp_free(type);
                return valid ? field : nullptr;
            };
            g_material_set_float_info = verified_entry(material_class, "SetFloat", "System.String,System.Single", "System.Void", false);
            g_shader_ratios_info = verified_entry(tmp_shader_utilities_class, "UpdateShaderRatios", "UnityEngine.Material", "System.Void", true);
            void *ratio_pointer = nullptr;
            if (g_shader_ratios_info) memcpy(&ratio_pointer, g_shader_ratios_info, sizeof(ratio_pointer));
            if (g_material_set_float_info && g_font_face_info && g_face_point_size_info &&
                has_inline_hook_space(tmp_shader_utilities_class, ratio_pointer)) {
                g_material_scales.set_alive(unity_object_alive);
                hook_limbus_owned_function(ratio_pointer, reinterpret_cast<void *>(replacement_shader_ratios),
                        reinterpret_cast<void **>(&g_original_shader_ratios));
            }
            append_native_metadata("font-hooks.log", g_original_shader_ratios ? "font_material_scale=1" : "font_material_scale=0");
            g_tmp_current_font_field = inline_field("m_currentFontAsset", "TMPro.TMP_FontAsset");
            g_tmp_current_material_field = inline_field("m_currentMaterial", "UnityEngine.Material");
            auto validate_tag = verified_entry(tmp_text_class, "ValidateHtmlTag",
                    "TMPro.TMP_Text.TextProcessingElement[],System.Int32,System.Int32&", "System.Boolean", false);
            if (!validate_tag) validate_tag = verified_entry(tmp_text_class, "ValidateHtmlTag",
                    "TMPro.TMP_Text/TextProcessingElement[],System.Int32,System.Int32&", "System.Boolean", false);
            auto add_material = verified_entry(material_reference_class, "AddMaterialReference",
                    "UnityEngine.Material,TMPro.TMP_FontAsset,TMPro.MaterialReference[]&,System.Collections.Generic.Dictionary<System.Int32,System.Int32>",
                    "System.Int32", true);
            if (!add_material) add_material = verified_entry(material_reference_class, "AddMaterialReference",
                    "UnityEngine.Material,TMPro.TMP_FontAsset,TMPro.MaterialReference[]&,System.Collections.Generic.Dictionary`2<System.Int32,System.Int32>",
                    "System.Int32", true);
            void *validate_pointer = nullptr, *add_pointer = nullptr;
            if (validate_tag) memcpy(&validate_pointer, validate_tag, sizeof(validate_pointer));
            if (add_material) memcpy(&add_pointer, add_material, sizeof(add_pointer));
            if (g_tmp_current_font_field && g_tmp_current_material_field &&
                has_inline_hook_space(tmp_text_class, validate_pointer) &&
                has_inline_hook_space(material_reference_class, add_pointer)) {
                hook_limbus_owned_function(add_pointer, reinterpret_cast<void *>(replacement_tmp_add_material),
                        reinterpret_cast<void **>(&g_original_tmp_add_material));
                if (g_original_tmp_add_material)
                    hook_limbus_owned_function(validate_pointer, reinterpret_cast<void *>(replacement_tmp_validate_tag),
                            reinterpret_cast<void **>(&g_original_tmp_validate_tag));
                g_inline_materials.set_alive(unity_object_alive);
            }
            append_native_metadata("font-hooks.log", g_original_tmp_validate_tag && g_original_tmp_add_material ?
                    "inline_font_materials=1" : "inline_font_materials=0");
            tmp_set_font_fn font_trampoline = nullptr;
            hook_verified(tmp_text_class, "set_font", "TMPro.TMP_FontAsset", "System.Void",
                    reinterpret_cast<void *>(replacement_tmp_set_font), reinterpret_cast<void **>(&font_trampoline));
            if (font_trampoline) g_tmp_set_font = font_trampoline;
            hook_verified(gift_popup_data_class, "GetEgoGiftTextData", "", "TextData_EgoGift",
                    reinterpret_cast<void *>(replacement_gift_text_data), reinterpret_cast<void **>(&g_original_gift_text_data));
            // LOCALIZE_LANGUAGE is verified as an Int32 enum, not assumed from its name.
            for (size_t slot = 0; slot < 2; ++slot) {
                const char *name = slot ? "LoadRemote" : "LoadLocal";
                const auto entry = verified_entry(text_data_set_class, name, "LOCALIZE_LANGUAGE", "System.Void", false);
                void *language = entry && class_from_type ? class_from_type(method_get_param(entry, 0)) : nullptr;
                const void *value = language && class_is_enum && class_is_enum(language) && class_get_field_from_name ?
                        class_get_field_from_name(language, "value__") : nullptr;
                char *type = value && field_get_type ? type_get_name(field_get_type(value)) : nullptr;
                const bool valid = type && strcmp(type, "System.Int32") == 0;
                if (type) il2cpp_free(type);
                if (valid && field_get_flags && field_get_type && field_static_get_value) {
                    std::unordered_map<int32_t, const char *> codes;
                    for (const auto &item : {std::make_pair("JP", "jp"), std::make_pair("EN", "en"), std::make_pair("KR", "kr")}) {
                        const void *field = class_get_field_from_name(language, item.first);
                        if (!field || (field_get_flags(field) & 0x0050) != 0x0050 ||
                            class_from_type(field_get_type(field)) != language) continue;
                        int32_t code = INT32_MIN;
                        field_static_get_value(field, &code);
                        codes.emplace(code, item.second);
                    }
                    if (codes.size() == 3) g_language_codes = std::move(codes);
                }
                if (valid) hook_verified(text_data_set_class, name, "LOCALIZE_LANGUAGE", "System.Void",
                        slot ? reinterpret_cast<void *>(replacement_localization_load<1>) :
                               reinterpret_cast<void *>(replacement_localization_load<0>),
                        reinterpret_cast<void **>(&g_original_localization_load[slot]));
            }
            char boundaries[128];
            snprintf(boundaries, sizeof(boundaries), "font_reassign=%d localization_load=%d/%d gift_model=%d",
                    font_trampoline != nullptr, g_original_localization_load[0] != nullptr,
                    g_original_localization_load[1] != nullptr, g_original_gift_text_data != nullptr);
            append_native_metadata("font-state.log", boundaries);
            std::unordered_map<void *, std::pair<std::string, void *>> rich_installed;
            auto hook_rich = [&](const char *name, const char *parameters, void *replacement, void **original) {
                const void *entry = verified_entry(rich_text_matcher_class, name, parameters, "System.String", true);
                if (!entry) return;
                void *pointer = nullptr;
                memcpy(&pointer, entry, sizeof(pointer));
                if (!has_inline_hook_space(rich_text_matcher_class, pointer)) return;
                const auto prior = rich_installed.find(pointer);
                if (prior != rich_installed.end()) {
                    if (prior->second.first == parameters) *original = prior->second.second;
                    return;
                }
                hook_limbus_owned_function(pointer, replacement, original);
                if (*original) rich_installed.emplace(pointer, std::make_pair(std::string(parameters), *original));
            };
            hook_rich("GetAppliedAllRichText", "System.String,System.Boolean",
                    reinterpret_cast<void *>(replacement_rich_text_all), reinterpret_cast<void **>(&g_original_rich_text_all));
            hook_rich("GetHighlightedEgoGiftString", "System.String",
                    reinterpret_cast<void *>(replacement_rich_text_one<0>), reinterpret_cast<void **>(&g_original_rich_text_one[0]));
            hook_rich("GetApplySpriteAndLinkAndColorString", "System.String",
                    reinterpret_cast<void *>(replacement_rich_text_one<1>), reinterpret_cast<void **>(&g_original_rich_text_one[1]));
            hook_rich("GetColorMappedLinkedString", "System.String,System.String",
                    reinterpret_cast<void *>(replacement_rich_text_color), reinterpret_cast<void **>(&g_original_rich_text_color));
            hook_rich("GetTagMatchedAbChoiceLogString", "System.String,ArgumentForChoice[]",
                    reinterpret_cast<void *>(replacement_rich_text_event), reinterpret_cast<void **>(&g_original_rich_text_event));
            hook_rich("GetBuffMatchedString", "System.String",
                    reinterpret_cast<void *>(replacement_rich_text_one<2>), reinterpret_cast<void **>(&g_original_rich_text_one[2]));
            hook_rich("GetSkillTagMatchedString", "System.String,System.Boolean,System.Boolean",
                    reinterpret_cast<void *>(replacement_rich_text_skill), reinterpret_cast<void **>(&g_original_rich_text_skill));
            const void *writer = verified_entry(material_writer_class, "WriteMaterialProperty", "", "System.Void", false);
            g_material_writer_get_text_info = verified_entry(material_writer_class, "get_Text", "", "TMPro.TMP_Text", false);
            if (writer && g_material_writer_get_text_info) {
                void *pointer = nullptr;
                memcpy(&pointer, writer, sizeof(pointer));
                if (has_inline_hook_space(material_writer_class, pointer))
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_material_write),
                            reinterpret_cast<void **>(&g_original_material_write));
            }
            char shared_hooks[128];
            snprintf(shared_hooks, sizeof(shared_hooks), "shared_text_refresh rich=%d gift=%d sprite=%d color=%d buff=%d skill=%d material=%d event=%d",
                    g_original_rich_text_all != nullptr, g_original_rich_text_one[0] != nullptr,
                    g_original_rich_text_one[1] != nullptr, g_original_rich_text_color != nullptr,
                    g_original_rich_text_one[2] != nullptr, g_original_rich_text_skill != nullptr,
                    g_original_material_write != nullptr, g_original_rich_text_event != nullptr);
            append_native_metadata("font-hooks.log", shared_hooks);
            ruby_format_fn replacements[] = {replacement_ruby_format<0>, replacement_ruby_format<1>, replacement_ruby_format<2>};
            std::unordered_map<void *, ruby_format_fn> installed;
            for (size_t slot = 0; slot < 3; ++slot) {
                void *klass = ruby_text_classes[slot];
                const void *entry = find_method_by_signature(klass, "ReplaceRubyTags", "System.String");
                uint32_t implementation = 0;
                if (!entry || method_get_class(entry) != klass || method_is_generic(entry) ||
                    (method_get_flags(entry, &implementation) & 0x0010u)) continue;
                char *result = type_get_name(method_get_return_type(entry));
                bool valid = result && strcmp(result, "System.String") == 0;
                if (result) il2cpp_free(result);
                void *pointer = nullptr;
                memcpy(&pointer, entry, sizeof(pointer));
                if (!valid || !has_inline_hook_space(klass, pointer)) continue;
                auto alias = installed.find(pointer);
                if (alias != installed.end()) g_original_ruby_format[slot] = alias->second;
                else {
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacements[slot]),
                            reinterpret_cast<void **>(&g_original_ruby_format[slot]));
                    if (g_original_ruby_format[slot]) installed.emplace(pointer, g_original_ruby_format[slot]);
                }
                if (g_original_ruby_format[slot]) g_ruby_text_classes[slot] = klass;
            }
            char ruby_hooks[96];
            snprintf(ruby_hooks, sizeof(ruby_hooks), "ruby_pre_layout custom=%d ui=%d text=%d",
                    g_original_ruby_format[0] != nullptr, g_original_ruby_format[1] != nullptr,
                    g_original_ruby_format[2] != nullptr);
            append_native_metadata("font-state.log", ruby_hooks);
        }
        if (g_live_resources && method_get_class && method_is_generic && method_get_flags && method_get_return_type) {
            auto hook_resource = [&](void *klass, const char *name, const char *parameters, void *replacement, void **original) {
                const void *entry = find_method_by_signature(klass, name, parameters);
                uint32_t flags = 0;
                if (!entry || method_get_class(entry) != klass || method_is_generic(entry) ||
                    (method_get_flags(entry, &flags) & 0x0010u)) return;
                char *result = type_get_name(method_get_return_type(entry));
                bool valid = result && strcmp(result, "System.String") == 0;
                if (result) il2cpp_free(result);
                void *pointer = nullptr;
                memcpy(&pointer, entry, sizeof(pointer));
                if (valid && has_inline_hook_space(klass, pointer))
                    hook_limbus_owned_function(pointer, replacement, original);
            };
            hook_resource(localize_resource_class, "LoadLocalizeFileSync", "System.String",
                    reinterpret_cast<void *>(replacement_localize_resource), reinterpret_cast<void **>(&g_original_localize_resource));
            hook_resource(rpg_localize_resource_class, "LoadText", "System.String",
                    reinterpret_cast<void *>(replacement_rpg_localize_resource), reinterpret_cast<void **>(&g_original_rpg_localize_resource));
            hook_resource(text_asset_class, "get_text", "", reinterpret_cast<void *>(replacement_text_asset_text),
                    reinterpret_cast<void **>(&g_original_text_asset_text));
            char resource_hooks[96];
            snprintf(resource_hooks, sizeof(resource_hooks), "live_resource_hooks sync=%d asset=%d rpg=%d",
                    g_original_localize_resource != nullptr, g_original_text_asset_text != nullptr,
                    g_original_rpg_localize_resource != nullptr);
            append_native_metadata("font-hooks.log", resource_hooks);
            LT_LOGI("%s", resource_hooks);
        }
        const void *announcer_set = find_method_by_signature(announcer_ui_class, "SetDescription", "System.String");
        if (announcer_set && method_get_flags && method_get_return_type && class_get_fields &&
            field_get_name && field_get_type && field_get_value && g_object_get_instance_id_info) {
            uint32_t flags = 0;
            char *returns = type_get_name(method_get_return_type(announcer_set));
            bool valid = returns && strcmp(returns, "System.Void") == 0 &&
                         (method_get_flags(announcer_set, &flags) & 0x0010u) == 0;
            if (returns) il2cpp_free(returns);
            void *iterator = nullptr;
            while (const void *field = class_get_fields(announcer_ui_class, &iterator)) {
                const char *name = field_get_name(field);
                if (!name || strcmp(name, "tmp_announce") != 0) continue;
                char *type = type_get_name(field_get_type(field));
                if (type && (strcmp(type, "TMPro.TextMeshProUGUI") == 0 || strcmp(type, "TMPro.TMP_Text") == 0))
                    g_announcer_description_field = field;
                if (type) il2cpp_free(type);
            }
            void *pointer = nullptr;
            memcpy(&pointer, announcer_set, sizeof(pointer));
            if (valid && g_announcer_description_field && has_inline_hook_space(announcer_ui_class, pointer))
                hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_announcer_set_description),
                                           reinterpret_cast<void **>(&g_original_announcer_set_description));
        }
        append_native_metadata("font-state.log", g_original_announcer_set_description ?
                               "announcer_pre_layout=1" : "announcer_pre_layout=0");
        auto choice_field_flags = resolver.resolve<uint32_t (*)(const void *)>("il2cpp_field_get_flags");
        auto choice_field = [&](void *klass, const char *wanted, const char *expected) -> const void * {
            if (!klass || !class_get_fields || !field_get_name || !field_get_type ||
                !field_get_value || !field_set_value || !choice_field_flags) return nullptr;
            void *iterator = nullptr;
            while (const void *field = class_get_fields(klass, &iterator)) {
                const char *name = field_get_name(field);
                if (!name || strcmp(name, wanted) != 0 || (choice_field_flags(field) & 0x0010u)) continue;
                char *type = type_get_name(field_get_type(field));
                bool valid = type && strcmp(type, expected) == 0;
                if (type) il2cpp_free(type);
                if (valid) return field;
            }
            return nullptr;
        };
        g_tmp_base_size_field = choice_field(tmp_text_class, "m_fontSizeBase", "System.Single");
        g_tmp_measuring_field = choice_field(tmp_text_class, "m_isCalculatingPreferredValues", "System.Boolean");
        g_text_owner_info = diagnostic_method(component_class, "GetComponentInParent", "System.Type,System.Boolean", "UnityEngine.Component", false);
        g_text_margin_set_info = diagnostic_method(tmp_text_class, "set_margin", "UnityEngine.Vector4", "System.Void", false);
        g_text_transform_point = diagnostic_method(transform_class, "TransformPoint", "UnityEngine.Vector3", "UnityEngine.Vector3", false);
        g_text_inverse_point = diagnostic_method(transform_class, "InverseTransformPoint", "UnityEngine.Vector3", "UnityEngine.Vector3", false);
        g_text_relative_bounds_info = diagnostic_method(rect_utility_class, "CalculateRelativeRectTransformBounds",
                "UnityEngine.Transform,UnityEngine.Transform", "UnityEngine.Bounds", false, true);
        g_text_vertical_get_info = diagnostic_method(tmp_text_class, "get_verticalAlignment", "", "TMPro.VerticalAlignmentOptions", false);
        g_text_vertical_set_info = diagnostic_method(tmp_text_class, "set_verticalAlignment", "TMPro.VerticalAlignmentOptions", "System.Void", false);
        if (class_get_type && type_get_object && g_text_owner_info) {
            const char *announcer_namespaces[] = {"MainUI", "BattleUI.Announcer", "", "", ""};
            const char *announcer_classes[] = {"AnnouncerPreviewUIPopup", "BattleAnnouncerUI", "AnnouncerSlotCoordinator", "FormationBattleAnnouncerUI", "FormationBattleAnnouncerSelectionScrollViewItem"};
            for (size_t i = 0; i < 5; ++i) {
                void *owner_class = nullptr;
                for (size_t a = 0; a < assembly_count && !owner_class; ++a)
                    owner_class = class_from_name(assembly_get_image(assemblies[a]), announcer_namespaces[i], announcer_classes[i]);
                auto &binding = g_announcer_name_owners[i];
                binding.target = choice_field(owner_class, i == 0 ? "tmp_itemName" : "tmp_name", "TMPro.TextMeshProUGUI");
                if (binding.target) binding.type = type_get_object(class_get_type(owner_class));
                if (i == 0) {
                    g_announcer_detail_frame = choice_field(owner_class, "img_frame", "UnityEngine.UI.Image");
                    g_announcer_detail_body = choice_field(owner_class, "tmp_serif", "TMPro.TextMeshProUGUI");
                }
            }
            g_tutorial_label_owner.target = choice_field(g_start_tutorial.owner_class, "tmp_description", "TMPro.TextMeshProUGUI");
            if (g_tutorial_label_owner.target) g_tutorial_label_owner.type = type_get_object(class_get_type(g_start_tutorial.owner_class));
            // Battle tutorials use a separate presenter. Its Faust description
            // is height-fitted by UpdateFaustDescSize; treating its initial
            // one-line rect as a label disables the wrapping that method needs.
            g_battle_tutorial_body_owner.target = choice_field(battle_tutorial_class, "_descText", "TMPro.TextMeshProUGUI");
            g_battle_tutorial_popup_owner.target = choice_field(battle_tutorial_class, "_popupDescText", "TMPro.TextMeshProUGUI");
            if (g_battle_tutorial_body_owner.target)
                g_battle_tutorial_body_owner.type = type_get_object(class_get_type(battle_tutorial_class));
            if (g_battle_tutorial_popup_owner.target)
                g_battle_tutorial_popup_owner.type = type_get_object(class_get_type(battle_tutorial_class));
            g_card_title_owner.target = choice_field(card_title_class, "txt_groupName", "TMPro.TextMeshProUGUI");
            g_card_upper_title_owner.target = choice_field(card_title_class, "txt_groupNameUpper", "TMPro.TextMeshProUGUI");
            if (g_card_title_owner.target) g_card_title_owner.type = type_get_object(class_get_type(card_title_class));
            if (g_card_upper_title_owner.target) g_card_upper_title_owner.type = type_get_object(class_get_type(card_title_class));
            g_observation_balance_owner.target = choice_field(observation_class, "_currentStarlightText", "TMPro.TextMeshProUGUI");
            if (g_observation_balance_owner.target)
                g_observation_balance_owner.type = type_get_object(class_get_type(observation_class));
            g_skill_label_owner.target = choice_field(skill_label_class, "tmp_skillName", "TMPro.TextMeshProUGUI");
            if (g_skill_label_owner.target) g_skill_label_owner.type = type_get_object(class_get_type(skill_label_class));
            // The shared combat SkillAndCoinUI binding above is NOT the passive heading.
            // Resolve the nested owner from the validated declared field type so the
            // two types cannot accidentally point at different UI components.
            for (size_t slot = 0; slot < assembly_count && !g_ego_passive_box_class; ++slot)
                g_ego_passive_box_class = class_from_name(assembly_get_image(assemblies[slot]), "", "UnitInformationNewPassiveBox");
            g_ego_passive_box_owner.target = choice_field(g_ego_passive_box_class, "_passiveNameUI", "UnitInformationSkillNameUI");
            g_is_ego_passive_field = choice_field(g_ego_passive_box_class, "_isEgoPassive", "System.Boolean");
            if (class_from_type && g_ego_passive_box_owner.target && g_is_ego_passive_field) {
                const void *type = field_get_type(g_ego_passive_box_owner.target);
                void *heading_class = type ? class_from_type(type) : nullptr;
                g_ego_passive_heading_owner.target = choice_field(heading_class, "tmp_skillName", "TMPro.TextMeshProUGUI");
                g_ego_width_area = choice_field(heading_class,"rect_area","UnityEngine.RectTransform");
                g_ego_width_panel = choice_field(heading_class,"img_skillNamePanel","UnityEngine.UI.Image");
                g_ego_width_count = choice_field(heading_class,"rect_skillCount","UnityEngine.RectTransform");
                g_ego_width_box = choice_field(g_ego_passive_box_class,"rect_self","UnityEngine.RectTransform");
                g_ego_width_body = choice_field(g_ego_passive_box_class,"tmp_passiveInfo","TMPro.TextMeshProUGUI");
                if (g_ego_passive_heading_owner.target) {
                    g_ego_passive_heading_owner.type = type_get_object(class_get_type(heading_class));
                    g_ego_passive_box_owner.type = type_get_object(class_get_type(g_ego_passive_box_class));
                }
            }
            struct DescriptionOwner {
                const char *space, *klass, *text, *layout_rect, *reflow;
                bool existing_skill;
            };
            constexpr DescriptionOwner descriptions[] = {
                {"", "UnitInformationSkillContent", "tmp_skillDesc", nullptr, nullptr, true},
                {"", "SkillDetailUI", "tmp_skillDesc", nullptr, nullptr, true},
                {"BattleUI.Information", "UnitInformationUpdatedSkillBox", "tmp_skillInfo", nullptr, nullptr, true},
                {"BattleUI", "SkillInfoCoinTextSlot", "tmp_content", nullptr, nullptr, true},
                // These exact b506 passive cards own a dynamic height update.
                {"BattleUI.Information", "UnitInformationPassiveBox", "tmp_skillInfo", "rect_contentLayout", "UpdateLayout", false},
                {"BattleUI", "UnitSkillInfoPassiveSlot", "tmp_desc", "rect_content", "UpdateSlotHeight", false},
                // Separate scroll/fixed tooltip owners: preserve their authored
                // wrapping and size, rather than applying the generic heuristic.
                {"BattleUI", "PassiveUITooltip", "_descText", nullptr, nullptr, false},
                {"BattleUI.Passive", "PassiveDetailUI", "_description", nullptr, nullptr, false},
            };
            static_assert(sizeof(descriptions) / sizeof(descriptions[0]) ==
                    sizeof(g_skill_description_owners) / sizeof(g_skill_description_owners[0]));
            unsigned passive_layout = 0, passive_wrap = 0;
            for (size_t slot = 0; slot < sizeof(descriptions) / sizeof(descriptions[0]); ++slot) {
                const auto &desc = descriptions[slot];
                void *owner = nullptr;
                for (size_t a = 0; a < assembly_count && !owner; ++a)
                    owner = class_from_name(assembly_get_image(assemblies[a]), desc.space, desc.klass);
                auto &binding = g_skill_description_owners[slot];
                binding.row.target = choice_field(owner, desc.text, "TMPro.TextMeshProUGUI");
                if (!binding.row.target) continue;
                binding.row.type = type_get_object(class_get_type(owner));
                if (!binding.row.type) continue;
                binding.wrap_before_assignment = desc.existing_skill || (desc.layout_rect && desc.reflow &&
                        choice_field(owner, desc.layout_rect, "UnityEngine.RectTransform") &&
                        diagnostic_method(owner, desc.reflow, "", "System.Void", false));
                if (!desc.existing_skill) {
                    ++passive_layout;
                    if (binding.wrap_before_assignment) ++passive_wrap;
                }
            }
            char passive_bindings[64];
            snprintf(passive_bindings, sizeof(passive_bindings), "passive_description_layout=%u wrap=%u",
                    passive_layout, passive_wrap);
            append_native_metadata("font-state.log", passive_bindings);
            g_material_label_owner.target = choice_field(material_label_class, "tmp_name", "TMPro.TextMeshProUGUI");
            g_material_label_owner.counter = choice_field(material_label_class, "tmp_count", "TMPro.TextMeshProUGUI");
            if (g_material_label_owner.target && g_material_label_owner.counter)
                g_material_label_owner.type = type_get_object(class_get_type(material_label_class));
            for (const char *type : {"TMPro.TMP_Text", "TMPro.TextMeshProUGUI"})
                if (!g_exp_gain_owner.target)
                    g_exp_gain_owner.target = choice_field(exp_gauge_class, "tmp_gainExpText", type);
            if (g_exp_gain_owner.target) g_exp_gain_owner.type = type_get_object(class_get_type(exp_gauge_class));
            if (mirror_finished_class) g_mirror_finished_type = type_get_object(class_get_type(mirror_finished_class));
            for (const char *type : {"TMPro.TMP_Text", "TMPro.TextMeshProUGUI"})
                if (!g_mirror_reward_exp_owner.target)
                    g_mirror_reward_exp_owner.target = choice_field(mirror_reward_popup_class, "tmp_userExp", type);
            if (g_mirror_reward_exp_owner.target)
                g_mirror_reward_exp_owner.type = type_get_object(class_get_type(mirror_reward_popup_class));
        }
        append_native_metadata("font-state.log", g_skill_label_owner.type ? "skill_layout_owner=1" : "skill_layout_owner=0");
        append_native_metadata("font-state.log", g_battle_tutorial_body_owner.type && g_battle_tutorial_popup_owner.type ?
                "battle_tutorial_layout=1" : "battle_tutorial_layout=0");
        append_native_metadata("font-state.log", g_exp_gain_owner.type ? "fixed_label_scope=counter_roles" : "fixed_label_scope=material_only");
        append_native_metadata("font-state.log", g_material_label_owner.type && g_text_margin_set_info &&
                g_text_relative_bounds_info ? "material_name_bounds=1" : "material_name_bounds=0");
        g_choice_result_log_field = choice_field(g_choice_result_log_class, "_resultLog", "System.String");
        g_choice_button_text_field = choice_field(choice_button_class, "tmp_button", "TMPro.TextMeshProUGUI");
        g_choice_button_result_field = choice_field(choice_button_class, "_activeResultDesc", "TMPro.TextMeshProUGUI");
        g_notice_body_field = choice_field(notice_body_class, "tmp_main", "TMPro.TextMeshProUGUI");
        g_notice_format_field = choice_field(notice_body_class, "textFormat", "System.String");
        for (size_t slot = 0; slot < 6; ++slot) {
            const char *name = slot == 0 || slot == 3 ? "tmp_title" : slot == 1 ? "tmp_text" : slot == 2 ? "tmp_main" : "tmp_mailTitle";
            void *klass = notice_extra_classes[slot];
            for (int depth = 0; klass && depth < 5 && !g_notice_extra_fields[slot]; ++depth, klass = g_class_get_parent(klass))
                for (const char *type : {"TMPro.TextMeshProUGUI", "TMPro.TMP_Text"})
                    if (!g_notice_extra_fields[slot]) g_notice_extra_fields[slot] = choice_field(klass, name, type);
        }
        auto notice_method = [&](void *klass, const char *name, const char *args, const char *result) -> const void * {
            const void *entry = find_method_by_signature(klass, name, args);
            if (!entry || !method_get_return_type || !method_get_flags) return nullptr;
            uint32_t flags = 0;
            char *type = type_get_name(method_get_return_type(entry));
            bool valid = type && strcmp(type, result) == 0 && (method_get_flags(entry, &flags) & 0x0010u) == 0;
            if (type) il2cpp_free(type);
            return valid ? entry : nullptr;
        };
        g_notice_rect_class = rect_transform_class;
        g_ego_width_pivot = diagnostic_method(rect_transform_class,"get_pivot","","UnityEngine.Vector2",false);
        g_ego_width_get_position = diagnostic_method(rect_transform_class,"get_anchoredPosition","","UnityEngine.Vector2",false);
        g_ego_width_set_position = diagnostic_method(rect_transform_class,"set_anchoredPosition","UnityEngine.Vector2","System.Void",false);
        g_notice_preferred_info = notice_method(tmp_text_class, "GetPreferredValues", "System.Single,System.Single", "UnityEngine.Vector2");
        g_notice_set_extent_info = notice_method(rect_transform_class, "SetSizeWithCurrentAnchors", "UnityEngine.RectTransform.Axis,System.Single", "System.Void");
        if (!g_notice_set_extent_info)
            g_notice_set_extent_info = notice_method(rect_transform_class, "SetSizeWithCurrentAnchors", "UnityEngine.RectTransform/Axis,System.Single", "System.Void");
        for (const char *text_type : {"TMPro.TextMeshProUGUI", "TMPro.CustomRubyTextMeshProUGUI", "TMPro.TMP_Text"})
            if (!g_choice_content_field) g_choice_content_field = choice_field(choice_scroll_class, "tmp_content", text_type);
        std::unordered_map<void *, std::pair<std::string, void *>> flow_installed;
        auto hook_choice_method = [&](void *klass, const char *name, const char *signature, const char *expected_return,
                                      void *replacement, void **original) {
            const void *entry = find_method_by_signature(klass, name, signature);
            if (!entry || !method_get_flags || !method_get_return_type || !g_object_get_instance_id_info ||
                !method_get_class || method_get_class(entry) != klass || !method_is_generic || method_is_generic(entry)) return;
            uint32_t flags = 0;
            char *returns = type_get_name(method_get_return_type(entry));
            bool valid = returns && strcmp(returns, expected_return) == 0 &&
                    (method_get_flags(entry, &flags) & 0x0010u) == 0;
            if (returns) il2cpp_free(returns);
            void *pointer = nullptr;
            memcpy(&pointer, entry, sizeof(pointer));
            if (valid && has_inline_hook_space(klass, pointer)) {
                const std::string abi = std::string(name) + ":" + expected_return + "(" + signature + ")";
                auto alias = flow_installed.find(pointer);
                if (alias != flow_installed.end()) {
                    if (alias->second.first == abi) *original = alias->second.second;
                    return;
                }
                hook_limbus_owned_function(pointer, replacement, original);
                if (*original) flow_installed.emplace(pointer, std::make_pair(abi, *original));
            }
        };
        if (g_ego_passive_box_owner.type && g_ego_passive_heading_owner.type)
            hook_choice_method(g_ego_passive_box_class, "UpdateLayout", "", "System.Void",
                    reinterpret_cast<void *>(replacement_ego_passive_update_layout),
                    reinterpret_cast<void **>(&g_original_ego_passive_update_layout));
        if (g_notice_body_field)
            hook_choice_method(notice_body_class, "SetData", "System.String", "System.Void",
                    reinterpret_cast<void *>(replacement_notice_set_data), reinterpret_cast<void **>(&g_original_notice_set_data));
        void *notice_replacements[] = {reinterpret_cast<void *>(replacement_notice_extra<0>),
            reinterpret_cast<void *>(replacement_notice_extra<1>), reinterpret_cast<void *>(replacement_notice_extra<2>),
            reinterpret_cast<void *>(replacement_notice_extra<3>), reinterpret_cast<void *>(replacement_notice_extra<4>),
            reinterpret_cast<void *>(replacement_notice_extra<5>)};
        for (size_t slot = 0; slot < 6; ++slot) if (g_notice_extra_fields[slot])
            hook_choice_method(notice_extra_classes[slot], "SetData", slot < 2 ? "Notice" : slot == 2 ? "System.String" : slot == 3 ? "Mail" : "Server.MailLog", "System.Void",
                notice_replacements[slot], reinterpret_cast<void **>(&g_original_notice_extra[slot]));
        append_native_metadata("font-state.log", ("notice_scopes=" + std::to_string(g_original_notice_extra[0] != nullptr) +
            "," + std::to_string(g_original_notice_extra[1] != nullptr) + "," + std::to_string(g_original_notice_extra[2] != nullptr) +
            " reflow=" + std::to_string(g_notice_preferred_info && g_notice_set_extent_info)).c_str());
        append_native_metadata("font-state.log", ("mail_scopes=" + std::to_string(g_original_notice_extra[3] != nullptr) +
            "," + std::to_string(g_original_notice_extra[4] != nullptr) + "," + std::to_string(g_original_notice_extra[5] != nullptr)).c_str());
        if (g_choice_content_field) {
            hook_choice_method(choice_scroll_class, "ReadingContent", "System.String,System.Boolean",
                    "System.Collections.IEnumerator", reinterpret_cast<void *>(replacement_choice_content<0>),
                    reinterpret_cast<void **>(&g_original_choice_content[0]));
            hook_choice_method(choice_scroll_class, "OnDisable", "", "System.Void",
                    reinterpret_cast<void *>(replacement_choice_disable), reinterpret_cast<void **>(&g_original_choice_disable));
        }
        if (g_choice_content_field)
            hook_choice_method(choice_scroll_class, "SetText", "System.String", "System.Void",
                    reinterpret_cast<void *>(replacement_choice_set_text), reinterpret_cast<void **>(&g_original_choice_set_text));
        hook_choice_method(choice_scroll_class, "ReadingOneLineAtATime", "TMPro.TextMeshProUGUI,System.String",
                "System.Collections.IEnumerator", reinterpret_cast<void *>(replacement_choice_read_string),
                reinterpret_cast<void **>(&g_original_choice_read_string));
        for (const char *list_type : {"System.Collections.Generic.List<ChoiceEventResultLog>",
                                     "System.Collections.Generic.List`1<ChoiceEventResultLog>"}) {
            if (!g_choice_result_log_field) break;
            if (g_choice_content_field) {
                const auto signature = std::string(list_type) + ",System.Boolean";
                if (!g_original_choice_content[1]) hook_choice_method(choice_scroll_class, "ReadingContent",
                        signature.c_str(), "System.Collections.IEnumerator",
                        reinterpret_cast<void *>(replacement_choice_content<1>), reinterpret_cast<void **>(&g_original_choice_content[1]));
                if (!g_original_choice_content[2] && choice_gift_class && class_get_parent && class_get_parent(choice_gift_class) == choice_scroll_class)
                    hook_choice_method(choice_gift_class, "ReadingContent", signature.c_str(), "System.Collections.IEnumerator",
                        reinterpret_cast<void *>(replacement_choice_content<2>), reinterpret_cast<void **>(&g_original_choice_content[2]));
            }

            if (!g_original_choice_read_list) {
                auto signature = std::string("TMPro.TextMeshProUGUI,") + list_type;
                hook_choice_method(choice_scroll_class, "ReadingOneLineAtATime", signature.c_str(), "System.Collections.IEnumerator",
                        reinterpret_cast<void *>(replacement_choice_read_list),
                        reinterpret_cast<void **>(&g_original_choice_read_list));
            }
            if (!g_original_choice_set_total)
                hook_choice_method(choice_scroll_class, "SetTotalContent", list_type, "System.Void",
                        reinterpret_cast<void *>(replacement_choice_set_total),
                        reinterpret_cast<void **>(&g_original_choice_set_total));
            if (!g_original_choice_read_gift && choice_gift_class && class_get_parent &&
                class_get_parent(choice_gift_class) == choice_scroll_class) {
                auto signature = std::string("TMPro.TextMeshProUGUI,") + list_type;
                hook_choice_method(choice_gift_class, "ReadingOneLineAtATime", signature.c_str(), "System.Collections.IEnumerator",
                        reinterpret_cast<void *>(replacement_choice_read_gift), reinterpret_cast<void **>(&g_original_choice_read_gift));
            }
        }
        if (!g_original_choice_button && g_choice_button_text_field && g_choice_button_result_field) {
            hook_choice_method(choice_button_class, "SetButtonData", "System.Int32,System.String,System.String",
                    "System.Void", reinterpret_cast<void *>(replacement_choice_button),
                    reinterpret_cast<void **>(&g_original_choice_button));
        }
        hook_choice_method(choice_scroll_class, "Clear", "", "System.Void", reinterpret_cast<void *>(replacement_choice_clear),
                reinterpret_cast<void **>(&g_original_choice_clear));
        char choice_hooks[192];
        snprintf(choice_hooks, sizeof(choice_hooks), "choice_flow total=%d string=%d list=%d clear=%d button=%d log_field=%d gift=%d direct=%d notice=%d",
                g_original_choice_set_total != nullptr, g_original_choice_read_string != nullptr,
                g_original_choice_read_list != nullptr, g_original_choice_clear != nullptr,
                g_original_choice_button != nullptr, g_choice_result_log_field != nullptr,
                g_original_choice_read_gift != nullptr, g_original_choice_set_text != nullptr, g_original_notice_set_data != nullptr);
        append_native_metadata("font-state.log", choice_hooks);
        snprintf(choice_hooks, sizeof(choice_hooks), "choice_content string=%d list=%d gift=%d disable=%d",
                g_original_choice_content[0] != nullptr, g_original_choice_content[1] != nullptr,
                g_original_choice_content[2] != nullptr, g_original_choice_disable != nullptr);
        append_native_metadata("font-state.log", choice_hooks);

        for (void *choice_class : {choice_scroll_class, choice_button_class}) {
        if (choice_class && class_get_methods && method_get_name && method_get_param_count &&
            method_get_param && type_get_name && il2cpp_free) {
            void *iterator = nullptr;
            while (const void *entry = class_get_methods(choice_class, &iterator)) {
                const char *name = method_get_name(entry);
                if (!name || (strcmp(name, "SetTotalContent") != 0 && strcmp(name, "ReadingOneLineAtATime") != 0 &&
                              strcmp(name, "SetButtonData") != 0)) continue;
                std::string signature = std::string("choice_signature ") + name;
                for (uint32_t p = 0; p < method_get_param_count(entry) && p < 3; ++p) {
                    char *type = type_get_name(method_get_param(entry, p));
                    signature += std::string(" ") + (type ? type : "?");
                    if (type) il2cpp_free(type);
                }
                if (signature.size() < 512) append_native_metadata("font-state.log", signature.c_str());
            }
        }
        }
        const void *story_ctor = find_method_by_signature(story_dialog_class, ".ctor",
                "System.Int32,System.Int32,SimpleJSON.JSONNode,SimpleJSON.JSONNode,System.Single");
        const void *rpg_format = find_method_by_signature(rpg_format_class, "Apply",
                "System.String,System.Object[]");
        uint32_t rpg_flags = 0;
        if (rpg_format != nullptr && method_get_flags != nullptr && method_get_return_type != nullptr &&
            (method_get_flags(rpg_format, &rpg_flags) & 0x0010u) != 0) {
            char *return_type = type_get_name(method_get_return_type(rpg_format));
            bool returns_string = return_type != nullptr && strcmp(return_type, "System.String") == 0;
            if (return_type != nullptr) il2cpp_free(return_type);
            void *pointer = nullptr;
            memcpy(&pointer, rpg_format, sizeof(pointer));
            if (returns_string && has_inline_hook_space(rpg_format_class, pointer)) {
                hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_rpg_format),
                                           reinterpret_cast<void **>(&g_original_rpg_format));
            }
        }
        LT_LOGI("RPG localized template formatter installed=%d", g_original_rpg_format != nullptr);
        void *story_ctor_pointer = nullptr;
        if (story_ctor != nullptr) memcpy(&story_ctor_pointer, story_ctor, sizeof(story_ctor_pointer));
        if (has_inline_hook_space(story_dialog_class, story_ctor_pointer)) {
            hook_limbus_owned_function(story_ctor_pointer,
                    reinterpret_cast<void *>(replacement_story_dialog_ctor),
                    reinterpret_cast<void **>(&g_original_story_dialog_ctor));
        }
        LT_LOGI("Story dialog hook installed=%d", g_original_story_dialog_ctor != nullptr);
        const void *parse_input_method = class_get_method_from_name(
                tmp_text_class, "ParseInputText", 0);
        g_tmp_get_text_info = class_get_method_from_name(tmp_text_class, "get_text", 0);
        g_tmp_set_text_info = tmp_method;
        void *parse_input_pointer = nullptr;
        if (parse_input_method != nullptr) {
            memcpy(&parse_input_pointer, parse_input_method, sizeof(parse_input_pointer));
        }
        if (g_tmp_get_text_info != nullptr &&
            has_inline_hook_space(tmp_text_class, parse_input_pointer)) {
            hook_limbus_owned_function(parse_input_pointer,
                    reinterpret_cast<void *>(replacement_tmp_parse_input),
                    reinterpret_cast<void **>(&g_original_tmp_parse_input));
        }
        LT_LOGI("TMP render-boundary hook parser=%p/%p getter=%p",
                parse_input_pointer, reinterpret_cast<void *>(g_original_tmp_parse_input),
                g_tmp_get_text_info);
        void *line_spacing_pointers[2] = {};
        for (size_t slot = 0; slot < 2; ++slot)
            if (line_spacing_getters[slot] && line_spacing_setters[slot])
                memcpy(&line_spacing_pointers[slot], line_spacing_setters[slot], sizeof(void *));
        if (line_spacing_pointers[0] != line_spacing_pointers[1] &&
                has_inline_hook_space(tmp_text_class, line_spacing_pointers[0]) &&
                has_inline_hook_space(tmp_text_class, line_spacing_pointers[1]) &&
                face_scale_method && face_height_method && face_ascent_method && face_descent_method) {
            for (size_t slot = 0; slot < 2; ++slot) {
                auto &binding = g_tmp_line_spacing[slot];
                binding.get = line_spacing_getters[slot]; binding.set = line_spacing_setters[slot];
                hook_limbus_owned_function(line_spacing_pointers[slot], slot == 0 ?
                        reinterpret_cast<void *>(replacement_tmp_line_spacing<0>) :
                        reinterpret_cast<void *>(replacement_tmp_line_spacing<1>),
                        reinterpret_cast<void **>(&binding.original));
            }
        }
        append_native_metadata("font-state.log", g_tmp_line_spacing[0].original && g_tmp_line_spacing[1].original ?
                "title_line_metrics=1" : "title_line_metrics=0");
        const void *title_check_method = diagnostic_method(title_size_checker_class, "Check",
                "TMPro.TextMeshProUGUI", "System.Void", false);
        void *title_check_pointer = nullptr;
        if (title_check_method) memcpy(&title_check_pointer, title_check_method, sizeof(void *));
        if (g_tmp_line_spacing[0].original && g_tmp_line_spacing[1].original &&
                has_inline_hook_space(title_size_checker_class, title_check_pointer))
            hook_limbus_owned_function(title_check_pointer, reinterpret_cast<void *>(replacement_title_size_check),
                    reinterpret_cast<void **>(&g_original_title_size_check));
        append_native_metadata("font-state.log", g_original_title_size_check ?
                "title_line_checker=1" : "title_line_checker=0");
        void *set_shared_material_pointer = nullptr;
        if (tmp_set_shared_material_method != nullptr) {
            memcpy(&set_shared_material_pointer, tmp_set_shared_material_method,
                   sizeof(set_shared_material_pointer));
        }
        if (set_shared_material_pointer != nullptr &&
            has_inline_hook_space(tmp_text_class, set_shared_material_pointer)) {
            hook_limbus_owned_function(set_shared_material_pointer,
                           reinterpret_cast<void *>(replacement_tmp_set_shared_material),
                           reinterpret_cast<void **>(&g_original_tmp_set_shared_material));
        } else if (set_shared_material_pointer != nullptr) {
            LT_LOGW("Skip unsafe adjacent TMP shared material setter=%p",
                    set_shared_material_pointer);
        }
        void *set_material_pointer = nullptr;
        if (tmp_set_font_material_method != nullptr) {
            memcpy(&set_material_pointer, tmp_set_font_material_method,
                   sizeof(set_material_pointer));
        }
        if (set_material_pointer != nullptr &&
            set_material_pointer != set_shared_material_pointer &&
            has_inline_hook_space(tmp_text_class, set_material_pointer)) {
            hook_limbus_owned_function(set_material_pointer,
                           reinterpret_cast<void *>(replacement_tmp_set_material),
                           reinterpret_cast<void **>(&g_original_tmp_set_material));
        } else if (set_material_pointer != nullptr &&
                   set_material_pointer != set_shared_material_pointer) {
            LT_LOGW("Skip unsafe adjacent TMP material setter=%p", set_material_pointer);
        }
        LT_LOGI("TMP material hooks shared=%p/%p instance=%p/%p",
                set_shared_material_pointer,
                reinterpret_cast<void *>(g_original_tmp_set_shared_material),
                set_material_pointer,
                reinterpret_cast<void *>(g_original_tmp_set_material));
        if (ui_pointer != nullptr && has_inline_hook_space(ui_text_class, ui_pointer)) {
            hook_limbus_owned_function(ui_pointer, reinterpret_cast<void *>(replacement_ui_set_text),
                           reinterpret_cast<void **>(&g_original_ui_set_text));
        } else if (ui_pointer != nullptr) {
            LT_LOGW("Skip unsafe adjacent UI.Text.set_text pointer=%p", ui_pointer);
        }
        void *set_text_one_pointer = nullptr;
        if (tmp_set_text_one_method != nullptr) {
            memcpy(&set_text_one_pointer, tmp_set_text_one_method, sizeof(void *));
            if (set_text_one_pointer != tmp_pointer && has_inline_hook_space(tmp_text_class, set_text_one_pointer))
                hook_limbus_owned_function(set_text_one_pointer,
                           reinterpret_cast<void *>(replacement_tmp_set_text_one),
                           reinterpret_cast<void **>(&g_original_tmp_set_text_one));
        }
        void *set_text_string_pointer = nullptr;
        if (tmp_set_text_string_method != nullptr) {
            memcpy(&set_text_string_pointer, tmp_set_text_string_method, sizeof(void *));
            if (set_text_string_pointer != tmp_pointer && set_text_string_pointer != set_text_one_pointer &&
                    has_inline_hook_space(tmp_text_class, set_text_string_pointer))
                hook_limbus_owned_function(set_text_string_pointer,
                           reinterpret_cast<void *>(replacement_tmp_set_text_string),
                           reinterpret_cast<void **>(&g_original_tmp_set_text_string));
        }
        auto language_getter_valid = [&](const void *method, void *owner, const char *name) {
            if (!method || !owner || !method_get_name || !method_get_param_count ||
                !method_get_flags || !method_get_return_type || !method_get_class ||
                !method_is_generic || !class_from_type || !class_is_enum || !class_get_name ||
                !class_get_namespace || !class_get_field_from_name || !field_get_type ||
                !field_get_flags || !field_static_get_value || !type_get_name || !il2cpp_free)
                return false;
            const char *actual_name = method_get_name(method);
            if (!actual_name || strcmp(actual_name, name) || method_get_class(method) != owner ||
                method_get_param_count(method) != 0 || method_is_generic(method) ||
                !limbus_method::is_instance_method(method, method_get_flags)) return false;
            const void *return_type = method_get_return_type(method);
            void *enum_class = return_type ? class_from_type(return_type) : nullptr;
            if (!enum_class || !class_is_enum(enum_class)) return false;
            const char *enum_name = class_get_name(enum_class);
            const char *enum_namespace = class_get_namespace(enum_class);
            if (!enum_name || strcmp(enum_name, "LOCALIZE_LANGUAGE") ||
                !enum_namespace || *enum_namespace) return false;
            const void *value_field = class_get_field_from_name(enum_class, "value__");
            if (!value_field) return false;
            const void *value_type = field_get_type(value_field);
            char *value_name = value_type ? type_get_name(value_type) : nullptr;
            const bool int32_enum = value_name && strcmp(value_name, "System.Int32") == 0;
            if (value_name) il2cpp_free(value_name);
            if (!int32_enum) return false;
            std::unordered_map<int32_t, const char *> codes;
            for (const auto &item : {std::make_pair("JP", "jp"), std::make_pair("EN", "en"), std::make_pair("KR", "kr")}) {
                const void *field = class_get_field_from_name(enum_class, item.first);
                if (!field || (field_get_flags(field) & 0x0050) != 0x0050 ||
                    class_from_type(field_get_type(field)) != enum_class) return false;
                int32_t number = INT32_MIN;
                field_static_get_value(field, &number);
                if (!codes.emplace(number, item.second).second) return false;
            }
            if (!g_language_codes.empty()) {
                for (const auto &entry : codes) {
                    const auto found = g_language_codes.find(entry.first);
                    if (found == g_language_codes.end() || strcmp(found->second, entry.second)) return false;
                }
            } else g_language_codes = std::move(codes);
            return true;
        };
        const bool option_language_valid = language_getter_valid(
                get_language_method, get_language_class, "GetLanguage");
        const bool global_language_valid = language_getter_valid(
                get_global_language_method, get_global_language_class, "get_Lang");
        if (global_language_valid && class_from_type && g_runtime_invoke && g_object_unbox &&
                g_behaviour_get_active_info && g_gc.ready()) {
            for (size_t slot = 0; slot < 2; ++slot) {
                auto &binding = g_localized_layout_bindings[slot];
                void *klass = localized_layout_classes[slot];
                const std::string element = std::string("UtilityUI.") + localized_layout_item_names[slot];
                binding.target = choice_field(klass, "_text", "TMPro.TextMeshProUGUI");
                for (const char *prefix : {"System.Collections.Generic.List<", "System.Collections.Generic.List`1<"}) {
                    const std::string type = std::string(prefix) + element + ">";
                    if (!binding.profiles) binding.profiles = choice_field(klass, "_fontInformation", type.c_str());
                }
                binding.language = choice_field(localized_layout_item_classes[slot], "lang", "LOCALIZE_LANGUAGE");
                void *list_class = binding.profiles ? class_from_type(field_get_type(binding.profiles)) : nullptr;
                binding.count = diagnostic_method(list_class, "get_Count", "", "System.Int32", false);
                binding.item = diagnostic_method(list_class, "get_Item", "System.Int32", element.c_str(), false);
                binding.method = diagnostic_method(klass, "UpdateTMP", "LOCALIZE_LANGUAGE", "System.Void", false);
                if (binding.target && binding.profiles && binding.language && binding.count && binding.item && binding.method)
                    hook_choice_method(klass, "UpdateTMP", "LOCALIZE_LANGUAGE", "System.Void", slot == 0 ?
                            reinterpret_cast<void *>(replacement_localized_layout<0>) :
                            reinterpret_cast<void *>(replacement_localized_layout<1>), &binding.original);
            }
            g_localized_layout_targets.set_alive(unity_object_alive);
        }
        char localized_layout_status[96];
        snprintf(localized_layout_status, sizeof(localized_layout_status), "localized_layout size=%d margin=%d",
                g_localized_layout_bindings[0].original != nullptr, g_localized_layout_bindings[1].original != nullptr);
        append_native_metadata("font-state.log", localized_layout_status);
        if (global_language_valid && field_static_get_value && field_get_flags && field_get_type &&
                class_from_type && class_get_fields && class_get_parent && g_original_localization_load[0]) {
            // Resolve the existing closed Singleton<TextDataSet> field. Never call
            // a singleton factory, infer object offsets or construct a replacement dataset.
            auto singleton_field = [&](void *klass, void *expected) -> const void * {
                if (!klass || !expected) return nullptr;
                const void *found = nullptr;
                for (int depth = 0; klass && depth < 8; ++depth, klass = class_get_parent(klass)) {
                    void *iterator = nullptr;
                    while (const void *field = class_get_fields(klass, &iterator)) {
                        const int flags = field_get_flags(field);
                        if ((flags & 0x0050) != 0x0010 || class_from_type(field_get_type(field)) != expected) continue;
                        if (found) return nullptr;
                        found = field;
                    }
                }
                return found;
            };
            auto &binding = g_startup_localization;
            binding.data_class = text_data_set_class;
            binding.game_class = get_global_language_class;
            binding.static_value = field_static_get_value;
            binding.data_instance = singleton_field(text_data_manager_class, text_data_set_class);
            binding.game_instance = singleton_field(get_global_language_class, get_global_language_class);
            binding.remote_loaded = choice_field(text_data_set_class, "_isLoadedRemote", "System.Boolean");
            binding.language = get_global_language_method;
            binding.load = diagnostic_method(text_data_set_class, "LoadLocal", "LOCALIZE_LANGUAGE", "System.Void", false);
            binding.custom = diagnostic_method(custom_localize_class, "IsUsing", "", "System.Boolean", false, true);
            const char *names[] = {"_loginUIList", "_errorCodeMsgList"};
            bool tables_valid = true;
            for (int i = 0; i < 2; ++i) {
                for (const auto &entry : g_localized_loads) {
                    const char *name = field_get_name(entry.field);
                    if (!name || strcmp(name, names[i])) continue;
                    auto &table = binding.tables[i];
                    table.field = entry.field;
                    table.owner = entry.owner;
                    table.list = entry.get_list;
                    void *list_class = class_from_type(method_get_return_type(entry.get_list));
                    table.count = diagnostic_method(list_class, "get_Count", "", "System.Int32", false);
                    break;
                }
                tables_valid &= binding.tables[i].field && binding.tables[i].count;
            }
            binding.ready = tables_valid && binding.data_instance && binding.game_instance &&
                    binding.remote_loaded && binding.load && binding.custom;
            append_native_metadata("font-state.log", binding.ready ?
                    "startup_localization_recovery=ready" : "startup_localization_recovery=unavailable");
            char contract[192];
            snprintf(contract, sizeof(contract),
                    "startup_localization_binding data=%d game=%d tables=%d remote=%d load=%d custom=%d",
                    binding.data_instance != nullptr, binding.game_instance != nullptr, tables_valid,
                    binding.remote_loaded != nullptr, binding.load != nullptr, binding.custom != nullptr);
            append_native_metadata("font-state.log", contract);
        }
        // Read the original language contract for font bindings. The game's getters stay intact.
        if (global_language_valid) {
            for (size_t slot = 0; slot < kLanguageFontBindingCount; ++slot) {
                void *klass = language_font_classes[slot];
                auto &binding = g_language_font_bindings[slot];
                binding.target = choice_field(klass, slot < 2 ? "_text" : "_tmp", "TMPro.TextMeshProUGUI");
                if (slot == 0) binding.use_category = choice_field(klass, "_useFontCategory", "System.Boolean");
                if (slot == 1) binding.language = choice_field(klass, "_currentLang", "LOCALIZE_LANGUAGE");
                else if (slot == 4) binding.language = choice_field(klass, "_lang", "LOCALIZE_LANGUAGE");
                else if (slot != 5) binding.category = choice_field(klass, "_fontType", slot == 2 ? "UtilityUI.FontType" : "UtilityUI.FontTypesCategory");
                // FixedFontSetter selects title/body through _isTitle, while
                // PretendardFontSetter is a dedicated body face. Neither is a
                // numeric-font category; both still require the verified ABI.
                bool valid = binding.target && (slot == 1 || slot == 4 ? binding.language != nullptr :
                                                slot == 5 || binding.category != nullptr);
                if (slot == 4) {
                    binding.is_title=choice_field(klass, "_isTitle", "System.Boolean");
                    valid &= binding.is_title != nullptr;
                }
                if (slot == 0) valid &= binding.use_category != nullptr;
                if (binding.category && class_from_type && class_is_enum && class_get_field_from_name && field_static_get_value) {
                    void *category = class_from_type(field_get_type(binding.category));
                    const void *value = category && class_is_enum(category) ? class_get_field_from_name(category, "value__") : nullptr;
                    char *underlying = value ? type_get_name(field_get_type(value)) : nullptr;
                    const bool int32_enum = underlying && strcmp(underlying, "System.Int32") == 0;
                    if (underlying) il2cpp_free(underlying);
                    valid &= int32_enum;
                    void *it = nullptr;
                    while (int32_enum) {
                        const void *field = class_get_fields(category, &it);
                        if (!field) break;
                        const char *name = field_get_name(field);
                        if ((field_get_flags(field) & 0x0050u) != 0x0050u || !name ||
                            (strncmp(name, "Title", 5) != 0 && strncmp(name, "Sub", 3) != 0)) continue;
                        int32_t number = -1; field_static_get_value(field, &number);
                        binding.categories.insert(number);
                        if (strncmp(name,"Title",5)==0) binding.title_categories.insert(number);
                    }
                }
                if (!valid || (binding.category && binding.categories.empty())) continue;
                void *replacement = slot == 0 ? reinterpret_cast<void *>(replacement_language_font) :
                        slot == 1 ? reinterpret_cast<void *>(replacement_language_font_state<1>) :
                        slot == 2 ? reinterpret_cast<void *>(replacement_language_font_state<2>) :
                        slot == 3 ? reinterpret_cast<void *>(replacement_language_font_state<3>) :
                        slot == 4 ? reinterpret_cast<void *>(replacement_language_font_state<4>) :
                                    reinterpret_cast<void *>(replacement_language_font_state<5>);
                hook_choice_method(klass, slot == 1 ? "UpdateTMPByCurrentLang" : "UpdateTMP",
                        slot == 0 ? "LOCALIZE_LANGUAGE" : "", "System.Void", replacement, &binding.original);
            }
            g_language_font_targets.set_alive(unity_object_alive);
            char language_fonts[144];
            snprintf(language_fonts, sizeof(language_fonts), "language_font_owners regular=%d state=%d role=%d category=%d fixed=%d body=%d",
                    g_language_font_bindings[0].original != nullptr, g_language_font_bindings[1].original != nullptr,
                    g_language_font_bindings[2].original != nullptr, g_language_font_bindings[3].original != nullptr,
                    g_language_font_bindings[4].original != nullptr, g_language_font_bindings[5].original != nullptr);
            append_native_metadata("font-hooks.log", language_fonts);
        }
        size_t acquisition_counts[] = {0, 0, 0};
        std::unordered_set<void *> acquisition_pointers;
        bool acquisition_ready = class_get_methods != nullptr && method_get_name != nullptr &&
                method_get_param_count != nullptr && method_get_param != nullptr &&
                method_get_return_type != nullptr &&
                method_get_flags != nullptr &&
                type_get_name != nullptr && il2cpp_free != nullptr &&
                class_get_parent != nullptr && class_get_fields != nullptr &&
                field_get_name != nullptr && field_get_type != nullptr &&
                field_get_value != nullptr && field_set_value != nullptr;
        if (acquisition_ready) {
            const void *scenario = find_method_by_signature(story_data_class, "GetScenario", "System.String,LOCALIZE_LANGUAGE");
            uint32_t scenario_flags = 0;
            if (scenario && method_get_class && method_is_generic && class_from_type && class_is_enum &&
                class_get_field_from_name && method_get_class(scenario) == story_data_class &&
                !method_is_generic(scenario) && !(method_get_flags(scenario, &scenario_flags) & 0x0010u)) {
                void *language = class_from_type(method_get_param(scenario, 1));
                const void *value_field = language && class_is_enum(language) ?
                        class_get_field_from_name(language, "value__") : nullptr;
                char *value_name = value_field ? type_get_name(field_get_type(value_field)) : nullptr;
                char *return_name = type_get_name(method_get_return_type(scenario));
                const bool correct_type = return_name && strcmp(return_name, "StorySystem.Scenario") == 0 &&
                        value_name && strcmp(value_name, "System.Int32") == 0;
                if (value_name) il2cpp_free(value_name);
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, scenario, sizeof(pointer));
                if (correct_type && has_inline_hook_space(story_data_class, pointer)) {
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_story_scenario),
                            reinterpret_cast<void **>(&g_original_story_scenario));
                    if (g_original_story_scenario) acquisition_pointers.insert(pointer);
                }
            }
            append_native_metadata("font-state.log", g_original_story_scenario ? "story_scenario_context=1" : "story_scenario_context=0");
            auto hook_story_asset = [&](const char *name, story_asset_name_fn replacement,
                                        story_asset_name_fn *original) {
                const void *entry = find_method_by_signature(story_asset_loader_class, name, "System.String,LOCALIZE_LANGUAGE");
                uint32_t flags = 0;
                if (!entry || !method_get_class || !method_is_generic || !class_from_type || !class_is_enum ||
                    !class_get_field_from_name || method_get_class(entry) != story_asset_loader_class ||
                    method_is_generic(entry) || (method_get_flags(entry, &flags) & 0x0010u)) return;
                void *language = class_from_type(method_get_param(entry, 1));
                const void *value = language && class_is_enum(language) ? class_get_field_from_name(language, "value__") : nullptr;
                char *underlying = value ? type_get_name(field_get_type(value)) : nullptr;
                char *return_name = type_get_name(method_get_return_type(entry));
                bool valid = underlying && strcmp(underlying, "System.Int32") == 0 &&
                        return_name && strcmp(return_name, "System.String") == 0;
                if (underlying) il2cpp_free(underlying);
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr; memcpy(&pointer, entry, sizeof(pointer));
                if (!valid || acquisition_pointers.count(pointer) || !has_inline_hook_space(story_asset_loader_class, pointer)) return;
                hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement), reinterpret_cast<void **>(original));
                if (*original) acquisition_pointers.insert(pointer);
            };
            hook_story_asset("GetTellerName", replacement_story_asset_name, &g_original_story_asset_name);
            hook_story_asset("GetTellerTitle", replacement_story_asset_title, &g_original_story_asset_title);
            char story_assets[80];
            snprintf(story_assets, sizeof(story_assets), "story_asset_context name=%d title=%d",
                    g_original_story_asset_name != nullptr, g_original_story_asset_title != nullptr);
            append_native_metadata("font-state.log", story_assets);
            auto hook_collection_getter = [&](void *klass, const char *name, const char *element,
                                               bool dictionary, acquisition0_fn replacement,
                                               acquisition0_fn *original) {
                const void *entry = find_method_by_signature(klass, name, "");
                uint32_t flags = 0;
                if (!entry || !method_get_class || !method_is_generic || method_get_class(entry) != klass ||
                    method_is_generic(entry) || (method_get_flags(entry, &flags) & 0x0010u)) return;
                char *return_name = type_get_name(method_get_return_type(entry));
                const bool correct_type = limbus_text_provenance::text_collection_type(return_name, element, dictionary);
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, entry, sizeof(pointer));
                if (!correct_type || acquisition_pointers.count(pointer) || !has_inline_hook_space(klass, pointer)) return;
                hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement), reinterpret_cast<void **>(original));
                if (*original) acquisition_pointers.insert(pointer);
            };
            hook_collection_getter(g_action_event_text_class, "GetOptions", "TextData_DungeonEvents_Options", false,
                    replacement_event_options, &g_original_event_options);
            hook_collection_getter(g_abnormality_guide_class, "GetStoryList", "AbnormalityStoryStaticData", false,
                    replacement_guide_stories, &g_original_guide_stories);
            hook_collection_getter(g_abnormality_guide_class, "GetStoryDictionary", "AbnormalityStoryStaticData", true,
                    replacement_guide_dictionary, &g_original_guide_dictionary);
            char collection_hooks[100];
            snprintf(collection_hooks, sizeof(collection_hooks), "event_options_context=%d guide_list_context=%d guide_dictionary_context=%d",
                     g_original_event_options != nullptr, g_original_guide_stories != nullptr,
                     g_original_guide_dictionary != nullptr);
            append_native_metadata("font-state.log", collection_hooks);
            const void *rpg_data = find_method_by_signature(g_rpg_dialogue_class, "GetTextData", "System.Int32");
            uint32_t rpg_flags = 0;
            if (rpg_data && method_get_class && method_is_generic &&
                method_get_class(rpg_data) == g_rpg_dialogue_class && !method_is_generic(rpg_data) &&
                !(method_get_flags(rpg_data, &rpg_flags) & 0x0010u)) {
                char *return_name = type_get_name(method_get_return_type(rpg_data));
                const bool correct_type = return_name && strcmp(return_name, "RPGSystem.RpgLocDialogueText") == 0;
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, rpg_data, sizeof(pointer));
                if (correct_type && !acquisition_pointers.count(pointer) && has_inline_hook_space(g_rpg_dialogue_class, pointer)) {
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_rpg_dialogue_data),
                            reinterpret_cast<void **>(&g_original_rpg_dialogue_data));
                    if (g_original_rpg_dialogue_data) acquisition_pointers.insert(pointer);
                }
            }
            append_native_metadata("font-state.log", g_original_rpg_dialogue_data ? "rpg_dialogue_context=1" : "rpg_dialogue_context=0");
            const void *skill_level = find_method_by_signature(
                    g_skill_text_class, "GetSkillTextByGaksungLevel", "System.Int32");
            uint32_t skill_flags = 0;
            if (skill_level && method_get_class && method_is_generic &&
                method_get_class(skill_level) == g_skill_text_class && !method_is_generic(skill_level) &&
                !(method_get_flags(skill_level, &skill_flags) & 0x0010u)) {
                char *return_name = type_get_name(method_get_return_type(skill_level));
                const bool correct_type = return_name && strcmp(return_name, "TextData_SkillPerLevel") == 0;
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, skill_level, sizeof(pointer));
                if (correct_type && has_inline_hook_space(g_skill_text_class, pointer)) {
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_skill_level),
                            reinterpret_cast<void **>(&g_original_skill_level));
                    if (g_original_skill_level) acquisition_pointers.insert(pointer);
                }
            }
            append_native_metadata("font-state.log", g_original_skill_level ? "skill_level_context=1" : "skill_level_context=0");
            auto hook_text_presenter = [&](void *klass, const char *name, const char *signature, void *replacement, void **original) {
                const void *entry = find_method_by_signature(klass, name, signature);
                uint32_t flags = 0;
                if (!entry || !method_get_class || !method_is_generic || method_get_class(entry) != klass ||
                    method_is_generic(entry) || (method_get_flags(entry, &flags) & 0x0010u)) return;
                char *return_name = type_get_name(method_get_return_type(entry));
                const bool returns_void = return_name && strcmp(return_name, "System.Void") == 0;
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, entry, sizeof(pointer));
                if (!returns_void || acquisition_pointers.count(pointer) || !has_inline_hook_space(klass, pointer)) return;
                hook_limbus_owned_function(pointer, replacement, original);
                if (*original) acquisition_pointers.insert(pointer);
            };
            const void *tutorial_init = find_method_by_signature(battle_tutorial_class,
                    "InitTutorialUI", "TUTORIAL_STAGE,BattleCamManager");
            void *tutorial_stage = tutorial_init && class_from_type && method_get_param ?
                    class_from_type(method_get_param(tutorial_init, 0)) : nullptr;
            if (tutorial_stage && class_is_enum && class_is_enum(tutorial_stage) &&
                    choice_field(tutorial_stage, "value__", "System.Int32")) {
                hook_text_presenter(battle_tutorial_class, "InitTutorialUI", "TUTORIAL_STAGE,BattleCamManager",
                        reinterpret_cast<void *>(replacement_tutorial_init), reinterpret_cast<void **>(&g_original_tutorial_init));
            }
            append_native_metadata("font-state.log", g_original_tutorial_init ?
                    "tutorial_init_preflight=1" : "tutorial_init_preflight=0");
            auto hook_ui_loader = [&](void *klass, ui_loader_fn replacement, ui_loader_fn *original) {
                hook_text_presenter(klass, "SetText", "", reinterpret_cast<void *>(replacement), reinterpret_cast<void **>(original));
            };
            hook_ui_loader(ui_loader_class, replacement_ui_loader, &g_original_ui_loader);
            hook_ui_loader(ui_parameter_loader_class, replacement_ui_parameter_loader, &g_original_ui_parameter_loader);
            if (choice_field(tutorial_loader_class, "key", "System.String"))
                hook_ui_loader(tutorial_loader_class, replacement_tutorial_loader, &g_original_tutorial_loader);
            char ui_loaders[80];
            snprintf(ui_loaders, sizeof(ui_loaders), "ui_loader=%d ui_parameter_loader=%d",
                     g_original_ui_loader != nullptr, g_original_ui_parameter_loader != nullptr);
            append_native_metadata("font-state.log", ui_loaders);
            append_native_metadata("font-state.log", g_original_tutorial_loader ? "tutorial_loader=1" : "tutorial_loader=0");
            g_start_tutorial.target = choice_field(g_start_tutorial.owner_class, "tmp_description", "TMPro.TextMeshProUGUI");
            g_start_tutorial.key = choice_field(g_start_tutorial.data_class, "<DescriptionKey>k__BackingField", "System.String");
            g_start_tutorial.from_tutorial = choice_field(g_start_tutorial.data_class, "<IsFromTutorial>k__BackingField", "System.Boolean");
            if (g_start_tutorial.target && g_start_tutorial.key && g_start_tutorial.from_tutorial &&
                    g_tmp_get_text_info && g_tmp_set_text_info && g_original_tmp_set_text) {
                hook_text_presenter(g_start_tutorial.owner_class, "SetText", "StartTutorial.StartTutorialDescriptionTextData",
                        reinterpret_cast<void *>(replacement_start_tutorial_text), reinterpret_cast<void **>(&g_original_start_tutorial_text));
                const void *position_method = find_method_by_signature(g_start_tutorial.owner_class, "SetTextAndPosition",
                        "StartTutorial.StartTutorialDescriptionTextData,UnityEngine.Vector3");
                auto value_size = resolver.resolve<int32_t (*)(void *, uint32_t *)>("il2cpp_class_value_size");
                auto is_value_type = resolver.resolve<bool (*)(void *)>("il2cpp_class_is_valuetype");
                auto field_offset = resolver.resolve<size_t (*)(const void *)>("il2cpp_field_get_offset");
                void *vector = position_method && class_from_type ? class_from_type(method_get_param(position_method, 1)) : nullptr;
                const void *x = choice_field(vector, "x", "System.Single"), *y = choice_field(vector, "y", "System.Single"),
                           *z = choice_field(vector, "z", "System.Single");
                uint32_t alignment = 0;
                if (vector && value_size && is_value_type && field_offset && x && y && z && is_value_type(vector) &&
                        value_size(vector, &alignment) == sizeof(TutorialPosition) && alignment == alignof(TutorialPosition) &&
                        field_offset(y) == field_offset(x) + sizeof(float) && field_offset(z) == field_offset(y) + sizeof(float)) {
                    hook_text_presenter(g_start_tutorial.owner_class, "SetTextAndPosition",
                            "StartTutorial.StartTutorialDescriptionTextData,UnityEngine.Vector3",
                            reinterpret_cast<void *>(replacement_start_tutorial_position), reinterpret_cast<void **>(&g_original_start_tutorial_position));
                }
            }
            char tutorial_bindings[100];
            snprintf(tutorial_bindings, sizeof(tutorial_bindings), "start_tutorial_bindings text=%d position=%d",
                     g_original_start_tutorial_text != nullptr, g_original_start_tutorial_position != nullptr);
            append_native_metadata("font-state.log", tutorial_bindings);
            const auto lyrics=find_method_by_signature(lyrics_table_class,"GetLyricsData",
                    "System.String,System.Int32,System.Int32&");
            uint32_t lyrics_flags=0;
            if(lyrics && method_get_class && method_is_generic && !method_is_generic(lyrics) &&
               method_get_class(lyrics)==lyrics_table_class && !(method_get_flags(lyrics,&lyrics_flags)&0x0010u)) {
                char *result=type_get_name(method_get_return_type(lyrics));
                const bool string_result=result&&!strcmp(result,"System.String");
                if(result)il2cpp_free(result);
                void *pointer=nullptr;
                memcpy(&pointer,lyrics,sizeof(pointer));
                if(string_result&&pointer&&!acquisition_pointers.count(pointer)&&has_inline_hook_space(lyrics_table_class,pointer)){
                    hook_limbus_owned_function(pointer,reinterpret_cast<void *>(replacement_lyrics_lookup),
                            reinterpret_cast<void **>(&g_original_lyrics_lookup));
                    if(g_original_lyrics_lookup)acquisition_pointers.insert(pointer);
                }
            }
            append_native_metadata("font-state.log",g_original_lyrics_lookup?"lyrics_lookup=1":"lyrics_lookup=0");
            const void *implicit_method = find_method_by_signature(
                    ui_text_data_class, "op_Implicit", "TextData_UI");
            uint32_t implicit_flags = 0;
            if (implicit_method && method_get_class && method_is_generic &&
                method_get_class(implicit_method) == ui_text_data_class &&
                !method_is_generic(implicit_method) &&
                (method_get_flags(implicit_method, &implicit_flags) & 0x0010u)) {
                char *return_name = type_get_name(method_get_return_type(implicit_method));
                const bool returns_string = return_name && strcmp(return_name, "System.String") == 0;
                if (return_name) il2cpp_free(return_name);
                void *pointer = nullptr;
                memcpy(&pointer, implicit_method, sizeof(pointer));
                if (returns_string && has_inline_hook_space(ui_text_data_class, pointer)) {
                    hook_limbus_owned_function(pointer, reinterpret_cast<void *>(replacement_ui_text_implicit),
                            reinterpret_cast<void **>(&g_original_ui_text_implicit));
                    if (g_original_ui_text_implicit) acquisition_pointers.insert(pointer);
                }
            }
            append_native_metadata("font-state.log", g_original_ui_text_implicit ?
                    "ui_text_implicit=1" : "ui_text_implicit=0");
            append_native_metadata("font-state.log", g_tutorial_model_lookup.get_data ?
                    "tutorial_model_lookup=1" : "tutorial_model_lookup=0");
            for (const AcquisitionTarget &target : acquisition_targets) {
                void *iterator = nullptr;
                const void *method = nullptr;
                while (target.klass != nullptr &&
                       (method = class_get_methods(target.klass, &iterator)) != nullptr) {
                    const char *method_name = method_get_name(method);
                    if (method_name == nullptr ||
                        (strncmp(method_name, "Get", 3) != 0 &&
                         strncmp(method_name, "get_", 4) != 0)) {
                        continue;
                    }
                    char *return_name = type_get_name(method_get_return_type(method));
                    bool returns_string = return_name != nullptr &&
                            strcmp(return_name, "System.String") == 0;
                    if (return_name != nullptr) il2cpp_free(return_name);
                    uint32_t parameter_count = method_get_param_count(method);
                    // Zero-argument methods can format too (for example, stripping
                    // title newlines). Select by return type, instance ABI and safe
                    // body size, not by a page/class whitelist or argument count > 0.
                    // Static methods lack `this` and cannot use these wrappers.
                    uint32_t implementation_flags = 0;
                    bool selected_formatter = parameter_count <= 2 &&
                            (method_get_flags(method, &implementation_flags) & 0x0010u) == 0;
                    for (uint32_t arg = 0; selected_formatter && arg < parameter_count; ++arg) {
                        char *parameter_type = type_get_name(method_get_param(method, arg));
                        bool compatible = limbus_text_provenance::is_gp_formatter_parameter(parameter_type);
                        if (!compatible) {
                            LT_LOGW("Skip unsupported formatter ABI class=%s method=%s argument=%s",
                                    target.name.c_str(), method_name,
                                    parameter_type == nullptr ? "unknown" : parameter_type);
                        }
                        if (parameter_type != nullptr) il2cpp_free(parameter_type);
                        selected_formatter = compatible;
                    }
                    // The spacing check below still rejects adjacent 4-8 byte
                    // getters; those keep the final TMP/UI exact-match fallback.
                    if (!returns_string || !selected_formatter) continue;
                    void *pointer = nullptr;
                    memcpy(&pointer, method, sizeof(pointer));
                    if (pointer == nullptr || acquisition_pointers.count(pointer) != 0 ||
                        acquisition_counts[parameter_count] >= kAcquisitionSlots) {
                        continue;
                    }
                    if (!has_inline_hook_space(target.klass, pointer)) {
                        LT_LOGW("Skip unsafe adjacent text formatter class=%s method=%s pointer=%p",
                                target.name.c_str(), method_name, pointer);
                        continue;
                    }
                    size_t slot = acquisition_counts[parameter_count];
                    if (parameter_count == 0) {
                        hook_limbus_owned_function(pointer,
                                reinterpret_cast<void *>(kAcquisition0Replacements[slot]),
                                reinterpret_cast<void **>(&g_acquisition0[slot]));
                        if (g_acquisition0[slot] == nullptr) continue;
                    } else if (parameter_count == 1) {
                        hook_limbus_owned_function(pointer,
                                reinterpret_cast<void *>(kAcquisition1Replacements[slot]),
                                reinterpret_cast<void **>(&g_acquisition1[slot]));
                        if (g_acquisition1[slot] == nullptr) continue;
                    } else {
                        hook_limbus_owned_function(pointer,
                                reinterpret_cast<void *>(kAcquisition2Replacements[slot]),
                                reinterpret_cast<void **>(&g_acquisition2[slot]));
                        if (g_acquisition2[slot] == nullptr) continue;
                    }
                    acquisition_pointers.insert(pointer);
                    acquisition_counts[parameter_count]++;
                    LT_LOGI("Text acquisition hook class=%s method=%s argc=%u pointer=%p",
                            target.name.c_str(), method_name, parameter_count, pointer);
                }
            }
        }
        g_hook_installed = core_setter_hooked || g_original_tmp_parse_input != nullptr ||
                g_original_tmp_set_text_one != nullptr || g_original_tmp_set_text_string != nullptr;
        LT_LOGI("TMP translation hook installed=%d setter=%p/%p SetText1=%p/%p SetText2=%p/%p",
                g_hook_installed, tmp_pointer, reinterpret_cast<void *>(g_original_tmp_set_text),
                set_text_one_pointer, reinterpret_cast<void *>(g_original_tmp_set_text_one),
                set_text_string_pointer, reinterpret_cast<void *>(g_original_tmp_set_text_string));
        LT_LOGI("UI.Text translation hook setter=%p/%p",
                ui_pointer, reinterpret_cast<void *>(g_original_ui_set_text));
        char language_status[96];
        snprintf(language_status, sizeof(language_status), "language_metadata_valid=%d/%d",
                 option_language_valid, global_language_valid);
        append_native_metadata("font-state.log", language_status);
        LT_LOGI("Text acquisition hooks installed argc0=%zu argc1=%zu argc2=%zu ready=%d",
                acquisition_counts[0], acquisition_counts[1], acquisition_counts[2],
                acquisition_ready);
    } else if (!hook_ready) {
        LT_LOGW("TMP translation hook prerequisites missing text=%p setFont=%p createTmp=%p"
                " createDynamic=%p language=%p/%p strings=%p/%p/%p invoke=%p",
                tmp_pointer, tmp_set_font_pointer, create_tmp_font_pointer,
                create_dynamic_font_pointer, get_language_pointer, get_global_language_pointer,
                reinterpret_cast<void *>(string_length),
                reinterpret_cast<void *>(string_chars), reinterpret_cast<void *>(string_new_utf16),
                reinterpret_cast<void *>(runtime_invoke));
    }
    return tmp_method != nullptr && tmp_pointer != nullptr;
}

void *replacement_il2cpp_init(const char *domain_name) {
    pthread_mutex_lock(&g_lock);
    const auto original = g_original_il2cpp_init;
    const auto resolver = g_il2cpp_symbols;
    pthread_mutex_unlock(&g_lock);
    void *domain = nullptr;
    { NativeStartupTiming timing("engine_domain"); domain = original(domain_name); }
    g_unity_init_thread = pthread_self();
    bool resolved = false;
    { NativeStartupTiming timing("translation_hooks"); resolved = resolver.ready() && report_il2cpp_resolver(resolver, true); }
    if (resolver.ready()) { NativeStartupTiming timing("automation_metadata"); limbus_automation::initialize(resolver); }
    if (resolver.ready()) { NativeStartupTiming timing("mod_metadata"); limbus_mods::initialize(resolver); }
    pthread_mutex_lock(&g_lock);
    g_resolver_reported = resolved;
    write_runtime_receipt((g_index.empty() && !g_live_resources) ? "no_index"
            : (resolved && g_hook_installed ? "hooks_installed" : "hook_setup_incomplete"));
    pthread_mutex_unlock(&g_lock);
    LT_LOGI("IL2CPP init boundary domain=%p translationReady=%d resolver=loaded-handle", domain, resolved);
    return domain;
}

void *complete_il2cpp_lookup(void *handle, const char *name, void *resolved) {
    if (name != nullptr && strcmp(name, "il2cpp_init") == 0 && resolved != nullptr &&
        resolved != reinterpret_cast<void *>(replacement_il2cpp_init)) {
        pthread_mutex_lock(&g_lock);
        const bool bound = g_il2cpp_symbols.bind(handle, resolved, g_original_unity_dlsym, locate_runtime_symbol);
        if (bound) g_original_il2cpp_init = reinterpret_cast<il2cpp_init_fn>(resolved);
        pthread_mutex_unlock(&g_lock);
        if (bound) {
            LT_LOGI("Unity requested il2cpp_init original=%p resolver=loaded-handle", resolved);
            return reinterpret_cast<void *>(replacement_il2cpp_init);
        }
        LT_LOGW("Reject il2cpp_init from an unverified or different module");
    }
    return resolved;
}

void *replacement_unity_dlsym(void *handle, const char *name) {
    return complete_il2cpp_lookup(handle,name,g_original_unity_dlsym(handle,name));
}

#if defined(__aarch64__)
limbus_loader::Lookup g_original_loader_dlsym=nullptr;
void *replacement_loader_dlsym(void *handle,const char *name,const void *caller) {
    const auto original=__atomic_load_n(&g_original_loader_dlsym,__ATOMIC_ACQUIRE);
    return complete_il2cpp_lookup(handle,name,original(handle,name,caller));
}
#endif

bool install_global_dlsym_lifecycle_hook() {
    static std::mutex lifecycle_lock;
    const std::lock_guard<std::mutex> serialized(lifecycle_lock);
    pthread_mutex_lock(&g_lock);
    if (g_probe_started) {
        pthread_mutex_unlock(&g_lock);
        return true;
    }
    pthread_mutex_unlock(&g_lock);
    void *target = dlsym(RTLD_DEFAULT, "dlsym");
    if (target == nullptr) return false;
    bool imported=false;
#if defined(__aarch64__)
    auto loader_import = limbus_loader::resolve_dlsym_import(target);
    if (loader_import.status == limbus_loader::ImportStatus::ready) {
        g_original_unity_dlsym=reinterpret_cast<dlsym_fn>(target);
        imported=A64ReplaceImport(loader_import.slot,loader_import.original,
                reinterpret_cast<void *>(replacement_loader_dlsym),
                reinterpret_cast<void **>(&g_original_loader_dlsym))!=0;
        if(!imported) {
            g_original_unity_dlsym=nullptr;
            loader_import.status=limbus_loader::ImportStatus::replace_failed;
        }
    }
    if (!imported) {
        A64HookMetrics metrics{}; A64ReadHookMetrics(&metrics);
        char line[192];
        snprintf(line,sizeof(line),"pid=%d phase=lifecycle_import status=%s reason=%d errno=%d",
                getpid(),limbus_loader::status_name(loader_import.status),
                loader_import.status==limbus_loader::ImportStatus::replace_failed?metrics.failure:0,
                loader_import.status==limbus_loader::ImportStatus::replace_failed?metrics.error:0);
        append_native_metadata("startup-timing.log",line);
    }
#endif
    if(!imported)hook_limbus_owned_function(target, reinterpret_cast<void *>(replacement_unity_dlsym),
                   reinterpret_cast<void **>(&g_original_unity_dlsym));
    if (g_original_unity_dlsym == nullptr) {
        LT_LOGW("Unable to hook dlsym lifecycle target=%p", target);
#if defined(__aarch64__)
        A64HookMetrics metrics{}; A64ReadHookMetrics(&metrics);
        char line[256];
        snprintf(line, sizeof(line), "pid=%d phase=lifecycle_failure reason=%d errno=%d maps=%llu pages=%llu reused=%llu candidates=%llu attempts=%llu returned=%llx", getpid(),
                metrics.failure, metrics.error, (unsigned long long)metrics.map_count,
                (unsigned long long)metrics.relay_pages,(unsigned long long)metrics.reused_slots,
                (unsigned long long)metrics.candidates,(unsigned long long)metrics.attempts,
                (unsigned long long)metrics.last_mapping);
        append_native_metadata("startup-timing.log", line);
        LT_LOGW("%s", line);
#endif
        pthread_mutex_lock(&g_lock);
        write_runtime_receipt("hooks_failed");
        pthread_mutex_unlock(&g_lock);
        return false;
    }
    pthread_mutex_lock(&g_lock);
    g_probe_started = true;
    const char *real_lib_dir = getenv("V_LIMBUS_REAL_LIB_DIR");
    if (real_lib_dir != nullptr) {
        snprintf(g_il2cpp_path, sizeof(g_il2cpp_path), "%s/libil2cpp.so", real_lib_dir);
    }
    pthread_mutex_unlock(&g_lock);
    char route[96];snprintf(route,sizeof(route),"pid=%d phase=lifecycle route=%s",getpid(),imported?"loader_import":"inline");
    append_native_metadata("startup-timing.log",route);
    LT_LOGI("Hooked dlsym lifecycle target=%p trampoline=%p",
            target, reinterpret_cast<void *>(g_original_unity_dlsym));
    return true;
}

}  // namespace

#include "LimbusLiveFonts.inc"

void record_limbus_integrity_diagnostic(bool protection, bool accepted) {
    char event[100];
    snprintf(event, sizeof(event), "scope=%s owned_changes_only=%d", protection ? "protection" : "il2cpp", accepted);
    append_native_metadata("integrity-state.log", event);
}

void record_limbus_integrity_detail(const char *detail) {
    append_native_metadata("integrity-state.log", detail);
}

void configure_limbus_translation_runtime(const char *active_index_pointer, bool live_resources) {
    if (active_index_pointer == nullptr || active_index_pointer[0] != '/') {
        LT_LOGW("Reject invalid active index pointer");
        return;
    }
    NativeStartupTiming timing("translation_prepare");
    pthread_mutex_lock(&g_lock);
    snprintf(g_active_pointer, sizeof(g_active_pointer), "%s", active_index_pointer);
    g_configured = true;
    g_resolver_reported = false;
    g_probe_started = false;
    g_il2cpp_path[0] = 0;
    g_font_catalogue.clear();
    g_index.clear();
    g_contextual_index.clear();
    g_terms.clear();
    g_model_fields.clear();
    g_index_mapping.reset();
    g_live_mapping.reset();
    g_package_line_breaks.clear();
    g_term_trie.clear();
    bool loaded = false;
    { NativeStartupTiming index_timing("translation_index"); loaded = load_active_index(); }
    {
        std::string trace_path(g_active_pointer);
        const auto slash = trace_path.rfind('/');
        if (slash != std::string::npos) {
            trace_path.resize(slash + 1);
            trace_path += "termination-" + std::to_string(getpid()) + ".log";
            limbus_termination::trace.open(trace_path.c_str());
            const auto network_path = trace_path.substr(0, trace_path.rfind('/') + 1) + "network-state.log";
            limbus_network::trace.open(network_path.c_str());
        }
    }
    g_live_resources = false;
    g_resource_bridge_method = nullptr;
    g_skill_proof_bridge_method = nullptr;
    g_fresh_skill_merge_bridge_method = nullptr;
    g_notice_bridge_method = nullptr;
    g_language_observer_method = nullptr;
    g_observed_language.store(INT32_MIN);
    if (live_resources) {
        LimbusResourceJniScope jni;
        if (jni.valid()) g_resource_bridge_method = jni.env->GetStaticMethodID(nativeEngineClass,
                "translateLimbusResource", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
        { NativeStartupTiming catalogue_timing("translation_catalogue");
          g_live_resources = jni.valid() && g_resource_bridge_method && load_live_font_catalogue(); }
        if (jni.valid()) {
            g_skill_proof_bridge_method = jni.env->GetStaticMethodID(nativeEngineClass,
                    "proveLimbusSkillOriginal", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            if (!jni.env->ExceptionCheck()) g_fresh_skill_merge_bridge_method = jni.env->GetStaticMethodID(nativeEngineClass,
                    "isFreshLimbusSkillMerge", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z");
            if (jni.env->ExceptionCheck()) jni.env->ExceptionClear();
            g_notice_bridge_method = jni.env->GetStaticMethodID(nativeEngineClass,
                    "translateLimbusNotice", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            if (jni.env->ExceptionCheck()) jni.env->ExceptionClear();
            g_language_observer_method = jni.env->GetStaticMethodID(nativeEngineClass,
                    "observeLimbusTextLanguage", "(Ljava/lang/String;)V");
            if (jni.env->ExceptionCheck()) jni.env->ExceptionClear();
        }
    }
    if (g_index_mapping) g_index_mapping->release_scan_pages();
    if (g_live_mapping) g_live_mapping->release_scan_pages();
    write_runtime_receipt((loaded || g_live_resources) ? "index_loaded" : "no_index");
    pthread_mutex_unlock(&g_lock);
}

void activate_limbus_translation_lifecycle_hook() {
    if (!g_configured) return;
    install_global_dlsym_lifecycle_hook();
}

void on_limbus_translation_library_loaded(const char *name, void *handle) {
    if (handle != nullptr) probe_limbus_translation_runtime(name);
}

void probe_limbus_translation_runtime(const char *library_path) {
    if (!g_configured || library_path == nullptr || library_path[0] != '/' ||
        strstr(library_path, "libil2cpp.so") == nullptr) return;
    pthread_mutex_lock(&g_lock);
    snprintf(g_il2cpp_path, sizeof(g_il2cpp_path), "%s", library_path);
    pthread_mutex_unlock(&g_lock);
}
