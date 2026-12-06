package com.lody.virtual.client.ipc;

import android.content.pm.ProviderInfo;
import android.os.Binder;
import android.os.DeadObjectException;
import android.os.RemoteException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.lody.virtual.server.interfaces.IPackageManager;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ContentProviderResolveReconnectTest {
    private interface Query { ProviderInfo resolve() throws Throwable; }

    private static IPackageManager service(Query query) {
        final Binder binder = new Binder();
        return (IPackageManager) Proxy.newProxyInstance(IPackageManager.class.getClassLoader(),
                new Class<?>[]{IPackageManager.class}, (proxy, method, args) -> {
                    if (method.getName().equals("asBinder")) return binder;
                    if (!method.getName().equals("resolveContentProvider"))
                        throw new AssertionError("Unexpected IPC: " + method.getName());
                    assertArrayEquals(new Object[]{"synthetic.virtual.authority", 7, 2}, args);
                    return query.resolve();
                });
    }

    @Test public void deadLookupUsesNewlyPublishedServiceWithoutClearingIt() throws Exception {
        final VPackageManager manager = new VPackageManager();
        final Field cache = VPackageManager.class.getDeclaredField("mService");
        cache.setAccessible(true);
        final ProviderInfo actual = new ProviderInfo();
        final int[] reads = {0};
        final IPackageManager replacement = service(() -> { reads[0]++; return actual; });
        cache.set(manager, service(() -> {
            reads[0]++;
            cache.set(manager, replacement);
            throw new DeadObjectException();
        }));
        assertSame(actual, manager.resolveContentProvider("synthetic.virtual.authority", 7, 2));
        assertSame(replacement, cache.get(manager));
        assertEquals(2, reads[0]);
    }

    @Test public void unavailableServiceRetriesAtMostOnceWithoutInventingAnAuthority() {
        final int[] lookups = {0};
        final VPackageManager manager = new VPackageManager() {
            @Override public IPackageManager getService() {
                lookups[0]++;
                return null;
            }
        };
        assertThrows(DeadObjectException.class,
                () -> manager.resolveContentProviderWithReconnect("synthetic.virtual.authority", 7, 2));
        assertEquals(2, lookups[0]);
    }

    @Test public void nonDeathFailureDoesNotRetryOrBecomeAnEmptyResult() {
        final int[] lookups = {0};
        for (Exception expected : new Exception[]{new SecurityException("denied"), new RemoteException("failure")}) {
            final VPackageManager manager = new VPackageManager() {
                @Override public IPackageManager getService() {
                    lookups[0]++;
                    return service(() -> { throw expected; });
                }
            };
            assertSame(expected, assertThrows(expected.getClass(),
                    () -> manager.resolveContentProviderWithReconnect("synthetic.virtual.authority", 7, 2)));
        }
        assertEquals(2, lookups[0]);
    }
}
