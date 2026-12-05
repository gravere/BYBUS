#pragma once
#include <string>
#include <unordered_map>
#include <vector>
#include <algorithm>

namespace limbus_legacy_keywords {
inline bool description(const char *field) {
    if(!field)return false;
    const std::string f(field);
    return f=="desc"||f=="description"||f=="simpleDesc"||f=="rawDesc"||f=="behaveDesc"||
        f=="eventDesc"||f=="subDesc"||f=="successDesc"||f=="failureDesc";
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
