#pragma once
#include <cstdint>

namespace limbus_spider_execution {
constexpr int32_t kObserverMask = 256; // debug QA only, not video mode
constexpr int32_t kRyoshu = 10415;
constexpr int32_t kCelestialCut = 1041505;

struct Scope {
    int32_t pid = 0;
    int32_t controller = 0;
    int32_t wave = -1;
    int32_t turn = 0;
    uint64_t battle = 0;
    Scope() = default;
    Scope(int32_t p, int32_t c, int32_t w, int32_t t, uint64_t b)
        : pid(p), controller(c), wave(w), turn(t), battle(b) {}
    bool known() const { return pid > 0 && controller != 0 && wave >= 0 && turn > 0 && battle != 0; }
};

// Typed reader supplies these from the actor's genuine this-turn done list,
// not the selected skill drawer, a planned turn or the pending action list.
struct CompletedAction {
    int32_t actor = 0;
    int32_t identity = 0;
    int32_t action = 0;
    int32_t skillField = 0;
    int32_t skillGetter = 0;
    bool exactActorOwner = false;
    bool inOwnCompletedThisTurn = false;
    bool done = false;
    bool doneWithAction = false;
    bool unremapped = false;
    bool actualTargetRead = false;
    CompletedAction() = default;
    CompletedAction(int32_t actorId, int32_t actorIdentity, int32_t actionId,
                    int32_t fieldSkill, int32_t getterSkill, bool sameOwner,
                    bool ownDoneList, bool complete, bool settled, bool unchanged, bool actual)
        : actor(actorId), identity(actorIdentity), action(actionId), skillField(fieldSkill),
          skillGetter(getterSkill), exactActorOwner(sameOwner), inOwnCompletedThisTurn(ownDoneList),
          done(complete), doneWithAction(settled), unremapped(unchanged), actualTargetRead(actual) {}
};

struct Witness {
    Scope scope;
    int32_t actor = 0;
    int32_t action = 0;
    int64_t capturedMs = 0;
    bool known() const { return scope.known() && actor != 0 && action != 0 && capturedMs > 0; }
};

class Latch {
    uint64_t battle_ = 0;
    int32_t pid_ = 0, controller_ = 0;
    Witness witness_{};
public:
    void clear() { battle_=0; pid_=0; controller_=0; witness_={}; }
    void bind(const Scope &scope) {
        if(!scope.known())return;
        if(pid_!=scope.pid||controller_!=scope.controller||battle_!=scope.battle) {
            witness_={};pid_=scope.pid;controller_=scope.controller;battle_=scope.battle;
        }
    }
    bool observe(const Scope &scope,const CompletedAction &action,int64_t capturedMs) {
        if(!scope.known()||pid_!=scope.pid||controller_!=scope.controller||battle_!=scope.battle||witness_.known()||
           capturedMs<=0||action.actor==0||action.action==0||action.identity!=kRyoshu||
           action.skillField!=kCelestialCut||action.skillGetter!=kCelestialCut||!action.exactActorOwner||
           !action.inOwnCompletedThisTurn||!action.done||!action.doneWithAction||!action.unremapped||
           !action.actualTargetRead)return false;
        witness_.scope=scope;
        witness_.actor=action.actor;
        witness_.action=action.action;
        witness_.capturedMs=capturedMs;
        return true;
    }
    const Witness &witness() const { return witness_; }
};
}
