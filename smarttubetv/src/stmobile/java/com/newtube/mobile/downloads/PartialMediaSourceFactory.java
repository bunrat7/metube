package com.newtube.mobile.downloads;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * NEWTUBE(partial): plays a download's growing part files. Each part is a Media3
 * {@link ProgressiveMediaSource} backed by {@link PartialFileDataSource}, which blocks at the
 * current end of the file while the download is still fetching and reports end-of-input once the
 * part is complete (or the job has stopped).
 */
public final class PartialMediaSourceFactory {
    private PartialMediaSourceFactory() {
    }

    @Nullable
    public static MediaSource create(Context context, @Nullable String id) {
        if (context == null || id == null) {
            return null;
        }
        PartialDownloadHub.Entry entry = PartialDownloadHub.entryFor(context, id);
        if (entry == null) {
            return null;
        }
        List<MediaSource> sources = new ArrayList<>();
        if (entry.hasVideoSource()) {
            sources.add(progressive(entry, true, id));
        }
        if (entry.hasAudioSource()) {
            sources.add(progressive(entry, false, id));
        }
        if (sources.isEmpty()) {
            return null;
        }
        if (sources.size() == 1) {
            return sources.get(0);
        }
        return new MergingMediaSource(sources.toArray(new MediaSource[0]));
    }

    private static MediaSource progressive(PartialDownloadHub.Entry entry, boolean video, String id) {
        DataSource.Factory factory = () -> new PartialFileDataSource(entry, video);
        Uri uri = Uri.parse(PartialDownloadHub.SCHEME + "://" + id + (video ? "/video" : "/audio"));
        return new ProgressiveMediaSource.Factory(factory)
                .createMediaSource(MediaItem.fromUri(uri));
    }

    /** Grows with the download part it was opened on; never seeks past what is on disk. */
    private static final class PartialFileDataSource extends BaseDataSource {
        private final PartialDownloadHub.Entry mEntry;
        private final boolean mVideo;
        private RandomAccessFile mFile;
        private Uri mUri = Uri.EMPTY;
        private long mPosition;
        private long mBytesRemaining;
        private volatile boolean mClosed;

        PartialFileDataSource(PartialDownloadHub.Entry entry, boolean video) {
            super(true);
            mEntry = entry;
            mVideo = video;
        }

        @Override
        public Uri getUri() {
            return mUri;
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            transferInitializing(dataSpec);
            mUri = dataSpec.uri;
            mPosition = dataSpec.position;
            mBytesRemaining = dataSpec.length != C.LENGTH_UNSET ? dataSpec.length : C.LENGTH_UNSET;
            mClosed = false;
            closeFile();
            transferStarted(dataSpec);
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            if (mClosed) {
                throw new IOException("partial stream closed");
            }
            if (mBytesRemaining == 0) {
                return C.RESULT_END_OF_INPUT;
            }
            int max = mBytesRemaining == C.LENGTH_UNSET
                    ? length : (int) Math.min(length, mBytesRemaining);
            while (true) {
                if (mClosed) {
                    throw new IOException("partial stream closed");
                }
                File file = mEntry.fileFor(mVideo);
                if (file != null && file.exists()) {
                    long available = file.length();
                    if (mPosition < available) {
                        if (mFile == null) {
                            mFile = new RandomAccessFile(file, "r");
                        }
                        mFile.seek(mPosition);
                        int read = mFile.read(buffer, offset, max);
                        if (read > 0) {
                            mPosition += read;
                            if (mBytesRemaining != C.LENGTH_UNSET) {
                                mBytesRemaining -= read;
                            }
                            bytesTransferred(read);
                            return read;
                        }
                    }
                }
                if (eofReached()) {
                    return C.RESULT_END_OF_INPUT;
                }
                if (mFile != null && (file == null || !file.exists())) {
                    closeFile();
                }
                waitForGrowth();
            }
        }

        private boolean eofReached() {
            return mEntry.isTerminal() || mEntry.isPartDone(mVideo);
        }

        private void waitForGrowth() throws InterruptedIOException {
            synchronized (mEntry) {
                if (mClosed) {
                    return;
                }
                try {
                    mEntry.wait(75);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("partial read interrupted");
                }
            }
        }

        @Override
        public void close() {
            mClosed = true;
            closeFile();
            synchronized (mEntry) {
                mEntry.notifyAll();
            }
            transferEnded();
        }

        private void closeFile() {
            if (mFile != null) {
                try {
                    mFile.close();
                } catch (IOException ignored) {
                }
                mFile = null;
            }
        }
    }
}
