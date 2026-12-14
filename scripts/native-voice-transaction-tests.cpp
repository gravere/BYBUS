#include "LimbusVoiceTransaction.h"
#include <cassert>
#include <string>

using namespace limbus_voice_transaction;
struct Adapter {
    std::string log;
    bool stage = true, mute = true, unpause = true;
    int originalResult = 0;
    bool stagePaused() { log+="s"; return stage; }
    bool muteOriginal() { log+="m"; return mute; }
    int startOriginal() { log+="p"; return originalResult; }
    void restoreOriginal() { log+="r"; }
    void discardReplacement() { log+="d"; }
    bool unpauseReplacement() { log+="u"; return unpause; }
};
int main() {
    {
        Adapter a; auto r=start(a);
        assert(r.status==Status::Replaced && r.originalResult==0 && a.log=="smpu");
    }
    {
        Adapter a; a.stage=false; auto r=start(a);
        assert(r.status==Status::Stock && a.log=="sp");
    }
    {
        Adapter a; a.mute=false; auto r=start(a);
        assert(r.status==Status::StagedStock && a.log=="smrdp");
    }
    {
        Adapter a; a.originalResult=7; auto r=start(a);
        assert(r.status==Status::StartFailed && r.originalResult==7 && a.log=="smprd");
    }
    {
        Adapter a; a.unpause=false; auto r=start(a);
        assert(r.status==Status::UnpauseFailed && a.log=="smpurd");
    }
}
