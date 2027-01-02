package com.newtube.mobile.downloads;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.prefs.MeTubePrefs;
import com.newtube.mobile.ui.browse.MobileBrowseActivity;
import com.newtube.mobile.ui.common.MetaSeparator;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.common.SubtitlePriority;
import com.newtube.mobile.ui.playback.AudioTrackLabel;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;

/**
 * "Download" tapped: resolve the formats (the same single-flight /player fetch the player uses,
 * so from the watch page it is instant), then offer the rungs as one app dialog - the same
 * bottom sheet every other picker in the app is - and hand the choice to the service.
 */
public final class DownloadPicker {
    private static final long SLOW_FETCH_NOTICE_MS = 700;
    /** A little over the action Snackbar's 4 s on screen. */
    private static final long REWORD_WINDOW_MS = 6_000;
    /** Let the subtitle sheet finish closing before the quality sheet slides in. */
    private static final long STEP_TRANSITION_MS = 180;

    private static final class Request {
        final Context context;
        final Video video;
        final String title;
        final String author;
        final String thumb;
        final MediaItemFormatInfo info;

        Request(Context context, Video video, String title, String author, String thumb,
                MediaItemFormatInfo info) {
            this.context = context;
            this.video = video;
            this.title = title;
            this.author = author;
            this.thumb = thumb;
            this.info = info;
        }
    }

    @Nullable private static Disposable sFetch;

    private DownloadPicker() {
    }

    public static void show(Context context, Video video) {
        if (context == null || video == null || video.videoId == null) {
            return;
        }
        if (video.isLive || video.isUpcoming) {
            MobileSnackbar.show(context, R.string.mobile_download_unavailable_live);
            return;
        }

        RxHelper.disposeActions(sFetch);

        Handler main = new Handler(Looper.getMainLooper());
        Runnable slowNotice = () -> MobileSnackbar.show(context, R.string.mobile_download_preparing);
        main.postDelayed(slowNotice, SLOW_FETCH_NOTICE_MS);

        sFetch = YouTubeMediaItemService.instance()
                .getFormatInfoObserve(video.videoId)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(info -> {
                    main.removeCallbacks(slowNotice);
                    present(context, video, info);
                }, error -> {
                    main.removeCallbacks(slowNotice);
                    MobileSnackbar.show(context, R.string.mobile_download_unavailable);
                });
    }

    private static void present(Context context, Video video, @Nullable MediaItemFormatInfo info) {
        if (info == null || info.isUnplayable()) {
            String reason = info != null ? info.getPlayabilityReason() : null;
            MobileSnackbar.show(context, reason != null ? reason : context.getString(R.string.mobile_download_unavailable), null, null);
            return;
        }

        List<DownloadOption> options = DownloadOptions.build(info.getAdaptiveFormats(), info.getUrlFormats());
        if (options.isEmpty()) {
            MobileSnackbar.show(context, R.string.mobile_download_unavailable);
            return;
        }

        // The format info carries the canonical title/author; the card may only have a partial one.
        String title = video.getTitle() != null ? video.getTitle() : info.getTitle();
        String author = video.getAuthor() != null ? video.getAuthor() : info.getAuthor();
        // A card built from a download carries its local file:// thumbnail, which a new job cannot
        // fetch (the file goes with the deleted copy): only http(s) card images are used as is.
        String cardImage = video.getCardImageUrl();
        String thumb = cardImage != null && cardImage.startsWith("http") ? cardImage
                : "https://i.ytimg.com/vi/" + video.videoId + "/hqdefault.jpg";
        Request request = new Request(context, video, title, author, thumb, info);

        // NEWTUBE(subtitles): download is three steps - audio language first (only when the video
        // ships more than one downloadable language variant), subtitle language second, video
        // quality last. The chosen audio track is paired with every video rung and is the
        // audio-only row, so different language dubs can be downloaded separately.
        List<MediaFormat> audioTracks = DownloadOptions.downloadableAudioTracks(info.getAdaptiveFormats());
        if (audioTracks.size() > 1) {
            showAudioLanguagePicker(request, audioTracks);
        } else {
            continueToSubtitles(request, audioTracks.isEmpty() ? null : audioTracks.get(0));
        }
    }

    private static void showAudioLanguagePicker(Request request, List<MediaFormat> audioTracks) {
        Context context = request.context;
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        Handler main = new Handler(Looper.getMainLooper());
        Locale appLocale = context.getResources().getConfiguration().getLocales().get(0);
        Collator collator = Collator.getInstance(appLocale);
        List<MediaFormat> sorted = new ArrayList<>(audioTracks);
        sorted.sort((a, b) -> collator.compare(audioLanguageLabel(context, a),
                audioLanguageLabel(context, b)));
        for (MediaFormat track : sorted) {
            String name = audioLanguageLabel(context, track);
            dialog.appendSingleButton(UiOptionItem.from(name, optionItem -> {
                dialog.closeDialog();
                main.postDelayed(() -> continueToSubtitles(request, track), STEP_TRANSITION_MS);
            }));
        }
        dialog.showDialog(context.getString(R.string.mobile_download_audio_language_title));
    }

    private static String audioLanguageLabel(Context context, MediaFormat track) {
        String language = track.getLanguage();
        return language == null || language.isEmpty()
                ? context.getString(R.string.mobile_audio_default)
                : AudioTrackLabel.format(context, language);
    }

    private static void continueToSubtitles(Request request, @Nullable MediaFormat audio) {
        Context context = request.context;
        MediaItemFormatInfo info = request.info;
        // Only the configured download languages are offered (app language by default), with
        // manual tracks ranked ahead of auto-generated ones for the same language. When just one
        // language is available the language step is skipped and the best matching track is used.
        MeTubePrefs prefs = MeTubePrefs.instance(context);
        Locale appLocale = context.getResources().getConfiguration().getLocales().get(0);
        List<String> allowed = SubtitlePriority.downloadLanguageCodes(prefs, appLocale);
        List<MediaSubtitle> downloadable = SubtitlePriority.downloadableSubtitles(
                info.getSubtitles(), allowed, appLocale);
        if (downloadable.isEmpty()) {
            showQualityPicker(request, audio, Collections.emptyList());
            return;
        }
        boolean singleLanguage = allowed.size() <= 1
                || SubtitlePriority.distinctLanguages(downloadable).size() <= 1;
        if (singleLanguage) {
            // The list is already sorted: manual ahead of auto-generated for the language.
            MediaSubtitle best = downloadable.get(0);
            showQualityPicker(request, audio, Collections.singletonList(DownloadSubtitle.from(best)));
        } else {
            showSubtitlePicker(request, audio, downloadable);
        }
    }

    private static void showSubtitlePicker(Request request, @Nullable MediaFormat audio,
                                           List<MediaSubtitle> downloadable) {
        Context context = request.context;
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        Handler main = new Handler(Looper.getMainLooper());
        for (MediaSubtitle subtitle : downloadable) {
            String name = SubtitlePriority.label(subtitle);
            if (name.isEmpty()) {
                name = subtitle.getLanguageCode();
            }
            final DownloadSubtitle chosen = DownloadSubtitle.from(subtitle);
            dialog.appendSingleButton(UiOptionItem.from(name, optionItem -> {
                dialog.closeDialog();
                main.postDelayed(() -> showQualityPicker(request, audio,
                        Collections.singletonList(chosen)), STEP_TRANSITION_MS);
            }));
        }
        dialog.appendSingleButton(UiOptionItem.from(
                context.getString(R.string.mobile_download_no_subtitles), optionItem -> {
                    dialog.closeDialog();
                    main.postDelayed(() -> showQualityPicker(request, audio,
                            Collections.emptyList()), STEP_TRANSITION_MS);
                }));
        dialog.showDialog(context.getString(R.string.mobile_download_subtitles_title));
    }

    private static void showQualityPicker(Request request, @Nullable MediaFormat audio,
                                          List<DownloadSubtitle> subtitles) {
        Context context = request.context;
        Video video = request.video;
        String title = request.title;
        String author = request.author;
        String thumb = request.thumb;
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        DownloadRegistry registry = DownloadRegistry.instance(context);
        List<DownloadOption> options = DownloadOptions.build(
                request.info.getAdaptiveFormats(), request.info.getUrlFormats(), audio);

        for (DownloadOption option : options) {
            String label = option.isAudioOnly()
                    ? context.getString(R.string.mobile_download_audio_only)
                    : option.qualityLabel;
            String format = option.isAudioOnly() ? "M4A" : "MP4";
            String size = DownloadOptions.formatBytes(option.totalBytes);
            String description = size.isEmpty() ? format : format + MetaSeparator.DOT + size;

            DownloadItem existing = registry.findDone(video.videoId, option.kind,
                    DownloadOptions.audioTrackKey(option.audio));
            boolean alreadyHere = existing != null && (option.isAudioOnly()
                    || (existing.qualityLabel != null && existing.qualityLabel.equals(option.qualityLabel)));
            if (alreadyHere) {
                description += MetaSeparator.DOT + context.getString(R.string.mobile_download_already);
            }

            dialog.appendSingleButton(UiOptionItem.from(label, description, optionItem -> {
                dialog.closeDialog();
                if (alreadyHere) {
                    // NEWTUBE(snackbar): the same file is already on the device - say so rather
                    // than queue a second copy under a "Download started".
                    MobileSnackbar.show(context, context.getString(R.string.mobile_download_already_here),
                            context.getString(R.string.mobile_download_view), () -> openDownloads(context));
                    return;
                }
                DownloadItem item = DownloadItem.create(video.videoId, title != null ? title : video.videoId,
                        author, thumb, option, subtitles);
                MobileDownloadService.enqueue(context, item);
                // NEWTUBE(snackbar): confirm with the size, and a way to the Downloads tab.
                String started = size.isEmpty()
                        ? context.getString(R.string.mobile_download_started)
                        : context.getString(R.string.mobile_download_started_size, size);
                MobileSnackbar.show(context, started,
                        context.getString(R.string.mobile_download_view), () -> openDownloads(context));
                rewordWhenDone(context, item, started, size);
            }));
        }

        dialog.showDialog(context.getString(R.string.dialog_download));
    }

    /**
     * A small file can finish while its "Download started" message is still up (next to a pill that
     * already says "Downloaded"); reword the message when that happens. The listener lets go after
     * the item ends or after a few seconds, whichever comes first.
     */
    private static void rewordWhenDone(Context context, DownloadItem item, String started, String size) {
        DownloadRegistry registry = DownloadRegistry.instance(context);
        Handler main = new Handler(Looper.getMainLooper());
        DownloadRegistry.Listener[] holder = new DownloadRegistry.Listener[1];
        Runnable release = () -> registry.removeListener(holder[0]);
        holder[0] = () -> {
            if (item.isDone()) {
                MobileSnackbar.replaceText(started, size.isEmpty()
                        ? context.getString(R.string.mobile_download_done)
                        : context.getString(R.string.mobile_download_done_size, size));
                release.run();
            } else if (item.isFailed()) {
                release.run();
            }
        };
        registry.addListener(holder[0]);
        main.postDelayed(release, REWORD_WINDOW_MS);
    }

    /** The Downloads tab, as the download notification opens it. */
    private static void openDownloads(Context context) {
        context.startActivity(new Intent(context, MobileBrowseActivity.class)
                .setAction(MobileBrowseActivity.ACTION_OPEN_DOWNLOADS)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }
}
