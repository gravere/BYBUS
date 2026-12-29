#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusModFonts.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusTextProvenance.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusManagedState.h"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <limits>

struct TmpComponentState {
    limbus_text_provenance::LayoutOverride<float> spacing, line_adjustment;
};
struct Face { float point, scale, height, ascent, descent; };
// Real Japanese body/title face metrics; the Chinese fixture also covers
// fonts whose ascender-to-descender span consumes their entire line height.
Face compact{34,1,40.4248046875f,32.373046875f,-8.0517578125f};
Face large_gap{34,1,51,29.92f,-4.08f};
Face chinese{1000,1,1210,969,-241}; // shipped Sarasa TTF hhea/unitsPerEm
struct Text {
    void *font = &compact;
    float spacing = -40, adjustment = -40;
    bool retained = true, main = true, upper = false, measuring = false;
    int writes = 0;
    TmpComponentState saved;
};
int spacing_get, spacing_set, adjustment_get, adjustment_set, face_get;
int point_get, scale_get, height_get, ascent_get, descent_get, measuring_field, font_get;
int g_card_title_owner = 0, g_card_upper_title_owner = 1;
const void *g_font_face_info=&face_get, *g_face_point_size_info=&point_get;
const void *g_face_scale_info=&scale_get, *g_face_line_height_info=&height_get;
const void *g_face_ascent_info=&ascent_get, *g_face_descent_info=&descent_get;
const void *g_tmp_measuring_field=&measuring_field, *g_tmp_get_font_info=&font_get;
void *g_tmp_font_asset = &compact;
thread_local bool g_inside_tmp_parse = false;
bool failing_face = false, failing_getter = false;
void *retain(void *p, bool) { return p; }
void *target(void *p) { return p; }
void release(void *) {}
limbus_managed::GcApi g_gc{retain,retain,target,release};
void *invoke(const void *m, void *o, void **, void **e) {
    assert(m==&face_get); if(failing_face){*e=o;return nullptr;} return o;
}
auto g_runtime_invoke=invoke;
void *unbox(void *o) { return o; }
auto g_object_unbox=unbox;
void append_native_metadata(const char *, const char *) {}
bool invoke_float_getter(const void *m,void *o,float *v) {
    if(!m || failing_getter)return false;
    if(m==&spacing_get)*v=static_cast<Text *>(o)->spacing;
    else if(m==&adjustment_get)*v=static_cast<Text *>(o)->adjustment;
    else {auto f=static_cast<Face *>(o);
        if(m==&point_get)*v=f->point; else if(m==&scale_get)*v=f->scale;
        else if(m==&height_get)*v=f->height; else if(m==&ascent_get)*v=f->ascent;
        else {assert(m==&descent_get);*v=f->descent;}
    }
    return true;
}
void field(void *o,const void *f,void *v) {
    assert(f==&measuring_field);*static_cast<bool *>(v)=static_cast<Text *>(o)->measuring;
}
auto g_field_get_value=field;
void *font(void *o,const void *) {return static_cast<Text *>(o)->font;}
auto g_tmp_get_font=font;
bool find_tmp_component_state(void *o,TmpComponentState *s) {
    auto t=static_cast<Text *>(o);if(!t->retained)return false;*s=t->saved;return true;
}
bool text_layout_owner(void *o,int role) {return role==0?static_cast<Text *>(o)->main:static_cast<Text *>(o)->upper;}
void save_tmp_layout_state(void *o,const TmpComponentState &s) {static_cast<Text *>(o)->saved=s;}
void set_spacing(void *o,float v,const void *m) {
    assert(m==&spacing_set);auto t=static_cast<Text *>(o);if(t->spacing!=v)++t->writes;t->spacing=v;
}
void set_adjustment(void *o,float v,const void *m) {
    assert(m==&adjustment_set);auto t=static_cast<Text *>(o);if(t->adjustment!=v)++t->writes;t->adjustment=v;
}
struct TmpLineSpacingBinding {
    const void *get=nullptr,*set=nullptr;
    void(*original)(void *,float,const void *)=nullptr;
};
TmpLineSpacingBinding g_tmp_line_spacing[2] = {
    {&spacing_get,&spacing_set,set_spacing}, {&adjustment_get,&adjustment_set,set_adjustment}
};
// Observe the additional soft-wrap reconciliation made by the inlined title check.
int info_get, wrap_calls = 0;
const void *g_tmp_get_text_info = &info_get;
void *invoke_object_getter(const void *getter, void *instance) {
    assert(getter == &info_get);
    return instance;
}
void prepare_card_title_soft_wrap(void *instance, void *managed) {
    assert(instance == managed);
    ++wrap_calls;
}
#include "runtime-line-metrics-under-test.inc"

float baseline(const Face &f,float size,float spacing,float reduction) {
    // Unity TMP's explicit/automatic line advance, for one face/size:
    return (f.height+reduction)*size/f.point*f.scale + spacing*size*.01f;
}
void check_lines(const Text &t,const Face &f,float size,int lines) {
    const float advance=baseline(f,size,t.spacing,t.adjustment);
    const float glyph_span=(f.ascent-f.descent)*size/f.point*f.scale;
    for(int line=1;line<lines;++line)
        assert(line*advance+0.0001f >= (line-1)*advance+glyph_span);
}
void inlined_checker(void *, void *o, const void *) {
    auto t=static_cast<Text *>(o);t->spacing=-40;t->adjustment=-40;
}
int main() {
    // The former pass-through of -40 is measurably smaller than the face's
    // glyph span, even before TMP spends its second auto-size reduction budget.
    assert(baseline(compact,35,-40,0)<(compact.ascent-compact.descent)*35/compact.point);
    for(auto f:{&compact,&large_gap,&chinese})for(bool upper:{false,true}) {
        g_tmp_font_asset=f;
        Text t;t.font=f;t.main=!upper;t.upper=upper;
        assert(prepare_tmp_line_spacing(&t));
        for(float size:{12.f,27.4f,35.f,60.f})for(int lines:{2,3,4})check_lines(t,*f,size,lines);
        for(int repeat=0;repeat<200;++repeat) {
            // The game's line-count checker may change its choice each time.
            for(float requested:{-40.f,-12.f,-5.f,0.f,4.f}) {
                replacement_tmp_line_spacing<0>(&t,requested,&spacing_set);
                replacement_tmp_line_spacing<1>(&t,-40,&adjustment_set);
                const float preferred=baseline(*f,35,t.spacing,t.adjustment);
                const int writes=t.writes;
                for(bool measuring:{true,false}) {
                    t.measuring=measuring;g_inside_tmp_parse=!measuring;
                    assert(!prepare_tmp_line_spacing(&t));
                    assert(t.writes==writes && baseline(*f,35,t.spacing,t.adjustment)==preferred);
                }
                t.measuring=false;g_inside_tmp_parse=false;
                prepare_tmp_line_spacing(&t);prepare_tmp_line_spacing(&t);
                assert(t.writes==writes);check_lines(t,*f,35,3);
            }
        }
        // Reuse outside the two title fields restores the latest game intent.
        t.main=t.upper=false;prepare_tmp_line_spacing(&t);
        assert(t.spacing==4 && t.adjustment==-40);
        assert(!t.saved.spacing.active && !t.saved.line_adjustment.active);
    }
    g_tmp_font_asset=&compact;
    g_original_title_size_check=inlined_checker;
    Text inline_text;replacement_title_size_check(nullptr,&inline_text,nullptr);
    check_lines(inline_text,compact,35,3);
    assert(wrap_calls == 1);
    Text foreign;foreign.main=false;replacement_title_size_check(nullptr,&foreign,nullptr);
    assert(foreign.spacing==-40 && foreign.adjustment==-40 && foreign.writes==0);
    assert(wrap_calls == 1);
    Text t;prepare_tmp_line_spacing(&t);
    replacement_tmp_line_spacing<0>(&t,0,&spacing_set);
    t.main=false;prepare_tmp_line_spacing(&t);
    assert(t.spacing==0); // equal-to-applied is still a new game assignment
    Text font_reuse;prepare_tmp_line_spacing(&font_reuse);font_reuse.font=&large_gap;
    prepare_tmp_line_spacing(&font_reuse);
    assert(font_reuse.spacing==-40 && font_reuse.adjustment==-40);
    assert(!font_reuse.saved.spacing.active && !font_reuse.saved.line_adjustment.active);
    for(int kind=0;kind<3;++kind) {
        Text excluded;excluded.main=false;excluded.upper=false;
        if(kind==1){excluded.main=true;excluded.font=&large_gap;}
        if(kind==2){excluded.main=true;excluded.retained=false;}
        assert(!prepare_tmp_line_spacing(&excluded));
        replacement_tmp_line_spacing<0>(&excluded,-12,&spacing_set);
        assert(excluded.spacing==-12 && excluded.adjustment==-40);
    }
    Text unknown;failing_getter=true;assert(!prepare_tmp_line_spacing(&unknown));failing_getter=false;
    auto saved=g_tmp_line_spacing[1].original;g_tmp_line_spacing[1].original=nullptr;
    assert(!prepare_tmp_line_spacing(&unknown));g_tmp_line_spacing[1].original=saved;
    Face bad[]={{0,1,40,32,-8},{34,0,40,32,-8},{34,1,40,-8,32},
        {34,1,std::numeric_limits<float>::quiet_NaN(),32,-8}};
    for(auto &f:bad){TmpLineMetrics m;assert(!read_tmp_line_metrics(&f,&m));}
    Face exception{34,1,40,32,-8};TmpLineMetrics m;
    failing_face=true;assert(!read_tmp_line_metrics(&exception,&m));failing_face=false;
    assert(unknown.writes==0);
    puts("Production line metrics: shared compression budget, two title roles, stable measurement/render, recycling and failure boundaries passed");
}
