#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusSkinMetrics.h"
#include <cassert>
#include <limits>

static bool near(float a,float b) { return std::abs(a-b)<0.0001f; }

int main() {
    using namespace limbus_skin;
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
