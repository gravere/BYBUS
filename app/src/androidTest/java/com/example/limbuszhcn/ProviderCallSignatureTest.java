package com.example.limbuszhcn;

import android.os.Bundle;
import com.lody.virtual.client.hook.base.MethodBox;
import com.lody.virtual.client.hook.providers.ProviderHook;
import org.junit.Test;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import static org.junit.Assert.*;

/** Execute the production proxy against the actual platform signature families. */
public class ProviderCallSignatureTest {
    public static class Target {
        Object[] received;
        final Bundle result = new Bundle();
        private Bundle record(Object... values) { received = values; return result; }
        public Bundle call(String pkg, String method, String arg, Bundle extras) {
            return record(pkg, method, arg, extras);
        }
        public Bundle call(String pkg, String authority, String method, String arg, Bundle extras) {
            return record(pkg, authority, method, arg, extras);
        }
        public Bundle call(String pkg, String attribution, String authority, String method, String arg, Bundle extras) {
            return record(pkg, attribution, authority, method, arg, extras);
        }
        public Bundle call(Object attribution, String authority, String method, String arg, Bundle extras) {
            return record(attribution, authority, method, arg, extras);
        }
        public Bundle call(String value, int unknown) { return record(value, unknown); }
        public Bundle call(String pkg, String method, String arg, Bundle extras, boolean denied) {
            throw new SecurityException("fixture denial");
        }
    }
    private static class Hook extends ProviderHook {
        String methodName, argument; Bundle bundle; int intercepted;
        Hook(Target target) { super(target); }
        @Override protected void processArgs(Method method, Object... args) { }
        @Override public Bundle call(MethodBox box, String method, String arg, Bundle extras)
                throws InvocationTargetException {
            intercepted++; methodName = method; argument = arg; bundle = extras;
            return box.call();
        }
    }
    private void verify(Class<?>[] types, Object... args) throws Throwable {
        Target target = new Target(); Hook hook = new Hook(target);
        Method method = Target.class.getMethod("call", types);
        assertSame(target.result, hook.invoke(null, method, args));
        assertEquals(1, hook.intercepted);
        assertEquals("GET_global", hook.methodName);
        assertEquals("sqlite_compatibility_wal_flags", hook.argument);
        assertSame(args[args.length-1], hook.bundle);
        assertArrayEquals(args, target.received);
    }
    @Test public void androidEightKeepsPackageAndNullableExtras() throws Throwable {
        verify(new Class<?>[]{String.class,String.class,String.class,Bundle.class},
                "host", "GET_global", "sqlite_compatibility_wal_flags", null);
    }
    @Test public void androidTenKeepsAuthority() throws Throwable {
        verify(new Class<?>[]{String.class,String.class,String.class,String.class,Bundle.class},
                "host", "settings", "GET_global", "sqlite_compatibility_wal_flags", new Bundle());
    }
    @Test public void androidElevenAttributionDoesNotShiftExtrasIntoString() throws Throwable {
        verify(new Class<?>[]{String.class,String.class,String.class,String.class,String.class,Bundle.class},
                "host", "tag", "settings", "GET_global", "sqlite_compatibility_wal_flags", null);
    }
    @Test public void newerAttributionSourceKeepsIdentityAndExtras() throws Throwable {
        verify(new Class<?>[]{Object.class,String.class,String.class,String.class,Bundle.class},
                new Object(), "settings", "GET_global", "sqlite_compatibility_wal_flags", new Bundle());
    }
    @Test public void unknownSignatureForwardsWithoutInterception() throws Throwable {
        Target target = new Target(); Hook hook = new Hook(target);
        assertSame(target.result, hook.invoke(null, Target.class.getMethod("call", String.class, int.class), "opaque", 7));
        assertEquals(0, hook.intercepted); assertArrayEquals(new Object[]{"opaque",7},target.received);
    }
    @Test public void unknownSignaturePreservesProviderFailure() throws Throwable {
        Hook hook = new Hook(new Target());
        try {
            hook.invoke(null, Target.class.getMethod("call", String.class,String.class,String.class,Bundle.class,boolean.class),
                    "host", "GET_global", "key", null, true);
            fail("Provider denial must propagate");
        } catch (SecurityException expected) { assertEquals("fixture denial", expected.getMessage()); }
        assertEquals(0, hook.intercepted);
    }
}
