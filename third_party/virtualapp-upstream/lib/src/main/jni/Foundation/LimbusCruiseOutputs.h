#pragma once

namespace limbus_automation {
// These changes belong to the player loop. No Android stream, device setting or
// saved FPS preference changes when a private presentation is used.
// Sample only our game process. The cap applies exclusively to the private display.
// Work in milliseconds and use a large recovery margin to avoid oscillation.
struct BackgroundCpuBudget {
    long long wall=-1,cpu=0;
    int cap=12,percent=-1;
    void reset(){wall=-1;cpu=0;cap=12;percent=-1;}
    void sample(long long now,long long used) {
        if(used<0 || wall<0 || now<wall || used<cpu || now-wall>30000) {
            wall=used<0?-1:now;cpu=used;percent=-1;return;
        }
        if(now-wall<8000)return;
        const auto delta=used-cpu,elapsed=now-wall;
        wall=now;cpu=used;
        if(delta>elapsed*128){percent=-1;return;}
        percent=int(100*delta/elapsed);
        if(percent>=24)cap=5;
        else if(percent>=15&&cap>6)cap=6;
        else if(percent>=10&&cap>8)cap=8;
        else if(percent<6&&cap<12)++cap;
    }
};
inline int cruise_frame_target(bool background, int user, int previous, int cap=12) {
    if (!background) return user;
    const int target = user > 0 ? user : previous;
    return target > 0 && target < cap ? target : cap;
}

// Unity can keep the previous operation bar mounted during the final voice.
// An armed result, not the lifetime of that bar, determines the foreground.
// Multiple armed owners are ambiguous even if only one passed its visibility check.
struct ResultAnnouncerWait {
    unsigned armed = 0;
    int visible_id = 0;
    static bool ready(bool touch, bool playing, bool end_title) {
        return touch && (playing || end_title);
    }
    void observe_armed(int id) {
        ++armed;
        visible_id = id;
    }
    int target(bool can_start) const {
        return armed == 1 && !can_start ? visible_id : 0;
    }
};

// The line-up and owned inventory do not drive an already active turn.
// Omit them between checks, never publish a previous account's rows as a new sample.
struct BattleRosterCadence {
    int controller = 0;
    long long at = 0;
    bool defer(bool reduce_roster, int active_controller, bool settlement, long long now) {
        if (!reduce_roster || !active_controller || settlement) {
            controller = 0;
            return false;
        }
        if (controller == active_controller && now >= at && now - at < 12000) return true;
        controller = active_controller;
        at = now;
        return false;
    }
};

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
