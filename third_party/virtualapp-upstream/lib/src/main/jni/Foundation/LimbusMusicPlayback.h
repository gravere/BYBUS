#pragma once
#include <cmath>
#include <cstdint>

namespace limbus_music {
enum class Slot { None, Title, Lobby };

// A custom playlist may use the same FMOD event as the title or a preview.
// The lobby player and the currently playing occurrence must agree.
enum class LobbySource { Unknown, Stock, Playlist, Character, Preview };
inline bool ownsLobbyMusic(LobbySource source, bool defaultEvent, uintptr_t owner, uintptr_t playing) {
    if (!playing || !owner || playing != owner) return false;
    switch (source) {
        case LobbySource::Playlist:
        case LobbySource::Character: return true;
        case LobbySource::Stock: return defaultEvent;
        default: return false;
    }
}

// Some banks retain stopped event instances. Ignore those, but never claim
// ownership in a transition or when more than one instance is playing.
class UniquePlaying {
    int selected_ = -1;
    bool ambiguous_ = false;
public:
    bool observe(int index,bool playing,bool stopped) {
        if((!playing&&!stopped)||(playing&&selected_!=-1))ambiguous_=true;
        else if(playing)selected_=index;
        return !ambiguous_;
    }
    int index() const {return ambiguous_?-1:selected_;}
};

// Evidence is produced by the game adapter, not selected by the filename or
// even by the event path alone. The same event is legal in different scenes.
struct Target {
    Slot slot = Slot::None;
    uint64_t scene = 0;
    uint64_t stock = 0;
    uint64_t track = 0;
    uint64_t description = 0;
    bool operator==(const Target &r) const {
        return slot == r.slot && scene == r.scene && stock == r.stock && track == r.track &&
            description == r.description;
    }
    bool valid() const { return slot != Slot::None && scene && stock && track; }
};

enum class Prepare { Pending, Ready, Failed };
enum class Start { Pending, Playing, Failed };

// The adapter prepares a silent replacement on the correct mixer. It keeps a
// restore ticket for this exact occurrence, not for the event path or a bank.
// cancel() must stop only BYBUS's replacement and be safe to repeat.
// restore() must not overwrite a newer game gain or follow a recycled handle.
// silenceOriginal() reports success as soon as it acquires a restore ticket;
// failure must leave the original untouched.
class Playback {
    Target candidate_, active_, rejected_;
    uint64_t previousFrame_ = 0;
    bool preparing_ = false;
    bool starting_ = false;

    template<class Backend>
    void end(Backend &audio) {
        if(preparing_ || active_.valid()) audio.cancel();
        if(active_.valid()) audio.restore();
        candidate_ = {};
        active_ = {};
        preparing_ = false;
        starting_ = false;
    }
    template<class Backend>
    void finishStart(const Target &target, Backend &audio) {
        const auto start=audio.start();
        if(start==Start::Playing)starting_=false;
        else if(start==Start::Failed){end(audio);rejected_=target;}
    }
public:
    template<class Backend>
    void tick(uint64_t frame, const Target &target, Backend &audio) {
        if(!target.valid()) {
            end(audio);
            rejected_ = {};
            if(frame>previousFrame_)previousFrame_ = frame;
            return;
        }
        if(frame <= previousFrame_) return;
        previousFrame_ = frame;
        if(active_ == target) {
            if(starting_)finishStart(target,audio);
            else if(!audio.healthy()) {
                end(audio);
                rejected_ = target;
            }
            return;
        }
        if(!(candidate_ == target)) {
            end(audio);
            candidate_ = target;
            if(!(rejected_ == target)) rejected_ = {};
            return; // Require fresh, repeated proof before any mixer changes.
        }
        if(rejected_ == target) return;
        preparing_ = true;
        const auto prepared=audio.prepare(target);
        if(prepared==Prepare::Pending)return;
        if(prepared==Prepare::Failed || !audio.silenceOriginal(target)) {
            end(audio);
            rejected_ = target;
            return;
        }
        // Hold the exact original as soon as silence succeeds; a failed start
        // must still restore it, even if the replacement never became audible.
        active_ = target;
        starting_ = true;
        finishStart(target,audio);
    }
};

inline bool mayRestoreGain(float written, float actual) {
    return std::isfinite(written) && std::isfinite(actual) && written == actual;
}
} // namespace limbus_music
