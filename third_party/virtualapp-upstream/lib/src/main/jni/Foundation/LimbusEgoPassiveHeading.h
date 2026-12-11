#pragma once

#include <algorithm>
#include <cmath>

namespace limbus_ego_passive_heading {
// preferred includes the currently measured margins, not our saved stock margins.
// Keep the original left edge and reserve at least the symmetric right inset.
// TMP still owns its font range and its normal fitting; nothing expands the box.
inline float fitted_right(float width, float height, float base, float left, float current_right,
                          float original_right, float preferred) {
    const float values[] = {width, height, base, left, current_right, original_right, preferred};
    for (float x : values) if (!std::isfinite(x)) return original_right;
    if (base < 12 || base > 64 || width < 5 * base || width > 1600 ||
        height < base || height > 1.85f * base || left < 0 || current_right < 0 ||
        original_right <= left || original_right < 1.6f * base || original_right > width * .25f ||
        current_right > width * .25f) return original_right;
    const float glyphs = preferred - left - current_right;
    if (glyphs <= 0 || glyphs > width * 3) return original_right;
    const float shortage = glyphs + left + original_right - width;
    if (shortage < base * .2f) return original_right;
    return std::max(std::max(left, base * .75f), original_right - shortage);
}
}
