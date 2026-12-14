#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusMusicPlayback.h"
#include <cassert>
#include <limits>
#include <string>

using namespace limbus_music;
struct Audio {
    Prepare ready=Prepare::Ready;
    bool mute=true,healthyNow=true;
    Start started=Start::Playing;
    std::string calls;
    Prepare prepare(const Target&) {calls+='P';return ready;}
    bool silenceOriginal(const Target&) {calls+='M';return mute;}
    Start start() {calls+='S';return started;}
    bool healthy() {calls+='H';return healthyNow;}
    void cancel() {calls+='C';}
    void restore() {calls+='R';}
};
Target target(Slot slot,uint64_t scene,uint64_t track=5) {
    Target t;t.slot=slot;t.scene=scene;t.stock=10;t.track=track;return t;
}
int main() {
    {
        UniquePlaying stock;
        assert(stock.observe(0,false,true));
        assert(stock.observe(1,true,false));
        assert(stock.observe(2,false,true));
        assert(stock.index()==1);
        assert(!stock.observe(3,true,false)&&stock.index()==-1);
        UniquePlaying fade;
        assert(fade.observe(0,true,false));
        assert(!fade.observe(1,false,false)&&fade.index()==-1);
    }
    // Identical source material is valid in either scene. A stale manager,
    // same-song audition, missing handle or an unrelated stock track cannot own it.
    for(auto s:{LobbySource::Stock,LobbySource::Playlist,LobbySource::Character,
                LobbySource::Preview,LobbySource::Unknown}) {
        for(bool exact:{false,true}) {
            assert(!ownsLobbyMusic(s,exact,0,0));
            assert(!ownsLobbyMusic(s,exact,0,1));
            assert(!ownsLobbyMusic(s,exact,2,1));
            assert(!ownsLobbyMusic(s,exact,1,0));
            const bool allowed=(s==LobbySource::Stock&&exact)||
                s==LobbySource::Playlist||s==LobbySource::Character;
            assert(ownsLobbyMusic(s,exact,1,1)==allowed);
        }
    }
    const auto title=target(Slot::Title,1),lobby=target(Slot::Lobby,2);
    {
        Playback p; Audio a;
        auto first=lobby;first.description=20;
        auto next=first;next.stock=11;next.description=21;
        auto recycled=next;recycled.description=22;
        p.tick(1,first,a);p.tick(2,first,a);
        p.tick(3,next,a);
        assert(a.calls=="PMSCR"); // release before touching the new occurrence
        p.tick(4,next,a);p.tick(5,next,a);
        assert(a.calls=="PMSCRPMSH");
        p.tick(6,recycled,a);p.tick(7,recycled,a);
        assert(a.calls=="PMSCRPMSHCRPMS");
        p.tick(8,{},a);p.tick(9,{},a); // same-song jukebox preview
        assert(a.calls=="PMSCRPMSHCRPMSCR");
        p.tick(10,recycled,a);p.tick(11,recycled,a); // back to lobby
        assert(a.calls=="PMSCRPMSHCRPMSCRPMS");
    }
    {
        Playback p;Audio a;
        auto next=lobby;next.stock=99;
        a.ready=Prepare::Pending;
        p.tick(1,lobby,a);p.tick(2,lobby,a);p.tick(3,next,a);
        a.ready=Prepare::Ready;
        p.tick(4,next,a);p.tick(5,{},a);
        assert(a.calls=="PCPMSCR"); // no mute ticket from the unfinished open
    }
    {
        Playback p;Audio a;
        p.tick(1,title,a);p.tick(1,title,a);assert(a.calls.empty());
        p.tick(2,title,a);assert(a.calls=="PMS");
        p.tick(3,lobby,a);assert(a.calls=="PMSCR"); // Same stock handle, different scene.
        p.tick(4,lobby,a);assert(a.calls=="PMSCRPMS");
        p.tick(4,{},a);assert(a.calls=="PMSCRPMSCR"); // Foreground loss is immediate.
        p.tick(3,{},a);p.tick(3,lobby,a);p.tick(4,lobby,a);
        assert(a.calls=="PMSCRPMSCR"); // Old evidence cannot reactivate playback.
    }
    {
        Playback p;Audio a;a.ready=Prepare::Pending;
        p.tick(1,title,a);p.tick(2,title,a);assert(a.calls=="P");
        p.tick(3,{},a);assert(a.calls=="PC"); // Never muted during preparation.
    }
    {
        Playback p;Audio a;a.started=Start::Failed;
        p.tick(1,title,a);p.tick(2,title,a);p.tick(3,title,a);p.tick(4,title,a);
        assert(a.calls=="PMSCR"); // Restore and do not spin on failure.
        p.tick(5,target(Slot::Title,1,6),a);
        p.tick(6,target(Slot::Title,1,6),a);assert(a.calls=="PMSCRPMSCR");
    }
    {
        Playback p;Audio a;a.mute=false;
        p.tick(1,title,a);p.tick(2,title,a);assert(a.calls=="PMC");
        p.tick(3,{},a);assert(a.calls=="PMC");
    }
    {
        Playback p;Audio a;a.started=Start::Pending;
        p.tick(1,title,a);p.tick(2,title,a);p.tick(3,title,a);
        assert(a.calls=="PMSS");
        p.tick(4,{},a);assert(a.calls=="PMSSCR");
    }
    {
        Playback p;Audio a;
        p.tick(1,title,a);p.tick(2,title,a);
        a.healthyNow=false;p.tick(3,title,a);p.tick(4,title,a);
        assert(a.calls=="PMSHCR"); // Drain a broken playback, do not leave silence.
    }
    assert(mayRestoreGain(0.0f,0.0f));
    assert(!mayRestoreGain(0.0f,0.5f));
    assert(!mayRestoreGain(0.0f,std::numeric_limits<float>::quiet_NaN()));
}
