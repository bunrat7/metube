package com.newtube.mobile;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.newtube.mobile.prefs.MeTubePrefs;

/**
 * MeTube(fork): swaps the two launcher activity-aliases declared in the stmobile manifest.
 *
 * <p>The aliases point at the same {@code SplashActivity}, so this only changes the launcher
 * label and icon (MeTube's black-and-white icon vs. inconspicuous mode with the real red YouTube app icon). The package id,
 * app internals and data do not change. Uses DONT_KILL_APP so the toggle takes effect without
 * restarting the process.</p>
 */
public final class LauncherBranding {
    private static final String ALIAS_METUBE = "com.newtube.mobile.MeTubeLauncher";
    private static final String ALIAS_YOUTUBE = "com.newtube.mobile.YouTubeLauncher";

    private LauncherBranding() {
    }

    public static void apply(Context context) {
        boolean inconspicuous = MeTubePrefs.instance(context).isLauncherInconspicuousEnabled();
        if (inconspicuous) {
            setEnabled(context, ALIAS_YOUTUBE, true);
            setEnabled(context, ALIAS_METUBE, false);
        } else {
            setEnabled(context, ALIAS_METUBE, true);
            setEnabled(context, ALIAS_YOUTUBE, false);
        }
    }

    private static void setEnabled(Context context, String alias, boolean enabled) {
        PackageManager pm = context.getPackageManager();
        ComponentName component = new ComponentName(context.getPackageName(), alias);
        int desired = enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        try {
            if (pm.getComponentEnabledSetting(component) != desired) {
                pm.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP);
            }
        } catch (RuntimeException e) {
            // Component missing in a trimmed build/older install: leave the launcher as it is.
        }
    }
}
