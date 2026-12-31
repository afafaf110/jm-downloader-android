package com.dsh.jmdown.standalone;

// Adapted from Lucian UX/UI Prompt (#019, #029, #039, #044, #092, #178, #305, #433, #439):
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#019
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#029
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#039
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#044
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#092
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#178
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#305
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#433
// MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#439

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class SearchDialog extends UiKit.AnimatedBottomSheet {
    interface OnAction {
        boolean onImportPreview(List<String> ids);
        boolean onStartDownload(List<String> ids);
    }

    interface OnSelect { boolean select(String id); }

    private static final int MATCH = -1, WRAP = -2;
    // One session serves concurrent catalogue, search and detail jobs. Their timeouts
    // must not cancel one another or hold references to the enclosing window.
    private static final ThreadLocal<Long> DEADLINE = new ThreadLocal<>();

    private static boolean timedOut() {
        Long until = DEADLINE.get();
        return until != null && SystemClock.elapsedRealtime() >= until;
    }

    private final Activity activity;
    private final OnAction onAction;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // An interrupted socket may still be waiting for a read timeout.
    private final ExecutorService searchIo = Executors.newFixedThreadPool(2);
    private final ExecutorService tagIo = Executors.newSingleThreadExecutor();
    private final ExecutorService coverIo = Executors.newFixedThreadPool(2);
    private final ExecutorService detailIo = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> covers = new LruCache<>(64);
    private final LruCache<String, AlbumInfo> albums = new LruCache<>(64);
    private final List<JmClient.SearchHit> hits = new ArrayList<>();
    private final LinkedHashSet<String> loadedIds = new LinkedHashSet<>();
    private final LinkedHashSet<String> selectedIds = new LinkedHashSet<>();
    private final ResultAdapter adapter = new ResultAdapter();
    private final LruCache<String, SearchResponse> firstPages = new LruCache<>(6);
    private static final long CACHE_MS = 90_000L;
    private static final long FILTER_DELAY_MS = 220L;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance(Locale.CHINA);
    private final JmClient client;
    private Future<?> searchTask, detailTask;
    private Dialog activeDetailsDialog;
    private volatile boolean closed;
    private volatile int searchGeneration;
    private boolean loading, expanded, summaryVisible, dockVisible;
    private SearchPaging paging = new SearchPaging();
    private int groupIndex;
    private String detailId;
    private final Runnable startFirstPage = () -> requestPage(1);

    // Edits are a draft. A page request always uses the immutable submitted query.
    private JmSearchSpec.Query submitted;
    private JmSearchSpec.Scope scope = JmSearchSpec.Scope.ALL;
    private JmSearchSpec.Sort sort = JmSearchSpec.Sort.LATEST;
    private JmSearchSpec.TimeRange time = JmSearchSpec.TimeRange.ALL;
    private List<JmSearchSpec.TagGroup> groups = JmSearchSpec.defaultTagGroups();
    private final LinkedHashSet<String> included = new LinkedHashSet<>(), excluded = new LinkedHashSet<>();
    private final Map<String, View> summaryChips = new LinkedHashMap<>();
    private final TextView[] sortPills = new TextView[JmSearchSpec.Sort.values().length];
    private final TextView[] timePills = new TextView[JmSearchSpec.TimeRange.values().length];
    private FrameLayout root;
    private ListView scroll;
    private LinearLayout body, results, footer, tagWorkbench, tagContents, customRow, summary, dock;
    private HorizontalScrollView summaryScroll;
    private UiKit.SlidingPillGroup scopes, groupTabs;
    private UiKit.FlowLayout tagFlow;
    private EditText input, custom;
    private TextView status, badge, dockCount, download, toTop;
    private HorizontalScrollView recentScroll;
    private LinearLayout recentMatches;
    private List<SearchHistoryStore.Entry> history = Collections.emptyList();
    private ImageView clearInput, arrow;
    private LinearLayout filter;
    private ValueAnimator dockMotion;
    private float dockProgress;
    private final Runnable updateCovers = this::refreshCovers;

    SearchDialog(Activity activity, OnSelect legacy) {
        this(activity, new OnAction() {
            @Override public boolean onImportPreview(List<String> ids) { return legacy.select(ids.get(0)); }
            @Override public boolean onStartDownload(List<String> ids) { return legacy.select(ids.get(0)); }
        });
    }

    SearchDialog(Activity activity, OnAction onAction) {
        super(activity);
        this.activity = activity;
        this.onAction = onAction;
        // Do not let a blocked socket retain the Activity after dismissal.
        ExecutorService lifetime = searchIo;
        client = new JmClient(null, () -> lifetime.isShutdown() || timedOut());
        setFixedHeightRatio(0.92f);
    }

    @Override protected void configureWindow() {
        super.configureWindow();
        Window window = getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(activity);
        LinearLayout column = column();
        column.setPadding(dp(16), dp(2), dp(16), 0);
        column.setFocusableInTouchMode(true);
        root.addView(column, new FrameLayout.LayoutParams(MATCH, MATCH));
        buildHeader(column);
        scroll = new ListView(activity);
        scroll.setDivider(null);
        scroll.setSelector(android.R.color.transparent);
        scroll.setItemsCanFocus(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0, dp(18));
        column.addView(scroll, new LayoutParams(MATCH, 0, 1));
        body = column();
        // setSelection(0) skips disabled headers in keyboard navigation mode.
        scroll.addHeaderView(body, null, true);
        buildFilters();
        buildWorkbench();
        results = column();
        body.addView(results, line(WRAP, 4));
        footer = column();
        scroll.addFooterView(footer, null, false);
        buildDock();
        exploration();
        scroll.setRecyclerListener(view -> {
            if (view.getTag() instanceof ResultRow) ((ResultRow) view.getTag()).releaseCover();
        });
        scroll.setAdapter(adapter);
        scroll.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {}
            @Override public void onScroll(AbsListView view, int first, int count, int total) {
                toTop.setVisibility(first > 0 ? View.VISIBLE : View.GONE);
                scheduleCovers();
            }
        });
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            scheduleCovers();
            if (custom.hasFocus() && b - t != ob - ot) revealEditor();
        });
        setSheetContent(root, true);
    }

    private void buildHeader(LinearLayout column) {
        LinearLayout header = row(), titles = column();
        titles.addView(bold("搜索作品", 18, UiKit.TEXT_PRIMARY));
        status = text("输入关键词、标签或 JM 号，也可以直接浏览", 11.5f, UiKit.TEXT_SECONDARY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        titles.addView(status, line(WRAP, 2));
        header.addView(titles, weight(WRAP, 1, 0));
        toTop = link("回顶部", 0, () -> scroll.setSelection(0));
        toTop.setVisibility(View.GONE);
        header.addView(toTop);
        Button close = UiKit.dialogCloseButton(activity, v -> dismiss());
        close.setContentDescription("关闭搜索");
        header.addView(close, new LayoutParams(dp(44), dp(44)));
        column.addView(header);

        LinearLayout bar = row();
        bar.setBackground(UiKit.focusInputBg(activity, 15));
        bar.setPadding(dp(10), 0, dp(2), 0);
        bar.setFocusable(false);
        bar.addView(icon(UiKit.IC_SEARCH, 20, UiKit.TEXT_SECONDARY), new LayoutParams(dp(22), dp(44)));
        input = editor("关键词、标签或 JM 号…", EditorInfo.IME_ACTION_SEARCH, this::search);
        input.setBackground(null);
        input.setPadding(dp(7), 0, 0, 0);
        input.setOnFocusChangeListener((v, focused) -> {
            bar.getBackground().setState(focused ? new int[]{android.R.attr.state_focused} : new int[0]);
            updateMatches();
        });
        bar.addView(input, weight(dp(46), 1, 0));
        clearInput = iconButton(UiKit.IC_CLEAR, "清空搜索词", () -> {
            input.setText("");
            input.requestFocus();
        });
        clearInput.setBackground(UiKit.iconRipple(activity, 999));
        clearInput.setVisibility(View.GONE);
        clearInput.setAlpha(0);
        bar.addView(clearInput, new LayoutParams(dp(44), dp(44)));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) { updateMatches(); }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                boolean show = s.length() > 0;
                if (show == clearInput.isEnabled() && clearInput.getVisibility() == View.VISIBLE) return;
                clearInput.setEnabled(show);
                clearInput.animate().cancel();
                if (show) clearInput.setVisibility(View.VISIBLE);
                float scale = show ? 1f : .72f;
                if (motion()) {
                    clearInput.animate().scaleX(scale).scaleY(scale).alpha(show ? 1 : 0)
                            .setDuration(160).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> { if (!show) clearInput.setVisibility(View.GONE); }).start();
                } else {
                    clearInput.setAlpha(show ? 1 : 0);
                    clearInput.setScaleX(scale);
                    clearInput.setScaleY(scale);
                    if (!show) clearInput.setVisibility(View.GONE);
                }
            }
        });
        bar.addView(button("搜索", true, this::search), new LayoutParams(dp(66), dp(44)));
        column.addView(bar, line(dp(48), 8));
        recentScroll = new HorizontalScrollView(activity);
        recentScroll.setHorizontalScrollBarEnabled(false);
        recentScroll.setVisibility(View.GONE);
        recentMatches = row();
        recentScroll.addView(recentMatches, new FrameLayout.LayoutParams(WRAP, MATCH));
        column.addView(recentScroll, line(dp(44), 4));
    }

    // Local history only. Typing never submits text to a remote service.
    private void updateMatches() {
        if (recentScroll == null) return;
        recentMatches.removeAllViews();
        String needle = input.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (input.hasFocus() && (submitted != null || !needle.isEmpty())) {
            for (SearchHistoryStore.Entry entry : history) {
                if (!entry.label.toLowerCase(Locale.ROOT).contains(needle)
                        && !entry.query.buildSearchQuery().toLowerCase(Locale.ROOT).contains(needle)) continue;
                TextView match = link(entry.label, UiKit.IC_HISTORY, () -> restore(entry.query));
                match.setMaxWidth(dp(205));
                match.setSingleLine();
                match.setEllipsize(TextUtils.TruncateAt.END);
                recentMatches.addView(match);
                if (recentMatches.getChildCount() == 6) break;
            }
        }
        recentScroll.scrollTo(0, 0);
        recentScroll.setVisibility(recentMatches.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private EditText editor(String hint, int action, Runnable submit) {
        EditText field = new EditText(activity);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine();
        field.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setHint(hint);
        field.setTextSize(14.5f);
        field.setHintTextColor(UiKit.TEXT_MUTED);
        field.setTextColor(UiKit.TEXT_PRIMARY);
        field.setBackground(UiKit.focusInputBg(activity, 14));
        field.setPadding(dp(10), 0, dp(8), 0);
        field.setOnEditorActionListener((v, id, event) -> {
            if (event == null) {
                if (id != action && id != EditorInfo.IME_ACTION_DONE) return false;
            } else {
                if (event.getKeyCode() != KeyEvent.KEYCODE_ENTER
                        && event.getKeyCode() != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
                if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) return true;
            }
            submit.run();
            return true;
        });
        return field;
    }

    private void buildFilters() {
        String[] labels = new String[JmSearchSpec.Scope.values().length];
        for (JmSearchSpec.Scope value : JmSearchSpec.Scope.values()) labels[value.ordinal()] = value.label;
        scopes = new UiKit.SlidingPillGroup(activity, labels, index -> {
            scope = JmSearchSpec.Scope.values()[index];
            if (submitted != null) filterChanged();
        });
        body.addView(scopes, line(dp(40), 12));

        LinearLayout sorts = row();
        for (JmSearchSpec.Sort value : JmSearchSpec.Sort.values()) {
            sortPills[value.ordinal()] = option(sorts, value.label, () -> {
                if (sort == value) return;
                sort = value;
                syncOptions();
                if (submitted != null) filterChanged();
            });
        }
        body.addView(sorts, line(dp(36), 9));
        LinearLayout times = row();
        for (JmSearchSpec.TimeRange value : JmSearchSpec.TimeRange.values()) {
            timePills[value.ordinal()] = option(times, value.label, () -> {
                if (value != JmSearchSpec.TimeRange.ALL && draft().isBrowseMode()) {
                    hint("时间筛选需配合关键词或标签生效");
                    return;
                }
                if (time == value) return;
                time = value;
                syncOptions();
                if (submitted != null) filterChanged();
            });
        }
        syncOptions();
        filter = row();
        filter.setGravity(Gravity.CENTER);
        filter.setBackground(UiKit.buttonDrawable(activity, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, 999, false));
        filter.addView(icon(UiKit.IC_FILTER, 16, UiKit.ACCENT), new LayoutParams(dp(18), dp(20)));
        filter.addView(bold(" 标签 ", 12.5f, UiKit.ACCENT_END));
        badge = bold("", 11, UiKit.ON_ACCENT);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiKit.pillBg(activity, UiKit.ACCENT, 0));
        badge.setMinWidth(dp(18));
        badge.setPadding(dp(3), 0, dp(3), 0);
        badge.setVisibility(View.GONE);
        filter.addView(badge, new LayoutParams(WRAP, dp(19)));
        arrow = icon(UiKit.IC_CHEVRON, 16, UiKit.ACCENT_END);
        filter.addView(arrow, new LayoutParams(dp(17), dp(20)));
        click(filter, () -> expand(!expanded));
        LayoutParams trigger = new LayoutParams(WRAP, dp(44));
        trigger.leftMargin = dp(6);
        filter.setPadding(dp(9), 0, dp(8), 0);
        times.addView(filter, trigger);
        body.addView(times, line(dp(44), 4));

        summaryScroll = new HorizontalScrollView(activity);
        summaryScroll.setHorizontalScrollBarEnabled(false);
        summaryScroll.setVisibility(View.GONE);
        summary = row();
        summary.setClipChildren(false);
        summaryScroll.addView(summary, new FrameLayout.LayoutParams(WRAP, dp(44)));
        summary.addView(link("清空", 0, () -> clearTags(true)));
        body.addView(summaryScroll, line(WRAP, 0));
    }

    private TextView option(LinearLayout parent, String label, Runnable action) {
        TextView pill = text(label, 12.5f, UiKit.TEXT_SECONDARY);
        pill.setGravity(Gravity.CENTER);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setSingleLine();
        click(pill, action);
        parent.addView(pill, weight(dp(36), 1, parent.getChildCount() == 0 ? 0 : 5));
        return pill;
    }

    private void syncOptions() {
        scopes.select(scope.ordinal());
        mark(sortPills, sort.ordinal());
        mark(timePills, time.ordinal());
    }

    private void mark(TextView[] options, int selected) {
        for (int i = 0; i < options.length; i++) {
            TextView option = options[i];
            boolean on = i == selected;
            if (option.getBackground() != null && option.isSelected() == on) continue;
            option.setSelected(on);
            option.setTextColor(on ? UiKit.ACCENT_END : UiKit.TEXT_SECONDARY);
            UiKit.animateSelection(option, on ? UiKit.ACCENT_SOFT : UiKit.SURFACE_2,
                    on ? UiKit.ACCENT_BORDER : UiKit.BORDER, 999);
        }
    }

    private void buildWorkbench() {
        tagWorkbench = column();
        tagWorkbench.setVisibility(View.GONE);
        tagWorkbench.setBackground(UiKit.shape(activity, UiKit.SURFACE_1, UiKit.BORDER_HIGHLIGHT, 1, 18));
        tagContents = column();
        tagContents.setPadding(dp(11), dp(4), dp(11), dp(12));
        tagWorkbench.addView(tagContents);
        LinearLayout heading = row();
        heading.addView(bold("标签筛选工作台", 15, UiKit.TEXT_PRIMARY), weight(WRAP, 1, 0));
        heading.addView(link("清空全部标签", UiKit.IC_TRASH, () -> clearTags(false)));
        tagContents.addView(heading);
        LinearLayout legend = row();
        legend.addView(text("轻点切换  ", 12, UiKit.TEXT_SECONDARY));
        legend.addView(tagLabel("必含", false, false));
        legend.addView(text("  →  ", 12, UiKit.TEXT_MUTED));
        legend.addView(tagLabel("禁用", true, false));
        legend.addView(text("  →  取消", 12, UiKit.TEXT_SECONDARY));
        tagContents.addView(legend);
        String[] labels = new String[groups.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = groups.get(i).title;
        groupTabs = new UiKit.SlidingPillGroup(activity, labels, i -> {
            groupIndex = i;
            renderTags();
        });
        tagContents.addView(groupTabs, line(dp(40), 11));
        tagFlow = new UiKit.FlowLayout(activity, 7, 8);
        tagContents.addView(tagFlow, line(WRAP, 12));
        renderTags();

        customRow = row();
        custom = editor("自定义标签，如無修正", EditorInfo.IME_ACTION_DONE,
                () -> addCustom(JmSearchSpec.hasExcludePrefix(custom.getText().toString())));
        custom.setTextSize(12.5f);
        custom.setOnFocusChangeListener((v, focused) -> {
            if (focused) revealEditor();
        });
        customRow.addView(custom, weight(dp(44), 1, 0));
        for (boolean negative : new boolean[]{false, true}) {
            TextView add = tagLabel(negative ? "禁用" : "必含", negative, false);
            click(add, () -> addCustom(negative));
            LayoutParams params = new LayoutParams(dp(62), dp(44));
            params.leftMargin = dp(5);
            customRow.addView(add, params);
        }
        tagContents.addView(customRow, line(dp(44), 14));
        LinearLayout apply = row();
        apply.addView(button("收起面板", false, () -> expand(false)), weight(dp(46), 2, 0));
        apply.addView(button("应用筛选并搜索", true, this::search), weight(dp(46), 3, 8));
        tagContents.addView(apply, line(dp(46), 10));
        body.addView(tagWorkbench, line(WRAP, 6));
        syncTags();
    }

    private void revealEditor() {
        ui.post(() -> {
            if (active() && custom.hasFocus()) {
                android.graphics.Rect rect = new android.graphics.Rect(0, 0, custom.getWidth(),
                        custom.getHeight() + (dockVisible ? dp(116) : dp(8)));
                custom.requestRectangleOnScreen(rect, true);
            }
        });
    }

    private void expand(boolean open) {
        if (expanded == open) return;
        expanded = open;
        if (!open) {
            UiKit.finishShake(customRow);
            if (custom.hasFocus()) hideKeyboard();
        }
        describeFilter();
        arrow.animate().cancel();
        tagContents.animate().cancel();
        float rotation = open ? 180 : 0;
        if (motion()) {
            arrow.animate().rotation(rotation).setDuration(240).start();
            if (open) {
                tagContents.setTranslationY(-dp(8));
                tagContents.setAlpha(0);
                tagContents.animate().translationY(0).alpha(1).setDuration(260)
                        .setInterpolator(new DecelerateInterpolator(2)).start();
            }
        } else {
            arrow.setRotation(rotation);
            tagContents.setTranslationY(0);
            tagContents.setAlpha(1);
        }
        UiKit.animateHeight(tagWorkbench, open, open ? 300L : 240L, null);
    }

    private void describeFilter() {
        filter.setContentDescription((expanded ? "收起" : "展开") + "标签筛选，已选 "
                + (included.size() + excluded.size()) + " 项");
    }

    private void refreshedGroups(List<JmSearchSpec.TagGroup> fresh) {
        if (fresh == null || fresh == groups || fresh.isEmpty()) return;
        // Keep all four offline tabs usable if a node returns only part of the catalogue.
        if (fresh.size() == groups.size()) groups = fresh;
        else {
            List<JmSearchSpec.TagGroup> merged = new ArrayList<>(groups);
            for (JmSearchSpec.TagGroup update : fresh) {
                for (int i = 0; i < groups.size(); i++)
                    if (groups.get(i).title.equals(update.title)) merged.set(i, update);
            }
            groups = merged;
        }
        renderTags();
        syncTags();
    }

    private void renderTags() {
        tagFlow.removeAllViews();
        for (String tag : groups.get(groupIndex).tags) {
            tagFlow.addView(new TagChip(tag), new ViewGroup.LayoutParams(WRAP, dp(34)));
        }
    }

    private int tagState(String name) { return included.contains(name) ? 1 : excluded.contains(name) ? 2 : 0; }

    private void addCustom(boolean negative) {
        String tag = JmSearchSpec.normalizeTag(custom.getText().toString());
        if (tag.isEmpty() || tagState(tag) != 0) {
            UiKit.shakeHorizontal(customRow);
            hint(tag.isEmpty() ? "请输入 1 至 32 个字符的有效标签" : "这个标签已在筛选中");
            return;
        }
        (negative ? excluded : included).add(tag);
        custom.setText("");
        syncTags();
        revealEditor();
    }

    private void clearTags(boolean apply) {
        if (included.isEmpty() && excluded.isEmpty()) return;
        included.clear();
        excluded.clear();
        syncTags();
        if (apply && submitted != null) filterChanged();
    }

    private void syncTags() {
        int count = included.size() + excluded.size();
        describeFilter();
        if (count > 0 && !String.valueOf(count).contentEquals(badge.getText())) {
            badge.setText(String.valueOf(count));
            badge.setVisibility(View.VISIBLE);
            pop(badge, 0, 1.8f);
        } else if (count == 0) {
            badge.animate().cancel();
            badge.setText("");
            badge.setVisibility(View.GONE);
        }
        for (int i = 0; i < groups.size(); i++) {
            JmSearchSpec.TagGroup group = groups.get(i);
            int n = 0;
            for (String tag : group.tags) if (tagState(tag) != 0) n++;
            groupTabs.setLabel(i, group.title.replace(" / ", "") + (n == 0 ? "" : "·" + n));
        }
        for (int i = 0; i < tagFlow.getChildCount(); i++) ((TagChip) tagFlow.getChildAt(i)).sync();
        for (String tag : new ArrayList<>(summaryChips.keySet())) {
            View old = summaryChips.get(tag);
            if (tagState(tag) == (int) old.getTag()) continue;
            summaryChips.remove(tag);
            old.setEnabled(false);
            old.animate().cancel();
            if (motion() && tagState(tag) == 0) {
                old.animate().alpha(0).scaleX(.72f).scaleY(.72f).setDuration(160)
                        .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> summary.removeView(old)).start();
            } else summary.removeView(old);
        }
        for (String tag : included) showChip(tag, false);
        for (String tag : excluded) showChip(tag, true);
        if (summaryVisible != (count > 0)) {
            summaryVisible = count > 0;
            UiKit.animateHeight(summaryScroll, summaryVisible, summaryVisible ? 240L : 180L, null);
        }
    }

    private void showChip(String tag, boolean negative) {
        if (summaryChips.containsKey(tag)) return;
        TextView chip = tagLabel(tag, negative, true);
        chip.setTag(tagState(tag));
        chip.setContentDescription("移除" + (negative ? "禁用" : "必含") + "标签 " + tag);
        chip.setOnClickListener(v -> {
            if (!active() || summaryChips.get(tag) != v) return;
            included.remove(tag);
            excluded.remove(tag);
            syncTags();
            if (submitted != null) filterChanged();
        });
        LayoutParams lp = new LayoutParams(WRAP, dp(34));
        lp.rightMargin = dp(7);
        summary.addView(chip, summary.getChildCount() - 1, lp);
        summaryChips.put(tag, chip);
        pop(chip, .72f, 1.6f);
        if (expanded) ui.post(() -> {
            if (active()) summaryScroll.scrollTo(Math.max(0, summary.getWidth() - summaryScroll.getWidth()), 0);
        });
    }

    private static CharSequence struck(String name, boolean negative) {
        if (!negative) return name;
        SpannableString label = new SpannableString(name);
        label.setSpan(new StrikethroughSpan(), 0, name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private TextView tagLabel(String tag, boolean negative, boolean removable) {
        int ink = negative ? UiKit.TAG_EXCLUDE_TEXT : UiKit.TAG_INCLUDE_TEXT;
        TextView label = bold("", 12, ink);
        label.setText(struck(tag, negative));
        label.setGravity(Gravity.CENTER);
        label.setBackground(UiKit.shape(activity, negative ? UiKit.TAG_EXCLUDE_BG : UiKit.TAG_INCLUDE_BG,
                negative ? UiKit.TAG_EXCLUDE_BORDER : UiKit.TAG_INCLUDE_BORDER, 1.2f, 999));
        label.setCompoundDrawables(UiKit.vectorIcon(activity, negative ? UiKit.IC_BAN : UiKit.IC_PLUS,
                14, negative ? UiKit.ERROR : UiKit.ACCENT), null,
                removable ? UiKit.vectorIcon(activity, UiKit.IC_CLEAR, 15, ink) : null, null);
        label.setCompoundDrawablePadding(dp(3));
        label.setPadding(dp(7), dp(4), dp(8), dp(4));
        return label;
    }

    private final class TagChip extends LinearLayout {
        private final String name;
        private final ImageView prefix;
        private final TextView label;
        private final GradientDrawable background = new GradientDrawable();
        private int state = -1, fill, stroke;
        private ValueAnimator colorMotion, widthMotion;

        TagChip(String name) {
            super(activity);
            this.name = name;
            setGravity(Gravity.CENTER);
            background.setCornerRadius(dp(999));
            setBackground(background);
            setPadding(dp(11), 0, dp(11), 0);
            prefix = new ImageView(activity);
            addView(prefix, new LayoutParams(0, dp(14)));
            label = text(name, 12.5f, UiKit.TAG_NEUTRAL_TEXT);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            addView(label, new LayoutParams(WRAP, WRAP));
            press(this, .94f);
            setFocusable(true);
            setOnClickListener(v -> {
                if (!active()) return;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                included.remove(name);
                excluded.remove(name);
                if (state == 0) included.add(name);
                else if (state == 1) excluded.add(name);
                syncTags();
            });
            sync();
        }

        void sync() {
            int next = tagState(name);
            if (state == next) return;
            boolean animate = state != -1 && isShown() && motion();
            state = next;
            boolean neutral = next == 0, negative = next == 2;
            int bg = neutral ? UiKit.TAG_NEUTRAL_BG : negative ? UiKit.TAG_EXCLUDE_BG : UiKit.TAG_INCLUDE_BG;
            int border = neutral ? UiKit.TAG_NEUTRAL_BORDER : negative ? UiKit.TAG_EXCLUDE_BORDER : UiKit.TAG_INCLUDE_BORDER;
            int ink = neutral ? UiKit.TAG_NEUTRAL_TEXT : negative ? UiKit.TAG_EXCLUDE_TEXT : UiKit.TAG_INCLUDE_TEXT;
            setContentDescription(neutral ? "标签 " + name + "，点按设为必含"
                    : negative ? "禁用标签 " + name + "，再点取消" : "必含标签 " + name + "，再点设为禁用");
            label.setText(struck(name, negative));
            label.setTypeface(Typeface.DEFAULT, neutral ? Typeface.NORMAL : Typeface.BOLD);
            if (!neutral) prefix.setImageDrawable(UiKit.vectorIcon(activity, negative ? UiKit.IC_BAN : UiKit.IC_PLUS,
                    14, negative ? UiKit.ERROR : UiKit.ACCENT));
            int width = neutral ? 0 : dp(14);
            if (colorMotion != null) colorMotion.cancel();
            if (widthMotion != null) widthMotion.cancel();
            if (!animate) {
                tint(bg, border, ink);
                resize(width);
                return;
            }
            int start = fill, edge = stroke, color = label.getCurrentTextColor();
            ArgbEvaluator argb = new ArgbEvaluator();
            colorMotion = ValueAnimator.ofFloat(0, 1);
            colorMotion.setDuration(180);
            colorMotion.addUpdateListener(a -> {
                float t = a.getAnimatedFraction();
                tint((int) argb.evaluate(t, start, bg), (int) argb.evaluate(t, edge, border),
                        (int) argb.evaluate(t, color, ink));
            });
            colorMotion.start();
            widthMotion = ValueAnimator.ofInt(prefix.getLayoutParams().width, width);
            widthMotion.setInterpolator(new OvershootInterpolator(1.4f));
            widthMotion.setDuration(220);
            widthMotion.addUpdateListener(a -> resize(Math.max(0, (int) a.getAnimatedValue())));
            widthMotion.start();
            bounce(this, negative ? .94f : .93f, 1.8f);
        }

        private void tint(int bg, int edge, int ink) {
            background.setColor(fill = bg);
            background.setStroke(Math.round(UiKit.dpf(activity, state == 0 ? 1 : 1.2f)), stroke = edge);
            label.setTextColor(ink);
        }

        private void resize(int width) {
            if (prefix.getLayoutParams().width == width) return;
            prefix.getLayoutParams().width = width;
            prefix.requestLayout();
        }

        void settle() {
            if (colorMotion != null) colorMotion.end();
            if (widthMotion != null) widthMotion.end();
            colorMotion = widthMotion = null;
            animate().cancel();
            setScaleX(1);
            setScaleY(1);
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if (!visible) settle();
        }

        @Override protected void onDetachedFromWindow() {
            settle();
            super.onDetachedFromWindow();
        }
    }

    private void exploration() {
        results.removeAllViews();
        history = SearchHistoryStore.load(activity);
        updateMatches();
        if (!history.isEmpty()) {
            LinearLayout recent = row();
            TextView title = bold("", 14, UiKit.TEXT_PRIMARY);
            title.setText(UiKit.iconText(activity, UiKit.IC_HISTORY, 17, UiKit.ACCENT, "最近搜索"));
            recent.addView(title, weight(WRAP, 1, 0));
            recent.addView(link("清空历史", UiKit.IC_TRASH, () -> {
                SearchHistoryStore.clear(activity);
                exploration();
            }));
            results.addView(recent);
            UiKit.FlowLayout flow = new UiKit.FlowLayout(activity, 7, 8);
            for (SearchHistoryStore.Entry entry : history) {
                LinearLayout chip = row();
                chip.setBackground(UiKit.pillBg(activity, UiKit.TAG_NEUTRAL_BG, UiKit.TAG_NEUTRAL_BORDER));
                TextView label = text(entry.label, 12.5f, UiKit.TAG_NEUTRAL_TEXT);
                label.setSingleLine();
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setPadding(dp(11), 0, 0, 0);
                label.setGravity(Gravity.CENTER_VERTICAL);
                click(label, () -> restore(entry.query));
                chip.addView(label, new LayoutParams(WRAP, MATCH, 1));
                ImageView remove = icon(UiKit.IC_CLEAR, 15, UiKit.TEXT_SECONDARY);
                remove.setContentDescription("删除搜索历史 " + entry.label);
                click(remove, () -> {
                    SearchHistoryStore.remove(activity, entry.key);
                    exploration();
                });
                chip.addView(remove, new LayoutParams(dp(34), MATCH));
                flow.addView(chip, new ViewGroup.LayoutParams(WRAP, dp(36)));
            }
            results.addView(flow);
        }
        results.addView(bold("按热度直接发现", 14, UiKit.TEXT_PRIMARY), line(WRAP, 16));
        discoveryPair(JmSearchSpec.Sort.LATEST, JmSearchSpec.Sort.VIEWS);
        discoveryPair(JmSearchSpec.Sort.LIKES, JmSearchSpec.Sort.PHOTOS);
        results.addView(text("提示：直接输入纯数字 JM 号可一键直达该作品", 12, UiKit.TEXT_SECONDARY),
                line(WRAP, 13));
    }

    private void discoveryPair(JmSearchSpec.Sort first, JmSearchSpec.Sort second) {
        LinearLayout pair = row();
        for (JmSearchSpec.Sort value : new JmSearchSpec.Sort[]{first, second}) {
            LinearLayout tile = row();
            tile.setBackground(UiKit.cardRipple(activity, UiKit.SURFACE_1, UiKit.BORDER_HIGHLIGHT, 16));
            tile.setPadding(dp(12), 0, dp(10), 0);
            String label = value == JmSearchSpec.Sort.LATEST ? "最新上架" : value.label;
            tile.addView(bold(label, 13.5f, UiKit.TEXT_PRIMARY), weight(WRAP, 1, 0));
            tile.addView(icon(UiKit.IC_CHEVRON_RIGHT, 17, UiKit.ACCENT), new LayoutParams(dp(20), dp(20)));
            click(tile, () -> restore(browse(value)));
            pair.addView(tile, weight(dp(58), 1, value == first ? 0 : 9));
        }
        results.addView(pair, line(WRAP, 9));
    }

    private JmSearchSpec.Query browse(JmSearchSpec.Sort order) {
        return new JmSearchSpec.Query("", null, null, null, order, null);
    }

    private JmSearchSpec.Query draft() {
        return new JmSearchSpec.Query(input.getText().toString(), scope, new ArrayList<>(included),
                new ArrayList<>(excluded), sort, time);
    }

    private void restore(JmSearchSpec.Query query) {
        input.setText(query.keyword);
        input.setSelection(input.length());
        scope = query.scope;
        sort = query.sort;
        time = query.timeRange;
        included.clear();
        included.addAll(query.includeTags);
        excluded.clear();
        excluded.addAll(query.excludeTags);
        syncOptions();
        syncTags();
        submit(false, true);
    }

    private void search() {
        // Explicit searches always allow the user to refresh a cached first page.
        submit(false, false);
    }

    private void filterChanged() {
        submit(true, true);
    }

    private void submit(boolean debounce, boolean allowCached) {
        if (!active()) return;
        hideKeyboard();
        expand(false);
        JmSearchSpec.Query next = draft();
        if (time != JmSearchSpec.TimeRange.ALL && next.isBrowseMode()) {
            time = JmSearchSpec.TimeRange.ALL;
            next = next.withTimeRange(time);
            syncOptions();
            hint("时间筛选需配合关键词或标签生效");
        }
        String key = next.requestKey();
        if (submitted != null && key.equals(submitted.requestKey())
                && (loading || (allowCached && paging.page > 0))) {
            scroll.setSelection(0);
            return;
        }
        ++searchGeneration;
        cancelRequests();
        submitted = next;
        loading = true;
        paging = new SearchPaging();
        selectedIds.clear();
        updateDock();
        hits.clear();
        loadedIds.clear();
        clear(results);
        clear(footer);
        adapter.notifyDataSetChanged();
        scroll.setSelection(0);
        SearchResponse cached = firstPages.get(key);
        if (allowCached && cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < CACHE_MS) {
            receivePage(1, cached);
            return;
        }
        firstPages.remove(key);
        status.setText(submitted.isBrowseMode() ? "正在浏览全站…" : "正在搜索…");
        skeletons(results, 5);
        if (debounce) ui.postDelayed(startFirstPage, FILTER_DELAY_MS);
        else requestPage(1);
    }

    private void more() {
        if (!active() || loading || !paging.hasMore) return;
        loading = true;
        clear(footer);
        skeletons(footer, 2);
        requestPage(paging.page + 1);
    }

    private void skeletons(LinearLayout parent, int count) {
        for (int i = 0; i < count; i++) parent.addView(new UiKit.SkeletonShimmerView(activity), line(dp(112), 8));
    }

    private void requestPage(int number) {
        if (!active()) return;
        JmSearchSpec.Query query = submitted;
        JmClient session = client;
        searchTask = run(searchIo, searchGeneration, () -> SearchResponse.fetch(session, query, number),
                (dialog, response) -> dialog.receivePage(number, response));
    }

    private void receivePage(int number, SearchResponse response) {
        searchTask = null;
        loading = false;
        boolean first = number == 1;
        if (first) clear(results);
        clear(footer);
        if (response == null) {
            if (first) status.setText("搜索暂时无法完成");
            LinearLayout error = column();
            error.setBackground(UiKit.shape(activity, UiKit.ERROR_BG, UiKit.ERROR_BORDER, 1, 18));
            error.setPadding(dp(14), dp(14), dp(14), dp(12));
            error.addView(text(first ? "搜索失败，请检查网络或稍后重试" : "加载下一页失败，已保留当前结果和选择",
                    13, UiKit.TAG_EXCLUDE_TEXT));
            error.addView(button("重试", false, () -> {
                if (first) restore(submitted);
                else more();
            }), line(dp(46), 10));
            (first ? results : footer).addView(error, line(WRAP, 9));
            return;
        }
        JmClient.SearchPage data = response.page;
        if (first) {
            if (!data.hits.isEmpty()) firstPages.put(submitted.requestKey(), response);
            history = SearchHistoryStore.record(activity, submitted);
            updateMatches();
        }
        if (response.album != null) albums.put(response.album.id, response.album);
        if (!data.redirectAid.isEmpty()) {
            TextView direct = bold("", 12, UiKit.ACCENT_END);
            direct.setText(UiKit.iconText(activity, UiKit.IC_CHECK, 15, UiKit.ACCENT,
                    "已直达作品 JM " + data.redirectAid));
            direct.setPadding(dp(12), dp(6), dp(12), dp(6));
            direct.setBackground(UiKit.pillBg(activity, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER));
            LayoutParams lp = new LayoutParams(WRAP, WRAP);
            lp.topMargin = dp(8);
            results.addView(direct, lp);
        }
        int previous = hits.size();
        for (JmClient.SearchHit hit : data.hits) {
            if (loadedIds.add(hit.id)) hits.add(hit);
        }
        // The client's hasMore estimate assumes a fixed page size. Use actual progress.
        paging.append(data.total, data.rawCount, hits.size() - previous, !data.redirectAid.isEmpty());
        long total = paging.total;
        status.setText((total >= 0 ? "共找到 " + numbers.format(total) + " 部 · " : "")
                + "已加载 " + numbers.format(hits.size()) + " 部");
        if (hits.isEmpty()) {
            empty(submitted);
        } else if (paging.hasMore) {
            String caption = "加载更多（已显示 " + hits.size() + (total > 0 ? " / 共 " + numbers.format(total) : "") + " 部）";
            footer.addView(button(caption, false, this::more), line(dp(46), 12));
        } else {
            TextView end = text(paging.repeated ? "本页没有新作品" : "已显示全部结果", 11.5f, UiKit.TEXT_MUTED);
            end.setGravity(Gravity.CENTER);
            footer.addView(end, line(dp(36), 6));
        }
        adapter.notifyDataSetChanged();
        scheduleCovers();
    }

    private void empty(JmSearchSpec.Query query) {
        LinearLayout panel = column();
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.setBackground(UiKit.shape(activity, UiKit.SURFACE_1, UiKit.BORDER, 1, 18));
        panel.setPadding(dp(14), dp(12), dp(14), dp(14));
        panel.addView(new UiKit.EmptyScanView(activity), new LayoutParams(dp(112), dp(64)));
        panel.addView(bold("未找到符合条件的作品", 15.5f, UiKit.TEXT_PRIMARY));
        int n = query.includeTags.size() + query.excludeTags.size()
                + (query.scope == JmSearchSpec.Scope.ALL ? 0 : 1)
                + (query.timeRange == JmSearchSpec.TimeRange.ALL ? 0 : 1);
        String message = query.hasOnlyExcludeTags() ? "仅有禁用标签时可能无法匹配，请添加关键词或必含标签，或移除禁用标签。"
                : n > 0 ? "当前有 " + n + " 项筛选条件，试试放宽限制" : "试试更短的关键词，或浏览最新上架的作品";
        TextView description = text(message, 12, UiKit.TEXT_SECONDARY);
        description.setGravity(Gravity.CENTER);
        panel.addView(description, line(WRAP, 6));
        if (!query.excludeTags.isEmpty()) {
            rescue(panel, "移除禁用标签（" + query.excludeTags.size() + " 项）",
                    query.excludeTags.get(0), query.withoutAllExcludeTags());
        }
        if (!query.includeTags.isEmpty()) {
            String name = query.includeTags.get(0);
            rescue(panel, query.includeTags.size() == 1 ? "移除必含「+" + name + "」" : "清空全部必含标签",
                    null, query.withoutAllIncludeTags());
        }
        if (query.timeRange != JmSearchSpec.TimeRange.ALL)
            rescue(panel, "时间范围放宽为「全部」", null, query.withTimeRange(JmSearchSpec.TimeRange.ALL));
        if (query.scope != JmSearchSpec.Scope.ALL)
            rescue(panel, "范围切换为「综合搜索」", null, query.withScope(JmSearchSpec.Scope.ALL));
        rescue(panel, "重置全部筛选并浏览最新", null, browse(JmSearchSpec.Sort.LATEST));
        results.addView(panel, line(WRAP, 8));
    }

    private void rescue(LinearLayout panel, String action, String negative, JmSearchSpec.Query next) {
        LinearLayout item = row();
        item.setBackground(UiKit.cardRipple(activity, UiKit.SURFACE_2, UiKit.BORDER, 14));
        item.setPadding(dp(11), 0, dp(9), 0);
        TextView label = text(action, 12.5f, UiKit.TEXT_PRIMARY);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(label, weight(WRAP, 1, 0));
        if (negative != null) {
            TextView chip = tagLabel(negative, true, false);
            chip.setSingleLine();
            chip.setMaxWidth(dp(88));
            chip.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(chip);
        }
        item.addView(icon(UiKit.IC_CHEVRON_RIGHT, 17, UiKit.ACCENT), new LayoutParams(dp(22), dp(20)));
        click(item, () -> restore(next));
        panel.addView(item, line(dp(46), 8));
        rise(item, (panel.getChildCount() - 4) * 70L, 450);
    }

    private final class ResultAdapter extends BaseAdapter {
        @Override public int getCount() { return hits.size(); }
        @Override public JmClient.SearchHit getItem(int position) { return hits.get(position); }
        @Override public long getItemId(int position) { return Long.parseLong(getItem(position).id); }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            ResultRow row = recycled == null ? new ResultRow() : (ResultRow) recycled.getTag();
            row.bind(getItem(position));
            return row.container;
        }
    }

    private CharSequence highlight(String value) {
        String term = submitted == null ? "" : submitted.keyword;
        if (term.isEmpty() || term.length() > value.length()) return value;
        SpannableString result = null;
        for (int i = 0; i <= value.length() - term.length(); i++) {
            if (!value.regionMatches(true, i, term, 0, term.length())) continue;
            if (result == null) result = new SpannableString(value);
            result.setSpan(new ForegroundColorSpan(UiKit.ACCENT_END), i, i + term.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i += term.length() - 1;
        }
        return result == null ? value : result;
    }

    private final class ResultRow {
        final LinearLayout container = column();
        final LinearLayout card = row(), open = row();
        final ImageView cover = new ImageView(activity);
        final CheckBox check = new CheckBox(activity);
        final TextView title, author, number, category, subCategory, date;
        final ImageView quick;
        JmClient.SearchHit hit;
        Future<?> request;
        int coverVersion;
        boolean failed, binding;

        ResultRow() {
            container.setTag(this);
            container.addView(card, line(WRAP, 8));
            card.setPadding(dp(10), dp(10), dp(8), dp(10));
            card.addView(open, weight(WRAP, 1, 0));
            open.setBackground(UiKit.iconRipple(activity, 12));
            click(open, () -> details(hit));

            FrameLayout frame = new FrameLayout(activity);
            frame.setBackground(UiKit.shape(activity, UiKit.SURFACE_2, UiKit.BORDER, 1, 12));
            frame.setClipToOutline(true);
            frame.addView(icon(UiKit.IC_IMAGE, 26, UiKit.TEXT_MUTED), new FrameLayout.LayoutParams(MATCH, MATCH));
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(cover, new FrameLayout.LayoutParams(MATCH, MATCH));
            open.addView(frame, new LayoutParams(dp(68), dp(92)));

            LinearLayout metadata = column();
            metadata.setPadding(0, 0, dp(5), 0);
            open.addView(metadata, weight(WRAP, 1, 10));
            title = bold("", 14.5f, UiKit.TEXT_PRIMARY);
            title.setLineSpacing(dp(2), 1f);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            metadata.addView(title);
            UiKit.FlowLayout labels = new UiKit.FlowLayout(activity, 4, 3);
            number = micro("", UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, UiKit.ACCENT);
            category = micro("", UiKit.SURFACE_2, UiKit.BORDER, UiKit.TEXT_SECONDARY);
            subCategory = micro("", UiKit.INSET, UiKit.BORDER, UiKit.TEXT_SECONDARY);
            labels.addView(number);
            labels.addView(category);
            labels.addView(subCategory);
            metadata.addView(labels, line(WRAP, 6));
            LinearLayout byline = row();
            author = text("", 11.5f, UiKit.TEXT_SECONDARY);
            author.setSingleLine();
            author.setEllipsize(TextUtils.TruncateAt.END);
            byline.addView(author, weight(WRAP, 1, 0));
            date = text("", 11.5f, UiKit.TEXT_MUTED);
            byline.addView(date);
            metadata.addView(byline, line(WRAP, 6));

            LinearLayout actions = column();
            actions.setGravity(Gravity.CENTER_HORIZONTAL);
            check.setButtonDrawable(UiKit.createCustomCheckboxDrawable(activity));
            check.setButtonTintList(null);
            check.setPadding(0, 0, 0, 0);
            check.setBackground(UiKit.iconRipple(activity, 999));
            press(check, .88f);
            check.setOnCheckedChangeListener((button, checked) -> {
                if (binding || !active()) return;
                if (checked) selectedIds.add(hit.id);
                else selectedIds.remove(hit.id);
                selection(checked);
                bounce(check, .82f, 2.6f);
                updateDock();
            });
            actions.addView(check, new LayoutParams(dp(48), dp(48)));
            quick = iconButton(UiKit.IC_DOWNLOAD, "", () -> {
                if (onAction.onStartDownload(Collections.singletonList(hit.id))) dismiss();
            });
            actions.addView(quick, new LayoutParams(dp(44), dp(44)));
            card.addView(actions, new LayoutParams(dp(48), WRAP));
        }

        void bind(JmClient.SearchHit next) {
            if (hit != next) {
                releaseCover();
                failed = false;
                hit = next;
                check.animate().cancel();
                check.setScaleX(1);
                check.setScaleY(1);
                title.setText(highlight(hit.title));
                number.setText("JM " + hit.id);
                category.setText(hit.categoryTitle);
                category.setVisibility(hit.categoryTitle.isEmpty() ? View.GONE : View.VISIBLE);
                subCategory.setText(hit.subCategoryTitle);
                subCategory.setVisibility(hit.subCategoryTitle.isEmpty() ? View.GONE : View.VISIBLE);
                date.setText(hit.displayDate.isEmpty() ? "" : "  " + hit.displayDate);
                open.setContentDescription(hit.title + "，JM " + hit.id + "，" + hit.author + "，查看详情");
                check.setContentDescription("选择下载 " + hit.title);
                quick.setContentDescription("立即下载 " + hit.title);
                Bitmap cached = covers.get(hit.id);
                if (cached != null) display(cached, false);
                // Do not animate another album's selection into this card.
                UiKit.finishSelectionAnimation(card);
                card.setBackground(null);
            }
            syncSelection();
            syncAuthor();
        }

        void syncSelection() {
            binding = true;
            check.setChecked(selectedIds.contains(hit.id));
            binding = false;
            selection(check.isChecked());
        }

        void syncAuthor() {
            boolean busy = hit.id.equals(detailId);
            open.setEnabled(!busy);
            author.setText(busy ? "正在读取详情…" : highlight("作者 · " + (hit.author.isEmpty() ? "未知" : hit.author)));
        }

        void selection(boolean checked) {
            UiKit.animateCardSelection(card, checked, 16, UiKit.SURFACE_1, UiKit.BORDER);
        }

        void releaseCover() {
            if (request != null) {
                coverVersion++;
                request.cancel(true);
                request = null;
            }
            if (cover.getDrawable() != null) {
                cover.animate().cancel();
                cover.setImageDrawable(null);
            }
        }

        void display(Bitmap bitmap, boolean fade) {
            cover.setImageBitmap(bitmap);
            cover.setAlpha(1f);
            if (fade && motion()) {
                cover.setAlpha(0f);
                cover.animate().alpha(1).setDuration(220).start();
            }
        }
    }

    private TextView micro(String name, int fill, int edge, int ink) {
        TextView view = bold(name, 11, ink);
        view.setBackground(UiKit.shape(activity, fill, edge, 1, 8));
        view.setPadding(dp(5), dp(2), dp(5), dp(2));
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private void scheduleCovers() {
        if (closed || hits.isEmpty()) return;
        ui.removeCallbacks(updateCovers);
        ui.post(updateCovers);
    }

    private void visibleRows(Consumer<ResultRow> action) {
        if (scroll == null) return;
        for (int i = 0; i < scroll.getChildCount(); i++) {
            Object tag = scroll.getChildAt(i).getTag();
            if (tag instanceof ResultRow) action.accept((ResultRow) tag);
        }
    }

    private void refreshCovers() {
        if (!active() || hits.isEmpty() || scroll.getHeight() <= 0) return;
        visibleRows(row -> {
            if (row.request != null || row.failed || row.cover.getDrawable() != null) return;
            String id = row.hit.id;
            if (!loadedIds.contains(id)) return;
            Bitmap cached = covers.get(id);
            if (cached != null) {
                row.display(cached, false);
                return;
            }
            int limit = Math.min(280, dp(120));
            ExecutorService pool = coverIo;
            JmClient images = client.forCoverRequests(() -> pool.isShutdown() || timedOut());
            int version = row.coverVersion;
            WeakReference<ResultRow> target = new WeakReference<>(row);
            row.request = run(coverIo, searchGeneration, () -> JmClient.loadCoverBitmap(images, id, limit),
                    (dialog, bitmap) -> dialog.coverReady(target.get(), id, version, bitmap));
        });
    }

    private void coverReady(ResultRow row, String id, int version, Bitmap bitmap) {
        if (row == null || row.coverVersion != version || row.request == null || !id.equals(row.hit.id)) return;
        row.request = null;
        if (bitmap == null) row.failed = true;
        else {
            covers.put(id, bitmap);
            row.display(bitmap, true);
        }
    }

    private void details(JmClient.SearchHit hit) {
        if (activeDetailsDialog != null) return;
        if (detailTask != null) {
            hint("正在读取作品详情，请稍候");
            return;
        }
        hideKeyboard();
        AlbumInfo cached = albums.get(hit.id);
        if (cached != null) {
            openDetails(cached);
            return;
        }
        detailId = hit.id;
        visibleRows(ResultRow::syncAuthor);
        JmClient session = client;
        detailTask = run(detailIo, searchGeneration, () -> AlbumInfo.from(hit.id, session.album(hit.id)),
                (dialog, info) -> dialog.detailsReady(hit, info));
    }

    private void detailsReady(JmClient.SearchHit hit, AlbumInfo info) {
        detailTask = null;
        detailId = null;
        visibleRows(ResultRow::syncAuthor);
        if (info != null) albums.put(hit.id, info);
        openDetails(info == null ? hit.toFallbackAlbumInfo() : info);
    }

    private void openDetails(AlbumInfo info) {
        JmClient images = client.forCoverRequests(detailIo::isShutdown);
        activeDetailsDialog = AlbumDetails.show(activity, info, covers.get(info.id), detailIo,
                () -> JmClient.loadCoverBitmap(images, info.id, 1600));
        if (activeDetailsDialog != null) activeDetailsDialog.setOnDismissListener(d -> {
            if (activeDetailsDialog == d) activeDetailsDialog = null;
        });
    }

    private void buildDock() {
        dock = column();
        dock.setClickable(true);
        dock.setPadding(dp(10), 0, dp(10), dp(9));
        dock.setBackground(UiKit.shape(activity, UiKit.FLOATING_DOCK_BG, UiKit.FLOATING_DOCK_BORDER, 1, 20));
        dock.setElevation(dp(12));
        LinearLayout top = row();
        dockCount = bold("", 13, UiKit.ACCENT_END);
        dockCount.setPadding(dp(4), 0, 0, 0);
        dockCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        top.addView(dockCount, weight(WRAP, 1, 0));
        top.addView(link("全选当前", UiKit.IC_CHECK, () -> selectAll(true)));
        top.addView(link("清空", 0, () -> selectAll(false)));
        dock.addView(top, line(dp(44), 0));
        LinearLayout bottom = row();
        bottom.addView(button("解析预览", false, () -> {
            if (!selectedIds.isEmpty() && onAction.onImportPreview(new ArrayList<>(selectedIds))) dismiss();
        }), weight(dp(46), 2, 0));
        download = button("", true, () -> {
            if (!selectedIds.isEmpty() && onAction.onStartDownload(new ArrayList<>(selectedIds))) dismiss();
        });
        bottom.addView(download, weight(dp(46), 3, 8));
        dock.addView(bottom);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        lp.setMargins(dp(12), 0, dp(12), dp(9));
        root.addView(dock, lp);
        dock.setVisibility(View.GONE);
        dock.setAlpha(0);
    }

    private void selectAll(boolean checked) {
        selectedIds.clear();
        if (checked) selectedIds.addAll(loadedIds);
        visibleRows(ResultRow::syncSelection);
        updateDock();
    }

    private void updateDock() {
        int n = selectedIds.size();
        if (n > 0) {
            dockCount.setText("已选 " + n + " 部");
            download.setText(UiKit.iconText(activity, UiKit.IC_DOWNLOAD, 17, UiKit.ON_ACCENT, "立即下载 " + n + " 部"));
            if (dockVisible && motion()) rise(dockCount, 0, 190);
        }
        if (dockVisible == (n > 0)) return;
        dockVisible = n > 0;
        if (dockMotion != null) dockMotion.cancel();
        if (dockVisible) dock.setVisibility(View.VISIBLE);
        float target = dockVisible ? 1 : 0;
        if (!motion()) {
            placeDock(target);
            return;
        }
        dockMotion = ValueAnimator.ofFloat(dockProgress, target);
        dockMotion.setDuration(260);
        dockMotion.setInterpolator(new DecelerateInterpolator(2));
        dockMotion.addUpdateListener(a -> placeDock((float) a.getAnimatedValue()));
        dockMotion.start();
    }

    private void placeDock(float progress) {
        dockProgress = progress;
        dock.setTranslationY(dp(24) * (1 - progress));
        dock.setAlpha(progress);
        // Include both 44dp hit rows and the actual bottom margin in the inset.
        int inset = Math.max(dp(108), dock.getHeight() + dp(9));
        scroll.setPadding(0, 0, 0, dp(18) + Math.round((inset - dp(18)) * progress));
        if (progress == 0 && !dockVisible) dock.setVisibility(View.GONE);
    }

    // Only delivery on the main thread may reference the window. A catalogue refresh
    // belongs to the session, not to a particular page or query.
    private <T> Future<?> run(ExecutorService pool, int generation, Callable<T> job,
                              BiConsumer<SearchDialog, T> deliver) {
        WeakReference<SearchDialog> target = new WeakReference<>(this);
        Handler main = ui;
        return pool.submit(() -> {
            T result;
            DEADLINE.set(SystemClock.elapsedRealtime() + 45_000L);
            try {
                result = job.call();
            } catch (Exception failure) {
                result = null;
            } finally {
                DEADLINE.remove();
            }
            final T value = result;
            // Serialize the last post with teardown, even if a socket ignores interrupt.
            synchronized (main) {
                SearchDialog owner = target.get();
                if (owner == null || owner.closed || pool.isShutdown() || Thread.currentThread().isInterrupted()
                        || (generation != -1 && generation != owner.searchGeneration)) return;
                main.post(() -> {
                    SearchDialog dialog = target.get();
                    if (dialog != null && dialog.active() && (generation == -1 || generation == dialog.searchGeneration))
                        deliver.accept(dialog, value);
                });
            }
        });
    }

    private void cancelRequests() {
        if (searchTask != null) searchTask.cancel(true);
        if (detailTask != null) detailTask.cancel(true);
        searchTask = detailTask = null;
        detailId = null;
        ui.removeCallbacks(startFirstPage);
        ui.removeCallbacks(updateCovers);
        visibleRows(ResultRow::releaseCover);
    }

    private void clear(LinearLayout parent) {
        stopAnimations(parent);
        parent.removeAllViews();
    }

    private void stopAnimations(View view) {
        view.animate().cancel();
        UiKit.cancelHeightAnimation(view);
        UiKit.finishSelectionAnimation(view);
        if (view instanceof UiKit.LoopView) ((UiKit.LoopView) view).stop();
        if (view instanceof UiKit.SlidingPillGroup) ((UiKit.SlidingPillGroup) view).settle();
        if (view instanceof TagChip) ((TagChip) view).settle();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) stopAnimations(group.getChildAt(i));
        }
    }

    private void hideKeyboard() {
        if (input == null) return;
        InputMethodManager manager = activity.getSystemService(InputMethodManager.class);
        if (manager != null && input.getWindowToken() != null)
            manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
        custom.clearFocus();
    }

    private boolean active() {
        return !closed && !isDismissing() && isShowing() && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void teardownWorker() {
        if (closed) return;
        closed = true;
        ++searchGeneration;
        cancelRequests();
        searchIo.shutdownNow();
        coverIo.shutdownNow();
        tagIo.shutdownNow();
        detailIo.shutdownNow();
        if (dockMotion != null) dockMotion.cancel();
        UiKit.finishShake(customRow);
        if (root != null) stopAnimations(root);
        if (activeDetailsDialog instanceof UiKit.AnimatedBottomSheet)
            ((UiKit.AnimatedBottomSheet) activeDetailsDialog).dismissImmediately();
        else if (activeDetailsDialog != null) activeDetailsDialog.dismiss();
        activeDetailsDialog = null;
        hideKeyboard();
        synchronized (ui) { ui.removeCallbacksAndMessages(null); }
        covers.evictAll();
        albums.evictAll();
        firstPages.evictAll();
        // ListView still owns the adapter while the dismissal animation is running.
        if (scroll != null) scroll.setAdapter(null);
        hits.clear();
        loadedIds.clear();
    }

    @Override public void show() {
        if (closed || isShowing()) return;
        if (activity.isFinishing() || activity.isDestroyed()) {
            dismissImmediately();
            return;
        }
        try {
            super.show();
            if (active() && activity.checkSelfPermission(android.Manifest.permission.INTERNET)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED)
                run(tagIo, -1, client::fetchTagGroups, SearchDialog::refreshedGroups);
        } catch (WindowManager.BadTokenException gone) {
            dismissImmediately();
        }
    }

    @Override protected void onDismissStarted() { teardownWorker(); }

    @Override protected void onStop() {
        teardownWorker();
        super.onStop();
    }

    private int dp(int value) { return UiKit.dp(activity, value); }
    private boolean motion() { return !closed && UiKit.animatorsEnabled(activity); }
    private void hint(String message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private LayoutParams line(int height, int top) {
        LayoutParams lp = new LayoutParams(MATCH, height);
        lp.topMargin = dp(top);
        return lp;
    }

    private LayoutParams weight(int height, float weight, int gap) {
        LayoutParams lp = new LayoutParams(0, height, weight);
        lp.leftMargin = dp(gap);
        return lp;
    }

    private TextView text(String label, float size, int color) {
        TextView view = new TextView(activity);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setText(label);
        view.setIncludeFontPadding(false);
        return view;
    }

    private TextView bold(String label, float size, int color) {
        TextView view = text(label, size, color);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private ImageView icon(int kind, int size, int color) {
        ImageView icon = new ImageView(activity);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageDrawable(UiKit.vectorIcon(activity, kind, size, color));
        return icon;
    }

    private ImageView iconButton(int kind, String description, Runnable action) {
        ImageView view = icon(kind, 20, kind == UiKit.IC_CLEAR ? UiKit.TEXT_SECONDARY : UiKit.ACCENT);
        view.setBackground(UiKit.buttonDrawable(activity, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, 999, false));
        view.setContentDescription(description);
        click(view, action);
        return view;
    }

    private TextView button(String label, boolean primary, Runnable action) {
        TextView button = bold(label, 13.5f, primary ? UiKit.ON_ACCENT : UiKit.TEXT_PRIMARY);
        button.setGravity(Gravity.CENTER);
        button.setBackground(UiKit.buttonDrawable(activity, UiKit.SURFACE_2, UiKit.BORDER_HIGHLIGHT, 14, primary));
        click(button, action);
        return button;
    }

    private TextView link(String label, int kind, Runnable action) {
        TextView link = text(label, 12, UiKit.TEXT_SECONDARY);
        if (kind != 0) link.setText(UiKit.iconText(activity, kind, 15, UiKit.TEXT_SECONDARY, label));
        link.setPadding(dp(7), 0, dp(7), 0);
        link.setMinHeight(dp(44));
        link.setMinWidth(dp(44));
        link.setGravity(Gravity.CENTER);
        link.setBackground(UiKit.iconRipple(activity, 14));
        click(link, action);
        return link;
    }

    private void click(View view, Runnable action) {
        view.setFocusable(true);
        view.setOnClickListener(v -> { if (active()) action.run(); });
        UiKit.attachSpringPress(view);
    }

    private void press(View view, float scale) {
        view.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (motion() && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL)) {
                boolean down = action == MotionEvent.ACTION_DOWN;
                v.animate().scaleX(down ? scale : 1).scaleY(down ? scale : 1)
                        .setDuration(down ? 80 : 180).setInterpolator(new DecelerateInterpolator()).start();
            }
            return false;
        });
    }

    private void pop(View view, float from, float tension) {
        if (!motion()) {
            view.setScaleX(1);
            view.setScaleY(1);
            view.setAlpha(1);
            return;
        }
        view.animate().cancel();
        view.setAlpha(0);
        view.setScaleX(from);
        view.setScaleY(from);
        view.animate().scaleX(1).scaleY(1).alpha(1).setDuration(240)
                .setInterpolator(new OvershootInterpolator(tension)).start();
    }

    private void bounce(View view, float from, float tension) {
        if (!motion()) return;
        view.animate().cancel();
        view.setScaleX(from);
        view.setScaleY(from);
        view.animate().scaleX(1).scaleY(1).setDuration(220)
                .setInterpolator(new OvershootInterpolator(tension)).start();
    }

    private void rise(View view, long delay, long duration) {
        if (!motion()) return;
        view.animate().cancel();
        view.setTranslationY(dp(14));
        view.setAlpha(0);
        view.animate().translationY(0).alpha(1).setStartDelay(delay).setDuration(duration)
                .setInterpolator(duration == 450 ? new OvershootInterpolator(1.2f) : new DecelerateInterpolator(2.2f))
                .start();
    }
}
