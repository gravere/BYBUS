package com.lody.virtual.client.stub;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import com.lody.virtual.client.VClient;

/** Read-only binding to the already running game, protected by SAFE_ACCESS on ShadowService. */
public final class CruiseServiceLease {
    public static final String ACTION = "io.github.gravere.bybus.CRUISE_PROCESS_LEASE";
    public static final String DESCRIPTOR = ACTION + ".v1";
    public static final String PID = "expectedPid";
    public static boolean matches(Intent intent) {
        return intent != null && ACTION.equals(intent.getAction());
    }
    public static IBinder bind(Intent intent) {
        // Never initialize a guest, or protect a Google/other process, through this entry point.
        if (intent.getIntExtra(PID, -1) != Process.myPid()
                || !"com.ProjectMoon.LimbusCompany".equals(VClient.get().getCurrentPackage())) return null;
        return new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                data.enforceInterface(DESCRIPTOR);
                if (reply == null) return false;
                ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
                ActivityManager.getMyMemoryState(info);
                reply.writeNoException();
                reply.writeInt(Process.myPid());
                reply.writeInt(info.importance);
                return true;
            }
        };
    }
    private CruiseServiceLease() { }
}
