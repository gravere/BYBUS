#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusShopSkillTier.h"
#include <cassert>
#include <climits>

int main() {
    for (int raw_from = -1; raw_from <= 3; ++raw_from) {
        for (int raw_to = -1; raw_to <= 3; ++raw_to) {
            const bool expected = (raw_from == 0 && (raw_to == 1 || raw_to == 2)) ||
                                  (raw_from == 1 && raw_to == 2);
            int from = -9, to = -9;
            assert(limbus_shop::skill_exchange_tiers(raw_from, raw_to, from, to) == expected);
            assert(from == (expected ? raw_from + 1 : -9));
            assert(to == (expected ? raw_to + 1 : -9));
        }
    }
    int from = -9, to = -9;
    assert(!limbus_shop::skill_exchange_tiers(INT_MIN, INT_MAX, from, to));
    assert(from == -9 && to == -9);
}
