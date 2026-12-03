package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Editing may use a previous quote; runtime still requires a fresh verified game quote. */
internal object CruiseObservationSelection {
    fun canChoose(selected:List<Int>,gift:Int,inventory:JSONObject?,maximum:Int?,unavailable:Set<Int>):Boolean =
        gift in selected || (gift !in unavailable && selected.size<(maximum?:16) &&
            CruiseStarlight.balance(inventory)?.let {bank->CruiseStarlight.cost(inventory,selected.size+1)?.let{it<=bank}}==true)
    fun canSave(selected:List<Int>,inventory:JSONObject?,maximum:Int?,unavailable:Set<Int>):Boolean =
        selected.size in 1..(maximum?:16) && selected.distinct().size==selected.size && selected.none{it in unavailable} &&
            CruiseStarlight.balance(inventory)?.let {bank->CruiseStarlight.cost(inventory,selected.size)?.let{it<=bank}}==true
}
