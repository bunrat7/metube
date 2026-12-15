package com.newtube.mobile.prefs;

import android.content.Context;
import android.content.SharedPreferences;

import com.liskovsoft.smartyoutubetv2.common.misc.ForkPolicy;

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

    // Downloads (issue #199): every extra is off until the user turns it on.
    private static final String KEY_DL_LIKES = "download_likes";
    private static final String KEY_DL_CHANNEL_ICON = "download_channel_icon";
    private static final String KEY_DL_COMMENTS = "download_comments";
    private static final String KEY_DL_COMMENTS_COUNT = "download_comments_count";

    // Watch Later (issue #148)
    private static final String KEY_AUTO_REMOVE_WATCHED = "auto_remove_watched_watch_later";

    // Channel page header (issue #188)
    private static final String KEY_CHANNEL_HEADER = "channel_header_enhanced";

    // Branding camouflage (launcher name/icon only)
    private static final String KEY_CAMOUFLAGE = "launcher_camouflage";

    public static final String AUDIO_AUTO = "auto";
    public static final int DEFAULT_COMMENTS_COUNT = 20;

    private static MeTubePrefs sInstance;
    private final SharedPreferences mPrefs;

    private MeTubePrefs(Context context) {
        mPrefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        syncPolicy();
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
    // Branding camouflage
    // ---------------------------------------------------------------------------------------------

    /** Cosmetically show "YouTube" as the launcher name and the classic icon. Default off. */
    public boolean isLauncherCamouflageEnabled() {
        return mPrefs.getBoolean(KEY_CAMOUFLAGE, false);
    }

    public void setLauncherCamouflageEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_CAMOUFLAGE, enabled).apply();
    }
}
