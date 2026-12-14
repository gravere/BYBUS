package com.example.limbuszhcn;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.IInterface;
import android.widget.EditText;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.lody.virtual.client.hook.base.MethodProxy;
import com.lody.virtual.client.hook.proxies.clipboard.ClipBoardStub;
import com.lody.virtual.helper.compat.ClipboardMethodCompat;
import com.xdja.zs.VAppPermissionManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

/** Real container cache plus framework entry points; Honor's extension is a contract fixture. */
@RunWith(AndroidJUnit4.class)
public class ClipboardCompatibilityTest {
    private ClipBoardStub stub;
    private ClipData saved;
    private static final String GUEST = "com.ProjectMoon.LimbusCompany";

    public interface ClipboardContract {
        void setPrimaryClip(ClipData clip, String pkg, String tag, int user, int device);
        void setPrimaryClip(ClipData clip, String pkg, String tag, int user, int device, boolean flag);
        ClipData getPrimaryClip(String pkg, String tag, int user, int device);
        ClipDescription getPrimaryClipDescription(String pkg, String tag, int user, int device);
        boolean hasPrimaryClip(String pkg, String tag, int user, int device);
        boolean hasHnPrimaryClip(String pkg, String tag, int user, int device);
        boolean hasClipboardText(String pkg, String tag, int user, int device);
        void clearPrimaryClip(String pkg, String tag, int user, int device);
    }
    public interface UnknownContract {
        String hasHnPrimaryClip(String pkg);
        String getPrimaryClipSource(String pkg);
    }
    public static class DeniedService implements UnknownContract {
        public String hasHnPrimaryClip(String pkg) { throw new SecurityException("denied"); }
        public String getPrimaryClipSource(String pkg) { throw new SecurityException("denied"); }
    }

    private Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }
    private Object call(String name, Object... args) throws Throwable {
        Method method = null;
        for (Method m : ClipboardContract.class.getMethods()) if (m.getName().equals(name)) method = m;
        assertNotNull(method);
        MethodProxy proxy = stub.getInvocationStub().getMethodProxy(name);
        assertNotNull("Production route missing: " + name, proxy);
        // A null backing service makes accidental forwarding fail instead of hiding the regression.
        return proxy.call(null, method, args);
    }
    private Object query(String name) throws Throwable { return call(name, GUEST, "tag", 0, 0); }
    private void set(ClipData clip) throws Throwable { call("setPrimaryClip", clip, GUEST, "tag", 0, 0); }

    @Before public void prepare() {
        stub = new ClipBoardStub();
        saved = VAppPermissionManager.get().getClipData();
        VAppPermissionManager.get().cacheClipData(null);
    }
    @After public void restore() { VAppPermissionManager.get().cacheClipData(saved); }

    @Test public void writesOnlyOnePlainTextItemWithoutChangingThePrivateCopy() throws Exception {
        Method set = ClipboardContract.class.getMethod("setPrimaryClip", ClipData.class, String.class,
                String.class, int.class, int.class);
        String host = context().getPackageName();
        for (String text : new String[]{"X123456789", "ABCde+/123=="}) {
            ClipData src = ClipData.newPlainText("fixture", text);
            Object[] args = {src, GUEST, "tag", 3, 7};
            Object[] out = ClipboardMethodCompat.gameCopy(set, args, GUEST, host);
            assertNotNull(out);
            assertNotSame(src, out[0]);
            assertEquals(GUEST, args[1]);
            assertEquals(host, out[1]);
            assertEquals("tag", out[2]);
            assertEquals(3, out[3]);
            assertEquals(7, out[4]);
            assertEquals(text, ((ClipData) out[0]).getItemAt(0).getText());
            Method set37 = ClipboardContract.class.getMethod("setPrimaryClip", ClipData.class, String.class,
                    String.class, int.class, int.class, boolean.class);
            for (boolean flag : new boolean[]{false,true}) {
                Object[] modern = ClipboardMethodCompat.gameCopy(set37,
                        new Object[]{src, GUEST, null, 3, 7, flag}, GUEST, host);
                assertNotNull(modern);
                assertEquals(host, modern[1]);
                assertEquals(flag, modern[5]);
                assertEquals(text, ((ClipData) modern[0]).getItemAt(0).getText());
            }
            src.addItem(new ClipData.Item("second"));
            assertNull(ClipboardMethodCompat.gameCopy(set, args, GUEST, host));
        }
        for (ClipData src : new ClipData[]{ClipData.newPlainText("fixture", ""),
                ClipData.newHtmlText("fixture","label","<b>label</b>"),
                ClipData.newRawUri("fixture", Uri.parse("content://bybus.test/item"))}) {
            assertNull(ClipboardMethodCompat.gameCopy(set, new Object[]{src,GUEST,null,0,0},GUEST,host));
        }
    }

    @Test public void honorQueryUsesTheSameCacheThroughCopyAndClear() throws Throwable {
        assertEquals(false, query("hasHnPrimaryClip"));
        set(ClipData.newPlainText("fixture", "synthetic transfer code"));
        assertEquals(true, query("hasHnPrimaryClip"));
        assertEquals(query("hasPrimaryClip"), query("hasHnPrimaryClip"));
        assertEquals("synthetic transfer code", ((ClipData) query("getPrimaryClip")).getItemAt(0).getText().toString());
        assertTrue(((ClipDescription) query("getPrimaryClipDescription")).hasMimeType("text/plain"));
        query("clearPrimaryClip");
        assertEquals(false, query("hasHnPrimaryClip"));
        assertEquals(false, query("hasPrimaryClip"));
        assertNull(query("getPrimaryClip"));
        assertNull(query("getPrimaryClipDescription"));
    }

    @Test public void uriClipIsNotReportedAsText() throws Throwable {
        set(ClipData.newRawUri("fixture", Uri.parse("content://bybus.test/item")));
        assertEquals(true, query("hasHnPrimaryClip"));
        assertEquals(false, query("hasClipboardText"));
        assertEquals(Uri.parse("content://bybus.test/item"), ((ClipData)query("getPrimaryClip")).getItemAt(0).getUri());
    }

    @Test public void emptyAndMultipleItemsHaveConsistentTextPresence() throws Throwable {
        ClipData clip = ClipData.newPlainText("fixture", "");
        set(clip);
        assertEquals(true, query("hasPrimaryClip"));
        assertEquals(false, query("hasClipboardText"));
        clip.addItem(new ClipData.Item("second"));
        set(clip);
        assertEquals(false, query("hasClipboardText"));
        set(ClipData.newPlainText("fixture", "primary"));
        assertEquals(true, query("hasClipboardText"));
    }

    @Test public void invalidClipIsNotAcknowledgedAsCopied() throws Throwable {
        try { set(null); fail("Null copy must not succeed"); }
        catch (IllegalArgumentException expected) { }
        assertEquals(false, query("hasPrimaryClip"));
    }

    @Test public void frameworkClipboardAndAccessibilityUseTheVirtualState() throws Throwable {
        ClipboardManager manager = (ClipboardManager)context().getSystemService(Context.CLIPBOARD_SERVICE);
        IInterface original = mirror.android.content.ClipboardManagerOreo.mService.get(manager);
        try {
            mirror.android.content.ClipboardManagerOreo.mService.set(manager, stub.getInvocationStub().getProxyInterface());
            manager.setPrimaryClip(ClipData.newPlainText("fixture", "framework text"));
            assertTrue(manager.hasPrimaryClip());
            assertEquals("framework text", manager.getPrimaryClip().getItemAt(0).getText().toString());
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                EditText field = new EditText(context());
                field.setText("editable");
                assertNotNull(field.createAccessibilityNodeInfo());
            });
            manager.clearPrimaryClip();
            assertFalse(manager.hasPrimaryClip());
        } finally {
            mirror.android.content.ClipboardManagerOreo.mService.set(manager, original);
        }
    }

    @Test public void listenerMappingPreservesTagUserDeviceAndForeignIdentity() throws Exception {
        for (Method method : Class.forName("android.content.IClipboard").getMethods()) {
            if (!method.getName().equals("addPrimaryClipChangedListener")
                    && !method.getName().equals("removePrimaryClipChangedListener")) continue;
            Class<?>[] types = method.getParameterTypes();
            Object[] args = new Object[types.length];
            args[1] = GUEST;
            for (int i = 2; i < args.length; i++) args[i] = types[i] == String.class ? GUEST : 17;
            Object[] before = args.clone();
            assertTrue(ClipboardMethodCompat.rewriteListenerCaller(method, args, GUEST, context().getPackageName()));
            assertEquals(context().getPackageName(), args[1]);
            for (int i = 0; i < args.length; i++) if (i != 1) assertEquals(before[i], args[i]);
            args[1] = "unrelated.caller";
            assertFalse(ClipboardMethodCompat.rewriteListenerCaller(method, args, GUEST, context().getPackageName()));
            assertEquals("unrelated.caller", args[1]);
        }
    }

    @Test public void virtualQueryAvoidsTheRealSystemPackageMismatch() throws Throwable {
        Class<?> iface = Class.forName("android.content.IClipboard");
        Method method = null;
        for (Method m : iface.getMethods()) if (m.getName().equals("hasPrimaryClip")) method = m;
        assertNotNull(method);
        Object[] args = new Object[method.getParameterCount()];
        args[0] = GUEST;
        for (int i = 1; i < args.length; i++) args[i] = method.getParameterTypes()[i] == String.class ? null : 0;
        Object system = mirror.android.content.ClipboardManagerOreo.mService.get(
                (ClipboardManager)context().getSystemService(Context.CLIPBOARD_SERVICE));
        try { method.invoke(system, args); fail("Unrelated package should fail system validation"); }
        catch (InvocationTargetException error) { assertTrue(error.getCause() instanceof SecurityException); }
        set(ClipData.newPlainText("fixture", "virtual only"));
        assertEquals(true, stub.getInvocationStub().getMethodProxy("hasPrimaryClip").call(system, method, args));
        assertEquals(GUEST, args[0]);
    }

    @Test public void unknownSignaturesAndPrivilegedOperationsKeepTheirErrors() throws Throwable {
        Method changed = UnknownContract.class.getMethod("hasHnPrimaryClip", String.class);
        assertNull(ClipboardMethodCompat.operation(changed));
        assertNull(ClipboardMethodCompat.operation(UnknownContract.class.getMethod("getPrimaryClipSource", String.class)));
        try { stub.getInvocationStub().getMethodProxy("hasHnPrimaryClip").call(new DeniedService(), changed, GUEST); fail(); }
        catch (InvocationTargetException error) { assertTrue(error.getCause() instanceof SecurityException); }
    }
}
