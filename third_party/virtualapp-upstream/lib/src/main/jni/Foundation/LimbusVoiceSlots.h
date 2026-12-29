#pragma once
#include <array>
#include <algorithm>
#include <cstdint>

namespace limbus_voice_slots {

// Read all known events before a 300 ms onset expires, leaving time to
// prepare the wave. Bound the work per render, including the fallback API
// that allocates an instance array for each event.
inline std::size_t scanBatch(std::size_t total,bool counted,int64_t elapsed) {
    if(!total)return 0;
    const auto period=static_cast<std::size_t>(std::max<int64_t>(16,std::min<int64_t>(64,elapsed)));
    const auto passes=std::max<std::size_t>(1,200/period);
    const auto requested=total/passes+(total%passes!=0);
    const std::size_t lo=counted?20:5, hi=counted?160:18;
    return std::min(total,std::min(hi,std::max(lo,requested)));
}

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
