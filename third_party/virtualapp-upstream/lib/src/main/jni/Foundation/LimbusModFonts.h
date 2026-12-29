#pragma once

#include <cstdio>
#include <string>

// The host stages immutable, hash-addressed files next to the verified bundled font.
// Never interpret user-provided names as paths or replace the global fallback list.
namespace limbus_mod_fonts {
struct Selection {
    std::string body, title;
    bool operator==(const Selection &b) const { return body==b.body && title==b.title; }
};
inline bool valid(const std::string &name) {
    if (name == "-") return true;
    if (name.size()!=74 || name.compare(0,6,"bybus-")!=0) return false;
    const auto ext=name.substr(70);
    return (ext==".ttf" || ext==".otf" || ext==".ttc") &&
           name.find_first_not_of("0123456789abcdef",6)==70;
}
inline Selection read(const std::string &directory) {
    FILE *f=std::fopen((directory+"bybus-fonts.txt").c_str(),"rb");
    if (!f) return {};
    char data[160];
    const auto n=std::fread(data,1,sizeof(data),f);
    const bool ok=!std::ferror(f) && n<sizeof(data);
    std::fclose(f);
    if (!ok || !n || data[n-1]!='\n') return {};
    std::string text(data,n-1);
    const auto cut=text.find('\n');
    if (cut==std::string::npos) return {};
    auto body=text.substr(0,cut), title=text.substr(cut+1);
    if (!body.empty() && body.back()=='\r') body.pop_back();
    if (!title.empty() && title.back()=='\r') title.pop_back();
    if (!valid(body) || !valid(title)) return {};
    return {body=="-" ? "" : directory+body, title=="-" ? "" : directory+title};
}

struct Faces {
    void *body=nullptr, *title=nullptr;
    // During a bounded live rebind old and new controls can coexist.
    void *previous_body=nullptr, *previous_title=nullptr;
    bool owns(void *face, void *stock) const {
        return face && (face==stock || face==body || face==title || face==previous_body || face==previous_title);
    }
    void *for_role(bool heading, void *stock) const {
        void *face=heading ? title : body;
        return face ? face : stock;
    }
};
static Faces faces;
static Selection applied;
} // namespace limbus_mod_fonts
