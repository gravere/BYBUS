#pragma once
#include <algorithm>
#include <cstdint>

namespace limbus_automation {
// A failed 20 ms walk must not restart with the same insufficient allowance forever.
// Complete each snapshot on one Unity frame; never splice controls across scenes.
class CaptureWalkBudget {
    int64_t allowance_ = 20;
public:
    int64_t allowance() const { return allowance_; }
    void completed(int64_t elapsed, bool timed_out) {
        if (timed_out) allowance_ = std::min<int64_t>(80, allowance_ * 2);
        else allowance_ = std::max<int64_t>(20, std::min<int64_t>(80, elapsed + elapsed / 4));
    }
};
}
