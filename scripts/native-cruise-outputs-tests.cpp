#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusCruiseOutputs.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>

int main() {
    using namespace limbus_automation;
    for(const int rate:{0,10,30,45,60,90,120}) {
        assert(cruise_frame_target(true,rate)==rate);
        assert(cruise_frame_target(false,rate)==rate);
    }
    BackgroundCpuBudget budget;
    budget.sample(1000,5000);budget.sample(9000,10400);
    assert(budget.percent==67);
    budget.sample(17000,10480);assert(budget.percent==1);
    budget.sample(25000,12080);assert(budget.percent==20);
    budget.sample(60000,12880);assert(budget.percent==-1);
    budget.reset();assert(budget.percent==-1);

    // No blind victory taps. A disabled operation bar may remain alive, but
    // a playable Start, a hidden owner or a second armed owner blocks the tap.
    for (int bits=0;bits<8;++bits) {
        const bool touch=bits&1, voice=bits&2, title=bits&4;
        assert(ResultAnnouncerWait::ready(touch,voice,title)==(bits==3||bits==5||bits==7));
    }
    ResultAnnouncerWait voice;
    assert(!voice.target(false));
    voice.observe_armed(-812);
    assert(voice.target(false)==-812 && !voice.target(true));
    voice.observe_armed(121);
    assert(!voice.target(false));
    ResultAnnouncerWait hidden;
    hidden.observe_armed(0);
    assert(!hidden.target(false));
    hidden.observe_armed(121);
    assert(!hidden.target(false));

    BattleRosterCadence roster;
    assert(!roster.defer(true,44,false,100));
    assert(roster.defer(true,44,false,850));
    assert(roster.defer(true,44,false,12099));
    assert(!roster.defer(true,44,false,12100));
    assert(!roster.defer(true,45,false,12200));
    assert(!roster.defer(true,45,true,12300));
    assert(!roster.defer(true,45,false,12500));
    assert(!roster.defer(false,45,false,13000));
    assert(!roster.defer(true,45,false,13100));
    assert(!roster.defer(true,0,false,13200));
    assert(!roster.defer(true,45,false,14000));
    assert(!roster.defer(true,45,false,9000));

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
    // A latched Studio flag can coexist with an audible Core master when
    // the output or bank is created after the original mute request.
    CruiseMasterOutput master;
    int core=1,output=2,replacement=3,calls=0;
    bool coreMuted=false,available=false;
    auto tick=[&](bool background,int *group){
        master.update(background,&core,group,
            [&](bool &v){v=coreMuted;return available;},
            [&](bool v){++calls;coreMuted=v;return true;},
            [&](float &gain){gain=coreMuted?0.f:0.7f;return available;});
    };
    tick(false,&output);
    tick(true,&output);
    assert(calls==0 && !master.gate.known && !master.audibilityKnown);
    available=true;
    tick(true,&output);tick(true,&output);
    assert(calls==1 && master.gate.owned && master.inaudible && coreMuted);
    coreMuted=false;
    tick(true,&output);
    assert(calls==2 && master.gate.muted && master.inaudible);
    tick(false,nullptr);
    assert(master.gate.owned && !master.gate.known);
    tick(false,&output);tick(false,&output);
    assert(calls==3 && !master.gate.owned && !coreMuted && !master.inaudible);
    coreMuted=true;
    tick(true,&output);tick(false,&output);
    assert(calls==3 && coreMuted && !master.gate.owned);
    coreMuted=false;
    tick(true,&output);
    tick(false,&replacement); // A new mixer may have been muted by the player.
    assert(calls==4 && coreMuted && !master.gate.owned);
    tick(true,&replacement);tick(false,&replacement);
    assert(calls==4 && coreMuted);
    std::puts("PASS scoped Core master mute, missing output, drift, replacement, idempotence, foreground");
    std::puts("PASS result announcer ownership, background cap, user FPS, two independent mixers, readback, retry and restore");
}
