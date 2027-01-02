package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class VirtualAppSessionTest {
    private val game = LocalContainerRuntime.GAME_PACKAGE
    private fun task(id: Int = 8, activities: Int = 1, pkg: String = game) =
        SessionTask(id, activities, "$pkg/$pkg.Main", "com.lody.virtual.client.stub.ShadowActivity\$P1", null)
    private class Access(var state: SessionSnapshot, var fail: Boolean = false, var taskRemoved: Boolean = false) : SessionTaskAccess {
        val moved = mutableListOf<Int>()
        override fun snapshot() = state
        override fun moveToFront(taskId: Int): Boolean {
            check(!fail) { "task move failed" }
            if (taskRemoved) return false
            moved += taskId
            return true
        }
    }

    @Test fun checkingDesktopDoesNotStartContainerForHostOrEmptyTasks() {
        val host=SessionTask(2,1,null,"com.example.limbuszhcn.MainActivity",null)
        var calls=0
        for(tasks in listOf(emptyList(),listOf(host),listOf(task(activities=0)),listOf(task(pkg="com.google.android.gms")))) {
            assertTrue(resumeCandidate(game,tasks) { error("must not acquire binder") }.resumableTasks.isEmpty())
        }
        val real=resumeCandidate(game,listOf(task())) { calls++; SessionSnapshot(game,setOf(42),listOf(task())) }
        assertEquals(1,calls)
        assertEquals(8,real.resumableTasks.single().id)
        assertThrows(IllegalStateException::class.java) { resumeCandidate(game,listOf(task())) { error("offline") } }
    }

    @Test fun returnsSameGameTaskWithoutRecreatingIt() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())))
        assertTrue(VirtualAppSession(access).resume())
        assertEquals(listOf(8), access.moved)
        assertEquals(setOf(123), access.state.pids)
    }

    @Test fun deadGuestAndEmptyRecentsCannotResume() {
        for (state in listOf(SessionSnapshot(game, emptySet(), listOf(task())),
            SessionSnapshot(game, setOf(123), listOf(task(activities = 0))),
            SessionSnapshot(game, setOf(123), emptyList()))) {
            val access = Access(state)
            assertFalse(VirtualAppSession(access).resume())
            assertTrue(access.moved.isEmpty())
        }
    }

    @Test fun doesNotReturnHostOrGoogleTasks() {
        val host = SessionTask(1, 1, null, "com.example.limbuszhcn.MainActivity", null)
        val wrongClass = task().copy(base = host.base)
        val access = Access(SessionSnapshot(game, setOf(123), listOf(host, task(pkg = "com.google.android.gms"), wrongClass, task())))
        assertTrue(VirtualAppSession(access).resume())
        assertEquals(listOf(8), access.moved)
    }

    @Test fun failurePropagatesInsteadOfPermittingColdLaunch() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())), fail = true)
        assertThrows(IllegalStateException::class.java) { VirtualAppSession(access).resume() }
        assertTrue(access.moved.isEmpty())
    }

    @Test fun taskIsRequeriedWhenUserClicks() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())))
        val session = VirtualAppSession(access)
        assertTrue(session.snapshot().resumableTasks.isNotEmpty())
        access.state = access.state.copy(pids = emptySet())
        assertFalse(session.resume())
        assertTrue(access.moved.isEmpty())
    }

    @Test fun cancelledOrBackgroundEntryDoesNotPullGuestToFront() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())))
        assertFalse(VirtualAppSession(access).resume { false })
        assertTrue(access.moved.isEmpty())
    }

    @Test fun gameExitingDuringEntryDoesNotRestoreAnEmptyWindow() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())))
        val resumed = VirtualAppSession(access).resume {
            access.state = access.state.copy(pids = setOf(456), servicePids = setOf(456))
            true
        }
        assertFalse(resumed)
        assertTrue(access.moved.isEmpty())
    }

    @Test fun entryUsesTheLiveReplacementForAnExpiredTask() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())))
        val resumed = VirtualAppSession(access).resume {
            access.state = access.state.copy(tasks = listOf(task(id = 9)))
            true
        }
        assertTrue(resumed)
        assertEquals(listOf(9), access.moved)
    }

    @Test fun taskRemovedByAndroidDuringMoveDoesNotReportSuccess() {
        val access = Access(SessionSnapshot(game, setOf(123), listOf(task())), taskRemoved = true)
        assertFalse(VirtualAppSession(access).resume())
        assertTrue(access.moved.isEmpty())
    }

    @Test fun diagnosticContainsOnlyBoundedOwnGameMetadata() {
        val info = SessionSnapshot(game, setOf(123), listOf(task(), task(pkg = "private.other"))).diagnostic()
        assertTrue(info.contains("liveGuestPids=123"))
        assertTrue(info.contains("taskId=8 activities=1 resumable=true"))
        assertFalse(info.contains("private.other"))
    }

    @Test fun serviceOnlyProcessCannotResumeAStaleGameTask() {
        val snapshot = SessionSnapshot(game, setOf(321), listOf(task()), servicePids = setOf(321))
        assertTrue(snapshot.resumableTasks.isEmpty())
        assertEquals(1, snapshot.copy(pids = setOf(321, 444)).resumableTasks.size)
    }
}
