#include "LimbusEgoPassiveWidth.h"
#include <cassert>
#include <cstdio>
#include <vector>

namespace restore_test {
using limbus_ego_passive_width::Owned;
struct Node { int id; float width,x,y; bool stretched; };
Node area{1,878.7f,171.75f,10,false}, panel{2,878.7f,0,20,false}, text{3,878.7f,0,30,false};
struct TmpComponentState { Owned passive_width,passive_panel_width,passive_text_width; } state;
std::vector<int> restored;
int failed=0;
const void *g_component_get_transform_info=&panel,*g_tmp_get_rect_transform_info=&text,
    *g_ego_width_panel=&panel,*g_ego_width_get_position=&area;
bool find_tmp_component_state(void *,TmpComponentState *out){*out=state;return true;}
void save_tmp_layout_state(void *,const TmpComponentState &s){state=s;}
void *ego_width_title_row(void *,void *){return &area;}
void *ego_width_field(void *,const void *){return &panel;}
void *invoke_object_getter(const void *getter,void *node){return getter==&text?&text:node;}
struct Rect { bool valid; float width; };
Rect read_component_rect(void *node,const void *){return {node!=nullptr,node?static_cast<Node*>(node)->width:0};}
bool ego_width_vec2(void *node,const void *,float (&p)[2]) {
    if(!node)return false;auto n=static_cast<Node*>(node);p[0]=n->x;p[1]=n->y;return true;
}
int component_id(void *node){return node?static_cast<Node*>(node)->id:0;}
bool ego_width_set(void *node,float width,float x,float y) {
    auto n=static_cast<Node*>(node);if(n->id==failed)return false;
    if(n==&area)for(auto c:{&panel,&text})if(c->stretched)c->width+=width-n->width;
    restored.push_back(n->id);n->width=width;n->x=x;n->y=y;return true;
}
#include "runtime-passive-restore-under-test.inc"
void run() {
    auto reset=[](){area={1,878.7f,171.75f,10,false};panel={2,878.7f,0,20,false};text={3,878.7f,0,30,false};
        state={{1,735.2f,100,878.7f,171.75f},{2,735.2f,0,878.7f,0},{3,735.2f,0,878.7f,0}};restored.clear();failed=0;};
    reset();restore_passive_width(&area,&text);
    assert((restored==std::vector<int>{3,2,1}));
    assert(area.width==735.2f&&area.x==100&&panel.width==735.2f&&text.width==735.2f);
    assert(text.y==30&&panel.y==20&&area.y==10&&!state.passive_width.id);
    restore_passive_width(&area,&text);assert(restored.size()==3);
    reset();panel.width=900;restore_passive_width(&area,&text);
    assert(panel.width==900); // Stock replacement is not overwritten.
    reset();panel.stretched=text.stretched=true;state.passive_panel_width={};state.passive_text_width={};
    restore_passive_width(&area,&text);assert(panel.width==735.2f&&text.width==735.2f);
    reset();failed=2;restore_passive_width(&area,&text);assert(area.width==878.7f&&state.passive_width.id);
    failed=0;restore_passive_width(&area,&text);assert(area.width==735.2f&&!state.passive_width.id);
}
}

int main(){
    restore_test::run();
    using namespace limbus_ego_passive_width;
    // Both graphics share row 3 inside box 1; body 4 is a sibling, not a title.
    int parents[]={0,0,3,1,1,3,0};
    auto parent=[&](int node){return parents[node];};
    assert(shared_row(2,5,parent)==3);
    assert(shared_row(2,3,parent)==3);
    assert(shared_row(2,6,parent)==0);
    assert(shared_row(0,5,parent)==0);
    const auto actual=addition(735.2f,735.2f,1035.1f,130,33,40,1,340);
    assert(actual>142 && actual<144);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,1,60)==60);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,2,80)==40);
    assert(addition(209.2f,209.2f,209.2f,130,33,40,1,340)==0);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,1,-1)==0);
    assert(addition(735.2f,735.2f,NAN,130,33,40,1,340)==0);
    assert(addition(735.2f,735.2f,6000,130,33,40,1,1000)<=735.2f*.30f);
    Owned own{52,735.2f,100,878,171.4f};
    assert(own.matches(52,878,171.4f));
    assert(!own.matches(52,879,171.4f)&&!own.matches(53,878,171.4f)&&!own.matches(52,878,170.9f));
    // Fixed centred children move when their row grows; restore their left
    // boundary and extend right. Stretched children need no extra translation.
    auto fit=fit_rect(735.2f,0,.5f,1,1,171.75f,100,978.7f);
    assert(fit.valid && std::fabs(fit.width-878.7f)<.01f && std::fabs(fit.x)<.01f);
    fit=fit_rect(878.7f,0,.5f,1,1,100,100,978.7f);
    assert(fit.valid && std::fabs(fit.x)<.01f && std::fabs(fit.width-878.7f)<.01f);
    fit=fit_rect(735.2f,20,0,2,2,200,200,1957.4f);
    assert(fit.valid && std::fabs(fit.x-20)<.01f);
    assert(!fit_rect(735,0,.5f,0,1,0,0,878).valid);
    assert(!fit_rect(735,0,.5f,1,1,0,0,3000).valid);
    std::puts("Bounded title width, b509 short/long widths and exact-owned geometry tests passed");
}
