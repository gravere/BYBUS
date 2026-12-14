package com.example.limbuszhcn

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class DesktopSessionQueryTest {
    @Test fun liveSessionAndMissingSessionKeepTheirResults() = runBlocking {
        DesktopSessionQuery().use { query ->
            assertTrue(query.run { allowed -> allowed() }.getOrThrow())
            assertFalse(query.run { false }.getOrThrow())
        }
    }

    @Test fun immediatelyResubmittingFromTheResultHandlerIsNotAStuckBinder() = runBlocking(Dispatchers.Unconfined) {
        DesktopSessionQuery().use { query ->
            repeat(128) { index ->
                val expected = index % 2 == 0
                assertEquals(expected, query.run { allowed -> allowed() && expected }.getOrThrow())
            }
        }
    }

    @Test fun aBlockedPlatformCallCannotKeepTheHomeBlankOrResumeLate() = runBlocking {
        val release = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val moved = AtomicBoolean(false)
        DesktopSessionQuery(100).use { query ->
            try {
                val result = query.run { allowed ->
                    // Simulate a Binder query that does not respond to interruption.
                    while (release.count > 0) try { release.await() } catch (_: InterruptedException) { }
                    moved.set(allowed()); ended.countDown(); moved.get()
                }
                assertTrue(result.exceptionOrNull() is TimeoutException)
                repeat(10) { assertTrue(query.run { error("must not queue another query") }.isFailure) }
            } finally { release.countDown() }
            assertTrue(ended.await(1, TimeUnit.SECONDS))
            assertFalse(moved.get())
        }
    }

    @Test fun leavingTheEntryCancelsRoutingWithoutWaitingForBinder() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val moved = AtomicBoolean(false)
        DesktopSessionQuery().use { query ->
            val job = launch {
                query.run { allowed ->
                    started.countDown()
                    while (release.count > 0) try { release.await() } catch (_: InterruptedException) { }
                    moved.set(allowed()); ended.countDown(); false
                }
            }
            yield()
            try {
                assertTrue(started.await(1, TimeUnit.SECONDS))
                job.cancel(); job.join()
                assertTrue(job.isCancelled)
            } finally { release.countDown() }
            assertTrue(ended.await(1, TimeUnit.SECONDS))
            assertFalse(moved.get())
        }
    }
}
