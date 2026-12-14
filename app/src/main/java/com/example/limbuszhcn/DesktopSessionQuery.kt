package com.example.limbuszhcn

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Binder calls may ignore interruption. Bound the UI wait and the number of waiting workers. */
internal class DesktopSessionQuery(private val timeoutMillis: Long = 2_000L) : AutoCloseable {
    // A resumed caller can submit immediately, before the worker returns to take().
    // Reserve the single handoff slot only after the previous probe has really exited.
    private val occupied = AtomicBoolean(false)
    private val worker = ThreadPoolExecutor(0, 1, 15L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(1),
        { task -> Thread(task, "bybus-desktop-session").apply { isDaemon = true } })

    suspend fun run(probe: (mayResume: () -> Boolean) -> Boolean): Result<Boolean> =
        withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                if (!occupied.compareAndSet(false, true)) {
                    continuation.resume(Result.failure(RejectedExecutionException("Session query still running")))
                    return@suspendCancellableCoroutine
                }
                val allowed = AtomicBoolean(true)
                val task = FutureTask<Result<Boolean>> {
                    runCatching { probe { allowed.get() && continuation.isActive } }
                }
                continuation.invokeOnCancellation { allowed.set(false); task.cancel(true) }
                try {
                    worker.execute {
                        // Cancellation can finish the future while a Binder call ignores interrupts.
                        // Only release the slot once run() has returned, even for a cancelled task.
                        task.run()
                        allowed.set(false)
                        occupied.set(false)
                        if (!task.isCancelled) continuation.resume(task.get())
                    }
                } catch (error: RejectedExecutionException) {
                    allowed.set(false)
                    occupied.set(false)
                    continuation.resume(Result.failure(error))
                }
            }
        } ?: Result.failure(TimeoutException("Desktop session query exceeded ${timeoutMillis}ms"))

    override fun close() { worker.shutdownNow() }

    companion object { val shared = DesktopSessionQuery() }
}
