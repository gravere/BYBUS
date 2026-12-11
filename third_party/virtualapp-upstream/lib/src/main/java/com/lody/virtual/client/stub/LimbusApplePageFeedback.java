package com.lody.virtual.client.stub;

/** Presentation only: a completed page may still be an error page. Never controls navigation. */
final class LimbusApplePageFeedback {
    enum Failure {
        NONE,
        PAGE_LOAD,
        HTTP,
        RESTORE,
        RENDERER,
        WEB_COMPONENT,
        TLS
    }

    private Failure failure;

    LimbusApplePageFeedback(String savedFailure) {
        try {
            failure = savedFailure == null ? Failure.NONE : Failure.valueOf(savedFailure);
        } catch (IllegalArgumentException unknown) {
            failure = Failure.NONE;
        }
    }

    enum Entry { FRESH, RESTORE, RETURN_ONLY }

    Entry entry(boolean savedAttempt) {
        if (!savedAttempt) return Entry.FRESH;
        return (failure == Failure.RENDERER || failure == Failure.RESTORE || failure == Failure.WEB_COMPONENT)
                ? Entry.RETURN_ONLY : Entry.RESTORE;
    }

    boolean canShowPageHost() {
        return failure == Failure.NONE;
    }

    Failure failure() {
        return failure;
    }

    void fail(Failure next) {
        if (next != Failure.NONE && (failure == Failure.NONE || next == Failure.RENDERER || next == Failure.RESTORE || next == Failure.WEB_COMPONENT)) {
            failure = next;
        }
    }
}
