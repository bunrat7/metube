package com.newtube.mobile.ui.common;

import android.content.Context;
import android.util.Pair;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.newtube.mobile.prefs.MeTubePrefs;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * NEWTUBE(fork): MeTube's feed-wide content filtering - blocked channels, blocked keywords and
 * the watched-video modes (Off / Dim / Hide) for Home and Subscriptions. Local-only and shared by
 * the Browse feed and the Search screen.
 */
public final class ContentFilter {
    /** A video counts as watched from this percent onward (matches YouTube's red bar). */
    public static final float WATCHED_PERCENT = 90f;
    /** Opacity of a watched card in Dim mode. */
    public static final float WATCHED_DIM_ALPHA = 0.55f;

    private ContentFilter() {
    }

    public static boolean isWatched(Video video) {
        return video != null && video.videoId != null && video.percentWatched >= WATCHED_PERCENT;
    }

    /**
     * A channel row (round avatar in search / channel lists) stands for the channel itself, so
     * its title/name is what the block list is matched against. Everything else carries its
     * uploader in the author field.
     */
    public static boolean isChannelBlocked(Context context, Video video) {
        if (video == null) {
            return false;
        }
        BlockedChannelData blocked = BlockedChannelData.instance(context);
        if (blocked.isEmpty()) {
            return false;
        }
        if (video.isChannel() && !video.isPlaylistAsChannel()) {
            if (blocked.containsChannel(video.channelId, video.getTitle())) {
                return true;
            }
            if (blocked.containsChannel(video.channelId, video.author)) {
                return true;
            }
            return blocked.containsChannel(video.channelId, video.getAuthor());
        }
        if (blocked.containsChannel(video.channelId, video.getAuthor())) {
            return true;
        }
        return video.author != null && blocked.containsChannel(video.channelId, video.author);
    }

    public static boolean isKeywordBlocked(Context context, Video video) {
        if (video == null) {
            return false;
        }
        // Channel rows are channels, not videos: they are only matched against blocked channels.
        if (video.isChannel() && !video.isPlaylistAsChannel()) {
            return false;
        }
        List<String> keywords = MeTubePrefs.instance(context).getBlockedKeywordsFolded();
        if (keywords == null || keywords.isEmpty()) {
            return false;
        }
        String title = video.getTitle();
        String foldedTitle = MeTubePrefs.foldText(title);
        String foldedRaw = video.title != null && !video.title.equals(title)
                ? MeTubePrefs.foldText(video.title) : null;
        for (String keyword : keywords) {
            if (keyword == null || keyword.isEmpty()) {
                continue;
            }
            if (!foldedTitle.isEmpty() && foldedTitle.contains(keyword)) {
                return true;
            }
            if (foldedRaw != null && !foldedRaw.isEmpty() && foldedRaw.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBlocked(Context context, Video video) {
        return isChannelBlocked(context, video) || isKeywordBlocked(context, video);
    }

    /** {@code videos} without blocked channels/keywords, in order (the same list when none match). */
    public static List<Video> withoutBlocked(Context context, List<Video> videos) {
        if (videos == null) {
            return null;
        }
        boolean anyBlocked = false;
        for (Video video : videos) {
            if (isBlocked(context, video)) {
                anyBlocked = true;
                break;
            }
        }
        if (!anyBlocked) {
            return videos;
        }
        List<Video> result = new ArrayList<>(videos.size());
        for (Video video : videos) {
            if (!isBlocked(context, video)) {
                result.add(video);
            }
        }
        return result;
    }

    /** Watched-video mode for a section: only Home and Subscriptions have one (Off elsewhere). */
    public static int getWatchedMode(Context context, int sectionId) {
        if (sectionId == MediaGroup.TYPE_HOME) {
            return MeTubePrefs.instance(context).getWatchedHomeMode();
        }
        if (sectionId == MediaGroup.TYPE_SUBSCRIPTIONS) {
            return MeTubePrefs.instance(context).getWatchedSubscriptionsMode();
        }
        return MeTubePrefs.WATCHED_OFF;
    }

    public static boolean isWatchedHidden(Context context, int sectionId, Video video) {
        return getWatchedMode(context, sectionId) == MeTubePrefs.WATCHED_HIDE && isWatched(video);
    }

    public static boolean isWatchedDimEnabled(Context context, int sectionId) {
        return getWatchedMode(context, sectionId) == MeTubePrefs.WATCHED_DIM;
    }

    public static boolean isWatchedDimmed(Context context, int sectionId, Video video) {
        return isWatchedDimEnabled(context, sectionId) && isWatched(video);
    }

    /**
     * Snapshot of everything that decides which feed items are hidden. Lists are refreshed when
     * the snapshot differs from the previous one and, when the change can only have shown more
     * items (unblocked channel/keyword, watched mode leaving Hide), the feed refetches.
     */
    public static final class FilterState {
        private final Set<String> mChannelKeys;
        private final Set<String> mKeywordKeys;
        private final int mHomeMode;
        private final int mSubsMode;

        private FilterState(Set<String> channelKeys, Set<String> keywordKeys, int homeMode, int subsMode) {
            mChannelKeys = channelKeys;
            mKeywordKeys = keywordKeys;
            mHomeMode = homeMode;
            mSubsMode = subsMode;
        }

        public static FilterState capture(Context context) {
            BlockedChannelData blocked = BlockedChannelData.instance(context);
            Set<String> channelKeys = new HashSet<>();
            for (Pair<String, String> channel : blocked.getChannelIdsWithNames()) {
                if (channel == null) {
                    continue;
                }
                if (channel.first != null && !channel.first.trim().isEmpty()) {
                    channelKeys.add("id:" + channel.first.trim());
                }
                if (channel.second != null && !channel.second.trim().isEmpty()) {
                    channelKeys.add("name:" + MeTubePrefs.foldText(channel.second.trim()));
                }
            }
            MeTubePrefs prefs = MeTubePrefs.instance(context);
            Set<String> keywordKeys = new HashSet<>(prefs.getBlockedKeywordsFolded());
            return new FilterState(channelKeys, keywordKeys,
                    prefs.getWatchedHomeMode(), prefs.getWatchedSubscriptionsMode());
        }

        public boolean sameAs(FilterState other) {
            return other != null
                    && mHomeMode == other.mHomeMode
                    && mSubsMode == other.mSubsMode
                    && mChannelKeys.equals(other.mChannelKeys)
                    && mKeywordKeys.equals(other.mKeywordKeys);
        }

        private boolean blocksRelaxed(FilterState previous) {
            if (previous == null) {
                return false;
            }
            return !mChannelKeys.containsAll(previous.mChannelKeys)
                    || !mKeywordKeys.containsAll(previous.mKeywordKeys);
        }

        private static boolean watchedRelaxed(int newMode, int oldMode) {
            return oldMode == MeTubePrefs.WATCHED_HIDE && newMode != MeTubePrefs.WATCHED_HIDE;
        }

        /** Whether this change can show more items in the given section than {@code previous} did. */
        public boolean showsMoreIn(int sectionId, FilterState previous) {
            if (previous == null) {
                return false;
            }
            if (blocksRelaxed(previous)) {
                return true;
            }
            if (sectionId == MediaGroup.TYPE_HOME) {
                return watchedRelaxed(mHomeMode, previous.mHomeMode);
            }
            if (sectionId == MediaGroup.TYPE_SUBSCRIPTIONS) {
                return watchedRelaxed(mSubsMode, previous.mSubsMode);
            }
            return false;
        }

        /** Whether this change can show more items anywhere in the feeds. */
        public boolean showsMoreAnywhere(FilterState previous) {
            if (previous == null) {
                return false;
            }
            return blocksRelaxed(previous)
                    || watchedRelaxed(mHomeMode, previous.mHomeMode)
                    || watchedRelaxed(mSubsMode, previous.mSubsMode);
        }
    }
}
