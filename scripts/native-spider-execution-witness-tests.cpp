#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusSpiderExecutionWitness.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>

using namespace limbus_spider_execution;

int main() {
    const Scope finalTurn{11652,1768088,0,3,1};
    CompletedAction actual{1,10415,18,1041505,1041505,true,true,true,true,true,true};
    auto selected=actual;selected.inOwnCompletedThisTurn=false;selected.done=false;selected.doneWithAction=false;
    auto notSettled=actual;notSettled.doneWithAction=false;
    auto foreign=actual;foreign.exactActorOwner=false;
    auto otherIdentity=actual;otherIdentity.identity=10614;
    auto remapped=actual;remapped.unremapped=false;
    auto changedSkill=actual;changedSkill.skillGetter=1041506;
    auto phantom=actual;phantom.skillGetter=phantom.skillField=1041504;
    auto noTarget=actual;noTarget.actualTargetRead=false;
    Latch latch;
    assert(!latch.observe(finalTurn,actual,123));
    latch.bind(finalTurn);
    for(auto &rejected:{selected,notSettled,foreign,otherIdentity,remapped,changedSkill,phantom,noTarget}) {
        assert(!latch.observe(finalTurn,rejected,123));
        assert(!latch.witness().known());
    }
    // Same-turn final result: the actual trace need not wait for round 4.
    assert(latch.observe(finalTurn,actual,123));
    auto after=latch.witness();
    assert(after.known()&&after.scope.turn==3&&after.scope.wave==0&&after.actor==1&&after.action==18);
    // The command controller may become undispatchable at outro. No new
    // unbound input may overwrite the one record already captured.
    latch.bind(Scope{});
    assert(!latch.observe(Scope{},actual,124));
    assert(latch.witness().known()&&latch.witness().capturedMs==123);
    assert(!latch.observe(finalTurn,actual,125));
    latch.bind(Scope{11652,1768088,0,1,2}); // same pooled controller, new battle
    assert(!latch.witness().known());
    assert(!latch.observe(finalTurn,actual,126));
    latch.bind(finalTurn);
    assert(latch.observe(finalTurn,actual,129));
    latch.clear();assert(!latch.witness().known());
    std::puts("Spider execution witness fixtures passed");
}
