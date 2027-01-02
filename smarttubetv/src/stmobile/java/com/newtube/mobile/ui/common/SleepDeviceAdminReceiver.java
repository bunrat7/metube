package com.newtube.mobile.ui.common;

import android.app.admin.DeviceAdminReceiver;

/**
 * NEWTUBE(sleep-timer): empty device-admin receiver whose only policy is {@code force-lock}.
 * When the user activates it (Settings -> Sleep timer -> Lock phone), the sleep flow can call
 * {@code DevicePolicyManager.lockNow()} after the sleep popup closes. Without activation the
 * flow simply closes the app.
 */
public class SleepDeviceAdminReceiver extends DeviceAdminReceiver {
}
