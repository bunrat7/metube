package com.newtube.mobile.prefs;

import android.content.Context;
import android.content.SharedPreferences;

import com.liskovsoft.smartyoutubetv2.common.misc.ForkPolicy;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * NEWTUBE(fork): prefs that only exist in the phone fork's MeTube feature set. Kept in one small
 * file (plain {@link SharedPreferences}) so the fork's defaults are visible in a single place
 * instead of being threaded through the upstream {@code *Data} classes.
 *
 * <p>Every getter returns the documented default when the user has never touched the row, so a
 * fresh install matches the intended behavior and an upgrade from NewTube keeps working.</p>
 */
public final class MeTubePrefs {
    private static final String FILE = "metube_prefs";

    // Playback / privacy
    private static final String KEY_HIDE_CAST = "hide_cast_button";
    private static final String KEY_BLOCK_TELEMETRY = "block_telemetry";
    private static final String KEY_SANITIZE_LINKS = "sanitize_shared_links";
    private static final String KEY_REPORT_WATCH_HISTORY = "report_watch_history";
    private static final String KEY_PREFERRED_AUDIO = "preferred_audio_language";
    private static final String KEY_SLEEP_LAST_MINUTES = "sleep_timer_last_minutes";
    private static final String KEY_CAPTIONS_MENU_REORG = "captions_menu_reorganized";
    private static final String KEY_TOP_ICON_ORDER = "player_top_icon_order";
    private static final String KEY_TOP_ICON_SLEEP_HIDDEN = "player_top_icon_sleep_hidden";
    private static final String KEY_TOP_ICON_SUBTITLES_HIDDEN = "player_top_icon_subtitles_hidden";
    private static final String KEY_TOP_ICON_MORE_HIDDEN = "player_top_icon_more_hidden";
    private static final String KEY_SUBTITLE_PRIORITIZE_OTHER = "subtitle_prioritize_other_languages";
    private static final String KEY_SUBTITLE_OTHER_LANGUAGES = "subtitle_other_languages";
    private static final String KEY_DOWNLOAD_SUBTITLE_LANGUAGES = "download_subtitle_languages";
    private static final String KEY_PRIVACY_PROXY = "privacy_proxy_enabled";
    private static final String KEY_PRIVACY_PROXY_URL = "privacy_proxy_url";

    /** Public, privacy-friendly front-end used until the user picks another instance. */
    public static final String DEFAULT_PRIVACY_PROXY_URL = "https://inv.nadeko.net";

    // Downloads (issue #199): every extra is off until the user turns it on.
    private static final String KEY_DL_LIKES = "download_likes";
    private static final String KEY_DL_CHANNEL_ICON = "download_channel_icon";
    private static final String KEY_DL_COMMENTS = "download_comments";
    private static final String KEY_DL_COMMENTS_COUNT = "download_comments_count";

    // Watch Later (issue #148)
    private static final String KEY_AUTO_REMOVE_WATCHED = "auto_remove_watched_watch_later";

    // Channel page header (issue #188)
    private static final String KEY_CHANNEL_HEADER = "channel_header_enhanced";

    // Feeds: blocked keywords and watched-video modes
    private static final String KEY_BLOCKED_KEYWORDS = "blocked_keywords";
    private static final String KEY_WATCHED_HOME_MODE = "watched_home_mode";
    private static final String KEY_WATCHED_SUBS_MODE = "watched_subscriptions_mode";

    // Inconspicuous mode (real YouTube name/icon on the launcher only)
    private static final String KEY_INCONSPICUOUS = "launcher_inconspicuous";
    private static final String KEY_CAMOUFLAGE_OLD = "launcher_camouflage";

    public static final String AUDIO_AUTO = "auto";
    public static final int DEFAULT_COMMENTS_COUNT = 20;

    /** Player top-right icon ids, in the persisted order. */
    public static final String TOP_ICON_SLEEP = "sleep";
    public static final String TOP_ICON_SUBTITLES = "subtitles";
    public static final String TOP_ICON_CAST = "cast";
    public static final String TOP_ICON_MORE = "more";
    private static final String[] TOP_ICON_DEFAULTS = {
            TOP_ICON_SLEEP, TOP_ICON_SUBTITLES, TOP_ICON_CAST, TOP_ICON_MORE
    };

    /** Watched videos in feeds: shown normally, dimmed, or hidden. */
    public static final int WATCHED_OFF = 0;
    public static final int WATCHED_DIM = 1;
    public static final int WATCHED_HIDE = 2;

    private static MeTubePrefs sInstance;
    private final SharedPreferences mPrefs;
    private String mCachedKeywordsRaw;
    private List<String> mCachedKeywords;
    private List<String> mCachedKeywordsFolded;

    private MeTubePrefs(Context context) {
        mPrefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        migrateWatchedModes();
        syncPolicy();
    }

    /**
     * Upgrading from NewTube: the old Hidden videos page wrote Home/Subscriptions "hide watched"
     * into {@link MediaServiceData}. Move those choices into the fork's Off/Dim/Hide modes (Hide)
     * when no mode has been picked yet, and clear the upstream flags so Off and Dim can show
     * watched videos again.
     */
    private void migrateWatchedModes() {
        try {
            MediaServiceData data = MediaServiceData.instance();
            boolean home = data.isContentHidden(MediaServiceData.CONTENT_WATCHED_HOME);
            boolean subscriptions = data.isContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS);
            if (home && !mPrefs.contains(KEY_WATCHED_HOME_MODE)) {
                mPrefs.edit().putInt(KEY_WATCHED_HOME_MODE, WATCHED_HIDE).apply();
            }
            if (subscriptions && !mPrefs.contains(KEY_WATCHED_SUBS_MODE)) {
                mPrefs.edit().putInt(KEY_WATCHED_SUBS_MODE, WATCHED_HIDE).apply();
            }
            if (home) {
                data.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, false);
            }
            if (subscriptions) {
                data.setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, false);
            }
        } catch (RuntimeException ignored) {
            // GlobalPreferences may not be ready yet (unit tests): try again next start.
        }
    }

    /**
     * MeTube(fork): the common modules cannot see phone prefs, so mirror the privacy switches
     * into {@link ForkPolicy} on startup and after every change.
     */
    public void syncPolicy() {
        ForkPolicy.setTelemetryBlocked(isTelemetryBlocked());
        ForkPolicy.setLinkSanitizingEnabled(isLinkSanitizingEnabled());
        ForkPolicy.setWatchHistoryReportingEnabled(isWatchHistoryReportingEnabled());
        ForkPolicy.setAutoRemoveWatchedEnabled(isAutoRemoveWatchedEnabled());
        ForkPolicy.setCaptionsMenuReorganized(isCaptionsMenuReorganized());
        ForkPolicy.setHideWatchedHomeEnabled(getWatchedHomeMode() == WATCHED_HIDE);
    }

    public static synchronized MeTubePrefs instance(Context context) {
        if (sInstance == null) {
            sInstance = new MeTubePrefs(context);
        }
        return sInstance;
    }

    // ---------------------------------------------------------------------------------------------
    // Playback / privacy
    // ---------------------------------------------------------------------------------------------

    /** Hide the cast button in the player. Default on: the fork ships with casting hidden. */
    public boolean isCastButtonHidden() {
        return mPrefs.getBoolean(KEY_HIDE_CAST, true);
    }

    public void setCastButtonHidden(boolean hidden) {
        mPrefs.edit().putBoolean(KEY_HIDE_CAST, hidden).apply();
    }

    /** Block playback/analytics pings to Google. Default on. */
    public boolean isTelemetryBlocked() {
        return mPrefs.getBoolean(KEY_BLOCK_TELEMETRY, true);
    }

    public void setTelemetryBlocked(boolean blocked) {
        mPrefs.edit().putBoolean(KEY_BLOCK_TELEMETRY, blocked).apply();
        syncPolicy();
    }

    /** Strip tracking parameters from links the app shares or opens. Default on. */
    public boolean isLinkSanitizingEnabled() {
        return mPrefs.getBoolean(KEY_SANITIZE_LINKS, true);
    }

    public void setLinkSanitizingEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_SANITIZE_LINKS, enabled).apply();
        syncPolicy();
    }

    /** Whether watched videos are reported to YouTube history. Default on (separate from pings). */
    public boolean isWatchHistoryReportingEnabled() {
        return mPrefs.getBoolean(KEY_REPORT_WATCH_HISTORY, true);
    }

    public void setWatchHistoryReportingEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_REPORT_WATCH_HISTORY, enabled).apply();
        syncPolicy();
    }

    /** "auto" = original language, else English; or an explicit language code. */
    public String getPreferredAudioLanguage() {
        return mPrefs.getString(KEY_PREFERRED_AUDIO, AUDIO_AUTO);
    }

    public void setPreferredAudioLanguage(String language) {
        mPrefs.edit().putString(KEY_PREFERRED_AUDIO, language != null ? language : AUDIO_AUTO).apply();
    }

    /** The duration the sleep-timer sheet starts on. Default 30 minutes. */
    public int getSleepTimerLastMinutes() {
        return mPrefs.getInt(KEY_SLEEP_LAST_MINUTES, 30);
    }

    public void setSleepTimerLastMinutes(int minutes) {
        mPrefs.edit().putInt(KEY_SLEEP_LAST_MINUTES, Math.max(5, minutes)).apply();
    }

    /** Opt-in reorganized subtitle menu. Default off (keep the current layout). */
    public boolean isCaptionsMenuReorganized() {
        return mPrefs.getBoolean(KEY_CAPTIONS_MENU_REORG, false);
    }

    public void setCaptionsMenuReorganized(boolean reorganized) {
        mPrefs.edit().putBoolean(KEY_CAPTIONS_MENU_REORG, reorganized).apply();
        syncPolicy();
    }

    /** Prioritize the app language (and real tracks) over other languages in the subtitle picker. */
    public boolean isSubtitlePrioritizeOtherLanguagesEnabled() {
        return mPrefs.getBoolean(KEY_SUBTITLE_PRIORITIZE_OTHER, true);
    }

    public void setSubtitlePrioritizeOtherLanguagesEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_SUBTITLE_PRIORITIZE_OTHER, enabled).apply();
    }

    /** Additional preferred subtitle languages (language codes or names), in priority order. */
    public List<String> getSubtitleOtherLanguages() {
        String raw = mPrefs.getString(KEY_SUBTITLE_OTHER_LANGUAGES, "");
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String token : raw.split(",")) {
            String value = token.trim();
            if (!value.isEmpty() && !result.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }

    public void setSubtitleOtherLanguages(List<String> languages) {
        List<String> clean = new ArrayList<>();
        if (languages != null) {
            for (String language : languages) {
                String value = language != null ? language.trim() : "";
                if (!value.isEmpty() && !clean.contains(value)) {
                    clean.add(value);
                }
            }
        }
        mPrefs.edit().putString(KEY_SUBTITLE_OTHER_LANGUAGES,
                android.text.TextUtils.join(",", clean)).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Download subtitle languages
    // ---------------------------------------------------------------------------------------------

    /**
     * Subtitle languages offered by the download picker. Unset means the app language only;
     * an explicitly empty list means downloads get no subtitles.
     */
    public boolean hasExplicitDownloadSubtitleLanguages() {
        return mPrefs.contains(KEY_DOWNLOAD_SUBTITLE_LANGUAGES);
    }

    /** Stored language codes (empty when the user chose none). Check the explicit flag first. */
    public List<String> getDownloadSubtitleLanguages() {
        String raw = mPrefs.getString(KEY_DOWNLOAD_SUBTITLE_LANGUAGES, "");
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String token : raw.split(",")) {
            String value = token.trim();
            if (!value.isEmpty() && !result.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }

    public void setDownloadSubtitleLanguages(List<String> languages) {
        List<String> clean = new ArrayList<>();
        if (languages != null) {
            for (String language : languages) {
                String value = language != null ? language.trim() : "";
                if (!value.isEmpty() && !clean.contains(value)) {
                    clean.add(value);
                }
            }
        }
        mPrefs.edit().putString(KEY_DOWNLOAD_SUBTITLE_LANGUAGES,
                android.text.TextUtils.join(",", clean)).apply();
    }

    /** Back to the default: only the app language can be downloaded. */
    public void resetDownloadSubtitleLanguages() {
        mPrefs.edit().remove(KEY_DOWNLOAD_SUBTITLE_LANGUAGES).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Privacy-friendly YouTube proxy (channel pages/feeds; InnerTube stays on YouTube)
    // ---------------------------------------------------------------------------------------------

    /** Route public YouTube web requests through the configured front-end. Default off. */
    public boolean isPrivacyProxyEnabled() {
        return mPrefs.getBoolean(KEY_PRIVACY_PROXY, false);
    }

    public void setPrivacyProxyEnabled(boolean enabled) {
        SharedPreferences.Editor editor = mPrefs.edit().putBoolean(KEY_PRIVACY_PROXY, enabled);
        if (enabled) {
            // A blank/invalid stored instance must never be used while the proxy is on:
            // fall back to the original trusted default and persist it.
            String stored = mPrefs.getString(KEY_PRIVACY_PROXY_URL, null);
            String clean = sanitizePrivacyProxyUrl(stored);
            if (!clean.equals(stored)) {
                editor.putString(KEY_PRIVACY_PROXY_URL, clean);
            }
        }
        editor.apply();
    }

    /** Configured front-end base URL, or the trusted public default when blank/invalid. */
    public String getPrivacyProxyBaseUrl() {
        String stored = mPrefs.getString(KEY_PRIVACY_PROXY_URL, null);
        String clean = sanitizePrivacyProxyUrl(stored);
        if (stored != null && !stored.equals(clean)) {
            mPrefs.edit().putString(KEY_PRIVACY_PROXY_URL, clean).apply();
        }
        return clean;
    }

    /** Stores an editable instance URL; blank or invalid input resets to the default instance. */
    public void setPrivacyProxyBaseUrl(String url) {
        mPrefs.edit().putString(KEY_PRIVACY_PROXY_URL, sanitizePrivacyProxyUrl(url)).apply();
    }

    public void resetPrivacyProxyBaseUrl() {
        mPrefs.edit().remove(KEY_PRIVACY_PROXY_URL).apply();
    }

    /** Accepts https://host[/path] (or a bare host, normalised to https) and rejects junk. */
    public static String sanitizePrivacyProxyUrl(String raw) {
        if (raw == null) {
            return DEFAULT_PRIVACY_PROXY_URL;
        }
        String value = raw.trim();
        if (value.isEmpty() || value.matches(".*\\s+.*")) {
            return DEFAULT_PRIVACY_PROXY_URL;
        }
        if (!value.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            value = "https://" + value;
        }
        try {
            android.net.Uri uri = android.net.Uri.parse(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || host.trim().isEmpty()
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || uri.getUserInfo() != null) {
                return DEFAULT_PRIVACY_PROXY_URL;
            }
            if (!host.matches("[A-Za-z0-9.-]+") || host.startsWith(".") || host.endsWith(".")) {
                return DEFAULT_PRIVACY_PROXY_URL;
            }
            while (value.endsWith("/")) {
                value = value.substring(0, value.length() - 1);
            }
            return value;
        } catch (Exception e) {
            return DEFAULT_PRIVACY_PROXY_URL;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Player top-right icon order / visibility (edited by the draggable layout sheet)
    // ---------------------------------------------------------------------------------------------

    /** Persisted top-right player icon order, always containing every known icon exactly once. */
    public List<String> getPlayerTopIconOrder() {
        String raw = mPrefs.getString(KEY_TOP_ICON_ORDER, null);
        List<String> order = new ArrayList<>();
        if (raw != null) {
            for (String token : raw.split(",")) {
                String id = token.trim();
                if (isKnownTopIcon(id) && !order.contains(id)) {
                    order.add(id);
                }
            }
        }
        for (String id : TOP_ICON_DEFAULTS) {
            if (!order.contains(id)) {
                order.add(id);
            }
        }
        return order;
    }

    public void setPlayerTopIconOrder(List<String> order) {
        List<String> clean = new ArrayList<>();
        if (order != null) {
            for (String token : order) {
                String id = token != null ? token.trim() : "";
                if (isKnownTopIcon(id) && !clean.contains(id)) {
                    clean.add(id);
                }
            }
        }
        for (String id : TOP_ICON_DEFAULTS) {
            if (!clean.contains(id)) {
                clean.add(id);
            }
        }
        mPrefs.edit().putString(KEY_TOP_ICON_ORDER, android.text.TextUtils.join(",", clean)).apply();
    }

    private static boolean isKnownTopIcon(String id) {
        for (String known : TOP_ICON_DEFAULTS) {
            if (known.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an icon is shown. The gear stays visible so the player can never lock itself out. */
    public boolean isPlayerTopIconVisible(String id) {
        if (TOP_ICON_MORE.equals(id)) {
            return true;
        }
        if (TOP_ICON_CAST.equals(id)) {
            return !isCastButtonHidden();
        }
        if (TOP_ICON_SLEEP.equals(id)) {
            return !mPrefs.getBoolean(KEY_TOP_ICON_SLEEP_HIDDEN, false);
        }
        if (TOP_ICON_SUBTITLES.equals(id)) {
            return !mPrefs.getBoolean(KEY_TOP_ICON_SUBTITLES_HIDDEN, false);
        }
        return true;
    }

    public void setPlayerTopIconVisible(String id, boolean visible) {
        if (TOP_ICON_MORE.equals(id)) {
            return;
        }
        if (TOP_ICON_CAST.equals(id)) {
            setCastButtonHidden(!visible);
            return;
        }
        if (TOP_ICON_SLEEP.equals(id)) {
            mPrefs.edit().putBoolean(KEY_TOP_ICON_SLEEP_HIDDEN, !visible).apply();
        } else if (TOP_ICON_SUBTITLES.equals(id)) {
            mPrefs.edit().putBoolean(KEY_TOP_ICON_SUBTITLES_HIDDEN, !visible).apply();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Downloads (issue #199): sidecar extras, all off by default.
    // ---------------------------------------------------------------------------------------------

    public boolean isDownloadLikesEnabled() {
        return mPrefs.getBoolean(KEY_DL_LIKES, false);
    }

    public void setDownloadLikesEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_DL_LIKES, enabled).apply();
    }

    public boolean isDownloadChannelIconEnabled() {
        return mPrefs.getBoolean(KEY_DL_CHANNEL_ICON, false);
    }

    public void setDownloadChannelIconEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_DL_CHANNEL_ICON, enabled).apply();
    }

    public boolean isDownloadCommentsEnabled() {
        return mPrefs.getBoolean(KEY_DL_COMMENTS, false);
    }

    public void setDownloadCommentsEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_DL_COMMENTS, enabled).apply();
    }

    public int getDownloadCommentsCount() {
        return mPrefs.getInt(KEY_DL_COMMENTS_COUNT, DEFAULT_COMMENTS_COUNT);
    }

    public void setDownloadCommentsCount(int count) {
        mPrefs.edit().putInt(KEY_DL_COMMENTS_COUNT, Math.max(1, count)).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Watch Later (issue #148)
    // ---------------------------------------------------------------------------------------------

    /** Automatically drop a video from Watch Later once it has been watched. Default off. */
    public boolean isAutoRemoveWatchedEnabled() {
        return mPrefs.getBoolean(KEY_AUTO_REMOVE_WATCHED, false);
    }

    public void setAutoRemoveWatchedEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_AUTO_REMOVE_WATCHED, enabled).apply();
        syncPolicy();
    }

    // ---------------------------------------------------------------------------------------------
    // Channel page (issue #188)
    // ---------------------------------------------------------------------------------------------

    /** Enhanced channel page header (banner, avatar, Follow/Subscribe, bell). Default on. */
    public boolean isChannelHeaderEnhanced() {
        return mPrefs.getBoolean(KEY_CHANNEL_HEADER, true);
    }

    public void setChannelHeaderEnhanced(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_CHANNEL_HEADER, enabled).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Feeds: blocked channels & keywords, watched videos
    // ---------------------------------------------------------------------------------------------

    /** Lowercase, accent-free form used to match keywords and titles. */
    public static String foldText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
    }

    private static String normalizeKeyword(String keyword) {
        return keyword == null ? "" : keyword.trim().replaceAll("\\s+", " ");
    }

    private synchronized void loadKeywordsIfNeeded() {
        String raw = mPrefs.getString(KEY_BLOCKED_KEYWORDS, "");
        if (raw == null) {
            raw = "";
        }
        if (mCachedKeywords != null && raw.equals(mCachedKeywordsRaw)) {
            return;
        }
        List<String> keywords = new ArrayList<>();
        List<String> folded = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            String keyword = normalizeKeyword(line);
            if (keyword.isEmpty()) {
                continue;
            }
            String key = foldText(keyword);
            if (key.isEmpty() || folded.contains(key)) {
                continue;
            }
            keywords.add(keyword);
            folded.add(key);
        }
        mCachedKeywordsRaw = raw;
        mCachedKeywords = Collections.unmodifiableList(keywords);
        mCachedKeywordsFolded = Collections.unmodifiableList(folded);
    }

    private void saveKeywords(List<String> keywords) {
        StringBuilder raw = new StringBuilder();
        for (String keyword : keywords) {
            if (raw.length() > 0) {
                raw.append('\n');
            }
            raw.append(keyword);
        }
        String stored = raw.toString();
        mPrefs.edit().putString(KEY_BLOCKED_KEYWORDS, stored).apply();
        List<String> folded = new ArrayList<>(keywords.size());
        for (String keyword : keywords) {
            folded.add(foldText(keyword));
        }
        mCachedKeywordsRaw = stored;
        mCachedKeywords = Collections.unmodifiableList(new ArrayList<>(keywords));
        mCachedKeywordsFolded = Collections.unmodifiableList(folded);
    }

    /** Titles of blocked channels, in the order they were added. */
    public synchronized List<String> getBlockedKeywords() {
        loadKeywordsIfNeeded();
        return mCachedKeywords;
    }

    /** The same keywords folded for case- and accent-insensitive substring matching. */
    public synchronized List<String> getBlockedKeywordsFolded() {
        loadKeywordsIfNeeded();
        return mCachedKeywordsFolded;
    }

    public synchronized void addBlockedKeyword(String keyword) {
        String normalized = normalizeKeyword(keyword);
        if (normalized.isEmpty()) {
            return;
        }
        loadKeywordsIfNeeded();
        String key = foldText(normalized);
        if (key.isEmpty() || mCachedKeywordsFolded.contains(key)) {
            return;
        }
        List<String> updated = new ArrayList<>(mCachedKeywords);
        updated.add(normalized);
        saveKeywords(updated);
    }

    public synchronized void removeBlockedKeyword(String keyword) {
        String normalized = normalizeKeyword(keyword);
        if (normalized.isEmpty()) {
            return;
        }
        loadKeywordsIfNeeded();
        String key = foldText(normalized);
        List<String> updated = new ArrayList<>(mCachedKeywords);
        boolean removed = false;
        for (Iterator<String> it = updated.iterator(); it.hasNext(); ) {
            if (foldText(it.next()).equals(key)) {
                it.remove();
                removed = true;
            }
        }
        if (removed) {
            saveKeywords(updated);
        }
    }

    private static int clampWatchedMode(int mode) {
        return mode < WATCHED_OFF ? WATCHED_OFF : Math.min(mode, WATCHED_HIDE);
    }

    public int getWatchedHomeMode() {
        return clampWatchedMode(mPrefs.getInt(KEY_WATCHED_HOME_MODE, WATCHED_OFF));
    }

    public void setWatchedHomeMode(int mode) {
        mPrefs.edit().putInt(KEY_WATCHED_HOME_MODE, clampWatchedMode(mode)).apply();
        syncPolicy();
    }

    public int getWatchedSubscriptionsMode() {
        return clampWatchedMode(mPrefs.getInt(KEY_WATCHED_SUBS_MODE, WATCHED_OFF));
    }

    public void setWatchedSubscriptionsMode(int mode) {
        mPrefs.edit().putInt(KEY_WATCHED_SUBS_MODE, clampWatchedMode(mode)).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Inconspicuous mode
    // ---------------------------------------------------------------------------------------------

    /** Show "YouTube" and the real red YouTube app icon on the launcher. Default off. */
    public boolean isLauncherInconspicuousEnabled() {
        if (mPrefs.contains(KEY_INCONSPICUOUS)) {
            return mPrefs.getBoolean(KEY_INCONSPICUOUS, false);
        }
        return mPrefs.getBoolean(KEY_CAMOUFLAGE_OLD, false);
    }

    public void setLauncherInconspicuousEnabled(boolean enabled) {
        mPrefs.edit()
                .putBoolean(KEY_INCONSPICUOUS, enabled)
                .remove(KEY_CAMOUFLAGE_OLD)
                .apply();
    }
}
