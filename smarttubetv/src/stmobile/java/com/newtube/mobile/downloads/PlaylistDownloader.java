package com.newtube.mobile.downloads;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.GuestLibrary;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.ui.common.MobileSnackbar;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Whole-playlist download: pick one quality profile, resolve every item in playlist order in the
 * background, and enqueue the missing ones as deferred {@link DownloadItem}s. The download
 * service drains them in the order they were added, so the playlist downloads top to bottom.
 */
public final class PlaylistDownloader {
    private static final int MAX_PAGES = 300;
    private static final int MAX_ITEMS = 5000;

    private PlaylistDownloader() {
    }

    public static void show(Context context, @Nullable Video opener, @Nullable List<Video> loadedVideos) {
        if (context == null) {
            return;
        }
        final List<Video> fallback = loadedVideos != null ? new ArrayList<>(loadedVideos) : new ArrayList<>();
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);

        addProfile(context, dialog, opener, fallback, context.getString(R.string.mobile_playlist_download_best),
                DownloadOption.KIND_VIDEO, 0);
        addProfile(context, dialog, opener, fallback, "1080p", DownloadOption.KIND_VIDEO, 1080);
        addProfile(context, dialog, opener, fallback, "720p", DownloadOption.KIND_VIDEO, 720);
        addProfile(context, dialog, opener, fallback, "480p", DownloadOption.KIND_VIDEO, 480);
        addProfile(context, dialog, opener, fallback, "360p", DownloadOption.KIND_VIDEO, 360);
        addProfile(context, dialog, opener, fallback, context.getString(R.string.mobile_download_audio_only),
                DownloadOption.KIND_AUDIO, 0);

        dialog.showDialog(context.getString(R.string.mobile_playlist_download_title));
    }

    private static void addProfile(Context context, AppDialogPresenter dialog, @Nullable Video opener,
                                   List<Video> fallback, String label, int kind, int preferredHeight) {
        dialog.appendSingleButton(UiOptionItem.from(label, optionItem -> {
            dialog.closeDialog();
            start(context.getApplicationContext(), opener, fallback, kind, preferredHeight);
        }));
    }

    private static void start(Context appContext, @Nullable Video opener, List<Video> fallback,
                              int kind, int preferredHeight) {
        MobileSnackbar.show(appContext, R.string.mobile_playlist_download_preparing);
        new Thread(() -> {
            List<Video> resolved = null;
            try {
                resolved = resolveVideos(opener, fallback);
            } catch (Throwable ignored) {
                // Fall back to the cards already on screen (or report nothing below).
            }
            List<DownloadItem> items = buildItems(appContext, resolved, kind, preferredHeight);
            final boolean failed = resolved == null;
            final List<DownloadItem> batch = items;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (batch.isEmpty()) {
                    MobileSnackbar.show(appContext, failed
                            ? R.string.mobile_playlist_download_failed
                            : R.string.mobile_playlist_download_none);
                    return;
                }
                MobileDownloadService.enqueueAll(appContext, batch);
                MobileSnackbar.show(appContext,
                        appContext.getString(R.string.mobile_playlist_download_started, batch.size()));
            });
        }, "newtube-playlist-download").start();
    }

    @Nullable
    private static List<Video> resolveVideos(@Nullable Video opener, List<Video> fallback) {
        List<Video> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (opener != null) {
            try {
                resolveRemote(opener, out, seen);
            } catch (Throwable ignored) {
                // Fall through to the already-loaded cards.
            }
        }
        if (out.isEmpty() && !fallback.isEmpty()) {
            addAll(out, seen, fallback);
        }
        return out;
    }

    private static void resolveRemote(Video opener, List<Video> out, Set<String> seen) {
        String playlistId = opener.getPlaylistId();

        if (MediaServiceManager.isGuestPlaylist(playlistId)
                && MediaServiceManager.instance().isGuestMode()) {
            addAll(out, seen, GuestLibrary.instance().getPlaylistVideos(playlistId));
            return;
        }

        // Video opened inside a playlist: its metadata carries the playlist row, which is
        // already in playlist order and continues like any other group.
        if (opener.videoId != null && playlistId != null) {
            try {
                MediaItemMetadata metadata = YouTubeServiceManager.instance().getMediaItemService()
                        .getMetadata(opener.videoId, playlistId, 0, opener.playlistParams);
                MediaGroup row = findPlaylistRow(metadata, playlistId);
                if (row != null) {
                    collectGroup(row, out, seen);
                    continueGroup(row, out, seen);
                    if (!out.isEmpty()) {
                        return;
                    }
                }
            } catch (Throwable ignored) {
                // Fall back to browsing the playlist id directly.
            }
        }

        ContentService content = YouTubeServiceManager.instance().getContentService();
        if (playlistId != null) {
            try {
                Video browse = Video.from(opener);
                browse.playlistId = playlistId;
                browse.videoId = null;
                browse.reloadPageKey = null;
                browse.channelId = null;
                MediaGroup group = content.getGroup(SimpleMediaItem.from(browse));
                if (group != null) {
                    collectGroup(group, out, seen);
                    continueGroup(group, out, seen);
                    if (!out.isEmpty()) {
                        return;
                    }
                }
            } catch (Throwable ignored) {
                // Try the reload-page path below.
            }
        }

        if (opener.reloadPageKey != null) {
            try {
                MediaGroup group = content.getGroup(opener.reloadPageKey);
                if (group != null) {
                    collectGroup(group, out, seen);
                    continueGroup(group, out, seen);
                }
            } catch (Throwable ignored) {
                // Nothing more to try.
            }
        }
    }

    @Nullable
    private static MediaGroup findPlaylistRow(@Nullable MediaItemMetadata metadata, String playlistId) {
        if (metadata == null || metadata.getSuggestions() == null) {
            return null;
        }
        for (MediaGroup group : metadata.getSuggestions()) {
            if (group == null || group.getMediaItems() == null || group.getMediaItems().isEmpty()) {
                continue;
            }
            for (MediaItem item : group.getMediaItems()) {
                if (item != null && item.getVideoId() != null && playlistId.equals(item.getPlaylistId())) {
                    return group;
                }
            }
        }
        return null;
    }

    private static void continueGroup(MediaGroup first, List<Video> out, Set<String> seen) {
        ContentService content = YouTubeServiceManager.instance().getContentService();
        MediaGroup current = first;
        int pages = 1;
        while (current != null && current.getNextPageKey() != null && pages < MAX_PAGES
                && out.size() < MAX_ITEMS) {
            MediaGroup next;
            try {
                next = content.continueGroup(current);
            } catch (Throwable ignored) {
                break;
            }
            if (next == null) {
                break;
            }
            collectGroup(next, out, seen);
            current = next;
            pages++;
        }
    }

    private static void collectGroup(@Nullable MediaGroup group, List<Video> out, Set<String> seen) {
        if (group == null || group.getMediaItems() == null) {
            return;
        }
        for (MediaItem item : group.getMediaItems()) {
            if (out.size() >= MAX_ITEMS) {
                return;
            }
            Video video = Video.from(item);
            if (video == null || video.videoId == null) {
                continue;
            }
            if (seen.add(video.videoId)) {
                out.add(video);
            }
        }
    }

    private static void addAll(List<Video> out, Set<String> seen, @Nullable List<Video> videos) {
        if (videos == null) {
            return;
        }
        for (Video video : videos) {
            if (video == null || video.videoId == null) {
                continue;
            }
            if (out.size() >= MAX_ITEMS) {
                return;
            }
            if (seen.add(video.videoId)) {
                out.add(video);
            }
        }
    }

    private static List<DownloadItem> buildItems(Context context, @Nullable List<Video> videos,
                                                 int kind, int preferredHeight) {
        List<DownloadItem> items = new ArrayList<>();
        if (videos == null || videos.isEmpty()) {
            return items;
        }
        DownloadRegistry registry = DownloadRegistry.instance(context);
        // Index the registry once instead of scanning it per playlist item (large playlists).
        Set<String> done = new HashSet<>();
        Set<String> active = new HashSet<>();
        for (DownloadItem existing : registry.items()) {
            if (existing.isDone() && existing.kind == kind) {
                done.add(existing.videoId);
            } else if (existing.isActive()) {
                active.add(existing.videoId);
            }
        }
        Set<String> seen = new HashSet<>();
        for (Video video : videos) {
            if (video == null || video.videoId == null || !seen.add(video.videoId)) {
                continue;
            }
            if (video.isLive || video.isUpcoming) {
                continue;
            }
            if (done.contains(video.videoId) || active.contains(video.videoId)) {
                continue;
            }
            String title = video.getTitle() != null ? video.getTitle() : video.videoId;
            String author = video.getAuthor();
            String cardImage = video.getCardImageUrl();
            String thumb = cardImage != null && cardImage.startsWith("http") ? cardImage
                    : "https://i.ytimg.com/vi/" + video.videoId + "/hqdefault.jpg";
            items.add(DownloadItem.createDeferred(video.videoId, title, author, thumb, kind, preferredHeight));
        }
        return items;
    }
}
