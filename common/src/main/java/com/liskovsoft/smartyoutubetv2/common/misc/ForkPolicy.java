package com.liskovsoft.smartyoutubetv2.common.misc;

import android.net.Uri;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * MeTube(fork): process-wide switches mirrored from the phone app's {@code MeTubePrefs}.
 *
 * <p>The common module cannot depend on the phone module, so the phone prefs push their values
 * here (on startup and on every change). Defaults match the fork's privacy posture.</p>
 */
public final class ForkPolicy {
    private static volatile boolean sBlockTelemetry = true;
    private static volatile boolean sSanitizeLinks = true;
    private static volatile boolean sReportWatchHistory = true;
    private static volatile boolean sAutoRemoveWatched = false;
    private static volatile boolean sCaptionsMenuReorganized = false;
    private static volatile boolean sHideWatchedHome = true;

    private static final Set<String> TRACKING_PARAMS = new HashSet<>(Arrays.asList(
            "si", "pp", "feature", "fbclid", "gclid", "dclid", "msclkid",
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "utm_id", "utm_name", "utm_reader", "utm_referrer"
    ));

    private ForkPolicy() {
    }

    public static boolean isTelemetryBlocked() {
        return sBlockTelemetry;
    }

    public static void setTelemetryBlocked(boolean blocked) {
        sBlockTelemetry = blocked;
    }

    public static boolean isLinkSanitizingEnabled() {
        return sSanitizeLinks;
    }

    public static void setLinkSanitizingEnabled(boolean enabled) {
        sSanitizeLinks = enabled;
    }

    public static boolean isWatchHistoryReportingEnabled() {
        return sReportWatchHistory;
    }

    public static void setWatchHistoryReportingEnabled(boolean enabled) {
        sReportWatchHistory = enabled;
    }

    public static boolean isAutoRemoveWatchedEnabled() {
        return sAutoRemoveWatched;
    }

    public static void setAutoRemoveWatchedEnabled(boolean enabled) {
        sAutoRemoveWatched = enabled;
    }

    public static boolean isCaptionsMenuReorganized() {
        return sCaptionsMenuReorganized;
    }

    public static void setCaptionsMenuReorganized(boolean reorganized) {
        sCaptionsMenuReorganized = reorganized;
    }

    /**
     * Whether Home/Suggestions drop videos watched past 95% while the group is built. MeTube's
     * phone app turns this off unless the user picked "Hide" for watched videos on Home, so the
     * Off and Dim modes can still show them.
     */
    public static boolean isHideWatchedHomeEnabled() {
        return sHideWatchedHome;
    }

    public static void setHideWatchedHomeEnabled(boolean enabled) {
        sHideWatchedHome = enabled;
    }

    /**
     * Strips tracking parameters (si, utm_*, fbclid, ...) from a YouTube/web link. Non-http links
     * and links without tracking parameters are returned unchanged.
     */
    public static String sanitizeUrl(String url) {
        if (url == null || !sSanitizeLinks) {
            return url;
        }
        try {
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return url;
            }
            if (uri.getQuery() == null) {
                return url;
            }
            Uri.Builder builder = uri.buildUpon().clearQuery();
            boolean changed = false;
            for (String name : uri.getQueryParameterNames()) {
                if (TRACKING_PARAMS.contains(name.toLowerCase(java.util.Locale.ROOT))) {
                    changed = true;
                    continue;
                }
                for (String value : uri.getQueryParameters(name)) {
                    builder.appendQueryParameter(name, value);
                }
            }
            return changed ? builder.build().toString() : url;
        } catch (RuntimeException e) {
            return url;
        }
    }
}
