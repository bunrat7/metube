package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * MeTube(fork, issue #119): the anonymous ("Guest") local profile.
 *
 * <p>Everything here is stored outside the signed-in profiles in {@code AppPrefs} raw data under
 * {@code guest_*} keys, so signing in later never touches the guest's library and signing out
 * brings it straight back. Downloads are shared (they live in the download registry).</p>
 */
public final class GuestLibrary {
    public static final String WATCH_LATER_ID = "WL";
    public static final String PLAYLIST_PREFIX = "guest_pl_";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_WATCH_LATER = "watch_later";
    private static final String KEY_FOLLOWS = "follows";
    private static final String KEY_PLAYLISTS = "playlists";
    private static final int MAX_HISTORY = 300;

    private static GuestLibrary sInstance;
    private final Context mContext;
    private final List<Video> mHistory = new ArrayList<>();
    private final List<Video> mWatchLater = new ArrayList<>();
    private final List<Video> mFollows = new ArrayList<>();
    private final List<GuestPlaylist> mPlaylists = new ArrayList<>();
    private boolean mLoaded;

    public static final class GuestPlaylist {
        public String id;
        public String title;
        public final List<Video> videos = new ArrayList<>();
    }

    /** Minimal {@link PlaylistInfo} backed by the guest library (used by the playlist menus). */
    public static final class GuestPlaylistInfo implements PlaylistInfo {
        private final String mTitle;
        private final String mPlaylistId;
        private boolean mSelected;

        public GuestPlaylistInfo(String title, String playlistId, boolean selected) {
            mTitle = title;
            mPlaylistId = playlistId;
            mSelected = selected;
        }

        @Override
        public String getTitle() {
            return mTitle;
        }

        @Override
        public String getPlaylistId() {
            return mPlaylistId;
        }

        @Override
        public boolean isSelected() {
            return mSelected;
        }

        public void setSelected(boolean selected) {
            mSelected = selected;
        }

        @Override
        public int getSize() {
            return -1;
        }

        @Override
        public int getCurrentIndex() {
            return -1;
        }
    }

    private GuestLibrary(Context context) {
        mContext = context != null ? context.getApplicationContext() : GlobalPreferences.context();
    }

    public static synchronized GuestLibrary instance() {
        if (sInstance == null) {
            sInstance = new GuestLibrary(GlobalPreferences.context());
        }
        return sInstance;
    }

    public static synchronized GuestLibrary instance(Context context) {
        if (sInstance == null) {
            sInstance = new GuestLibrary(context != null ? context : GlobalPreferences.context());
        }
        return sInstance;
    }

    private AppPrefs prefs() {
        Context context = mContext != null ? mContext : GlobalPreferences.context();
        return AppPrefs.instance(context);
    }

    @Nullable
    private static String str(int id) {
        Context context = GlobalPreferences.context();
        return context != null ? context.getString(id) : null;
    }

    /** Localized "%d video / videos" badge for a playlist card. */
    private static String videoCountBadge(int size) {
        Context context = GlobalPreferences.context();
        return context != null
                ? context.getResources().getQuantityString(R.plurals.guest_video_count, size, size)
                : String.valueOf(size);
    }

    private synchronized void ensureLoaded() {
        if (mLoaded) {
            return;
        }
        mLoaded = true;
        mHistory.clear();
        mWatchLater.clear();
        mFollows.clear();
        mPlaylists.clear();
        try {
            AppPrefs prefs = prefs();
            if (prefs == null) {
                return;
            }
            decodeVideoList(prefs.getGuestData(KEY_HISTORY), mHistory);
            decodeVideoList(prefs.getGuestData(KEY_WATCH_LATER), mWatchLater);
            decodeVideoList(prefs.getGuestData(KEY_FOLLOWS), mFollows);
            String playlists = prefs.getGuestData(KEY_PLAYLISTS);
            if (!TextUtils.isEmpty(playlists)) {
                JSONArray array = new JSONArray(playlists);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    GuestPlaylist playlist = new GuestPlaylist();
                    playlist.id = obj.optString("id", null);
                    playlist.title = obj.optString("title", null);
                    decodeVideoList(obj.optJSONArray("videos"), playlist.videos);
                    if (playlist.id != null) {
                        mPlaylists.add(playlist);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Corrupt guest data: start with an empty local profile rather than crash.
        }
    }

    private void persistHistory() {
        try {
            prefs().setGuestData(KEY_HISTORY, encodeVideoList(mHistory));
        } catch (Throwable ignored) { }
    }

    private void persistWatchLater() {
        try {
            prefs().setGuestData(KEY_WATCH_LATER, encodeVideoList(mWatchLater));
        } catch (Throwable ignored) { }
    }

    private void persistFollows() {
        try {
            prefs().setGuestData(KEY_FOLLOWS, encodeVideoList(mFollows));
        } catch (Throwable ignored) { }
    }

    private void persistPlaylists() {
        try {
            JSONArray array = new JSONArray();
            for (GuestPlaylist playlist : mPlaylists) {
                JSONObject obj = new JSONObject();
                obj.put("id", playlist.id);
                obj.put("title", playlist.title);
                obj.put("videos", encodeVideoList(playlist.videos));
                array.put(obj);
            }
            prefs().setGuestData(KEY_PLAYLISTS, array.toString());
        } catch (Throwable ignored) { }
    }

    // ---------------------------------------------------------------------------------------------
    // History
    // ---------------------------------------------------------------------------------------------

    public synchronized List<Video> getHistory() {
        ensureLoaded();
        return new ArrayList<>(mHistory);
    }

    public synchronized void addHistory(Video video) {
        if (video == null || TextUtils.isEmpty(video.videoId)) {
            return;
        }
        ensureLoaded();
        removeById(mHistory, video.videoId);
        Video copy = copyForStorage(video);
        mHistory.add(0, copy);
        while (mHistory.size() > MAX_HISTORY) {
            mHistory.remove(mHistory.size() - 1);
        }
        persistHistory();
    }

    public synchronized void updateHistoryProgress(String videoId, int percentWatched) {
        if (TextUtils.isEmpty(videoId)) {
            return;
        }
        ensureLoaded();
        for (Video item : mHistory) {
            if (videoId.equals(item.videoId)) {
                item.percentWatched = percentWatched;
                persistHistory();
                return;
            }
        }
    }

    public synchronized void removeHistory(String videoId) {
        ensureLoaded();
        if (removeById(mHistory, videoId)) {
            persistHistory();
        }
    }

    public synchronized void clearHistory() {
        ensureLoaded();
        mHistory.clear();
        persistHistory();
    }

    // ---------------------------------------------------------------------------------------------
    // Watch later
    // ---------------------------------------------------------------------------------------------

    public synchronized List<Video> getWatchLater() {
        ensureLoaded();
        return new ArrayList<>(mWatchLater);
    }

    public synchronized boolean isInWatchLater(String videoId) {
        if (videoId == null) {
            return false;
        }
        ensureLoaded();
        return indexOfId(mWatchLater, videoId) >= 0;
    }

    public synchronized void addToWatchLater(Video video) {
        if (video == null || TextUtils.isEmpty(video.videoId)) {
            return;
        }
        ensureLoaded();
        if (indexOfId(mWatchLater, video.videoId) >= 0) {
            return;
        }
        mWatchLater.add(0, copyForStorage(video));
        persistWatchLater();
    }

    public synchronized void removeFromWatchLater(String videoId) {
        ensureLoaded();
        if (removeById(mWatchLater, videoId)) {
            persistWatchLater();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Follows (local subscriptions)
    // ---------------------------------------------------------------------------------------------

    public synchronized List<Video> getFollows() {
        ensureLoaded();
        return new ArrayList<>(mFollows);
    }

    public static String channelKey(Video video) {
        if (video == null) {
            return null;
        }
        if (!TextUtils.isEmpty(video.channelId)) {
            return video.channelId;
        }
        if (!TextUtils.isEmpty(video.author)) {
            return "author:" + video.author;
        }
        return null;
    }

    public synchronized boolean isFollowing(Video video) {
        return isFollowingKey(channelKey(video));
    }

    public synchronized boolean isFollowing(String channelId) {
        return isFollowingKey(channelId);
    }

    private boolean isFollowingKey(String key) {
        if (TextUtils.isEmpty(key)) {
            return false;
        }
        ensureLoaded();
        for (Video channel : mFollows) {
            if (key.equals(channelKey(channel))) {
                return true;
            }
        }
        return false;
    }

    public synchronized boolean toggleFollow(Video video) {
        String key = channelKey(video);
        if (key == null) {
            return false;
        }
        ensureLoaded();
        int index = -1;
        for (int i = 0; i < mFollows.size(); i++) {
            if (key.equals(channelKey(mFollows.get(i)))) {
                index = i;
                break;
            }
        }
        if (index >= 0) {
            mFollows.remove(index);
            persistFollows();
            return false;
        }
        Video channel = new Video();
        channel.title = firstNonEmpty(video.getAuthor(), video.title, video.author);
        channel.author = channel.title;
        channel.channelId = firstNonEmpty(video.channelId, video.author, channel.title);
        channel.cardImageUrl = firstNonEmpty(video.cardImageUrl, video.altCardImageUrl);
        channel.bgImageUrl = video.bgImageUrl;
        channel.subscriberCount = video.subscriberCount;
        channel.itemType = MediaItem.TYPE_CHANNEL;
        channel.isSubscribed = true;
        mFollows.add(channel);
        persistFollows();
        return true;
    }

    public synchronized void setFollowing(Video video, boolean following) {
        if (video == null) {
            return;
        }
        if (isFollowing(video) == following) {
            return;
        }
        toggleFollow(video);
    }

    // ---------------------------------------------------------------------------------------------
    // User playlists
    // ---------------------------------------------------------------------------------------------

    public synchronized List<GuestPlaylist> getPlaylists() {
        ensureLoaded();
        return new ArrayList<>(mPlaylists);
    }

    @Nullable
    public synchronized GuestPlaylist getPlaylist(String playlistId) {
        if (playlistId == null) {
            return null;
        }
        ensureLoaded();
        if (WATCH_LATER_ID.equals(playlistId)) {
            GuestPlaylist watchLater = new GuestPlaylist();
            watchLater.id = WATCH_LATER_ID;
            watchLater.title = str(R.string.guest_watch_later);
            watchLater.videos.addAll(mWatchLater);
            return watchLater;
        }
        for (GuestPlaylist playlist : mPlaylists) {
            if (playlistId.equals(playlist.id)) {
                return playlist;
            }
        }
        return null;
    }

    public synchronized List<Video> getPlaylistVideos(String playlistId) {
        GuestPlaylist playlist = getPlaylist(playlistId);
        if (playlist == null) {
            return new ArrayList<>();
        }
        List<Video> result = new ArrayList<>();
        for (Video video : playlist.videos) {
            Video copy = copyForStorage(video);
            copy.playlistId = playlistId;
            result.add(copy);
        }
        return result;
    }

    public synchronized String createPlaylist(String title) {
        ensureLoaded();
        long max = 0;
        for (GuestPlaylist playlist : mPlaylists) {
            if (playlist.id != null && playlist.id.startsWith(PLAYLIST_PREFIX)) {
                try {
                    max = Math.max(max, Long.parseLong(playlist.id.substring(PLAYLIST_PREFIX.length())));
                } catch (NumberFormatException ignored) { }
            }
        }
        GuestPlaylist playlist = new GuestPlaylist();
        playlist.id = PLAYLIST_PREFIX + (max + 1);
        playlist.title = TextUtils.isEmpty(title) ? str(R.string.playlist) : title;
        mPlaylists.add(playlist);
        persistPlaylists();
        return playlist.id;
    }

    public synchronized void renamePlaylist(String playlistId, String title) {
        GuestPlaylist playlist = findPlaylist(playlistId);
        if (playlist == null || TextUtils.isEmpty(title)) {
            return;
        }
        playlist.title = title;
        persistPlaylists();
    }

    public synchronized void deletePlaylist(String playlistId) {
        GuestPlaylist playlist = findPlaylist(playlistId);
        if (playlist == null) {
            return;
        }
        mPlaylists.remove(playlist);
        persistPlaylists();
    }

    private GuestPlaylist findPlaylist(String playlistId) {
        ensureLoaded();
        for (GuestPlaylist playlist : mPlaylists) {
            if (playlist.id != null && playlist.id.equals(playlistId)) {
                return playlist;
            }
        }
        return null;
    }

    public synchronized boolean addToPlaylist(String playlistId, Video video) {
        if (video == null || TextUtils.isEmpty(video.videoId)) {
            return false;
        }
        ensureLoaded();
        if (WATCH_LATER_ID.equals(playlistId)) {
            boolean existed = isInWatchLater(video.videoId);
            addToWatchLater(video);
            return !existed;
        }
        GuestPlaylist playlist = findPlaylist(playlistId);
        if (playlist == null) {
            return false;
        }
        if (indexOfId(playlist.videos, video.videoId) >= 0) {
            return false;
        }
        playlist.videos.add(0, copyForStorage(video));
        persistPlaylists();
        return true;
    }

    public synchronized boolean removeFromPlaylist(String playlistId, String videoId) {
        ensureLoaded();
        if (WATCH_LATER_ID.equals(playlistId)) {
            boolean existed = isInWatchLater(videoId);
            removeFromWatchLater(videoId);
            return existed;
        }
        GuestPlaylist playlist = findPlaylist(playlistId);
        if (playlist == null) {
            return false;
        }
        if (removeById(playlist.videos, videoId)) {
            persistPlaylists();
            return true;
        }
        return false;
    }

    public synchronized boolean isInPlaylist(String playlistId, String videoId) {
        ensureLoaded();
        if (WATCH_LATER_ID.equals(playlistId)) {
            return isInWatchLater(videoId);
        }
        GuestPlaylist playlist = findPlaylist(playlistId);
        return playlist != null && indexOfId(playlist.videos, videoId) >= 0;
    }

    /** Every playlist row for the add-to-playlist dialog: Watch later first, then the user's. */
    public synchronized List<PlaylistInfo> getPlaylistInfos(String videoId, @Nullable String watchLaterTitle) {
        ensureLoaded();
        List<PlaylistInfo> result = new ArrayList<>();
        result.add(new GuestPlaylistInfo(
                watchLaterTitle != null ? watchLaterTitle : str(R.string.guest_watch_later),
                WATCH_LATER_ID,
                isInWatchLater(videoId)));
        for (GuestPlaylist playlist : mPlaylists) {
            result.add(new GuestPlaylistInfo(playlist.title, playlist.id,
                    indexOfId(playlist.videos, videoId) >= 0));
        }
        return result;
    }

    // ---------------------------------------------------------------------------------------------
    // Cards for the browse sections
    // ---------------------------------------------------------------------------------------------

    public synchronized List<Video> getFollowCards() {
        ensureLoaded();
        List<Video> result = new ArrayList<>();
        for (Video follow : mFollows) {
            Video card = copyForStorage(follow);
            card.itemType = MediaItem.TYPE_CHANNEL;
            card.videoId = null;
            card.playlistId = null;
            card.isSubscribed = true;
            result.add(card);
        }
        return result;
    }

    public synchronized List<Video> getPlaylistCards(@Nullable String watchLaterTitle) {
        ensureLoaded();
        List<Video> result = new ArrayList<>();
        String thumbnail = null;
        if (!mWatchLater.isEmpty()) {
            thumbnail = mWatchLater.get(0).getCardImageUrl();
        }
        result.add(playlistCard(WATCH_LATER_ID,
                watchLaterTitle != null ? watchLaterTitle : str(R.string.guest_watch_later),
                mWatchLater.size(), thumbnail));
        for (GuestPlaylist playlist : mPlaylists) {
            String image = playlist.videos.isEmpty() ? null : playlist.videos.get(0).getCardImageUrl();
            result.add(playlistCard(playlist.id, playlist.title, playlist.videos.size(), image));
        }
        return result;
    }

    private static Video playlistCard(String id, String title, int size, String image) {
        Video card = new Video();
        card.title = title;
        card.playlistId = id;
        card.cardImageUrl = image;
        card.bgImageUrl = image;
        card.itemType = MediaItem.TYPE_PLAYLIST;
        card.badge = videoCountBadge(size);
        return card;
    }

    // ---------------------------------------------------------------------------------------------
    // Serialization helpers
    // ---------------------------------------------------------------------------------------------

    private static int indexOfId(List<Video> list, String videoId) {
        if (videoId == null) {
            return -1;
        }
        for (int i = 0; i < list.size(); i++) {
            if (videoId.equals(list.get(i).videoId)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean removeById(List<Video> list, String videoId) {
        int index = indexOfId(list, videoId);
        if (index >= 0) {
            list.remove(index);
            return true;
        }
        return false;
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (!TextUtils.isEmpty(value)) {
                return value;
            }
        }
        return null;
    }

    public static Video copyForStorage(Video source) {
        Video video = new Video();
        if (source == null) {
            return video;
        }
        video.id = source.id;
        video.title = source.title;
        video.deArrowTitle = source.deArrowTitle;
        video.unlocalizedTitle = source.unlocalizedTitle;
        video.secondTitle = source.secondTitle != null ? source.secondTitle.toString() : null;
        video.description = source.description;
        video.category = source.category;
        video.itemType = source.itemType;
        video.channelId = source.channelId;
        video.videoId = source.videoId;
        video.playlistId = source.playlistId;
        video.remotePlaylistId = source.remotePlaylistId;
        video.playlistIndex = source.playlistIndex;
        video.playlistParams = source.playlistParams;
        video.reloadPageKey = source.reloadPageKey;
        video.bgImageUrl = source.bgImageUrl;
        video.cardImageUrl = source.cardImageUrl;
        video.altCardImageUrl = source.altCardImageUrl;
        video.author = source.author;
        video.badge = source.badge;
        video.previewUrl = source.previewUrl;
        video.percentWatched = source.percentWatched;
        video.startTimeSeconds = source.startTimeSeconds;
        video.isLive = source.isLive;
        video.isUpcoming = source.isUpcoming;
        video.isShorts = source.isShorts;
        video.isMovie = source.isMovie;
        video.isSubscribed = source.isSubscribed;
        video.isRemote = source.isRemote;
        video.likeCount = source.likeCount;
        video.dislikeCount = source.dislikeCount;
        video.subscriberCount = source.subscriberCount;
        video.sectionId = source.sectionId;
        video.channelGroupId = source.channelGroupId;
        video.setDurationMs(source.getDurationMs());
        return video;
    }

    private static String encodeVideoList(List<Video> videos) throws Exception {
        JSONArray array = new JSONArray();
        for (Video video : videos) {
            array.put(encodeVideo(video));
        }
        return array.toString();
    }

    private static void decodeVideoList(String json, List<Video> out) {
        decodeVideoList(json != null ? parseArray(json) : null, out);
    }

    private static JSONArray parseArray(String json) {
        try {
            return new JSONArray(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static void decodeVideoList(@Nullable JSONArray array, List<Video> out) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            try {
                JSONObject obj = array.optJSONObject(i);
                if (obj != null) {
                    Video video = decodeVideo(obj);
                    if (video != null) {
                        out.add(video);
                    }
                }
            } catch (Throwable ignored) { }
        }
    }

    private static JSONObject encodeVideo(Video video) throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("id", video.id);
        put(obj, "title", video.title);
        put(obj, "deArrowTitle", video.deArrowTitle);
        put(obj, "unlocalizedTitle", video.unlocalizedTitle);
        put(obj, "secondTitle", video.secondTitle != null ? video.secondTitle.toString() : null);
        put(obj, "description", video.description);
        put(obj, "category", video.category);
        obj.put("itemType", video.itemType);
        put(obj, "channelId", video.channelId);
        put(obj, "videoId", video.videoId);
        put(obj, "playlistId", video.playlistId);
        put(obj, "remotePlaylistId", video.remotePlaylistId);
        obj.put("playlistIndex", video.playlistIndex);
        put(obj, "playlistParams", video.playlistParams);
        put(obj, "reloadPageKey", video.reloadPageKey);
        put(obj, "bgImageUrl", video.bgImageUrl);
        put(obj, "cardImageUrl", video.cardImageUrl);
        put(obj, "altCardImageUrl", video.altCardImageUrl);
        put(obj, "author", video.author);
        put(obj, "badge", video.badge);
        put(obj, "previewUrl", video.previewUrl);
        obj.put("percentWatched", video.percentWatched);
        obj.put("startTimeSeconds", video.startTimeSeconds);
        obj.put("isLive", video.isLive);
        obj.put("isUpcoming", video.isUpcoming);
        obj.put("isShorts", video.isShorts);
        obj.put("isMovie", video.isMovie);
        obj.put("isSubscribed", video.isSubscribed);
        obj.put("isRemote", video.isRemote);
        put(obj, "likeCount", video.likeCount);
        put(obj, "dislikeCount", video.dislikeCount);
        put(obj, "subscriberCount", video.subscriberCount);
        obj.put("durationMs", video.getDurationMs());
        return obj;
    }

    private static void put(JSONObject obj, String key, String value) throws Exception {
        if (value != null) {
            obj.put(key, value);
        }
    }

    private static Video decodeVideo(JSONObject obj) {
        Video video = new Video();
        video.id = obj.optInt("id", 0);
        video.title = optString(obj, "title");
        video.deArrowTitle = optString(obj, "deArrowTitle");
        video.unlocalizedTitle = optString(obj, "unlocalizedTitle");
        video.secondTitle = optString(obj, "secondTitle");
        video.description = optString(obj, "description");
        video.category = optString(obj, "category");
        video.itemType = obj.optInt("itemType", MediaItem.TYPE_UNDEFINED);
        video.channelId = optString(obj, "channelId");
        video.videoId = optString(obj, "videoId");
        video.playlistId = optString(obj, "playlistId");
        video.remotePlaylistId = optString(obj, "remotePlaylistId");
        video.playlistIndex = obj.optInt("playlistIndex", -1);
        video.playlistParams = optString(obj, "playlistParams");
        video.reloadPageKey = optString(obj, "reloadPageKey");
        video.bgImageUrl = optString(obj, "bgImageUrl");
        video.cardImageUrl = optString(obj, "cardImageUrl");
        video.altCardImageUrl = optString(obj, "altCardImageUrl");
        video.author = optString(obj, "author");
        video.badge = optString(obj, "badge");
        video.previewUrl = optString(obj, "previewUrl");
        video.percentWatched = (float) obj.optDouble("percentWatched", -1);
        video.startTimeSeconds = obj.optInt("startTimeSeconds", 0);
        video.isLive = obj.optBoolean("isLive", false);
        video.isUpcoming = obj.optBoolean("isUpcoming", false);
        video.isShorts = obj.optBoolean("isShorts", false);
        video.isMovie = obj.optBoolean("isMovie", false);
        video.isSubscribed = obj.optBoolean("isSubscribed", false);
        video.isRemote = obj.optBoolean("isRemote", false);
        video.likeCount = optString(obj, "likeCount");
        video.dislikeCount = optString(obj, "dislikeCount");
        video.subscriberCount = optString(obj, "subscriberCount");
        video.setDurationMs(obj.optLong("durationMs", -1));
        return video;
    }

    private static String optString(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) {
            return null;
        }
        return obj.optString(key, null);
    }
}
