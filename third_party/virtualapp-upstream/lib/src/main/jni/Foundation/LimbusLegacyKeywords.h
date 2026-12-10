#pragma once
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>
#include <algorithm>

namespace limbus_legacy_keywords {
constexpr std::size_t max_skill_proof_bytes = 1024;
constexpr std::size_t max_fresh_status_proof_bytes = 2048;
inline bool description(const char *field) {
    if(!field)return false;
    const std::string f(field);
    return f=="desc"||f=="description"||f=="simpleDesc"||f=="rawDesc"||f=="behaveDesc"||
        f=="eventDesc"||f=="subDesc"||f=="successDesc"||f=="failureDesc";
}
// A passive can only acquire scope through a verified TextData_Passive model
// and a matching released record. Reject foreign IDs before entering the proof.
inline bool status_model_scope(const std::string &id) {
    if (id.compare(0,7,"@skill:")==0) return true;
    return id.size()==16 && id.compare(0,9,"@passive:")==0 &&
        (id[9]=='1'||id[9]=='2') && id.find_first_not_of("0123456789",9)==std::string::npos;
}
inline bool skill_coin_summary(const std::string &id, const char *field) {
    if (!field || std::string_view(field) != "summary" || id.compare(0,7,"@skill:") != 0)
        return false;
    const std::string_view scope(id);
    size_t pos=7;
    auto digits=[&](size_t min,size_t max) {
        const size_t start=pos;
        while (pos<scope.size() && scope[pos]>='0' && scope[pos]<='9') ++pos;
        return pos-start>=min && pos-start<=max;
    };
    auto field_key=[&](std::string_view key) {
        if (scope.substr(pos,key.size())!=key) return false;
        pos+=key.size();
        return true;
    };
    return digits(5,12) && field_key("/level:") && digits(1,18) &&
        field_key("/coin:") && digits(1,3) && field_key("/text:") &&
        digits(1,3) && pos==scope.size();
}
inline bool status_model_field(const std::string &id, const char *field) {
    if (!field) return false;
    if (id.compare(0, 10, "@ego-gift:") == 0) {
        const std::string_view scope(id), name(field);
        if (name != "desc" && name != "simpleDesc") return false;
        auto digits=[](std::string_view value) {
            return !value.empty() && value.size() <= 18 &&
                value.find_first_not_of("0123456789") == std::string_view::npos;
        };
        const auto body=scope.substr(10);
        const auto sep=body.find("/ability:");
        return sep==std::string_view::npos ? digits(body) :
            digits(body.substr(0,sep)) && digits(body.substr(sep+9));
    }
    if (!status_model_scope(id)) return false;
    return std::string_view(field) == "desc" || skill_coin_summary(id,field) ||
        (std::string_view(field) == "summary" && id.compare(0, 9, "@passive:") == 0);
}
// The live JVM pairer has already proved this exact enriched leaf against the
// current original resource. A raw leaf or a different scope is never upgraded here.
template<class Table>
bool is_proved_live_skill(const std::string &id,const char *field,const std::string &source,const Table &models) {
    if (!status_model_field(id,field) ||
        id.size()>256 || source.empty() || source.size()>max_skill_proof_bytes) return false;
    const auto witness=models.find("@legacy-skill-proof:"+id+'\x1f'+field);
    return witness!=models.end() && witness->second==source;
}
// Identify an eligible current release witness before requesting original
// provenance. This gate is not itself proof: the independent bounded parser
// must accept the actual source and return exactly this expected value.
template<class Table>
std::string expected_live_original(const std::string &id, const char *field,
        const std::string &source, const std::string &model, const Table &models) {
    if (!status_model_field(id,field) ||
        id.size()>256 || source.empty() || source.size()>max_skill_proof_bytes ||
        model.empty() || model.size()>max_skill_proof_bytes || source==model) return {};
    const auto scope=id+'\x1f'+field;
    const auto raw=models.find(scope);
    const auto proof=models.find("@legacy-skill-proof:"+scope);
    if (raw==models.end() || raw->second!=model || proof==models.end() ||
        proof->second.empty() || proof->second.size()>max_skill_proof_bytes ||
        proof->second==source || proof->second==model) return {};
    return std::string(proof->second);
}
inline bool matches_live_original(const std::string &candidate, const std::string &expected) {
    return !expected.empty() && candidate==expected;
}
// The index marker can only come from an exact source/target/structure pairing.
// Live typed models must additionally prove that the pairing matches their
// current release; stale index entries must not override a changed release.
template<class Contexts, class Models>
std::string proved_skill_pair(const std::string &id,const char *field,const std::string &source,
                              const Contexts &contexts,const Models &models,bool live) {
    if (!status_model_field(id,field) ||
        id.size()>256 || source.empty() || source.size()>max_fresh_status_proof_bytes) return {};
    const auto scope=id+'\x1f'+field;
    auto exact=contexts.find("@legacy-skill-paired:"+scope+'\x1f'+source);
    if (exact==contexts.end() || exact->second.empty() || exact->second.size()>max_fresh_status_proof_bytes) return {};
    if (source.size()>max_skill_proof_bytes || exact->second.size()>max_skill_proof_bytes ||
        (live && !is_proved_live_skill(id,field,std::string(exact->second),models))) {
        const auto proof=contexts.find("@status-pair-raw:"+scope+'\x1f'+source);
        const auto raw=models.find(scope);
        if (proof==contexts.end() || proof->second.empty() ||
            proof->second.size()>max_fresh_status_proof_bytes || proof->second==exact->second ||
            (live && (raw==models.end() || raw->second!=proof->second))) return {};
    }
    return std::string(exact->second);
}
template<class Contexts, class Models>
bool is_proved_indexed_status_output(const std::string &id,const char *field,const std::string &source,
                                      const Contexts &contexts,const Models &models) {
    if (!status_model_field(id,field) || id.size()>256 || source.empty() ||
        source.size()>max_fresh_status_proof_bytes) return false;
    const auto scope=id+'\x1f'+field;
    const auto proof=contexts.find("@status-pair-output:"+scope+'\x1f'+source);
    const auto raw=models.find(scope);
    return proof!=contexts.end() && raw!=models.end() && !proof->second.empty() &&
        proof->second.size()<=max_fresh_status_proof_bytes && proof->second!=source && raw->second==proof->second;
}
// A data model can receive the exact untranslated-by-BYBUS release wording
// from an already translated resource. Trust only a compiled original pairing
// plus the independently rebuilt proof and release wording in that same scope.
template<class Contexts, class Models>
std::string proved_cached_skill(const std::string &id,const char *field,const std::string &source,
                                const Contexts &contexts,const Models &models) {
    if (!status_model_field(id,field) ||
        id.size()>256 || source.empty() || source.size()>max_skill_proof_bytes) return {};
    const auto scope=id+'\x1f'+field;
    const auto raw=models.find(scope);
    if (raw==models.end() || raw->second!=source) return {};
    const auto paired=contexts.find("@legacy-skill-cached:"+scope+'\x1f'+source);
    if (paired==contexts.end() || paired->second==source ||
        !is_proved_live_skill(id,field,std::string(paired->second),models)) return {};
    return std::string(paired->second);
}
// Only restore glossary IDs proved by this exact source field. Never infer a
// buff from a Chinese substring or use another skill's description as evidence.
template<class Table>
std::string restore(const std::string &source,const std::string &translated,const char *field,const Table &models) {
    if(!description(field)||translated.find('<')!=std::string::npos||source.find('[')==std::string::npos)return translated;
    std::unordered_map<std::string,std::string> aliases;
    for(size_t pos=0;(pos=source.find('[',pos))!=std::string::npos;) {
        const auto end=source.find(']',++pos);if(end==std::string::npos)break;
        const auto id=source.substr(pos,end-pos);pos=end+1;
        if(id.empty()||id.size()>128||id.find_first_not_of("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_")!=std::string::npos)continue;
        for(const auto prefix:{"@battle-keyword:","@buf:"}) {
            const auto item=models.find(prefix+id+'\x1f'+"name");if(item==models.end())continue;
            const std::string name(item->second);
            if(name.size()<2||name.size()>240||name.find_first_of("<>[]\r\n\t")!=std::string::npos)continue;
            auto old=aliases.find(name);
            if(old==aliases.end())aliases.emplace(name,id);else if(old->second!=id)old->second.clear();
        }
    }
    std::vector<std::pair<std::string,std::string>> ordered;
    for(const auto &a:aliases)if(!a.second.empty())ordered.push_back(a);
    std::sort(ordered.begin(),ordered.end(),[](const std::pair<std::string,std::string> &a,const std::pair<std::string,std::string> &b){return a.first.size()>b.first.size();});
    if(ordered.empty())return translated;
    std::string output;
    for(size_t pos=0;pos<translated.size();) {
        if(translated[pos]=='[') {
            const auto end=translated.find(']',pos+1);
            if(end!=std::string::npos){output.append(translated,pos,end-pos+1);pos=end+1;continue;}
        }
        bool matched=false;
        for(const auto &a:ordered) {
            const auto end=pos+a.first.size();
            if(end>=translated.size()||translated.compare(pos,a.first.size(),a.first)!=0)continue;
            const char c=translated[end];
            if(c!=' '&&c!='\t'&&c!='\r'&&c!='\n'&&translated.compare(end,2,"\xc2\xa0")!=0)continue;
            output+='['+a.second+']';pos=end;matched=true;break;
        }
        if(!matched)output+=translated[pos++];
    }
    return output;
}
}
