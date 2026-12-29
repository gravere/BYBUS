#ifndef LIMBUS_TRANSLATION_RUNTIME_H
#define LIMBUS_TRANSLATION_RUNTIME_H

void configure_limbus_translation_runtime(const char *active_index_pointer, bool live_resources);
void activate_limbus_translation_lifecycle_hook();
bool update_limbus_font_selection(bool changed);
void on_limbus_translation_library_loaded(const char *name, void *handle);
void probe_limbus_translation_runtime(const char *library_path);
void record_limbus_integrity_diagnostic(bool protection, bool accepted);
void record_limbus_integrity_detail(const char *detail);

#endif
