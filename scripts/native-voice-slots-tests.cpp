#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusVoiceSlots.h"
#include <array>
#include <cassert>

using limbus_voice_slots::Owner;
using limbus_voice_slots::claim;
using limbus_voice_slots::tick;
using limbus_voice_slots::nearNaturalEnd;
struct Lane {
    Owner active;
    int advanced=0,restored=0;
    Owner owner() const { return active; }
    void retire() {++restored; active=Owner();}
};
int main() {
    using limbus_voice_slots::scanBatch;
    assert(scanBatch(0,true,32)==0 && scanBatch(7,true,32)==7);
    assert(scanBatch(1000000,true,64)<=160 && scanBatch(1000000,false,64)<=18);
    for(const auto period:{16,17,32,33,40}) {
        const auto n=scanBatch(600,true,period);
        assert(n>0 && ((600+n-1)/n)*period<=200);
    }
    int eventA,eventB,eventC,instanceA,instanceB,instanceC;
    const Owner a(&eventA,&instanceA),b(&eventB,&instanceB),c(&eventC,&instanceC);
    std::array<Lane,2> lanes;
    auto first=claim(lanes,a); assert(first==&lanes[0]);first->active=a;
    int observed=0;
    tick(lanes,[](Lane &l){++l.advanced;},[&]{
        ++observed;
        // Same event or same occurrence is never selected even with a free lane.
        assert(!claim(lanes,Owner(&eventA,&instanceB)));
        assert(!claim(lanes,Owner(&eventB,&instanceA)));
        assert(!claim(lanes,Owner(nullptr,&instanceB)));
        auto next=claim(lanes,b);assert(next==&lanes[1]);next->active=b;
    });
    assert(observed==1 && lanes[0].advanced==1 && lanes[1].advanced==0);
    tick(lanes,[](Lane &l){++l.advanced;},[&]{++observed;});
    assert(observed==1 && lanes[0].advanced==2 && lanes[1].advanced==1);
    assert(!claim(lanes,c));

    // An independent lane can fail and restore without cancelling the other.
    tick(lanes,[&](Lane &l){if(l.owner().event==&eventB)l.retire();},[&]{
        ++observed; assert(claim(lanes,c)==&lanes[1]);
    });
    assert(observed==2 && lanes[0].owner().instance==&instanceA &&
           lanes[0].restored==0 && lanes[1].restored==1);

    // An authored 50ms silent clip still has to reach a natural end.
    // A first-frame output failure cannot create a tail that mutes stock audio.
    assert(!nearNaturalEnd(100,100,150));
    assert(!nearNaturalEnd(137,100,150));
    assert(nearNaturalEnd(138,100,150));
    assert(!nearNaturalEnd(1009,100,1100));
    assert(nearNaturalEnd(1010,100,1100));
    assert(!nearNaturalEnd(1100,100,0));
}
