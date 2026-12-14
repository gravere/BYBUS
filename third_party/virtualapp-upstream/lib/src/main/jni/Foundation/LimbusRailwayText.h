#pragma once
#include <string>

namespace limbus_railway {
// RR2 can hand TMP a fully formatted BuffAbilities line without the source id.
// Match complete released shapes only. Capture the signed values verbatim and
// reject unknown terms, inconsistent repetitions and any surrounding prose.
inline std::string word(const std::string &s) {
    struct Term { const char *from,*to; };
    static const Term terms[] = {{"Slash","斩击"},{"Pierce","突刺"},{"Blunt","打击"},
        {"Wrath","暴怒"},{"Lust","色欲"},{"Sloth","怠惰"},{"Gluttony","暴食"},{"Gloom","忧郁"},
        {"Pride","傲慢"},{"Envy","嫉妒"},{"Burn","烧伤"},{"Bleed","流血"},{"Tremor","震颤"},
        {"Rupture","破裂"},{"Sinking","沉沦"},{"Poise","呼吸法"},{"Charge","充能"}};
    for(const auto &t:terms) if(s==t.from||s==t.to)return t.to;
    return {};
}

inline bool number(const std::string &s) {
    size_t i=0;
    if(!s.empty()&&(s[0]=='+'||s[0]=='-'))++i;
    const auto first=i;
    while(i<s.size()&&s[i]>='0'&&s[i]<='9')++i;
    if(i==first||i-first>6)return false;
    if(i<s.size()&&s[i]=='.'){
        const auto frac=++i;
        while(i<s.size()&&s[i]>='0'&&s[i]<='9')++i;
        if(i==frac||i-frac>4)return false;
    }
    return i==s.size();
}

// Keep wrapping TMP color/size tags, including around individual arguments.
inline bool unwrap(const std::string &s,std::string &prefix,std::string &text,std::string &suffix){
    text=s;
    for(int n=0;n<5&&text.size()>4&&text[0]=='<';++n){
        const size_t pos=text.find('>');
        if(pos==std::string::npos||pos>48)return false;
        std::string tag=text.substr(1,pos-1);
        const std::string end=tag=="b"?"</b>":tag.find("size=")==0?"</size>":
            (tag.find("color=")==0||tag.find('#')==0)?"</color>":"";
        if(end.empty()||text.size()<=pos+1+end.size()||text.compare(text.size()-end.size(),end.size(),end))break;
        const auto firstClose=text.find(end);
        if(firstClose!=text.size()-end.size())break;
        prefix+=text.substr(0,pos+1);
        suffix=end+suffix;
        text=text.substr(pos+1,text.size()-pos-1-end.size());
    }
    return true;
}

inline std::string line(const std::string &s) {
    if(s.empty()||s.size()>768)return {};
    size_t first=s.find_first_not_of(" \t");
    if(first==std::string::npos)return {};
    if(s.compare(first,2,"* ")==0||s.compare(first,2,"- ")==0)first+=2;
    else if(s.compare(first,4,"• ")==0)first+=4;
    const auto last=s.find_last_not_of(" \t");
    if(first>last)return {};
    std::string prefix=s.substr(0,first),suffix=s.substr(last+1),text;
    if(!unwrap(s.substr(first,last-first+1),prefix,text,suffix))return {};
    if(text.size()>6&&text.compare(text.size()-6,6," Boost")==0) {
        const auto name=word(text.substr(0,text.size()-6));
        if(!name.empty())return prefix+name+"强化"+suffix;
    }
    struct Pattern { const char *from,*to; };
    static const Pattern patterns[] = {
        {"{1}% to damage dealt with {w} Affinity","{w}技能造成的伤害{1}%"},
        {"{1}% to damage dealt","造成的伤害{1}%"},
        {"Turn Start: Apply {1} {w} to all enemies and apply +{2} more {w} Count to all enemies with {w}",
         "回合开始时使全体敌方单位增加{1}级{w}强度，额外对带有{w}状态的敌方单位施加{2}层{w}"},
        {"Turn Start: Apply {1} {w} to all allies and apply +{2} more {w} Count to allies with {w}",
         "回合开始时使全体友方单位增加{1}级{w}强度，额外使带有{w}状态的友方单位获得{2}层{w}"},
        {"Turn Start: Apply +{1} {w} Count to all allies","回合开始时使全体友方单位获得{1}层{w}"},
        {"Turn Start: Apply {1} {w} and +{2} {w} Count to all allies","回合开始时使全体友方单位获得{1}级{w}强度，并获得{2}层{w}"},
        {"Turn Start: Apply {1} {w} to all allies","回合开始时使全体友方单位增加{1}级{w}强度"},
        {"Offense Level {1} if user took no HP damage for a turn","若一回合内未受到伤害，则下回合攻击等级{1}"},
        {"(Shield damage ≠ HP damage)","(护盾受到的伤害不计入)"},
        {"HP Healed from Skill and Coin Effects {1}%","通过技能效果获得的体力恢复量 {1}%"},
        {"Heal {1}% of Damage dealt","恢复造成伤害{1}%的体力"},
        {"{1} to amount of E.G.O resources consumed by Sinners when using E.G.O Skills","罪人使用E.G.O技能时需要的E.G.O资源的数量{1}"},
        {"All Identities heal {1}% HP","全体人格恢复{1}%体力"},
        {"Fully heal selected Identity","所选人格的体力完全恢复"},
        {"Revive an Identity with fully healed HP","1名已阵亡人格的体力完全恢复"}
    };
    for(const auto &pattern:patterns) {
        if(*pattern.from!='{' && (text.empty()||*pattern.from!=text.front()))continue;
        const std::string fmt=pattern.from;
        std::string values[3];
        size_t cursor=0,from=0;
        bool ok=true;
        while(from<fmt.size()) {
            auto slot=fmt.find('{',from);
            auto literal=fmt.substr(from,slot-from);
            if(text.compare(cursor,literal.size(),literal)){ok=false;break;}
            cursor+=literal.size();
            if(slot==std::string::npos)break;
            int id=fmt[slot+1]=='w'?0:fmt[slot+1]-'0';
            from=slot+3;
            auto delim=fmt.substr(from,fmt.find('{',from)-from);
            auto end=delim.empty()?text.size():text.find(delim,cursor);
            if(end==std::string::npos||end==cursor){ok=false;break;}
            std::string left,value,right;
            if(!unwrap(text.substr(cursor,end-cursor),left,value,right)){ok=false;break;}
            if(!id)value=word(value);
            if(value.empty()||(id&&!number(value))){ok=false;break;}
            value=left+value+right;
            if(!values[id].empty()&&values[id]!=value){ok=false;break;}
            values[id]=value;
            cursor=end;
        }
        if(!ok||cursor!=text.size())continue;
        std::string out=pattern.to;
        for(auto pos=out.find('{');pos!=std::string::npos;){
            const auto &value=values[out[pos+1]=='w'?0:out[pos+1]-'0'];
            out.replace(pos,3,value);
            pos=out.find('{',pos+value.size());
        }
        return prefix+out+suffix;
    }
    return {};
}
inline std::string formatted(const std::string &s) {
    if(s.size()<9||s.size()>2048||
       (s.find(" Boost")==std::string::npos&&s.find("damage")==std::string::npos&&
        s.find("Turn Start: Apply ")==std::string::npos&&s.find("Identit")==std::string::npos&&
        s.find("Heal")==std::string::npos&&s.find("E.G.O resources")==std::string::npos&&
        s.find("Damage dealt")==std::string::npos))return {};
    std::string out;
    size_t emitted=0;
    for(size_t start=0;start<s.size();){
        auto end=s.find_first_of("\r\n",start);
        auto tag=s.find("<br>",start);
        if(tag<end)end=tag;
        if(end==std::string::npos)end=s.size();
        const auto translated=line(s.substr(start,end-start));
        if(!translated.empty()){out.append(s,emitted,start-emitted).append(translated);emitted=end;}
        start=end+(end==tag?4:1);
    }
    if(!emitted)return {};
    return out.append(s,emitted,std::string::npos);
}
}
