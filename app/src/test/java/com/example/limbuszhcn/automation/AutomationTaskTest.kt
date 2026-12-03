package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import org.json.JSONObject

class AutomationTaskTest {
    @Test fun repeatingMirrorDoesNotRepeatDailyTasksOrRefills() {
        val folder=Files.createTempDirectory("bybus-job").toFile()
        try {
            val config=JSONObject("""{"teams":{},"daily_task":true,"set_EXP_count":1,
                "mirror":true,"infinite_dungeons":true,"skip_enkephalin":true}""")
            val profile=AutomationProfile("profile","队伍",AalcImportKind.Configuration,0,config,emptyList())
            val plan=AalcPlanCompiler.compile(profile,AutomationBudget())
            assertEquals(1,plan.repeatFromStep)
            val task=AutomationTask(AutomationStore(folder));task.create(plan,0);task.resume(1)
            task.completedIteration(2);task.completedIteration(3)
            assertEquals(1,task.snapshot!!.getInt("step"))
            assertEquals(AutomationRunStatus.Running,task.status)
            config.put("set_EXP_count",-1)
            assertThrows(IllegalArgumentException::class.java){AalcPlanCompiler.compile(profile,AutomationBudget())}
            config.put("set_EXP_count",1).put("mirror",false)
            assertFalse(AalcPlanCompiler.compile(profile,AutomationBudget()).repeat)
        } finally {folder.deleteRecursively()}
    }
    @Test fun interruptedActionIsReconciledNotReplayedAndPauseKeepsExactCursor() {
        val folder=Files.createTempDirectory("bybus-job").toFile()
        try {
            val store=AutomationStore(folder);val task=AutomationTask(store)
            task.create(AutomationPlan(listOf(AutomationStep(AutomationJob.Experience,2)),AutomationBudget(4)),0)
            task.resume(1)
            val action=task.prepare("start_battle",20,3,2,moduleCost=2)
            val restored=AutomationTask(store)
            assertEquals(AutomationRunStatus.Paused,restored.status)
            restored.resume(3)
            assertThrows(IllegalArgumentException::class.java){restored.prepare("start_battle",20,4,4,moduleCost=2)}
            assertThrows(IllegalArgumentException::class.java){restored.resolve("old-action",true,5)}
            restored.resolve(action.id,true,6);restored.completedIteration(7)
            restored.pause("用户暂停",8)
            val next=AutomationTask(store)
            assertEquals(1,next.snapshot!!.getInt("completedInStep"))
            assertEquals(2,next.snapshot!!.getInt("modulesUsed"))
            next.resume(9);val second=next.prepare("start_battle",20,9,10,moduleCost=2)
            next.resolve(second.id,true,11);next.completedIteration(12)
            assertEquals(AutomationRunStatus.Completed,next.status)
        } finally {folder.deleteRecursively()}
    }
    @Test fun zeroDefaultBudgetBlocksSpendingAndCancelledTaskIgnoresLateSuccess() {
        val folder=Files.createTempDirectory("bybus-job").toFile()
        try {
            val task=AutomationTask(AutomationStore(folder))
            task.create(AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,1)),AutomationBudget()),0)
            task.resume(1)
            assertThrows(IllegalArgumentException::class.java){task.prepare("refill",20,2,2,refillCost=1)}
            val p=task.prepare("open_modules_dialog",20,3,3)
            task.cancel(4);task.resolve(p.id,true,5)
            assertEquals(AutomationRunStatus.Cancelled,task.status)
            assertEquals(0,task.snapshot!!.getInt("refillsUsed"))
        } finally {folder.deleteRecursively()}
    }
}
