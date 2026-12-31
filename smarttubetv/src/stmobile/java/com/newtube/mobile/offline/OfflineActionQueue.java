package com.newtube.mobile.offline;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.util.Log;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.mediaserviceinterfaces.CommentsService;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.newtube.mobile.downloads.DownloadsBridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MeTube(fork): signed-in actions made while offline or while watching a downloaded file.
 *
 * <p>A download has no network for the watch page: rating the video, liking a comment, posting or
 * deleting a comment used to be refused. Those actions are instead applied to the screen at once
 * and stored here, scoped to the signed-in account that made them. When a validated connection
 * returns (and that same account is still selected) they are uploaded in order, one at a time, so
 * a reply never races the comment it answers.</p>
 */
public final class OfflineActionQueue {
    private static final String TAG = "OfflineActionQueue";
    private static final String PREFS = "newtube_offline_actions";
    private static final String KEY_ACTIONS = "actions";

    public static final int TYPE_RATING = 1;
    public static final int TYPE_COMMENT_LIKE = 2;
    public static final int TYPE_COMMENT_CREATE = 3;
    public static final int TYPE_COMMENT_DELETE = 4;

    public static final int RATING_NONE = 0;
    public static final int RATING_LIKE = 1;
    public static final int RATING_DISLIKE = 2;

    public interface Listener {
        void onQueueFlushed(int uploaded, int failed);
    }

    private static volatile OfflineActionQueue sInstance;

    private final Context mContext;
    private final SharedPreferences mPrefs;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean mFlushing = new AtomicBoolean(false);
    private final List<Listener> mListeners = new CopyOnWriteArrayList<>();

    private OfflineActionQueue(Context context) {
        mContext = context.getApplicationContext();
        mPrefs = mContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static OfflineActionQueue instance(Context context) {
        if (sInstance == null) {
            synchronized (OfflineActionQueue.class) {
                if (sInstance == null) {
                    sInstance = new OfflineActionQueue(context);
                }
            }
        }
        return sInstance;
    }

    /** Registers the connectivity listener and tries any queued actions left from earlier. */
    public static void install(Context context) {
        OfflineActionQueue queue = instance(context);
        queue.listenForNetwork();
        queue.flushAsync();
    }

    public void addListener(Listener listener) {
        if (listener != null && !mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        mListeners.remove(listener);
    }

    private void listenForNetwork() {
        ConnectivityManager manager = (ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    flushAsync();
                }

                @Override
                public void onCapabilitiesChanged(Network network,
                                                  android.net.NetworkCapabilities capabilities) {
                    if (capabilities.hasCapability(
                            android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        flushAsync();
                    }
                }
            });
        } catch (RuntimeException e) {
            // A missing permission or a duplicate callback on an unusual ROM: queueing still works,
            // startup/most UI actions call flushAsync directly as well.
            Log.w(TAG, "network callback unavailable", e);
        }
    }

    // ---------------------------------------------------------------------------------
    // Account helpers
    // ---------------------------------------------------------------------------------

    @Nullable
    public static Account selectedAccount() {
        try {
            return YouTubeSignInService.instance().getSelectedAccount();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** One channel: brand channels share name/email, not their page id (matches CommentsPanel). */
    @Nullable
    public static String accountKey(@Nullable Account account) {
        if (account == null) {
            return null;
        }
        String page = account instanceof YouTubeAccount ? ((YouTubeAccount) account).getPageIdToken() : null;
        return account.getName() + "\n" + account.getEmail() + "\n" + (page != null ? page : "");
    }

    @Nullable
    public static String currentAccountKey() {
        return accountKey(selectedAccount());
    }

    // ---------------------------------------------------------------------------------
    // Enqueue
    // ---------------------------------------------------------------------------------

    /** Stores the absolute rating to upload later; replaces any older pending rating for the video. */
    public boolean enqueueVideoRating(String videoId, int rating, int previousRating) {
        String account = currentAccountKey();
        if (account == null || videoId == null) {
            return false;
        }
        synchronized (this) {
            JSONArray actions = load();
            JSONArray next = new JSONArray();
            for (int i = 0; i < actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action == null) {
                    continue;
                }
                if (action.optInt("type") == TYPE_RATING
                        && account.equals(action.optString("account"))
                        && videoId.equals(action.optString("videoId"))) {
                    continue;
                }
                next.put(action);
            }
            JSONObject action = new JSONObject();
            try {
                action.put("id", UUID.randomUUID().toString());
                action.put("type", TYPE_RATING);
                action.put("account", account);
                action.put("videoId", videoId);
                action.put("rating", rating);
                action.put("from", previousRating);
            } catch (JSONException e) {
                return false;
            }
            next.put(action);
            save(next);
            return true;
        }
    }

    /** The pending absolute rating for {@code videoId}, or null when none is queued. */
    @Nullable
    public Integer pendingVideoRating(String videoId) {
        String account = currentAccountKey();
        if (account == null || videoId == null) {
            return null;
        }
        synchronized (this) {
            JSONArray actions = load();
            for (int i = actions.length() - 1; i >= 0; i--) {
                JSONObject action = actions.optJSONObject(i);
                if (action != null && action.optInt("type") == TYPE_RATING
                        && account.equals(action.optString("account"))
                        && videoId.equals(action.optString("videoId"))) {
                    return action.optInt("rating", RATING_NONE);
                }
            }
        }
        return null;
    }

    public boolean enqueueCommentLike(String key) {
        String account = currentAccountKey();
        if (account == null || key == null) {
            return false;
        }
        return add(commentLikeAction(account, key));
    }

    public void enqueueCommentCreate(String localId, String videoId, @Nullable String parentId, String text) {
        String account = currentAccountKey();
        if (account == null || videoId == null || text == null) {
            return;
        }
        try {
            JSONObject action = new JSONObject();
            action.put("id", UUID.randomUUID().toString());
            action.put("type", TYPE_COMMENT_CREATE);
            action.put("account", account);
            action.put("videoId", videoId);
            action.put("localId", localId);
            if (parentId != null) {
                action.put("parentId", parentId);
            }
            action.put("text", text);
            add(action);
        } catch (JSONException ignored) {
        }
    }

    public void enqueueCommentDelete(String videoId, String commentId) {
        String account = currentAccountKey();
        if (account == null || videoId == null || commentId == null) {
            return;
        }
        synchronized (this) {
            JSONArray actions = load();
            JSONArray next = new JSONArray();
            if (commentId.startsWith("local:")) {
                // Never uploaded: cancel the pending create (and replies to it) instead.
                List<String> removedLocalIds = new ArrayList<>();
                removedLocalIds.add(commentId);
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject action = actions.optJSONObject(i);
                    if (action == null) {
                        continue;
                    }
                    boolean drop = false;
                    if (account.equals(action.optString("account"))) {
                        int type = action.optInt("type");
                        if (type == TYPE_COMMENT_CREATE) {
                            String localId = action.optString("localId", null);
                            String parentId = action.optString("parentId", null);
                            if (localId != null && removedLocalIds.contains(localId)
                                    || parentId != null && removedLocalIds.contains(parentId)) {
                                drop = true;
                                if (localId != null) {
                                    removedLocalIds.add(localId);
                                }
                            }
                        } else if (type == TYPE_COMMENT_DELETE
                                && removedLocalIds.contains(action.optString("commentId"))) {
                            drop = true;
                        }
                    }
                    if (!drop) {
                        next.put(action);
                    }
                }
                save(next);
                return;
            }
            for (int i = 0; i < actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action != null) {
                    next.put(action);
                }
            }
            try {
                JSONObject action = new JSONObject();
                action.put("id", UUID.randomUUID().toString());
                action.put("type", TYPE_COMMENT_DELETE);
                action.put("account", account);
                action.put("videoId", videoId);
                action.put("commentId", commentId);
                next.put(action);
            } catch (JSONException e) {
                return;
            }
            save(next);
        }
    }

    private JSONObject commentLikeAction(String account, String key) {
        JSONObject action = new JSONObject();
        try {
            action.put("id", UUID.randomUUID().toString());
            action.put("type", TYPE_COMMENT_LIKE);
            action.put("account", account);
            action.put("key", key);
        } catch (JSONException ignored) {
        }
        return action;
    }

    private boolean add(JSONObject action) {
        if (action == null) {
            return false;
        }
        synchronized (this) {
            JSONArray actions = load();
            actions.put(action);
            save(actions);
        }
        return true;
    }

    /** Drops a pending like toggle for a local comment that was deleted before syncing. */
    public void cancelCommentLike(String key) {
        if (key == null) {
            return;
        }
        String account = currentAccountKey();
        if (account == null) {
            return;
        }
        synchronized (this) {
            JSONArray actions = load();
            JSONArray next = new JSONArray();
            boolean changed = false;
            for (int i = 0; i < actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action == null) {
                    continue;
                }
                if (action.optInt("type") == TYPE_COMMENT_LIKE
                        && account.equals(action.optString("account"))
                        && key.equals(action.optString("key"))) {
                    changed = true;
                    continue;
                }
                next.put(action);
            }
            if (changed) {
                save(next);
            }
        }
    }

    /** Whether any action (for any signed-in account) is waiting to upload. */
    public boolean hasPending() {
        synchronized (this) {
            return load().length() > 0;
        }
    }

    // ---------------------------------------------------------------------------------
    // Flush
    // ---------------------------------------------------------------------------------

    public void flushAsync() {
        if (!DownloadsBridge.isOnline(mContext) || currentAccountKey() == null) {
            return;
        }
        if (!hasPending()) {
            return;
        }
        if (!mFlushing.compareAndSet(false, true)) {
            return;
        }
        mExecutor.execute(() -> {
            int uploaded = 0;
            int failed = 0;
            try {
                int[] result = flushNow();
                uploaded = result[0];
                failed = result[1];
            } catch (Throwable t) {
                Log.w(TAG, "flush failed", t);
                failed = 1;
            } finally {
                mFlushing.set(false);
            }
            if (uploaded > 0 || failed > 0) {
                for (Listener listener : mListeners) {
                    try {
                        listener.onQueueFlushed(uploaded, failed);
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        });
    }

    /** @return pair {uploaded, failed}. Runs on the worker thread. */
    private int[] flushNow() {
        String account = currentAccountKey();
        if (account == null || !DownloadsBridge.isOnline(mContext)) {
            return new int[] {0, 0};
        }
        List<JSONObject> snapshot = new ArrayList<>();
        synchronized (this) {
            JSONArray actions = load();
            for (int i = 0; i < actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action != null) {
                    snapshot.add(action);
                }
            }
        }
        if (snapshot.isEmpty()) {
            return new int[] {0, 0};
        }
        Map<String, String> localToReal = new HashMap<>();
        int uploaded = 0;
        int failed = 0;
        boolean stopped = false;
        for (JSONObject action : snapshot) {
            if (!account.equals(action.optString("account", ""))) {
                continue;
            }
            if (stopped) {
                break;
            }
            String id = action.optString("id", null);
            try {
                boolean ok = perform(action, localToReal);
                if (ok) {
                    if (id != null) {
                        removeById(id);
                    }
                    uploaded++;
                } else {
                    stopped = true;
                    failed = 1;
                }
            } catch (Throwable t) {
                Log.w(TAG, "action " + action.optInt("type") + " failed", t);
                stopped = true;
                failed = 1;
            }
        }
        return new int[] {uploaded, failed};
    }

    private boolean perform(JSONObject action, Map<String, String> localToReal) throws Exception {
        int type = action.optInt("type", 0);
        switch (type) {
            case TYPE_RATING: {
                String videoId = action.optString("videoId", null);
                if (videoId == null) {
                    return true; // malformed: drop
                }
                int rating = action.optInt("rating", RATING_NONE);
                int from = action.optInt("from", -1);
                YouTubeMediaItemService service = YouTubeMediaItemService.instance();
                MediaItem item = mediaItem(videoId);
                if (rating == RATING_LIKE) {
                    service.setLike(item);
                } else if (rating == RATING_DISLIKE) {
                    service.setDislike(item);
                } else if (from == RATING_LIKE) {
                    service.removeLike(item);
                } else if (from == RATING_DISLIKE) {
                    service.removeDislike(item);
                } else {
                    service.removeLike(item);
                    service.removeDislike(item);
                }
                return true;
            }
            case TYPE_COMMENT_LIKE: {
                String key = action.optString("key", null);
                if (key == null) {
                    return true;
                }
                awaitAction(commentsService().toggleLikeObserve(key));
                return true;
            }
            case TYPE_COMMENT_CREATE: {
                String videoId = action.optString("videoId", null);
                String text = action.optString("text", null);
                String parentId = action.optString("parentId", null);
                if (videoId == null || text == null) {
                    return true;
                }
                if (parentId != null) {
                    if (localToReal.containsKey(parentId)) {
                        parentId = localToReal.get(parentId);
                    } else if (parentId.startsWith("local:")) {
                        return false; // its parent has not uploaded yet
                    }
                }
                CommentItem item = parentId == null
                        ? awaitResult(commentsService().createCommentObserve(videoId, text))
                        : awaitResult(commentsService().createReplyObserve(videoId, parentId, text));
                String localId = action.optString("localId", null);
                if (localId != null && item != null && item.getId() != null) {
                    localToReal.put(localId, item.getId());
                }
                return true;
            }
            case TYPE_COMMENT_DELETE: {
                String videoId = action.optString("videoId", null);
                String commentId = action.optString("commentId", null);
                if (videoId == null || commentId == null) {
                    return true;
                }
                if (localToReal.containsKey(commentId)) {
                    commentId = localToReal.get(commentId);
                }
                if (commentId.startsWith("local:")) {
                    return true; // never uploaded: nothing to delete remotely
                }
                awaitAction(commentsService().deleteCommentObserve(videoId, commentId));
                return true;
            }
            default:
                return true;
        }
    }

    private static MediaItem mediaItem(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return SimpleMediaItem.from(video);
    }

    private static CommentsService commentsService() {
        return YouTubeServiceManager.instance().getCommentsService();
    }

    /** Observables here complete without a value (Void); wait for completion and rethrow failure. */
    private static void awaitAction(io.reactivex.rxjava3.core.Observable<Void> observable) throws Exception {
        final Throwable[] error = new Throwable[1];
        observable.blockingSubscribe(v -> { }, e -> error[0] = e, () -> { });
        rethrowIfError(error[0]);
    }

    @Nullable
    private static <T> T awaitResult(io.reactivex.rxjava3.core.Observable<T> observable) throws Exception {
        final Object[] value = new Object[1];
        final Throwable[] error = new Throwable[1];
        observable.blockingSubscribe(v -> value[0] = v, e -> error[0] = e, () -> { });
        rethrowIfError(error[0]);
        //noinspection unchecked
        return (T) value[0];
    }

    private static void rethrowIfError(@Nullable Throwable error) throws Exception {
        if (error == null) {
            return;
        }
        if (error instanceof Exception) {
            throw (Exception) error;
        }
        throw new RuntimeException(error);
    }

    // ---------------------------------------------------------------------------------
    // Storage
    // ---------------------------------------------------------------------------------

    private JSONArray load() {
        String raw = mPrefs.getString(KEY_ACTIONS, null);
        if (raw == null || raw.isEmpty()) {
            return new JSONArray();
        }
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void save(JSONArray actions) {
        mPrefs.edit().putString(KEY_ACTIONS, actions.toString()).apply();
    }

    private void removeById(String id) {
        synchronized (this) {
            JSONArray actions = load();
            JSONArray next = new JSONArray();
            for (int i = 0; i < actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action != null && !id.equals(action.optString("id"))) {
                    next.put(action);
                }
            }
            save(next);
        }
    }
}
