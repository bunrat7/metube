package com.newtube.mobile.downloads;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.MobileSnackbar;

import java.io.File;

/**
 * The context menu of a download: what the long-press on a Downloads card and the watch page's
 * "Downloaded" pill open. Same app dialog as every other card menu, so it looks native.
 */
public final class DownloadMenu {
    private DownloadMenu() {
    }

    public static void show(Context context, @Nullable DownloadItem item) {
        if (context == null || item == null) {
            return;
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        DownloadStorage storage = new DownloadStorage(context);

        if (item.isDone()) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_download_play),
                    optionItem -> {
                        dialog.closeDialog();
                        play(context, item);
                    }));
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_watch_share),
                    optionItem -> {
                        dialog.closeDialog();
                        share(context, item);
                    }));
            // NEWTUBE(download-extras): ask YouTube for the counts/icon/comments again while online
            // (issue #199). The watch page does this automatically when the video opens.
            if (DownloadExtrasFetcher.needed(context)) {
                dialog.appendSingleButton(UiOptionItem.from(
                        context.getString(R.string.mobile_download_refresh_details),
                        optionItem -> {
                            dialog.closeDialog();
                            refreshDetails(context, item);
                        }));
            }
        }
        if (item.isFailed()) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_download_retry),
                    optionItem -> {
                        dialog.closeDialog();
                        MobileDownloadService.retry(context, item);
                    }));
        }
        if (!item.isDone() && PartialDownloadHub.isPlayable(context, item)) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_download_play_partial),
                    optionItem -> {
                        dialog.closeDialog();
                        playPartial(context, item);
                    }));
        }
        if (item.isActive()) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_download_cancel),
                    optionItem -> {
                        dialog.closeDialog();
                        MobileDownloadService.cancel(context, item);
                    }));
        } else {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mobile_download_delete),
                    optionItem -> {
                        dialog.closeDialog();
                        delete(context, item);
                    }));
        }

        String subtitle = DownloadProgressText.of(context, item);
        dialog.showDialog(item.title + "\n" + subtitle);
    }

    /** Opens the file in the app's own player, exactly like tapping any other card. */
    public static void play(Context context, DownloadItem item) {
        if (!item.isDone() || item.outputUri == null) {
            return;
        }
        if (!new DownloadStorage(context).exists(item.outputUri)) {
            com.newtube.mobile.ui.common.MobileSnackbar.show(context, R.string.mobile_download_file_missing);
            return;
        }
        PlaybackPresenter.instance(context).openVideo(DownloadsBridge.instance(context).videoFor(item));
    }

    /** Opens the growing part files of an unfinished download, playable up to the fetched point. */
    public static void playPartial(Context context, DownloadItem item) {
        if (item == null || item.isDone() || !PartialDownloadHub.isPlayable(context, item)) {
            return;
        }
        Video card = DownloadsBridge.instance(context).videoFor(item);
        PlaybackPresenter.instance(context).openVideo(card);
    }

    public static void share(Context context, DownloadItem item) {
        Uri uri = new DownloadStorage(context).shareUri(item.outputUri);
        if (uri == null) {
            com.newtube.mobile.ui.common.MobileSnackbar.show(context, R.string.mobile_download_file_missing);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND)
                .setType(item.isAudioOnly() ? "audio/mp4" : "video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, item.title)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(intent, context.getString(R.string.mobile_watch_share));
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(chooser);
    }

    /** Refreshes the offline details sidecar and says how it went (issue #199). */
    private static void refreshDetails(Context context, DownloadItem item) {
        MobileSnackbar.show(context, R.string.mobile_download_refreshing_details);
        DownloadExtrasFetcher.fetchAsync(context, item, extras -> new Handler(Looper.getMainLooper()).post(() -> {
            DownloadRegistry.instance(context).notifyChanged();
            MobileSnackbar.show(context, extras != null
                    ? R.string.mobile_download_details_refreshed
                    : R.string.mobile_download_details_refresh_failed);
        }));
    }

    public static void delete(Context context, DownloadItem item) {
        DownloadStorage storage = new DownloadStorage(context);
        storage.delete(item.outputUri);
        DownloadSidecars.delete(context, item);
        PartialPlayback.requestCleanup(context, item.id);
        DownloadRegistry.instance(context).remove(item);
    }
}
