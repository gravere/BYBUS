"""Emit the actual runtime functions for the portable IL2CPP boundary regression test."""
import pathlib
import sys

root = pathlib.Path(__file__).resolve().parents[1]
source = (root / "third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTranslationRuntime.cpp").read_text(encoding="utf-8")
pieces = []
for signature in ("bool remember_translated_text(", "void *translate_managed_string(", "bool is_translated_managed_string("):
    start = source.index(signature)
    end = source.index("\n}", start) + 2
    pieces.append(source[start:end])
output = pathlib.Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)
start = source.index("acquisition0_fn g_original_ui_text_implicit =")
end = source.index("\ntypedef void (*ui_loader_fn)", start)
conversion = source[start:end]
start = source.index("std::unordered_map<void *, const void *> g_localized_validators;")
# Only this validator belongs to the UI conversion fixture. Adjacent native
# helpers (e.g. JNI voice resources) have independent dependencies and tests.
end = source.index("\n}", source.index("bool missing_localized_model(", start)) + 2
(output / "runtime-ui-conversion-under-test.inc").write_text(source[start:end] + conversion, encoding="utf-8")
start = source.index("    if (!story_dialog && object_context.empty() && !stable_id.empty()) {")
end = source.index("\n    for (void *klass = g_object_get_class(instance);", start)
(output / "runtime-model-scope-call.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("        auto has_inline_hook_space =")
end = source.index("        std::unordered_map<void *, std::pair<int, size_t>> table_addresses;", start)
(output / "runtime-core-text-binding.inc").write_text(source[start:end], encoding="utf-8")
(output / "runtime-translation-under-test.inc").write_text("\n\n".join(pieces), encoding="utf-8")
start = source.index("void replacement_tmp_parse_input(")
end = source.index("\n}", start) + 2
(output / "runtime-parse-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("struct TmpLineMetrics {")
end = source.index("\nvoid save_ui_layout_state(", start)
(output / "runtime-line-metrics-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("limbus_managed::Registry<limbus_text_provenance::LayoutOverride<int32_t>> g_counter_layout_states")
end = source.index("\nstruct MirrorConfirmTextBinding", start)
(output / "runtime-counter-layout-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("struct StartTutorialBinding {")
end = source.index("\nvoid prepare_notice_body(void *target) {", start)
(output / "runtime-start-tutorial-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("            auto hook_text_presenter =")
end = source.index("            auto hook_ui_loader =", start)
presenter_binding = source[start:end]
(output / "runtime-battle-tutorial-binding.inc").write_text(presenter_binding, encoding="utf-8")
# The earlier first-battle presenter fixture has no battle-stage enum dependency.
presenter_binding = presenter_binding[:presenter_binding.index("            const void *tutorial_init =")]
start = source.index("            g_start_tutorial.target = choice_field(")
# The following independent lyrics binding is not part of the tutorial presenter.
end = source.index('            append_native_metadata("font-state.log", tutorial_bindings);', start)
end = source.index("\n", end)
(output / "runtime-start-tutorial-binding.inc").write_text(presenter_binding + source[start:end], encoding="utf-8")
start = source.index("        if (!g_start_tutorial.owner_class)")
end = source.index("        if (ui_text_data_class == nullptr)", start)
(output / "runtime-start-tutorial-classes.inc").write_text(source[start:end], encoding="utf-8")
catalogue = []
for signature in ("bool utf8_to_utf16(", "bool is_usable_display_text(", "bool is_display_string_field(",
                  "void rebuild_package_line_break_index(",
                  "bool read_exact(", "bool read_u32(", "bool read_string(", "bool load_live_font_catalogue("):
    start = source.index(signature)
    end = source.index("\n}", start) + 2
    catalogue.append(source[start:end])
(output / "runtime-live-catalogue-under-test.inc").write_text("\n\n".join(catalogue), encoding="utf-8")
start = source.index("bool read_flow_text(")
end = source.index("\n// Observation only:", start)
(output / "runtime-flow-under-test.inc").write_text(source[start:end], encoding="utf-8")
notice = []
start = source.index("struct NoticeTextState {")
end = source.index("void prepare_notice_body(void *target);", start)
(output / "runtime-notice-state.inc").write_text(source[start:end], encoding="utf-8")
for signature in ("bool is_notice_text(", "void prepare_notice_body(void *target) {", "void reflow_notice_body(",
                  "void *translate_notice_component(void *target, void *source) {", "template<size_t Slot>\nvoid replacement_notice_extra(", "void replacement_notice_set_data("):
    start = source.index(signature)
    end = source.index("\n}", start) + 2
    notice.append(source[start:end])
(output / "runtime-notice-under-test.inc").write_text("\n\n".join(notice), encoding="utf-8")
start = source.index("bool retain_tmp_material(")
end = source.index("\nvoid replacement_tmp_set_shared_material(", start)
(output / "runtime-material-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("bool capture_tmp_component_state(")
end = source.index("\nbool find_tmp_component_state(", start)
(output / "runtime-style-capture-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("void restore_passive_width(void *heading,void *target) {")
end = source.index("\nvoid fit_passive_width(void *box,void *heading,void *target) {", start)
(output / "runtime-passive-restore-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("thread_local void *g_inline_material_target =")
end = source.index("\nvoid restore_fixed_label_size(", start)
(output / "runtime-inline-material-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("void *prepare_tmp_text(", source.index("void *apply_tmp_component_layout_markup("))
end = source.index("\nvoid replacement_tmp_set_font(", start)
(output / "runtime-prepare-text-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("template<size_t Slot>\nvoid *replacement_ruby_format(")
end = source.index("\nvoid apply_translated_ui_style(", start)
(output / "runtime-ruby-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("template<class Format>\nvoid *carry_rich_text_provenance(")
end = source.index("\ntemplate<size_t Slot>\nvoid *replacement_ruby_format(", start)
(output / "runtime-rich-text-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("limbus_managed::Ref load_bundled_ui_font(")
end = source.index("\nbool is_unity_main_thread() {", start)
(output / "runtime-legacy-font-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("bool is_unity_main_thread() {")
end = source.index("bool invoke_float_getter(", start)
(output / "runtime-font-init-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("bool has_interactive_text_owner(")
end = source.index("\n}", start) + 2
(output / "runtime-interactive-owner-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("bool read_tmp_wrapping(")
end = source.index("\nstruct ComponentRect {", start)
(output / "runtime-wrapping-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("void restore_fixed_label_size(")
end = source.index("\nstruct TextRowBinding {", start)
(output / "runtime-label-restore-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = end + 1
end = source.index("\nvoid restore_tmp_component_state(", start)
(output / "runtime-text-row-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("float read_tmp_layout_size(")
end = source.index("\nvoid *apply_tmp_component_layout_markup(", start)
layout = source[start:end]
# Passive box geometry has a separate owner/width fixture. The shared-label
# fixture models only the TMP/announcer rows, not the game's passive box tree.
passive_start = layout.index("extern thread_local bool g_fitting_fixed_label;")
passive_end = layout.index("bool layout_announcer_detail(", passive_start)
layout = layout[:passive_start] + layout[passive_end:]
(output / "runtime-layout-under-test.inc").write_text(layout, encoding="utf-8")
start = source.index("void *apply_tmp_component_layout_markup(")
end = source.index("\n}", start) + 2
(output / "runtime-title-layout-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("void apply_translated_ui_style(")
end = source.index("\nvoid *prepare_ui_text(", start)
(output / "runtime-ui-layout-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("void replacement_tmp_set_font(")
end = source.index("\nvoid finalize_tmp_text(", start)
(output / "runtime-font-refresh-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("limbus_managed::Registry<bool> g_language_font_targets(")
end = source.index("\nlimbus_managed::Registry<limbus_text_provenance::LayoutOverride<int32_t>> g_counter_layout_states", start)
(output / "runtime-language-font-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("struct LocalizedLayoutBinding {")
end = source.index("\nlimbus_managed::Registry<bool> g_language_font_targets(", start)
(output / "runtime-localized-layout-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("struct LocalizedTableHook {")
end = source.index("\nvoid *finish_formatted_translation(", start)
(output / "runtime-localized-table-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("    auto diagnostic_method =")
end = source.index("    const void *material_keyword_method =", start)
(output / "runtime-method-binding-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("        g_text_relative_bounds_info = diagnostic_method(")
end = source.index(";", start) + 1
(output / "runtime-material-bounds-binding-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("        if (!custom_localize_class)")
end = source.index("\n", start)
(output / "runtime-custom-class-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("thread_local unsigned g_localization_load_depth =")
end = source.index("\nthread_local bool g_startup_localization_recovering", start)
(output / "runtime-localization-scope.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("template<size_t Slot>\nvoid replacement_localization_load(")
end = source.index("\ntypedef void *(*acquisition1_fn)", start)
(output / "runtime-loading-boundaries-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("typedef void (*ui_loader_fn)")
end = source.index("\nvoid replacement_ui_loader(", start)
(output / "runtime-story-assets-under-test.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("limbus_terms::Trie g_term_trie;")
end = source.index("\nbool g_configured", start)
pieces = [source[start:end]]
for signature in ("bool contains_japanese_kana(", "void rebuild_term_trie(", "bool translate_embedded_terms("):
    start = source.index(signature)
    end = source.index("\n}", start) + 2
    pieces.append(source[start:end])
(output / "runtime-terms-under-test.inc").write_text("\n\n".join(pieces), encoding="utf-8")

vm_source = (root / "third_party/virtualapp-upstream/lib/src/main/jni/Foundation/VMHook.cpp").read_text(encoding="utf-8")
pieces = []
for signature in ("static bool startsWith(", "static bool isLimbusFindClassFallbackTarget(", "static jclass new_limbus_FindClass("):
    start = vm_source.index(signature)
    end = vm_source.index("\n}", start) + 2
    pieces.append(vm_source[start:end])
(output / "runtime-findclass-under-test.inc").write_text("\n\n".join(pieces), encoding="utf-8")

start = source.index("// The shared combat SkillAndCoinUI binding above is NOT the passive heading.")
end = source.index("            struct DescriptionOwner {", start)
(output / "runtime-ego-passive-binding.inc").write_text(source[start:end], encoding="utf-8")
start = source.index("bool ego_passive_heading_observation_enabled() {")
end = source.index("\nfloat read_tmp_layout_size(", start)
(output / "runtime-ego-passive-heading.inc").write_text(source[start:end], encoding="utf-8")
