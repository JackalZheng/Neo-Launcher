package com.google.android.libraries.launcherclient;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;

import amirz.aidlbridge.IBridge;
import amirz.aidlbridge.IBridgeCallback;

/**
 * Pixel Bridge / AIDLBridge handshake.
 *
 * Pixel Bridge's WINDOW_OVERLAY service returns an {@code amirz.aidlbridge.IBridge}
 * binder, not {@code ILauncherOverlay}. The launcher must call
 * {@link IBridge#bindService} so the bridge can connect to Google App and
 * return a transact-proxy to the real overlay. Direct Google overlay binders
 * are forwarded unchanged.
 */
public class LauncherClientBridge extends IBridgeCallback.Stub implements ServiceConnection {
    private static final String TAG = "LauncherClientBridge";
    private static final String INTERFACE_DESCRIPTOR = "amirz.aidlbridge.IBridge";

    private final BaseClientService mClientService;
    private final int mFlags;
    private ComponentName mConnectionName;

    public LauncherClientBridge(BaseClientService launcherClientService, int flags) {
        mClientService = launcherClientService;
        mFlags = flags;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        try {
            if (service != null && INTERFACE_DESCRIPTOR.equals(service.getInterfaceDescriptor())) {
                IBridge bridge = IBridge.Stub.asInterface(service);
                try {
                    bridge.bindService(this, mFlags);
                } catch (RemoteException e) {
                    Log.e(TAG, "Failed to request Pixel Bridge to bind Google overlay", e);
                }
            } else {
                mClientService.onServiceConnected(name, service);
                mConnectionName = name;
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Unable to inspect overlay binder descriptor", e);
        }
    }

    @Override
    public void onBindingDied(ComponentName name) {
        mClientService.onBridgeLost();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        mClientService.onBridgeLost();
        if (mConnectionName != null) {
            mClientService.onServiceDisconnected(mConnectionName);
            mConnectionName = null;
        }
    }
}
