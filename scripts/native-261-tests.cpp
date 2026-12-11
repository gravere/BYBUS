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
    const std::string scope="@skill:1060301/level:2/coin:0/text:0";
    const std::string enriched="[OnSucceedAttackHead] potency 4 [Laceration]";
    models.emplace("@legacy-skill-proof:"+scope+'\x1f'+"desc",enriched);
    using limbus_legacy_keywords::is_proved_live_skill;
    using limbus_legacy_keywords::expected_live_original;
    using limbus_legacy_keywords::matches_live_original;
    const std::string ego="@skill:2050111/level:3/coin:0/text:4";
    const auto egoKey=ego+'\x1f'+"desc";
    const std::string egoSource="[OnSucceedAttackHead] Gain 2 Protection next turn";
    const std::string egoRaw="[OnSucceedAttackHead] 下回合使自身获得2层守护 ";
    const std::string egoWitness="[OnSucceedAttackHead] 下回合使自身获得2层[Protection] ";
    models[egoKey]=egoRaw;
    assert(expected_live_original(ego,"desc",egoSource,egoRaw,models).empty());
    models["@legacy-skill-proof:"+egoKey]=egoWitness;
    const auto current=expected_live_original(ego,"desc",egoSource,egoRaw,models);
    assert(matches_live_original(egoWitness,current) && !matches_live_original("stale",current));
    assert(!matches_live_original(egoWitness,{}));
    assert(expected_live_original(ego,"desc",egoSource,egoRaw+"changed",models).empty());
    assert(expected_live_original(ego,"desc",egoRaw,egoRaw,models).empty());
    assert(expected_live_original(ego+"/other","desc",egoSource,egoRaw,models).empty());
    assert(is_proved_live_skill(scope,"desc",enriched,models));
    assert(!is_proved_live_skill(scope,"desc","[OnSucceedAttackHead] Inflict 4 Bleed",models));
    assert(!is_proved_live_skill(scope,"desc",enriched+" ",models));
    assert(!is_proved_live_skill(scope,"name",enriched,models));
    assert(!is_proved_live_skill(scope+"/text:1","desc",enriched,models));
    assert(!is_proved_live_skill("@skill:other","desc",enriched,models));
    std::unordered_map<std::string,std::string> paired;
    const std::string original="[OnSucceedAttackHead] Inflict 4 Bleed";
    const auto pairedKey="@legacy-skill-paired:"+scope+'\x1f'+"desc"+'\x1f'+original;
    paired.emplace(pairedKey,enriched);
    using limbus_legacy_keywords::proved_skill_pair;
    assert(proved_skill_pair(scope,"desc",original,paired,models,true)==enriched);
    assert(proved_skill_pair(scope,"desc",original,paired,models,false)==enriched);
    using limbus_legacy_keywords::proved_cached_skill;
    {
        const std::string passive="@passive:1051121";
        const auto summary=passive+'\x1f'+"summary";
        const auto desc=passive+'\x1f'+"desc";
        const std::string src="The fastest ally, on Clash Win, gains 1 [Agility] next turn";
        const std::string raw="速度值最高的1名友方单位拼点胜利时，下回合使其获得1层迅捷 ";
        const std::string rich="速度值最高的1名友方单位拼点胜利时，下回合使其获得1层[Agility] ";
        models[summary]=models[desc]=raw;
        models["@legacy-skill-proof:"+summary]=rich;
        paired["@legacy-skill-cached:"+summary+'\x1f'+raw]=rich;
        paired["@legacy-skill-paired:"+summary+'\x1f'+src]=rich;
        assert(is_proved_live_skill(passive,"summary",rich,models));
        assert(proved_skill_pair(passive,"summary",src,paired,models,true)==rich);
        assert(proved_cached_skill(passive,"summary",raw,paired,models)==rich);
        assert(expected_live_original(passive,"summary",src,raw,models)==rich);
        assert(!is_proved_live_skill(passive,"desc",rich,models));
        assert(proved_skill_pair(passive,"desc",src,paired,models,true).empty());
        assert(proved_cached_skill(passive,"summary",raw+"!",paired,models).empty());
        assert(proved_cached_skill(passive,"desc",raw,paired,models).empty());
        assert(expected_live_original(passive,"desc",src,raw,models).empty());
        assert(!limbus_legacy_keywords::status_model_field("@skill:1060301/level:2","summary"));
        assert(limbus_legacy_keywords::status_model_field("@passive:3051121","summary"));
        assert(!limbus_legacy_keywords::status_model_field("@passive:enemy-name","summary"));
        assert(!limbus_legacy_keywords::status_model_field("@passive:","summary"));
        assert(!limbus_legacy_keywords::status_model_field("@passive:1234567890123456789","summary"));
    }
    {
        const std::string coin="@skill:1090502/level:1/coin:1/text:0";
        const auto key=coin+'\x1f'+"summary";
        const std::string raw="matched short text";
        const std::string source="same source [Vibration]";
        const std::string linked="matched short [Vibration]";
        models[key]=raw;
        models["@legacy-skill-proof:"+key]=linked;
        paired["@legacy-skill-cached:"+key+'\x1f'+raw]=linked;
        paired["@legacy-skill-paired:"+key+'\x1f'+source]=linked;
        assert(is_proved_live_skill(coin,"summary",linked,models));
        assert(proved_skill_pair(coin,"summary",source,paired,models,true)==linked);
        assert(expected_live_original(coin,"summary",source,raw,models)==linked);
        assert(proved_cached_skill(coin,"summary",raw,paired,models)==linked);
        assert(proved_cached_skill(coin,"desc",raw,paired,models).empty());
        assert(proved_cached_skill(coin,"summary",raw+"!",paired,models).empty());
        assert(proved_cached_skill(coin+"0","summary",raw,paired,models).empty());
        assert(proved_skill_pair(coin,"summary",source+"!",paired,models,true).empty());
        models[key]=raw+" newer release";
        assert(proved_cached_skill(coin,"summary",raw,paired,models).empty());
        for(const std::string foreign:{"@skill:1090502","@skill:1090502/level:1",
                    "@skill:bad/level:1/coin:1/text:0","@skill:1090502/level:1/coin:1/text:0/extra",
                    "@skill:1090502/level:1/coin:1000/text:0","@ego-gift:1090502"}) {
            assert(!limbus_legacy_keywords::status_model_field(foreign,"summary"));
        }
    }
    {
        const std::string gift="@ego-gift:29195", raw="styled text", source="gain [Breath]";
        const std::string linked="<style=\"upgradeHighlight\">2</style> [Breath]";
        const auto key=gift+'\x1f'+"desc";
        models[key]=raw;
        paired["@legacy-skill-paired:"+key+'\x1f'+source]=linked;
        assert(proved_skill_pair(gift,"desc",source,paired,models,false)==linked);
        assert(proved_skill_pair(gift,"desc",source,paired,models,true).empty());
        paired["@status-pair-raw:"+key+'\x1f'+source]=raw;
        paired["@status-pair-output:"+key+'\x1f'+linked]=raw;
        assert(proved_skill_pair(gift,"desc",source,paired,models,true)==linked);
        assert(limbus_legacy_keywords::is_proved_indexed_status_output(gift,"desc",linked,paired,models));
        assert(!limbus_legacy_keywords::is_proved_indexed_status_output(gift,"desc",raw,paired,models));
        models[key]=raw+" updated";
        assert(proved_skill_pair(gift,"desc",source,paired,models,true).empty());
        assert(!limbus_legacy_keywords::is_proved_indexed_status_output(gift,"desc",linked,paired,models));
        assert(proved_skill_pair(gift,"simpleDesc",source,paired,models,false).empty());
        assert(proved_skill_pair("@ego-gift:29196","desc",source,paired,models,false).empty());
        assert(limbus_legacy_keywords::status_model_field("@ego-gift:29195/ability:987","simpleDesc"));
        assert(!limbus_legacy_keywords::status_model_field("@ego-gift:29195/ability:987/extra","simpleDesc"));
        assert(!limbus_legacy_keywords::status_model_field(gift,"name"));
    }
    assert(proved_cached_skill(ego,"desc",egoRaw,paired,models).empty());
    const auto cachedKey="@legacy-skill-cached:"+egoKey+'\x1f'+egoRaw;
    paired[cachedKey]=egoWitness;
    assert(proved_cached_skill(ego,"desc",egoRaw,paired,models)==egoWitness);
    assert(proved_cached_skill(ego,"desc",egoRaw+" ",paired,models).empty());
    assert(proved_cached_skill(ego+"/other","desc",egoRaw,paired,models).empty());
    assert(proved_cached_skill(ego,"name",egoRaw,paired,models).empty());
    paired[cachedKey]="stale pairing";
    assert(proved_cached_skill(ego,"desc",egoRaw,paired,models).empty());

    assert(proved_skill_pair(scope,"desc",original+" ",paired,models,true).empty());
    assert(proved_skill_pair("@skill:other","desc",original,paired,models,true).empty());
    assert(proved_skill_pair(scope,"name",original,paired,models,true).empty());
    assert(proved_skill_pair(scope,"desc",enriched,paired,models,true).empty());
    models["@legacy-skill-proof:"+scope+'\x1f'+"desc"]="new release changed its approved text";
    assert(proved_skill_pair(scope,"desc",original,paired,models,true).empty());
    // Ordinary contextual translations are not a proof even on the same exact source.
    paired.erase(pairedKey);
    paired.emplace(scope+'\x1f'+"desc"+'\x1f'+original,enriched);
    assert(proved_skill_pair(scope,"desc",original,paired,models,false).empty());

    {
        const std::string id="@passive:2020111";
        const auto key=id+'\x1f'+"desc";
        const std::string source="apply +2 SP Heal Efficiency next turn";
        const std::string raw="next turn raw";
        const std::string expected="next turn [MentalSystemResultIncrease_Typo]";
        models[key]=raw;
        models["@legacy-skill-proof:"+key]=expected;
        paired["@legacy-skill-paired:"+key+'\x1f'+source]=expected;
        assert(expected_live_original(id,"desc",source,raw,models)==expected);
        assert(is_proved_live_skill(id,"desc",expected,models));
        assert(!is_proved_live_skill(id,"desc",raw,models));
        assert(expected_live_original("@passive:3020111","desc",source,raw,models).empty());
        assert(expected_live_original(id,"name",source,raw,models).empty());
        assert(expected_live_original(id,"desc",source,expected,models).empty());
        assert(proved_skill_pair(id,"desc",source,paired,models,true)==expected);
        models["@legacy-skill-proof:"+key]="stale marker";
        assert(proved_skill_pair(id,"desc",source,paired,models,true).empty());
    }
    {
        // A long exact same-leaf witness may cross the former 256-byte cap,
        // but another scope, changed release or oversized input may not use it.
        const std::string id="@skill:1090502/level:3/coin:1/text:0";
        const auto key=id+'\x1f'+"desc";
        const std::string source=std::string(315,'s')+" 3+ Charge Count";
        const std::string raw=std::string(315,'r')+" 充能 ";
        const std::string expected=std::string(315,'r')+" [Charge] ";
        models[key]=raw;
        models["@legacy-skill-proof:"+key]=expected;
        paired["@legacy-skill-paired:"+key+'\x1f'+source]=expected;
        paired["@legacy-skill-cached:"+key+'\x1f'+raw]=expected;
        assert(expected_live_original(id,"desc",source,raw,models)==expected);
        assert(proved_skill_pair(id,"desc",source,paired,models,true)==expected);
        assert(proved_cached_skill(id,"desc",raw,paired,models)==expected);
        assert(!is_proved_live_skill(id+"/other","desc",expected,models));
        assert(expected_live_original(id,"desc",source,raw+" ",models).empty());
        const std::string tooLong(1025,'x');
        models["@legacy-skill-proof:"+key]=tooLong;
        paired["@legacy-skill-paired:"+key+'\x1f'+tooLong]=expected;
        assert(expected_live_original(id,"desc",source,raw,models).empty());
        assert(!is_proved_live_skill(id,"desc",tooLong,models));
        assert(proved_skill_pair(id,"desc",tooLong,paired,models,false).empty());
        paired["@legacy-skill-paired:"+key+'\x1f'+source]=tooLong;
        assert(proved_skill_pair(id,"desc",source,paired,models,false).empty());
    }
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
