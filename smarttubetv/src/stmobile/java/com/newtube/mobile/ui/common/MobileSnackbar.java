package com.newtube.mobile.ui.common;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.snackbar.Snackbar;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.utils.AppMessages;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.dialog.MobileAppDialogActivity;
import com.newtube.mobile.ui.update.MobileUpdateActivity;

import java.lang.ref.WeakReference;

/**
 * NEWTUBE(snackbar): the app's confirmation line - a bottom Snackbar on the screen the person is
 * looking at, with an optional action ("Sign in", "Undo", "View"). Replaces system Toasts at the
 * phone's own call sites: a Toast is drawn by the system in the system's theme (a pale bubble with
 * the launcher icon over the dark app), cannot carry an action, and got covered by/covered the
 * sheets it confirmed. Standing rule: player actions confirm via a bottom Snackbar.
 *
 * <p>{@link #show(Context, CharSequence, CharSequence, Runnable)} works from any context: it posts
 * on the activity in front, and when that is a menu sheet that is closing (the tap that started a
 * download also dismissed the sheet) it waits for the screen underneath to resume - or, when that
 * screen was never paused behind the sheet, shows there once the sheet is gone. With no screen in
 * front at all (backgrounded) it falls back to the old Toast; a message is never dropped.</p>
 */
public final class MobileSnackbar {
    private static final long PENDING_MAX_AGE_MS = 3_000;
    private static final long FALLBACK_TOAST_MS = 1_500;
    /** Hard ceiling for every transient confirmation, whatever a call site asks for. */
    public static final int MAX_DURATION_MS = 3_000;
    /** Long enough to read and reach the action. */
    private static final int ACTION_DURATION_MS = 2_200;
    private static final int PLAIN_DURATION_MS = 1_500;
    /**
     * A notice the person didn't just cause with a tap (an update finished downloading, the app was
     * updated): stays at the cap, but no longer than any other confirmation.
     */
    public static final int NOTICE_DURATION_MS = MAX_DURATION_MS;

    private static boolean sInstalled;
    @Nullable private static WeakReference<Activity> sResumed;
    /**
     * The last screen that could host a Snackbar and is still started (visible) - the one under a
     * menu sheet. Unlike {@link #sResumed} it survives the screen being paused behind the sheet.
     */
    @Nullable private static WeakReference<Activity> sHost;
    /** {@link #sHost} was paused (it will resume, and take the message then). */
    private static boolean sHostPaused;
    @Nullable private static Pending sPending;
    /** Handed to a screen and drawn on its next frame; {@link #replaceText} can still reword it. */
    @Nullable private static Pending sPosted;
    private static final long HOST_FALLBACK_MS = 250;
    /** The Snackbar last shown, and its text - see {@link #replaceText}. */
    @Nullable private static WeakReference<Snackbar> sLast;
    @Nullable private static CharSequence sLastText;

    private MobileSnackbar() {
    }

    /** Idempotent; called from MobileActivity.onCreate so the first screen is already tracked. */
    public static void install(@NonNull Application application) {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        // Card/section menu confirmations (pin to You, subscribe) come from the shared menu presenters.
        com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.BaseMenuPresenter.setConfirmationSink(
                MobileSnackbar::show);
        // Shared presenters/playback controllers use AppMessages; route those through this same
        // capped, swipe-dismissible bar instead of a system Toast.
        AppMessages.setSink(new AppMessages.Sink() {
            @Override
            public void show(Context context, CharSequence message, boolean isLong) {
                MobileSnackbar.show(context, message, null, null,
                        isLong ? NOTICE_DURATION_MS : 0);
            }

            @Override
            public void cancel() {
                MobileSnackbar.cancel();
            }
        });
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                sResumed = new WeakReference<>(activity);
                if (canHost(activity)) {
                    sHost = new WeakReference<>(activity);
                    sHostPaused = false;
                    deliverPending(activity);
                }
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                if (sResumed != null && sResumed.get() == activity) {
                    sResumed = null;
                }
                if (sHost != null && sHost.get() == activity) {
                    sHostPaused = true;
                }
                if (isOverlay(activity) && sPending != null) {
                    deliverToUnpausedHostLater(sPending);
                }
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                if (sHost != null && sHost.get() == activity) {
                    sHost = null;
                }
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });
    }

    /**
     * A menu sheet going away normally resumes the screen under it, which then takes the waiting
     * message (onActivityResumed). But a screen can stay RESUMED behind a translucent sheet - on
     * the Pixel (Android 17) the watch page did - and then gets no such callback: the message waited
     * for nothing and ended as the fallback Toast (the watch page's "Download started" with its
     * View). So shortly after, if the screen under the sheet was never paused and the sheet is
     * gone (or going), show it there.
     */
    private static void deliverToUnpausedHostLater(Pending pending) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sPending != pending || sHostPaused) {
                return;
            }
            Activity host = sHost != null ? sHost.get() : null;
            Activity front = sResumed != null ? sResumed.get() : null;
            boolean sheetStillOpen = isOverlay(front) && !front.isFinishing();
            if (host != null && canHost(host) && !sheetStillOpen) {
                deliverPending(host);
            }
        }, HOST_FALLBACK_MS);
    }

    /** Show the waiting message (if any, and still fresh) on {@code host}, from its next frame. */
    private static void deliverPending(Activity host) {
        Pending pending = sPending;
        if (pending == null) {
            return;
        }
        if (SystemClock.uptimeMillis() - pending.createdAtMs > PENDING_MAX_AGE_MS) {
            // Too late for this screen. Leave it waiting: while it is still sPending, its fallback
            // Toast has not run yet (that clears it), so the Toast still comes and nothing is lost.
            // Reached when the main thread was busy for seconds - a resume queued before the
            // Toast's time but run after this age used to drop the message silently.
            return;
        }
        sPending = null;
        sPosted = pending;
        // Next frame, not now: onActivityResumed runs inside super.onResume(), before the screen's
        // own onResume has re-shown what the Snackbar anchors above (Browse re-attaches its
        // mini-player card there).
        host.getWindow().getDecorView().post(() -> {
            if (sPosted == pending) {
                sPosted = null;
            }
            if (canHost(host)) {
                make(host, pending.text, pending.action, pending.onAction, pending.durationMs);
            }
        });
    }

    public static void show(Context context, int textRes) {
        show(context, context.getString(textRes), null, null);
    }

    public static void show(Context context, CharSequence text) {
        show(context, text, null, null);
    }

    public static void show(Context context, CharSequence text, @Nullable CharSequence action,
                            @Nullable Runnable onAction) {
        show(context, text, action, onAction, 0);
    }

    /** @param durationMs 0 = the default for a message with/without an action; capped at 3 s */
    public static void show(Context context, CharSequence text, @Nullable CharSequence action,
                            @Nullable Runnable onAction, int durationMs) {
        if (text == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(
                    () -> show(context, text, action, onAction, durationMs));
            return;
        }
        Activity front = sResumed != null ? sResumed.get() : null;
        if (canHost(front)) {
            make(front, text, action, onAction, durationMs);
            return;
        }
        // A menu sheet in front (usually closing because of this very tap), or between two screens:
        // the screen that resumes next takes the message. Nothing resumes (app in the background):
        // the old Toast, so the message is never lost.
        Pending pending = new Pending(text, action, onAction, durationMs);
        sPending = pending;
        deliverToUnpausedHostLater(pending);
        Context app = context != null ? context.getApplicationContext() : null;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sPending == pending) {
                sPending = null;
                if (app != null) {
                    MessageHelpers.showMessage(app, pending.text.toString());
                }
            }
        }, FALLBACK_TOAST_MS);
    }

    /**
     * Shows on this screen even when it is a translucency sheet over another one - for an inline
     * validation message that must stay above the dialog that raised it.
     */
    public static void showHere(@NonNull Activity activity, CharSequence text) {
        if (text == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> showHere(activity, text));
            return;
        }
        if (!activity.isFinishing() && !activity.isDestroyed()) {
            make(activity, text, null, null, 0);
        }
    }

    /** Shows a message inside a Dialog window (e.g. a bottom sheet or alert still on screen). */
    public static void show(@NonNull Dialog dialog, CharSequence text) {
        if (text == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> show(dialog, text));
            return;
        }
        if (!dialog.isShowing()) {
            return;
        }
        View root = dialog.findViewById(android.R.id.content);
        if (root == null && dialog.getWindow() != null) {
            root = dialog.getWindow().getDecorView();
        }
        if (root != null) {
            make(root, null, text, null, null, 0);
        }
    }

    /** Clears anything waiting or currently shown (shared "cancel toasts"). */
    public static void cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(MobileSnackbar::cancel);
            return;
        }
        sPending = null;
        sPosted = null;
        Snackbar last = sLast != null ? sLast.get() : null;
        if (last != null) {
            last.dismiss();
        }
        sLast = null;
        sLastText = null;
    }

    /**
     * Rewords a message still on screen (or still waiting for its screen) that reads {@code from} -
     * e.g. "Download started" once a small file is already done before the Snackbar has gone.
     * Does nothing once the message is gone or another one replaced it.
     */
    public static void replaceText(CharSequence from, CharSequence to) {
        Pending pending = sPending != null ? sPending : sPosted;
        if (pending != null && TextUtils.equals(pending.text, from)) {
            // In place: the scheduled deliveries and the fallback Toast know it by identity. A new
            // object here left all of them waiting for one that was gone - message lost.
            pending.text = to;
            return;
        }
        Snackbar last = sLast != null ? sLast.get() : null;
        if (last != null && last.isShownOrQueued() && TextUtils.equals(sLastText, from)) {
            last.setText(to);
            sLastText = to;
        }
    }

    private static boolean canHost(@Nullable Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && !isOverlay(activity);
    }

    /** A screen that is only a sheet over the one behind it: its message goes to that one. */
    private static boolean isOverlay(@Nullable Activity activity) {
        return activity instanceof MobileAppDialogActivity || activity instanceof MobileUpdateActivity;
    }

    private static void make(Activity activity, CharSequence text, @Nullable CharSequence action,
                             @Nullable Runnable onAction, int durationMs) {
        View root = activity.findViewById(android.R.id.content);
        if (root == null) {
            return;
        }
        // Above what sits at the bottom rather than over it: the docked mini-player card (its
        // pause button was covered for the whole message), else Browse's bottom nav.
        View anchor = null;
        View mini = activity.findViewById(R.id.mobile_mini_player);
        View nav = activity.findViewById(R.id.mobile_bottom_nav);
        if (mini != null && mini.getVisibility() == View.VISIBLE) {
            anchor = mini;
        } else if (nav != null && nav.getVisibility() == View.VISIBLE) {
            anchor = nav;
        }
        make(root, anchor, text, action, onAction, durationMs);
    }

    private static void make(View root, @Nullable View anchor, CharSequence text,
                             @Nullable CharSequence action, @Nullable Runnable onAction,
                             int durationMs) {
        int resolvedDuration = durationMs > 0
                ? durationMs
                : action != null ? ACTION_DURATION_MS : PLAIN_DURATION_MS;
        resolvedDuration = Math.min(resolvedDuration, MAX_DURATION_MS);
        Snackbar snackbar = Snackbar.make(root, text, resolvedDuration);
        if (action != null && onAction != null) {
            snackbar.setAction(action, v -> onAction.run());
        }
        if (anchor != null) {
            snackbar.setAnchorView(anchor);
        }
        installSwipeToDismiss(snackbar);
        sLast = new WeakReference<>(snackbar);
        sLastText = text;
        snackbar.show();
    }

    /**
     * Material's swipe-dismiss only comes from a CoordinatorLayout behavior; the app's screens use
     * other roots, so attach a light horizontal swipe listener to every Snackbar we create. Either
     * direction (past distance or fling) throws it away; a short drag springs back.
     */
    private static void installSwipeToDismiss(Snackbar snackbar) {
        View view = snackbar.getView();
        Context context = view.getContext();
        ViewConfiguration config = ViewConfiguration.get(context);
        float density = context.getResources().getDisplayMetrics().density;
        float minFling = Math.max(400f * density, config.getScaledMinimumFlingVelocity() * 2f);
        view.setOnTouchListener(new SwipeDismissTouchListener(
                snackbar, view, config.getScaledTouchSlop(), minFling, density));
    }

    private static final class SwipeDismissTouchListener implements View.OnTouchListener {
        private static final long SETTLE_MS = 160;

        private final Snackbar mSnackbar;
        private final View mView;
        private final int mTouchSlop;
        private final float mMinFlingVelocity;
        private final float mDensity;
        private float mDownX;
        private float mDownY;
        private float mDragStartX;
        private boolean mDragging;
        @Nullable private VelocityTracker mVelocityTracker;

        SwipeDismissTouchListener(Snackbar snackbar, View view, int touchSlop,
                                  float minFlingVelocity, float density) {
            mSnackbar = snackbar;
            mView = view;
            mTouchSlop = touchSlop;
            mMinFlingVelocity = minFlingVelocity;
            mDensity = density;
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    recycleTracker();
                    mVelocityTracker = VelocityTracker.obtain();
                    mVelocityTracker.addMovement(event);
                    mDownX = event.getRawX();
                    mDownY = event.getRawY();
                    mDragStartX = mView.getTranslationX();
                    mDragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (mVelocityTracker == null) {
                        return false;
                    }
                    mVelocityTracker.addMovement(event);
                    float dx = event.getRawX() - mDownX;
                    float dy = event.getRawY() - mDownY;
                    if (!mDragging) {
                        if (Math.abs(dx) > mTouchSlop && Math.abs(dx) > Math.abs(dy)) {
                            mDragging = true;
                            mView.animate().cancel();
                            mDragStartX = mView.getTranslationX();
                        } else {
                            return true;
                        }
                    }
                    mView.setTranslationX(mDragStartX + dx);
                    return true;
                case MotionEvent.ACTION_UP:
                    float upDx = event.getRawX() - mDownX;
                    float vx = 0f;
                    if (mVelocityTracker != null) {
                        mVelocityTracker.computeCurrentVelocity(1000);
                        vx = mVelocityTracker.getXVelocity();
                    }
                    boolean dragged = mDragging;
                    recycleTracker();
                    mDragging = false;
                    if (!dragged) {
                        return true;
                    }
                    float width = Math.max(1f, mView.getWidth());
                    float distanceThreshold = Math.max(width * 0.25f, 48f * mDensity);
                    if (Math.abs(upDx) >= distanceThreshold
                            || Math.abs(vx) >= mMinFlingVelocity) {
                        float direction = (upDx != 0f ? upDx : vx) >= 0f ? 1f : -1f;
                        animateOut(direction, width);
                    } else {
                        snapBack();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    boolean wasDragging = mDragging;
                    recycleTracker();
                    mDragging = false;
                    if (wasDragging) {
                        snapBack();
                    }
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    // Ignore extra fingers; the primary pointer still owns the gesture.
                    return true;
                default:
                    return true;
            }
        }

        private void animateOut(float direction, float width) {
            mView.animate().cancel();
            float target = direction >= 0f
                    ? width + 32f * mDensity
                    : -(width + 32f * mDensity);
            mView.animate()
                    .translationX(target)
                    .setDuration(SETTLE_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {
                        if (mSnackbar.isShownOrQueued()) {
                            mSnackbar.dismiss();
                        }
                    })
                    .start();
        }

        private void snapBack() {
            mView.animate().cancel();
            mView.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(SETTLE_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        private void recycleTracker() {
            if (mVelocityTracker != null) {
                mVelocityTracker.recycle();
                mVelocityTracker = null;
            }
        }
    }

    private static final class Pending {
        /** Reworded in place by {@link #replaceText}. */
        CharSequence text;
        @Nullable final CharSequence action;
        @Nullable final Runnable onAction;
        final int durationMs;
        final long createdAtMs = SystemClock.uptimeMillis();

        Pending(CharSequence text, @Nullable CharSequence action, @Nullable Runnable onAction, int durationMs) {
            this.text = text;
            this.action = action;
            this.onAction = onAction;
            this.durationMs = durationMs;
        }
    }
}
