package com.lody.virtual.client.ipc;

import android.os.Binder;
import android.os.DeadObjectException;
import android.os.RemoteException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.lody.virtual.server.interfaces.IPackageManager;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NameForUidReconnectTest {
    private static final int VIRTUAL_UID = 210037;
    private interface Read { String run() throws Throwable; }

    private static IPackageManager service(Read read) {
        Binder binder = new Binder();
        return (IPackageManager) Proxy.newProxyInstance(IPackageManager.class.getClassLoader(),
                new Class<?>[]{IPackageManager.class}, (proxy, method, args) -> {
                    if (method.getName().equals("asBinder")) return binder;
                    assertEquals("getNameForUid", method.getName());
                    assertArrayEquals(new Object[]{VIRTUAL_UID}, args);
                    return read.run();
                });
    }

    @Test public void keepsConcurrentReplacementAndRepeatsTheExactUidReadOnce() throws Exception {
        VPackageManager manager = new VPackageManager();
        Field cache = VPackageManager.class.getDeclaredField("mService");
        cache.setAccessible(true);
        AtomicInteger reads = new AtomicInteger();
        IPackageManager replacement = service(() -> {
            reads.incrementAndGet();
            return "synthetic.virtual.guest";
        });
        cache.set(manager, service(() -> {
            reads.incrementAndGet();
            cache.set(manager, replacement);
            throw new DeadObjectException();
        }));
        assertEquals("synthetic.virtual.guest", manager.getNameForUid(VIRTUAL_UID));
        assertEquals(2, reads.get());
        assertSame(replacement, cache.get(manager));
    }

    @Test public void secondDeathAndUnrelatedRemoteFailurePropagate() {
        for (Exception expected : new Exception[]{new DeadObjectException(), new RemoteException("unrelated")}) {
            AtomicInteger reads = new AtomicInteger();
            VPackageManager manager = new VPackageManager() {
                @Override public IPackageManager getService() {
                    return service(() -> { reads.incrementAndGet(); throw expected; });
                }
            };
            assertSame(expected, assertThrows(expected.getClass(), () -> manager.getNameForUidWithReconnect(VIRTUAL_UID)));
            assertEquals(expected instanceof DeadObjectException ? 2 : 1, reads.get());
        }
    }

    @Test public void unknownUidRemainsUnknownWithoutRetryOrHostFallback() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        VPackageManager manager = new VPackageManager() {
            @Override public IPackageManager getService() {
                return service(() -> { reads.incrementAndGet(); return null; });
            }
        };
        assertNull(manager.getNameForUidWithReconnect(VIRTUAL_UID));
        assertEquals(1, reads.get());
    }
}
