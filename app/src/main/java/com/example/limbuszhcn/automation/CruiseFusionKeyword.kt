package com.example.limbuszhcn.automation

import org.json.JSONObject

/** The modern fusion panel blocks its ingredients until its own keyword dialog is confirmed. */
internal object CruiseFusionKeyword {
    private const val TYPE="EGOGift.EgoGiftCombineKeywordSelectUI"
    data class Step(val action:CruiseBattle.Action?)
    fun expected(strategy:MirrorStrategy)=if(strategy.system==MirrorSystem.Any)"Random" else strategy.system.keyword
    fun matches(panel:JSONObject,strategy:MirrorStrategy,wanted:String=expected(strategy))=!panel.optBoolean("keywordRequired")||
        panel.optString("keyword")==wanted

    fun next(s:JSONObject,f:CruiseFrame,panel:JSONObject,strategy:MirrorStrategy,now:Long,wanted:String=expected(strategy)):Step? {
        val dialogs=CruisePlanRunner.data(f,TYPE)
        if(!panel.optBoolean("keywordRequired")&&dialogs.isEmpty())return null
        if(dialogs.size>1)return Step(CruisePlanRunner.stop(s,"合成关键词页面尚未稳定"))
        val dialog=dialogs.singleOrNull()
        if(dialog==null&&matches(panel,strategy,wanted)) {
            if(s.has("fusionKeywordState")){s.remove("fusionKeywordState");s.remove("planNavigation")}
            return null
        }
        if(panel.optInt("selectedCount",-1)!=0)
            return Step(CruisePlanRunner.stop(s,"合成关键词已变化，材料未提交"))
        val signature="${panel.optInt("instance")}:${panel.optString("keyword")}:${dialog?.optInt("instance")}:${dialog?.optString("keyword")}:$wanted"
        if(s.optString("fusionKeywordState")!=signature) {
            s.put("fusionKeywordState",signature);s.remove("planNavigation")
        }
        if(dialog==null) {
            val open=CruisePlanRunner.button(f,panel,"keywordCover")?:CruisePlanRunner.button(f,panel,"keywordSelect")
                ?:return Step(CruisePlanRunner.stop(s,"未找到合成关键词入口，材料已保留"))
            return Step(CruisePlanRunner.send(s,f,open,"选择合成关键词",now))
        }
        if(!dialog.has("keyword"))return Step(CruisePlanRunner.stop(s,"无法核对已选合成关键词"))
        if(dialog.getString("keyword")==wanted)
            return Step(CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,dialog,"confirm"),"确认合成关键词",now))
        val root=dialog.optJSONArray("root")?.let{a->(0 until a.length()).joinToString("/"){a.optString(it)}}.orEmpty()
        val candidate=CruisePlanRunner.data(f,"MirrorDungeonKeywordButton").filter{it.optString("keyword")==wanted}
            .mapNotNull{CruisePlanRunner.button(f,it,"select")}
            .singleOrNull{root.isNotBlank()&&it.path.startsWith("$root/")}
            ?:return Step(CruisePlanRunner.stop(s,"当前合成没有所选体系，材料已保留"))
        return Step(CruisePlanRunner.send(s,f,candidate,"选择合成关键词",now))
    }
}
