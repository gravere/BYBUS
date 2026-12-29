// Read the track bound to this particular Animator. A Timeline can drive the
// motion while Animator.GetCurrentAnimatorClipInfo still reports its idle state.
// Keep only checked clip geometry for the lifetime of this actor + asset.
struct MotionTimeline {
    struct Segment {
        Ref track,clip;
        std::string name;
        double start,duration,clipIn,scale,length;
        limbus_skin::MotionRepeat repeat;
        bool visual;
    };
    Ref director,asset;
    std::vector<Segment> segments;
    bool checked=false;
    std::string lastName,assetName;
    double lastTime=-1;
    static bool seconds(void *object,const char *prop,const char *field,double &out) {
        if(!object)return false;
        if(auto f=typed_field(object,field,"System.Double")){
            api.field_value(object,f,&out);
        } else if(!api.value(api.method(api.object_class(object),prop,"","System.Double",false,true),object,out))return false;
        return std::isfinite(out);
    }
    static bool isType(void *value,const char *name) {
        const auto cls=api.klass(name);
        return value && cls && api.assignable(cls,api.object_class(value));
    }
    template<class Visit> static void each(void *owner,const char *field,const char *kind,Visit visit) {
        auto list=keep(list_field(owner,field,kind));
        if(!list)return;
        int32_t n=0;
        if(!get_int(list->get(),"get_Count",n)||n<=0||n>128)return;
        const auto itemType=std::string(kind)+"[]";
        auto values=keep(ref_field(list->get(),"_items",itemType.c_str()));
        if(values&&length(values->get())>=n){
            for(int i=0;i<n;++i)if(auto entry=keep(element(values->get(),i)))visit(entry);
            return;
        }
        auto item=api.method(api.object_class(list->get()),"get_Item","System.Int32",kind);
        if(!item)return;
        for(int32_t i=0;i<n;++i) {
            void *args[]={&i};
            auto entry=keep(api.call(item,list->get(),args));
            if(entry&&entry->get())visit(entry);
        }
    }
    bool bound(const Ref &track,const Ref &animator) const {
        static const Method binding=find("UnityEngine.Playables.PlayableDirector","GetGenericBinding",
                                         "UnityEngine.Object","UnityEngine.Object");
        if(!binding||!track||!track->get()||!animator||!animator->get())return false;
        void *args[]={track->get()};
        auto target=keep(api.call(binding,director->get(),args));
        return target && (target->get()==animator->get() ||
            (get_game_object && api.call(get_game_object,animator->get())==target->get()));
    }
    // Binding describes a target, not participation. Alternate appearances
    // can bind the same Animator twice. Track and group mute may change while
    // the asset and its clip layout remain unchanged.
    static bool trackEnabled(const Ref &track,uint32_t &state) {
        static const Method hierarchy=find("UnityEngine.Timeline.TrackAsset","get_mutedInHierarchy","","System.Boolean");
        if(!track||!track->get())return false;
        bool muted=false;
        if(!hierarchy||!api.value(hierarchy,track->get(),muted)) {
            static const Method parent=find("UnityEngine.Timeline.TrackAsset","get_parent","","UnityEngine.Playables.PlayableAsset");
            auto node=track;
            for(int depth=0;depth<16;++depth) {
                if(!bool_field(node->get(),"m_Muted",muted)||!parent)return false;
                if(muted)break;
                auto next=keep(api.call(parent,node->get()));
                if(!next||!isType(next->get(),"UnityEngine.Timeline.TrackAsset"))break;
                if(depth==15||next->get()==node->get())return false;
                node=next;
            }
        }
        state|=muted?4096u:8192u;
        return !muted;
    }
    static limbus_skin::MotionRepeat repetition(void *source,void *animation) {
        using Mode=limbus_skin::MotionRepeat;
        auto field=api.field(api.object_class(source),"m_Loop");
        if(!field || (api.field_flags(field)&0x10u))return Mode::Unknown;
        const auto type=api.type(api.field_type(field));
        if(type!="UnityEngine.Timeline.AnimationPlayableAsset/LoopMode" &&
           type!="UnityEngine.Timeline.AnimationPlayableAsset+LoopMode" &&
           type!="UnityEngine.Timeline.AnimationPlayableAsset.LoopMode")return Mode::Unknown;
        int32_t mode=-1;
        api.field_value(source,field,&mode);
        if(mode==1)return Mode::Loop;
        if(mode==2)return Mode::Once;
        if(mode!=0)return Mode::Unknown;
        static const Method looping=find("UnityEngine.Motion","get_isLooping","","System.Boolean");
        bool loop=false;
        return looping && api.value(looping,animation,loop)?(loop?Mode::Loop:Mode::Once):Mode::Unknown;
    }
    void collect(const Ref &track,const Ref &animator,uint32_t &state) {
        if(!isType(track->get(),"UnityEngine.Timeline.AnimationTrack"))return;
        state|=4;
        if(!bound(track,animator))return;
        state|=8;
        const auto add=[&](const Ref &clip) {
            if(segments.size()>=128)return;
            state|=16;
            auto source=keep(model_field(clip->get(),"m_Asset","UnityEngine.Timeline.AnimationPlayableAsset"));
            if(!source)return;
            auto animation=keep(model_field(source->get(),"m_Clip","UnityEngine.AnimationClip"));
            if(!animation)return;
            state|=32;
            float len=0;
            static const Method getLength=find("UnityEngine.AnimationClip","get_length","","System.Single");
            Segment s{track,clip,nameOf(animation),0,0,0,1,0,limbus_skin::MotionRepeat::Unknown,false};
            if(!api.value(getLength,animation->get(),len)||!(len>0&&len<3600)||s.name.empty()||
               s.name.find('|')!=std::string::npos||
               !seconds(clip->get(),"get_start","m_Start",s.start)||
               !seconds(clip->get(),"get_duration","m_Duration",s.duration)||s.duration<=0||
               !seconds(clip->get(),"get_timeScale","m_TimeScale",s.scale)||s.scale<=0||
               !seconds(clip->get(),"get_clipIn","m_ClipIn",s.clipIn))return;
            s.length=len;
            if(s.clipIn+s.duration*s.scale>len)
                s.repeat=repetition(source->get(),animation->get());
            segments.emplace_back(std::move(s));state|=64;
        };
        auto cache=keep(ref_field(track->get(),"m_ClipsCache","UnityEngine.Timeline.TimelineClip[]"));
        if(!cache){
            static const Method clips=find("UnityEngine.Timeline.TrackAsset","get_clips","","UnityEngine.Timeline.TimelineClip[]");
            if(clips)cache=keep(api.call(clips,track->get()));
        }
        int n=cache?length(cache->get()):0;
        if(n>0&&n<=128){
            for(int i=0;i<n;++i)if(auto c=keep(element(cache->get(),i)))add(c);
        } else each(track->get(),"m_Clips","UnityEngine.Timeline.TimelineClip",add);
    }
    template<class Match> std::string lookup(const Ref &animator,uint32_t &state,bool authored,const std::vector<std::string> *visualClips,Match match) {
        lastName.clear();lastTime=-1;
        if(!checked){
            checked=true;
            auto cls=api.klass("UnityEngine.Playables.PlayableDirector");
            if(!cls||!get_component)return {};
            auto type=keep(api.type_object(api.class_type(cls)));
            if(!type)return {};
            void *args[]={type->get()};
            director=keep(api.call(get_component,animator->get(),args));
        }
        if(!director||!director->get()||!live(director->get()))return {};
        state|=1;
        static const Method getAsset=find("UnityEngine.Playables.PlayableDirector","get_playableAsset","","UnityEngine.Playables.PlayableAsset");
        static const Method getTime=find("UnityEngine.Playables.PlayableDirector","get_time","","System.Double");
        auto current=keep(api.call(getAsset,director->get()));
        if(!current||!isType(current->get(),"UnityEngine.Timeline.TimelineAsset"))return {};
        state|=2;
        if(!asset||asset->get()!=current->get()){
            asset=current;segments.clear();
            assetName=nameOf(asset);
            const std::string clone="(Clone)";
            if(assetName.size()>clone.size()&&assetName.compare(assetName.size()-clone.size(),clone.size(),clone)==0)
                assetName.resize(assetName.size()-clone.size());
            if(assetName.size()>180||assetName.find('|')!=std::string::npos)assetName.clear();
            // Top-level tracks may be groups. The director binds the output
            // tracks, whose public enumeration also includes nested animations.
            static const Method count=find("UnityEngine.Timeline.TimelineAsset","get_outputTrackCount","","System.Int32");
            static const Method output=find("UnityEngine.Timeline.TimelineAsset","GetOutputTrack","System.Int32","UnityEngine.Timeline.TrackAsset");
            const auto visit=[&](const Ref &track){
                if(!track||!track->get())return;
                state|=512;
                if(std::any_of(segments.begin(),segments.end(),[&](const Segment &s){
                    return s.track->get()==track->get();
                }))return;
                collect(track,animator,state);
            };
            int32_t n=0;
            if(count&&output&&api.value(count,asset->get(),n)&&n>0&&n<=128) {
                state|=1024;
                for(int32_t i=0;i<n;++i) {
                    void *args[]={&i};
                    visit(keep(api.call(output,asset->get(),args)));
                }
            }
            if(segments.empty()){
                for(const char *field:{"m_CacheOutputTracks","m_CacheFlattenedTracks","m_OutputTracks"}){
                    auto tracks=keep(ref_field(asset->get(),field,"UnityEngine.Timeline.TrackAsset[]"));
                    n=tracks?length(tracks->get()):0;
                    if(n<=0||n>128)continue;
                    for(int i=0;i<n;++i)visit(keep(element(tracks->get(),i)));
                    if(!segments.empty())break;
                }
            }
            if(segments.empty())each(asset->get(),"m_Tracks","UnityEngine.ScriptableObject",visit);
            // Transform-only tracks can share the Animator. They have no
            // sprite keys and must not supply the body's clock or clip bounds.
            bool indexed=false;
            if(visualClips)for(auto &s:segments) {
                s.visual=std::binary_search(visualClips->begin(),visualClips->end(),s.name);
                indexed|=s.visual;
            }
            // Legacy exports may have only projected director rules.
            if(!indexed)for(auto &s:segments)s.visual=true;
        }
        if(segments.empty())return {};
        double t=0;
        if(!api.value(getTime,director->get(),t)||!std::isfinite(t)||t<0)return {};
        state|=128;
        // Directors keep rendering a sample between authored segments,
        // frequently for the entire hit stop. Let Unity decide whether this
        // clip contributes and how its pre/post, scale and clip-in transform
        // the director clock. A track can hold a pose after the last key.
        static const Method extra=find("UnityEngine.Timeline.TimelineClip","IsExtrapolatedTime",
                                       "System.Double","System.Boolean");
        static const Method local=find("UnityEngine.Timeline.TimelineClip","ToLocalTime",
                                       "System.Double","System.Double");
        void *args[]={&t};
        std::string key;
        void *previousTrack=nullptr;
        bool participates=false;
        bool triedAuthor=false;
        for(auto &s:segments) {
            if(!s.visual)continue;
            // Segments are contiguous per output track. Evaluate its current
            // hierarchy once per sample, before resolving or prefetching art.
            if(previousTrack!=s.track->get()) {
                previousTrack=s.track->get();
                participates=trackEnabled(s.track,state)&&bound(s.track,animator);
            }
            if(!participates)continue;
            auto clip=s.clip->get();
            if(!clip)continue;
            const bool inside=t>=s.start&&t<s.start+s.duration;
            double sample=(t-s.start)*s.scale+s.clipIn;
            if(!inside){
                bool contributes=false;
                if(extra&&api.value(extra,clip,contributes,args)) {
                    if(!contributes&&t!=s.start+s.duration)continue;
                } else {
                    // Stripped builds can still prove a Hold from the two
                    // typed fields. Never extend into another track's gap.
                    const bool pre=t<s.start;
                    auto field=api.field(api.object_class(clip),pre?"m_PreExtrapolationMode":"m_PostExtrapolationMode");
                    auto spanField=typed_field(clip,pre?"m_PreExtrapolationTime":"m_PostExtrapolationTime","System.Double");
                    if(!field||!spanField||(api.field_flags(field)&0x10u))continue;
                    const auto type=api.type(api.field_type(field));
                    if(type!="UnityEngine.Timeline.TimelineClip/ClipExtrapolation"&&
                       type!="UnityEngine.Timeline.TimelineClip+ClipExtrapolation"&&
                       type!="UnityEngine.Timeline.TimelineClip.ClipExtrapolation")continue;
                    int32_t mode=0;double span=0;
                    api.field_value(clip,field,&mode);api.field_value(clip,spanField,&span);
                    const double distance=pre?s.start-t:t-(s.start+s.duration);
                    if(mode!=1||!(span>=distance))continue;
                }
                // Extrapolations beyond the end are valid only if Unity can
                // convert them, or the exact Hold path above has been proven.
                if(!local&&extra)continue;
                sample=(t<s.start?0.0:s.duration)*s.scale+s.clipIn;
            }
            if(local&&!api.value(local,clip,sample,args))continue;
            if(!inside)state|=2048;
            const double normalized=limbus_skin::motionProgress(sample,s.length,s.clipIn,s.duration,s.scale,s.repeat);
            if(normalized<0)continue;
            if(sample>s.length*1.00001 && s.repeat==limbus_skin::MotionRepeat::Once)state|=32768u;
            state|=256;
            lastName=s.name;lastTime=normalized;
            // Retimed appearances can replace an entire sequence with clips
            // from other controllers. Use progress on this bound track only;
            // never alter the game's own skill timing, events or transforms.
            if(authored&&!triedAuthor&&!assetName.empty()) {
                triedAuthor=true;
                double first=s.start,last=s.start+s.duration;
                for(const auto &part:segments)if(part.visual&&part.track->get()==s.track->get()){
                    first=std::min(first,part.start);
                    last=std::max(last,part.start+part.duration);
                }
                if(last>first) {
                    auto body=match(assetName,std::max(0.0,std::min(1.0,(t-first)/(last-first))),true);
                    if(!body.empty()){state|=16384u;return body;}
                }
            }
            auto value=match(s.name,std::min(1.0,normalized));
            if(value.empty())continue;
            if(!key.empty()&&key!=value)return {};
            key=value;
        }
        return key;
    }
};
