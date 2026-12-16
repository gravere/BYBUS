package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import java.nio.file.Paths
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise323Test {
    @Test fun saveTheBudgetForThreesAndTakeTheChickenPackOnFloorTwo() {
        val strat=MirrorGuide.Thrill.strategy()
        assertEquals(listOf(1101),CruiseFloorThemes.choices(strat,false,2))
        fun offer(id:Int,tier:Int)=JSONObject().put("gift",id).put("tier",tier).put("price",182)
            .put("kind","gift").put("sold",false).put("clickable",true)
            .put("upgrade",0).put("noCombine",false).put("constraint",false).put("hardship",false)
        val owned=org.json.JSONArray().put(offer(9080,2))
        val spare=offer(9046,2)
        val third=offer(9206,3)
        fun choose(vararg stock:JSONObject)=CruiseShop.purchase(stock.toList(),strat,1000,0,owned)
        assertNull(choose(spare))
        assertSame(third,choose(spare,third))
        owned.put(offer(9199,3)).put(offer(9205,3))
        assertNull(choose(spare,third))
        owned.put(offer(9126,4))
        assertSame(spare,choose(spare,third))
        owned.put(offer(9060,4))
        assertNull(choose(spare,third))
    }
    @Test fun emptyFusionAnimationIsNotTreatedAsAMaterialShortage() {
        val p=JSONObject()
        val panel=JSONObject().put("maximum",3)
        val row=JSONObject().put("allowed",true).put("gift",9100)
        assertTrue(CruiseShop.awaitMaterials(p,"1:9060",1200,emptyList(),panel))
        assertTrue(CruiseShop.awaitMaterials(p,"1:9060",1500,listOf(row),panel))
        for(field in listOf("poolIds","fusionTiers","fusionScores"))panel.put(field,org.json.JSONArray().put(1))
        assertFalse(CruiseShop.awaitMaterials(p,"1:9060",1700,listOf(row),panel))
        assertTrue(CruiseShop.awaitMaterials(p,"2:9060",1800,emptyList(),panel))
        assertFalse(CruiseShop.awaitMaterials(p,"2:9060",3300,emptyList(),panel))
    }

    @Test fun guideOpeningFollowsTheTwoStarsWithoutBuyingPointsOrChangingTheSavedTeam() {
        val paid=MirrorGuide.Rabbit.task(160)
        assertEquals(listOf(100,102),paid.strategy.startBuffs)
        assertTrue(paid.strategy.convertRemainingPoints)
        assertFalse(paid.strategy.spendStartStarlight)
        assertEquals(listOf(9068,9705),paid.strategy.observedGifts)
        val free=MirrorGuide.Rabbit.task(0)
        assertTrue(free.strategy.skipGiftObservation)
        assertTrue(free.strategy.observedGifts.isEmpty())
        assertEquals(0,free.strategy.observationBudget)
        assertFalse(MirrorGuide.Thrill.task(0).strategy.convertRemainingPoints)
        val old=JSONObject().put("reward_cards_select",0)
        val s=JSONObject().put("teamSnapshot",old).put("plan",free.plan().json())
        MirrorGuide.update(s,1)
        assertEquals(3,s.getJSONObject("teamSnapshot").getInt("reward_cards_select"))
        assertEquals(0,old.getInt("reward_cards_select"))
    }
    @Test fun deckControlsMayArriveAfterTheFormationPanel() {
        val s=JSONObject().put("teamSnapshot",JSONObject().put("team_code","ABC")).put("status","running")
        val panel=JSONObject().put("battle",false).put("showDeck",true).put("deckCode",7)
        val frame=CruiseFrame(12,4,3000,1200,800,emptyList(),"deck",JSONObject().put("focused",true))
        assertNull(CruiseTeamApply.next(s,frame,panel,3000))
        assertEquals("running",s.getString("status"))
        assertFalse(s.has("appliedTeamCode"))
        val ready=frame.copy(controls=listOf(CruiseControl(7,"Deck/Code",emptyList(),500.0,600.0)))
        assertNotNull(CruiseTeamApply.next(s,ready,panel,3150))
        assertFalse(s.has("appliedTeamCode"))
    }
    @Test fun openingTeamSheetStaysOpenOnlyForItsOwnRejectedPasteAndHasABound() {
        val model = JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
            .put("instance",88).put("paste",7).put("code","")
        val raw = JSONObject().put("focused",true).put("models",org.json.JSONArray().put(model))
        val frame = CruiseFrame(12,4,3000,1200,800,listOf(CruiseControl(7,"Deck/Load",emptyList(),500.0,600.0)),"deck",raw)
        val s=JSONObject().put("teamSnapshot",JSONObject().put("team_code","ABC"))
        val pending=JSONObject().put("id","nav").put("pid",12).put("generation",4).put("createdAt",3000)
            .put("control",7).put("path","Deck/Load").put("purpose","plan_team_paste")
        val rejected=JSONObject().put("id","nav").put("delivered",false).put("attempted",false).put("reason","occluded")
        repeat(4){ i ->
            val now=3000L+i*1000
            val action=CruiseTeamApply.next(s,frame,JSONObject(),now)
            assertEquals("plan_team_paste",action?.purpose)
            s.put("pending",pending)
            assertFalse(CruiseReceipts.retryNavigation(s,frame,rejected.put("attempted",true),now))
            rejected.put("attempted",false)
            model.put("instance",89)
            assertFalse(CruiseReceipts.retryNavigation(s,frame,rejected,now))
            model.put("instance",88)
            assertTrue(CruiseReceipts.retryNavigation(s,frame,rejected,now))
            assertTrue(s.getLong("nextActionAt")>now)
            CruiseReceipts.settle(s,rejected)
        }
        assertNull(CruiseTeamApply.next(s,frame,JSONObject(),8000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun realCatalogSharesTheSameGameKeysAndPreservesDuplicateNames() {
        val path = System.getenv("BYBUS_STATUS_CACHE") ?: return
        val index = SmartStatusIndex.read(Paths.get(path))
        assertTrue("loaded only ${index.size} entries", index.size >= 2000)
        println("Loaded ${index.size} local sprint status keys")
        assertEquals("破裂", index.getValue("Burst").name)
        assertEquals("Combustion", SmartStatusIndex.search(index, "灼烧").first().key)
        val duplicate = index.values.first { it.duplicate }
        assertTrue(SmartStatusIndex.search(index, duplicate.name).count { it.name == duplicate.name } > 1)
        assertTrue(index.values.none { it.name.contains("<s>") || '{' in it.detail || '}' in it.detail })
    }
    @Test fun statusPickerAvoidsUnresolvedPlaceholdersAndDetachedConditionalEffects() {
        val row = JSONObject().put("summary", "{0}点伤害").put("desc", "特殊充能\n累计消耗层数：{2}")
        assertEquals("特殊充能", SmartStatusIndex.description("FutureBuff", row))
        assertEquals("受击时额外受到固定伤害", SmartStatusIndex.description("Burst", row))
        row.put("desc", "若充能不低于{0}层。此时提高威力。")
        assertEquals("", SmartStatusIndex.description("FutureBuff", row))
        assertTrue(SmartStatusIndex.common.values.all { it.detail.isNotBlank() })
    }
    @Test fun selectByNamePreservesIdentityAndClearsThresholdsOnlyOnChange() {
        val book = SmartSkillBook.current
        val rule = SmartRuleGuide.opener(10315).copy(effect = "Charge", minStacks = 4, minCount = 7)
        val restored = SmartRule.parse(JSONObject(rule.json().toString()))
        assertEquals(rule, restored)
        assertEquals(rule, SmartStatusIndex.select(rule, "Charge"))
        val label = SmartRuleGuide.sentence(rule,book)
        assertTrue(label.contains("充能") && label.contains("至少 4") && label.contains("7 层") && !label.contains("Charge"))
        val new = SmartStatusIndex.select(rule, "Burst")
        assertEquals(0, new.minCount)
        assertEquals(0, new.minStacks)
        assertEquals(SmartRuleGuide.opener(10315), SmartStatusIndex.select(rule, ""))
        val future = SmartStatusIndex.select(rule, "NewStatus_12")
        assertTrue(SmartStatusIndex.label(future, emptyMap()).contains("NewStatus_12"))
        assertEquals(future, SmartRule.parse(future.json()))
        assertEquals(0, SmartRule(identity = 0, move = SmartMove.Keep).missing)
    }
    @Test fun assistantsBlockCorrosionAndOnlyPermitIndependentlyProvenAwakening() {
        val guide=MirrorGuide.Rabbit.battle().egoRules.single()
        assertEquals(guide,CruiseEgoRule.parse(guide.json()))
        val over=JSONObject().put("known",true).put("available",true).put("stable",true)
            .put("friendlyFire",true).put("sanityAfter",0)
        val awake=JSONObject().put("availabilityKnown",true).put("available",true)
            .put("canEquip",true).put("resourceAvailable",true).put("sanityKnown",true).put("sanityAfter",-2)
            .put("friendlyFireKnown",true).put("friendlyFire",false)
        val card=JSONObject().put("id",20211).put("overclock",over).put("awakening",awake)
        fun resolve(r:CruiseEgoRule=guide)=LimbusEgoInput.resolveMode(card,r.json())
        assertEquals("Awakening",resolve())
        for(old in listOf(CruiseEgoShortage.Retry,CruiseEgoShortage.Skip,CruiseEgoShortage.Awakening))
            assertEquals("Policy",resolve(guide.copy(shortage=old)))
        assertEquals("Policy",resolve(guide.copy(ignoreSanityThreshold=false)))
        for(k in listOf("availabilityKnown","available","canEquip","resourceAvailable","friendlyFireKnown","friendlyFire")){
            val value=awake.remove(k)
            assertEquals("Policy",resolve())
            awake.put(k,!(value as Boolean))
            assertEquals("Policy",resolve())
            awake.put(k,value)
        }
        over.put("confirmedSolo",true)
        assertEquals("StableOverclock",resolve())
        over.put("available",false).put("stable",false).put("resourceAvailable",false).put("predictedUnstable",true)
        assertEquals("UnstableOverclock",resolve())
        over.remove("confirmedSolo")
        assertEquals("Awakening",resolve())
    }
    @Test fun rabbitStableCanUseSoloEvidenceWithoutWaivingAllyOrSanityChecks() {
        val configured = MirrorGuide.Rabbit.battle().egoRules.single()
        val over = JSONObject().put("known",true).put("available",true).put("stable",true)
            .put("friendlyFire",true).put("sanityAfter",-8)
        val card = JSONObject().put("id",20211).put("overclock",over)
        fun resolve(r: CruiseEgoRule = configured) = LimbusEgoInput.resolveMode(card,r.json())
        assertEquals("Policy",resolve())
        over.put("confirmedSolo",true)
        assertEquals("StableOverclock",resolve())
        assertEquals("Policy",resolve(configured.copy(ignoreSanityThreshold=false)))
        assertEquals("Policy",resolve(configured.copy(soloUnstable=false)))
        over.put("confirmedSolo",false)
        assertEquals("Policy",resolve())
        over.put("friendlyFire",false)
        assertEquals("StableOverclock",resolve())
        over.put("available",false).put("resourceAvailable",false).put("stable",false)
        assertEquals("Shortage",resolve())
        over.put("confirmedSolo",true).put("unstableAvailable",true)
        assertEquals("UnstableOverclock",resolve())
    }
    @Test fun committedOverclockNeedsMatchingLiveSkillsAndPreviewWhenGameReturnsGenericType() {
        val rule = MirrorGuide.Rabbit.battle().egoRules.single().json()
        val intent = JSONObject().put("phase","confirming").put("mode","StableOverclock").put("action",1)
            .put("confirmDelivered",true).put("confirmedPreview","StableOverclock")
        val card=JSONObject().put("id",20211).put("equippedKnown",true).put("equipped",true)
            .put("equippedSlot",1555490).put("equippedSkill",2021121).put("equippedMode","Unknown")
            .put("awakeId",2021111).put("erosionId",2021121)
        val slot=JSONObject().put("action",1).put("identity",10212).put("selected",20211)
            .put("selectedSkill",2021121).put("mode","Unknown").put("candidates",org.json.JSONArray().put(card))
        fun matched()=LimbusEgoInput.selectedAsRequested(intent,slot,rule)
        assertTrue(matched())
        intent.put("confirmDelivered",false);assertFalse(matched())
        intent.put("confirmDelivered",true).put("confirmedPreview","Awakening");assertFalse(matched())
        intent.put("confirmedPreview","StableOverclock")
        card.put("erosionId",2021111);assertFalse(matched())
        card.put("erosionId",2021121)
        slot.put("selectedSkill",2021111);assertFalse(matched())
        slot.put("selectedSkill",2021121).put("mode","Awakening");assertFalse(matched())
        val preview=JSONObject().put("equipReady",true).put("mode","Unknown")
        assertFalse(LimbusEgoInput.ordinaryPreview(preview))
        assertTrue(LimbusEgoInput.ordinaryPreview(preview.put("previewOverclock",false)))
        assertFalse(LimbusEgoInput.ordinaryPreview(preview.put("previewOverclock",true)))
    }
}
