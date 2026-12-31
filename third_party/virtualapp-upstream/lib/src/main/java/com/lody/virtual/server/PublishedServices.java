package com.lody.virtual.server;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Publish the provider first. Do not let callers see a partially scanned package registry. */
final class PublishedServices {
    private final FutureTask<Boolean> startup;

    PublishedServices(Callable<Boolean> initialize) {
        startup = new FutureTask<>(initialize);
    }

    void start() { startup.run(); }

    boolean ready(boolean onOwnerThread, long waitMillis) {
        // Never block the same Looper that has to initialize the services.
        if (onOwnerThread && !startup.isDone()) return false;
        try {
            return startup.get(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (TimeoutException | ExecutionException e) {
            return false;
        }
    }
}
