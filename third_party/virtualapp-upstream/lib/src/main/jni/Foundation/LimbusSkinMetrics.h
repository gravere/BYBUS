#pragma once
#include <algorithm>
#include <cmath>
#include <cstddef>
#include <string>
#include <map>
#include <list>
#include <utility>

namespace limbus_skin {
// Unity can report both sides of a blend on one render. A tied or
// invalid weight never chooses an unrelated frame from a different pose.
struct DominantClip {
    float best=0;
    int index=-1;
    bool tied=false;
    bool push(int slot,float weight) {
        if(!std::isfinite(weight)||weight<0 || weight>1.001f)return false;
        if(weight>best+0.00001f){index=slot;best=weight;tied=false;}
        else if(weight>0 && std::abs(weight-best)<=0.00001f)tied=true;
        return true;
    }
    int selected() const {return tied?-1:index;}
};

// Timeline can trim a clip past its media end. During a hit stop the
// renderer holds that final sample even when the Animator is already idle.
// Only accept samples within the participating segment (including its Hold).
enum class MotionRepeat { Unknown, Once, Loop };
inline double motionProgress(double local, double length, double offset, double duration,
                             double scale, MotionRepeat repeat) {
    if (!std::isfinite(local) || !std::isfinite(length) || !std::isfinite(offset) ||
        !std::isfinite(duration) || !std::isfinite(scale) || !(length>0 && length<3600) ||
        local<0 || offset<0 || duration<=0 || scale<=0) return -1;
    const double value=local/length;
    if(value<=1) return value;
    const double end=offset+duration*scale;
    if(!std::isfinite(end) || local>end+1e-6) return -1;
    if(repeat==MotionRepeat::Loop) return std::fmod(local,length)/length;
    if(value<=1.00001 || (repeat==MotionRepeat::Once && offset<=length+1e-6)) return 1;
    return -1;
}

// TMP may use the same keyword name in several contexts. Only a complete
// entry explicitly provided by the active appearance can claim a cell.
inline bool statusTarget(const std::string &wire,const std::string &name) {
    if(name.empty() || name.size()>64 ||
       name.find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_")!=std::string::npos)
        return false;
    const auto token="@"+name+":128x128";
    const auto at=wire.find(token);
    if(at==std::string::npos || (at&&wire[at-1]!=';'))return false;
    const auto end=at+token.size();
    return (end==wire.size()||wire[end]==';') && wire.find(token,end)==std::string::npos;
}
inline bool atlasBounds(int x,int y,int w,int h,int cols,int rows) {
    return cols>0&&rows>0&&w>0&&h>0&&w<=cols&&h<=rows&&
           x>=0&&y>=0&&x<=cols-w&&y<=rows-h;
}

// Metadata only, never Unity assets. A long session must still be able to
// resolve a new clip after the first map's poses have filled the cache.
class PoseCache {
    static constexpr std::size_t capacity=640;
    std::list<std::string> used;
    struct Entry { std::string wire; std::list<std::string>::iterator at; };
    std::map<std::string,Entry> entries;
public:
    PoseCache()=default;
    PoseCache(const PoseCache&)=delete;
    PoseCache &operator=(const PoseCache&)=delete;
    std::size_t size() const {return entries.size();}
    void clear() {entries.clear();used.clear();}
    const std::string *lookup(const std::string &key) {
        auto hit=entries.find(key);
        if(hit==entries.end())return nullptr;
        used.splice(used.begin(),used,hit->second.at);
        return &hit->second.wire;
    }
    const std::string *remember(const std::string &key,std::string wire) {
        if(wire.empty())return nullptr;
        if(auto hit=lookup(key))return hit;
        if(entries.size()==capacity){entries.erase(used.back());used.pop_back();}
        used.push_front(key);
        auto it=entries.emplace(key,Entry{std::move(wire),used.begin()}).first;
        return &it->second.wire;
    }
};

// An atlas is a packing detail. A non-atlas motion is eligible only when
// CharacterAppearance still points to this exact renderer and its ID is unique.
inline bool directMotion(const std::string& target,const std::string& appearance,
                         const std::string& atlasOwner,bool sameRenderer) {
    return sameRenderer && target.size()==5 && target.find_first_not_of("0123456789")==std::string::npos &&
           target==appearance && (atlasOwner.empty()||atlasOwner==target);
}
inline bool layeredBody(const std::string &name) {
    return name.size()==12 && name.compare(0,9,"idle_f1_l")==0 &&
        name[9]>='1' && name[9]<='9' && name.compare(10,2,"_b")==0;
}
// Unity bounds include transparent canvas padding. Match visible feet in
// world coordinates only on a confirmed standing pose; reject bad bounds.
inline float standingShift(float stockY,float stockHalf,float drawY,float drawHalf,float inkBottom) {
    if(!(inkBottom>=.5f && inkBottom<=1.f && stockHalf>0 && drawHalf>0 &&
         std::isfinite(stockHalf) && std::isfinite(drawHalf)))return 0;
    const float delta=stockY-stockHalf-(drawY+drawHalf*(1.f-2.f*inkBottom));
    return std::isfinite(delta)&&std::abs(delta)<2*stockHalf ? delta:0.f;
}
// Distance from the actual opaque sole to the previously measured floor of
// this actor. Bounds come from the current frame, including any animated scale.
inline float plantedShift(float groundY,float drawY,float half,float bottom) {
    if(!(bottom>=.5f&&bottom<=1.f&&half>.001f&&std::isfinite(half)))return 0;
    const float delta=groundY-(drawY+half*(1.f-2.f*bottom));
    return std::isfinite(delta)&&std::abs(delta)>.0001f&&std::abs(delta)<half*2.f?delta:0;
}
// A trail keeps a private set of sprite sources. Only redirect the one
// main-body reference; another layer or an ambiguous pair is never a match.
template<class Read>
inline int trailSlot(int count,void *body,void *display,Read read) {
    if(!body||!display||body==display||count<1||count>32)return -1;
    int slot=-1;
    for(int i=0;i<count;i++){
        auto item=read(i);
        if(item==display)return -1;
        if(item!=body)continue;
        if(slot!=-1)return -1;
        slot=i;
    }
    return slot;
}
template<class Read,class Write>
inline bool swapTrailSource(int count,int slot,void *expected,void *target,Read read,Write write) {
    return slot>=0&&slot<count&&count<=32&&expected&&target&&expected!=target&&
           read(slot)==expected&&write(slot,target)&&read(slot)==target;
}
struct Metrics {
    float x, y, ppu, localX, localY;
};
// The old pivot is expressed in the stock crop. For a foot-registered
// body sprite, applying it directly to an expanded transparent PNG raises
// the entire actor. Register the visible bottom in the sprite's own space;
// leave the animated transform (including a jump), rotation and x offset alone.
inline bool registerBody(Metrics &shape,float stockPivot,float stockHeight,
                         float inkBottom,float offsetY,float canvasHeight) {
    if(!(stockHeight>0.f&&canvasHeight>0.f&&inkBottom>=.5f&&inkBottom<=1.f&&
         std::abs(stockPivot)<=.035f*stockHeight&&std::abs(offsetY)<=.05f*canvasHeight))return false;
    const float padding=1.f-inkBottom;
    if(padding<=.005f)return false;
    // Preserve small authored adjustments in source-pixel units. Do not
    // correct a large intentional displacement or an already cropped pose.
    const float y=padding-offsetY/canvasHeight;
    if(!(y>=0.f&&y<=1.f))return false;
    shape.y=y;
    shape.localY=0.f;
    return true;
}
// Offsets from image packs are in the source canvas, not in the resampled
// texture or the game's trimmed sprite. Bundle redirects use the stock frame.
inline bool metrics(float stockW, float stockH, float pivotX, float pivotY, float originalPpu,
                    float canvasW, float canvasH, float dx, float dy, float zoom,
                    int w, int h, Metrics &out) {
    if (!(stockW>0 && stockH>0 && canvasW>0 && canvasH>0 && zoom>0 &&
          originalPpu>0 && originalPpu<=10000 && w>0 && h>0)) return false;
    const float x=pivotX/stockW-dx/canvasW, y=pivotY/stockH-dy/canvasH;
    const float density=originalPpu*std::max(w/stockW,h/stockH)/zoom;
    if (!(density>0 && density<=100000 && std::isfinite(zoom) &&
          std::abs(dx)<=canvasW && std::abs(dy)<=canvasH &&
          x>=-1 && x<=2 && y>=-1 && y<=2)) return false;
    // A trimmed stock pose often has its origin at the feet. A perfectly
    // valid pack offset can therefore put the desired pivot outside the
    // sprite. Keep Sprite.Create in range and carry just the remainder on
    // the presentation child, in local units independent of upload density.
    const float px=std::max(0.f,std::min(1.f,x)), py=std::max(0.f,std::min(1.f,y));
    out={px,py,density,(px-x)*w/density,(py-y)*h/density};
    return std::isfinite(out.localX) && std::isfinite(out.localY);
}
// Width and height include the imported renderer's signed transform relative
// to the stock one. Use logical units so trimming and resampling cannot change
// size or turn the pose around. Keep pivots outside a crop as local offsets.
inline bool placement(float width,float height,float x,float y,int w,int h,
                      Metrics &out,float &sx,float &sy) {
    if(!(w>0 && h>0 && std::abs(width)>=.01f && std::abs(width)<=96.f &&
         std::abs(height)>=.01f && std::abs(height)<=96.f &&
         x>=-1.f && x<=2.f && y>=-1.f && y<=2.f))return false;
    const float px=std::max(0.f,std::min(1.f,x)),py=std::max(0.f,std::min(1.f,y));
    const float density=std::max(1.f,std::min(10000.f,w/std::abs(width)));
    sx=width*density/w;sy=height*density/h;
    out={px,py,density,(px-x)*width,(py-y)*height};
    return true;
}
// Calibrate once against the actual standing mesh. A redirected enemy can
// occupy several player slots. Allow headroom for costume and props, but
// never refit an attack, weapon trail or hit reaction to that same height.
struct StandingScale {
    float factor=1.f;
    bool measured=false;
    bool observe(const std::string &pose,float stockHalf,float modHalf) {
        if(measured || (pose!="idle" && pose!="Default" && pose!="default" && !layeredBody(pose)) ||
           !std::isfinite(stockHalf) || !std::isfinite(modHalf) || stockHalf<=.001f || modHalf<=.001f)return false;
        const float ratio=stockHalf/modHalf;
        if(!std::isfinite(ratio) || ratio<.05f || ratio>20.f)return false;
        factor=std::min(1.f,ratio*(4.f/3.f));
        measured=true;
        return true;
    }
};
inline float heightFit(float source, float child) {
    if (!(std::isfinite(source) && std::isfinite(child) && source>0.001f && child>0.001f))return 1.f;
    // A hidden, tightly trimmed motion sprite can be a small fraction of
    // the actual idle mesh. Use that mesh only for clear size outliers.
    if (child<source*.68f) return std::min(4.f,source/child);
    return child>source*1.15f?source/child:1.f;
}
constexpr size_t idleBudget=28u*1024u*1024u;
} // namespace limbus_skin
