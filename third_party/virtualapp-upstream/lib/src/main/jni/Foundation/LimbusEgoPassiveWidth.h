#pragma once
#include <algorithm>
#include <cmath>

namespace limbus_ego_passive_width {
template<class Node, class Parent>
Node shared_row(Node text, Node image, Parent parent) {
    for(int up=0;text&&up<12;++up,text=parent(text)) {
        Node node=image;
        for(int depth=0;node&&depth<12;++depth,node=parent(node))
            if(node==text)return text;
    }
    return Node{};
}
struct Owned {
    int id = 0;
    float width = 0, x = 0, fitted_width = 0, fitted_x = 0;
    Owned() = default;
    Owned(int i,float w,float pos,float fit_w,float fit_x) : id(i),width(w),x(pos),fitted_width(fit_w),fitted_x(fit_x) {}
    bool matches(int actual_id, float actual_width, float actual_x) const {
        return id && id == actual_id && std::fabs(actual_width-fitted_width) <= .25f &&
                std::fabs(actual_x-fitted_x) <= .25f;
    }
};
struct RectFit {
    bool valid=false; float width=0, x=0;
    RectFit() = default;
    RectFit(bool ok,float w,float pos) : valid(ok),width(w),x(pos) {}
};
inline RectFit fit_rect(float width,float x,float pivot,float scale,float parent_scale,
                       float current_left,float left,float right) {
    const float values[]={width,x,pivot,scale,parent_scale,current_left,left,right};
    for(float v:values)if(!std::isfinite(v))return {};
    if(width<=0 || pivot<0 || pivot>1 || scale<.25f || scale>4 || parent_scale<.25f ||
       parent_scale>4 || right<=left)return {};
    const float next=(right-left)/scale;
    if(next<width*.5f || next>width*2)return {};
    return {true,next,x+(left-current_left+(next-width)*pivot*scale)/parent_scale};
}
inline float addition(float width, float text_width, float preferred, float margins, float base,
                      float maximum, float scale, float free_to_right) {
    const float values[] = {width,text_width,preferred,margins,base,maximum,scale,free_to_right};
    for (float x : values) if (!std::isfinite(x)) return 0;
    if (width<=0 || text_width<=0 || base<12 || base>64 || maximum<base || maximum>80 ||
        scale<.25f || scale>4 || margins<0 || margins>=text_width ||
        preferred <= text_width + .25f * base || free_to_right <= 0) return 0;
    // preferred is measured at the game auto-size upper bound and includes the
    // existing insets. Aim for authored base, not maximum-sized overflowing text.
    const float needed=(preferred-margins)*(base/maximum)+margins+2.f-text_width;
    return std::max(0.f,std::min({needed,free_to_right/scale,width*.30f,base*8}));
}
}
