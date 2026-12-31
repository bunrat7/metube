package com.newtube.mobile.downloads;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.prefs.MeTubePrefs;
import com.newtube.mobile.player.Media3SourceFactory;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches the offline details of one download (issue #199) and writes its sidecar.
 *
 * <p>Runs on a worker: the download service calls it right after a download finishes, and the
 * watch page calls it again when the video is opened online (auto refresh) or from the download
 * menu (manual refresh). The sidecar path lands on the item and the registry notifies its
 * listeners.</p>
 */
final class DownloadExtrasFetcher {
    private static final String TAG = DownloadExtrasFetcher.class.getSimpleName();

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "metube-download-extras");
        thread.setDaemon(true);
        return thread;
    });

    interface Callback {
        void onExtras(@Nullable DownloadExtras extras);
    }

    private DownloadExtrasFetcher() {
    }

    static boolean needed(Context context) {
        MeTubePrefs prefs = MeTubePrefs.instance(context);
        return prefs.isDownloadLikesEnabled() || prefs.isDownloadChannelIconEnabled()
                || prefs.isDownloadCommentsEnabled()
                || PlayerTweaksData.instance(context).isReturnYouTubeDislikeEnabled();
    }

    /** Background fetch; the callback runs on the caller's thread (post it yourself if needed). */
    static void fetchAsync(Context context, DownloadItem item, Callback callback) {
        sExecutor.execute(() -> callback.onExtras(fetch(context, item)));
    }

    @Nullable
    static DownloadExtras fetch(Context context, DownloadItem item) {
        if (!needed(context)) {
            return null;
        }
        MeTubePrefs prefs = MeTubePrefs.instance(context);
        try {
            MediaItemMetadata metadata = YouTubeMediaItemService.instance()
                    .getMetadataObserve(item.videoId).blockingFirst();
            if (metadata == null) {
                return null;
            }

            DownloadExtras extras = new DownloadExtras();
            extras.author = metadata.getAuthor();
            extras.viewCount = metadata.getViewCount();
            extras.publishedRelativeDate = metadata.getRelativePublishedDate();
            extras.description = metadata.getDescription();
            extras.subscriberCount = metadata.getSubscriberCount();

            // The dislike count comes from Return YouTube Dislike (or the metadata estimate) and
            // must be available offline whenever that setting is on, even if the broader "Save
            // likes and dislikes" toggle is off.
            if (prefs.isDownloadLikesEnabled()
                    || PlayerTweaksData.instance(context).isReturnYouTubeDislikeEnabled()) {
                extras.likeCount = metadata.getLikeCount();
                extras.dislikeCount = metadata.getDislikeCount();
            }

            if (prefs.isDownloadChannelIconEnabled() && !TextUtils.isEmpty(metadata.getAuthorImageUrl())) {
                File icon = new File(DownloadRegistry.dir(context), item.id + ".channel.jpg");
                StreamFetcher fetcher = new StreamFetcher(Media3SourceFactory.MEDIA_USER_AGENT);
                if (fetcher.fetchSmall(metadata.getAuthorImageUrl(), icon) != null) {
                    extras.channelIconPath = icon.getAbsolutePath();
                }
            }

            if (prefs.isDownloadCommentsEnabled() && !TextUtils.isEmpty(metadata.getCommentsKey())) {
                CommentGroup group = YouTubeServiceManager.instance().getCommentsService()
                        .getCommentsObserve(metadata.getCommentsKey()).blockingFirst();
                extras.commentsCount = metadata.getCommentsCount();
                int limit = Math.max(1, prefs.getDownloadCommentsCount());
                addComments(extras, group, limit);
            }

            if (extras.isEmpty()) {
                return null;
            }

            File sidecar = new File(DownloadRegistry.dir(context), item.id + ".extras.json");
            String path = extras.write(sidecar);
            if (path != null) {
                item.extrasPath = path;
            }
            return extras;
        } catch (RuntimeException e) {
            Log.w(TAG, "extras unavailable for " + item.videoId + ": " + e);
            return null;
        }
    }

    private static void addComments(DownloadExtras extras, @Nullable CommentGroup group, int limit) {
        if (group == null || group.getComments() == null) {
            return;
        }
        List<CommentItem> comments = group.getComments();
        int added = 0;
        for (CommentItem comment : comments) {
            if (added >= limit) {
                break;
            }
            if (comment == null || (TextUtils.isEmpty(comment.getMessage())
                    && TextUtils.isEmpty(comment.getAuthorName()))) {
                continue;
            }
            extras.comments.add(DownloadExtras.Comment.from(comment));
            added++;
        }
    }
}
