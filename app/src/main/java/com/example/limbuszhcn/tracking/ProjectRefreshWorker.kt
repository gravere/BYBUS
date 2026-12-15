package com.example.limbuszhcn.tracking

import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** A cancelled fetch may report an IOException long after the screen was closed. */
internal class ProjectRefreshWorker(private val onFailure: (ProjectSource) -> Unit) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "limbus-project-tracker") }

    fun execute(source: ProjectSource, refresh: () -> Unit) {
        if (executor.isShutdown) return
        try {
            executor.execute {
                if (!executor.isShutdown) {
                    try {
                        refresh()
                    } catch (error: Exception) {
                        if (error is InterruptedException) Thread.currentThread().interrupt()
                        // Repository cancellation must end here, not in Android's process exception handler.
                        if (!executor.isShutdown) onFailure(source)
                    }
                }
            }
        } catch (rejected: RejectedExecutionException) {
            if (!executor.isShutdown) throw rejected
        }
    }

    override fun close() {
        executor.shutdownNow()
    }
}
