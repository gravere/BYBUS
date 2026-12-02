#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusManagedState.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTextProvenance.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusFontProof.h"
#include <cassert>
#include <cstdio>
#include <mutex>

struct Counter { int id; int wrapping = 1; bool owned = true, measuring = false; int writes = 0; };
void *retain(void *p, bool) { return p; }
void *target(void *p) { return p; }
void release(void *) {}
limbus_managed::GcApi g_gc{retain, retain, target, release};
int component_queries = 0;
int32_t component_id(void *p) { ++component_queries; return p ? static_cast<Counter *>(p)->id : 0; }
int g_observation_balance_owner, measuring_field;
const void *g_tmp_measuring_field = &measuring_field;
void get_field(void *p, const void *, void *out) { *static_cast<bool *>(out) = static_cast<Counter *>(p)->measuring; }
auto g_field_get_value = get_field;
void *text_layout_owner(void *p, int) { return static_cast<Counter *>(p)->owned ? p : nullptr; }
bool read_tmp_wrapping(void *p, int32_t *mode) { *mode = static_cast<Counter *>(p)->wrapping; return true; }
bool write_tmp_wrapping(void *p, int32_t mode) { auto &c=*static_cast<Counter *>(p); c.wrapping=mode; ++c.writes; return true; }
int32_t tmp_wrapping_mode(int32_t current, bool wrap) { return wrap ? (current >= 2 ? 2 : 1) : (current >= 2 ? 3 : 0); }
std::mutex g_font_state_lock;
#define pthread_mutex_lock(p) (p)->lock()
#define pthread_mutex_unlock(p) (p)->unlock()
#include "runtime-counter-layout-under-test.inc"

int main() {
    Counter c{1};
    Counter other{42};
    for (int i=0; i<100; ++i) prepare_numeric_counter_layout(&other,"普通标题");
    assert(component_queries==0); // Unrelated text must not add Unity calls.
    // One, two, three selections, removal and another round; all remain on
    // one line, with the original numeric text and auto-sizer untouched.
    for (int cycle=0; cycle<20; ++cycle) {
        for (const auto *cost : {"70", "140", "210", "140", "70"}) {
            const std::string text=std::string("2630<size=60%><color=red> -")+cost+"</color></size>";
            prepare_numeric_counter_layout(&c,text);
            assert(c.wrapping==0);
        }
        prepare_numeric_counter_layout(&c,"2630");
        assert(c.wrapping==1 && c.writes==(cycle+1)*2);
    }
    c.measuring=true;
    prepare_numeric_counter_layout(&c,"2630 -210"); assert(c.wrapping==1);
    c.measuring=false; c.owned=false;
    prepare_numeric_counter_layout(&c,"2630 -210"); assert(c.wrapping==1);
    c.owned=true;
    for (const auto *s : {"持有 2630 -210", "2630\n-210", "2630<br>-210"}) {
        prepare_numeric_counter_layout(&c,s); assert(c.wrapping==1);
    }
    prepare_numeric_counter_layout(&c,"2630 -210"); assert(c.wrapping==0);
    c.wrapping=2; // The game changes to a different wrap mode; preserve its baseline.
    prepare_numeric_counter_layout(&c,"2630 -210"); assert(c.wrapping==3);
    prepare_numeric_counter_layout(&c,"2630"); assert(c.wrapping==2);
    prepare_numeric_counter_layout(&c,"2630 -210");
    c.id=2; c.wrapping=1; // Destroyed object address reused by another Unity instance.
    prepare_numeric_counter_layout(&c,"2630"); assert(c.wrapping==1);
    puts("Observation counter: 1/2/3 selections, removal, measurement, ownership and reuse passed");
}
