#pragma once
#include <cstdint>
#include <string>
namespace limbus_observation_number {
// A currency label may contain TMP sprites/colour and a debit sign. Parse the
// current backing text, not GetParsedText's previous rendered mesh.
inline bool parse(const uint16_t *text,int length,bool debit,int32_t &value) {
    if(!text||length<1||length>512)return false;
    int digits=0,number=0;bool negative=false,sign=false;
    for(int i=0;i<length;++i) {
        auto c=text[i];
        if(c=='<') {
            std::string tag;int j=i+1;
            for(;j<length&&j-i<=160&&text[j]!='>';++j){if(text[j]>127)return false;tag+=char(text[j]);}
            if(j==length||text[j]!='>')return false;
            if(tag!="/color"&&tag!="/size"&&tag!="/b"&&tag!="b"&&tag.rfind("color=",0)!=0&&
               tag.rfind("size=",0)!=0&&tag.rfind("sprite=",0)!=0&&tag.rfind("sprite ",0)!=0)return false;
            i=j;continue;
        }
        if(c==' '||c=='\t'||c=='\r'||c=='\n'||c==0xa0||c==0x200b||c==0xfffc)continue;
        if((c=='-'||c==0x2212)&&!digits&&!sign){negative=sign=true;continue;}
        if(c==','&&digits>0&&i+1<length&&text[i+1]>='0'&&text[i+1]<='9')continue;
        if(c<'0'||c>'9'||++digits>7)return false;
        number=number*10+c-'0';if(number>1000000)return false;
    }
    if(!digits)return false;
    value=negative&&!debit?-number:number;return true;
}
// The opening panel's live N/M label is an independent upper bound. Never
// interpret a translated sentence, an incomplete label, or a sprite as a count.
inline bool selection(const uint16_t *text,int length,int32_t &selected,int32_t &maximum) {
    if(!text||length<3||length>256)return false;
    std::string plain;
    for(int i=0;i<length;++i) {
        const auto c=text[i];
        if(c=='<') {
            std::string tag;int j=i+1;
            for(;j<length&&j-i<=100&&text[j]!='>';++j){if(text[j]>127)return false;tag+=char(text[j]);}
            if(j==length||text[j]!='>')return false;
            if(tag!="/color"&&tag!="/size"&&tag!="/b"&&tag!="b"&&tag.rfind("color=",0)!=0&&tag.rfind("size=",0)!=0)return false;
            i=j;continue;
        }
        if(c==' '||c=='\t'||c=='\r'||c=='\n'||c==0xa0||c==0x200b)continue;
        if((c<'0'||c>'9')&&c!='/')return false;
        plain+=char(c);if(plain.size()>5)return false;
    }
    const auto slash=plain.find('/');
    if(slash==std::string::npos||slash==0||slash+1==plain.size()||plain.find('/',slash+1)!=std::string::npos)return false;
    int a=0,b=0;
    for(size_t i=0;i<slash;++i)a=a*10+plain[i]-'0';
    for(size_t i=slash+1;i<plain.size();++i)b=b*10+plain[i]-'0';
    if(b<1||b>12||a>b)return false;
    selected=a;maximum=b;return true;
}
}
