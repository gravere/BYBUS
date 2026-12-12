#pragma once

namespace limbus_automation {
// These changes belong to the player loop. No Android stream, device setting or
// saved FPS preference changes when a private presentation is used.
inline int cruise_frame_target(bool background, int user, int previous) {
    if (!background) return user;
    const int target = user > 0 ? user : previous;
    return target > 0 && target < 15 ? target : 15;
}

template <class T> struct CruiseMixer {
    T previous{};
    bool owned = false, known = false, muted = false;

    template<class Read, class Write>
    void reconcile(bool background, T silent, Read read, Write write) {
        if (!background && !owned) return;
        T current{};
        known = read(current);
        if (!known) return;
        muted = current == silent;
        if (!background && !muted) {
            // The game has already restored/replaced the setting.
            owned = false;
            return;
        }
        if (background && !muted) {
            previous = current;
            owned = true;
        }
        const T target = background ? silent : previous;
        if (current != target) {
            if (!write(target)) return;
            known = read(current);
            if (!known) return;
            muted = current == silent;
        }
        if (!background && current == target) owned = false;
    }
};
}
