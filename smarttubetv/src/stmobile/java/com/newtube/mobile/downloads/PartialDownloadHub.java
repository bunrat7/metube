package com.newtube.mobile.downloads;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * NEWTUBE(partial): knows which download part files are still growing and can be played while the
 * download is still running.
 *
 * <p>A live job registers its video/audio parts before it starts fetching; a player opening
 * {@code newtube-part://<id>} looks the entry up here. Parts that outlived the process (a failed
 * or paused item) are rebuilt from the part files on disk, frozen at their current length.
 */
public final class PartialDownloadHub {
    public static final String SCHEME = "newtube-part";

    public static final class Entry {
        public final String id;
        @Nullable public final File videoFile;
        @Nullable public final File audioFile;
        volatile boolean videoExpected;
        volatile boolean audioExpected;
        volatile boolean videoDone;
        volatile boolean audioDone;
        volatile boolean terminal;

        Entry(String id, @Nullable File videoFile, @Nullable File audioFile) {
            this.id = id;
            this.videoFile = videoFile;
            this.audioFile = audioFile;
            this.videoExpected = videoFile != null;
            this.audioExpected = audioFile != null;
        }

        @Nullable
        public File fileFor(boolean video) {
            return video ? videoFile : audioFile;
        }

        public boolean isExpected(boolean video) {
            return video ? videoExpected : audioExpected;
        }

        public boolean isPartDone(boolean video) {
            return video ? videoDone : audioDone;
        }

        public boolean isTerminal() {
            return terminal;
        }

        public boolean hasVideoSource() {
            return videoFile != null && (videoFile.length() > 0 || (videoExpected && !terminal));
        }

        public boolean hasAudioSource() {
            return audioFile != null && (audioFile.length() > 0 || (audioExpected && !terminal));
        }

        synchronized void markPartDone(boolean video) {
            if (video) {
                videoDone = true;
            } else {
                audioDone = true;
            }
            notifyAll();
        }

        synchronized void markTerminal() {
            terminal = true;
            notifyAll();
        }
    }

    private static final Map<String, Entry> sEntries = new HashMap<>();

    private PartialDownloadHub() {
    }

    public static File videoPart(Context context, String id) {
        return new File(DownloadRegistry.partsDir(context), id + ".video");
    }

    public static File audioPart(Context context, String id) {
        return new File(DownloadRegistry.partsDir(context), id + ".audio");
    }

    static synchronized Entry register(String id, @Nullable File videoPart, @Nullable File audioPart) {
        Entry entry = new Entry(id, videoPart != null ? videoPart : null, audioPart != null ? audioPart : null);
        sEntries.put(id, entry);
        return entry;
    }

    static synchronized void markPartDone(String id, boolean video) {
        Entry entry = sEntries.get(id);
        if (entry != null) {
            entry.markPartDone(video);
        }
    }

    static synchronized void markTerminal(String id) {
        Entry entry = sEntries.get(id);
        if (entry != null) {
            entry.markTerminal();
        }
    }

    public static synchronized void forget(String id) {
        if (id != null) {
            Entry removed = sEntries.remove(id);
            if (removed != null) {
                removed.markTerminal();
            }
        }
    }

    @Nullable
    static synchronized Entry liveEntry(String id) {
        return id != null ? sEntries.get(id) : null;
    }

    /**
     * The live entry for an active download, or a frozen entry built from the part files left on
     * disk. Null when there is nothing to play.
     */
    @Nullable
    public static Entry entryFor(Context context, String id) {
        Entry live = liveEntry(id);
        if (live != null) {
            return live;
        }
        File video = videoPart(context, id);
        File audio = audioPart(context, id);
        boolean hasVideo = video.isFile() && video.length() > 0;
        boolean hasAudio = audio.isFile() && audio.length() > 0;
        if (!hasVideo && !hasAudio) {
            return null;
        }
        Entry entry = new Entry(id, hasVideo ? video : null, hasAudio ? audio : null);
        entry.videoDone = true;
        entry.audioDone = true;
        entry.terminal = true;
        return entry;
    }

    /** Whether an item's downloaded part(s) hold enough bytes to start playback. */
    public static boolean isPlayable(Context context, @Nullable DownloadItem item) {
        if (context == null || item == null || item.isDone()) {
            return false;
        }
        if (!item.isActive() && !item.isFailed()) {
            return false;
        }
        File parts = DownloadRegistry.partsDir(context);
        if (item.isAudioOnly()) {
            return new File(parts, item.id + ".audio").length() > 0;
        }
        File video = new File(parts, item.id + ".video");
        if (video.length() <= 0) {
            return false;
        }
        if (item.audioItag != null) {
            return new File(parts, item.id + ".audio").length() > 0;
        }
        return true;
    }

    @Nullable
    public static String partialUriIfPlayable(Context context, @Nullable DownloadItem item) {
        return isPlayable(context, item) ? partialUri(item.id) : null;
    }

    public static String partialUri(String id) {
        return SCHEME + "://" + id;
    }

    public static boolean isPartialUri(@Nullable String url) {
        return url != null && url.startsWith(SCHEME + "://");
    }

    @Nullable
    public static String idFromUri(@Nullable String url) {
        if (!isPartialUri(url)) {
            return null;
        }
        String rest = url.substring((SCHEME + "://").length());
        int slash = rest.indexOf('/');
        if (slash >= 0) {
            rest = rest.substring(0, slash);
        }
        int query = rest.indexOf('?');
        if (query >= 0) {
            rest = rest.substring(0, query);
        }
        return rest.isEmpty() ? null : rest;
    }

    public static void deleteParts(Context context, String id) {
        if (context == null || id == null) {
            return;
        }
        File parts = DownloadRegistry.partsDir(context);
        File video = new File(parts, id + ".video");
        File audio = new File(parts, id + ".audio");
        //noinspection ResultOfMethodCallIgnored
        video.delete();
        //noinspection ResultOfMethodCallIgnored
        audio.delete();
        //noinspection ResultOfMethodCallIgnored
        DownloadOptions.audioIdFile(audio).delete();
    }
}
