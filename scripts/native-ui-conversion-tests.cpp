#include <atomic>
#include <cassert>
#include <cstdio>
#include <string>
#include <vector>
#include <unordered_map>
using acquisition0_fn = void *(*)(void *, const void *);
int record, sentinel, localized, method_token, missing_record, bound_class, other_class, valid_method;
int preparations=0, translations=0, calls=0;
bool returns_null=false;
void *get_class(void *p) { return p==&record||p==&missing_record?&bound_class:&other_class; }
void *invoke(const void *method,void *p,void **args,void **exception) {
    assert(method==&valid_method&&!args&&!*exception);static bool valid;valid=p==&record;return &valid;
}
void *unbox(void *p) { return p; }
auto g_object_get_class=get_class;
auto g_runtime_invoke=invoke;
auto g_object_unbox=unbox;
void append_native_metadata(const char *,const char *) {}
void translate_object_graph(void *data,std::vector<std::string> *fields) {
    assert(data==&record); ++preparations; fields->push_back("translated");
}
void *finish_formatted_translation(void *result,const std::vector<std::string> &fields) {
    assert(result==&record&&fields.size()==1); ++translations; return &localized;
}
#include "runtime-ui-conversion-under-test.inc"
void *original(void *data,const void *method) {
    assert(method==&method_token); ++calls;
    return data&&data!=&missing_record?data:returns_null?nullptr:&sentinel;
}
int main() {
    g_original_ui_text_implicit=original;
    g_localized_validators.emplace(&bound_class,&valid_method);
    assert(!missing_localized_model(&sentinel)); // Unrelated classes are untouched.
    // Missing optional records keep the game's sentinel identity/value, even
    // when that same word exists in the user's translation package.
    assert(replacement_ui_text_implicit(nullptr,&method_token)==&sentinel);
    returns_null=true;
    assert(replacement_ui_text_implicit(nullptr,&method_token)==nullptr);
    assert(preparations==0&&translations==0&&calls==2);
    returns_null=false;
    assert(replacement_ui_text_implicit(&missing_record,&method_token)==&sentinel);
    assert(preparations==0&&translations==0&&calls==3);
    assert(replacement_ui_text_implicit(&record,&method_token)==&localized);
    assert(preparations==1&&translations==1&&calls==4);
    puts("UI conversion: missing sentinels and null preserved; actual records translated");
}
