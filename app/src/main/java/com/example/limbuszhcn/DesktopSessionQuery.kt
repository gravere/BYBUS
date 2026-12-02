package com.example.limbuszhcn

import java.util.concurrent.FutureTask
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Binder calls may ignore interruption. Bound the UI wait and the number of waiting workers. */
internal class DesktopSessionQuery(private val timeoutMillis: Long = 2_000L) : AutoCloseable {
    private val worker = ThreadPoolExecutor(0, 1, 15L, TimeUnit.SECONDS, SynchronousQueue<Runnable>(),
        { task -> Thread(task, "bybus-desktop-session").apply { isDaemon = true } })

    suspend fun run(probe: (mayResume: () -> Boolean) -> Boolean): Result<Boolean> =
        withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                val allowed = AtomicBoolean(true)
                val task = FutureTask<Unit> {
                    val result = runCatching { probe { allowed.get() && continuation.isActive } }
                    allowed.set(false)
                    continuation.resume(result)
                }
                continuation.invokeOnCancellation { allowed.set(false); task.cancel(true) }
                try {
                    worker.execute(task)
                } catch (error: java.util.concurrent.RejectedExecutionException) {
                    // A previous OS query is still stuck: never queue more of them.
                    allowed.set(false)
                    continuation.resume(Result.failure(error))
                }
            }
        } ?: Result.failure(TimeoutException("Desktop session query exceeded ${timeoutMillis}ms"))

    override fun close() { worker.shutdownNow() }

    companion object { val shared = DesktopSessionQuery() }
}
