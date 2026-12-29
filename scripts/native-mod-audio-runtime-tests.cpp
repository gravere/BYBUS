// Host test of the real renderer-side WAV adapter, using a small FMOD double.
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>
#include <iostream>

using Method=int;
enum { BindingCount=1, Timeline, Once, Studio, Core, Ready, Focused, Valid, Description,
       Playback, FindEvent, GetArray, Gain, Duration, ArrayLength, ArrayGet };
int ANDROID_LOG_INFO=0;
int __android_log_print(int,const char *,const char *,...){return 0;}
namespace limbus_music {
enum class Prepare {Pending, Ready, Failed};
enum class Start {Pending, Playing, Failed};
bool mayRestoreGain(float expected,float observed){return expected==observed;}
}
struct Event;
struct Occurrence { Event *desc=nullptr; int64_t begin=0; bool active=false; float gain=1; };
struct Event {
    std::string name;
    std::vector<Occurrence *> instances;
    uint32_t clip=3000;
    int64_t reportsFailedAt=0;
    int64_t prepareReadyAt=0,startReadyAt=0;
    bool timelineKnown=true;
    explicit Event(std::string n):name(n){}
};
struct Started {Occurrence *owner;int64_t at;};
std::vector<Event *> current;
std::vector<Started> started,cancelled;
int64_t timeNow=0;
std::string generation="qualified-generation",audioContent;
bool positiveFocus=true;

namespace limbus_managed {
struct Reference { void *p; explicit Reference(void *v):p(v){} void *get()const{return p;} };
using Ref=std::shared_ptr<Reference>;
Ref retain(int,void *p){return p?std::make_shared<Reference>(p):Ref{};}
}
namespace limbus_mods { bool active(){return true;} }
namespace hot_portrait {
std::string ask(const std::string &s,const std::string &key) {
    if(key=="skin-generation")return generation;
    if(key=="skin-audio-content" && s==generation)return audioContent;
    if(key=="skin-voices"&&s=="0"&&!generation.empty()){
        std::string all;
        for(auto *event:current){if(!all.empty())all+='|';all+=event->name;}
        return all;
    }
    if(key=="skin-voice"&&!generation.empty())return s+".wav";
    return {};
}
}
namespace music_scene_trace {
using limbus_managed::Ref;
const Method array_length=ArrayLength,array_get=ArrayGet;
struct Root {
    Ref reference;
    explicit Root(void *p):reference(limbus_managed::retain(0,p)){}
    bool valid()const{return bool(reference);}
};
struct VM {
    int gc=0;
    void *string_new(const char *text) { static std::string storage;storage=text;return &storage; }
    void *call(Method m,void *obj=nullptr,void **args=nullptr){
        if(m==ArrayGet) return static_cast<Event *>(obj)->instances.at(*static_cast<int32_t *>(args[0]));
        return (m==Studio || m==Core)?this:nullptr;
    }
    bool value(Method m,void *obj,bool &out){
        if(m==Valid)out=static_cast<Occurrence *>(obj)->active;
        else if(m==Ready)out=true;
        else if(m==Focused)out=positiveFocus;
        else return false;
        return true;
    }
    bool value(Method m,void *obj,int32_t &out){
        if(m!=ArrayLength)return false;
        out=static_cast<int32_t>(static_cast<Event *>(obj)->instances.size());
        return true;
    }
} api;
Method method(const char *,const char *name,const char *,const char *) {
    const std::string n(name);
    if(n=="getInstanceCount")return BindingCount;
    if(n=="getTimelinePosition")return Timeline;
    if(n=="isOneshot")return Once;
    return 0;
}
Ref box(const char *,void *p){return limbus_managed::retain(0,p);}
bool ok(Method m,void *obj,void **args) {
    switch(m){
    case BindingCount:
        *static_cast<int32_t *>(args[0])=static_cast<int32_t>(static_cast<Event *>(obj)->instances.size());return true;
    case Timeline:
        if(!static_cast<Occurrence *>(obj)->desc->timelineKnown)return false;
        *static_cast<int32_t *>(args[0])=static_cast<int32_t>(timeNow-static_cast<Occurrence *>(obj)->begin);return true;
    case Once: *static_cast<bool *>(args[0])=true;return true;
    case Description:*static_cast<void **>(args[0])=static_cast<Occurrence *>(obj)->desc;return true;
    case Playback:*static_cast<int32_t *>(args[0])=static_cast<Occurrence *>(obj)->active?1:0;return true;
    case FindEvent:
        for(auto *event:current)if("event:/"+event->name==*static_cast<std::string *>(args[0])){
            *static_cast<void **>(args[1])=event;return true;
        }
        return false;
    case GetArray:*static_cast<void **>(args[0])=obj;return true;
    case Gain:
        *static_cast<float *>(args[0])=*static_cast<float *>(args[1])=static_cast<Occurrence *>(obj)->gain;return true;
    case Duration:*static_cast<uint32_t *>(args[0])=static_cast<Event *>(obj)->clip;return true;
    default:return false;
    }
}
}
namespace title_music {
using limbus_managed::Ref;
struct Api {
    Method studio=Studio,core=Core,focused=Focused,ready=Ready,valid=Valid,stockDesc=Description;
    Method state=Playback,event=FindEvent,events=GetArray,gain=Gain,duration=Duration;
    uint32_t ms=1,oneShot=1;
    int32_t playing=1;
    bool bound(){return true;}
};
void *handle(const Ref &r,const char *){return r?r->get():nullptr;}
struct Backend {
    Api &a;
    Ref instance,core,sound,restoreInstance;
    void *description=nullptr,*restoreDescription=nullptr;
    float original=1;
    std::string file;
    int64_t now=0;
    uint32_t customMode=0;
    explicit Backend(Api &v):a(v){}
    limbus_music::Prepare prepare(int){
        auto *event=static_cast<Event *>(description);
        if(!event || !instance || !core)return limbus_music::Prepare::Failed;
        if(now<event->prepareReadyAt)return limbus_music::Prepare::Pending;
        sound=limbus_managed::retain(0,event);
        return limbus_music::Prepare::Ready;
    }
    bool silenceOriginal(int){
        auto *o=static_cast<Occurrence *>(instance->get());
        original=o->gain;o->gain=0;restoreInstance=instance;restoreDescription=description;return true;
    }
    limbus_music::Start start(){
        if(now<static_cast<Event *>(description)->startReadyAt||
                static_cast<Occurrence *>(instance->get())->gain!=0)return limbus_music::Start::Pending;
        started.push_back({static_cast<Occurrence *>(instance->get()),now});
        return limbus_music::Start::Playing;
    }
    bool healthy() {
        auto *event=static_cast<Event *>(description);
        return !event->reportsFailedAt||now<event->reportsFailedAt;
    }
    void cancel(){
        if(sound&&instance)cancelled.push_back({static_cast<Occurrence *>(instance->get()),timeNow});
        sound.reset();
    }
    void restore(){
        if(restoreInstance){
            auto *owner=static_cast<Occurrence *>(restoreInstance->get());
            if(owner->active&&owner->desc==restoreDescription&&owner->gain==0)owner->gain=original;
        }
        restoreInstance.reset();restoreDescription=nullptr;
    }
};
}
#ifdef BYBUS_AUDIO_LEGACY_FIXTURE
#include "LegacySkinVoice.inc"
#else
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusSkinVoice.inc"
#endif

void step(int64_t now) {timeNow=now;skin_voice::poll(now,false);}
void start(Occurrence &o,Event &e,int64_t at) {
    o.desc=&e;o.begin=at;o.active=true;e.instances.push_back(&o);
}
int main(int argc,char **argv) {
    if(argc!=2)return 2;
    const std::string mode=argv[1];
    Event voice("Voice/smalltalk_10315_2"),snd("SFX/UI/Normal/UICancle");
    Occurrence a,b,ambiguous;
    current={&voice,&snd};
    if(mode=="overlap") {
        start(a,voice,995);
        step(1000);step(1032);
        assert(started.size()==1 && started[0].owner==&a);
        start(b,snd,1047);step(1064);step(1096);
        if(started.size()!=2 || started[1].owner!=&b || a.gain!=0 || b.gain!=0){
            std::cerr<<"second stock occurrence did not bind independently\n";return 1;
        }
        generation.clear(); step(2000); // normal generation withdrawal
        assert(a.gain==1 && b.gain==1);
    } else if(mode=="short-output-failure") {
        voice.clip=50;voice.reportsFailedAt=1040;
        start(a,voice,995);
        step(1000);step(1032);step(1064);
        if(started.size()!=1 || a.gain!=1){std::cerr<<"early failure retained a muted stock ticket\n";return 1;}
    } else if(mode=="ambiguous-during-open") {
        start(a,voice,995);step(1000);
        start(ambiguous,voice,1016);step(1032);step(1064);
        if(!started.empty()||a.gain!=1||ambiguous.gain!=1){std::cerr<<"opened an ambiguous stock event\n";return 1;}
    } else if(mode=="late-open") {
        voice.prepareReadyAt=1370;
        start(a,voice,995);
        step(1000);step(1040);step(1290);step(1380);
        if(!started.empty()||a.gain!=1){std::cerr<<"opened a voice outside its fresh occurrence window\n";return 1;}
    } else if(mode=="pending-within-window") {
        voice.startReadyAt=1280;start(a,voice,995);
        step(1000);step(1032);step(1232);
        assert(started.empty()&&a.gain==0);
        step(1295); // Exactly 300ms after the stock occurrence began.
        assert(started.size()==1&&started[0].owner==&a&&a.gain==0);
    } else if(mode=="pending-beyond-window"||mode=="pending-unknown-timeline") {
        voice.timelineKnown=mode=="pending-beyond-window";
        voice.startReadyAt=1370;
        start(a,voice,995);step(1000);step(1032);step(1270);
        assert(started.empty()&&a.gain==0);
        step(1330);step(1380);
        if(!started.empty()||a.gain!=1){std::cerr<<"pending unpause kept stock muted or started a stale line\n";return 1;}
    } else if(mode=="pending-stock-gain-changed") {
        voice.startReadyAt=1370;
        start(a,voice,995);step(1000);step(1032);
        assert(a.gain==0);
        a.gain=0.42f; // A stock mixer write after our mute; it must remain owned by the game.
        step(1330);step(1380);
        const bool closed=std::any_of(cancelled.begin(),cancelled.end(),
            [&](const Started &row){return row.owner==&a&&row.at==1330;});
        if(!started.empty()||a.gain!=0.42f||!closed){
            std::cerr<<"expired unpause failed to release its channel and preserve the stock mixer write\n";return 1;
        }
#ifndef BYBUS_AUDIO_LEGACY_FIXTURE
    } else if(mode=="same-voice-different-art") {
        audioContent="unchanged";
        start(a,voice,995);step(1000);step(1032);
        assert(started.size()==1 && a.gain==0);
        generation="new-art";step(2000);
        assert(started.size()==1 && cancelled.empty() && a.gain==0);
        audioContent="changed";generation="new-voice";step(3000);
        assert(a.gain==1);
    } else if(mode=="many-voices") {
        // The last event in a large selection used to be reached long after
        // the allowed onset. Only its exact playing instance may be muted.
        std::vector<Event> bank;
        bank.reserve(612);
        current.clear();
        for(int i=0;i<612;++i) {
            bank.emplace_back("Voice/battle_"+std::to_string(i));
            current.push_back(&bank.back());
        }
        start(a,bank.back(),995);
        for(int64_t now=1000;now<1295;now+=33)step(now);
        assert(started.size()==1 && started[0].owner==&a && a.gain==0);
        skin_voice::suspend(1300);
        assert(a.gain==1);
    } else if(mode=="global-suspend") {
        start(a,voice,995);step(1000);step(1032);
        assert(a.gain==0);
        skin_voice::suspend(1040);
        assert(a.gain==1);
#endif
    } else return 2;
}
