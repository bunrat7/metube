package com.newtube.mobile.ui.common;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.newtube.mobile.prefs.MeTubePrefs;

/**
 * URL helper for the optional privacy-friendly YouTube proxy. The configured instance is a
 * YouTube front-end (for example an Invidious/Piped compatible host) used for non-InnerTube web
 * requests such as channel pages, feeds and images. InnerTube API traffic stays on YouTube so a
 * signed-in account keeps its own algorithmic home and recommendations.
 */
public final class PrivacyProxy {
    private PrivacyProxy() {
    }

    @Nullable
    public static String baseUrl(Context context) {
        return MeTubePrefs.instance(context).getPrivacyProxyBaseUrl();
    }

    public static boolean isEnabled(Context context) {
        return MeTubePrefs.instance(context).isPrivacyProxyEnabled();
    }

    /** Rewrites YouTube web/page/image URLs through the configured proxy when one is enabled. */
    public static String rewriteUrl(Context context, String url) {
        if (TextUtils.isEmpty(url) || !isEnabled(context)) {
            return url;
        }
        String base = baseUrl(context);
        if (TextUtils.isEmpty(base)) {
            return url;
        }
        Uri uri = Uri.parse(url);
        String host = uri.getHost();
        if (host == null) {
            return url;
        }
        if (host.equals("www.youtube.com") || host.equals("youtube.com")) {
            String path = uri.getEncodedPath();
            if (path == null) {
                path = "";
            }
            // YouTube feeds map directly onto the front-end's own feed endpoint.
            if (path.startsWith("/feeds/videos.xml")) {
                String channelId = uri.getQueryParameter("channel_id");
                if (!TextUtils.isEmpty(channelId)) {
                    return trimEnd(base) + "/feed/channel/" + Uri.encode(channelId);
                }
            }
            // Channel pages and other public web pages: let the instance proxy the path.
            if (path.startsWith("/channel/") || path.startsWith("/@")) {
                return trimEnd(base) + path + (uri.getEncodedQuery() != null ? "?" + uri.getEncodedQuery() : "");
            }
        }
        return url;
    }

    private static String trimEnd(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
