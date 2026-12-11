#pragma once
#include <algorithm>
#include <cmath>

namespace limbus_ego_passive_width {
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
