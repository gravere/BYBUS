#pragma once
#include <array>
#include <algorithm>
#include <cstdint>

namespace limbus_voice_slots {

struct Owner {
    void *event;
    void *instance;
    Owner(void *eventValue=nullptr, void *instanceValue=nullptr)
      : event(eventValue), instance(instanceValue) {}
    bool valid() const { return event && instance; }
};

template<class Lane, std::size_t N>
Lane *claim(std::array<Lane,N> &lanes, Owner candidate) {
    if (!candidate.valid()) return nullptr;
    Lane *free=nullptr;
    for (auto &lane:lanes) {
        const auto current=lane.owner();
        if (current.valid()) {
            // Both identities are exclusive until their exact stock gain is restored.
            if (current.event==candidate.event || current.instance==candidate.instance)
                return nullptr;
        } else if (!free) free=&lane;
    }
    return free;
}

template<class Lane, std::size_t N, class Advance, class Observe>
void tick(std::array<Lane,N> &lanes, Advance advance, Observe observe) {
    bool free=false;
    for (auto &lane:lanes) {
        if (lane.owner().valid()) advance(lane);
        free=free || !lane.owner().valid();
    }
    // An unrelated long playback cannot suppress scanning while capacity remains.
    if (free) observe();
}

inline bool nearNaturalEnd(int64_t now,int64_t began,int64_t end) {
    if (began<0 || end<=began || now<began) return false;
    const auto slack=std::min<int64_t>(90,(end-began)/4);
    return now>=end-slack;
}

} // namespace limbus_voice_slots
