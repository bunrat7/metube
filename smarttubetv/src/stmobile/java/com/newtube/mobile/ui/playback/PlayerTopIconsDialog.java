package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.prefs.MeTubePrefs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NEWTUBE(player-top-icons): visual drag-and-drop editor for the player's top-right buttons.
 * The dark preview strip shows the icons as they appear over the video; drag an icon left/right to
 * reorder, and the switches below show/hide each button. Changes are persisted immediately and the
 * live player is refreshed through the optional callback.
 */
public final class PlayerTopIconsDialog {
    private static final String[] ICON_IDS = {
            MeTubePrefs.TOP_ICON_SLEEP,
            MeTubePrefs.TOP_ICON_SUBTITLES,
            MeTubePrefs.TOP_ICON_CAST,
            MeTubePrefs.TOP_ICON_MORE
    };

    private PlayerTopIconsDialog() {
    }

    public static void show(Context context, @Nullable Runnable onChanged) {
        float density = context.getResources().getDisplayMetrics().density;
        MeTubePrefs prefs = MeTubePrefs.instance(context);
        Map<String, SwitchMaterial> switches = new LinkedHashMap<>();

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(density, 22), dp(density, 8), dp(density, 22), dp(density, 8));

        TextView hint = new TextView(context);
        hint.setText(R.string.mobile_settings_player_top_icons_hint);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setTextColor(context.getColor(R.color.mobile_color_on_surface_secondary));
        hint.setPadding(0, 0, 0, dp(density, 12));
        root.addView(hint);

        // Dark preview strip, like the top of the player over video.
        LinearLayout previewBox = new LinearLayout(context);
        previewBox.setOrientation(LinearLayout.HORIZONTAL);
        previewBox.setGravity(Gravity.CENTER);
        GradientDrawable previewBg = new GradientDrawable();
        previewBg.setColor(0xE60F0F0F);
        previewBg.setCornerRadius(dp(density, 16));
        previewBox.setBackground(previewBg);
        previewBox.setPadding(dp(density, 12), dp(density, 10), dp(density, 12), dp(density, 10));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewBox.setLayoutParams(previewLp);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        previewBox.addView(row);
        root.addView(previewBox);

        TextView dragTip = new TextView(context);
        dragTip.setText(R.string.mobile_settings_player_top_icons_drag);
        dragTip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dragTip.setTextColor(context.getColor(R.color.mobile_color_on_surface_secondary));
        dragTip.setGravity(Gravity.CENTER_HORIZONTAL);
        dragTip.setPadding(0, dp(density, 6), 0, dp(density, 10));
        root.addView(dragTip);

        // Visibility switches.
        for (String id : ICON_IDS) {
            SwitchMaterial sw = new SwitchMaterial(context);
            sw.setText(iconLabelRes(id));
            sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            sw.setTextColor(context.getColor(R.color.mobile_color_on_surface));
            sw.setPadding(0, dp(density, 6), 0, dp(density, 6));
            boolean alwaysOn = MeTubePrefs.TOP_ICON_MORE.equals(id);
            sw.setChecked(alwaysOn || prefs.isPlayerTopIconVisible(id));
            if (alwaysOn) {
                sw.setEnabled(false);
                sw.setText(R.string.mobile_settings_player_top_icons_always);
            } else {
                sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    prefs.setPlayerTopIconVisible(id, isChecked);
                    if (onChanged != null) {
                        onChanged.run();
                    }
                });
            }
            switches.put(id, sw);
            root.addView(sw);
        }

        TextView reset = new TextView(context);
        reset.setText(R.string.mobile_settings_player_top_icons_reset);
        reset.setTextColor(context.getColor(R.color.mobile_color_on_surface));
        reset.setTypeface(Typeface.DEFAULT_BOLD);
        reset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        reset.setGravity(Gravity.CENTER);
        reset.setPadding(0, dp(density, 12), 0, dp(density, 12));
        reset.setBackgroundResource(resolveSelectable(context));
        root.addView(reset);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);

        renderPreviewRow(row, prefs, context, onChanged);

        reset.setOnClickListener(v -> {
            prefs.setPlayerTopIconOrder(defaultOrder());
            for (String id : ICON_IDS) {
                prefs.setPlayerTopIconVisible(id, !MeTubePrefs.TOP_ICON_CAST.equals(id));
            }
            for (Map.Entry<String, SwitchMaterial> entry : switches.entrySet()) {
                boolean alwaysOn = MeTubePrefs.TOP_ICON_MORE.equals(entry.getKey());
                entry.getValue().setChecked(alwaysOn || prefs.isPlayerTopIconVisible(entry.getKey()));
            }
            renderPreviewRow(row, prefs, context, onChanged);
            if (onChanged != null) {
                onChanged.run();
            }
        });

        new MaterialAlertDialogBuilder(context, R.style.MobileAlertDialog)
                .setTitle(R.string.mobile_settings_player_top_icons)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static List<String> defaultOrder() {
        List<String> defaults = new ArrayList<>();
        for (String id : ICON_IDS) {
            defaults.add(id);
        }
        return defaults;
    }

    private static void renderPreviewRow(LinearLayout row, MeTubePrefs prefs, Context context,
                                         @Nullable Runnable onChanged) {
        row.removeAllViews();
        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        for (String id : prefs.getPlayerTopIconOrder()) {
            row.addView(createIconItem(row, id, prefs, context, touchSlop, onChanged));
        }
    }

    private static View createIconItem(LinearLayout row, String id, MeTubePrefs prefs,
                                       Context context, int touchSlop,
                                       @Nullable Runnable onChanged) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout item = new LinearLayout(context);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setTag(id);
        item.setLayoutParams(new LinearLayout.LayoutParams(dp(density, 68), dp(density, 64)));

        ImageView icon = new ImageView(context);
        icon.setImageResource(iconDrawableRes(id));
        icon.setColorFilter(0xFFFFFFFF);
        int iconSize = dp(density, 27);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        item.addView(icon, iconLp);

        TextView label = new TextView(context);
        label.setText(shortLabelRes(id));
        label.setTextColor(0xCCFFFFFF);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(1);
        item.addView(label);

        final float[] downRawX = new float[1];
        final boolean[] dragging = new boolean[1];
        item.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX[0] = ev.getRawX();
                    dragging[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging[0] && Math.abs(ev.getRawX() - downRawX[0]) > touchSlop) {
                        dragging[0] = true;
                        v.setAlpha(0.65f);
                        v.setElevation(dp(density, 8));
                    }
                    if (dragging[0]) {
                        int count = row.getChildCount();
                        if (count > 1) {
                            int[] loc = new int[2];
                            row.getLocationOnScreen(loc);
                            int childWidth = Math.max(1, row.getChildAt(0).getWidth());
                            int target = (int) ((ev.getRawX() - loc[0]) / childWidth);
                            target = Math.max(0, Math.min(count - 1, target));
                            int current = row.indexOfChild(v);
                            if (target != current) {
                                row.removeView(v);
                                row.addView(v, target);
                                saveRowOrder(row, prefs);
                                if (onChanged != null) {
                                    onChanged.run();
                                }
                            }
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging[0]) {
                        dragging[0] = false;
                        v.setAlpha(1f);
                        v.setElevation(0f);
                    }
                    v.performClick();
                    return true;
                default:
                    return false;
            }
        });
        return item;
    }

    private static void saveRowOrder(LinearLayout row, MeTubePrefs prefs) {
        List<String> order = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) {
            Object tag = row.getChildAt(i).getTag();
            if (tag instanceof String) {
                order.add((String) tag);
            }
        }
        prefs.setPlayerTopIconOrder(order);
    }

    @DrawableRes
    private static int iconDrawableRes(String id) {
        if (MeTubePrefs.TOP_ICON_SLEEP.equals(id)) {
            return R.drawable.ic_player_sleep;
        }
        if (MeTubePrefs.TOP_ICON_SUBTITLES.equals(id)) {
            return R.drawable.ic_player_cc_off;
        }
        if (MeTubePrefs.TOP_ICON_CAST.equals(id)) {
            return R.drawable.ic_mobile_cast;
        }
        return R.drawable.ic_mobile_settings;
    }

    @StringRes
    private static int iconLabelRes(String id) {
        if (MeTubePrefs.TOP_ICON_SLEEP.equals(id)) {
            return R.string.mobile_sleep_title;
        }
        if (MeTubePrefs.TOP_ICON_SUBTITLES.equals(id)) {
            return R.string.mobile_player_subtitles;
        }
        if (MeTubePrefs.TOP_ICON_CAST.equals(id)) {
            return R.string.mobile_cast_button;
        }
        return R.string.mobile_player_settings;
    }

    @StringRes
    private static int shortLabelRes(String id) {
        if (MeTubePrefs.TOP_ICON_SLEEP.equals(id)) {
            return R.string.mobile_settings_player_top_icons_sleep_short;
        }
        if (MeTubePrefs.TOP_ICON_SUBTITLES.equals(id)) {
            return R.string.mobile_player_subtitles;
        }
        if (MeTubePrefs.TOP_ICON_CAST.equals(id)) {
            return R.string.mobile_settings_player_top_icons_cast_short;
        }
        return R.string.mobile_settings_player_top_icons_gear_short;
    }

    private static int resolveSelectable(Context context) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return value.resourceId;
    }

    private static int dp(float density, float value) {
        return Math.round(value * density);
    }
}
