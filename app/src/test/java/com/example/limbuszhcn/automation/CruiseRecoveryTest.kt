package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseRecoveryTest {
    private fun task(status: String) = JSONObject().put("id", "saved-task").put("status", status)
        .put("hostSession", "previous-process").put("schema", 1)
        .put("planStep", 2).put("completedInStep", 3).put("lunacyUsed", 26)
        .put("checkpoint", JSONObject().put("pid", 42).put("scene", "daily"))
        .put("pending", JSONObject().put("id", "unconfirmed-input").put("createdAt", 4000))

    @Test fun processRecoveryPreservesProgressAndUnconfirmedOperationsWithoutExecuting() {
        for (status in listOf("running", "recovering", "waiting", "paused")) {
            val saved = task(status)
            val before = JSONObject(saved.toString())
            assertTrue(CruiseRecovery.restoreSession(saved, "new-process"))
            assertEquals("paused", saved.getString("status"))
            for (key in listOf("planStep", "completedInStep", "lunacyUsed", "checkpoint", "pending"))
                assertEquals(before.get(key).toString(), saved.get(key).toString())
            assertTrue(CruiseRecovery.shouldRemind(saved, null, null))
            assertFalse(CruiseRecovery.restoreSession(saved, "new-process"))
        }
    }

    @Test fun returningToAnActiveProcessDoesNotPauseOrRestartItsTask() {
        val saved = task("running")
        val before = saved.toString()
        assertFalse(CruiseRecovery.restoreSession(saved, "previous-process"))
        assertEquals(before, saved.toString())
        assertTrue(CruiseRecovery.shouldRemind(saved, null, null))
    }

    @Test fun completedCancelledInvalidAndAbsentTasksDoNotRecoverOrPrompt() {
        assertFalse(CruiseRecovery.unfinished(null))
        assertFalse(CruiseRecovery.shouldRemind(null, null, null))
        for (status in listOf("done", "ended", "", "unknown")) {
            val saved = task(status)
            val before = saved.toString()
            assertFalse(CruiseRecovery.restoreSession(saved, "new-process"))
            assertFalse(CruiseRecovery.shouldRemind(saved, null, null))
            assertEquals(before, saved.toString())
        }
        assertFalse(CruiseRecovery.unfinished(task("paused").put("id", "")))
    }

    @Test fun dismissingReminderDoesNotDismissAnotherTaskOrChangeTaskState() {
        val saved = task("paused")
        val before = saved.toString()
        assertFalse(CruiseRecovery.shouldRemind(saved, "saved-task", null))
        assertTrue(CruiseRecovery.shouldRemind(saved, "older-task", null))
        assertTrue(CruiseRecovery.shouldRemind(saved, null, null)) // Next foreground opening.
        assertEquals(before, saved.toString())
    }

    @Test fun startingANewTaskIsQuietButItsLaterPauseIsNotHiddenByAnOldLaunchIntent() {
        val saved = task("waiting")
        assertFalse(CruiseRecovery.shouldRemind(saved, null, "saved-task"))
        assertTrue(CruiseRecovery.shouldRemind(saved, null, "different-task"))
        saved.put("status", "paused")
        assertTrue(CruiseRecovery.shouldRemind(saved, null, "saved-task"))
    }
}
