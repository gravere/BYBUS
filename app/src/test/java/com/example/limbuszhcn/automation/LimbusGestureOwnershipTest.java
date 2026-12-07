package com.example.limbuszhcn.automation;

import com.lody.virtual.client.automation.LimbusGestureOwnership;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class LimbusGestureOwnershipTest {
    @Test public void physicalDownCancelsSyntheticBeforeTheGameSeesThePhysicalDrag() {
        LimbusGestureOwnership ownership = new LimbusGestureOwnership();
        List<String> game = new ArrayList<>();
        game.add("synthetic down");
        Runnable cancel = () -> {
            assertTrue(ownership.manualActive());
            game.add("synthetic cancel");
        };
        assertTrue(ownership.canBeginAutomatic(100));
        ownership.beginAutomatic(cancel);
        assertFalse(ownership.canBeginAutomatic(110));

        ownership.beginManual(120);
        game.addAll(Arrays.asList("manual down", "manual move", "manual up"));
        assertFalse(ownership.canBeginAutomatic(125));
        ownership.endManual();
        assertTrue(ownership.canBeginAutomatic(130));
        assertEquals(Arrays.asList("synthetic down", "synthetic cancel", "manual down", "manual move", "manual up"), game);
    }

    @Test public void queuedInputIsStillRejectedAfterAQuickManualCancellation() {
        LimbusGestureOwnership ownership = new LimbusGestureOwnership();
        assertTrue(ownership.canBeginAutomatic(100));  // before main-thread dispatch
        ownership.beginManual(101);
        ownership.endManual();  // Android cancels before the queued request runs
        assertFalse(ownership.canBeginAutomatic(100));
        assertFalse(ownership.canBeginAutomatic(101));
        assertTrue(ownership.canBeginAutomatic(102));
    }

    @Test public void completedSyntheticGestureIsNotCancelledLater() {
        LimbusGestureOwnership ownership = new LimbusGestureOwnership();
        AtomicInteger cancellations = new AtomicInteger();
        Runnable cancel = cancellations::incrementAndGet;
        ownership.beginAutomatic(cancel);
        ownership.endAutomatic(cancel);
        ownership.beginManual(42);
        assertEquals(0, cancellations.get());
    }
}
