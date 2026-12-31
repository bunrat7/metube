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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the real channel banner and latest upload date from YouTube's public channel page and
 * RSS feed. The video list only carries a video thumbnail in bgImageUrl, which is not a banner.
 */
final class ChannelHeaderFetcher {
    private static final String PREF = "metube_channel_header_cache";
    private static final long CACHE_TTL_MS = 6L * 60 * 60 * 1000;
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36";
    private static final Pattern URL_FIELD =
            Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern PUBLISHED =
            Pattern.compile("<published>([^<]+)</published>");

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "metube-channel-header");
        thread.setDaemon(true);
        return thread;
    });
    private static final ConcurrentHashMap<String, Info> MEMORY = new ConcurrentHashMap<>();

    static final class Info {
        @Nullable String bannerUrl;
        long lastUploadMs;

        boolean isEmpty() {
            return TextUtils.isEmpty(bannerUrl) && lastUploadMs <= 0;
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
            merged.lastUploadMs = fresh.lastUploadMs > 0 ? fresh.lastUploadMs : seed.lastUploadMs;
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
        out.lastUploadMs = source.lastUploadMs;
        return out;
    }

    private static Info fetchBlocking(Context context, String channelId) {
        Info info = new Info();
        info.bannerUrl = fetchBanner(context, channelId);
        info.lastUploadMs = fetchLastUpload(context, channelId);
        return info;
    }

    @Nullable
    private static String fetchBanner(Context context, String channelId) {
        String html = fetchText(context, "https://www.youtube.com/channel/" + channelId + "?hl=en");
        if (html == null) {
            return null;
        }
        int marker = html.indexOf("imageBannerViewModel");
        if (marker < 0) {
            marker = html.indexOf("pageHeaderViewModel");
        }
        if (marker < 0) {
            return null;
        }
        int end = Math.min(html.length(), marker + 16000);
        Matcher matcher = URL_FIELD.matcher(html);
        matcher.region(marker, end);
        while (matcher.find()) {
            String url = unescape(matcher.group(1));
            if (url.startsWith("https://") && (url.contains("googleusercontent.com")
                    || url.contains("ggpht.com") || url.contains("ytimg.com"))) {
                return url;
            }
        }
        return null;
    }

    private static long fetchLastUpload(Context context, String channelId) {
        String rss = fetchText(context,
                "https://www.youtube.com/feeds/videos.xml?channel_id=" + channelId);
        if (rss == null) {
            return 0;
        }
        int entry = rss.indexOf("<entry>");
        if (entry < 0) {
            entry = 0;
        }
        Matcher matcher = PUBLISHED.matcher(rss);
        matcher.region(entry, rss.length());
        if (!matcher.find()) {
            return 0;
        }
        return parseIsoTime(matcher.group(1));
    }

    private static long parseIsoTime(String value) {
        if (value == null) {
            return 0;
        }
        String[] formats = {"yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX"};
        for (String format : formats) {
            try {
                SimpleDateFormat parser = new SimpleDateFormat(format, Locale.US);
                parser.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date date = parser.parse(value.trim());
                if (date != null) {
                    return date.getTime();
                }
            } catch (Exception ignored) {
            }
        }
        return 0;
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
            info.lastUploadMs = json.optLong("lastUpload", 0);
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
            json.put("lastUpload", info.lastUploadMs);
            prefs(context).edit()
                    .putString("info_" + channelId, json.toString())
                    .putLong("fetched_" + channelId, System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {
        }
    }
}
