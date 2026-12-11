#pragma once

namespace limbus_shop {

// Official shop rule fields are tier indices (0..2). Cruise settings and
// snapshot consumers use skill numbers (1..3). Button/list indices are separate.
inline bool skill_exchange_tiers(int raw_from, int raw_to, int &from, int &to) {
    if (raw_from < 0 || raw_to > 2 || raw_from >= raw_to) return false;
    from = raw_from + 1;
    to = raw_to + 1;
    return true;
}

} // namespace limbus_shop
