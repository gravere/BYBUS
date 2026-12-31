package com.lody.virtual.client.automation;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class GuestExchangeFileTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void concurrentReadersOnlySeeCompleteGenerations() throws Exception {
        File dir = temp.newFolder();
        File live = new File(dir, "window.json");
        byte[] a = new byte[64000], b = new byte[937];
        Arrays.fill(b, (byte) 19);
        GuestExchangeFile.publish(dir, live.getName(), a);
        CountDownLatch start = new CountDownLatch(1);
        FutureTask<Void> writer = new FutureTask<>(() -> {
            start.await();
            for (int i = 0; i < 51; i++) {
                for (int attempt = 0; ; attempt++) {
                    try {
                        GuestExchangeFile.publish(dir, live.getName(), i % 2 == 0 ? b : a);
                        break;
                    } catch (java.nio.file.AccessDeniedException locked) {
                        // NTFS disallows a rename over certain open JDK handles. Check
                        // that the previously committed generation survived that failure.
                        if (File.separatorChar != '\\' || attempt >= 32) throw locked;
                        assertArrayEquals(i % 2 == 0 ? a : b, Files.readAllBytes(live.toPath()));
                        Thread.yield();
                    }
                }
            }
            return null;
        });
        Thread thread = new Thread(writer);
        thread.start();
        start.countDown();
        try {
            do {
                byte[] seen = Files.readAllBytes(live.toPath());
                assertTrue(Arrays.equals(a, seen) || Arrays.equals(b, seen));
                if (File.separatorChar == '\\') Thread.sleep(1);
            } while (!writer.isDone());
        } finally {
            writer.get(10, TimeUnit.SECONDS);
        }
        assertArrayEquals(b, Files.readAllBytes(live.toPath()));
        assertArrayEquals(new String[]{"window.json"}, dir.list());
    }
}
