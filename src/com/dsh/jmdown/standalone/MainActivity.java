package com.dsh.jmdown.standalone;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 12;
    private static final int REQUEST_PICK_DIR = 13;
    private static final int REQUEST_STORAGE = 11;
    private static final int MAX_THREADS = 12;
    private static final int PROGRESS_SCALE = 100;

    private LinearLayout topBar;
    private View topBarDivider;
    private boolean topBarElevated;

    private Button cancelButton;
    private boolean destroyed;
    private long dispatchPendingUntil;
    private long dispatchStartedAt;
    private ScrollView homeScroll;
    private EditText idsInput;
    private TextView pasteChip;
    private TextView clearInputChip;

    private boolean logExpanded;
    private LinearLayout logToggleRow;
    private TextView logSummaryLine;
    private View logChevron;
    private FrameLayout logContainer;
    private TextView logText;

    private Button parseButton;
    private TextView parseStatus;
    private boolean parsing;

    private UiKit.PulsingDotView pulsingDot;
    private ProgressBar progress;
    private ValueAnimator progressAnimator;
    private int lastRenderedProgress;
    private int lastTotalForPercent;
    private TextView progressPercent;
    private TextView progressText;
    private TextView statusBadge;

    private Button resultButton, selectAllButton, clearSelectionButton;
    private TextView selectionSummary, formatHint;
    private CheckBox imagesFormat, pdfFormat, zipFormat;
    private LinearLayout saveDirChip;
    private View saveDirIcon;
    private TextView saveDirText;
    private String customDownloadDir = "";
    private boolean taskBusy;
    private boolean previewVisible;
    private JmClient resultClient;
    private AlbumBatchPreview.Result preview;

    private final ExecutorService detailCoverIo = Executors.newSingleThreadExecutor();
    private LinearLayout resultCard;
    private BatchCoverList batchResults;
    private int batchCoverGeneration;
    private Future<?> batchCoverTask;
    private final ExecutorService batchCoverIo = Executors.newSingleThreadExecutor();
    private boolean resumed;
    private int dialogGeneration;
    private SearchDialog searchDialog;
    private final List<Dialog> dialogs = new ArrayList<>();
    private Button startButton;
    private TextView statusText;
    private LinearLayout threadChip;
    private TextView threadChipText, threadBadge;
    private View threadChevron;
    private LinearLayout threadDrawer;
    private UiKit.ThreadRulerSliderView threadRuler;
    private boolean threadExpanded;
    private int threads;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicBoolean refreshing = new AtomicBoolean(false);
    private final ExecutorService parseIo = Executors.newSingleThreadExecutor();
    private String logKey = "";
    private String cachedLog = "";
    private String visibleLog = "尚无任务";

    private boolean canUseUi() {
        return !destroyed && !isFinishing() && !isDestroyed();
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!resumed || !canUseUi()) return;
            refreshState();
            ui.postDelayed(this, 800L);
        }
    };

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        getWindow().setStatusBarColor(UiKit.TOPBAR);
        getWindow().setNavigationBarColor(UiKit.BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setNavigationBarContrastEnforced(false);
        }

        SharedPreferences sharedPreferences = getSharedPreferences("native-ui", MODE_PRIVATE);
        String threadValue = bundle == null
                ? sharedPreferences.getString(DownloadService.EXTRA_THREADS, "4")
                : bundle.getString(DownloadService.EXTRA_THREADS, "4");
        try {
            this.threads = Math.max(1, Math.min(MAX_THREADS, Integer.parseInt(threadValue.trim())));
        } catch (NumberFormatException e) {
            this.threads = 4;
        }
        this.logExpanded = bundle != null && bundle.getBoolean("logExpanded");
        String rawCustomDir = bundle == null || !bundle.containsKey(DownloadPaths.PREF_CUSTOM_DIR)
                ? sharedPreferences.getString(DownloadPaths.PREF_CUSTOM_DIR, "")
                : bundle.getString(DownloadPaths.PREF_CUSTOM_DIR, "");
        String normalizedCustomDir = DownloadPaths.normalizeUserPath(rawCustomDir);
        this.customDownloadDir = normalizedCustomDir == null ? rawCustomDir : normalizedCustomDir;

        buildScreen();
        String initialIds = bundle == null
                ? sharedPreferences.getString(DownloadService.EXTRA_IDS, "")
                : bundle.getString(DownloadService.EXTRA_IDS, "");
        this.idsInput.setText(initialIds);
        syncClearChipVisibility(initialIds != null && !initialIds.trim().isEmpty(), false);
        setBusy(DownloadService.isRunning());

        if (getLastNonConfigurationInstance() instanceof SavedPreview) {
            SavedPreview saved = (SavedPreview) getLastNonConfigurationInstance();
            showBatchResults(saved.result, saved.client, false);
            batchResults.restoreSelection(saved.selected);
            updateSelection();
        } else if (bundle != null && bundle.getBoolean("hadPreview")) {
            // Process death: never silently download the entire original list.
            previewVisible = true;
            resultCard.setVisibility(View.VISIBLE);
            showParseStatus("请重新解析并确认勾选的作品", UiKit.ACCENT, false);
            updateSelection();
        }

        this.idsInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable text) {
                boolean hasText = text != null && text.toString().trim().length() > 0;
                syncClearChipVisibility(hasText, true);
                if (previewVisible) {
                    previewVisible = false;
                    preview = null;
                    resultClient = null;
                    updateSelection();
                    hideParseStatus(true);
                    UiKit.animateHeight(resultCard, false, 240L, () -> {
                        if (!previewVisible && !parsing) clearBatchCovers();
                    });
                }
            }
        });
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.setFocusableInTouchMode(true);
        setContentView(root);

        buildTopBar(root);

        ScrollView scrollView = new ScrollView(this);
        this.homeScroll = scrollView;
        scrollView.setFillViewport(true);
        scrollView.setClipToPadding(false);
        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                updateTopBarElevation(scrollY > dp(6)));
        root.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));

        FrameLayout frameLayout = new FrameLayout(this);
        scrollView.addView(frameLayout, new FrameLayout.LayoutParams(-1, -2));

        LinearLayout column = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(
                        Math.min(View.MeasureSpec.getSize(widthSpec), dp(600)),
                        View.MeasureSpec.EXACTLY), heightSpec);
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(12), dp(16), dp(22));
        frameLayout.addView(column, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // ── 区域 1：Hero 快捷输入与配置工作台 ──
        buildHeroWorkbench(column);

        // ── 区域 2：批量解析画廊（ValueAnimator 平滑展开/收起） ──
        buildResult(column);

        // ── 区域 3：一体化脉冲任务控制台 + 真高度动画日志底舱 ──
        buildTaskConsole(column);

        renderLog(false);
        root.requestFocus();
    }

    private void buildTopBar(LinearLayout parent) {
        LinearLayout bar = new LinearLayout(this);
        this.topBar = bar;
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(9), dp(14), dp(9));
        bar.setMinimumHeight(dp(60));
        bar.setBackgroundColor(UiKit.TOPBAR);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        View mascotView = new MascotView(this);
        LinearLayout.LayoutParams mascotLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        mascotLp.setMarginEnd(dp(11));
        bar.addView(mascotView, mascotLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView brand = heading("JM 下载独立版", 19);
        brand.setLetterSpacing(-0.02f);
        titleCol.addView(brand);
        TextView sub = label("独立漫画下载引擎", 11f, UiKit.TEXT_MUTED);
        sub.setLineSpacing(0f, 1f);
        titleCol.addView(sub);
        bar.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        // Minimalist dual 44dp circular frosted-obsidian toolbar buttons
        Button searchBtn = createToolbarCircleIcon(R.drawable.ic_search, "搜索作品", v -> showSearch());
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        sLp.setMarginEnd(dp(8));
        bar.addView(searchBtn, sLp);

        Button toolsBtn = createToolbarCircleIcon(R.drawable.ic_tools, "更多工具", v -> showToolsSheet());
        bar.addView(toolsBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        View divider = new View(this);
        this.topBarDivider = divider;
        divider.setBackgroundColor(UiKit.BORDER_SUBTLE);
        divider.setAlpha(0f);
        parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void updateTopBarElevation(boolean elevated) {
        if (topBarElevated == elevated || topBar == null || topBarDivider == null) return;
        topBarElevated = elevated;
        topBar.setBackgroundColor(elevated ? UiKit.TOPBAR_SCROLLED : UiKit.TOPBAR);
        getWindow().setStatusBarColor(elevated ? UiKit.TOPBAR_SCROLLED : UiKit.TOPBAR);
        topBarDivider.animate().cancel();
        topBarDivider.animate()
                .alpha(elevated ? 1f : 0f)
                .setDuration(UiKit.animDuration(this, 180L))
                .start();
    }

    private Button createToolbarCircleIcon(int iconRes, String desc, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText("");
        btn.setContentDescription(desc);
        btn.setMinWidth(dp(44));
        btn.setMinimumWidth(dp(44));
        btn.setMinHeight(dp(44));
        btn.setMinimumHeight(dp(44));
        btn.setBackground(UiKit.buttonDrawable(this, UiKit.SURFACE_2, UiKit.BORDER, 999, false));
        btn.setStateListAnimator(null);
        Drawable drawable = getDrawable(iconRes);
        if (drawable != null) {
            drawable.setBounds(0, 0, dp(20), dp(20));
            btn.setPadding(dp(12), 0, dp(12), 0);
            btn.setCompoundDrawables(drawable, null, null, null);
        }
        UiKit.attachSpringPress(btn);
        btn.setOnClickListener(listener);
        return btn;
    }

    private void buildHeroWorkbench(LinearLayout column) {
        LinearLayout inputCard = card(column);

        // Input header + Paste / Clear micro capsules
        LinearLayout inputHeader = new LinearLayout(this);
        inputHeader.setOrientation(LinearLayout.HORIZONTAL);
        inputHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = heading("作品 ID 或链接", 15);
        inputHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));

        this.pasteChip = createInputActionChip("粘贴", UiKit.IC_PASTE, UiKit.ACCENT_LABEL, v -> pasteFromClipboard());
        inputHeader.addView(this.pasteChip);

        this.clearInputChip = createInputActionChip("清空", UiKit.IC_CLEAR, UiKit.TEXT_SECONDARY, v -> {
            if (!idsInput.isEnabled()) return;
            idsInput.setText("");
            idsInput.setError(null);
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(-2, dp(36));
        clrLp.setMarginStart(dp(6));
        this.clearInputChip.setLayoutParams(clrLp);
        this.clearInputChip.setVisibility(View.GONE);
        inputHeader.addView(this.clearInputChip);

        inputCard.addView(inputHeader);

        this.idsInput = new EditText(this);
        this.idsInput.setId(1001);
        // The text is already saved explicitly. Restoring it a second time clears the preview.
        this.idsInput.setSaveEnabled(false);
        heading.setLabelFor(this.idsInput.getId());
        this.idsInput.setTextColor(UiKit.TEXT_PRIMARY);
        this.idsInput.setHintTextColor(UiKit.TEXT_MUTED);
        this.idsInput.setHint("支持粘贴多个 ID 或链接，空格或换行分隔");
        this.idsInput.setTextSize(15f);
        this.idsInput.setLineSpacing(dp(4), 1f);
        this.idsInput.setInputType(655361);
        this.idsInput.setMinLines(2);
        this.idsInput.setMaxLines(4);
        this.idsInput.setGravity(Gravity.TOP | Gravity.START);
        this.idsInput.setBackground(UiKit.focusInputBg(this, 15));
        this.idsInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(-1, -2);
        inputLp.topMargin = dp(10);
        inputCard.addView(this.idsInput, inputLp);

        // Recessed output format segmented tray
        buildFormatsAndThreads(inputCard);

        // Action CTA row
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionRowLp = new LinearLayout.LayoutParams(-1, -2);
        actionRowLp.topMargin = dp(14);
        inputCard.addView(actionRow, actionRowLp);

        this.parseButton = addButton(actionRow, "解析预览", v -> parseAlbum(), false);
        this.startButton = addButton(actionRow, "开始下载", v -> startFromCurrentSelection(), true);
        this.startButton.setText(UiKit.iconText(this, UiKit.IC_PLAY, 14, UiKit.ON_ACCENT, "开始下载"));

        // Smooth height-animated parse status banner
        this.parseStatus = label("", 12.5f, UiKit.ACCENT);
        this.parseStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        this.parseStatus.setVisibility(View.GONE);
        this.parseStatus.setBackground(UiKit.shape(this, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, 1f, 12));
        this.parseStatus.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(-1, -2);
        psLp.topMargin = dp(12);
        inputCard.addView(this.parseStatus, psLp);
    }

    private TextView createInputActionChip(String text, int iconKind, int textColor, View.OnClickListener listener) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(12f);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setTextColor(textColor);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(dp(36));
        chip.setPadding(dp(11), 0, dp(11), 0);
        chip.setCompoundDrawables(UiKit.vectorIcon(this, iconKind, 14, textColor), null, null, null);
        chip.setCompoundDrawablePadding(dp(5));
        chip.setBackground(UiKit.buttonDrawable(this, UiKit.SURFACE_2, UiKit.BORDER, 999, false));
        chip.setClickable(true);
        chip.setFocusable(true);
        UiKit.attachSpringPress(chip);
        chip.setOnClickListener(listener);
        chip.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(36)));
        return chip;
    }

    private void syncClearChipVisibility(boolean show, boolean animate) {
        if (clearInputChip == null) return;
        clearInputChip.animate().cancel();
        if (show) {
            boolean wasVisible = clearInputChip.getVisibility() == View.VISIBLE;
            clearInputChip.setVisibility(View.VISIBLE);
            if (animate && !wasVisible && UiKit.animatorsEnabled(this)) {
                clearInputChip.setAlpha(0f);
                clearInputChip.setScaleX(0.86f);
                clearInputChip.setScaleY(0.86f);
                clearInputChip.animate()
                        .alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(new DecelerateInterpolator(2f))
                        .start();
            } else {
                clearInputChip.setAlpha(1f);
                clearInputChip.setScaleX(1f);
                clearInputChip.setScaleY(1f);
            }
        } else {
            if (clearInputChip.getVisibility() == View.GONE) return;
            if (animate && UiKit.animatorsEnabled(this)) {
                clearInputChip.animate()
                        .alpha(0f).scaleX(0.86f).scaleY(0.86f)
                        .setDuration(140L)
                        .withEndAction(() -> clearInputChip.setVisibility(View.GONE))
                        .start();
            } else {
                clearInputChip.setVisibility(View.GONE);
            }
        }
    }

    private void pasteFromClipboard() {
        if (!canUseUi() || !idsInput.isEnabled()) return;
        try {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            toast(applyClip(cm == null ? null : cm.getPrimaryClip()) ? "已粘贴" : "剪贴板暂无文本");
        } catch (RuntimeException ignored) {
            toast("无法读取剪贴板");
        }
    }

    boolean applyClip(ClipData clip) {
        if (clip == null || clip.getItemCount() == 0) return false;
        CharSequence raw = clip.getItemAt(0).coerceToText(this);
        String text = raw == null ? "" : raw.toString().trim();
        if (text.isEmpty()) return false;
        // Calling setText again invalidates the preview and its download selection.
        if (!TextUtils.equals(idsInput.getText(), text)) idsInput.setText(text);
        idsInput.setSelection(idsInput.length());
        idsInput.setError(null);
        flashInputHighlight();
        return true;
    }

    private void flashInputHighlight() {
        if (!UiKit.animatorsEnabled(this) || idsInput == null) return;
        idsInput.setBackground(UiKit.shape(this, UiKit.ACCENT_SOFT, UiKit.ACCENT, 1.5f, 15));
        ui.postDelayed(() -> {
            if (canUseUi() && idsInput != null) {
                idsInput.setBackground(UiKit.focusInputBg(this, 15));
            }
        }, 260L);
    }

    private void buildFormatsAndThreads(LinearLayout card) {
        LinearLayout labelRow = new LinearLayout(this);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(-1, -2);
        lrLp.topMargin = dp(14);
        labelRow.addView(label("输出格式", 12.5f, UiKit.TEXT_SECONDARY), new LinearLayout.LayoutParams(0, -2, 1f));
        labelRow.addView(label("可多选组合", 11.5f, UiKit.TEXT_MUTED));
        card.addView(labelRow, lrLp);

        // Recessed segmented tray (#0F1219, r=14dp)
        LinearLayout tray = new LinearLayout(this);
        tray.setOrientation(LinearLayout.HORIZONTAL);
        tray.setGravity(Gravity.CENTER_VERTICAL);
        tray.setBackground(UiKit.shape(this, UiKit.INSET, UiKit.BORDER_SUBTLE, 1f, 15));
        tray.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams trayLp = new LinearLayout.LayoutParams(-1, -2);
        trayLp.topMargin = dp(8);
        card.addView(tray, trayLp);

        SharedPreferences preferences = getSharedPreferences("native-ui", MODE_PRIVATE);
        int previous = OutputFormats.IMAGES | (preferences.getBoolean(DownloadService.EXTRA_EXPORT_PDF, false) ? OutputFormats.PDF : 0);
        int formats = preferences.getInt(DownloadService.EXTRA_FORMATS, previous) & OutputFormats.ALL;
        if (formats == 0) formats = OutputFormats.IMAGES;

        imagesFormat = formatSegment(tray, "图片", UiKit.IC_IMAGE, (formats & OutputFormats.IMAGES) != 0, false);
        pdfFormat = formatSegment(tray, "PDF", UiKit.IC_PDF, (formats & OutputFormats.PDF) != 0, true);
        zipFormat = formatSegment(tray, "ZIP", UiKit.IC_ZIP, (formats & OutputFormats.ZIP) != 0, true);

        android.widget.CompoundButton.OnCheckedChangeListener changed = (button, checked) -> {
            int kind = button == imagesFormat ? UiKit.IC_IMAGE : button == pdfFormat ? UiKit.IC_PDF : UiKit.IC_ZIP;
            styleFormatSegment((CheckBox) button, kind, checked, true);
            int mask = currentFormats();
            if (mask != 0) preferences.edit().putInt(DownloadService.EXTRA_FORMATS, mask).apply();
            updateFormatHint();
            updateSelection();
        };
        imagesFormat.setOnCheckedChangeListener(changed);
        pdfFormat.setOnCheckedChangeListener(changed);
        zipFormat.setOnCheckedChangeListener(changed);

        // Save location tactile bar (>= 44dp touch target)
        this.saveDirChip = buildSaveDirChip();
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(-1, -2);
        sdLp.topMargin = dp(10);
        card.addView(this.saveDirChip, sdLp);

        // Config bottom row: format hint + ⚡ N 线程 › pill
        LinearLayout configRow = new LinearLayout(this);
        configRow.setOrientation(LinearLayout.HORIZONTAL);
        configRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(-1, -2);
        crLp.topMargin = dp(10);
        card.addView(configRow, crLp);

        formatHint = label("", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams fhLp = new LinearLayout.LayoutParams(0, -2, 1f);
        fhLp.setMarginEnd(dp(10));
        configRow.addView(formatHint, fhLp);

        this.threadChip = buildThreadChip();
        configRow.addView(this.threadChip, new LinearLayout.LayoutParams(-2, dp(44)));
        buildThreadDrawer(card);

        updateSaveDirDisplay();
        updateFormatHint();
    }

    private LinearLayout buildSaveDirChip() {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setMinimumHeight(dp(46));
        chip.setPadding(dp(12), dp(8), dp(10), dp(8));
        chip.setBackground(UiKit.buttonDrawable(this, UiKit.SURFACE_2, UiKit.BORDER, 14, false));
        chip.setClickable(true);
        chip.setFocusable(true);
        UiKit.attachSpringPress(chip);

        this.saveDirIcon = new View(this);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        iconLp.setMarginEnd(dp(8));
        chip.addView(this.saveDirIcon, iconLp);

        TextView caption = label("保存位置", 12.5f, UiKit.TEXT_MUTED);
        caption.setLineSpacing(0f, 1f);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(-2, -2);
        capLp.setMarginEnd(dp(10));
        chip.addView(caption, capLp);

        this.saveDirText = new TextView(this);
        this.saveDirText.setTextSize(13f);
        this.saveDirText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        this.saveDirText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        this.saveDirText.setMaxLines(1);
        this.saveDirText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        chip.addView(this.saveDirText, new LinearLayout.LayoutParams(0, -2, 1f));

        View chev = new View(this);
        chev.setBackground(UiKit.vectorIcon(this, UiKit.IC_CHEVRON_RIGHT, 15, UiKit.TEXT_MUTED));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        cLp.setMarginStart(dp(4));
        chip.addView(chev, cLp);

        chip.setOnClickListener(v -> showOutputDirSheet());
        return chip;
    }

    private void updateSaveDirDisplay() {
        if (saveDirChip == null || saveDirIcon == null || saveDirText == null) return;
        boolean custom = DownloadPaths.isCustom(this.customDownloadDir);
        if (custom) {
            saveDirChip.setBackground(UiKit.buttonDrawable(this, UiKit.SELECTED_CARD_BG, UiKit.ACCENT_BORDER, 14, false));
            saveDirIcon.setBackground(UiKit.vectorIcon(this, UiKit.ICON_FOLDER, 16, UiKit.ACCENT));
            saveDirText.setTextColor(UiKit.ACCENT_LABEL);
        } else {
            saveDirChip.setBackground(UiKit.buttonDrawable(this, UiKit.SURFACE_2, UiKit.BORDER, 14, false));
            saveDirIcon.setBackground(UiKit.vectorIcon(this, UiKit.ICON_FOLDER, 16, UiKit.TEXT_SECONDARY));
            saveDirText.setTextColor(UiKit.TEXT_PRIMARY);
        }
        saveDirText.setText(DownloadPaths.shortDisplay(this.customDownloadDir));
        saveDirChip.setContentDescription("保存位置：" + saveDirText.getText());
    }

    private LinearLayout buildThreadChip() {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setMinimumHeight(dp(44));
        chip.setPadding(dp(12), 0, dp(10), 0);
        UiKit.animateThreadChip(chip, false);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setContentDescription(threadDescription());
        UiKit.attachSpringPress(chip);

        View bolt = new View(this);
        bolt.setBackground(UiKit.vectorIcon(this, UiKit.IC_BOLT, 15, UiKit.ACCENT));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        bLp.setMarginEnd(dp(5));
        chip.addView(bolt, bLp);

        this.threadChipText = new TextView(this);
        this.threadChipText.setText(threadLabel());
        this.threadChipText.setTextSize(13f);
        this.threadChipText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        this.threadChipText.setTextColor(UiKit.TEXT_PRIMARY);
        // Keep the format hint and ruler stationary when crossing 9 ↔ 10.
        threadChipText.setMinWidth((int) Math.ceil(threadChipText.getPaint().measureText("12 线程")));
        threadChipText.setGravity(Gravity.CENTER);
        chip.addView(this.threadChipText);

        threadChevron = new View(this);
        threadChevron.setBackground(UiKit.vectorIcon(this, UiKit.IC_CHEVRON, 14, UiKit.TEXT_SECONDARY));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        cLp.setMarginStart(dp(3));
        chip.addView(threadChevron, cLp);

        chip.setOnClickListener(v -> {
            if (resumed && canUseUi() && !taskBusy) setThreadExpanded(!threadExpanded);
        });
        return chip;
    }

    private CheckBox formatSegment(LinearLayout parent, String title, int iconKind, boolean checked, boolean addStartMargin) {
        CheckBox box = new CheckBox(this);
        box.setTag(title);
        box.setTextSize(13.5f);
        box.setButtonDrawable(null);
        box.setGravity(Gravity.CENTER);
        box.setMinHeight(dp(44));
        box.setMinimumHeight(dp(44));
        box.setPadding(dp(6), 0, dp(6), 0);
        box.setChecked(checked);
        styleFormatSegment(box, iconKind, checked, false);
        UiKit.attachSpringPress(box);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        if (addStartMargin) lp.setMarginStart(dp(5));
        parent.addView(box, lp);
        return box;
    }

    private void styleFormatSegment(CheckBox box, int iconKind, boolean checked, boolean animateBounce) {
        String labelText = box.getTag() instanceof String ? (String) box.getTag() : box.getText().toString();
        if (checked) {
            box.setBackground(UiKit.shape(this, UiKit.ACCENT_SOFT, UiKit.ACCENT, 1.2f, 11));
            box.setTextColor(UiKit.ACCENT);
            box.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            box.setText(UiKit.iconText(this, iconKind, 15, UiKit.ACCENT, labelText));
            if (animateBounce && UiKit.animatorsEnabled(this)) {
                box.animate().cancel();
                box.setScaleX(0.94f);
                box.setScaleY(0.94f);
                box.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(new OvershootInterpolator(2.2f))
                        .start();
            }
        } else {
            box.setBackground(UiKit.shape(this, 0x00000000, 0, 0f, 11));
            box.setTextColor(UiKit.TEXT_SECONDARY);
            box.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            box.setText(UiKit.iconText(this, iconKind, 15, UiKit.TEXT_MUTED, labelText));
        }
    }

    private void buildResult(LinearLayout parent) {
        resultCard = card(parent);
        resultCard.setVisibility(View.GONE);

        LinearLayout selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionSummary = heading("", 14.5f);
        selectionBar.addView(selectionSummary, new LinearLayout.LayoutParams(0, -2, 1f));

        selectAllButton = smallPillButton("全选", v -> batchResults.setAllSelected(true));
        clearSelectionButton = smallPillButton("清空", v -> batchResults.setAllSelected(false));
        LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(-2, dp(44));
        selLp.setMarginEnd(dp(6));
        selectionBar.addView(selectAllButton, selLp);
        selectionBar.addView(clearSelectionButton, new LinearLayout.LayoutParams(-2, dp(44)));
        resultCard.addView(selectionBar);

        TextView tip = label("点封面或标题查看高清大图与作品详情", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(-1, -2);
        tipLp.topMargin = dp(4);
        tipLp.bottomMargin = dp(12);
        resultCard.addView(tip, tipLp);

        batchResults = new BatchCoverList(this, UiKit.TEXT_PRIMARY, UiKit.TEXT_MUTED, UiKit.INSET, UiKit.ACCENT);
        resultCard.addView(batchResults);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, -2);
        brLp.topMargin = dp(4);
        resultCard.addView(btnRow, brLp);
        resultButton = addButton(btnRow, "下载所选", v -> startFromCurrentSelection(), true);
    }

    private void buildTaskConsole(LinearLayout column) {
        LinearLayout consoleCard = card(column);

        // ── 上舱：脉冲任务控制台 ──
        LinearLayout progHeader = new LinearLayout(this);
        progHeader.setOrientation(LinearLayout.HORIZONTAL);
        progHeader.setGravity(Gravity.CENTER_VERTICAL);

        this.pulsingDot = new UiKit.PulsingDotView(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        dotLp.setMarginEnd(dp(8));
        progHeader.addView(this.pulsingDot, dotLp);

        progHeader.addView(heading("任务控制台", 15));

        this.statusBadge = new TextView(this);
        this.statusBadge.setTextSize(11.5f);
        this.statusBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        this.statusBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.setMarginStart(dp(8));
        progHeader.addView(this.statusBadge, badgeLp);
        applyStatusBadge("idle", "准备就绪");

        progHeader.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        this.cancelButton = UiKit.styledButton(this, "取消", UiKit.ERROR_BG, UiKit.ERROR_BORDER, UiKit.ERROR, 999, false, v -> cancelTask());
        this.cancelButton.setMinHeight(dp(44));
        this.cancelButton.setMinimumHeight(dp(44));
        this.cancelButton.setPadding(dp(14), dp(4), dp(14), dp(4));
        this.cancelButton.setTextSize(13f);
        this.cancelButton.setVisibility(View.GONE);
        progHeader.addView(this.cancelButton, new LinearLayout.LayoutParams(-2, dp(44)));
        consoleCard.addView(progHeader);

        // Title + 22sp Amber Percentage Row
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
        srLp.topMargin = dp(10);

        this.statusText = label("准备就绪", 14.5f, UiKit.TEXT_PRIMARY);
        this.statusText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        this.statusText.setMaxLines(2);
        this.statusText.setEllipsize(TextUtils.TruncateAt.END);
        statusRow.addView(this.statusText, new LinearLayout.LayoutParams(0, -2, 1f));

        this.progressPercent = new TextView(this);
        this.progressPercent.setTextSize(22f);
        this.progressPercent.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        this.progressPercent.setTextColor(UiKit.ACCENT);
        this.progressPercent.setVisibility(View.GONE);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(-2, -2);
        pctLp.setMarginStart(dp(10));
        statusRow.addView(this.progressPercent, pctLp);
        consoleCard.addView(statusRow, srLp);

        // 10dp luminous gradient horizontal progress bar
        this.progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        this.progress.setProgressDrawable(UiKit.createProgressDrawable(this));
        this.progress.setIndeterminateTintList(ColorStateList.valueOf(UiKit.ACCENT));
        this.progress.setMax(PROGRESS_SCALE);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(-1, dp(10));
        progLp.topMargin = dp(10);
        consoleCard.addView(this.progress, progLp);

        this.progressText = label("", 12f, UiKit.TEXT_SECONDARY);
        this.progressText.setTypeface(Typeface.MONOSPACE);
        this.progressText.setVisibility(View.GONE);
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(-1, -2);
        ptLp.topMargin = dp(8);
        consoleCard.addView(this.progressText, ptLp);

        // Cabin divider
        View cabinDiv = new View(this);
        cabinDiv.setBackgroundColor(UiKit.BORDER_SUBTLE);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, dp(1));
        divLp.topMargin = dp(14);
        divLp.bottomMargin = dp(6);
        consoleCard.addView(cabinDiv, divLp);

        // ── 下舱：一体化可展开日志底舱（真高度动画 + 180° 旋转箭头） ──
        this.logToggleRow = new LinearLayout(this);
        this.logToggleRow.setOrientation(LinearLayout.HORIZONTAL);
        this.logToggleRow.setGravity(Gravity.CENTER_VERTICAL);
        this.logToggleRow.setMinimumHeight(dp(48));
        this.logToggleRow.setPadding(dp(4), dp(6), dp(4), dp(6));
        this.logToggleRow.setBackground(UiKit.iconRipple(this, 12));
        this.logToggleRow.setClickable(true);
        this.logToggleRow.setFocusable(true);
        UiKit.attachSpringPress(this.logToggleRow);

        View termIcon = new View(this);
        termIcon.setBackground(UiKit.vectorIcon(this, UiKit.IC_LOG, 18, UiKit.ACCENT_LABEL));
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        tiLp.setMarginEnd(dp(9));
        this.logToggleRow.addView(termIcon, tiLp);

        LinearLayout logTitleCol = new LinearLayout(this);
        logTitleCol.setOrientation(LinearLayout.VERTICAL);
        TextView logHeading = heading("运行日志", 13.5f);
        logTitleCol.addView(logHeading);
        this.logSummaryLine = label("尚无任务", 11.5f, UiKit.TEXT_MUTED);
        this.logSummaryLine.setTypeface(Typeface.MONOSPACE);
        this.logSummaryLine.setMaxLines(1);
        this.logSummaryLine.setEllipsize(TextUtils.TruncateAt.END);
        this.logSummaryLine.setLineSpacing(0f, 1f);
        logTitleCol.addView(this.logSummaryLine);
        this.logToggleRow.addView(logTitleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        this.logChevron = new View(this);
        this.logChevron.setBackground(UiKit.vectorIcon(this, UiKit.IC_CHEVRON, 20, UiKit.TEXT_SECONDARY));
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        chLp.setMarginStart(dp(8));
        this.logToggleRow.addView(this.logChevron, chLp);

        this.logToggleRow.setOnClickListener(v -> {
            this.logExpanded = !this.logExpanded;
            renderLog(true);
        });
        consoleCard.addView(this.logToggleRow, new LinearLayout.LayoutParams(-1, -2));

        this.logContainer = new FrameLayout(this);
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(-1, -2);
        this.logContainer.setLayoutParams(lcLp);
        this.logContainer.setPadding(0, dp(6), 0, dp(2));

        this.logText = label("", 11.5f, UiKit.TEXT_SECONDARY);
        this.logText.setTypeface(Typeface.MONOSPACE);
        this.logText.setLineSpacing(dp(3), 1f);
        this.logText.setBackground(UiKit.shape(this, UiKit.CONSOLE, UiKit.BORDER_SUBTLE, 1f, 14));
        this.logText.setPadding(dp(13), dp(11), dp(13), dp(11));
        this.logText.setTextIsSelectable(true);
        this.logContainer.addView(this.logText, new FrameLayout.LayoutParams(-1, -2));

        consoleCard.addView(this.logContainer);
    }

    // ── Download location selector ──

    private void showOutputDirSheet() {
        if (!resumed || !canUseUi() || taskBusy) return;
        final EditText[] pathInputRef = new EditText[1];
        UiKit.AnimatedBottomSheet sheet = new UiKit.AnimatedBottomSheet(this) {
            @Override
            protected void configureWindow() {
                super.configureWindow();
                Window window = getWindow();
                if (window != null) {
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
                }
            }

            @Override
            protected void onDismissStarted() {
                EditText input = pathInputRef[0];
                if (input != null) {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                }
            }
        };

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(6), dp(20), dp(22));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(heading("下载保存位置", 18));
        TextView sub = label("选择漫画图片、PDF 与 ZIP 的统一保存目录", 12f, UiKit.TEXT_MUTED);
        sub.setPadding(0, dp(3), 0, 0);
        titleCol.addView(sub);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        Button closeBtn = UiKit.dialogCloseButton(this, v -> sheet.dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeLp.setMarginStart(dp(8));
        header.addView(closeBtn, closeLp);
        container.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // Current full path card
        String currentDir = DownloadPaths.normalizeUserPath(this.customDownloadDir);
        boolean isCustom = currentDir != null && !currentDir.isEmpty();
        LinearLayout currentBox = new LinearLayout(this);
        currentBox.setOrientation(LinearLayout.VERTICAL);
        currentBox.setBackground(UiKit.insetBg(this, 14));
        currentBox.setPadding(dp(13), dp(11), dp(13), dp(11));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-1, -2);
        cbLp.topMargin = dp(14);

        LinearLayout currentTop = new LinearLayout(this);
        currentTop.setOrientation(LinearLayout.HORIZONTAL);
        currentTop.setGravity(Gravity.CENTER_VERTICAL);
        View folderIc = new View(this);
        folderIc.setBackground(UiKit.vectorIcon(this, UiKit.ICON_FOLDER, 14, isCustom ? UiKit.ACCENT : UiKit.TEXT_MUTED));
        LinearLayout.LayoutParams fiLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        fiLp.setMarginEnd(dp(6));
        currentTop.addView(folderIc, fiLp);
        currentTop.addView(label("当前完整路径", 11.5f, UiKit.TEXT_MUTED), new LinearLayout.LayoutParams(0, -2, 1f));

        TextView modePill = new TextView(this);
        modePill.setText(currentDir == null ? "无效" : isCustom ? "自定义" : "默认");
        modePill.setTextSize(11f);
        modePill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        modePill.setTextColor(isCustom ? UiKit.ACCENT : UiKit.TEXT_SECONDARY);
        modePill.setBackground(UiKit.pillBg(this, isCustom ? UiKit.ACCENT_SOFT : UiKit.SURFACE_2,
                isCustom ? UiKit.ACCENT_BORDER : 0));
        modePill.setPadding(dp(8), dp(2), dp(8), dp(2));
        currentTop.addView(modePill);
        currentBox.addView(currentTop);

        File defaultRoot = DownloadPaths.defaultRoot();
        TextView fullPathView = label(currentDir == null ? "保存目录无效，请重新选择或恢复默认"
                : isCustom ? currentDir
                : "原图：" + defaultRoot.getAbsolutePath()
                        + "\nPDF：" + new File(defaultRoot, "JM PDF").getAbsolutePath()
                        + "\nZIP：" + new File(defaultRoot, "JM ZIP").getAbsolutePath(),
                11.5f, UiKit.TEXT_PRIMARY);
        fullPathView.setTypeface(Typeface.MONOSPACE);
        fullPathView.setTextIsSelectable(true);
        fullPathView.setPadding(0, dp(6), 0, 0);
        currentBox.addView(fullPathView);

        if (isCustom) {
            TextView customNote = label("图片直存此目录；PDF / ZIP 存于子文件夹 JM PDF、JM ZIP", 11.5f, UiKit.TEXT_MUTED);
            customNote.setPadding(0, dp(4), 0, 0);
            currentBox.addView(customNote);
        }
        container.addView(currentBox, cbLp);

        // Storage permission reminder banner when not yet granted
        if (!DownloadService.hasStorageAccess(this)) {
            LinearLayout permBanner = new LinearLayout(this);
            permBanner.setOrientation(LinearLayout.HORIZONTAL);
            permBanner.setGravity(Gravity.CENTER_VERTICAL);
            permBanner.setMinimumHeight(dp(44));
            permBanner.setPadding(dp(12), dp(8), dp(10), dp(8));
            permBanner.setBackground(UiKit.cardRipple(this, UiKit.WARN_BG, UiKit.WARN_BORDER, 12));
            permBanner.setClickable(true);
            permBanner.setFocusable(true);
            UiKit.attachSpringPress(permBanner);
            TextView permTxt = label("尚未授予存储权限，写入自定义目录前请先授权", 12f, UiKit.WARN);
            permBanner.addView(permTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            View permChev = new View(this);
            permChev.setBackground(UiKit.vectorIcon(this, UiKit.IC_CHEVRON_RIGHT, 15, UiKit.WARN));
            permBanner.addView(permChev, new LinearLayout.LayoutParams(dp(15), dp(15)));
            permBanner.setOnClickListener(v -> {
                if (sheet.isDismissing()) return;
                sheet.dismiss();
                openStorageAccess();
            });
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(-1, -2);
            pbLp.topMargin = dp(10);
            container.addView(permBanner, pbLp);
        }

        // Prominent System Folder Picker CTA
        Button pickerBtn = UiKit.styledButton(this, "", UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER,
                UiKit.ACCENT, 14, false, v -> {
                    if (sheet.isDismissing()) return;
                    sheet.dismiss();
                    openSystemFolderPicker();
                });
        pickerBtn.setText(UiKit.iconText(this, UiKit.ICON_FOLDER, 16, UiKit.ACCENT, "打开系统文件夹选择器"));
        pickerBtn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(-1, dp(48));
        pickerLp.topMargin = dp(12);
        container.addView(pickerBtn, pickerLp);

        // Quick preset directory capsules (2x2)
        TextView presetLabel = label("快捷预设目录", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(-1, -2);
        plLp.topMargin = dp(15);
        plLp.bottomMargin = dp(8);
        container.addView(presetLabel, plLp);

        final String[][] presets = {
                {"默认位置", "Download/JM 下载", ""},
                {"Documents/JM 下载", "系统文档目录", "Documents/JM 下载"},
                {"Pictures/JM 下载", "系统相册目录", "Pictures/JM 下载"},
                {"Download/Comics", "系统下载漫画", "Download/Comics"}
        };
        for (int rowIdx = 0; rowIdx < 2; rowIdx++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
            if (rowIdx > 0) rLp.topMargin = dp(8);
            for (int colIdx = 0; colIdx < 2; colIdx++) {
                String[] item = presets[rowIdx * 2 + colIdx];
                String targetNorm = DownloadPaths.normalizeUserPath(item[2]);
                boolean active = targetNorm != null && targetNorm.equals(this.customDownloadDir);
                View presetCard = createPresetDirCapsule(item[0], item[1], active, v -> {
                    if (sheet.isDismissing()) return;
                    if (targetNorm == null) {
                        toast("当前设备暂不支持此预设路径");
                        return;
                    }
                    if (!targetNorm.isEmpty()) {
                        File probe = new File(targetNorm);
                        if (probe.exists() && !probe.isDirectory()) {
                            toast("该路径已存在同名文件，请换用其他目录");
                            return;
                        }
                    }
                    applyCustomDownloadDir(targetNorm, true);
                    sheet.dismiss();
                });
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (colIdx > 0) pLp.setMarginStart(dp(8));
                row.addView(presetCard, pLp);
            }
            container.addView(row, rLp);
        }

        // Custom path manual input area
        TextView inputLabel = label("自定义路径", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams ilLp = new LinearLayout.LayoutParams(-1, -2);
        ilLp.topMargin = dp(15);
        ilLp.bottomMargin = dp(6);
        container.addView(inputLabel, ilLp);

        EditText pathInput = new EditText(this);
        pathInputRef[0] = pathInput;
        pathInput.setTextColor(UiKit.TEXT_PRIMARY);
        pathInput.setHintTextColor(UiKit.TEXT_MUTED);
        pathInput.setHint("如 Download/我的漫画");
        pathInput.setText(DownloadPaths.editablePath(this.customDownloadDir));
        pathInput.setSelection(pathInput.length());
        pathInput.setTextSize(14f);
        pathInput.setSingleLine(true);
        pathInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        pathInput.setMinimumHeight(dp(48));
        pathInput.setBackground(UiKit.focusInputBg(this, 14));
        pathInput.setPadding(dp(13), dp(10), dp(13), dp(10));
        container.addView(pathInput, new LinearLayout.LayoutParams(-1, -2));

        TextView inputError = label("", 12f, UiKit.ERROR);
        inputError.setVisibility(View.GONE);
        LinearLayout.LayoutParams errLp = new LinearLayout.LayoutParams(-1, -2);
        errLp.topMargin = dp(6);
        container.addView(inputError, errLp);

        pathInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (inputError.getVisibility() == View.VISIBLE) {
                    inputError.setVisibility(View.GONE);
                }
            }
        });

        Runnable commitManualPath = () -> {
            if (sheet.isDismissing()) return;
            String raw = pathInput.getText() == null ? "" : pathInput.getText().toString();
            String normalized = DownloadPaths.normalizeUserPath(raw);
            if (normalized == null || normalized.isEmpty()) {
                inputError.setText("请填写有效的内部存储目录，检查路径长度和非法字符，或点击「恢复默认」");
                inputError.setVisibility(View.VISIBLE);
                return;
            }
            applyCustomDownloadDir(normalized, true);
            sheet.dismiss();
        };

        pathInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commitManualPath.run();
                return true;
            }
            return false;
        });

        // Footer: Reset Default + Save Location
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(-1, -2);
        footerLp.topMargin = dp(16);

        Button resetBtn = UiKit.styledButton(this, "恢复默认", UiKit.SURFACE_2, UiKit.BORDER,
                UiKit.TEXT_PRIMARY, 14, false, v -> {
                    if (sheet.isDismissing()) return;
                    applyCustomDownloadDir("", true);
                    sheet.dismiss();
                });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        resetLp.setMarginEnd(dp(10));
        footer.addView(resetBtn, resetLp);

        Button saveBtn = UiKit.styledButton(this, "保存位置", UiKit.ACCENT, 0,
                UiKit.ON_ACCENT, 14, true, v -> commitManualPath.run());
        footer.addView(saveBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        container.addView(footer, footerLp);

        sheet.setScrollableContent(container);
        if (sheet.safeShow()) trackDialog(sheet);
    }

    private View createPresetDirCapsule(String title, String subtitle, boolean active, View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(54));
        card.setPadding(dp(12), dp(9), dp(12), dp(9));
        card.setBackground(UiKit.cardRipple(this,
                active ? UiKit.ACCENT_SOFT : UiKit.SURFACE_2,
                active ? UiKit.ACCENT : UiKit.BORDER, 14));
        card.setClickable(true);
        card.setFocusable(true);
        UiKit.attachSpringPress(card);
        card.setOnClickListener(listener);

        TextView t = label(title, 13f, active ? UiKit.ACCENT : UiKit.TEXT_PRIMARY);
        t.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        t.setLineSpacing(0f, 1f);
        card.addView(t);

        TextView s = label(subtitle, 11f, active ? UiKit.ACCENT_LABEL : UiKit.TEXT_MUTED);
        s.setPadding(0, dp(3), 0, 0);
        s.setMaxLines(1);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setLineSpacing(0f, 1f);
        card.addView(s);
        return card;
    }

    private void openSystemFolderPicker() {
        if (!canUseUi() || taskBusy) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_PICK_DIR);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("系统未提供文件夹选择器，请使用预设或手动输入路径");
        }
    }

    private void applyCustomDownloadDir(String normalizedDir, boolean showFeedback) {
        String safe = normalizedDir == null ? null : DownloadPaths.normalizeUserPath(normalizedDir);
        if (safe == null) {
            toast("保存目录无效，请重新选择");
            return;
        }
        this.customDownloadDir = safe;
        getSharedPreferences("native-ui", MODE_PRIVATE).edit()
                .putString(DownloadPaths.PREF_CUSTOM_DIR, safe)
                .apply();
        updateSaveDirDisplay();
        updateFormatHint();
        if (showFeedback) {
            if (safe.isEmpty()) {
                toast("已恢复默认保存位置");
            } else if (!DownloadService.hasStorageAccess(this)) {
                toast("已设为 " + DownloadPaths.shortDisplay(safe) + "（下载前需先授予存储权限）");
            } else {
                toast("保存位置：" + DownloadPaths.shortDisplay(safe));
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!canUseUi() || requestCode != REQUEST_PICK_DIR) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri treeUri = data.getData();
        String resolved = DownloadPaths.resolveTreeUri(treeUri);
        if (resolved == null) {
            toast("仅支持本机内部存储目录，暂不支持外置 SD 卡或云盘");
            return;
        }
        File probe = new File(resolved);
        if (probe.exists() && !probe.isDirectory()) {
            toast("所选位置不是有效文件夹，请重新选择");
            return;
        }
        applyCustomDownloadDir(resolved, true);
    }

    // ── Thread selector ──

    private String threadLabel() {
        return this.threads + " 线程";
    }

    private void buildThreadDrawer(LinearLayout card) {
        threadDrawer = new LinearLayout(this);
        threadDrawer.setOrientation(LinearLayout.VERTICAL);
        threadDrawer.setPadding(0, dp(10), 0, 0);
        threadDrawer.setVisibility(View.GONE);
        card.addView(threadDrawer, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(6));
        panel.setBackground(UiKit.insetBg(this, 16));
        threadDrawer.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(heading("并发下载线程", 14f));
        titles.addView(label("推荐 4–6 线程", 12f, UiKit.TEXT_SECONDARY));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

        threadBadge = label(threadLabel(), 14f, UiKit.ON_ACCENT);
        threadBadge.setTypeface(Typeface.DEFAULT_BOLD);
        threadBadge.setBackground(UiKit.pillBg(this, UiKit.ACCENT, 0));
        threadBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        threadBadge.setMinWidth(Math.max(dp(76), dp(20) + (int) Math.ceil(threadBadge.getPaint().measureText("12 线程"))));
        threadBadge.setGravity(Gravity.CENTER);
        header.addView(threadBadge, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));

        threadRuler = new UiKit.ThreadRulerSliderView(this, threads, this::onThreadChanged);
        threadRuler.setEnabled(false);
        panel.addView(threadRuler, new LinearLayout.LayoutParams(-1, dp(62)));
    }

    private String threadDescription() {
        return (threadExpanded ? "收起" : "展开") + "并发下载线程，当前 " + threadLabel();
    }

    private void setThreadExpanded(boolean expand) {
        if (threadExpanded == expand || (expand && taskBusy)) return;
        threadExpanded = expand;
        threadRuler.setEnabled(expand);
        if (!expand) {
            threadRuler.stop();
            resetThreadBadge();
        }
        threadChip.setContentDescription(threadDescription());
        UiKit.animateThreadChip(threadChip, expand);
        threadChevron.animate().cancel();
        threadChevron.animate().rotation(expand ? 180f : 0f)
                .setDuration(UiKit.animDuration(this, 220L))
                .setInterpolator(new OvershootInterpolator(1.1f)).start();
        UiKit.animateHeight(threadDrawer, expand, expand ? 280L : 220L, null);
    }

    private void resetThreadBadge() {
        threadBadge.animate().cancel();
        threadBadge.setRotation(0f);
        threadBadge.setScaleX(1f);
        threadBadge.setScaleY(1f);
    }

    private void onThreadChanged(int value) {
        if (taskBusy || !threadExpanded || threads == value) return;
        int delta = value - threads;
        threads = value;
        threadChipText.setText(threadLabel());
        threadChip.setContentDescription(threadDescription());
        threadBadge.setText(threadLabel());
        resetThreadBadge();
        if (UiKit.animatorsEnabled(this)) {
            threadBadge.setRotation(Math.max(-6f, Math.min(6f, -3f * delta)));
            threadBadge.setScaleX(1.08f);
            threadBadge.setScaleY(1.08f);
            threadBadge.animate().rotation(0f).scaleX(1f).scaleY(1f)
                    .setDuration(270L).setInterpolator(new OvershootInterpolator(1.8f)).start();
        }
        // Coalesce ticks during a fling. onPause and dispatch also save the current value.
        ui.removeCallbacks(saveThreadPreference);
        ui.postDelayed(saveThreadPreference, 160L);
    }

    private final Runnable saveThreadPreference = () ->
            getSharedPreferences("native-ui", MODE_PRIVATE).edit()
                    .putString(DownloadService.EXTRA_THREADS, Integer.toString(threads)).apply();

    // ── Tools and permissions ──

    private void showToolsSheet() {
        if (!resumed || !canUseUi()) return;
        boolean busy = parsing || DownloadService.isRunning() || SystemClock.elapsedRealtime() < this.dispatchPendingUntil;
        boolean hasStorageAccess = DownloadService.hasStorageAccess(this);
        boolean hasNotifications = getSystemService(NotificationManager.class).areNotificationsEnabled();

        UiKit.AnimatedBottomSheet sheet = new UiKit.AnimatedBottomSheet(this);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(6), dp(20), dp(22));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(heading("工具与系统状态", 18));
        TextView sub = label("权限检查与本机扩展功能", 12f, UiKit.TEXT_MUTED);
        sub.setPadding(0, dp(2), 0, 0);
        titleCol.addView(sub);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(UiKit.dialogCloseButton(this, v -> sheet.dismiss()), new LinearLayout.LayoutParams(dp(44), dp(44)));
        container.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // Group 1: Live permission status cards (1x2)
        TextView permLabel = label("运行权限", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(-1, -2);
        plLp.topMargin = dp(14);
        plLp.bottomMargin = dp(8);
        container.addView(permLabel, plLp);

        LinearLayout permRow = new LinearLayout(this);
        permRow.setOrientation(LinearLayout.HORIZONTAL);
        View storageCard = createPermissionCard(
                "存储权限",
                hasStorageAccess ? "已授权 · 点击管理" : "未授权 · 点击授权",
                hasStorageAccess,
                true,
                v -> {
                    if (sheet.isDismissing()) return;
                    sheet.dismiss();
                    openStorageAccess();
                }
        );
        View notifyCard = createPermissionCard(
                "通知权限",
                hasNotifications ? "已开启通知" : "未开启 · 点击授权",
                hasNotifications,
                !hasNotifications,
                v -> {
                    if (sheet.isDismissing()) return;
                    if (hasNotifications) {
                        toast("通知已开启");
                        return;
                    }
                    sheet.dismiss();
                    requestNotifications();
                }
        );
        LinearLayout.LayoutParams p1Lp = new LinearLayout.LayoutParams(0, -2, 1f);
        p1Lp.setMarginEnd(dp(10));
        permRow.addView(storageCard, p1Lp);
        permRow.addView(notifyCard, new LinearLayout.LayoutParams(0, -2, 1f));
        container.addView(permRow, new LinearLayout.LayoutParams(-1, -2));

        // Group 2: Tool Action Tiles (Save Location + Self-Test + History)
        TextView toolsLabel = label("常用工具", 12f, UiKit.TEXT_MUTED);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(-1, -2);
        tlLp.topMargin = dp(16);
        tlLp.bottomMargin = dp(8);
        container.addView(toolsLabel, tlLp);

        View saveDirTile = createToolTile(
                UiKit.ICON_FOLDER,
                "下载保存位置",
                DownloadPaths.shortDisplay(this.customDownloadDir),
                !busy,
                v -> {
                    if (sheet.isDismissing()) return;
                    sheet.dismiss();
                    showOutputDirSheet();
                }
        );
        container.addView(saveDirTile, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(-1, -2);
        r2Lp.topMargin = dp(10);
        View selfTestTile = createToolTile(UiKit.IC_SHIELD, "离线自检", "验证本地解码环境", !busy, v -> {
            if (sheet.isDismissing()) return;
            sheet.dismiss();
            startTask(DownloadService.ACTION_SELFTEST);
        });
        View historyTile = createToolTile(UiKit.IC_LOG, "历史日志", "查看本机任务记录", true, v -> {
            if (sheet.isDismissing()) return;
            sheet.dismiss();
            showHistory();
        });
        LinearLayout.LayoutParams t1Lp = new LinearLayout.LayoutParams(0, -2, 1f);
        t1Lp.setMarginEnd(dp(10));
        row2.addView(selfTestTile, t1Lp);
        row2.addView(historyTile, new LinearLayout.LayoutParams(0, -2, 1f));
        container.addView(row2, r2Lp);

        sheet.setScrollableContent(container);
        if (sheet.safeShow()) trackDialog(sheet);
    }

    private View createPermissionCard(String title, String statusText, boolean granted,
                                      boolean interactive, View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        card.setMinimumHeight(dp(68));
        int bg = granted ? UiKit.SUCCESS_BG : UiKit.WARN_BG;
        int border = granted ? UiKit.SUCCESS_BORDER : UiKit.WARN_BORDER;
        card.setBackground(UiKit.cardRipple(this, bg, border, 16));
        card.setClickable(true);
        card.setFocusable(true);
        if (interactive) UiKit.attachSpringPress(card);
        card.setOnClickListener(listener);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(UiKit.pillBg(this, granted ? UiKit.SUCCESS : UiKit.WARN, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.setMarginEnd(dp(7));
        top.addView(dot, dlp);

        TextView t = heading(title, 13.5f);
        top.addView(t);
        card.addView(top);

        TextView sub = label(statusText, 11.5f, granted ? UiKit.SUCCESS : UiKit.WARN);
        sub.setPadding(0, dp(5), 0, 0);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(sub);
        return card;
    }

    private View createToolTile(int iconKind, String title, String subtitle, boolean enabled, View.OnClickListener listener) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(14), dp(14), dp(14), dp(14));
        tile.setMinimumHeight(dp(96));
        tile.setBackground(UiKit.cardRipple(this, UiKit.SURFACE_2, UiKit.BORDER, 16));
        tile.setClickable(enabled);
        tile.setFocusable(enabled);
        tile.setEnabled(enabled);
        tile.setAlpha(enabled ? 1f : 0.45f);
        if (enabled) {
            UiKit.attachSpringPress(tile);
            tile.setOnClickListener(listener);
        }

        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(UiKit.shape(this, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER, 1f, 11));
        View icon = new View(this);
        icon.setBackground(UiKit.vectorIcon(this, iconKind, 18, UiKit.ACCENT));
        iconBox.addView(icon, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        tile.addView(iconBox, new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView t = heading(title, 14f);
        t.setPadding(0, dp(10), 0, 0);
        tile.addView(t);

        TextView s = label(subtitle, 11.5f, UiKit.TEXT_MUTED);
        s.setPadding(0, dp(2), 0, 0);
        s.setMaxLines(1);
        s.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(s);
        return tile;
    }

    private void showSearch() {
        if (this.searchDialog != null || !resumed || !canUseUi()) return;
        SearchDialog dialog = new SearchDialog(this, new SearchDialog.OnAction() {
            @Override public boolean onImportPreview(List<String> ids) {
                if (!canUseUi() || ids == null || ids.isEmpty()) return false;
                if (parsing || taskBusy || DownloadService.isRunning()) {
                    toast("正在处理任务，请稍候");
                    return false;
                }
                idsInput.setText(TextUtils.join("\n", ids));
                idsInput.setError(null);
                parseBatch(new ArrayList<>(ids));
                return true;
            }

            @Override public boolean onStartDownload(List<String> ids) {
                if (!canUseUi() || ids == null || ids.isEmpty()) return false;
                if (parsing || taskBusy || DownloadService.isRunning()) {
                    toast("已有任务运行，请等待完成或取消");
                    return false;
                }
                if (currentFormats() == 0) {
                    toast("请先在主页选择至少一种输出格式");
                    return false;
                }
                idsInput.setText(TextUtils.join("\n", ids));
                idsInput.setError(null);
                startTask(DownloadService.ACTION_DOWNLOAD, TextUtils.join(" ", ids));
                return true;
            }
        });
        dialog.setOnDismissListener(d -> { if (searchDialog == dialog) searchDialog = null; });
        dialog.show();
        if (dialog.isShowing()) searchDialog = dialog;
    }

    private int currentFormats() {
        return (imagesFormat.isChecked() ? OutputFormats.IMAGES : 0)
                | (pdfFormat.isChecked() ? OutputFormats.PDF : 0)
                | (zipFormat.isChecked() ? OutputFormats.ZIP : 0);
    }

    private void updateFormatHint() {
        int formats = currentFormats();
        formatHint.setTextColor(formats == 0 ? UiKit.ERROR : UiKit.TEXT_MUTED);
        if (formats == 0) {
            formatHint.setText("至少选择一种输出格式");
            return;
        }
        boolean images = (formats & OutputFormats.IMAGES) != 0;
        boolean pdf = (formats & OutputFormats.PDF) != 0;
        boolean zip = (formats & OutputFormats.ZIP) != 0;
        String currentDir = DownloadPaths.normalizeUserPath(this.customDownloadDir);
        if (currentDir == null) {
            formatHint.setTextColor(UiKit.ERROR);
            formatHint.setText("保存目录无效，请重新选择或恢复默认");
            return;
        }
        String base = currentDir.isEmpty() ? "Download / JM 下载" : DownloadPaths.shortDisplay(currentDir);
        String exportNames = pdf && zip ? "JM PDF、JM ZIP" : pdf ? "JM PDF" : "JM ZIP";
        if (images && (pdf || zip)) {
            formatHint.setText("原图存至 " + base + "\n" + exportNames + " 存于该目录子文件夹");
        } else if (images) {
            formatHint.setText("原图存至 " + base);
        } else {
            formatHint.setText("仅导出文件至 " + base + " / " + exportNames);
        }
    }

    private Button smallPillButton(String text, View.OnClickListener listener) {
        Button b = UiKit.styledButton(this, text, UiKit.SURFACE_2, UiKit.BORDER,
                UiKit.TEXT_PRIMARY, 999, false, listener);
        b.setTextSize(12.5f);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(13), dp(4), dp(13), dp(4));
        return b;
    }

    private void startFromCurrentSelection() {
        if (parsing) return;
        if (currentFormats() == 0) { toast("请先选择输出格式"); return; }
        if (!previewVisible) {
            startTask(DownloadService.ACTION_DOWNLOAD);
            return;
        }
        List<String> ids = batchResults.selectedIds();
        if (ids.isEmpty()) { toast("请至少勾选一部作品"); return; }
        startTask(DownloadService.ACTION_DOWNLOAD, TextUtils.join(" ", ids));
    }

    private void updateSelection() {
        if (batchResults == null || resultCard == null) return;
        int count = batchResults.selectedIds().size();
        int total = batchResults.availableCount();
        boolean unlocked = !taskBusy && !parsing;
        selectionSummary.setText("解析画廊 · 已选 " + count + " / " + total);
        selectAllButton.setEnabled(unlocked && count < total);
        clearSelectionButton.setEnabled(unlocked && count > 0);
        resultButton.setText(count > 0 ? "下载所选 " + count + " 部作品" : "下载所选");
        resultButton.setEnabled(previewVisible && unlocked && count > 0 && currentFormats() != 0);
        resultButton.setVisibility(total > 0 ? View.VISIBLE : View.GONE);
        boolean startEnabled = unlocked && (!previewVisible || count > 0) && currentFormats() != 0;
        String startLabel = previewVisible ? (count > 0 ? "下载所选 " + count + " 部" : "下载所选") : "开始下载";
        startButton.setText(UiKit.iconText(this, UiKit.IC_PLAY, 14,
                startEnabled ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED, startLabel));
        startButton.setEnabled(startEnabled);
    }

    private void updateLogContent() {
        String trim = this.visibleLog == null ? "" : this.visibleLog.trim();
        if (trim.isEmpty()) trim = "尚无任务";

        // Last single-line summary for collapsed header
        int lastNl = trim.lastIndexOf('\n');
        String lastLine = lastNl >= 0 ? trim.substring(lastNl + 1).trim() : trim;
        if (lastLine.isEmpty()) lastLine = "尚无任务";
        if (lastLine.length() > 120) lastLine = lastLine.substring(0, 120) + "…";
        this.logSummaryLine.setText(this.logExpanded ? "点击收起终端输出" : lastLine);

        // Full up to 60 lines inside collapsible drawer
        int lines = 60;
        int pos = trim.length();
        while (true) {
            int remaining = lines - 1;
            if (lines <= 0 || pos < 0) break;
            pos = trim.lastIndexOf('\n', pos - 1);
            lines = remaining;
        }
        String snippet = trim.substring(pos + 1);
        if (!TextUtils.equals(snippet, this.logText.getText())) {
            this.logText.setText(snippet);
        }

        this.logToggleRow.setContentDescription(this.logExpanded ? "收起运行日志" : "展开运行日志");
    }

    private void renderLog(boolean animateToggle) {
        updateLogContent();
        if (animateToggle) {
            this.logChevron.animate().cancel();
            this.logChevron.animate()
                    .rotation(this.logExpanded ? 180f : 0f)
                    .setDuration(UiKit.animDuration(this, 280L))
                    .setInterpolator(new DecelerateInterpolator(2f))
                    .start();
            UiKit.animateHeight(this.logContainer, this.logExpanded, 300L, null);
        } else {
            UiKit.cancelHeightAnimation(this.logContainer);
            this.logChevron.animate().cancel();
            this.logChevron.setRotation(this.logExpanded ? 180f : 0f);
            this.logContainer.setVisibility(this.logExpanded ? View.VISIBLE : View.GONE);
            this.logContainer.setAlpha(1f);
        }
    }

    private void parseAlbum() {
        if (this.parsing) return;
        try {
            List<String> ids = DownloadEngine.parsePreviewIds(this.idsInput.getText().toString());
            parseBatch(ids);
        } catch (IOException e) {
            this.idsInput.setError("请输入有效的作品 ID 或链接");
        }
    }

    private void parseBatch(List<String> ids) {
        UiKit.cancelHeightAnimation(resultCard);
        clearBatchCovers();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(idsInput.getWindowToken(), 0);
        homeScroll.smoothScrollTo(0, 0);
        parsing = true;
        previewVisible = false;
        resultCard.setVisibility(View.GONE);
        setBusy(taskBusy);
        showParseStatus("已识别 " + ids.size() + " 个 ID，正在查询作品…", UiKit.ACCENT, true);
        parseIo.execute(() -> {
            final long overall = SystemClock.elapsedRealtime() + 180_000L;
            final long[] itemDeadline = {overall};
            JmClient client = new JmClient(null, () -> SystemClock.elapsedRealtime() >= itemDeadline[0]);
            try {
                AlbumBatchPreview.Result batch = AlbumBatchPreview.resolve(ids, id -> {
                    long now = SystemClock.elapsedRealtime();
                    if (now >= overall) throw new IOException("批量解析超时");
                    itemDeadline[0] = Math.min(now + 45_000L, overall);
                    JSONObject album = client.album(id);
                    String resolved = album.optString("id", id);
                    if (!resolved.matches("[0-9]{1,12}")) resolved = id;
                    return AlbumInfo.from(resolved, album);
                }, index -> {
                    if (SystemClock.elapsedRealtime() < overall) ui.post(() -> {
                        if (canUseUi()) showParseStatus("正在解析 " + (index + 1) + " / " + ids.size()
                                + " · JM " + ids.get(index), UiKit.ACCENT, false);
                    });
                });
                ui.post(() -> showBatchResults(batch, client, true));
            } catch (java.util.concurrent.CancellationException ignored) {
                ui.post(() -> { if (canUseUi()) finishParsing(); });
            }
        });
    }

    private void showBatchResults(AlbumBatchPreview.Result result, JmClient client, boolean animateExpand) {
        if (!canUseUi()) return;
        preview = result;
        int count = result.downloadIds.size();
        String summary = "解析到 " + count + " 部作品";
        if (result.failed > 0) summary += " · 失败 " + result.failed + " 项";
        if (result.duplicates > 0) summary += " · 合并 " + result.duplicates + " 项";
        showParseStatus(summary, count == 0 ? UiKit.ERROR : UiKit.ACCENT, false);
        resultClient = client;
        batchResults.bind(result.rows, this::openAlbumDetails, this::updateSelection);
        batchResults.setVisibility(View.VISIBLE);
        previewVisible = true;
        if (animateExpand && resumed) {
            UiKit.animateHeight(resultCard, true, 340L, null);
        } else {
            UiKit.cancelHeightAnimation(resultCard);
            resultCard.setVisibility(View.VISIBLE);
            resultCard.setAlpha(1f);
        }
        finishParsing();
        if (result.downloadIds.isEmpty()) return;
        final int generation = batchCoverGeneration;
        batchCoverTask = batchCoverIo.submit(() -> {
            for (String id : result.downloadIds) {
                if (Thread.currentThread().isInterrupted()) return;
                long deadline = SystemClock.elapsedRealtime() + 20_000L;
                JmClient covers = client.forCoverRequests(() -> SystemClock.elapsedRealtime() >= deadline);
                Bitmap thumbnail = JmClient.loadCoverBitmap(covers, id, Math.min(280, dp(120)));
                boolean posted = ui.post(() -> {
                    if (!canUseUi() || batchCoverGeneration != generation) {
                        if (thumbnail != null) thumbnail.recycle();
                        return;
                    }
                    batchResults.setCover(id, thumbnail);
                });
                if (!posted && thumbnail != null) thumbnail.recycle();
            }
        });
    }

    private void clearBatchCovers() {
        batchCoverGeneration++;
        if (batchCoverTask != null) batchCoverTask.cancel(true);
        batchCoverTask = null;
        batchResults.clear();
        resultClient = null;
        preview = null;
    }

    private static final class SavedPreview {
        final AlbumBatchPreview.Result result;
        final JmClient client;
        final List<String> selected;

        SavedPreview(AlbumBatchPreview.Result result, JmClient client, List<String> selected) {
            this.result = result;
            this.client = client;
            this.selected = selected;
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return preview == null ? null : new SavedPreview(preview, resultClient, batchResults.selectedIds());
    }

    private void finishParsing() {
        parsing = false;
        setBusy(taskBusy);
    }

    private void openAlbumDetails(AlbumInfo info) {
        if (!resumed || !canUseUi() || !previewVisible) return;
        JmClient source = resultClient;
        trackDialog(AlbumDetails.show(this, info, batchResults.thumbnail(info.id), detailCoverIo, () -> {
            final long deadline = SystemClock.elapsedRealtime() + 20_000L;
            JmClient covers = source == null ? new JmClient(null, () -> SystemClock.elapsedRealtime() >= deadline)
                    : source.forCoverRequests(() -> SystemClock.elapsedRealtime() >= deadline);
            return JmClient.loadCoverBitmap(covers, info.id, 1600);
        }));
    }

    private void showParseStatus(String text, int color, boolean animate) {
        boolean wasHidden = this.parseStatus.getVisibility() != View.VISIBLE;
        this.parseStatus.setText(text);
        this.parseStatus.setTextColor(color);
        boolean isErr = color == UiKit.ERROR;
        this.parseStatus.setBackground(UiKit.shape(this,
                isErr ? UiKit.ERROR_BG : UiKit.ACCENT_SOFT,
                isErr ? UiKit.ERROR_BORDER : UiKit.ACCENT_BORDER, 1f, 12));
        if (animate && wasHidden) {
            UiKit.animateHeight(this.parseStatus, true, 220L, null);
        } else {
            UiKit.cancelHeightAnimation(this.parseStatus);
            this.parseStatus.setVisibility(View.VISIBLE);
            this.parseStatus.setAlpha(1f);
        }
    }

    private void hideParseStatus(boolean animate) {
        if (this.parseStatus.getVisibility() == View.GONE) return;
        if (animate) {
            UiKit.animateHeight(this.parseStatus, false, 200L, null);
        } else {
            UiKit.cancelHeightAnimation(this.parseStatus);
            this.parseStatus.setVisibility(View.GONE);
        }
    }

    private void startTask(String action) {
        startTask(action, this.idsInput.getText().toString().trim());
    }

    private void startTask(String action, String ids) {
        if (!canUseUi() || parsing) return;
        if (DownloadService.isRunning() || SystemClock.elapsedRealtime() < this.dispatchPendingUntil) {
            toast("已有任务运行，请等待完成或取消。");
            return;
        }
        if (DownloadService.ACTION_DOWNLOAD.equals(action)
                && DownloadPaths.normalizeUserPath(this.customDownloadDir) == null) {
            toast("保存目录无效，请重新选择或恢复默认");
            showOutputDirSheet();
            return;
        }
        if (!DownloadService.ACTION_SELFTEST.equals(action) && !DownloadService.hasStorageAccess(this)) {
            String message = Build.VERSION.SDK_INT >= 30
                    ? "请在系统页面允许「管理所有文件」，返回后再次开始任务。"
                    : "请允许读写存储空间，然后再次开始任务。";
            trackDialog(UiKit.showDarkMessageDialog(this, "请先授权存储访问",
                    message, "申请授权", this::openStorageAccess, "稍后"));
            return;
        }
        if (DownloadService.ACTION_DOWNLOAD.equals(action)) {
            if (currentFormats() == 0) { toast("请先选择输出格式"); return; }
            try {
                DownloadEngine.parseIds(ids);
            } catch (IOException e) {
                this.idsInput.setError("请输入有效的作品 ID 或链接");
                this.idsInput.requestFocus();
                return;
            }
        }
        Intent intent = new Intent(this, DownloadService.class)
                .setAction(action)
                .putExtra(DownloadService.EXTRA_IDS, ids)
                .putExtra(DownloadService.EXTRA_THREADS, this.threads)
                .putExtra(DownloadService.EXTRA_FORMATS, currentFormats())
                .putExtra(DownloadService.EXTRA_OUTPUT_DIR, this.customDownloadDir);
        try {
            this.dispatchStartedAt = System.currentTimeMillis();
            this.dispatchPendingUntil = SystemClock.elapsedRealtime() + 5000L;
            setBusy(true);
            this.statusText.setText("正在启动…");
            this.progressPercent.setVisibility(View.GONE);
            applyStatusBadge("preparing", "准备中");
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
            saveInputs();
            this.ui.postDelayed(this::refreshState, 250L);
        } catch (RuntimeException e) {
            this.dispatchPendingUntil = 0L;
            setBusy(false);
            showMessage("启动失败", e.toString());
        }
    }

    private void cancelTask() {
        if (!DownloadService.isRunning()) {
            toast("当前没有运行中的任务。");
            return;
        }
        try {
            startService(new Intent(this, DownloadService.class).setAction(DownloadService.ACTION_CANCEL));
            this.cancelButton.setEnabled(false);
            this.statusText.setText("正在请求取消，请等待清理…");
            applyStatusBadge("cancelling", "取消中");
        } catch (RuntimeException e) {
            showMessage("取消请求失败", e.toString());
        }
    }

    public void refreshState() {
        if (!resumed || !canUseUi() || !refreshing.compareAndSet(false, true)) return;
        this.io.execute(() -> {
            final JSONObject state = DownloadService.readState(getApplicationContext());
            String logPath = state.optString("logFile");
            File file = logPath.isEmpty() ? null : new File(logPath);
            File validLog = (file == null || isTaskLog(file)) ? file : null;
            String key = validLog == null ? "" : validLog.getAbsolutePath() + ":" + validLog.lastModified() + ":" + validLog.length();
            if (!key.equals(this.logKey)) {
                this.cachedLog = validLog != null ? readTail(validLog, 24576) : "";
                this.logKey = key;
            }
            final String logContent = this.cachedLog;
            this.ui.post(() -> applyState(state, logContent));
        });
    }

    private void applyState(JSONObject state, String logContent) {
        this.refreshing.set(false);
        if (!resumed || !canUseUi()) return;
        boolean isRunning = DownloadService.isRunning();
        // A short sync can finish between two polls.
        if (isRunning || state.optLong("startedAt") >= dispatchStartedAt) dispatchPendingUntil = 0L;
        boolean pending = SystemClock.elapsedRealtime() < this.dispatchPendingUntil;
        setBusy(isRunning || pending);
        this.cancelButton.setVisibility(isRunning ? View.VISIBLE : View.GONE);

        if (!pending || isRunning) {
            String title = state.optString("title", "准备就绪");
            this.statusText.setText(title);
            int done = state.optInt("done");
            int total = state.optInt("total");
            String rawStatus = state.optString("status");
            String statusTextLabel = statusLabel(rawStatus);
            applyStatusBadge(rawStatus, statusTextLabel.isEmpty() ? "准备就绪" : shortBadgeLabel(rawStatus, statusTextLabel));

            boolean indet = isRunning && total <= 0;
            this.progress.setIndeterminate(indet);
            int scale = total > Integer.MAX_VALUE / PROGRESS_SCALE ? 1 : PROGRESS_SCALE;
            int scaledMax = Math.max(1, total) * scale;
            int clampedDone = Math.max(0, Math.min(done, Math.max(1, total)));
            int targetScaled = clampedDone * scale;
            if (this.progress.getMax() != scaledMax) {
                this.progress.setMax(scaledMax);
                this.lastRenderedProgress = Math.min(this.lastRenderedProgress, scaledMax);
            }
            this.lastTotalForPercent = total;

            if (indet || total <= 0) {
                stopProgressAnimator();
                lastRenderedProgress = 0;
                if (!indet) progress.setProgress(0);
                this.progressPercent.setVisibility(View.GONE);
            } else {
                this.progressPercent.setVisibility(View.VISIBLE);
                animateProgressTo(targetScaled, scaledMax);
            }

            String meta = total > 0 ? done + " / " + total : "";
            if (!statusTextLabel.isEmpty() && !statusTextLabel.equals(title)) {
                meta = meta + (meta.isEmpty() ? "" : "  ·  ") + statusTextLabel;
            }
            if (state.optLong("updatedAt") > 0 && !meta.isEmpty()) {
                meta = meta + "  ·  " + new SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(new Date(state.optLong("updatedAt")));
            }
            this.progressText.setVisibility(!meta.isEmpty() && !meta.equals(title) ? View.VISIBLE : View.GONE);
            this.progressText.setText(meta);
            this.cancelButton.setEnabled(isRunning && !"cancelling".equals(rawStatus));
        }

        String displayLog = logContent.isEmpty() ? state.optString("lastLog", "尚无任务") : logContent;
        if (!this.visibleLog.equals(displayLog)) {
            this.visibleLog = displayLog;
            updateLogContent();
        }
    }

    private void stopProgressAnimator() {
        if (progressAnimator == null) return;
        progressAnimator.removeAllUpdateListeners();
        progressAnimator.cancel();
        progressAnimator = null;
    }

    private void animateProgressTo(int target, int max) {
        stopProgressAnimator();
        if (target == lastRenderedProgress && progress.getProgress() == target) {
            updatePercentText(target, max);
            return;
        }
        if (target < lastRenderedProgress || !UiKit.animatorsEnabled(this)) {
            lastRenderedProgress = target;
            progress.setProgress(target);
            updatePercentText(target, max);
            return;
        }
        progressAnimator = ValueAnimator.ofInt(lastRenderedProgress, target);
        progressAnimator.setDuration(300L);
        progressAnimator.setInterpolator(new DecelerateInterpolator(2f));
        progressAnimator.addUpdateListener(anim -> {
            int val = (Integer) anim.getAnimatedValue();
            lastRenderedProgress = val;
            progress.setProgress(val);
            updatePercentText(val, max);
        });
        progressAnimator.start();
    }

    private void updatePercentText(int current, int max) {
        if (progressPercent == null || lastTotalForPercent <= 0 || max <= 0) return;
        int pct = current >= max ? 100 : Math.max(0, Math.min(99, Math.round(current * 100f / max)));
        progressPercent.setText(pct + "%");
    }

    private String shortBadgeLabel(String status, String fallback) {
        if ("failed".equals(status)) return "失败";
        if ("interrupted".equals(status)) return "已中断";
        if ("partial".equals(status)) return "部分完成";
        if ("cancelling".equals(status)) return "取消中";
        return fallback;
    }

    private void applyStatusBadge(String status, String text) {
        if (statusBadge == null) return;
        statusBadge.setText(text);
        int bg = UiKit.SURFACE_2;
        int fg = UiKit.TEXT_SECONDARY;
        int dotColor = UiKit.TEXT_MUTED;
        boolean pulsing = false;
        if ("completed".equals(status)) {
            bg = UiKit.SUCCESS_BG;
            fg = UiKit.SUCCESS;
            dotColor = UiKit.SUCCESS;
        } else if ("failed".equals(status) || "interrupted".equals(status)
                || "partial".equals(status) || "cancelled".equals(status)) {
            bg = UiKit.ERROR_BG;
            fg = UiKit.ERROR;
            dotColor = UiKit.ERROR;
        } else if ("downloading".equals(status) || "preparing".equals(status)
                || "exporting_pdf".equals(status) || "exporting_zip".equals(status)
                || "selftest".equals(status) || "cancelling".equals(status)) {
            bg = UiKit.ACCENT_SOFT;
            fg = UiKit.ACCENT;
            dotColor = UiKit.ACCENT;
            pulsing = true;
        }
        statusBadge.setBackground(UiKit.pillBg(this, bg, 0));
        statusBadge.setTextColor(fg);
        if (pulsingDot != null) pulsingDot.setState(dotColor, pulsing);
    }

    private void setBusy(boolean busy) {
        taskBusy = busy;
        boolean editable = !busy && !parsing;
        parseButton.setEnabled(editable);
        if (busy) setThreadExpanded(false);
        threadChip.setEnabled(!busy);
        threadChip.setAlpha(busy ? 0.50f : 1f);
        if (saveDirChip != null) {
            saveDirChip.setEnabled(!busy);
            saveDirChip.setAlpha(busy ? 0.50f : 1f);
        }
        pasteChip.setEnabled(editable);
        pasteChip.setAlpha(editable ? 1f : 0.45f);
        clearInputChip.setEnabled(editable);
        idsInput.setEnabled(editable);
        imagesFormat.setEnabled(!busy);
        pdfFormat.setEnabled(!busy);
        zipFormat.setEnabled(!busy);
        imagesFormat.setAlpha(busy ? 0.52f : 1f);
        pdfFormat.setAlpha(busy ? 0.52f : 1f);
        zipFormat.setAlpha(busy ? 0.52f : 1f);
        batchResults.setSelectionEnabled(editable);
        updateSelection();
    }

    private String statusLabel(String str) {
        if (str == null) return "";
        if ("exporting_pdf".equals(str)) return "PDF 导出中";
        if ("exporting_zip".equals(str)) return "ZIP 打包中";
        if ("partial".equals(str)) return "部分完成，可查看日志";
        switch (str) {
            case "preparing": return "准备中";
            case "downloading": return "下载中";
            case "selftest": return "离线自检中";
            case "cancelling": return "等待取消清理";
            case "completed": return "已完成";
            case "cancelled": return "已取消";
            case "failed": return "失败，可查看日志";
            case "interrupted": return "任务中断，可查看日志";
            default: return "";
        }
    }

    private void openStorageAccess() {
        if (!canUseUi()) return;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                            Uri.parse("package:" + getPackageName())));
                } catch (ActivityNotFoundException e) {
                    startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
                }
            } else if (DownloadService.hasStorageAccess(this)) {
                openAppSettings();
            } else {
                requestPermissions(new String[]{
                        "android.permission.READ_EXTERNAL_STORAGE",
                        "android.permission.WRITE_EXTERNAL_STORAGE"
                }, REQUEST_STORAGE);
            }
        } catch (RuntimeException e) {
            showMessage("存储授权", "请在系统设置 → 应用 → JM 下载独立版 → 特殊应用权限中手动允许所有文件访问。\n" + e.getMessage());
        }
    }

    private void requestNotifications() {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQUEST_NOTIFICATIONS);
            } else {
                openAppSettings();
            }
        } catch (RuntimeException e) {
            showMessage("通知授权", "请在系统设置中允许 JM 下载独立版发送通知。");
        }
    }

    private void openAppSettings() {
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (!canUseUi() || grants.length == 0) return;
        if (code != REQUEST_STORAGE && code != REQUEST_NOTIFICATIONS) return;
        boolean granted = code == REQUEST_STORAGE ? DownloadService.hasStorageAccess(this)
                : getSystemService(NotificationManager.class).areNotificationsEnabled();
        if (granted) {
            toast(code == REQUEST_STORAGE ? "已获得存储权限，请重新开始任务" : "通知已开启");
        } else {
            trackDialog(UiKit.showDarkMessageDialog(this, "权限未开启",
                    code == REQUEST_STORAGE ? "下载漫画需要读写存储空间。" : "仍可下载，进度与取消操作可在应用内查看。",
                    "应用设置", () -> {
                        try { openAppSettings(); }
                        catch (RuntimeException e) { toast("请在系统设置中手动授权"); }
                    }, "关闭"));
        }
    }

    private void showHistory() {
        if (!resumed || !canUseUi()) return;
        int generation = dialogGeneration;
        toast("正在读取本机任务日志…");
        this.io.execute(() -> {
            final ArrayList<File> files = new ArrayList<>();
            addLogs(DownloadService.getLogDir(this), files);
            files.sort(Comparator.comparingLong(File::lastModified).reversed());
            if (files.size() > 150) {
                files.subList(150, files.size()).clear();
            }
            final String[] items = new String[files.size()];
            SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
            for (int i = 0; i < files.size(); i++) {
                items[i] = files.get(i).getName() + "\n" + fmt.format(new Date(files.get(i).lastModified()));
            }
            this.ui.post(() -> {
                if (!resumed || !canUseUi() || generation != dialogGeneration) return;
                if (files.isEmpty()) {
                    showMessage("历史", "暂无本机任务日志。运行任务后会自动保存；卸载应用会移除应用内历史。");
                    return;
                }
                trackDialog(UiKit.showDarkListDialog(this, "本机任务日志（最近 " + files.size() + " 条）",
                        items, idx -> showLog(files.get(idx))));
            });
        });
    }

    private void addLogs(File dir, ArrayList<File> target) {
        File[] listFiles = dir.listFiles(f -> f.isFile() && (f.getName().endsWith(".log") || f.getName().endsWith(".txt")));
        if (listFiles != null) target.addAll(Arrays.asList(listFiles));
    }

    private void showLog(final File file) {
        if (!resumed || !canUseUi()) return;
        int generation = dialogGeneration;
        this.io.execute(() -> {
            final String content = readTail(file, 120000);
            this.ui.post(() -> {
                if (resumed && generation == dialogGeneration) showMessage(file.getName(), content);
            });
        });
    }

    private boolean isTaskLog(File file) {
        try {
            return file.getCanonicalFile().getParentFile().equals(DownloadService.getLogDir(this).getCanonicalFile());
        } catch (Exception e) {
            return false;
        }
    }

    private String readTail(File file, int maxBytes) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long start = Math.max(0L, length - maxBytes);
            raf.seek(start);
            byte[] buf = new byte[(int) (length - start)];
            raf.readFully(buf);
            String text = new String(buf, StandardCharsets.UTF_8);
            if (start > 0) {
                int idx = text.indexOf('\n');
                if (idx >= 0) text = text.substring(idx + 1);
                text = "（仅显示日志末尾，完整日志保留在本机）\n" + text;
            }
            return text;
        } catch (Exception e) {
            return "日志读取失败：" + e.getMessage();
        }
    }

    private void showMessage(String title, String message) {
        if (!canUseUi()) return;
        trackDialog(UiKit.showDarkMessageDialog(this, title, message, "关闭", null, null));
    }

    private void trackDialog(Dialog dialog) {
        if (dialog == null) return;
        dialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> dialogs.remove(dialog));
    }

    private TextView label(String text, float sizeSp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(sizeSp);
        tv.setLineSpacing(dp(3), 1f);
        return tv;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(UiKit.cardBg(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(14);
        parent.addView(box, lp);
        return box;
    }

    private TextView heading(String text, float sizeSp) {
        TextView tv = label(text, sizeSp, UiKit.TEXT_PRIMARY);
        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return tv;
    }

    private Button addButton(LinearLayout row, String text, View.OnClickListener listener, boolean isAccent) {
        Button btn = UiKit.styledButton(this, text,
                isAccent ? UiKit.ACCENT : UiKit.SURFACE_2,
                isAccent ? 0 : UiKit.BORDER,
                isAccent ? UiKit.ON_ACCENT : UiKit.TEXT_PRIMARY,
                14, isAccent, listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(10));
        row.addView(btn, lp);
        return btn;
    }

    private int dp(int value) {
        return UiKit.dp(this, value);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void saveInputs() {
        getSharedPreferences("native-ui", MODE_PRIVATE).edit()
                .putString(DownloadService.EXTRA_IDS, this.idsInput.getText().toString())
                .putString(DownloadService.EXTRA_THREADS, Integer.toString(this.threads))
                .putString(DownloadPaths.PREF_CUSTOM_DIR, this.customDownloadDir)
                .apply();
    }

    @Override
    protected void onSaveInstanceState(Bundle bundle) {
        bundle.putString(DownloadService.EXTRA_IDS, this.idsInput.getText().toString());
        bundle.putString(DownloadService.EXTRA_THREADS, Integer.toString(this.threads));
        bundle.putString(DownloadPaths.PREF_CUSTOM_DIR, this.customDownloadDir);
        bundle.putBoolean("logExpanded", this.logExpanded);
        bundle.putBoolean("hadPreview", previewVisible || parsing);
        super.onSaveInstanceState(bundle);
    }

    @Override
    protected void onResume() {
        super.onResume();
        this.resumed = true;
        batchResults.setPaused(false);
        if (pulsingDot != null) pulsingDot.resumePulse();
        this.ui.removeCallbacks(this.refresh);
        this.ui.post(this.refresh);
    }

    @Override
    protected void onPause() {
        this.resumed = false;
        stopProgressAnimator();
        if (pulsingDot != null) pulsingDot.pausePulse();
        UiKit.finishHeightAnimation(resultCard);
        UiKit.finishHeightAnimation(parseStatus);
        UiKit.finishHeightAnimation(logContainer);
        UiKit.finishHeightAnimation(threadDrawer);
        UiKit.finishSelectionAnimation(threadChip);
        threadChevron.animate().cancel();
        threadChevron.setRotation(threadExpanded ? 180f : 0f);
        threadRuler.stop();
        resetThreadBadge();
        ui.removeCallbacks(saveThreadPreference);
        batchResults.setPaused(true);
        logChevron.animate().cancel();
        logChevron.setRotation(logExpanded ? 180f : 0f);
        topBarDivider.animate().cancel();
        topBarDivider.setAlpha(topBarElevated ? 1f : 0f);
        syncClearChipVisibility(!idsInput.getText().toString().trim().isEmpty(), false);
        dismissDialogs();
        this.ui.removeCallbacks(this.refresh);
        saveInputs();
        super.onPause();
    }

    private void dismissDialogs() {
        dialogGeneration++;
        if (searchDialog != null) {
            searchDialog.dismissImmediately();
            searchDialog = null;
        }
        for (Dialog dialog : new ArrayList<>(dialogs)) {
            if (dialog instanceof UiKit.AnimatedBottomSheet) {
                ((UiKit.AnimatedBottomSheet) dialog).dismissImmediately();
            } else {
                dialog.dismiss();
            }
        }
        dialogs.clear();
    }

    @Override
    protected void onDestroy() {
        this.destroyed = true;
        stopProgressAnimator();
        if (pulsingDot != null) pulsingDot.stopPulse();
        UiKit.cancelHeightAnimation(resultCard);
        UiKit.cancelHeightAnimation(parseStatus);
        UiKit.cancelHeightAnimation(logContainer);
        UiKit.cancelHeightAnimation(threadDrawer);
        UiKit.cancelSelectionAnimation(threadChip);
        dismissDialogs();
        clearBatchCovers();
        batchCoverIo.shutdownNow();
        detailCoverIo.shutdownNow();
        this.ui.removeCallbacksAndMessages(null);
        this.io.shutdownNow();
        this.parseIo.shutdownNow();
        super.onDestroy();
    }
}
