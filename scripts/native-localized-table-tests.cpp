#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusManagedState.h"
#include <cassert>
#include <cstdio>
#include <mutex>
#include <unordered_set>
#include <vector>
#include <atomic>
bool g_live_resources = false;
bool main_thread=true;
bool is_unity_main_thread() { return main_thread; }
std::unordered_map<int32_t, const char *> g_language_codes;
void append_native_metadata(const char *,const char *) {}
void *retain_failure=nullptr;
void *keep(void *p,bool) {return p==retain_failure?nullptr:p;}
void *target(void *p) {return p;}
void release(void *) {}
limbus_managed::GcApi g_gc{keep,keep,target,release};
std::mutex g_font_state_lock;
#define pthread_mutex_lock(p) (p)->lock()
#define pthread_mutex_unlock(p) (p)->unlock()
int table_class,unrelated_class,model_class,list_class,count_method,item_method,method_identity,key_identity;
int first_field, second_field, load_list_method, dataset_class, instance_field;
int lookup_method, tutorial_list_method, ui_lookup_method, railway_lookup_method;
std::unordered_map<std::string, std::string> g_model_fields;
void *g_buf_text_class=nullptr,*g_battle_keyword_text_class=nullptr,*g_skill_tag_text_class=nullptr;
void *g_buff_ability_text_class=nullptr,*g_railway_buff_text_class=nullptr,*g_start_buff_text_class=nullptr;
void *g_gift_category_text_class=nullptr,*g_character_text_class=nullptr,*g_scenario_model_text_class=nullptr;
std::string localized_model_context(void *,const std::string &);
void *new_managed_string(const std::string &) { return &key_identity; }
struct Object {void *klass; int32_t translations=0;};
Object table{&table_class},other{&unrelated_class},a{&model_class},b{&model_class};
Object c{&model_class},d{&model_class};
struct List : Object {std::vector<Object *> models;};
List list{{&list_class}, {&a,&b}};
List loaded{{&list_class}, {&c,&d}};
struct Dataset : Object {Object *first;Object *second;};
Dataset *current_dataset=nullptr;
void static_value(const void *field,void *out) {
    assert(field==&instance_field);*static_cast<void **>(out)=current_dataset;
}
void field_value(void *p,const void *f,void *out) {
    auto &set=*static_cast<Dataset *>(p);
    *static_cast<void **>(out)=f==&first_field?set.first:set.second;
}
auto g_field_get_value=field_value;
void *get_class(void *p) {return static_cast<Object *>(p)->klass;}
auto g_object_get_class=get_class;
bool font_ready=true;
bool ensure_tmp_font() {return font_ready;}
std::unordered_map<void *, std::string> contexts;
std::string read_text_object_id(void *) { return "same"; }
void translate_object_graph(void *p,void *,const std::string &context={}) {
    void *instance=p; bool story_dialog=false;
    const auto &object_context=context;
    std::string stable_id=context.empty()?"same":context;
#include "runtime-model-scope-call.inc"
    ++static_cast<Object *>(p)->translations; contexts[p]=stable_id;
}
const void *get_method(void *k,const char *name,int) {
    assert(k==&list_class);return std::string(name)=="get_Count"?&count_method:&item_method;
}
auto g_class_get_method=get_method;
void *lookup_result=nullptr;
void *ui_lookup_result=nullptr,*railway_lookup_result=nullptr;
bool lookup_exception=false,lookup_reentrant=false;
bool prepare_on_lookup=false;
Object *replace_first_on_lookup=nullptr;
Dataset *replace_dataset_on_lookup=nullptr;
void prepare_query_result(void *value);
bool tutorial_list_exception=false;
List *tutorial_list=nullptr;
int lookup_calls=0,tutorial_list_calls=0;
void *invoke(const void *m,void *p,void **args,void **exception) {
    if(m==&tutorial_list_method) {
        ++tutorial_list_calls;
        assert(!args);
        if(tutorial_list_exception)*exception=&tutorial_list_method;
        return tutorial_list;
    }
    if(m==&lookup_method||m==&ui_lookup_method||m==&railway_lookup_method) {
        ++lookup_calls;assert(args&&args[0]==&key_identity);
        void *result=m==&ui_lookup_method?ui_lookup_result:m==&railway_lookup_method?railway_lookup_result:lookup_result;
        if(lookup_reentrant&&result) translate_object_graph(result,nullptr);
        if(prepare_on_lookup) prepare_query_result(result);
        if(replace_first_on_lookup)current_dataset->first=replace_first_on_lookup;
        if(replace_dataset_on_lookup)current_dataset=replace_dataset_on_lookup;
        if(lookup_exception)*exception=&lookup_method;
        return result;
    }
    if(m==&load_list_method) {assert(p==&table&&!args);return &loaded;}
    assert(!*exception);auto &l=*static_cast<List *>(p);static int32_t count;
    if(m==&count_method){count=l.models.size();return &count;}
    assert(m==&item_method);return l.models.at(*static_cast<int32_t *>(args[0]));
}
auto g_runtime_invoke=invoke;
void *unbox(void *p) {return p;}
auto g_object_unbox=unbox;
#include "runtime-localized-table-under-test.inc"
void prepare_query_result(void *value) { prepare_localized_model(value); }
void *get_ref(void *,void *key,const void *method) {assert(key==&key_identity&&method==&method_identity);return &a;}
void *get_int(void *,int32_t key,const void *method) {assert(key==-123&&method==&method_identity);return &b;}
void *get_list(void *,const void *method) {assert(method==&method_identity);return &list;}
int init_calls=0;
Object *expected_prepared=nullptr;
void init(void *instance,int32_t stage,void *camera,const void *method) {
    assert(instance==&other&&stage==11&&camera==&a&&method==&method_identity);
    if(expected_prepared)assert(contexts[expected_prepared]=="@tutorial:same");
    ++init_calls;
}
int main() {
    int ability_class, railway_class, status_class;
    g_buff_ability_text_class=&ability_class;
    g_railway_buff_text_class=&railway_class;
    g_buf_text_class=&status_class;
    Object ability{&ability_class},station{&railway_class},status{&status_class};
    for (void *klass : {&ability_class,&railway_class,&status_class}) g_localized_models.insert(klass);
    // A table consumer can read/format a field without entering a patchable
    // getter. Preparation must distinguish the three models sharing an ID.
    List buffs{{&list_class},{&ability,&station,&status}};
    prepare_localized_list(&buffs);
    assert(contexts[&ability]=="@buff-ability:same");
    assert(contexts[&station]=="@railway-buff:same");
    assert(contexts[&status]=="@buf:same");
    prepare_localized_list(&buffs);
    assert(ability.translations==1&&station.translations==1&&status.translations==1);
    g_buff_ability_text_class=g_railway_buff_text_class=g_buf_text_class=nullptr;
    g_localized_models.insert(&model_class);
    for(int abi=0;abi<3;++abi)g_localized_tables[abi][0].owners.insert(&table_class);
    g_localized_tables[0][0].original=reinterpret_cast<void *>(get_ref);
    g_localized_tables[1][0].original=reinterpret_cast<void *>(get_int);
    g_localized_tables[2][0].original=reinterpret_cast<void *>(get_list);
    assert(replacement_table_ref<0>(&other,&key_identity,&method_identity)==&a&&a.translations==0);
    font_ready=false;replacement_table_int<0>(&table,-123,&method_identity);assert(b.translations==0);
    font_ready=true;
    assert(replacement_table_list<0>(&table,&method_identity)==&list);
    assert(a.translations==1&&b.translations==1);
    for(int n=0;n<3;++n) {
        replacement_table_int<0>(&table,-123,&method_identity);
        replacement_table_ref<0>(&table,&key_identity,&method_identity);
        replacement_table_list<0>(&table,&method_identity);
    }
    assert(a.translations==1&&b.translations==1);
    prepare_localized_model(&other);assert(other.translations==0);
    Dataset set{{&dataset_class},&table,&other};
    g_localized_loads.push_back({&first_field,&table_class,&load_list_method});
    g_localized_loads.push_back({&second_field,&table_class,&load_list_method});
    font_ready=false;prepare_loaded_localization(&set);assert(c.translations==0);
    font_ready=true;prepare_loaded_localization(&set);
    assert(c.translations==1&&d.translations==1);
    prepare_loaded_localization(&set);assert(c.translations==1&&d.translations==1);
    // Gaining a verified table identity must supersede an earlier unscoped read.
    g_localized_loads[0].scope=LocalizedModelScope::Tutorial;
    prepare_loaded_localization(&set);
    assert(c.translations==2&&d.translations==2);
    assert(contexts[&c]=="@tutorial:same"&&contexts[&d]=="@tutorial:same");
    assert(localized_table_scope(&table)==LocalizedModelScope::Tutorial);
    assert(localized_table_scope(&other)==LocalizedModelScope::Generic);
    replacement_table_ref<0>(&table,&key_identity,&method_identity);
    assert(a.translations==2&&contexts[&a]=="@tutorial:same");
    prepare_localized_model(&a);assert(a.translations==2);
    // Two fields sharing one table must not assign it a tutorial-only scope.
    set.second=&table;
    prepare_loaded_localization(&set);
    assert(localized_table_scope(&table)==LocalizedModelScope::Generic);
    // An in-game reload replaces the table without another LoadLocalize call.
    // Recover namespace from the current singleton's exact field, never just
    // from the generic table class shared with unrelated UI resources.
    Object replacement{&table_class},ordinary{&table_class},alien{&unrelated_class};
    current_dataset=&set;set.first=&replacement;set.second=&ordinary;
    g_startup_localization.data_instance=&instance_field;
    g_startup_localization.data_class=&dataset_class;
    g_startup_localization.static_value=static_value;
    main_thread=false;
    assert(localized_table_scope(&replacement)==LocalizedModelScope::Generic);
    main_thread=true;
    assert(localized_table_scope(&ordinary)==LocalizedModelScope::Generic);
    assert(localized_table_scope(&replacement)==LocalizedModelScope::Tutorial);
    assert(localized_table_scope(&alien)==LocalizedModelScope::Generic);
    Object aliased{&table_class};set.first=set.second=&aliased;
    assert(localized_table_scope(&aliased)==LocalizedModelScope::Generic);
    set.klass=&unrelated_class;Object wrong_dataset{&table_class};set.first=&wrong_dataset;
    assert(localized_table_scope(&wrong_dataset)==LocalizedModelScope::Generic);
    // Actual production model-field entry point. No GetData/GetList prepare has
    // happened for these objects: op_Implicit and GetText share this entry point.
    // The two tables can contain the same id and exactly the same JP sentence.
    Object tutorial{&model_class},plain_ui{&model_class};
    g_tutorial_model_lookup.model=&model_class;
    g_tutorial_model_lookup.table=&table_class;
    g_tutorial_model_lookup.field=&first_field;
    g_tutorial_model_lookup.get_data=&lookup_method;
    g_model_fields["@tutorial:same\x1f" "content"]="specific translation";
    set.klass=&dataset_class;set.first=&replacement;set.second=&ordinary;
    lookup_result=&tutorial;
    translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="@tutorial:same");
    translate_object_graph(&plain_ui,nullptr);
    assert(contexts[&plain_ui]=="same");
    // A load may not be ready on the first read. Never cache that miss.
    lookup_result=nullptr;translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="same");
    lookup_result=&tutorial;translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="@tutorial:same");
    lookup_exception=true;translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="same");lookup_exception=false;
    // Aliasing a formerly valid table must not reuse a stale Tutorial receipt.
    set.second=set.first;translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="same");set.second=&ordinary;
    main_thread=false;const auto calls=lookup_calls;
    translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="same"&&lookup_calls==calls);main_thread=true;
    // runtime_invoke can enter an already hooked GetData. Reentry is bounded.
    lookup_reentrant=true;translate_object_graph(&tutorial,nullptr);
    assert(contexts[&tutorial]=="@tutorial:same"&&lookup_calls==calls+1);
    lookup_reentrant=false;
    // A resource reload replacing the table invalidates old model membership.
    set.first=&wrong_dataset;lookup_result=&plain_ui;
    translate_object_graph(&tutorial,nullptr);assert(contexts[&tutorial]=="same");
    translate_object_graph(&plain_ui,nullptr);assert(contexts[&plain_ui]=="@tutorial:same");
    // Ordinary identities without a package tutorial record do no extra work.
    g_model_fields.clear();const auto before=lookup_calls;
    translate_object_graph(&plain_ui,nullptr);assert(contexts[&plain_ui]=="same"&&lookup_calls==before);
    // Real tutorial init boundary: the consumer reads a stored field directly,
    // with no GetData/op_Implicit/GetText call during its initialization.
    Object first_read{&model_class},last_read{&model_class},late_read{&model_class};
    List chapter{{&list_class},{&first_read,&last_read}};
    g_original_tutorial_init=init;
    g_tutorial_model_lookup.get_list=&tutorial_list_method;
    tutorial_list=&chapter;set.first=&replacement;set.second=&ordinary;
    g_live_resources=true;
    font_ready=false;replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(init_calls==1&&last_read.translations==0); // Original flow still runs.
    font_ready=true;expected_prepared=&last_read;
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(init_calls==2&&first_read.translations==1&&last_read.translations==1);
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(last_read.translations==1); // No duplicate processing on re-entry.
    chapter.models.push_back(&late_read);expected_prepared=&late_read;
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(late_read.translations==1); // Late table population is not cached out.
    Object replaced_read{&model_class};chapter.models={&replaced_read};expected_prepared=nullptr;
    set.first=&wrong_dataset;set.second=&wrong_dataset;
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(replaced_read.translations==0); // Ambiguous alias preserves source.
    set.second=&ordinary;tutorial_list_exception=true;
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(replaced_read.translations==0);tutorial_list_exception=false;
    main_thread=false;replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(replaced_read.translations==0);main_thread=true;
    expected_prepared=&replaced_read;
    replacement_tutorial_init(&other,11,&a,&method_identity);
    assert(replaced_read.translations==1); // Replaced table is prepared afresh.
    // Failed argument retention preserves original calls without introducing
    // a managed table traversal while an input is unprotected.
    expected_prepared=nullptr;
    const auto previous_init=init_calls,previous_lists=tutorial_list_calls;
    retain_failure=&other;replacement_tutorial_init(&other,11,&a,&method_identity);
    retain_failure=&a;replacement_tutorial_init(&other,11,&a,&method_identity);
    retain_failure=nullptr;
    assert(init_calls==previous_init+2&&tutorial_list_calls==previous_lists);
    // #158: exact released UI keys exist, but direct cached TextData_UI consumers
    // bypass the generic table getters. Recover only live, unambiguous ownership.
    g_tutorial_model_lookup={};
    g_ui_model_lookup={&model_class,&table_class,&first_field,&ui_lookup_method,nullptr};
    g_railway_model_lookup={&model_class,&table_class,&second_field,&railway_lookup_method,nullptr};
    g_localized_loads={
        {&first_field,&table_class,&load_list_method,LocalizedModelScope::UserInterface},
        {&second_field,&table_class,&load_list_method,LocalizedModelScope::RailwayBuff}
    };
    Object ui{&model_class},railway{&model_class},unowned{&model_class};
    ui_lookup_result=&ui;railway_lookup_result=&railway;
    set.first=&replacement;set.second=&ordinary;
    g_model_fields["@ui:same\x1f" "content"]="event or healing translation";
    g_model_fields["@railway-buff:same\x1f" "content"]="railway translation";
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="@ui:same");
    translate_object_graph(&railway,nullptr);assert(contexts[&railway]=="@railway-buff:same");
    translate_object_graph(&unowned,nullptr);assert(contexts[&unowned]=="same");
    // A shared model is ambiguous even when one sibling has no released record.
    railway_lookup_result=&ui;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    g_model_fields.erase("@railway-buff:same\x1f" "content");
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    railway_lookup_result=&railway;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="@ui:same");
    // Current table aliasing and wrong table class cannot reuse cached receipts.
    set.second=&replacement;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    set.second=&ordinary;set.first=&alien;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    set.first=&replacement;
    // Missing membership is not cached; a later exact model is accepted.
    ui_lookup_result=nullptr;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    ui_lookup_result=&ui;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="@ui:same");
    lookup_exception=true;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");lookup_exception=false;
    const auto before_worker=lookup_calls;main_thread=false;
    translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same"&&lookup_calls==before_worker);
    main_thread=true;
    for(void *failure:{static_cast<void *>(&ui),static_cast<void *>(&set),
            static_cast<void *>(&replacement),static_cast<void *>(&key_identity)}) {
        retain_failure=failure;
        translate_object_graph(&ui,nullptr);assert(contexts[&ui]=="same");
    }
    retain_failure=nullptr;
    // An internal query entering the patched getter is read-only until ownership
    // is proven; no other model may be prepared as a side effect of the lookup.
    Object fresh_ui{&model_class},fresh_railway{&model_class};
    ui_lookup_result=&fresh_ui;railway_lookup_result=&fresh_railway;prepare_on_lookup=true;
    translate_object_graph(&fresh_ui,nullptr);
    assert(contexts[&fresh_ui]=="@ui:same"&&fresh_ui.translations==1&&fresh_railway.translations==0);
    assert(!g_prepared_models.find(&fresh_ui)&&!g_prepared_models.find(&fresh_railway));
    prepare_on_lookup=false;
    lookup_reentrant=true;const auto before_reentry=lookup_calls;
    translate_object_graph(&fresh_ui,nullptr);
    assert(contexts[&fresh_ui]=="@ui:same"&&lookup_calls==before_reentry+2);
    lookup_reentrant=false;
    // Synchronous replacement during GetData invalidates the whole snapshot.
    replace_first_on_lookup=&wrong_dataset;
    translate_object_graph(&fresh_ui,nullptr);assert(contexts[&fresh_ui]=="same");
    replace_first_on_lookup=nullptr;set.first=&replacement;
    Dataset reloaded{{&dataset_class},&replacement,&ordinary};replace_dataset_on_lookup=&reloaded;
    translate_object_graph(&fresh_ui,nullptr);assert(contexts[&fresh_ui]=="same");
    replace_dataset_on_lookup=nullptr;current_dataset=&set;
    translate_object_graph(&fresh_ui,nullptr);assert(contexts[&fresh_ui]=="@ui:same");
    g_model_fields.clear();const auto before_empty=lookup_calls;
    translate_object_graph(&fresh_ui,nullptr);
    assert(contexts[&fresh_ui]=="same"&&lookup_calls==before_empty);
    puts("Production typed retrieval: pre-getter processing, shared-body isolation, repeat order, font failure and load completion passed");
    puts("Direct UI model: tutorial membership, same-id isolation, reload, alias, exception, worker and reentry passed");
    puts("Tutorial initialization: direct-field consumer order, late population, repeat, reload, alias, font and exception passed");
    puts("Issue158 direct UI/railway: exact live membership, collision rejection, read-only queries, reload and recovery passed");
}
