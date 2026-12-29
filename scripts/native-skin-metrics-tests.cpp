#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusSkinMetrics.h"
#include <cassert>
#include <limits>

static bool near(float a,float b) { return std::abs(a-b)<0.0001f; }

int main() {
    using namespace limbus_skin;
    {
        const std::string keys="10001_normal:512x512;@A1:128x128;@A2:128x128";
        assert(statusTarget(keys,"A1") && statusTarget(keys,"A2"));
        assert(!statusTarget(keys,"A") && !statusTarget(keys,"A1;@A2"));
        assert(!statusTarget("10001_normal:128x128","10001_normal"));
        assert(!statusTarget("@A1:128x1280","A1") && !statusTarget("x@A1:128x128","A1"));
        assert(!statusTarget(keys+";@A2:128x128","A2"));
        assert(atlasBounds(896,128,128,128,1024,1024));
        assert(!atlasBounds(-1,128,128,128,1024,1024));
        assert(!atlasBounds(897,128,128,128,1024,1024));
        assert(!atlasBounds(std::numeric_limits<int>::max(),128,128,128,1024,1024));
    }
    {
        // A trimmed attack ends after its final media key. Holding this clip
        // never falls through to the Animator idle or a sibling renderer.
        const double len=1.350000023841858, at=1.3333333333333348, duration=.05;
        for(double t:{0.,.008,.016,.020,.03224,.049,.05}) {
            const double actual=motionProgress(at+t,len,at,duration,1.,MotionRepeat::Once);
            assert(std::abs(actual-std::min(1.,(at+t)/len))<1e-7);
        }
        assert(motionProgress(at+.03224,len,at,duration,1.,MotionRepeat::Unknown)<0);
        assert(motionProgress(at+.07,len,at,duration,1.,MotionRepeat::Once)<0);
        assert(motionProgress(1.4,len,1.38,duration,1.,MotionRepeat::Once)<0);
        assert(motionProgress(NAN,len,at,duration,1.,MotionRepeat::Once)<0);
        assert(motionProgress(.2,0,0.,duration,1.,MotionRepeat::Loop)<0);
        assert(motionProgress(-1.,len,at,duration,1.,MotionRepeat::Once)<0);
        assert(std::abs(motionProgress(1.125,1.,.75,.25,1.5,MotionRepeat::Loop)-.125)<1e-8);
    }
    {
        DominantClip clip;
        assert(clip.selected()==-1 && !clip.push(0,NAN) && !clip.push(0,-1));
        assert(clip.push(0,.25f) && clip.selected()==0);
        assert(clip.push(1,.25f) && clip.selected()==-1);
        assert(clip.push(2,.50f) && clip.selected()==2);
        assert(clip.push(3,0) && clip.selected()==2);
    }
    {
        PoseCache frames;
        assert(!frames.remember("miss",""));
        for(int i=0;i<640;++i)frames.remember(std::to_string(i),"pose-"+std::to_string(i));
        assert(frames.size()==640 && *frames.lookup("0")=="pose-0");
        for(int i=640;i<2600;++i) {
            const auto name=std::to_string(i);
            assert(*frames.remember(name,"clip"+name)=="clip"+name);
            assert(*frames.lookup("0")=="pose-0");
            assert(!frames.lookup("1") && frames.size()==640);
        }
        assert(*frames.remember("1","rebound")=="rebound");
        frames.clear();
        assert(!frames.lookup("1") && !frames.lookup("0") && frames.size()==0);
    }
    // Trail meshes snapshot a renderer separately from the camera. Rebind only
    // the same body, preserve siblings, and never undo somebody else's update.
    {
        int body=0, fx=1, replacement=2, other=3;
        void *slots[]={&fx,&body,&other};
        auto read=[&](int i){return slots[i];};
        auto write=[&](int i,void *v){slots[i]=v;return true;};
        const int slot=trailSlot(3,&body,&replacement,read);
        assert(slot==1 && swapTrailSource(3,slot,&body,&replacement,read,write));
        assert(slots[0]==&fx && slots[1]==&replacement && slots[2]==&other);
        assert(trailSlot(3,&body,&replacement,read)==-1);
        assert(swapTrailSource(3,slot,&replacement,&body,read,write));
        slots[1]=&other;
        assert(!swapTrailSource(3,slot,&replacement,&body,read,write)&&slots[1]==&other);
        assert(trailSlot(3,&body,&replacement,read)==-1);
        slots[1]=slots[2]=&body;
        assert(trailSlot(3,&body,&replacement,read)==-1);
        assert(trailSlot(33,&body,&replacement,read)==-1);
        assert(!swapTrailSource(3,3,&body,&replacement,read,write));
        assert(!swapTrailSource(3,1,&body,&replacement,read,[](int,void *){return true;}));
    }
    // Grounding is based on visible pixels, including sprites with transparent padding.
    assert(near(plantedShift(0.f,2.f,2.f,.75f),-1.f));
    assert(near(plantedShift(4.f,5.f,2.f,.75f),0.f));
    assert(near(plantedShift(3.f,4.f,2.f,1.f),1.f));
    assert(!plantedShift(0.f,5.f,2.f,.75f));
    assert(!plantedShift(0.f,2.f,2.f,.25f));
    assert(!plantedShift(std::numeric_limits<float>::quiet_NaN(),1.f,2.f,1.f));
    assert(directMotion("10203","10203","",true));
    assert(directMotion("10203","10203","10203",true));
    assert(!directMotion("10203","10203","11111",true));
    assert(!directMotion("10203","10203","",false));
    assert(!directMotion("10203","","",true));
    assert(!directMotion("10203","10204","",true));
    assert(!directMotion("","","",true));
    assert(!directMotion("1234_","1234_","",true));
    assert(layeredBody("idle_f1_l2_b") && !layeredBody("idle_f1_l1_p2"));
    assert(!layeredBody("idle_f2_l2_b") && !layeredBody("skill1_f1_l2_b"));
    assert(near(heightFit(1.226f,.768f),1.226f/.768f));
    Metrics original{}, reduced{};
    // Same pose at two canvas resolutions. The 21% clear gutter used to
    // remain below the sole after copying a stock 0.5% pivot.
    for (int size : {512,1536}) {
        assert(metrics(378,484,163,2.30f,100,size,size,-8,0,2.4f,size,size,original));
        const auto oldX=original.x;
        assert(registerBody(original,2.30f,484,.79f,0,size));
        assert(near(original.y,.21f)&&near(original.localY,0)&&original.x==oldX);
        assert(registerBody(original,2.30f,484,.79f,-14,1536));
        assert(near(original.y,.21f+14.f/1536));
        const auto unchanged=original.y;
        assert(!registerBody(original,-60,484,.79f,0,size));
        assert(!registerBody(original,105,484,.79f,0,size));
        assert(!registerBody(original,2,484,.4f,0,size));
        assert(!registerBody(original,2,484,.79f,100,size));
        assert(!registerBody(original,2,484,1.f,0,size));
        assert(!registerBody(original,2,0,.79f,0,size));
        assert(original.y==unchanged);
    }
    float sx=0,sy=0;
    for(auto w : {647,323}) {
        int h=w==647?1007:504;
        assert(placement(-6.47f,10.07f,.537561f,.065769f,w,h,original,sx,sy));
        assert(near(w*sx/original.ppu,-6.47f) && near(h*sy/original.ppu,10.07f));
        assert(near(original.x,.537561f) && near(original.y,.065769f));
    }
    assert(placement(3.f,-4.f,-.1f,1.2f,300,400,reduced,sx,sy));
    assert(near(reduced.localX,.3f) && near(reduced.localY,.8f));
    assert(!placement(0,3,.3f,.2f,30,40,reduced,sx,sy));
    assert(!placement(4,3,std::numeric_limits<float>::quiet_NaN(),0,30,40,reduced,sx,sy));
    for (const float zoom : {.837f, 1.f, 1.229f}) {
        for (const int h : {768, 1536}) {
            assert(metrics(300,300,150,120,100,1536,h,-45,47,zoom,1536,h,original));
            assert(metrics(300,300,150,120,100,1536,h,-45,47,zoom,512,h/3,reduced));
            assert(near(original.x,reduced.x) && near(original.y,reduced.y));
            assert(near(original.x,.5f+45.f/1536));
            assert(near(original.y,.4f-47.f/h));
            assert(near(1536/original.ppu,512/reduced.ppu));
            const float defaultPpu=100.f;
            assert(near(512/defaultPpu*(defaultPpu/reduced.ppu),3.f*zoom));
        }
    }
    // Low motion pivots and off-centre frames preserve the exact world-space
    // displacement even if the upload is reduced or the pivot crosses an edge.
    assert(metrics(832,560,462,7,100,1792,1344,-22,56,1.032f,512,384,reduced));
    assert(reduced.y==0 && reduced.localY>0 && reduced.localX==0);
    assert(near(reduced.localY,(56.f/1344-7.f/560)*384/reduced.ppu));
    assert(metrics(832,560,462,7,100,1792,1344,-22,56,1.032f,1792,1344,original));
    assert(near(reduced.localY,original.localY));
    assert(metrics(512,512,512,512,100,512,512,-32,-16,1,512,512,reduced));
    assert(near(reduced.localX,-.32f)&&near(reduced.localY,-.16f));
    assert(!metrics(512,512,12,17,100,512,512,NAN,0,1,512,512,reduced));
    // A 1024-pixel idle with 113 transparent rows must not hover, including at k==1.
    assert(near(standingShift(1,1,1,1,911.f/1024.f),-226.f/1024.f));
    assert(near(standingShift(1,1,1,1,1),0.f));
    assert(near(standingShift(3,1,2,1,.75f),.5f));
    assert(standingShift(1,1,20,1,.75f)==0.f && standingShift(1,1,1,1,NAN)==0.f);
    StandingScale first,second;
    assert(!first.observe("skill1_1",1.f,5.f) && !first.measured);
    assert(!first.observe("idle",NAN,2.f) && !first.observe("idle",1.f,0.f));
    assert(first.observe("idle",1.395f,2.5175f));
    const float locked=first.factor;
    assert(near(locked*2.5175f,1.395f*4.f/3.f));
    assert(!first.observe("move",1.f,8.f) && !first.observe("idle",1.f,2.f) && first.factor==locked);
    assert(second.observe("idle_f1_l1_b",1.31f,3.52f) && second.factor<locked);
    assert(-6.47f*locked<0.f && near((10.65f*locked)/(10.07f*locked),10.65f/10.07f));
    StandingScale third;
    assert(third.observe("Default",1.f,1.12f) && third.factor==1.f);
    assert(heightFit(1,1.1f)==1.f && heightFit(0,2)==1.f && near(heightFit(1,4),.25f));
    assert(near(heightFit(1,.25f),4.f) && near(heightFit(1,.4f),2.5f));
    assert(heightFit(1,.7f)==1.f && heightFit(1,0)==1.f && heightFit(1,.1f)==4.f);
    assert(heightFit(1,std::numeric_limits<float>::quiet_NaN())==1.f);
    assert(!metrics(300,300,100,125,0,1500,1500,0,0,1,512,512,reduced));
    assert(!metrics(300,300,100,125,100,1500,1500,5000,0,1,512,512,reduced));
    assert(!metrics(300,300,100,125,100,1500,1500,0,0,0,512,512,reduced));
}
