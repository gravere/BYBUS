package com.example.limbuszhcn.tracking

import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectRefreshWorkerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun timeoutAfterScreenExitDoesNotEscapeOrPublish() {
        val started = CountDownLatch(1)
        val escaped = AtomicReference<Throwable>()
        val failed = AtomicReference<ProjectSource>()
        lateinit var thread: Thread
        val repo = ParatranzRepository(folder.root.toPath().resolve("project.json"), fetch = {
            thread = Thread.currentThread()
            thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, t -> escaped.set(t) }
            started.countDown()
            try {
                CountDownLatch(1).await(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                thread.interrupt()
            }
            throw SocketTimeoutException()
        })
        val worker = ProjectRefreshWorker { failed.set(it) }
        try {
            worker.execute(ProjectSource.ParaTranz) { repo.refresh(true) }
            assertTrue(started.await(3, TimeUnit.SECONDS))
        } finally {
            worker.close()
        }
        worker.execute(ProjectSource.GitHub) { fail("queued after close") }
        thread.join(3000)
        assertFalse(thread.isAlive)
        assertNull(escaped.get())
        assertNull(failed.get())
    }

    @Test fun failedRefreshUnblocksOnlyItsSourceAndWorkerCanBeReused() {
        val result = mutableListOf<ProjectSource>()
        val done = CountDownLatch(1)
        ProjectRefreshWorker { result.add(it) }.use { worker ->
            worker.execute(ProjectSource.ParaTranz) { throw CancellationException() }
            worker.execute(ProjectSource.GitHub) { throw IllegalStateException() }
            worker.execute(ProjectSource.GitHub) { done.countDown() }
            assertTrue(done.await(3, TimeUnit.SECONDS))
            assertEquals(listOf(ProjectSource.ParaTranz, ProjectSource.GitHub), result)
        }
    }
}
