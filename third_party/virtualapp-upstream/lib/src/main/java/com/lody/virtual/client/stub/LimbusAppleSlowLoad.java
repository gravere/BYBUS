package com.lody.virtual.client.stub;

/** A nonterminal UI deadline. It is not a network or authorization deadline. */
final class LimbusAppleSlowLoad {
    static final long HINT_AFTER_MILLIS = 15_000L;
    private long startedAt = -1L;
    private boolean hintShown;

    void started(long nowMillis) {
        if (startedAt < 0) startedAt = nowMillis;
    }

    long startedAt() {
        return startedAt;
    }

    void restore(long savedStartedAt, long nowMillis) {
        if (savedStartedAt >= 0L && savedStartedAt <= nowMillis) startedAt = savedStartedAt;
    }

    void ended() {
        startedAt = -1L;
        hintShown = false;
    }

    long delayUntilHint(long nowMillis) {
        if (startedAt < 0 || hintShown) return -1L;
        return Math.max(0L, HINT_AFTER_MILLIS - (nowMillis - startedAt));
    }

    boolean showHintIfDue(long nowMillis) {
        if (delayUntilHint(nowMillis) != 0L) return false;
        hintShown = true;
        return true;
    }
}
