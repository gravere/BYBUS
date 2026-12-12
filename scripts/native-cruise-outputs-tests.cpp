#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusCruiseOutputs.h"
#include <cassert>
#include <cstdio>

int main() {
    using namespace limbus_automation;
    assert(cruise_frame_target(false,0,60)==0);
    assert(cruise_frame_target(false,90,30)==90);
    assert(cruise_frame_target(true,0,-1)==15);
    assert(cruise_frame_target(true,120,60)==15);
    assert(cruise_frame_target(true,0,10)==10);

    float unity=0.63f;
    int writes=0;
    bool readable=true;
    CruiseMixer<float> mixer;
    auto read=[&](float &v){v=unity;return readable;};
    auto write=[&](float v){unity=v;++writes;return true;};
    mixer.reconcile(true,0.f,read,write);
    mixer.reconcile(true,0.f,read,write);
    assert(mixer.known && mixer.muted && unity==0.f && writes==1);
    // User or game changed volume on another scene. Keep the latest setting.
    unity=0.42f;
    mixer.reconcile(true,0.f,read,write);
    assert(unity==0.f);
    readable=false;
    mixer.reconcile(false,0.f,read,write);
    assert(!mixer.known && mixer.owned && unity==0.f);
    readable=true;
    mixer.reconcile(false,0.f,read,write);
    assert(!mixer.owned && unity==0.42f);
    mixer.reconcile(true,0.f,read,write);
    unity=0.2f;
    mixer.reconcile(false,0.f,read,write);
    assert(unity==0.2f && !mixer.owned);

    bool fmod=true;
    CruiseMixer<bool> events;
    auto get=[&](bool &v){v=fmod;return true;};
    auto set=[&](bool v){fmod=v;return true;};
    events.reconcile(true,true,get,set);
    events.reconcile(false,true,get,set);
    assert(fmod && !events.owned);
    fmod=false;
    events.reconcile(true,true,get,[](bool){return true;});
    assert(!events.muted);
    events.reconcile(true,true,get,set);
    assert(events.muted && fmod);
    events.reconcile(false,true,get,set);
    assert(!events.muted && !fmod);
    std::puts("PASS background cap, user FPS, two independent mixers, readback, retry and restore");
}
