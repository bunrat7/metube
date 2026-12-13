package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Manages a playlist of videos.
 *
 * <p>NEWTUBE(issue #113): the queue is unlimited and persisted, so "Play next"/"Add to queue"
 * survive an app restart - the old 50/300-item cap silently dropped the oldest entries and the
 * list lived only in memory. Items are stored per profile (see {@link AppPrefs#getProfileData}),
 * which also keeps a guest queue separate from a signed-in one once profiles are enabled.</p>
 */
public class Playlist implements AppPrefs.ProfileChangeListener {
    private static final String TAG = Playlist.class.getSimpleName();
    /** Plain SharedPreferences key (AppPrefs adds the profile prefix). */
    private static final String QUEUE_DATA = "playback_queue";
    private static final String JSON_ITEMS = "items";
    private static final String JSON_INDEX = "index";
    private final List<Video> mPlaylist;
    private final List<Video> mSyncedItems;
    private int mCurrentIndex;
    private static Playlist sInstance;
    @Nullable private Context mContext;
    private boolean mRestoring;

    private Playlist() {
        mPlaylist = new ArrayList<>();
        mSyncedItems = new ArrayList<>();
        mCurrentIndex = -1;
    }

    public static Playlist instance() {
        if (sInstance == null) {
            sInstance = new Playlist();
        }

        return sInstance;
    }

    /**
     * NEWTUBE(issue #113): attaches the queue to app storage and restores the last session's
     * entries. Called once from the application start; every later mutation persists itself.
     * Safe to call more than once.
     */
    public void init(Context context) {
        if (mContext != null || context == null) {
            return;
        }

        mContext = context.getApplicationContext();
        AppPrefs.instance(mContext).addListener(this);
        restoreQueue();
    }

    /**
     * NEWTUBE(issue #113): the user switched profiles - load that profile's own queue instead of
     * leaking the previous one across accounts.
     */
    @Override
    public void onProfileChanged() {
        restoreQueue();
    }

    /**
     * Clears the videos from the playlist.
     */
    public void clear() {
        mPlaylist.clear();
        mCurrentIndex = -1;
        persistQueue();
    }

    public void clearPosition() {
        mCurrentIndex = -1;
        persistQueue();
    }

    /**
     * Used to sync list with remotely added items
     */
    public void addAll(List<Video> videos) {
        mPlaylist.removeAll(videos);
        mPlaylist.addAll(videos);
        persistQueue();
    }

    /**
     * Adds a video to the end of the playlist.
     *
     * @param video to be added to the playlist.
     */
    public void add(Video video) {
        if (Video.isEmpty(video)) {
            return;
        }

        Video current = getCurrent();

        // Skip add currently playing item
        // And replace to correct position sync in fragments
        if (video.equals(current)) {
            replace(current, video);
            persistQueue();
            return;
        }

        boolean isLastElement = !mPlaylist.isEmpty() && video.equals(mPlaylist.get(mPlaylist.size() - 1));

        remove(video);

        mPlaylist.add(video);

        // Replacing last element? Increase index then.
        if (isLastElement) {
            mCurrentIndex++;
        }

        // Video opened from the browser or suggestions.
        // In this case remove all next items.
        stripPrevItem();
        persistQueue();
    }

    public void next(Video video) {
        if (Video.isEmpty(video)) {
            return;
        }

        remove(video);

        int nextIdx = mPlaylist.size() > mCurrentIndex ? mCurrentIndex + 1 : mPlaylist.size() - 1;

        // IndexOutOfBoundsException fix
        if (nextIdx < 0) {
            return;
        }

        mPlaylist.add(nextIdx, video);

        // Video opened from the browser or suggestions.
        // In this case remove all next items.
        stripPrevItem();
        persistQueue();
    }

    public void remove(Video video) {
        if (Video.isEmpty(video)) {
            return;
        }

        // Skip remove currently playing item
        //if (video.equals(getCurrent())) {
        //    return;
        //}

        int index = mPlaylist.indexOf(video);

        // If contains
        if (index >= 0) {
            mPlaylist.remove(video);

            // Shift video stack index if needed
            // Don't remove current index. Except this is the last element.
            // Give a chance to replace current element.
            if (index < mCurrentIndex) {
                mCurrentIndex--;
            }

            // Index out of bounds as the result of previous operation.
            // Select last element in this case.
            if (mCurrentIndex >= mPlaylist.size()) {
                mCurrentIndex = mPlaylist.size() - 1;
            }

            persistQueue();
        }
    }

    public boolean contains(Video video) {
        if (Video.isEmpty(video)) {
            return false;
        }

        return mPlaylist.contains(video);
    }

    public boolean containsAfterCurrent(Video video) {
        if (Video.isEmpty(video)) {
            return false;
        }

        List<Video> afterCurrent = getAllAfterCurrent();

        return afterCurrent != null && afterCurrent.contains(video);
    }

    ///**
    // * Trim playlist if one exceeds needed size or current element not last in the list
    // */
    //private void trimPlaylist() {
    //    int fromIndex = 0;
    //    int toIndex = mCurrentIndex + 1;
    //
    //    boolean isLastElement = mCurrentIndex == (mPlaylist.size() - 1);
    //    boolean playlistTooBig = mPlaylist.size() > PLAYLIST_MAX_SIZE;
    //
    //    if (playlistTooBig) {
    //        fromIndex = mPlaylist.size() - PLAYLIST_MAX_SIZE;
    //    }
    //
    //    if (!isLastElement || playlistTooBig) {
    //        mPlaylist = mPlaylist.subList(fromIndex, toIndex);
    //        mCurrentIndex = mPlaylist.size() - 1;
    //    }
    //}

    /**
     * Moves to the next video in the playlist. If already at the end of the playlist, null will
     * be returned and the position will not change.
     *
     * @return The next video in the playlist.
     */
    public Video getNext() {
        if (mCurrentIndex >= 0 && (mCurrentIndex + 1) < mPlaylist.size()) {
            return mPlaylist.get(mCurrentIndex + 1);
        }

        return null;
    }

    /**
     * Moves to the previous video in the playlist. If the playlist is already at the beginning,
     * null will be returned and the position will not change.
     *
     * @return The previous video in the playlist.
     */
    public Video getPrevious() {
        if ((mCurrentIndex - 1) >= 0) {
            return mPlaylist.get(mCurrentIndex - 1);
        }

        return null;
    }

    public void setCurrent(Video video) {
        if (Video.isEmpty(video)) {
            return;
        }

        int currentPosition = mPlaylist.indexOf(video);

        if (currentPosition >= 0) {
            mCurrentIndex = currentPosition;
        } else {
            add(video);
            mCurrentIndex = mPlaylist.size() - 1;
        }

        persistQueue();
    }

    public Video getCurrent() {
        if (mCurrentIndex < mPlaylist.size() && mCurrentIndex >= 0) {
            return mPlaylist.get(mCurrentIndex);
        }

        return null;
    }

    public List<Video> getAll() {
        return Collections.unmodifiableList(mPlaylist);
    }

    public List<Video> getAllReversed() {
        List<Video> reversed = new ArrayList<>(mPlaylist.size());
        for (int i = mPlaylist.size() - 1; i >= 0; i--) {
            reversed.add(mPlaylist.get(i));
        }

        return reversed;
    }

    public List<Video> getChangedItems() {
        return Collections.unmodifiableList(mSyncedItems);
    }

    public boolean hasNext() {
        return getNext() != null;
    }

    public List<Video> getAllAfterCurrent() {
        if (mCurrentIndex == -1) {
            return mPlaylist;
        }

        int fromIndex = mCurrentIndex + 1;
        if (fromIndex > 0 && fromIndex < mPlaylist.size()) {
            return mPlaylist.subList(fromIndex, mPlaylist.size());
        }

        return null;
    }

    public void removeAllAfterCurrent() {
        if (mCurrentIndex == -1) {
            return;
        }

        int fromIndex = mCurrentIndex + 1;
        int size = mPlaylist.size();
        if (fromIndex > 0 && fromIndex < size) {
            //mPlaylist = mPlaylist.subList(0, fromIndex);
            mPlaylist.subList(fromIndex, size).clear();
            persistQueue();
        }
    }

    /**
     * Do some cleanup to prevent possible OOM exception
     */
    private void stripPrevItem() {
        if (mCurrentIndex == -1) {
            return;
        }

        int prevPosition = mCurrentIndex - 1;

        if (prevPosition < mPlaylist.size() && prevPosition >= 0) {
            Video prevItem = mPlaylist.get(prevPosition);
            if (prevItem != null) {
                //prevItem.mediaItem = null; // Don't remove: stores feedback tokens
                prevItem.nextMediaItem = null;
                prevItem.shuffleMediaItem = null;
            }
        }
    }

    private void replace(Video origin, Video newItem) {
        int index = mPlaylist.indexOf(origin);

        if (index != -1) {
            mPlaylist.set(index, newItem);
        }
    }

    public void onNewSession() {
        mSyncedItems.clear();
    }

    /**
     * Since all items are clones (saves memory) we need to sync sometimes.
     */
    public void sync(Video origin) {
        if (origin == null) {
            return;
        }

        // Sync to maintain order. Item may be cloned.
        for (Video video : mPlaylist) {
            if (video.equals(origin)) {
                video.sync(origin);
                break;
            }
        }

        // Replace if exists. Item may be cloned.
        mSyncedItems.remove(origin);
        mSyncedItems.add(origin);
    }

    /**
     * NEWTUBE(issue #113): load the persisted queue for the current profile. A corrupt or
     * older payload is ignored rather than throwing at startup.
     */
    private void restoreQueue() {
        if (mContext == null) {
            return;
        }

        String data = AppPrefs.instance(mContext).getProfileData(QUEUE_DATA);
        List<Video> restored = new ArrayList<>();
        int restoredIndex = -1;

        if (data != null) {
            try {
                JSONObject root = new JSONObject(data);
                JSONArray items = root.optJSONArray(JSON_ITEMS);
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        Video video = Video.fromString(items.optString(i, null));
                        if (video != null) {
                            restored.add(video);
                        }
                    }
                }
                restoredIndex = root.optInt(JSON_INDEX, -1);
            } catch (JSONException e) {
                Log.e(TAG, "Can't restore the playback queue: " + e.getMessage());
            }
        }

        // Never persist while swapping the backing list (the profile key already points at the
        // profile whose data we're reading).
        mRestoring = true;
        try {
            mPlaylist.clear();
            mPlaylist.addAll(restored);
            mCurrentIndex = restoredIndex >= 0 && restoredIndex < mPlaylist.size()
                    ? restoredIndex : (mPlaylist.isEmpty() ? -1 : mPlaylist.size() - 1);
        } finally {
            mRestoring = false;
        }
        mSyncedItems.clear();
    }

    /**
     * NEWTUBE(issue #113): write the queue for the current profile. Called after every mutation;
     * the payload is a compact JSON array of the same {@link Video} specs the watch-state history
     * uses, plus the current index so reopening the app resumes in place.
     */
    private void persistQueue() {
        if (mContext == null || mRestoring) {
            return;
        }

        try {
            JSONArray items = new JSONArray();
            for (Video video : mPlaylist) {
                if (video != null) {
                    items.put(video.toString());
                }
            }
            JSONObject root = new JSONObject();
            root.put(JSON_ITEMS, items);
            root.put(JSON_INDEX, mCurrentIndex);
            AppPrefs.instance(mContext).setProfileData(QUEUE_DATA, root.toString());
        } catch (JSONException e) {
            Log.e(TAG, "Can't persist the playback queue: " + e.getMessage());
        }
    }
}