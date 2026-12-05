#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusLegacyKeywords.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusObservationNumber.h"
#include <cassert>
#include <cstdio>

int main() {
    std::unordered_map<std::string,std::string> models{
        {"@buf:Charge\x1f" "name","充能"},{"@battle-keyword:Burst\x1f" "name","破裂"},
        {"@buf:Bleeding\x1f" "name","流血"},{"@buf:Laceration\x1f" "name","流血"}};
    using limbus_legacy_keywords::restore;
    assert(restore("[WhenUse] Gain 2 [Charge] Count","[WhenUse] 获得2层充能 ","desc",models)=="[WhenUse] 获得2层[Charge] ");
    assert(restore("[Laceration]","流血 破裂 ","desc",models)=="[Laceration] 破裂 ");
    assert(restore("[Laceration] [Bleeding]","流血 ","desc",models)=="流血 ");
    assert(restore("[Charge]","充能强度 [Charge] 充能 ","desc",models)=="充能强度 [Charge] [Charge] ");
    assert(restore("[Charge]","充能 ","name",models)=="充能 ");
    assert(restore("[Charge]","<link=Charge>充能 </link>","desc",models)=="<link=Charge>充能 </link>");
    auto parse=[](const std::u16string &s,bool debit,int32_t &value){return limbus_observation_number::parse(reinterpret_cast<const uint16_t*>(s.data()),s.size(),debit,value);};
    int32_t value;
    assert(parse(u"<sprite name=\"Starlight\"> 2,562",false,value)&&value==2562);
    assert(parse(u"<color=#e30000>−150</color>",true,value)&&value==150);
    assert(parse(u"-50",false,value)&&value==-50);
    assert(parse(u"<color=#abc>0</color>",true,value)&&value==0);
    for(auto s:{u"",u"cost 150",u"1/3",u"150/300",u"10000000",u"<unknown>150",u"--150",u"+150",u"<color=red150"})assert(!parse(s,true,value));
    auto selection=[](const std::u16string &s,int32_t &a,int32_t &b){return limbus_observation_number::selection(reinterpret_cast<const uint16_t*>(s.data()),s.size(),a,b);};
    int32_t selected=0,maximum=0;
    assert(selection(u"<color=#ff0>2</color> / 2",selected,maximum)&&selected==2&&maximum==2);
    assert(selection(u"0/1",selected,maximum)&&selected==0&&maximum==1);
    assert(selection(u"<size=30>3/3</size>",selected,maximum)&&selected==3&&maximum==3);
    for(auto s:{u"",u"2",u"/3",u"2/",u"1/2/3",u"3/2",u"1/0",u"1/13",u"selected 1/3",u"<sprite=1>1/2",u"<unknown>1/2"})assert(!selection(s,selected,maximum));
    std::puts("Legacy keywords, live observation numbers and opening limits: passed");
}
