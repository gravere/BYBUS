package com.lody.virtual.client.automation;

/** A delayed lifecycle or image callback belongs to one display transfer only.
 * All accounting is serialized with invalidation: an old acquired image cannot
 * make the next renderer appear alive. This never extends the transfer lease. */
final class LimbusDisplayHandoff {
    private long serial, frames, lastFrameElapsed;
    synchronized long begin() { serial++; frames=0; lastFrameElapsed=0; return serial; }
    synchronized void invalidate() { serial++; frames=0; lastFrameElapsed=0; }
    synchronized long current() { return serial; }
    synchronized boolean isCurrent(long expected) { return expected>0 && expected==serial; }
    synchronized void frame(long expected,long at) {
        if(isCurrent(expected)) { frames++; lastFrameElapsed=at; }
    }
    synchronized long frames() { return frames; }
    synchronized long lastFrameElapsed() { return lastFrameElapsed; }
}
