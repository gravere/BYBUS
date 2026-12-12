package com.lody.virtual.server.am;

import android.content.ComponentName;
import android.os.IBinder;
import com.lody.virtual.client.IVClient;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import android.content.pm.ApplicationInfo;
import android.content.pm.ServiceInfo;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ServiceProcessOwnershipTest {
    private static ProcessRecord member(String name, int uid, boolean live) {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = name;
        ProcessRecord record = new ProcessRecord(info, name, uid, 1, uid, true);
        IBinder binder = (IBinder) Proxy.newProxyInstance(IBinder.class.getClassLoader(),
                new Class[]{IBinder.class}, (proxy, method, args) -> {
                    if ("isBinderAlive".equals(method.getName())) return live;
                    throw new AssertionError("Unexpected binder call: " + method.getName());
                });
        record.client = (IVClient) Proxy.newProxyInstance(IVClient.class.getClassLoader(),
                new Class[]{IVClient.class}, (proxy, method, args) -> {
                    if ("asBinder".equals(method.getName())) return binder;
                    throw new AssertionError("Unexpected remote call: " + method.getName());
                });
        return record;
    }

    @Test public void helperAttachDoesNotTransactWithDyingMainProcess() {
        ProcessRecord current = member("local.test", 10001, true);
        ProcessRecord dead = member("local.test", 10001, false);
        ProcessRecord otherUser = member("local.test", 110001, true);
        ProcessRecord otherPackage = member("other.test", 10001, true);
        ProcessRecord sibling = member("local.test", 10001, true);
        assertFalse(current.hasLiveSibling(Arrays.asList(current, dead, otherUser, otherPackage)));
        assertTrue(current.hasLiveSibling(Arrays.asList(dead, sibling, current)));
        assertTrue(current.hasLiveSibling(Arrays.asList(sibling, dead)));
        sibling.client = null;
        assertFalse(current.hasLiveSibling(Arrays.asList(current, sibling)));
    }

    @Test public void oldBinderDeathDoesNotRemoveANewInstancesService() throws Exception {
        ActiveServices services = new ActiveServices(null);
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = "local.test.serviceowner";
        app.processName = app.packageName;
        ServiceInfo service = new ServiceInfo();
        service.packageName = app.packageName;
        service.name = app.packageName + ".ExampleService";
        service.processName = app.processName;
        service.applicationInfo = app;
        ProcessRecord old = new ProcessRecord(app, app.processName, 10001, 1, 0, false);
        ProcessRecord current = new ProcessRecord(app, app.processName, 10001, 1, 0, false);
        old.pid = current.pid = 312;
        Method getUser = ActiveServices.class.getDeclaredMethod("getUserSpace", int.class);
        getUser.setAccessible(true);
        Object user = getUser.invoke(services, 0);
        Method register = user.getClass().getDeclaredMethod("getOrCreateRunningServiceInfo", ServiceInfo.class, ProcessRecord.class);
        register.setAccessible(true);
        Object first = register.invoke(user, service, old);
        Object second = register.invoke(user, service, current);
        assertNotSame(first, second);
        Field records = user.getClass().getDeclaredField("mRunningServices");
        records.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) records.get(user);
        ComponentName component = new ComponentName(service.packageName, service.name);
        services.processDied(old);
        assertSame(second, map.get(component));
        services.processDied(current);
        assertFalse(map.containsKey(component));
    }
}
