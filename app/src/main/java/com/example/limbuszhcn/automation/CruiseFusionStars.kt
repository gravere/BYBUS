package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only the live combine panel can quote the optional starlight cost. A level, a
 * recipe or yesterday's price never authorizes a purchase. Reserve before dispatch. */
internal object CruiseFusionStars {
    private fun number(text:String):Int? {
        val clean=text.trim().removePrefix("-").trim()
        if(!clean.matches(Regex("""(?:[0-9]{1,7}|[0-9]{1,3}(?:,[0-9]{3}){1,2})""")))return null
        return clean.replace(",","").toIntOrNull()
    }
    fun quote(s:JSONObject,tx:JSONObject,panel:JSONObject,limit:Int):Int? {
        val spent=s.optInt("fusionStarsSpent",0)
        if(limit !in 1..1000 || spent !in 0 until limit || tx.has("expectedResult") ||
            panel.opt("fixedResult")!=false || panel.optInt("resultTier") !in 1..5)return null
        val cost=number(panel.optString("starPrice"))?:return null
        val balance=number(panel.optString("starBalance"))?:return null
        if(cost !in 1..(limit-spent) || cost>balance || panel.optInt("starAvailable",-1)<cost ||
            panel.optInt("starCount",-1)<0)return null
        return cost
    }
    fun matches(s:JSONObject,tx:JSONObject,panel:JSONObject,limit:Int):Boolean {
        val price=quote(s,tx,panel,limit)?:return false
        return tx.optInt("starPrice")==price && tx.optInt("starBalance")==panel.optInt("starAvailable") &&
            tx.optInt("starCount")==panel.optInt("starCount") && tx.optInt("starTier")==panel.optInt("resultTier") &&
            panel.opt("starlight")==true && panel.opt("starApplied")!=false
    }
    // A price is only usable inside the active bench after this transaction
    // requested the toggle. Button labels like "OK" never grant permission.
    fun promptMatches(s:JSONObject,tx:JSONObject,panel:JSONObject,limit:Int):Boolean {
        val price=quote(s,tx,panel,limit)?:return false
        if(panel.opt("starAskVisible")!=true || panel.opt("starAskOpen")!=true ||
            panel.opt("starlight")!=false || tx.has("starRejected") || tx.has("starReserved") ||
            tx.optInt("starPrice")!=price || tx.optInt("starBalance")!=panel.optInt("starAvailable") ||
            tx.optInt("starCount",-1)!=panel.optInt("starCount") || tx.optInt("starTier")!=panel.optInt("resultTier") ||
            panel.optInt("starAskConfirm")==0 || panel.optInt("starAskCancel")==0 ||
            panel.optInt("starAskCancel")==panel.optInt("starAskConfirm"))return false
        val text=(panel.optString("starAskText")+" "+panel.optString("starAskTitle")).replace(Regex("<[^>]{1,100}>"),"")
        val amounts=Regex("[0-9][0-9,]*").findAll(text).map{number(it.value.trimEnd(','))}.toList()
        return amounts==listOf(price)
    }
    fun remember(tx:JSONObject,panel:JSONObject,price:Int,now:Long) {
        tx.put("starPrice",price).put("starBalance",panel.getInt("starAvailable"))
            .put("starCount",panel.getInt("starCount")).put("starTier",panel.getInt("resultTier")).put("starAt",now)
    }
    fun reserve(s:JSONObject,tx:JSONObject,panel:JSONObject,modal:JSONObject,limit:Int):Boolean {
        if(!tx.has("starPrice"))return panel.opt("starlight")==false && modal.opt("starlight")==false
        if(tx.has("starReserved") || !matches(s,tx,panel,limit) || modal.opt("starlight")!=true ||
            modal.optInt("resultTier")!=tx.getInt("starTier"))return false
        s.put("fusionStarsSpent",s.optInt("fusionStarsSpent")+tx.getInt("starPrice"))
        tx.put("starReserved",true)
        return true
    }
}
