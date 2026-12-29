#include "LimbusVoiceSlots.h"

// Render-thread FMOD adapter. A WAV may replace only an already-playing, uniquely
// identified voice or effect occurrence. No bank mutation, listener hooks or global mixer writes.
namespace skin_voice {
using namespace music_scene_trace;
using title_music::Backend;
using title_music::handle;
using limbus_managed::Ref;
struct Event {std::string name;Ref descriptor;int64_t retry;void *seen;};
enum class Phase {Idle,Loading,Starting,Playing};
struct Lane {
    Backend audio;
    Ref descriptor;
    limbus_voice_slots::Owner key;
    Phase phase=Phase::Idle;
    int64_t admitted=0,began=0,end=0;
    explicit Lane(title_music::Api &a):audio(a){}
    limbus_voice_slots::Owner owner() const { return key; }
    void reset() {
        audio.cancel();audio.restore();audio.instance.reset();audio.core.reset();audio.description=nullptr;
        audio.file.clear();audio.customMode=0;descriptor.reset();
        key={};phase=Phase::Idle;admitted=began=end=0;
    }
};
struct State {
    title_music::Api a;
    std::array<Lane,2> lanes{{Lane(a),Lane(a)}};
    const Method count=method("FMOD.Studio.EventDescription","getInstanceCount","System.Int32&","FMOD.RESULT");
    const Method position=method("FMOD.Studio.EventInstance","getTimelinePosition","System.Int32&","FMOD.RESULT");
    const Method once=method("FMOD.Studio.EventDescription","isOneshot","System.Boolean&","FMOD.RESULT");
    const bool available=a.bound()&&a.oneShot;
    int64_t check=0,scan=0,lastScan=0;
    std::string version,audioContent;
    std::vector<Event> events;
    size_t cursor=0;
    bool reportedBinding=false,reportedLive=false,reportedTail=false;
    // A short one-shot finishing must not fade the remaining stock dialogue
    // back in. Retain only its gain ticket, never the channel or a whole bus.
    struct Tail { Ref instance; void *description; float gain; int64_t deadline; int32_t positionMs; };
    std::vector<Tail> tails;
    static constexpr size_t kTailLimit=4;
    void clear(int64_t now) {
        for(auto &lane:lanes)lane.reset();
        retireTails(now,true);
    }
    void suspend(int64_t now) {
        clear(now);version.clear();audioContent.clear();events.clear();cursor=0;check=scan=lastScan=0;
    }
    int32_t timeline(const Ref &item) {
        int32_t ms=-1; void *args[]={&ms};
        return position && ok(position,item->get(),args) ? ms : -1;
    }
    void retireTails(int64_t now,bool all) {
        for(auto i=tails.begin();i!=tails.end();) {
            if(!all && now<i->deadline && live(i->instance,i->description)) {
                const auto ms=timeline(i->instance);
                if(ms<0 || i->positionMs<0 || ms>=i->positionMs-50) {
                    if(ms>=0)i->positionMs=ms;
                    ++i;continue;
                }
            }
            Backend ticket{a};
            ticket.restoreInstance=i->instance;
            ticket.restoreDescription=i->description;
            ticket.original=i->gain;
            ticket.restore(); // revalidates the exact instance, event and owned gain
            i=tails.erase(i);
        }
    }
    void finish(Lane &lane,int64_t now) {
        auto &audio=lane.audio;
        // A failed open, early channel loss or change made by the game must
        // roll back immediately. Only a completed replacement gets a tail.
        if(limbus_voice_slots::nearNaturalEnd(now,lane.began,lane.end)
                && audio.restoreInstance && tails.size()<kTailLimit) {
            float gain=-1,finalGain=-1;
            void *get[]={&gain,&finalGain};
            if(ok(a.gain,audio.restoreInstance->get(),get)&&limbus_music::mayRestoreGain(0,gain)) {
                tails.push_back({audio.restoreInstance,audio.restoreDescription,audio.original,
                                 now+90000,timeline(audio.restoreInstance)});
                audio.restoreInstance.reset();
                if(!reportedTail){
                    reportedTail=true;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-tail-held");
                }
            }
        }
        lane.reset();
    }
    void refresh(int64_t now) {
        if(now<check)return;
        check=now+950;
        const auto id=hot_portrait::ask("","skin-generation");
        if(id==version)return;
        const auto next=id.empty()?std::string{}:hot_portrait::ask(id,"skin-audio-content");
        if(hot_portrait::ask("","skin-generation")!=id){check=0;return;}
        if(!next.empty() && next==audioContent) {
            // The same event-to-audio map is still live. Preserve both the
            // channel and its exact stock-gain ticket through text/art edits.
            version=id;
            return;
        }
        clear(now);version=id;audioContent=next;events.clear();cursor=0;
        reportedBinding=reportedLive=reportedTail=false;
        if(id.empty())return;
        // Eight exact event names per page. Never truncate a multi-skin
        // library at the old, unrelated 1,024-name limit.
        for(int page=0;page<512;++page) {
            const auto line=hot_portrait::ask(std::to_string(page),"skin-voices");
            if(line.empty())break;
            for(size_t i=0;i<line.size();) {
                const auto cut=line.find('|',i);
                auto name=line.substr(i,cut-i);
                if(!name.empty()&&name.size()<=120)events.push_back({name,{},0,nullptr});
                if(cut==std::string::npos)break;
                i=cut+1;
            }
        }
        if(!events.empty())__android_log_print(ANDROID_LOG_INFO,"BybusMods",
            "skin-voice-index events=%zu counts=%d",events.size(),count?1:0);
    }
    bool live(const Ref &item,void *expected) {
        bool valid=false;
        void *desc=nullptr;
        int32_t state=-1;
        void *d[]={&desc},*s[]={&state};
        return item && api.value(a.valid,item->get(),valid)&&valid&&
            ok(a.stockDesc,item->get(),d)&&desc==expected&&ok(a.state,item->get(),s)&&state==a.playing;
    }
    bool withinStartWindow(const Ref &item,int64_t observed,int64_t now) {
        if(observed<0||now<observed||now-observed>300)return false;
        // Even when the backend cannot read the timeline, a missing timestamp
        // must not turn a pending start into a late stop/start pair.
        const auto ms=timeline(item);
        return ms<0||ms<=300;
    }
    void advance(Lane &lane,int64_t now) {
        auto &audio=lane.audio;
        audio.now=now;
        int32_t seen=0;
        void *args[]={&seen};
        if(!live(audio.instance,audio.description) || (count &&
                (!lane.descriptor || !ok(count,lane.descriptor->get(),args) || seen!=1))){
            lane.reset();return;
        }
        if(lane.phase==Phase::Loading) {
            if(!withinStartWindow(audio.instance,lane.admitted,now)){lane.reset();return;}
            const auto p=audio.prepare({});
            if(p==limbus_music::Prepare::Pending)return;
            if(p!=limbus_music::Prepare::Ready||
                !withinStartWindow(audio.instance,lane.admitted,now)||
                !audio.silenceOriginal({})){lane.reset();return;}
            lane.phase=Phase::Starting;
        }
        if(lane.phase==Phase::Starting){
            // Final volume can still be pending after the stock was muted.
            // Keep checking the same onset throughout that wait. reset()
            // releases our channel and restores only the exact owned gain.
            if(!withinStartWindow(audio.instance,lane.admitted,now)){lane.reset();return;}
            const auto result=audio.start();
            if(result==limbus_music::Start::Failed){lane.reset();return;}
            if(result==limbus_music::Start::Playing){
                lane.phase=Phase::Playing;
                uint32_t length=0;
                lane.began=now;
                void *duration[]={&length,&a.ms};
                if(a.ms&&a.duration&&audio.sound&&ok(a.duration,audio.sound->get(),duration)
                   &&length>0&&length<=600000)lane.end=now+length;
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-start");
            }
        } else if(!audio.healthy())finish(lane,now);
    }
    void observe(int64_t now) {
        if(tails.size()>=kTailLimit)return;
        auto studio=limbus_managed::retain(api.gc,api.call(a.studio));
        if(!studio)return;
        const auto size=limbus_voice_slots::scanBatch(events.size(),!!count,lastScan?now-lastScan:34);
        lastScan=now;
        for(size_t i=0;i<size;++i) {
            Event &e=events[cursor++%events.size()];
            if(!e.descriptor) {
                if(now<e.retry)continue;
                // The title opens before the game loads its voice banks. A bank
                // becoming available at the lobby should not miss the first line.
                e.retry=now+1200;
                void *desc=nullptr;
                Root path(api.string_new(("event:/"+e.name).c_str()));
                if(!path.valid())continue;
                void *findArgs[]={path.reference->get(),&desc};
                if(!ok(a.event,studio->get(),findArgs))continue;
                auto candidate=box("FMOD.Studio.EventDescription",desc);
                if(!candidate)continue;
                if(once){
                    bool one=false;void *mode[]={&one};
                    if(!ok(once,candidate->get(),mode)||!one)continue;
                }
                e.descriptor=candidate;
                if(!reportedBinding){
                    reportedBinding=true;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-resolved");
                }
            }
            if(count){
                int32_t n=0;void *nargs[]={&n};
                if(!ok(count,e.descriptor->get(),nargs)){e.descriptor.reset();e.seen=nullptr;continue;}
                if(n==0)e.seen=nullptr;
                if(n!=1)continue;
            }
            void *list=nullptr;void *refs[]={&list};
            if(!ok(a.events,e.descriptor->get(),refs)){e.descriptor.reset();e.seen=nullptr;continue;}
            Root arr(list);int32_t length=0,index=0;
            if(!arr.valid()){e.seen=nullptr;continue;}
            if(!api.value(array_length,arr.reference->get(),length))continue;
            if(length==0)e.seen=nullptr;
            if(length!=1)continue;
            void *args[]={&index};
            auto item=limbus_managed::retain(api.gc,api.call(array_get,arr.reference->get(),args));
            auto current=handle(item,"FMOD.Studio.EventInstance");
            auto desc=handle(e.descriptor,"FMOD.Studio.EventDescription");
            if(!current||!desc||e.seen==current||!live(item,desc))continue;
            if(!reportedLive){
                reportedLive=true;
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-instance");
            }
            if(!withinStartWindow(item,now,now)){e.seen=current;continue;}
            const limbus_voice_slots::Owner key{desc,current};
            auto *lane=limbus_voice_slots::claim(lanes,key);
            if(!lane||std::any_of(tails.begin(),tails.end(),[&](const Tail &tail){
                return tail.description==desc ||
                    handle(tail.instance,"FMOD.Studio.EventInstance")==current;
            }))continue;
            const auto file=hot_portrait::ask(e.name,"skin-voice");
            if(file.empty()||hot_portrait::ask("","skin-generation")!=version)return;
            e.seen=current;
            auto &audio=lane->audio;
            audio.now=now;audio.file=file;audio.instance=item;audio.description=desc;
            audio.core=limbus_managed::retain(api.gc,api.call(a.core));
            audio.customMode=a.oneShot;
            lane->descriptor=e.descriptor;lane->key=key;lane->admitted=now;lane->phase=Phase::Loading;
            if(audio.prepare({})==limbus_music::Prepare::Failed)lane->reset();
            return;
        }
    }
    void tick(int64_t now,bool muted) {
        if(!available||now<scan)return;
        refresh(now);
        scan=now+(events.size()>96?14:count?32:48);
        if(events.empty())return;
        bool ready=false,focused=false;
        if(muted||!api.value(a.focused,nullptr,focused)||!focused||!api.value(a.ready,nullptr,ready)||!ready){
            clear(now);scan=now+400;return;
        }
        retireTails(now,false);
        limbus_voice_slots::tick(lanes,[&](Lane &lane){advance(lane,now);},
            [&]{observe(now);});
    }
};
State *renderState=nullptr;
void poll(int64_t now,bool muted) {
    static State state;
    renderState=&state;
    state.tick(now,muted);
}
void suspend(int64_t now) {
    if(renderState){renderState->suspend(now);renderState=nullptr;}
}
}
