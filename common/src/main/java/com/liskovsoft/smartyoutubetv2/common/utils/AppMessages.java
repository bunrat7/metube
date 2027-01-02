package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;

/**
 * NEWTUBE(messages): shared transient confirmations go through one replaceable sink. On TV the
 * sink is unset and calls fall straight through to {@link MessageHelpers} (the old Toasts). The
 * phone app installs a Snackbar sink so shared presenters and playback controllers also confirm
 * with the capped, swipe-dismissible bar instead of a system Toast.
 */
public final class AppMessages {
    public interface Sink {
        void show(Context context, CharSequence message, boolean isLong);

        default void cancel() {
        }
    }

    @Nullable private static volatile Sink sSink;

    private AppMessages() {
    }

    public static void setSink(@Nullable Sink sink) {
        sSink = sink;
    }

    public static void showMessage(Context ctx, String tag, Throwable ex) {
        if (ctx != null) {
            showMessage(ctx, tag + ": " + Helpers.toString(ex));
        }
    }

    public static void showMessage(Context ctx, String template, Object... params) {
        if (ctx != null && template != null) {
            showMessage(ctx, String.format(template, params));
        }
    }

    public static void showMessage(Context ctx, String msg) {
        showMessage(ctx, msg, false);
    }

    public static void showMessage(Context ctx, String msg, boolean isLong) {
        if (ctx == null || msg == null || msg.isEmpty()) {
            return;
        }

        Sink sink = sSink;
        if (sink != null) {
            sink.show(ctx, msg, isLong);
        } else {
            MessageHelpers.showMessage(ctx, msg, isLong);
        }
    }

    public static void showMessage(Context ctx, int resId) {
        if (ctx != null) {
            showMessage(ctx, ctx.getResources().getString(resId));
        }
    }

    public static void showMessage(Context ctx, int resId, Object... formatArgs) {
        if (ctx != null) {
            showMessage(ctx, ctx.getResources().getString(resId, formatArgs));
        }
    }

    public static void showLongMessage(Context ctx, int resId) {
        if (ctx != null) {
            showLongMessage(ctx, ctx.getResources().getString(resId));
        }
    }

    public static void showLongMessage(Context ctx, String msg) {
        showMessage(ctx, msg, true);
    }

    public static void showLongMessage(Context ctx, String template, Object... params) {
        if (ctx != null) {
            showMessage(ctx, String.format(template, params), true);
        }
    }

    public static void cancelToasts() {
        Sink sink = sSink;
        if (sink != null) {
            sink.cancel();
        } else {
            MessageHelpers.cancelToasts();
        }
    }
}
