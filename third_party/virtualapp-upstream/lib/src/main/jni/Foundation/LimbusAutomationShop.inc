// Visible shop data only. Prices/receipts come from the current game's own models.
void *fusion_scroll(void *panel) {
    void *content=model_field(panel,"_scrollContent","UnityEngine.RectTransform");
    if(!content)return nullptr;
    auto all=objects(api.klass("UnityEngine.UI.ScrollRect"));Root hold(all);
    if(!hold.valid()||length(all)>128)return nullptr;
    void *found=nullptr;
    for(int i=0;i<length(all);++i) {
        void *scroll=element(all,i);bool vertical=false;
        if(!visible(scroll)||!owned_by(scroll,panel)||!get_bool(scroll,"get_vertical",vertical)||!vertical||
            get_ref(scroll,"get_content","UnityEngine.RectTransform")!=content)continue;
        if(found)return nullptr;found=scroll;
    }
    return found;
}
void *shop_product_scroll(void *panel,bool skills=false) {
    auto slots=objects(api.klass("Dungeon.Shop.MirrorDungeonShopItemSlot"));Root hold_slots(slots);
    if(!hold_slots.valid()||length(slots)>96)return nullptr;
    void *product=nullptr;
    for(int i=0;i<length(slots);++i) {
        void *slot=element(slots,i);
        if(!slot||!visible(slot)||!owned_by(slot,panel))continue;
        if(skills?(model_field(slot,"_item","Dungeon.Shop.DungeonShopProduct_PersonalitySkill")||
                    model_field(slot,"_item","Dungeon.Shop.DungeonShopProduct_DetectPersonalitySkill")):
                   model_field(slot,"_item","Dungeon.Shop.DungeonShopProduct_EgoGift")!=nullptr) {product=slot;break;}
    }
    if(!product)return nullptr;
    auto all=objects(api.klass("UnityEngine.UI.ScrollRect"));Root hold(all);
    if(!hold.valid()||length(all)>128)return nullptr;
    void *found=nullptr;
    for(int i=0;i<length(all);++i) {
        void *scroll=element(all,i);bool vertical=false;
        if(!visible(scroll)||!owned_by(scroll,panel)||!get_bool(scroll,"get_vertical",vertical)||!vertical)continue;
        void *content=get_ref(scroll,"get_content","UnityEngine.RectTransform");
        if(!content||!owned_by(product,content))continue;
        if(found)return nullptr;found=scroll;
    }
    return found;
}
void *shop_gift_scroll(void *panel,bool sale) {
    auto slots=objects(api.klass(sale?"EGOGift.EgoGiftSellSlot":"EGOGift.EgoGiftUpgradeSlot"));Root hold_slots(slots);
    if(!hold_slots.valid()||length(slots)>160)return nullptr;
    void *slot=nullptr;
    for(int i=0;i<length(slots);++i) {
        auto item=element(slots,i);
        if(item&&visible(item)&&owned_by(item,panel)){slot=item;break;}
    }
    if(!slot)return nullptr;
    auto all=objects(api.klass("UnityEngine.UI.ScrollRect"));Root hold(all);
    if(!hold.valid()||length(all)>128)return nullptr;
    void *found=nullptr;
    for(int i=0;i<length(all);++i) {
        void *scroll=element(all,i);bool vertical=false;
        if(!visible(scroll)||!owned_by(scroll,panel)||!get_bool(scroll,"get_vertical",vertical)||!vertical)continue;
        void *content=get_ref(scroll,"get_content","UnityEngine.RectTransform");
        if(!content||!owned_by(slot,content))continue;
        if(found)return nullptr;found=scroll;
    }
    return found;
}
void add_scroll_viewport(std::ostringstream &s,void *scroll,void *view=nullptr) {
    if(!view)view=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
    Vector2 low{},high{};bool a=false,b=false;int32_t height=0;float pos=0;
    if(!view||!position(view,low,a,0,0)||!position(view,high,b,1,1)||!a||!b||
        !api.value(screen_height,nullptr,height)||height<=0||high.x<=low.x||high.y<=low.y)return;
    s<<",\"scroll\":"<<id_of(scroll)<<",\"scrollLeft\":"<<low.x<<",\"scrollRight\":"<<high.x
        <<",\"scrollTop\":"<<(height-high.y)<<",\"scrollBottom\":"<<(height-low.y);
    if(api.value(api.method(api.object_class(scroll),"get_verticalNormalizedPosition","","System.Single"),scroll,pos)&&std::isfinite(pos))
        s<<",\"scrollPosition\":"<<pos;
}
void add_fusion_viewport(std::ostringstream &s,void *panel) {add_scroll_viewport(s,fusion_scroll(panel));}
void add_shop_viewport(std::ostringstream &s,void *panel) {
    s<<",\"productViewportRequired\":true";
    void *products=shop_product_scroll(panel),*skills=shop_product_scroll(panel,true);
    add_scroll_viewport(s,products);
    if(!skills)return;
    void *content=get_ref(skills,"get_content","UnityEngine.RectTransform");
    auto slots=objects(api.klass("Dungeon.Shop.MirrorDungeonShopItemSlot"));Root pin(slots);
    if(!content||!pin.valid()||length(slots)>96)return;
    s<<",\"skillViewport\":{\"entries\":[";bool first=true;
    for(int i=0;i<length(slots);++i) {
        void *slot=element(slots,i);
        if(!slot||!visible(slot)||!owned_by(slot,content))continue;
        if(!first)s<<',';first=false;s<<id_of(slot);
    }
    s<<']';add_scroll_viewport(s,skills);s<<'}';
}
void add_fusion_slot_center(std::ostringstream &s,void *slot) {
    Vector2 point{};bool centered=false;int32_t height=0;
    if(position(slot,point,centered)&&centered&&api.value(screen_height,nullptr,height)&&height>0)
        s<<",\"centerX\":"<<point.x<<",\"centerY\":"<<(height-point.y);
}
// The shop decorates sale proceeds with + and can show a negative balance
// for an unaffordable upgrade. All other prices remain unsigned.
enum class ShopSign { Unsigned, Proceeds, Result };
bool parse_shop_amount(const uint16_t *chars,int n,int32_t &value,ShopSign format) {
    if(!chars||n<1||n>20)return false;
    int digits=0;bool sign=false,negative=false;value=0;
    for(int i=0;i<n;++i) {
        const auto c=chars[i];if(c==' '||c==0xa0)continue;
        if(!digits&&!sign) {
            if(format==ShopSign::Proceeds&&(c=='+'||c==0xff0b)){sign=true;continue;}
            if(format==ShopSign::Result&&(c=='-'||c==0x2212||c==0xff0d)){sign=negative=true;continue;}
        }
        if(c==','&&digits&&i+1<n&&chars[i+1]>='0'&&chars[i+1]<='9')continue;
        if(c<'0'||c>'9'||++digits>7)return false;value=value*10+c-'0';
    }
    if(!digits||value>1000000)return false;
    if(negative)value=-value;
    return true;
}
bool shop_number(void *owner,const char *field,int32_t &value,ShopSign format=ShopSign::Unsigned) {
    void *label=model_field(owner,field,"TMPro.TMP_Text");if(!label||!visible(label))return false;
    void *text=get_ref(label,"GetParsedText","System.String");if(!text)return false;
    const int n=api.string_length(text);const uint16_t *chars=api.string_chars(text);
    return parse_shop_amount(chars,n,value,format);
}
void add_shop_number(std::ostringstream &s,void *owner,const char *field,const char *key,ShopSign format=ShopSign::Unsigned) {
    int32_t v;if(shop_number(owner,field,v,format))s<<','<<quote(key)<<':'<<v;
}
void add_purchase_binding(std::ostringstream &s,void *popup) {
    // The popup does not retain SetDataAndOpen's UIData argument. Its product's
    // click handler does: bind that data by the exact popup AND confirmation
    // delegate identities. Reading a callback here never invokes it.
    void *callback=model_field(popup,"_confirmEvent","System.Delegate");
    auto slots=objects(api.klass("Dungeon.Shop.MirrorDungeonShopItemSlot"));Root hold(slots);
    if(!callback||!hold.valid()||length(slots)>96)return;
    void *matchedGift=nullptr,*matchedSlot=nullptr;int matches=0;
    for(int i=0;i<length(slots);++i) {
        void *slot=element(slots,i);if(!slot||!visible(slot))continue;
        void *product=model_field(slot,"_item","Dungeon.Shop.DungeonShopProduct_EgoGift");
        void *handler=model_field(product,"_handler","Dungeon.Shop.DungeonShop_EgoGift");
        if(!handler||model_field(handler,"_purchasePopupUI","Dungeon.Shop.EgoGiftPurchasePopupUI")!=popup||
            model_field(handler,"_purchaseEvent","System.Delegate")!=callback)continue;
        void *data=model_field(handler,"_popupUIData","Dungeon.Shop.EgoGiftPurchasePopupUIData");
        void *gift=model_field(data,"egoGiftStaticData","EGOGiftStaticData");
        int32_t id=0,productId=0;
        if(!get_int(gift,"get_ID",id)||id<=0||!get_int(product,"GetId",productId)||id!=productId)return;
        ++matches;matchedGift=gift;matchedSlot=slot;
    }
    s<<",\"bindingMatches\":"<<matches;
    if(matches==1){add_gift(s,matchedGift);s<<",\"productSlot\":"<<id_of(matchedSlot);}
    void *cost=model_field(popup,"_costIndicator","EGOGift.CostIndicator");
    add_shop_number(s,cost,"tmp_cost","beforeCost");add_shop_number(s,cost,"tmp_resultCost","afterCost");
}
bool shop_price_value(void *price,int32_t &amount) {
    bool hidden=true,question=true;
    return price&&bool_field(price,"_isHidePrice",hidden)&&bool_field(price,"_isPriceQuestion",question)&&
        !hidden&&!question&&int_field(price,"_price",amount)&&amount>=0&&amount<=1000000;
}
void add_shop_product_price(std::ostringstream &s,void *slot,void *product) {
    // GetMinPrice describes action choices. Ordinary gift products have no such
    // choices and return INT_MAX; the shop actually displays PriceString instead.
    void *price=get_ref(product,"get_PriceString","Dungeon.Shop.DungeonShopPriceString");Root hold(price);
    int32_t amount=-1;
    if(!hold.valid()||!shop_price_value(price,amount))return;
    void *display=model_field(slot,"_priceUI","Dungeon.Shop.MirrorDungeonShopPriceUIObject");
    if(!display||!owned_by(display,slot))return;
    int32_t normal=-1,disabled=-1;
    const bool hasNormal=shop_number(display,"tmp_text",normal),hasDisabled=shop_number(display,"tmp_textOff",disabled);
    if((!hasNormal&&!hasDisabled)||(hasNormal&&normal!=amount)||(hasDisabled&&disabled!=amount)) {
        s<<",\"priceVerified\":false";return;
    }
    s<<",\"price\":"<<amount<<",\"priceVerified\":true";
}
void add_shop_currency(std::ostringstream &s,void *owner,const char *method) {
    int32_t value=0;
    if(owner&&api.value(api.method(api.object_class(owner),method,"","Dungeon.Shop.DUNGEON_SHOP_PRODUCE_TYPE",false,true),owner,value))
        s<<",\"usesCost\":"<<(enum_is(value,"Dungeon.Shop.DUNGEON_SHOP_PRODUCE_TYPE","COST")?"true":"false");
}
void add_shop_inventory(std::ostringstream &s,void *model) {
    if(model) {
        void *iter=nullptr;
        while(Method m=api.methods(api.object_class(model),&iter)) {
            if(!strcmp(api.method_name(m),"GetEgoGifts")&&api.argc(m)==0) {
                s<<",\"inventoryType\":"<<quote(api.type(api.returns(m)));break;
            }
        }
    }
    const char *element="DungeonMapEgoGift";
    void *list=formation_list(model,"GetEgoGifts",element);
    const bool mapGift=list!=nullptr;
    if(!list){element="Dungeon.UI.EgoGift.EgoGiftUIData";list=formation_list(model,"GetEgoGifts",element);}
    Root hold(list);int32_t count=0;
    if(!hold.valid()||!get_int(list,"get_Count",count)||count<0||count>300)return;
    auto item=api.method(api.object_class(list),"get_Item","System.Int32",element);if(!item)return;
    s<<",\"inventory\":[";
    for(int32_t i=0;i<count;++i){void *args[]={&i};void *gift=api.call(item,list,args);
        if(i)s<<',';s<<"{\"slot\":"<<i;add_get_int(s,gift,"get_upgradeLevel","upgrade");
        add_gift(s,get_ref(gift,mapGift?"get_StaticData":"get_staticData","EGOGiftStaticData"));s<<'}';}
    s<<']';
}
// The popup goes away when a paid search completes. Read the saved party
// while it is still on screen instead of treating a vanished popup as success.
void add_shop_skill_state(std::ostringstream &s,void *model) {
    void *current=get_ref(model,"get__currentInfo","MirrorDungeonCurrentInfo");
    if(!current)return;
    add_get_int(s,current,"GetConsumedStarlightToDetectPersonalitySkill","skillStarlightConsumed");
    void *units=formation_list(current,"get_DungeonUnitList","MirrorDungeonSaveUnitInfo");
    int32_t count=0;
    if(!units||!get_int(units,"get_Count",count)||count<1||count>12)return;
    s<<",\"savedSkills\":[";
    bool first=true;
    for(int32_t i=0;i<count;++i) {
        void *unit=formation_item(units,i,"MirrorDungeonSaveUnitInfo");
        int32_t id=0,n=0;
        if(!unit||!get_int(unit,"GetPersonalityId",id)||id<=0)continue;
        void *pool=list_field(unit,"_changeSkillPoolByShopIndexList","System.Int32");
        if(!pool||!get_int(pool,"get_Count",n)||n<0||n>18)continue;
        if(!first)s<<',';
        s<<"{\"personality\":"<<id<<",\"values\":"<<int_list(pool)<<'}';
        first=false;
    }
    s<<']';
}
void add_shop_treatment(std::ostringstream &s,void *shop) {
    void *store=model_field(shop,"_shopUI","UnityEngine.GameObject");
    add_get_bool(s,store,"get_activeInHierarchy","itemsVisible");
    void *again=model_field(shop,"btn_additional","LimbusCompany.MirrorDungeon.ShopLibs.ActionLibs.DungeonShopAdditionalButton");
    if(again&&visible(again)&&owned_by(again,shop)) {
        add_button(s,again,"btn_main","treatmentAgain");add_text(s,again,"tmp_text","treatmentAgainText");
    }
    void *people=model_field(shop,"_personalityChoiceButtonManager","MainUI.DungeonShopPersonalityChoiceButtonManagerUI");
    add_bool(s,people,"_executeByConfirmButton","treatmentUsesConfirm");
    add_get_int(s,people,"GetSelectedButtonPersonalityId","treatmentSelectedIdentity");
    void *judgement=model_field(people,"btn_Judgement","MainUI.DungeonShopConfirmButtonUI");
    if(judgement&&visible(judgement))add_button(s,judgement,"btn_confirm","treatmentConfirm");
    void *party=list_field(people,"_personalityChoiceButtons","MainUI.DungeonShopPersonalityChoiceButtonUI");
    int32_t count=0;
    if(get_int(party,"get_Count",count)&&count>=1&&count<=12) {
        auto at=api.method(api.object_class(party),"get_Item","System.Int32","MainUI.DungeonShopPersonalityChoiceButtonUI");
        if(at) {s<<",\"party\":[";for(int32_t i=0;i<count;++i){void *args[]={&i};void *portrait=api.call(at,party,args);
            void *unit=get_ref(portrait,"get_UnitModel","CombatUnitModel");
            if(i)s<<',';s<<'{';s<<"\"slot\":"<<i;
            auto unitClass=api.klass("Dungeon.DungeonUnitModel");
            if(unit&&unitClass&&api.assignable(unitClass,api.object_class(unit))) {
                add_get_int(s,unit,"GetPersonalityId","identity");add_get_int(s,unit,"get_Hp","modelHp");
                void *slot=model_field(portrait,"_statUI","Dungeon.UI.Portraits.PortraitSlotUI");
                void *stat=model_field(slot,"_statUI","Dungeon.UI.Portraits.PortraitStatUI");
                void *state=model_field(stat,"_model","Dungeon.UI.Portraits.PortraitStatUIModel");Root state_hold(state);
                int32_t hp=0,maximum=0,shown=0;
                if(slot&&owned_by(slot,portrait)&&stat&&owned_by(stat,slot)&&state_hold.valid()&&int_field(state,"_currentHp",hp)&&
                    int_field(state,"_maxHp",maximum)&&maximum>0&&hp>=0&&hp<=maximum&&
                    shop_number(stat,"tmp_hp",shown)&&shown==hp) {
                    s<<",\"hp\":"<<hp<<",\"maxHp\":"<<maximum<<",\"dead\":"<<(hp==0?"true":"false");
                    add_int(s,state,"_currentMp","mp");
                }
                add_get_bool(s,portrait,"CantSelectButton","blocked");add_get_bool(s,portrait,"IsSelected","selected");
                void *trigger=model_field(portrait,"_trigger","UnityEngine.EventSystems.EventTrigger");
                if(trigger&&visible(trigger)&&owned_by(trigger,shop))s<<",\"select\":"<<id_of(trigger);
            }s<<'}';}s<<']';}
    }
    void *manager=model_field(shop,"_shopItemManager","Dungeon.Shop.MirrorDungeonShopItemSlotManager");
    void *slot=model_field(manager,"_healItem_Shop","Dungeon.Shop.MirrorDungeonShopItemSlot");
    void *product=model_field(slot,"_item","LimbusCompany.MirrorDungeon.ShopLibs.HealLibs.DungeonShopProductForHeal");
    if(!product)return;
    s<<",\"healEntry\":"<<id_of(model_field(slot,"btn_main","UnityEngine.Component"));
    void *choices=formation_list(product,"get_Choices","Dungeon.Shop.DungeonShopActionChoiceData");
    void *actions=model_field(shop,"_actionChoiceManager","Dungeon.Shop.MirrorDungeonShopActionChoiceButtonManager");
    void *buttons=list_field(actions,"_itemList","Dungeon.Shop.MirrorDungeonShopActionChoiceButton");
    int32_t n=0,bc=0;
    if(!get_int(choices,"get_Count",n)||n<1||n>12||!get_int(buttons,"get_Count",bc)||bc<n||bc>24)return;
    auto choiceAt=api.method(api.object_class(choices),"get_Item","System.Int32","Dungeon.Shop.DungeonShopActionChoiceData");
    auto buttonAt=api.method(api.object_class(buttons),"get_Item","System.Int32","Dungeon.Shop.MirrorDungeonShopActionChoiceButton");
    if(!choiceAt||!buttonAt)return;
    s<<",\"treatmentChoices\":[";
    for(int32_t i=0;i<n;++i) {
        void *args[]={&i};void *choice=api.call(choiceAt,choices,args),*button=api.call(buttonAt,buttons,args);
        if(i)s<<',';s<<"{\"index\":"<<i;
        add_get_bool(s,choice,"get_IsClickAble","allowed");add_shop_currency(s,product,"GetProductType");
        void *name=get_ref(choice,"get_MainString","System.String");
        if(name)s<<",\"title\":"<<managed_json(name,256);
        void *price=model_field(choice,"_priceData","Dungeon.Shop.DungeonShopPriceString");Root price_hold(price);
        int32_t amount=-1;
        if(price_hold.valid()&&shop_price_value(price,amount))s<<",\"price\":"<<amount;
        if(button&&visible(button)&&owned_by(button,shop)) {
            // Semantic agreement of the bound title and its translated display is checked
            // by the treatment controller; whole-word localization may change their wording.
            add_button(s,button,"btn_main","select");
            add_text(s,button,"tmp_main","shownTitle");
        }
        s<<'}';
    }s<<']';
}
void capture_shop_services(std::ostringstream &out) {
    visible_models(out,"MirrorDungeoShopKeywordRefreshPopup",[](std::ostringstream &s,void *o){
        s<<",\"root\":"<<path(o);add_int(s,o,"_selectedIndex","selectedIndex");
        add_button(s,o,"btn_refresh","confirm");add_button(s,o,"btn_cancel","close");
        void *data=model_field(o,"_uiData","MirrorDungeoShopKeywordRefreshPopupUIData");
        // Nullable<int> is boxed by IL2CPP as Int32 when present, null when absent.
        void *price=model_field(data,"price","System.Int32");Root hold(price);int32_t amount=-1;
        if(hold.valid()){memcpy(&amount,api.unbox(price),sizeof(amount));if(amount>=0&&amount<=1000000)s<<",\"price\":"<<amount;}
        add_shop_number(s,model_field(o,"_costUI","EGOGift.CostIndicator"),"tmp_cost","cost");
    });
    visible_models(out,"EGOGift.EgoGiftUpgradePanelUI",[](std::ostringstream &s,void *o){
        s<<",\"hitOwner\":"<<id_of(api.call(get_transform,o));
        add_button(s,o,"btn_close","close");add_button(s,o,"btn_upgrade","upgrade");
        s<<",\"upgradeViewportRequired\":true";
        add_scroll_viewport(s,shop_gift_scroll(o,false));
        add_gift(s,model_field(o,"_currentGiftData","EGOGiftStaticData"));add_int(s,o,"_currentGiftUpgradeLevel","upgradeLevel");
    });
    visible_models(out,"EGOGift.EgoGiftUpgradeSlot",[](std::ostringstream &s,void *o){
        void *gift=get_ref(o,"get_Data","EGOGiftStaticData");add_gift(s,gift);
        add_get_int(s,o,"get_UpgradeLevel","upgrade");add_get_int(s,gift,"GetMaxUpgradeLevel","maximum");
        add_get_bool(s,gift,"IsCanUpgrade","allowed");s<<",\"select\":"<<id_of(o);
        add_fusion_slot_center(s,o);
    });
    visible_models(out,"EGOGift.EgoGiftUpgradeConfirmUI",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_close","close");
        add_gift(s,model_field(o,"_gift","EGOGiftStaticData"));add_int(s,o,"_level","upgrade");add_int(s,o,"_targetUpgradeLevel","target");
        void *levels=list_field(o,"_levelSelectorButtons","EgoGiftLevelUIButton");int32_t count=0;
        if(levels&&get_int(levels,"get_Count",count)&&count>=0&&count<=8) {
            auto item=api.method(api.object_class(levels),"get_Item","System.Int32","EgoGiftLevelUIButton");
            if(item){s<<",\"levels\":[";for(int32_t i=0;i<count;++i){void *args[]={&i};void *level=api.call(item,levels,args);
                if(i)s<<',';s<<'{';int32_t value=-1;get_int(level,"get_Level",value);s<<"\"level\":"<<value;
                add_button(s,level,"_button","select");s<<'}';}s<<']';}
        }
        void *cost=model_field(o,"_costIndicator","EGOGift.CostIndicator");
        add_shop_number(s,cost,"tmp_cost","beforeCost");add_shop_number(s,cost,"tmp_resultCost","afterCost",ShopSign::Result);
    });
    visible_models(out,"EGOGift.EgoGiftSellPanelUI",[](std::ostringstream &s,void *o){
        s<<",\"hitOwner\":"<<id_of(api.call(get_transform,o));
        add_button(s,o,"btn_close","close");add_button(s,o,"btn_sell","sell");
        if(void *scroll=shop_gift_scroll(o,true))add_scroll_viewport(s,scroll);
        void *gift=model_field(o,"_currentGiftData","Dungeon.UI.EgoGift.EgoGiftUIData");
        add_gift(s,get_ref(gift,"get_staticData","EGOGiftStaticData"));
        add_shop_number(s,o,"tmp_informationCost","price",ShopSign::Proceeds);
    });
    visible_models(out,"EGOGift.EgoGiftSellSlot",[](std::ostringstream &s,void *o){
        void *gift=get_ref(o,"GetEgoGift","Dungeon.UI.EgoGift.EgoGiftUIData");
        add_gift(s,get_ref(gift,"get_staticData","EGOGiftStaticData"));add_get_int(s,gift,"get_upgradeLevel","upgrade");
        add_get_int(s,gift,"get_stack","stack");
        add_fusion_slot_center(s,o);
        add_bool(s,o,"_canSell","allowed");add_bool(s,o,"_isSelected","selected");
        add_shop_number(s,o,"tmp_cost","price",ShopSign::Proceeds);s<<",\"select\":"<<id_of(o);
    });
    visible_models(out,"EGOGift.EgoGiftSellConfirmUI",[](std::ostringstream &s,void *o){
        add_int(s,o,"_giftID","gift");add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_close","close");
    });
    visible_models(out,"Dungeon.Shop.MirrorDungeonShopSkillChangePopupUI",[](std::ostringstream &s,void *o){
        s<<",\"hitOwner\":"<<id_of(api.call(get_transform,o));
        add_button(s,o,"btn_cancel","close");add_button(s,o,"btn_confirm","confirm");add_int(s,o,"_currentSelectedIdx","selected");
        add_button(s,o,"_produceTypeButton","currencyToggle");
        void *purchase=model_field(o,"cg_purchase","UnityEngine.CanvasGroup");float alpha=0;
        if(purchase&&api.value(api.method(api.object_class(purchase),"get_alpha","","System.Single"),purchase,alpha))
            s<<",\"confirming\":"<<((visible(purchase)&&alpha>=0.99f)?"true":"false");
        void *d=model_field(o,"_popupUIData","Dungeon.Shop.MirrorDungeonShopChangeSkillPopupUIData");
        add_shop_currency(s,d,"get_ProduceType");add_get_int(s,d,"GetOwnedCost","cost");
        void *personality=get_ref(d,"get_Data","DungeonShopPersonalitySkillProduct");add_get_int(s,personality,"GetPersonalityId","personality");
        add_get_bool(s,personality,"IsPurchased","purchased");
        void *pool=formation_list(d,"GetSkillPoolCountList","System.Int32");
        if(!pool)pool=list_field(d,"_skillPool","System.Int32");
        s<<",\"skillPool\":"<<int_list(pool);
        void *list=list_field(d,"_selectionList","Dungeon.Shop.MirrorDungeonShopChangeSkillSelectionUIData");int32_t count=0;
        if(get_int(list,"get_Count",count)&&count>=0&&count<=12) {
            auto item=api.method(api.object_class(list),"get_Item","System.Int32","Dungeon.Shop.MirrorDungeonShopChangeSkillSelectionUIData");
            if(item){s<<",\"choices\":[";for(int32_t i=0;i<count;++i){void *args[]={&i};void *choice=api.call(item,list,args);
                if(i)s<<',';s<<"{\"index\":"<<i;add_get_bool(s,choice,"get_isSelectable","allowed");
                void *rule=model_field(choice,"changePersonalitySkillItem","DungeonShopChangePersonalitySkillItem");
                int raw_from=-1,raw_to=-1,from=0,to=0;
                if(get_int(rule,"get_FromSkill",raw_from)&&get_int(rule,"get_ToSkill",raw_to)&&
                        limbus_shop::skill_exchange_tiers(raw_from,raw_to,from,to))
                    s<<",\"from\":"<<from<<",\"to\":"<<to;
                add_get_int(s,rule,"get_DetectingPrice","searchCost");
                add_get_int(s,rule,"get_DetectingStarLight","searchStars");
                void *price=model_field(choice,"price","Dungeon.Shop.DungeonShopPriceString");
                // DungeonShopPriceString is a boxed struct, shared with product/treatment prices.
                Root price_hold(price);int32_t amount=0;
                if(price_hold.valid()&&shop_price_value(price,amount))s<<",\"price\":"<<amount;
                s<<'}';}s<<']';}
        }
    });
    visible_models(out,"Dungeon.Shop.MirrorDungeonShopChangeSkillSelectionButton",[](std::ostringstream &s,void *o){
        add_int(s,o,"_idx","index");s<<",\"select\":"<<id_of(o);
    });
    visible_models(out,"MainUI.DungeonShopPersonalityChoiceButtonUI",[](std::ostringstream &s,void *o){
        void *unit=get_ref(o,"get_UnitModel","CombatUnitModel");
        auto unitClass=api.klass("Dungeon.DungeonUnitModel");
        if(unit&&unitClass&&api.assignable(unitClass,api.object_class(unit)))
            add_get_int(s,unit,"GetPersonalityId","personality");
        add_get_bool(s,o,"IsSelected","selected");add_get_bool(s,o,"CantSelectButton","blocked");
        // The control collector exposes the EventTrigger, not this portrait component.
        void *trigger=model_field(o,"_trigger","UnityEngine.EventSystems.EventTrigger");
        if(trigger&&visible(trigger)&&owned_by(trigger,o))s<<",\"select\":"<<id_of(trigger);
    });
}
