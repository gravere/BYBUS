#pragma once
#include <string>
#include "LimbusRailwayText.h"

namespace limbus_ui_labels {

// Exact released resource IDs for the two Mirror Dungeon confirmation flows.
// The same English label is also the source for mainui_buy; never map it globally.
template<class Lookup>
bool mirror_confirm_caption(const std::string &source, const std::string &description, Lookup released_content) {
    if (source != "Confirm" || description.empty()) return false;
    for (const char *id : {"mainui_mirror_entrance_quit", "mainui_mirror_entrance_quit_former",
                           "mirrordungeon_acquire_rewards_no_chance_desc",
                           "mirrordungeon_acquire_rewards_no_hard_chance_no_chance_desc"}) {
        const auto value = released_content(id);
        if (!value.empty() && description == value) return true;
    }
    return false;
}
// Mirror trials and railway rewards compose stat lines at runtime. Match complete
// signed clauses, never free prose. Only the labels change, not the game's values,
// line endings, punctuation, bullets or TMP formatting.
inline std::string stat_lines(const std::string &s) {
    if(s.empty() || s.size()>2048 || s.find_first_of("+-")==std::string::npos) return {};
    struct Label { const char *en, *zh; };
    static const Label names[]={{"Max HP","体力上限"},{"Slot Weight","行动槽容量"},
        {"Offense Level","攻击等级"},{"Defense Level","防御等级"},{"Damage Dealt","造成的伤害"},
        {"Damage Taken","受到的伤害"},{"Clash Power","拼点威力"},{"Base Power","基础威力"},
        {"Final Power","最终威力"},{"Min Speed","最低速度"},{"Max Speed","最高速度"}};
    std::string out;
    size_t emitted=0;
    auto skip=[&](size_t &p) {
        while(p<s.size()) {
            if(s[p]==' '||s[p]=='\t') {++p; continue;}
            if(s[p]!='<')break;
            auto end=s.find('>',p);
            if(end==std::string::npos||end-p>48)break;
            auto tag=s.substr(p+1,end-p-1);
            if(tag!="b"&&tag!="/b"&&tag!="/color"&&tag!="/size"&&
               tag.find("color=")!=0&&tag.find("size=")!=0&&tag.find('#')!=0)break;
            p=end+1;
        }
    };
    for(size_t start=0;start<s.size();) {
        size_t p=start;
        skip(p);
        if(s.compare(p,2,"·")==0)p+=2;
        else if(s.compare(p,3,"•")==0)p+=3;
        else if(p<s.size()&&(s[p]=='*'||s[p]=='-'))++p;
        skip(p);
        for(auto &name:names) {
            const size_t n=std::char_traits<char>::length(name.en);
            if(s.compare(p,n,name.en)!=0)continue;
            size_t q=p+n;skip(q);
            if(q>=s.size()||(s[q]!='+'&&s[q]!='-'))break;
            ++q; skip(q);
            const size_t integer=q;
            while(q<s.size()&&s[q]>='0'&&s[q]<='9')++q;
            if(q==integer||q-integer>6)break;
            if(q<s.size()&&s[q]=='.') {
                size_t fraction=++q;
                while(q<s.size()&&s[q]>='0'&&s[q]<='9')++q;
                if(q==fraction||q-fraction>4)break;
            }
            if(q<s.size()&&s[q]=='%')++q;
            skip(q);
            if(q<s.size()&&s[q]!=','&&s[q]!='\r'&&s[q]!='\n'&&s.compare(q,3,"，")!=0&&s.compare(q,4,"<br>")!=0)break;
            out.append(s,emitted,p-emitted).append(name.zh);
            emitted=p+n;
            break;
        }
        // Match the next separator without splitting inside a UTF-8 label.
        for(;start<s.size();++start) {
            if(s[start]==','||s[start]=='\n'||s[start]=='\r'){++start;break;}
            if(s.compare(start,3,"，")==0){start+=3;break;}
            if(s.compare(start,4,"<br>")==0){start+=4;break;}
        }
    }
    if(!emitted)return {};
    return out.append(s,emitted,std::string::npos);
}

// The translation archive contains game prose, but these prefab status constants
// are not Localize records. Only complete, enumerated UI labels are eligible.
inline std::string translate_status(const std::string &source) {
    const std::string progress_base = "DOWNLOADING UPDATE";
    if (source == progress_base) return "下载更新";
    if (source.size() <= 48 && source.compare(0, progress_base.size() + 1, progress_base + " ") == 0) {
        size_t position = progress_base.size() + 1;
        auto digits = [&](size_t maximum) {
            size_t start = position;
            while (position < source.size() && source[position] >= '0' && source[position] <= '9') ++position;
            return position > start && position - start <= maximum;
        };
        auto take = [&](char expected) {
            if (position >= source.size() || source[position] != expected) return false;
            ++position; return true;
        };
        bool valid = digits(3);
        if (valid && position < source.size() && source[position] == '.') {
            ++position; valid = digits(2);
        }
        if (valid && take('%') && take(' ') && digits(6) && take('/') && digits(6) && position == source.size())
            return "下载更新" + source.substr(progress_base.size());
    }
    const char *bases[] = {"Loading", "LOADING", "loading", "Now Loading", "NOW LOADING", "now loading",
                           "Connecting", "CONNECTING", "connecting"};
    const char *suffixes[] = {"", ".", "..", "...", "…"};
    for (size_t i = 0; i < sizeof(bases) / sizeof(bases[0]); ++i) {
        for (const char *suffix : suffixes) {
            if (source == std::string(bases[i]) + suffix) {
                return std::string(i < 6 ? "加载中" : "连接中") + (suffix[0] == 0 ? "" : "…");
            }
        }
    }
    auto railway=limbus_railway::formatted(source);
    if(railway.empty())return stat_lines(source);
    const auto stats=stat_lines(railway);
    return stats.empty()?railway:stats;
}
}
