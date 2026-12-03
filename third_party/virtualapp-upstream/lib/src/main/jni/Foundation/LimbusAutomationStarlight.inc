// Current game's read-only pricing and resting calculators. No server calls or writes.
void add_starlight_inventory(std::ostringstream &out,void *user,void *items) {
    int32_t itemId=0,balance=0,dungeon=0;
    if(api.value(api.method(api.klass("MirrorDungeonUtils"),"GetStarlightItemID","","System.Int32",true),nullptr,itemId)&&itemId>0) {
        void *args[]={&itemId};
        if(api.value(api.method(api.object_class(items),"GetItemNumber","System.Int32","System.Int32"),items,balance,args)&&balance>=0)
            out<<",\"starlight\":"<<balance;
    }
    void *statics=existing_singleton("StaticDataManager");
    void *common=get_ref(statics,"get_MirrorDungeonCommon","MirrorDungeonCommonStaticData");
    if(!get_int(common,"GetCurrentDungeonId",dungeon)||dungeon<=0)return;
    out<<",\"mirrorDungeon\":"<<dungeon;
    void *table=get_ref(statics,"get_ObservationEgoGiftStaticDataList","MirrorDungeonObservationEgoGiftStaticDataList");
    void *args[]={&dungeon};void *data=table?api.call(api.method(api.object_class(table),"GetDataByMirrorDungeonId","System.Int32","MirrorDungeonObservationEgoGiftStaticData"),table,args):nullptr;
    Root dataHold(data);
    void *costs=list_field(data,"observationEgoGiftCostDataList","ObservationEgoGiftCostData");int32_t n=0;
    if(get_int(costs,"get_Count",n)&&n>0&&n<=16) {
        std::ostringstream prices;bool valid=true;prices<<'[';
        for(int32_t i=0;i<n;++i){void *row=formation_item(costs,i,"ObservationEgoGiftCostData");int32_t count=0,cost=0;
            if(!get_int(row,"get_EgoGiftCount",count)||count<1||count>16){valid=false;break;}
            void *countArgs[]={&count};
            if(!api.value(api.method(api.object_class(data),"GetObservationEgoGiftStarlightCost","System.Int32","System.Int32"),data,cost,countArgs)||cost<0){valid=false;break;}
            if(i)prices<<',';prices<<"{\"count\":"<<count<<",\"cost\":"<<cost<<'}';}
        prices<<']';if(valid)out<<",\"observationPrices\":"<<prices.str();
    }
    void *observationClass=api.klass("MainUI.ObservationEgoGiftUI");
    auto limit=observationClass?api.field(observationClass,"SELECTABLECOUNT"):nullptr;int32_t maximum=0;
    if(limit&&api.type(api.field_type(limit))=="System.Int32") {
        if(api.field_flags(limit)&0x10u)api.static_value(limit,&maximum);
        else {
            auto panels=objects(observationClass,true);Root panelsHold(panels);
            const int count=length(panels);bool valid=count>0&&count<=8;
            for(int i=0;valid&&i<count;++i){void *panel=element(panels,i);int32_t value=0;
                if(!panel||!int_field(panel,"SELECTABLECOUNT",value)||value<1||value>16||(maximum&&maximum!=value))valid=false;
                else maximum=value;}
            if(!valid)maximum=0;
        }
        if(maximum>0&&maximum<=16)out<<",\"observationMaximum\":"<<maximum;
    }
    void *personalities=get_ref(user,"get_Personalities","UserPersonalityData");
    void *ids=formation_list(personalities,"GetIDList","System.Int32");Root idsHold(ids);
    if(!idsHold.valid()||!get_int(ids,"get_Count",n)||n<1||n>2048)return;
    auto getId=api.method(api.object_class(ids),"get_Item","System.Int32","System.Int32");
    auto getPerson=api.method(api.object_class(personalities),"GetUserData","System.Int32","Personality");
    const char *calculatorType="Dungeon.Logics.StartBonus.DungeonStartBonusCalculator";
    const char *bonusType="Dungeon.Logics.StartBonus.PersonalityDungeonStartBonus";
    bool rental=false;void *rentalArgs[]={&rental};
    void *calculator=api.call(api.method(api.klass(calculatorType),"CreateFromSingleton","System.Boolean",calculatorType,true),nullptr,rentalArgs);Root calcHold(calculator);
    auto getBonus=api.method(api.klass(calculatorType),"GetModel","InterfaceLibrary.IPersonalityBase",bonusType);
    auto getTotal=api.method(api.klass(bonusType),"GetTotal","","System.Int32");
    auto getRest=api.method(api.klass(bonusType),"GetCurrentRestPoint","","System.Int32");
    auto getIdentity=api.method(api.klass(bonusType),"GetPersonalityId","","System.Int32");
    auto isValid=api.method(api.klass(bonusType),"IsDataExist","","System.Boolean");
    int32_t base=0;
    if(calcHold.valid()&&int_field(calculator,"_basePoint",base)&&base>=0)out<<",\"startBonusBase\":"<<base;
    if(!getId||!getPerson||!calcHold.valid()||!getBonus||!getTotal||!getRest||!getIdentity||!isValid)return;
    std::ostringstream points;bool valid=true;points<<'[';
    for(int32_t i=0;i<n;++i) {
        int32_t id=0,resting=0,total=0,modelId=0;bool exists=false;void *indexArgs[]={&i};
        if(!api.value(getId,ids,id,indexArgs)||id<=0){valid=false;break;}
        void *idArgs[]={&id};
        void *person=api.call(getPerson,personalities,idArgs);Root personHold(person);
        if(!personHold.valid()||!api.assignable(api.klass("InterfaceLibrary.IPersonalityBase"),api.object_class(person))){valid=false;break;}
        void *personArgs[]={person};
        void *bonus=api.call(getBonus,calculator,personArgs);Root bonusHold(bonus);
        if(!bonusHold.valid()||api.object_class(bonus)!=api.klass(bonusType)||
            !api.value(isValid,bonus,exists)||!exists||
            !api.value(getIdentity,bonus,modelId)||modelId!=id||
            !api.value(getRest,bonus,resting)||resting<0||
            !api.value(getTotal,bonus,total)||total<0){valid=false;break;}
        if(i)points<<',';points<<"{\"id\":"<<id<<",\"starlight\":"<<total<<",\"startBonus\":"<<total<<",\"rest\":"<<resting<<'}';
    }
    points<<']';if(valid)out<<",\"personalityPoints\":"<<points.str();
}
