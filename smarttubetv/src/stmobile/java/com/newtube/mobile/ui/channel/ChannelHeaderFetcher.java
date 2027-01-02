package com.newtube.mobile.ui.channel;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.newtube.mobile.ui.common.PrivacyProxy;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the real channel banner from YouTube's public channel page. The video list only
 * carries a video thumbnail in bgImageUrl, which is not a banner.
 */
final class ChannelHeaderFetcher {
    // v2: the first version could cache an avatar or a video thumbnail as the banner. A new
    // preference file invalidates those cached values on upgrade.
    private static final String PREF = "metube_channel_header_cache_v2";
    private static final long CACHE_TTL_MS = 6L * 60 * 60 * 1000;
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36";
    private static final Pattern URL_FIELD =
            Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"");

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "metube-channel-header");
        thread.setDaemon(true);
        return thread;
    });
    private static final ConcurrentHashMap<String, Info> MEMORY = new ConcurrentHashMap<>();

    static final class Info {
        @Nullable String bannerUrl;

        boolean isEmpty() {
            return TextUtils.isEmpty(bannerUrl);
        }
    }

    interface Callback {
        void onInfo(Info info);
    }

    private ChannelHeaderFetcher() {
    }

    static void fetch(Context context, @Nullable String channelId, Callback callback) {
        if (context == null || TextUtils.isEmpty(channelId)) {
            return;
        }
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        String id = channelId.trim();

        Info cached = MEMORY.get(id);
        if (cached == null) {
            cached = readDisk(app, id);
            if (cached != null) {
                MEMORY.put(id, cached);
            }
        }
        if (cached != null && !cached.isEmpty()) {
            Info out = copy(cached);
            main.post(() -> callback.onInfo(out));
            if (System.currentTimeMillis() - readFetchedAt(app, id) < CACHE_TTL_MS) {
                return;
            }
        }

        final Info seed = cached != null ? copy(cached) : new Info();
        EXECUTOR.execute(() -> {
            Info fresh = fetchBlocking(app, id);
            Info merged = new Info();
            merged.bannerUrl = !TextUtils.isEmpty(fresh.bannerUrl) ? fresh.bannerUrl : seed.bannerUrl;
            if (!merged.isEmpty()) {
                MEMORY.put(id, merged);
                writeDisk(app, id, merged);
            }
            Info out = copy(merged);
            main.post(() -> callback.onInfo(out));
        });
    }

    private static Info copy(Info source) {
        Info out = new Info();
        out.bannerUrl = source.bannerUrl;
        return out;
    }

    private static Info fetchBlocking(Context context, String channelId) {
        Info info = new Info();
        info.bannerUrl = fetchBanner(context, channelId);
        return info;
    }

    @Nullable
    private static String fetchBanner(Context context, String channelId) {
        String html = fetchText(context, "https://www.youtube.com/channel/" + channelId + "?hl=en");
        if (html == null) {
            return null;
        }
        return extractBanner(html);
    }

    /**
     * Pull the banner source out of ytInitialData. Only URLs inside the banner object(s) are
     * considered, and video thumbnails (i.ytimg.com) and avatars (square crop ending in -no-rj)
     * are rejected, so a missing banner becomes the placeholder instead of a wrong image.
     */
    @Nullable
    private static String extractBanner(String html) {
        int marker = html.indexOf("\"imageBannerViewModel\"");
        if (marker >= 0) {
            String block = extractObject(html, marker);
            String url = pickBannerUrl(block);
            if (url != null) {
                return url;
            }
        }
        // Older/newer layouts nest the banner inside pageHeaderViewModel.banner. Scan only that
        // object's banner field so the avatar and metadata thumbnails are never candidates.
        marker = html.indexOf("\"pageHeaderViewModel\"");
        if (marker >= 0) {
            String header = extractObject(html, marker);
            if (header != null) {
                int bannerKey = header.indexOf("\"banner\"");
                while (bannerKey >= 0) {
                    String banner = extractObject(header, bannerKey + 8);
                    String url = pickBannerUrl(banner);
                    if (url != null) {
                        return url;
                    }
                    bannerKey = header.indexOf("\"banner\"", bannerKey + 8);
                }
            }
        }
        return null;
    }

    /** Returns the balanced {...} block starting at the first '{' at or after {@code from}. */
    @Nullable
    private static String extractObject(String source, int from) {
        int start = source.indexOf('{', from);
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        int limit = Math.min(source.length(), start + 200_000);
        for (int i = start; i < limit; i++) {
            char c = source.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    @Nullable
    private static String pickBannerUrl(@Nullable String block) {
        if (block == null) {
            return null;
        }
        Matcher matcher = URL_FIELD.matcher(block);
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        while (matcher.find()) {
            String url = unescape(matcher.group(1));
            if (!isBannerCandidate(url)) {
                continue;
            }
            int score = bannerScore(url);
            if (score > bestScore) {
                bestScore = score;
                best = url;
            }
        }
        return best;
    }

    private static boolean isBannerCandidate(String url) {
        if (!url.startsWith("https://")) {
            return false;
        }
        // i.ytimg.com/vi/... are video thumbnails, not banners.
        if (url.contains("ytimg.com")) {
            return false;
        }
        if (!url.contains("googleusercontent.com") && !url.contains("ggpht.com")) {
            return false;
        }
        // Avatars/thumbnails are square crops ending in -no-rj; banners carry an fcrop.
        if (url.contains("-no-rj") && !url.contains("fcrop")) {
            return false;
        }
        return true;
    }

    private static int bannerScore(String url) {
        int score = 0;
        if (url.contains("fcrop")) {
            score += 100;
        }
        if (url.contains("/banner")) {
            score += 50;
        }
        if (url.contains("=w")) {
            score += 10;
        }
        // Prefer a larger rendition when several widths are offered.
        Matcher width = Pattern.compile("=w(\\d+)").matcher(url);
        if (width.find()) {
            try {
                score += Math.min(40, Integer.parseInt(width.group(1)) / 100);
            } catch (NumberFormatException ignored) {
            }
        }
        return score;
    }

    @Nullable
    private static String fetchText(Context context, String url) {
        HttpURLConnection connection = null;
        try {
            URL parsed = new URL(PrivacyProxy.rewriteUrl(context, url));
            connection = (HttpURLConnection) parsed.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", UA);
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.8");
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json,application/xml;q=0.9,*/*;q=0.8");
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                return null;
            }
            try (InputStream in = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                char[] buffer = new char[8192];
                int read;
                while ((read = reader.read(buffer)) > 0 && out.length() < 2_500_000) {
                    out.append(buffer, 0, read);
                }
                return out.toString();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String unescape(String raw) {
        return raw.replace("\\u0026", "&")
                .replace("\\/", "/")
                .replace("\\\"", "\"");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    @Nullable
    private static Info readDisk(Context context, String channelId) {
        try {
            String raw = prefs(context).getString("info_" + channelId, null);
            if (raw == null) {
                return null;
            }
            JSONObject json = new JSONObject(raw);
            Info info = new Info();
            info.bannerUrl = json.isNull("banner") ? null : json.optString("banner", null);
            return info;
        } catch (Exception e) {
            return null;
        }
    }

    private static long readFetchedAt(Context context, String channelId) {
        return prefs(context).getLong("fetched_" + channelId, 0);
    }

    private static void writeDisk(Context context, String channelId, Info info) {
        try {
            JSONObject json = new JSONObject();
            json.putOpt("banner", info.bannerUrl);
            prefs(context).edit()
                    .putString("info_" + channelId, json.toString())
                    .putLong("fetched_" + channelId, System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {
        }
    }
}
