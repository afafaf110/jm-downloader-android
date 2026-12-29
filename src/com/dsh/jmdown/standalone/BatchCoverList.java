package com.dsh.jmdown.standalone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Main-thread editorial gallery list: 68x92dp cover cards with smooth selection transitions. */
final class BatchCoverList extends LinearLayout {
    private static final int CARD_RADIUS_DP = 16;

    private final Map<String, List<CheckBox>> selectors = new LinkedHashMap<>();
    private final Map<String, List<View>> rowCards = new LinkedHashMap<>();
    private final List<View> allRows = new ArrayList<>();
    private final Map<String, Bitmap> thumbnails = new LinkedHashMap<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private boolean syncingChecks;
    private boolean paused;
    private Runnable selectionChanged = () -> {};
    private final Map<String, List<Cover>> covers = new LinkedHashMap<>();

    BatchCoverList(Context context, int text, int muted, int panel, int accent) {
        super(context);
        setOrientation(VERTICAL);
    }

    void bind(List<AlbumBatchPreview.Row> items, Consumer<AlbumInfo> showDetails, Runnable selectionChanged) {
        clear();
        this.selectionChanged = selectionChanged;
        Context ctx = getContext();
        boolean animateItems = !paused && UiKit.animatorsEnabled(ctx);

        for (int index = 0; index < items.size(); index++) {
            AlbumBatchPreview.Row item = items.get(index);
            boolean selectable = item.info != null;

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(11), dp(11), dp(6), dp(11));
            UiKit.applyCardSelectionImmediate(row, selectable, CARD_RADIUS_DP);
            LayoutParams rowParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(10);
            addView(row, rowParams);
            allRows.add(row);

            // 68x92dp editorial cover poster
            FrameLayout frame = new FrameLayout(ctx);
            GradientDrawable frameBg = UiKit.shape(ctx, UiKit.SURFACE_2, UiKit.BORDER_SUBTLE, 1f, 12);
            frame.setBackground(frameBg);
            frame.setClipToOutline(true);
            frame.setElevation(UiKit.dpf(ctx, 4f));
            row.addView(frame, new LayoutParams(dp(68), dp(92)));

            TextView placeholder = label(item.coverId == null ? "—" : "加载中", 11f, UiKit.TEXT_MUTED);
            placeholder.setGravity(Gravity.CENTER);
            frame.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));

            if (item.coverId != null) {
                ImageView image = new ImageView(ctx);
                image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (selectable) {
                    frame.setContentDescription(item.title + "，点击放大封面与查看详情");
                    frame.setForeground(UiKit.iconRipple(ctx, 12));
                    frame.setOnClickListener(v -> showDetails.accept(item.info));
                }
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setVisibility(View.GONE);
                frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
                covers.computeIfAbsent(item.coverId, ignored -> new ArrayList<>()).add(new Cover(image, placeholder));
            }

            // Editorial metadata column
            LinearLayout details = new LinearLayout(ctx);
            details.setOrientation(VERTICAL);
            details.setPaddingRelative(dp(13), dp(2), dp(6), dp(2));
            if (selectable) {
                details.setBackground(UiKit.iconRipple(ctx, 12));
                details.setOnClickListener(v -> showDetails.accept(item.info));
            }
            row.addView(details, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            TextView title = label(item.title, 14.5f, UiKit.TEXT_PRIMARY);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setLineSpacing(dp(2), 1f);
            details.addView(title);

            // Micro badge row: JM <id> + <pages> 页 + duplicate/merged badge
            LinearLayout badgeRow = new LinearLayout(ctx);
            badgeRow.setOrientation(HORIZONTAL);
            badgeRow.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams badgeLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            badgeLp.topMargin = dp(7);

            if (selectable) {
                TextView idChip = microPill("JM " + item.coverId, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, UiKit.ACCENT, true);
                badgeRow.addView(idChip);

                if (item.info.pages != null && !item.info.pages.isEmpty()) {
                    TextView pagesChip = microPill(item.info.pages + " 页", UiKit.SURFACE_2, UiKit.BORDER, UiKit.TEXT_SECONDARY, false);
                    LayoutParams pLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    pLp.setMarginStart(dp(6));
                    badgeRow.addView(pagesChip, pLp);
                }

                if (item.label != null && item.label.contains("已合并")) {
                    TextView dupChip = microPill("已合并", UiKit.SURFACE_2, UiKit.BORDER_SUBTLE, UiKit.TEXT_MUTED, false);
                    LayoutParams dLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    dLp.setMarginStart(dp(6));
                    badgeRow.addView(dupChip, dLp);
                }
            } else {
                TextView errChip = microPill(item.label == null ? "解析失败" : item.label,
                        UiKit.ERROR_BG, UiKit.ERROR_BORDER, UiKit.ERROR, false);
                badgeRow.addView(errChip);
            }
            details.addView(badgeRow, badgeLp);

            if (selectable) {
                if (!item.info.author.isEmpty() && !"—".equals(item.info.author)) {
                    TextView author = label("作者 · " + item.info.author, 12.5f, UiKit.TEXT_SECONDARY);
                    author.setMaxLines(1);
                    author.setEllipsize(TextUtils.TruncateAt.END);
                    author.setPadding(0, dp(6), 0, 0);
                    details.addView(author);
                } else if (item.label != null && item.label.contains("→")) {
                    TextView redirect = label(item.label, 11.5f, UiKit.TEXT_MUTED);
                    redirect.setMaxLines(1);
                    redirect.setEllipsize(TextUtils.TruncateAt.END);
                    redirect.setPadding(0, dp(5), 0, 0);
                    details.addView(redirect);
                }

                CheckBox box = new CheckBox(ctx);
                box.setButtonDrawable(UiKit.createCustomCheckboxDrawable(ctx));
                box.setButtonTintList(null);
                box.setBackground(UiKit.iconRipple(ctx, 999));
                box.setGravity(Gravity.CENTER);
                box.setPadding(0, 0, 0, 0);
                box.setContentDescription("选择下载：" + item.title);
                row.addView(box, new LayoutParams(dp(48), dp(48)));

                selectors.computeIfAbsent(item.coverId, ignored -> new ArrayList<>()).add(box);
                rowCards.computeIfAbsent(item.coverId, ignored -> new ArrayList<>()).add(row);
                selected.add(item.coverId);
                box.setChecked(true);
                box.setOnCheckedChangeListener((button, checked) -> {
                    if (syncingChecks) return;
                    if (checked) selected.add(item.coverId);
                    else selected.remove(item.coverId);
                    bounceCheck(button);
                    syncChecks(item.coverId, true);
                });
            }

            if (animateItems) {
                row.setAlpha(0f);
                row.setTranslationY(dp(16));
                long delay = Math.min(index, 6) * 35L;
                row.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setStartDelay(delay)
                        .setDuration(300L)
                        .setInterpolator(new DecelerateInterpolator(2.2f))
                        .start();
            }
        }
        selectionChanged.run();
    }

    private TextView microPill(String text, int fill, int stroke, int textColor, boolean bold) {
        Context ctx = getContext();
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTextColor(textColor);
        if (bold) tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setBackground(UiKit.shape(ctx, fill, stroke, stroke != 0 ? 1f : 0f, 8));
        tv.setPadding(dp(7), dp(2), dp(7), dp(2));
        return tv;
    }

    private void bounceCheck(View v) {
        if (!UiKit.animatorsEnabled(getContext())) return;
        v.animate().cancel();
        v.setScaleX(0.82f);
        v.setScaleY(0.82f);
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(220L)
                .setInterpolator(new OvershootInterpolator(2.6f))
                .start();
    }

    List<String> selectedIds() {
        List<String> ordered = new ArrayList<>();
        for (String id : selectors.keySet()) if (selected.contains(id)) ordered.add(id);
        return ordered;
    }

    int availableCount() { return selectors.size(); }

    void setAllSelected(boolean checked) {
        selected.clear();
        if (checked) selected.addAll(selectors.keySet());
        syncChecks(null, true);
    }

    void restoreSelection(List<String> ids) {
        selected.clear();
        selected.addAll(ids);
        selected.retainAll(selectors.keySet());
        syncChecks(null, false);
    }

    void setSelectionEnabled(boolean enabled) {
        for (List<CheckBox> boxes : selectors.values()) {
            for (CheckBox box : boxes) {
                box.setEnabled(enabled);
                box.setAlpha(enabled ? 1f : 0.45f);
            }
        }
    }

    // A single tap only updates rows for that canonical ID. Bulk changes update every group.
    private void syncChecks(String changedId, boolean animate) {
        syncingChecks = true;
        try {
            if (changedId != null) syncGroup(changedId, animate);
            else for (String id : selectors.keySet()) syncGroup(id, animate);
        } finally {
            syncingChecks = false;
        }
        selectionChanged.run();
    }

    private void syncGroup(String id, boolean animate) {
        boolean checked = selected.contains(id);
        List<CheckBox> boxes = selectors.get(id);
        if (boxes != null) {
            for (CheckBox box : boxes) box.setChecked(checked);
        }
        List<View> cards = rowCards.get(id);
        if (cards != null) {
            for (View card : cards) {
                if (animate) UiKit.animateCardSelection(card, checked, CARD_RADIUS_DP);
                else UiKit.applyCardSelectionImmediate(card, checked, CARD_RADIUS_DP);
            }
        }
    }

    Bitmap thumbnail(String id) {
        Bitmap bitmap = thumbnails.get(id);
        return bitmap != null && !bitmap.isRecycled() ? bitmap : null;
    }

    void setCover(String id, Bitmap bitmap) {
        List<Cover> targets = covers.get(id);
        if (targets == null) return;
        if (bitmap != null && bitmap.isRecycled()) bitmap = null;
        if (bitmap != null) thumbnails.put(id, bitmap);
        else thumbnails.remove(id);
        boolean animate = !paused && UiKit.animatorsEnabled(getContext());
        for (Cover target : targets) {
            target.image.animate().cancel();
            if (bitmap == null) {
                target.image.setImageDrawable(null);
                target.image.setVisibility(View.GONE);
                target.placeholder.setText("暂无封面");
                target.placeholder.setVisibility(View.VISIBLE);
            } else {
                target.image.setImageDrawable(new BitmapDrawable(getResources(), bitmap));
                target.image.setVisibility(View.VISIBLE);
                if (animate) {
                    target.image.setAlpha(0f);
                    target.image.setScaleX(0.96f);
                    target.image.setScaleY(0.96f);
                    target.image.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(260L)
                            .setInterpolator(new DecelerateInterpolator(2f))
                            .start();
                } else {
                    target.image.setAlpha(1f);
                    target.image.setScaleX(1f);
                    target.image.setScaleY(1f);
                }
                target.placeholder.setVisibility(View.GONE);
            }
        }
    }

    void clear() {
        cancelRunningAnimations();
        // The details dialog may still display a borrowed thumbnail.
        for (List<Cover> group : covers.values()) for (Cover target : group) {
            target.image.setImageDrawable(null);
        }
        for (List<CheckBox> group : selectors.values()) for (CheckBox box : group) {
            box.setOnCheckedChangeListener(null);
        }
        removeAllViews();
        selectionChanged = () -> {};
        covers.clear();
        thumbnails.clear();
        selectors.clear();
        rowCards.clear();
        allRows.clear();
        selected.clear();
    }

    void setPaused(boolean paused) {
        this.paused = paused;
        if (!paused) return;
        cancelRunningAnimations();
    }

    private void cancelRunningAnimations() {
        for (View row : allRows) {
            row.animate().cancel();
            row.setAlpha(1f);
            row.setTranslationY(0f);
            UiKit.finishSelectionAnimation(row);
        }
        for (List<Cover> group : covers.values()) for (Cover target : group) {
            target.image.animate().cancel();
            target.image.setAlpha(1f);
            target.image.setScaleX(1f);
            target.image.setScaleY(1f);
        }
        for (List<CheckBox> group : selectors.values()) for (CheckBox box : group) {
            box.animate().cancel();
            box.setScaleX(1f);
            box.setScaleY(1f);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelRunningAnimations();
        super.onDetachedFromWindow();
    }

    private TextView label(String value, float sizeSp, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private static final class Cover {
        final ImageView image;
        final TextView placeholder;
        Cover(ImageView image, TextView placeholder) {
            this.image = image;
            this.placeholder = placeholder;
        }
    }
}
