package com.newtube.mobile.downloads;

import android.content.Context;

import java.io.File;

/**
 * The small files a download owns beside the media: its thumbnail, the extracted offline details
 * (issue #199) and the WebVTT subtitle tracks (issue #55). One place deletes them all, so a
 * deleted/replaced download never leaves orphans behind.
 */
final class DownloadSidecars {
    private DownloadSidecars() {
    }

    static void delete(Context context, DownloadItem item) {
        if (item.thumbPath != null) {
            //noinspection ResultOfMethodCallIgnored
            new File(item.thumbPath).delete();
        }
        for (DownloadSubtitle subtitle : item.subtitles) {
            if (subtitle.path != null) {
                //noinspection ResultOfMethodCallIgnored
                new File(subtitle.path).delete();
            }
        }
        File dir = DownloadRegistry.dir(context);
        //noinspection ResultOfMethodCallIgnored
        new File(dir, item.id + ".extras.json").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir, item.id + ".channel.jpg").delete();
    }
}
