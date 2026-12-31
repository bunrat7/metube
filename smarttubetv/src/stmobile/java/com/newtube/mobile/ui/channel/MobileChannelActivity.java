package com.newtube.mobile.ui.channel;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.NotificationState;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.misc.GuestLibrary;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.utils.DisplayText;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadFailure;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.prefs.MeTubePrefs;
import com.newtube.mobile.ui.browse.VideoCardAdapter;
import com.newtube.mobile.ui.common.FilteredPageTopUp;
import com.newtube.mobile.ui.common.MobileActivity;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.common.ShortsFilter;
import com.newtube.mobile.ui.playback.MiniPlayerBridge;
import com.newtube.mobile.ui.playback.MobileMiniPlayerController;
import com.newtube.mobile.ui.playback.WatchActionFeedback;
import io.reactivex.rxjava3.core.Observable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Touch Channel page (Wave 4a; tabbed 2026-07-09).
 *
 * <p>The touch replacement for the Leanback {@code ChannelFragment}/{@code ChannelActivity}.
 * {@link ChannelView} delivers MULTIPLE {@link VideoGroup}s (one per channel section:
 * Videos, Live, Playlists, Shorts, ...). YouTube-style but pure Material: each section is a
 * {@link TabLayout} tab, and the selected section renders below as the standard full-width
 * card feed (the same {@link VideoCardAdapter} as Home/Search) — no nested carousels, no
 * interleaved mega-list.</p>
 *
 * <p>Drives the unchanged {@link ChannelPresenter} via the standard MVP seam. Routing is
 * fully natural: tapping a plain video plays it ({@code MobilePlaybackActivity}); tapping a
 * playlist/sub-channel item opens {@code MobileChannelUploadsActivity}/this screen again
 * (via {@code VideoActionPresenter.apply()}); long-press/⋮ shows the context menu through
 * the Wave-3 {@code MobileAppDialogActivity}.</p>
 */
public class MobileChannelActivity extends MobileActivity
        implements ChannelView, MiniPlayerBridge.MiniHost {
    private static final int SCROLL_END_THRESHOLD_ITEMS = 6;

    /** A channel section, keyed by its {@link VideoGroup#getId()} so continuations/replacements
     *  for the same row merge into it instead of creating a duplicate tab. */
    private static final class Section {
        final int id;
        String title;
        final List<Video> videos = new ArrayList<>();
        /** NEWTUBE(shorts): pages this tab fetches itself when its dropped Shorts left it short. */
        final FilteredPageTopUp topUp = new FilteredPageTopUp();
        /**
         * NEWTUBE(shorts): the group this tab pages - its last video (a Short, maybe) is the anchor
         * for the next page, so a tab whose cards were all Shorts can still continue.
         */
        VideoGroup group;

        Section(int id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    private ChannelPresenter mPresenter;

    private RecyclerView mGrid;
    private GridLayoutManager mLayoutManager;
    private VideoCardAdapter mAdapter;
    private TabLayout mTabs;
    private ProgressBar mProgressBar;
    private TextView mTitleView;
    /** The header holds a real channel name (from the card, or from the loaded videos). */
    private boolean mTitleFromCard;
    private ImageButton mBackButton;

    // MeTube(fork, issue #188): channel header (banner, avatar, name/subs, subscribe, bell).
    private View mHeader;
    private LinearLayout mHeaderBody;
    private LinearLayout mHeaderInfoRow;
    private LinearLayout mHeaderActions;
    private ImageView mBanner;
    private ImageView mAvatar;
    private TextView mHeaderName;
    private TextView mHeaderSubs;
    private MaterialButton mSubscribeButton;
    private ImageButton mBellButton;
    private boolean mHeaderEnabled;
    private String mHeaderKey;
    private String mHeaderNameText;
    private String mCardAvatarUrl;
    private String mCardSubsText;
    private String mCardBannerUrl;
    private long mLastUploadMs;
    private String mHeaderInfoChannelId;
    private boolean mHeaderInfoRequested;
    private boolean mHeaderActionsInline;
    private boolean mMetadataRequested;
    private boolean mMetadataLoaded;
    private boolean mHeaderSubscribed;
    private String mMetadataChannelId;
    private String mMetadataAvatarUrl;
    private String mMetadataSubscriberCount;
    private List<NotificationState> mNotificationStates;
    private int mSelectedNotificationIndex = -1;

    private MobileMiniPlayerController mMiniPlayer;
    private boolean mAnimateMiniFromPlayer;
    private SwipeRefreshLayout mSwipe;
    /** First page failed / came back empty (see {@link #showLoadFailure}). */
    private PageLoadState mLoadState;
    /** "Couldn't load more" row under the section whose next page failed. */
    private LoadMoreFailureAdapter mLoadMoreFooter;
    /** Section whose next page failed; its scroll-end paging is suspended until Try again. */
    private int mLoadMoreFailedSectionId = -1;
    /** Section the last next-page request was made for (a failure is reported without it). */
    private int mPagingSectionId = -1;
    /** Pull-to-refresh: re-select this tab when a section with this title comes back. */
    private String mRestoreSectionTitle;

    /** Sections in delivery order; iteration order == tab order. */
    private final Map<Integer, Section> mSections = new LinkedHashMap<>();
    /** NEWTUBE(shorts): sections arrived but the Shorts filter left nothing of them (#63). */
    private boolean mShortsEmptied;
    /** Group id of the section shown in the grid (its tab is selected). */
    private int mActiveSectionId = -1;
    private int mLastPaginationTriggerCount = -1;
    /** Guards against the tab-selected listener reacting to programmatic tab sync. */
    private boolean mSuppressTabCallback;
    /** NEWTUBE(shorts): onDestroy has begun - the presenter's teardown must not page on. */
    private boolean mTornDown;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_mobile_channel);

        registerBackHandler(this::handleBack);

        bindViews();
        mMiniPlayer = new MobileMiniPlayerController(this);
        mAnimateMiniFromPlayer = MiniPlayerBridge.completePendingNavigation();
        if (mAnimateMiniFromPlayer) {
            // The live card supplies the spatial transition from the watch page; suppress the
            // channel window's generic alpha so the two motions do not stack.
            overridePendingTransition(0, 0);
        }
        setupGrid();
        setupTabs();
        setupSwipeRefresh();

        mBackButton.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        mHeaderEnabled = MeTubePrefs.instance(this).isChannelHeaderEnhanced();
        if (mHeader != null) {
            mHeader.setVisibility(mHeaderEnabled ? View.VISIBLE : View.GONE);
        }
        mSubscribeButton.setOnClickListener(v -> onSubscribeClicked());
        mBellButton.setOnClickListener(v -> showNotificationsDialog());

        mPresenter = ChannelPresenter.instance(this);

        applyChannelTitle();

        mPresenter.setView(this);
        mPresenter.onViewInitialized();
    }

    /**
     * Prefer the channel/author name (e.g. "Ibai") over the source item's own title (which, when
     * a channel is opened from a video, is that video's title). Mirrors the TV ChannelFragment
     * header (Helpers.firstNonNull(author, title)). NEWTUBE: a channel opened from a link has no
     * card; keep the default header until {@link #update} names it from the loaded videos.
     */
    private void applyChannelTitle() {
        Video channel = mPresenter != null ? mPresenter.getChannel() : null;
        String name = channel != null ? Helpers.firstNonNull(channel.getAuthor(), channel.getTitle()) : null;
        mTitleFromCard = name != null;
        mHeaderNameText = name != null ? name : getString(R.string.header_channels);
        mTitleView.setText(mHeaderNameText);

        if (!mHeaderEnabled) {
            return;
        }

        String key = headerKey();
        if (!Helpers.equals(mHeaderKey, key)) {
            mHeaderKey = key;
            resetHeaderMetadata();
        }
        // bgImageUrl is the newest video's thumbnail, not the channel banner. Leave it alone
        // and let ChannelHeaderFetcher load the real banner from the channel page.
        mCardAvatarUrl = channel != null ? channel.getCardImageUrl() : null;
        mCardSubsText = channel != null
                ? DisplayText.fixMillions(Helpers.firstNonNull(channel.subscriberCount,
                        Helpers.toString(channel.getSecondTitle()))) : null;
        applyBanner();
        applyAvatar();
        refreshHeader();
        maybeLoadChannelInfo();
    }

    /** NEWTUBE: name a link-opened channel once its first videos arrive. */
    private void maybeNameFromVideos(@Nullable List<Video> videos) {
        if (mTitleFromCard || videos == null) {
            return;
        }
        List<String> authors = new ArrayList<>();
        for (Video video : videos) {
            if (video != null) {
                authors.add(video.getAuthor());
            }
        }
        String name = ChannelTitle.fromAuthors(authors);
        if (name != null) {
            mTitleFromCard = true;
            mTitleView.setText(name);
            mHeaderNameText = name;
            refreshHeader();
        }
    }

    private void bindViews() {
        mGrid = findViewById(R.id.mobile_channel_grid);
        // NEWTUBE(mini-inset): the last row can scroll clear of the docked mini-player card.
        com.newtube.mobile.ui.playback.MiniPlayerListInset.attach(findViewById(R.id.mobile_mini_player), mGrid);
        mTabs = findViewById(R.id.mobile_channel_tabs);
        mProgressBar = findViewById(R.id.mobile_channel_progress);
        mTitleView = findViewById(R.id.mobile_channel_title);
        mBackButton = findViewById(R.id.mobile_channel_back);
        mSwipe = findViewById(R.id.mobile_channel_swipe);
        mLoadState = new PageLoadState(findViewById(R.id.mobile_page_load_state), this::retryFirstPage);

        mHeader = findViewById(R.id.mobile_channel_header);
        mHeaderBody = findViewById(R.id.mobile_channel_header_body);
        mHeaderInfoRow = findViewById(R.id.mobile_channel_header_info_row);
        mHeaderActions = findViewById(R.id.mobile_channel_header_actions);
        mBanner = findViewById(R.id.mobile_channel_banner);
        mAvatar = findViewById(R.id.mobile_channel_avatar);
        mHeaderName = findViewById(R.id.mobile_channel_header_name);
        mHeaderSubs = findViewById(R.id.mobile_channel_header_subs);
        mSubscribeButton = findViewById(R.id.mobile_channel_subscribe);
        mBellButton = findViewById(R.id.mobile_channel_bell);
        mHeaderBody.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) {
                postHeaderActionsLayout(false);
            }
        });
    }

    // ---------------------------------------------------------------------------------
    // MeTube(fork, issue #188): channel header
    // ---------------------------------------------------------------------------------

    private String headerKey() {
        String id = mPresenter != null ? mPresenter.getChannelId() : null;
        String name = mHeaderNameText != null ? mHeaderNameText : "";
        return (id != null ? id : "") + "|" + name;
    }

    private void resetHeaderMetadata() {
        mMetadataRequested = false;
        mMetadataLoaded = false;
        mHeaderSubscribed = false;
        mMetadataChannelId = null;
        mMetadataAvatarUrl = null;
        mMetadataSubscriberCount = null;
        mNotificationStates = null;
        mSelectedNotificationIndex = -1;
        mCardBannerUrl = null;
        mLastUploadMs = 0;
        mHeaderInfoChannelId = null;
        mHeaderInfoRequested = false;
    }

    private String resolveChannelId() {
        String presenterId = mPresenter != null ? mPresenter.getChannelId() : null;
        return Helpers.firstNonNull(mMetadataChannelId, presenterId);
    }

    private String headerName() {
        return mHeaderNameText != null ? mHeaderNameText : getString(R.string.header_channels);
    }

    private String headerSubsText() {
        return DisplayText.fixMillions(Helpers.firstNonNull(mMetadataSubscriberCount, mCardSubsText));
    }

    private void maybeLoadChannelInfo() {
        if (!mHeaderEnabled) {
            return;
        }
        final String id = resolveChannelId();
        if (TextUtils.isEmpty(id) || id.length() < 10) {
            return;
        }
        if (mHeaderInfoRequested && Helpers.equals(id, mHeaderInfoChannelId)) {
            return;
        }
        mHeaderInfoRequested = true;
        mHeaderInfoChannelId = id;
        ChannelHeaderFetcher.fetch(this, id, info -> {
            if (info == null || isFinishing() || isDestroyed()) {
                return;
            }
            runOnUiThread(() -> {
                if (!Helpers.equals(id, resolveChannelId())
                        && !Helpers.equals(id, mHeaderInfoChannelId)) {
                    return;
                }
                boolean changed = false;
                if (!TextUtils.isEmpty(info.bannerUrl)
                        && !info.bannerUrl.equals(mCardBannerUrl)) {
                    mCardBannerUrl = info.bannerUrl;
                    changed = true;
                }
                if (info.lastUploadMs > 0 && info.lastUploadMs != mLastUploadMs) {
                    mLastUploadMs = info.lastUploadMs;
                    changed = true;
                }
                if (changed) {
                    applyBanner();
                    refreshHeader();
                }
            });
        });
    }

    @Nullable
    private String lastUploadRelative() {
        if (mLastUploadMs <= 0) {
            return null;
        }
        long delta = Math.max(0, System.currentTimeMillis() - mLastUploadMs);
        long minutes = delta / 60_000L;
        if (minutes < 1) {
            return getString(R.string.mobile_channel_time_just_now);
        }
        if (minutes < 60) {
            int value = (int) minutes;
            return getResources().getQuantityString(R.plurals.mobile_channel_minutes_ago, value, value);
        }
        long hours = minutes / 60;
        if (hours < 24) {
            int value = (int) hours;
            return getResources().getQuantityString(R.plurals.mobile_channel_hours_ago, value, value);
        }
        long days = hours / 24;
        if (days < 7) {
            int value = (int) days;
            return getResources().getQuantityString(R.plurals.mobile_channel_days_ago, value, value);
        }
        if (days < 30) {
            int value = (int) (days / 7);
            return getResources().getQuantityString(R.plurals.mobile_channel_weeks_ago, value, value);
        }
        if (days < 365) {
            int value = (int) (days / 30);
            return getResources().getQuantityString(R.plurals.mobile_channel_months_ago, value, value);
        }
        int years = (int) (days / 365);
        return getResources().getQuantityString(R.plurals.mobile_channel_years_ago, years, years);
    }

    private String headerMetaText() {
        String subs = headerSubsText();
        String lastUpload = lastUploadRelative();
        if (!TextUtils.isEmpty(lastUpload)) {
            lastUpload = getString(R.string.mobile_channel_last_upload, lastUpload);
        }
        if (!TextUtils.isEmpty(subs) && !TextUtils.isEmpty(lastUpload)) {
            return subs + " \u2022 " + lastUpload;
        }
        if (!TextUtils.isEmpty(subs)) {
            return subs;
        }
        return lastUpload;
    }

    private Video buildHeaderChannel() {
        String name = headerName();
        String id = resolveChannelId();
        Video channel = new Video();
        channel.title = name;
        channel.author = name;
        channel.channelId = Helpers.firstNonNull(id, name);
        channel.cardImageUrl = Helpers.firstNonNull(mMetadataAvatarUrl, mCardAvatarUrl);
        channel.bgImageUrl = mCardBannerUrl;
        channel.subscriberCount = headerSubsText();
        channel.itemType = MediaItem.TYPE_CHANNEL;
        return channel;
    }

    private boolean isHeaderSubscribed() {
        if (MediaServiceManager.instance().isGuestMode()) {
            return GuestLibrary.instance().isFollowing(buildHeaderChannel());
        }
        return mHeaderSubscribed;
    }

    private void applyBanner() {
        if (mBanner == null) {
            return;
        }
        if (TextUtils.isEmpty(mCardBannerUrl)) {
            Glide.with(this).clear(mBanner);
            mBanner.setImageDrawable(null);
            mBanner.setBackgroundResource(R.drawable.bg_channel_banner_placeholder);
            return;
        }
        Glide.with(this)
                .load(mCardBannerUrl)
                .centerCrop()
                .placeholder(R.drawable.bg_channel_banner_placeholder)
                .error(R.drawable.bg_channel_banner_placeholder)
                .into(mBanner);
    }

    private void applyAvatar() {
        if (mAvatar == null) {
            return;
        }
        String url = Helpers.firstNonNull(mMetadataAvatarUrl, mCardAvatarUrl);
        if (TextUtils.isEmpty(url)) {
            Glide.with(this).clear(mAvatar);
            mAvatar.setImageResource(R.drawable.ic_watch_channel_placeholder);
            return;
        }
        Glide.with(this)
                .load(url)
                .circleCrop()
                .placeholder(R.drawable.ic_watch_channel_placeholder)
                .error(R.drawable.ic_watch_channel_placeholder)
                .into(mAvatar);
    }

    private void refreshHeader() {
        if (!mHeaderEnabled || mHeader == null) {
            return;
        }
        mHeader.setVisibility(View.VISIBLE);
        mHeaderName.setText(headerName());
        String subs = headerMetaText();
        if (TextUtils.isEmpty(subs)) {
            mHeaderSubs.setVisibility(View.GONE);
        } else {
            mHeaderSubs.setText(subs);
            mHeaderSubs.setVisibility(View.VISIBLE);
        }

        boolean guest = MediaServiceManager.instance().isGuestMode();
        boolean subscribed = isHeaderSubscribed();
        mSubscribeButton.setText(guest
                ? (subscribed ? R.string.mobile_watch_following : R.string.mobile_watch_follow)
                : (subscribed ? R.string.mobile_watch_subscribed : R.string.mobile_watch_subscribe));
        mSubscribeButton.setBackgroundTintList(ColorStateList.valueOf(getColor(
                subscribed ? R.color.mobile_color_subscribed_button : R.color.mobile_color_inverse_surface)));
        mSubscribeButton.setTextColor(getColor(
                subscribed ? R.color.mobile_color_on_surface : R.color.mobile_color_on_inverse_surface));

        boolean showBell = !guest && subscribed && mNotificationStates != null && !mNotificationStates.isEmpty();
        mBellButton.setVisibility(showBell ? View.VISIBLE : View.GONE);
        if (showBell) {
            boolean alertsOff = mSelectedNotificationIndex >= 0
                    && mSelectedNotificationIndex == mNotificationStates.size() - 1;
            mBellButton.setImageResource(alertsOff ? R.drawable.ic_mobile_bell_off : R.drawable.ic_mobile_bell);
        }
        postHeaderActionsLayout(true);
    }

    private void postHeaderActionsLayout(boolean force) {
        if (mHeaderBody == null) {
            return;
        }
        final boolean forceLayout = force;
        mHeaderBody.post(() -> applyHeaderActionsLayout(forceLayout));
    }

    /**
     * Put Subscribe/bell beside the channel text when there is room (tablets/landscape), or as a
     * full-width, taller row underneath on narrow phones. Decided from the measured width rather
     * than the name length so a long channel name can never squeeze the buttons off screen.
     */
    private void applyHeaderActionsLayout(boolean force) {
        if (mHeaderBody == null || mHeaderInfoRow == null || mHeaderActions == null
                || mSubscribeButton == null || mBellButton == null) {
            return;
        }
        int width = mHeaderBody.getWidth();
        if (width <= 0) {
            return;
        }
        int density = Math.round(getResources().getDisplayMetrics().density);
        int padding = mHeaderBody.getPaddingLeft() + mHeaderBody.getPaddingRight();
        int avatar = mAvatar != null && mAvatar.getWidth() > 0 ? mAvatar.getWidth()
                : getResources().getDimensionPixelSize(R.dimen.mobile_channel_header_avatar);
        CharSequence label = mSubscribeButton.getText() != null ? mSubscribeButton.getText() : "";
        int actionsWidth = (int) Math.ceil(mSubscribeButton.getPaint().measureText(label.toString()))
                + 44 * density;
        if (mBellButton.getVisibility() == View.VISIBLE) {
            actionsWidth += 56 * density;
        }
        int gap = 8 * density;
        int minTextWidth = 168 * density;
        boolean inline = width - padding - avatar - gap - actionsWidth - gap >= minTextWidth;
        if (!force && inline == mHeaderActionsInline && mHeaderActions.getParent() != null) {
            return;
        }
        mHeaderActionsInline = inline;
        if (mHeaderActions.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) mHeaderActions.getParent()).removeView(mHeaderActions);
        }
        if (inline) {
            mHeaderInfoRow.addView(mHeaderActions);
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actionsLp.setMarginStart(gap);
            mHeaderActions.setLayoutParams(actionsLp);
            mHeaderActions.setOrientation(LinearLayout.HORIZONTAL);
            mHeaderActions.setGravity(android.view.Gravity.CENTER_VERTICAL);
            mHeaderActions.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mSubscribeButton.setLayoutParams(subLp);
            mSubscribeButton.setMinHeight(40 * density);
            mSubscribeButton.setMinWidth(0);
            mSubscribeButton.setPadding(16 * density, 0, 16 * density, 0);
        } else {
            mHeaderBody.addView(mHeaderActions);
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actionsLp.topMargin = 8 * density;
            mHeaderActions.setLayoutParams(actionsLp);
            mHeaderActions.setOrientation(LinearLayout.HORIZONTAL);
            mHeaderActions.setGravity(android.view.Gravity.CENTER_VERTICAL);
            mHeaderActions.setPadding(0, 0, 0, 0);
            boolean bellVisible = mBellButton.getVisibility() == View.VISIBLE;
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, bellVisible ? 1f : 0f);
            if (!bellVisible) {
                subLp.width = LinearLayout.LayoutParams.MATCH_PARENT;
                subLp.weight = 0f;
            }
            mSubscribeButton.setLayoutParams(subLp);
            mSubscribeButton.setMinHeight(48 * density);
            mSubscribeButton.setMinWidth(0);
            mSubscribeButton.setPadding(16 * density, 4 * density, 16 * density, 4 * density);
        }
        mHeaderActions.requestLayout();
        mHeaderBody.requestLayout();
    }

    private void maybeLoadHeaderMetadata(@Nullable List<Video> videos) {
        if (!mHeaderEnabled || mMetadataRequested || videos == null) {
            return;
        }
        Video first = null;
        for (Video video : videos) {
            if (video != null && !TextUtils.isEmpty(video.videoId)) {
                first = video;
                break;
            }
        }
        if (first == null) {
            return;
        }
        mMetadataRequested = true;
        final String requestKey = mHeaderKey;
        final Video source = first;
        MediaServiceManager.instance().loadMetadata(source, metadata -> {
            if (metadata == null) {
                return;
            }
            runOnUiThread(() -> {
                if (!Helpers.equals(mHeaderKey, requestKey)) {
                    return;
                }
                mMetadataLoaded = true;
                mMetadataChannelId = metadata.getChannelId();
                mMetadataAvatarUrl = metadata.getAuthorImageUrl();
                mMetadataSubscriberCount = DisplayText.fixMillions(metadata.getSubscriberCount());
                mHeaderSubscribed = metadata.isSubscribed();
                mNotificationStates = metadata.getNotificationStates();
                mSelectedNotificationIndex = -1;
                if (mNotificationStates != null) {
                    for (int i = 0; i < mNotificationStates.size(); i++) {
                        if (mNotificationStates.get(i).isSelected()) {
                            mSelectedNotificationIndex = i;
                            break;
                        }
                    }
                }
                if (!mTitleFromCard && !TextUtils.isEmpty(metadata.getAuthor())) {
                    mTitleFromCard = true;
                    mHeaderNameText = metadata.getAuthor();
                    mTitleView.setText(mHeaderNameText);
                }
                applyAvatar();
                refreshHeader();
                maybeLoadChannelInfo();
            });
        });
    }

    private void onSubscribeClicked() {
        String channelId = resolveChannelId();
        if (TextUtils.isEmpty(channelId)) {
            MobileSnackbar.show(this, R.string.wait_data_loading);
            return;
        }
        final boolean subscribe = !isHeaderSubscribed();
        final String name = headerName();

        if (MediaServiceManager.instance().isGuestMode()) {
            Video channel = buildHeaderChannel();
            GuestLibrary.instance().setFollowing(channel, subscribe);
            mHeaderSubscribed = subscribe;
            refreshHeader();
            WatchActionFeedback.confirmSubscription(this, subscribe, name, this::onSubscribeClicked);
            return;
        }

        MediaItemService service = YouTubeServiceManager.instance().getMediaItemService();
        Observable<Void> action = subscribe
                ? service.subscribeObserve(channelId) : service.unsubscribeObserve(channelId);
        RxHelper.execute(action, error -> runOnUiThread(() -> {
            String message = error.getLocalizedMessage() != null
                    ? error.getLocalizedMessage() : getString(R.string.mobile_rating_not_saved);
            MobileSnackbar.show(this, message, null, null);
        }));
        mHeaderSubscribed = subscribe;
        refreshHeader();
        WatchActionFeedback.confirmSubscription(this, subscribe, name, this::onSubscribeClicked);
    }

    private void showNotificationsDialog() {
        if (mNotificationStates == null || mNotificationStates.isEmpty()) {
            return;
        }
        int size = mNotificationStates.size();
        CharSequence[] titles = new CharSequence[size];
        for (int i = 0; i < size; i++) {
            titles[i] = mNotificationStates.get(i).getTitle();
        }
        new MaterialAlertDialogBuilder(this, R.style.MobileAlertDialog)
                .setTitle(R.string.header_notifications)
                .setSingleChoiceItems(titles, mSelectedNotificationIndex, (dialog, which) -> {
                    NotificationState state = mNotificationStates.get(which);
                    MediaServiceManager.instance().setNotificationState(state, error -> runOnUiThread(() -> {
                        String message = error.getLocalizedMessage() != null
                                ? error.getLocalizedMessage() : getString(R.string.mobile_rating_not_saved);
                        MobileSnackbar.show(this, message, null, null);
                    }));
                    mSelectedNotificationIndex = which;
                    mHeaderSubscribed = true;
                    refreshHeader();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void setupGrid() {
        mLayoutManager = new GridLayoutManager(this, computeSpanCount());
        mAdapter = new VideoCardAdapter(this::onVideoClicked, this::onVideoLongClicked);
        mLoadMoreFooter = new LoadMoreFailureAdapter(this::retryLoadMore);

        // Channel rows (rare here) span the whole grid width in multi-column layouts, and so does
        // the "Couldn't load more" row after the cards.
        mLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return position >= mAdapter.getItemCount() || mAdapter.isFullSpan(position)
                        ? mLayoutManager.getSpanCount() : 1;
            }
        });

        mGrid.setHasFixedSize(true);
        mGrid.setItemViewCacheSize(8);
        mGrid.setLayoutManager(mLayoutManager);
        // Cards first, so grid positions below the footer are card positions.
        mGrid.setAdapter(new ConcatAdapter(mAdapter, mLoadMoreFooter));
        // Next cards' thumbnails decoded before they scroll in (no grey card + fade on a fling).
        com.newtube.mobile.ui.common.FeedThumbnailPreloader.attach(mGrid, mAdapter);
        mGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                // dy == 0: a layout pass changed the visible range, not the user.
                maybeTriggerPagination(dy != 0);
            }
        });
    }

    private void setupTabs() {
        mTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (mSuppressTabCallback || !(tab.getTag() instanceof Integer)) {
                    return;
                }
                mActiveSectionId = (Integer) tab.getTag();
                mRestoreSectionTitle = null; // the user picked a tab; a refresh must not undo it
                showActiveSection(true);
                Section picked = mSections.get(mActiveSectionId);
                if (picked != null) {
                    picked.topUp.onUserAction(); // NEWTUBE(shorts)
                    picked.topUp.onShown();
                    topUpActiveIfShort();
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) { }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                mGrid.scrollToPosition(0);
            }
        });
    }

    private void onVideoClicked(Video video) {
        if (mPresenter != null) {
            mPresenter.onVideoItemClicked(video);
        }
    }

    private boolean onVideoLongClicked(Video video) {
        if (mPresenter == null) {
            return false;
        }

        mPresenter.onVideoItemLongClicked(video);
        return true;
    }

    private void setupSwipeRefresh() {
        mSwipe.setColorSchemeColors(getResources().getColor(R.color.mobile_color_on_surface));
        mSwipe.setProgressBackgroundColorSchemeColor(com.newtube.mobile.ui.common.ThemeMode.color(this, R.attr.newtubeColorSurface));
        mSwipe.setOnRefreshListener(() -> {
            boolean hasContent = hasContent();
            Section active = mSections.get(mActiveSectionId);
            // The refresh rebuilds the tabs; land back on the one being read.
            mRestoreSectionTitle = hasContent && active != null ? active.title : null;

            if (mPresenter == null || !mPresenter.reload(hasContent)) {
                mSwipe.setRefreshing(false);
            }
        });
    }

    /** Failure state's Try again: the same first load, from a blank page. */
    private void retryFirstPage() {
        if (mPresenter != null) {
            mPresenter.reload(false);
        }
    }

    /** Footer's Try again: re-ask for the page that failed (its continuation key is unchanged). */
    private void retryLoadMore() {
        mLoadMoreFailedSectionId = -1;
        syncLoadMoreFooter();

        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (anchor == null || mPresenter == null) {
            return;
        }

        mPagingSectionId = active.id;
        mLastPaginationTriggerCount = mAdapter.getItemCount();
        mPresenter.onScrollEnd(anchor);
    }

    /** The footer belongs to the section whose page failed; other tabs page normally. */
    private void syncLoadMoreFooter() {
        mLoadMoreFooter.setFailed(mLoadMoreFailedSectionId != -1 && mLoadMoreFailedSectionId == mActiveSectionId);
    }

    private boolean hasContent() {
        for (Section section : mSections.values()) {
            if (!section.videos.isEmpty()) {
                return true;
            }
        }

        return false;
    }

    private void hideLoadState() {
        mLoadState.hide();
        mGrid.setVisibility(View.VISIBLE);
    }

    private void maybeTriggerPagination(boolean userScroll) {
        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (active == null || active.videos.isEmpty() || anchor == null || mPresenter == null) {
            return;
        }

        // Its next page failed: wait for Try again instead of re-firing on every scroll frame.
        if (mLoadMoreFailedSectionId == active.id) {
            return;
        }

        int lastVisible = mLayoutManager.findLastVisibleItemPosition();
        int itemCount = mAdapter.getItemCount();

        if (lastVisible == RecyclerView.NO_POSITION || itemCount == 0) {
            return;
        }

        if (lastVisible >= itemCount - SCROLL_END_THRESHOLD_ITEMS && itemCount != mLastPaginationTriggerCount) {
            if (userScroll) {
                active.topUp.onUserAction(); // NEWTUBE(shorts): the user asked for more
            } else if (!active.topUp.takeAutomatic(hasMore(anchor))) {
                return; // a layout pass, not the user: only within the top-up budget
            }
            mLastPaginationTriggerCount = itemCount;
            mPagingSectionId = active.id;
            // Continues the ACTIVE section; the continuation arrives as an ACTION_APPEND
            // VideoGroup with the same id and merges back into it.
            mPresenter.onScrollEnd(anchor);
        }
    }

    /** The video the section's next page continues from: the last of its group, Shorts included. */
    private static Video anchorOf(Section section) {
        List<Video> raw = section.group != null ? section.group.getVideos() : null;
        if (raw != null && !raw.isEmpty()) {
            return raw.get(raw.size() - 1);
        }
        return section.videos.isEmpty() ? null : section.videos.get(section.videos.size() - 1);
    }

    private static boolean hasMore(Video anchor) {
        return anchor != null && anchor.getGroup() != null && anchor.getGroup().getNextPageKey() != null;
    }

    /**
     * NEWTUBE(shorts): with its Shorts dropped the tab on screen may be too short to scroll, and
     * then nothing would ever ask for its next page: fetch it now, within the tab's
     * {@link FilteredPageTopUp} budget - only right after one of its pages landed (not after a
     * cancel or a failure) or when its tab is picked. Returns whether a page was asked for.
     */
    private boolean topUpActiveIfShort() {
        Section active = mSections.get(mActiveSectionId);
        Video anchor = active != null ? anchorOf(active) : null;
        if (active == null || anchor == null || mPresenter == null || mTornDown || isFinishing()
                || isDestroyed() || mLoadMoreFailedSectionId == active.id) {
            return false;
        }
        if (!active.topUp.take(active.videos.size(), hasMore(anchor))) {
            return false;
        }
        mPagingSectionId = active.id;
        com.liskovsoft.smartyoutubetv2.common.misc.NetPath.log("channel-topup section=" + active.id
                + " page=" + active.topUp.pages() + " items=" + active.videos.size());
        mPresenter.onScrollEnd(anchor);
        return true;
    }

    private int computeSpanCount() {
        return com.newtube.mobile.ui.common.MobileGrid.computeSpanCount(this);
    }

    /** Sync the TabLayout with the current sections (delivery order), keeping the selection. */
    private void rebuildTabs() {
        mSuppressTabCallback = true;

        // Add missing tabs / fix titles in place; section order only ever grows by append.
        int index = 0;
        for (Section section : mSections.values()) {
            String title = section.title != null && !section.title.isEmpty() ? section.title
                    : getString(ChannelTabShortcuts.isShortcutRow(section.videos) // NEWTUBE(#63)
                            ? R.string.mobile_channel_tab_more : R.string.mobile_channel_tab_videos);

            TabLayout.Tab tab = index < mTabs.getTabCount() ? mTabs.getTabAt(index) : null;
            if (tab == null) {
                tab = mTabs.newTab();
                mTabs.addTab(tab, false);
            }
            if (!(tab.getTag() instanceof Integer) || (Integer) tab.getTag() != section.id) {
                tab.setTag(section.id);
            }
            if (!title.contentEquals(tab.getText() != null ? tab.getText() : "")) {
                tab.setText(title);
            }

            if (section.id == mActiveSectionId && !tab.isSelected()) {
                tab.select();
            }
            index++;
        }
        while (mTabs.getTabCount() > mSections.size()) {
            mTabs.removeTabAt(mTabs.getTabCount() - 1);
        }

        // Tab bar only earns its space with 2+ sections; a single section shows as a plain feed.
        mTabs.setVisibility(mSections.size() > 1 ? View.VISIBLE : View.GONE);

        mSuppressTabCallback = false;
    }

    /** Push the active section's videos into the grid. */
    private void showActiveSection(boolean scrollToTop) {
        Section active = mSections.get(mActiveSectionId);
        mLastPaginationTriggerCount = -1;
        syncLoadMoreFooter();
        mAdapter.submitList(active != null ? new ArrayList<>(active.videos) : new ArrayList<>());
        if (scrollToTop) {
            mGrid.scrollToPosition(0);
        }
    }

    // ---------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();

        // REORDER_TO_FRONT may reuse an existing channel Activity, bypassing onCreate entirely.
        // Complete a watch-page channel handoff here as well so that path still becomes mini mode.
        if (MiniPlayerBridge.completePendingNavigation()) {
            mAnimateMiniFromPlayer = true;
            overridePendingTransition(0, 0);
        }

        if (mPresenter != null) {
            mPresenter.onViewResumed();
        }
        // Last-resumed host wins: a video opened from this channel minimizes back onto it.
        MiniPlayerBridge.registerMiniHost(this);
        if (mMiniPlayer != null) {
            mMiniPlayer.sync(mAnimateMiniFromPlayer);
            mAnimateMiniFromPlayer = false;
        }
    }

    @Override
    public boolean prepareMiniPlayerForHandoff(Runnable onDrawn) {
        return mMiniPlayer != null && mMiniPlayer.prepareForHandoff(onDrawn);
    }

    @Override
    public Class<?> getMiniHostViewClass() {
        return ChannelView.class;
    }

    @Override
    public int getMiniCardBottomOffsetPx() {
        // Overlay card (mobile_mini_player_overlay.xml) sits flush at the content bottom.
        return 0;
    }

    @Override
    protected void onPause() {
        // NEWTUBE(motion): a docked card stays up frozen until the player covers it.
        if (mMiniPlayer != null) {
            mMiniPlayer.onHostPause();
        }
        super.onPause();

        if (mPresenter != null) {
            mPresenter.onViewPaused();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mMiniPlayer != null) {
            mMiniPlayer.onHostStop();
        }
    }

    @Override
    protected void onDestroy() {
        MiniPlayerBridge.unregisterMiniHost(this);
        mTornDown = true;

        if (mPresenter != null && mPresenter.getView() == this) {
            mPresenter.onViewDestroyed();
        }

        super.onDestroy();
    }

    private void handleBack() {
        if (mPresenter != null && mPresenter.getView() == this) {
            mPresenter.onFinish();
        }

        finish();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        if (mLayoutManager != null) {
            mLayoutManager.setSpanCount(
                    com.newtube.mobile.ui.common.MobileGrid.computeSpanCount(newConfig));
        }
    }

    // ---------------------------------------------------------------------------------
    // ChannelView
    // ---------------------------------------------------------------------------------

    @Override
    public void update(VideoGroup group) {
        if (group == null) {
            return;
        }

        runOnUiThread(() -> {
            int id = group.getId();
            Section section = mSections.get(id);
            boolean isNewSection = section == null;
            List<Video> shown = ShortsFilter.withoutShorts(group.getVideos()); // NEWTUBE(shorts)
            boolean content = group.getAction() != VideoGroup.ACTION_REMOVE && group.getAction() != VideoGroup.ACTION_SYNC;
            int shortsDropped = (group.getVideos() != null ? group.getVideos().size() : 0)
                    - (shown != null ? shown.size() : 0);
            mShortsEmptied |= content && shortsDropped > 0;
            // ...and no Shorts tab: the channel's Shorts section (emptied here, or already by the
            // service under a stored "Hide shorts from a channel") never becomes a tab. Any other
            // section keeps its tab while it has more to load, even if this page was all Shorts
            // (its last Short is the next page's anchor); one with nothing now and nothing more to
            // load, or nothing to continue from, is left out.
            if (isNewSection && content && (shown == null || shown.isEmpty())
                    && (ShortsFilter.isShortsSection(group.getTitle(), getString(R.string.header_shorts), group.getVideos())
                        || group.getNextPageKey() == null || group.isEmpty())) {
                return;
            }

            if (content) {
                maybeNameFromVideos(group.getVideos());
            }

            switch (group.getAction()) {
                case VideoGroup.ACTION_REPLACE:
                    section = new Section(id, group.getTitle());
                    section.videos.addAll(shown);
                    mSections.put(id, section);
                    break;
                case VideoGroup.ACTION_REMOVE:
                    if (section != null) {
                        section.videos.removeAll(group.getVideos());
                    }
                    break;
                case VideoGroup.ACTION_SYNC:
                    if (section != null) {
                        syncVideos(section, group.getVideos());
                    }
                    // NEWTUBE(#45): a SYNC item was mutated in place (Original titles, DeArrow),
                    // so submitList() sees the same objects and never rebinds - rebind it here.
                    mAdapter.refreshItems(group.getVideos());
                    break;
                case VideoGroup.ACTION_PREPEND:
                    if (section == null) {
                        section = new Section(id, group.getTitle());
                        mSections.put(id, section);
                    }
                    section.videos.addAll(0, shown);
                    break;
                case VideoGroup.ACTION_APPEND:
                default:
                    if (section == null) {
                        section = new Section(id, group.getTitle());
                        mSections.put(id, section);
                    } else if ((section.title == null || section.title.isEmpty()) && group.getTitle() != null) {
                        section.title = group.getTitle();
                    }
                    appendNew(section, shown);
                    break;
            }

            if (content && section != null) {
                section.group = group; // NEWTUBE(shorts): the next page's anchor
                section.topUp.onPageLanded(shortsDropped);
                if (mHeaderEnabled && !mMetadataRequested) {
                    maybeLoadHeaderMetadata(shown);
                }
            }

            // A SYNC/REMOVE for an unknown section (e.g. the just-watched video's position
            // sync arriving on resume before any section loaded) must not touch the map —
            // guard the empty case or iterator().next() throws.
            if (mSections.isEmpty()) {
                return;
            }

            // Pull-to-refresh rebuilt the sections: the tab that was being read wins again.
            if (isNewSection && mRestoreSectionTitle != null && mSections.containsKey(id)
                    && mRestoreSectionTitle.equals(mSections.get(id).title)) {
                mActiveSectionId = id;
                mRestoreSectionTitle = null;
            }

            // First section to arrive becomes the visible one.
            if (mActiveSectionId == -1 || !mSections.containsKey(mActiveSectionId)) {
                mActiveSectionId = mSections.keySet().iterator().next();
            }

            if (hasContent()) {
                hideLoadState();
            }

            rebuildTabs();

            if (id == mActiveSectionId) {
                showActiveSection(false);
            }
        });
    }

    private void appendNew(Section section, List<Video> videos) {
        for (Video video : videos) {
            if (!section.videos.contains(video)) {
                section.videos.add(video);
            }
        }
    }

    private void syncVideos(Section section, List<Video> videos) {
        for (Video video : videos) {
            int idx = section.videos.indexOf(video);
            if (idx >= 0) {
                section.videos.set(idx, video);
            }
        }
    }

    @Override
    public void setPosition(int index) {
        runOnUiThread(() -> {
            if (index >= 0 && index < mTabs.getTabCount()) {
                TabLayout.Tab tab = mTabs.getTabAt(index);
                if (tab != null) {
                    tab.select(); // routes through the listener -> shows that section
                }
            }
        });
    }

    @Override
    public void clear() {
        runOnUiThread(() -> {
            mSections.clear();
            mShortsEmptied = false;
            mActiveSectionId = -1;
            mLastPaginationTriggerCount = -1;
            mLoadMoreFailedSectionId = -1;
            mPagingSectionId = -1;
            if (!mSwipe.isRefreshing()) {
                mRestoreSectionTitle = null; // only a refresh's own clear carries the tab over
                applyChannelTitle(); // NEWTUBE: another channel opened into this page
            }
            mSuppressTabCallback = true;
            mTabs.removeAllTabs();
            mTabs.setVisibility(View.GONE);
            mSuppressTabCallback = false;
            syncLoadMoreFooter();
            mAdapter.submitList(new ArrayList<>());
            hideLoadState();
        });
    }

    @Override
    public void showProgressBar(boolean show) {
        runOnUiThread(() -> {
            if (!show && topUpActiveIfShort()) {
                return; // NEWTUBE(shorts): another page is on its way - still loading
            }
            // Pull-to-refresh draws its own spinner; don't stack the centered one over it.
            mProgressBar.setVisibility(show && !mSwipe.isRefreshing() ? View.VISIBLE : View.GONE);
            if (!show) {
                mSwipe.setRefreshing(false);
                showEmptyIfShortsLeftNothing();
            }
        });
    }

    /**
     * NEWTUBE(shorts): the page loaded, but the Shorts filter left no card in any tab (a channel of
     * only Shorts, or a Shorts list reached some other way) - the empty state, never a blank page
     * (#63). ShortsFilter drops the tiles that lead to a Shorts list; this is the safety net.
     */
    private void showEmptyIfShortsLeftNothing() {
        if (mShortsEmptied && !hasContent() && !mLoadState.isShowing()) {
            mGrid.setVisibility(View.GONE);
            mLoadState.show(LoadFailure.EMPTY);
        }
    }

    /**
     * NEWTUBE(page-load-errors): the first load put nothing on screen. Rows still on screen (a
     * pull-to-refresh that failed) stay - stale rows beat a full-page error, as on Home - with a
     * snackbar saying the refresh failed. Otherwise the grid gives way to the Home-style empty
     * state with Try again.
     */
    @Override
    public void showLoadFailure(int state) {
        runOnUiThread(() -> {
            mSwipe.setRefreshing(false);
            mProgressBar.setVisibility(View.GONE);
            mRestoreSectionTitle = null;

            if (hasContent()) {
                if (state != LoadFailure.EMPTY) {
                    MobileSnackbar.show(this,
                            state == LoadFailure.NO_CONNECTION
                                    ? R.string.mobile_empty_no_connection : R.string.mobile_refresh_error);
                }
                return;
            }

            mGrid.setVisibility(View.GONE);
            mLoadState.show(state);
        });
    }

    /** NEWTUBE(page-load-errors): a next page failed - footer row with Try again, rows stay. */
    @Override
    public void showLoadMoreFailure() {
        runOnUiThread(() -> {
            mLoadMoreFailedSectionId = mPagingSectionId != -1 ? mPagingSectionId : mActiveSectionId;
            syncLoadMoreFooter();
        });
    }
}
