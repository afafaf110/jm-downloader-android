package com.dsh.jmdown.standalone;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/** V2 Dark Bottom-Sheet editorial details studio & animated fullscreen zoom viewer. */
final class AlbumDetails {
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final int VIEWER_BACKGROUND = 0xFF07080B;
    private static final int VIEWER_CAPSULE_BG = 0xE6171C27;

    private AlbumDetails() {}

    /** Call from the UI thread. The high-resolution supplier runs on the supplied executor. */
    static Dialog show(Activity activity, AlbumInfo info, Bitmap initialThumbnail,
                       ExecutorService background, Supplier<Bitmap> loadLarge) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        CoverUi cover = new CoverUi(activity);
        UiKit.AnimatedBottomSheet sheet = new UiKit.AnimatedBottomSheet(activity) {
            @Override protected void onDismissStarted() {
                cover.stopLoading();
            }

            @Override protected void onStop() {
                cover.dispose();
                super.onStop();
            }
        };
        sheet.setMaxHeightRatio(0.88f);

        Context context = activity;
        Configuration config = context.getResources().getConfiguration();
        int screenHdp = config.screenHeightDp > 0 ? config.screenHeightDp : 640;
        boolean sideBySide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                && config.screenWidthDp >= 600 && screenHdp >= 260;

        LinearLayout container = column(context);
        container.setPadding(dp(context, 20), dp(context, 4), dp(context, 20), dp(context, 18));

        // Top custom header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = column(context);
        TextView heading = new TextView(context);
        heading.setText("作品详情");
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setTextColor(UiKit.TEXT_PRIMARY);
        titleCol.addView(heading);
        if (!info.id.isEmpty()) {
            TextView sub = new TextView(context);
            sub.setText("JM " + info.id);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            sub.setTextColor(UiKit.ACCENT_LABEL);
            sub.setPadding(0, dp(context, 2), 0, 0);
            titleCol.addView(sub);
        }
        header.addView(titleCol, new LinearLayout.LayoutParams(0, WRAP, 1f));
        Button topClose = UiKit.dialogCloseButton(context, v -> sheet.dismiss());
        header.addView(topClose, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        container.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        View topDiv = new View(context);
        topDiv.setBackgroundColor(UiKit.BORDER_SUBTLE);
        LinearLayout.LayoutParams topDivLp = new LinearLayout.LayoutParams(MATCH, dp(context, 1));
        topDivLp.topMargin = dp(context, 10);
        topDivLp.bottomMargin = dp(context, 12);
        container.addView(topDiv, topDivLp);

        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(context, 6));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH, WRAP));

        int coverHeight = sideBySide ? Math.min(250, screenHdp * 3 / 5)
                : Math.max(120, Math.min(310, screenHdp * 2 / 5));
        LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(sideBySide
                ? dp(context, Math.min(216, config.screenWidthDp / 4)) : MATCH, dp(context, coverHeight));
        if (sideBySide) coverParams.setMarginEnd(dp(context, 16));
        else coverParams.bottomMargin = dp(context, 14);
        content.addView(cover.createPanel(), coverParams);

        LinearLayout details = column(context);
        content.addView(details, sideBySide ? new LinearLayout.LayoutParams(0, WRAP, 1f)
                : new LinearLayout.LayoutParams(MATCH, WRAP));

        // Title
        addText(details, info.title, 18, true, UiKit.TEXT_PRIMARY, 0, 4);

        // JM ID badge + author row
        LinearLayout metaRow = new LinearLayout(context);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        metaLp.topMargin = dp(context, 9);
        if (!info.id.isEmpty()) {
            TextView idBadge = new TextView(context);
            idBadge.setText("JM " + info.id);
            idBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            idBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            idBadge.setTextColor(UiKit.ACCENT);
            idBadge.setBackground(UiKit.pillBg(context, UiKit.ACCENT_SOFT, UiKit.ACCENT_BORDER));
            idBadge.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
            LinearLayout.LayoutParams idLp = new LinearLayout.LayoutParams(WRAP, WRAP);
            idLp.setMarginEnd(dp(context, 8));
            metaRow.addView(idBadge, idLp);
        }
        TextView authorView = new TextView(context);
        authorView.setText("作者 · " + (info.author.isEmpty() ? "暂无" : info.author));
        authorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        authorView.setTextColor(UiKit.TEXT_SECONDARY);
        authorView.setMaxLines(2);
        authorView.setEllipsize(TextUtils.TruncateAt.END);
        metaRow.addView(authorView, new LinearLayout.LayoutParams(0, WRAP, 1f));
        details.addView(metaRow, metaLp);

        // 2-column compact stat tiles
        List<String[]> stats = new ArrayList<>();
        collectStat(stats, "点赞", info.likes);
        collectStat(stats, "观看", info.views);
        collectStat(stats, "评论", info.comments);
        collectStat(stats, "收藏", info.favorites);
        collectStat(stats, "页数", info.pages);
        if (!stats.isEmpty()) {
            addStatsGrid(details, stats);
        }

        section(details, "标签", info.tags);
        section(details, "简介", info.description);
        if (!info.source.isEmpty()) addText(details, "来源 · " + info.source, 12, false, UiKit.TEXT_MUTED, 12, 2);
        addText(details, "作品资料与统计以来源站点返回为准。", 11.5f, false, UiKit.TEXT_MUTED, 6, 2);

        container.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP, 1f));

        // Footer action bar
        View footDiv = new View(context);
        footDiv.setBackgroundColor(UiKit.BORDER_SUBTLE);
        LinearLayout.LayoutParams footDivLp = new LinearLayout.LayoutParams(MATCH, dp(context, 1));
        footDivLp.topMargin = dp(context, 12);
        footDivLp.bottomMargin = dp(context, 12);
        container.addView(footDiv, footDivLp);

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        if (!info.id.isEmpty()) {
            Button copyBtn = UiKit.styledButton(context, "复制 JM ID", UiKit.SURFACE_2, UiKit.BORDER,
                    UiKit.TEXT_PRIMARY, 14, false, v -> copyId(activity, info.id));
            copyBtn.setText(UiKit.iconText(context, UiKit.IC_COPY, 15, UiKit.TEXT_PRIMARY, "复制 JM ID"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(context, 48), 1f);
            clp.setMarginEnd(dp(context, 10));
            footer.addView(copyBtn, clp);
        }
        Button closeBtn = UiKit.styledButton(context, "关闭", UiKit.ACCENT, 0,
                UiKit.ON_ACCENT, 14, true, v -> sheet.dismiss());
        footer.addView(closeBtn, new LinearLayout.LayoutParams(0, dp(context, 48), 1f));
        container.addView(footer, new LinearLayout.LayoutParams(MATCH, WRAP));

        sheet.setSheetContent(container, true);
        if (!sheet.safeShow()) return null;

        cover.start(sheet, initialThumbnail, background, loadLarge);
        return sheet;
    }

    private static boolean tryShow(Activity activity, Dialog dialog) {
        if (activity.isFinishing() || activity.isDestroyed()) return false;
        try {
            dialog.show();
            return dialog.isShowing();
        } catch (WindowManager.BadTokenException gone) {
            return false;
        }
    }

    private static void collectStat(List<String[]> list, String label, String value) {
        if (value != null && !value.isEmpty()) list.add(new String[]{label, value});
    }

    private static void addStatsGrid(LinearLayout parent, List<String[]> stats) {
        Context ctx = parent.getContext();
        LinearLayout grid = column(ctx);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(MATCH, WRAP);
        glp.topMargin = dp(ctx, 12);
        for (int i = 0; i < stats.size(); i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
            if (i > 0) rlp.topMargin = dp(ctx, 8);
            row.addView(statTile(ctx, stats.get(i)[0], stats.get(i)[1]),
                    new LinearLayout.LayoutParams(0, WRAP, 1f));
            View spacer = new View(ctx);
            row.addView(spacer, new LinearLayout.LayoutParams(dp(ctx, 8), 1));
            if (i + 1 < stats.size()) {
                row.addView(statTile(ctx, stats.get(i + 1)[0], stats.get(i + 1)[1]),
                        new LinearLayout.LayoutParams(0, WRAP, 1f));
            } else {
                row.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
            }
            grid.addView(row, rlp);
        }
        parent.addView(grid, glp);
    }

    private static View statTile(Context ctx, String label, String value) {
        LinearLayout tile = column(ctx);
        tile.setBackground(UiKit.insetBg(ctx, 12));
        tile.setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 12), dp(ctx, 9));
        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        lbl.setTextColor(UiKit.TEXT_MUTED);
        tile.addView(lbl);
        TextView val = new TextView(ctx);
        val.setText(value);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        val.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        val.setTextColor(UiKit.TEXT_PRIMARY);
        val.setPadding(0, dp(ctx, 2), 0, 0);
        val.setMaxLines(1);
        val.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(val);
        return tile;
    }

    private static void section(LinearLayout parent, String label, String value) {
        if (value == null || value.isEmpty()) return;
        addText(parent, label, 13, true, UiKit.TEXT_MUTED, 14, 0);
        addText(parent, value, 14, false, UiKit.TEXT_PRIMARY, 5, 4);
    }

    private static void copyId(Activity activity, String id) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        try {
            ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
            if (clipboard == null) {
                Toast.makeText(activity, "剪贴板不可用", Toast.LENGTH_SHORT).show();
                return;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("JM ID", id));
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(activity, "已复制 JM ID", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException unavailable) {
            Toast.makeText(activity, "复制失败，请稍后重试", Toast.LENGTH_SHORT).show();
        }
    }

    private static void addText(LinearLayout parent, String value, float sizeSp, boolean bold,
                                int color, int topDp, int lineSpaceDp) {
        Context context = parent.getContext();
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setTextColor(color);
        if (lineSpaceDp > 0) text.setLineSpacing(dp(context, lineSpaceDp), 1f);
        text.setAutoLinkMask(0);
        text.setText(value); // Upstream values are ordinary strings, never HTML or links.
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(context, topDp);
        parent.addView(text, params);
    }

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static boolean usable(Bitmap bitmap) {
        return bitmap != null && !bitmap.isRecycled();
    }

    private static final class CoverUi {
        private final Activity activity;
        private final Context context;
        private Bitmap cover;
        private ImageView preview;
        private TextView placeholder;
        private TextView caption;
        private Dialog owner;
        private ViewerDialog viewer;
        private ZoomView zoom;
        private Future<?> request;
        private boolean disposed;

        private final Handler ui = new Handler(Looper.getMainLooper());

        CoverUi(Activity activity) {
            this.activity = activity;
            this.context = activity;
        }

        View createPanel() {
            FrameLayout frame = new FrameLayout(context);
            frame.setBackground(UiKit.shape(context, UiKit.INSET, UiKit.BORDER, 1f, 16));
            frame.setClipToOutline(true);

            preview = new ImageView(context);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            preview.setContentDescription("查看完整封面");
            preview.setOnClickListener(v -> openViewer());
            frame.addView(preview, new FrameLayout.LayoutParams(MATCH, MATCH));

            placeholder = new TextView(context);
            placeholder.setGravity(Gravity.CENTER);
            placeholder.setTextSize(13f);
            placeholder.setTextColor(UiKit.TEXT_MUTED);
            frame.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));

            caption = new TextView(context);
            caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            caption.setTextColor(UiKit.TEXT_PRIMARY);
            caption.setBackground(UiKit.pillBg(context, 0xCC0D1017, UiKit.BORDER_HIGHLIGHT));
            caption.setPadding(dp(context, 13), dp(context, 5), dp(context, 13), dp(context, 5));
            caption.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            capLp.bottomMargin = dp(context, 10);
            frame.addView(caption, capLp);

            return frame;
        }

        void start(Dialog dialog, Bitmap thumbnail, ExecutorService background, Supplier<Bitmap> supplier) {
            if (disposed) return;
            owner = dialog;
            cover = usable(thumbnail) ? thumbnail : null;
            boolean loading = background != null && supplier != null;
            render(loading);
            if (!loading) return;
            // The supplier may still be in I/O after cancellation. Never capture the Activity.
            WeakReference<CoverUi> target = new WeakReference<>(this);
            Handler main = ui;
            try {
                request = background.submit(() -> {
                    Bitmap large;
                    try {
                        large = supplier.get();
                    } catch (RuntimeException | OutOfMemoryError error) {
                        large = null;
                    }
                    if (Thread.currentThread().isInterrupted()) return;
                    Bitmap result = large;
                    main.post(() -> {
                        CoverUi panel = target.get();
                        if (panel != null && panel.active()) panel.applyCover(result);
                    });
                });
            } catch (RejectedExecutionException stopped) {
                render(false);
            }
        }

        private boolean active() {
            return !disposed && owner != null && owner.isShowing()
                    && !activity.isFinishing() && !activity.isDestroyed();
        }

        private void applyCover(Bitmap result) {
            request = null;
            if (usable(result)) {
                cover = result;
                if (viewer != null && viewer.isShowing() && zoom != null) zoom.setCover(result);
            }
            render(false);
        }

        private void render(boolean loading) {
            boolean ready = usable(cover);
            preview.setImageDrawable(ready ? new BitmapDrawable(context.getResources(), cover) : null);
            preview.setVisibility(ready ? View.VISIBLE : View.INVISIBLE);
            placeholder.setVisibility(ready ? View.GONE : View.VISIBLE);
            placeholder.setText(loading ? "封面加载中…" : "暂无封面");
            caption.setVisibility(ready ? View.VISIBLE : View.GONE);
            caption.setText(loading ? "正在加载高清图…" : "点按查看完整封面");
        }

        private void openViewer() {
            if (!active() || !usable(cover) || viewer != null) return;
            ViewerDialog full = new ViewerDialog(activity);
            Context viewerContext = full.getContext();

            FrameLayout stage = new FrameLayout(viewerContext);
            stage.setBackgroundColor(VIEWER_BACKGROUND);

            ZoomView image = new ZoomView(viewerContext);
            image.setContentDescription("完整封面");
            image.setCover(cover);
            stage.addView(image, new FrameLayout.LayoutParams(MATCH, MATCH));

            // Floating dark glass capsule bottom controls
            LinearLayout controls = new LinearLayout(viewerContext);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            controls.setBackground(UiKit.shape(viewerContext, VIEWER_CAPSULE_BG, UiKit.BORDER_HIGHLIGHT, 1f, 20));
            controls.setPaddingRelative(dp(viewerContext, 16), dp(viewerContext, 8),
                    dp(viewerContext, 10), dp(viewerContext, 8));

            TextView hint = new TextView(viewerContext);
            hint.setText("双指或双击缩放");
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            hint.setTextColor(UiKit.TEXT_SECONDARY);
            controls.addView(hint, new LinearLayout.LayoutParams(0, WRAP, 1f));

            Button zoomButton = UiKit.styledButton(viewerContext, "放大 / 还原",
                    UiKit.SURFACE_2, UiKit.BORDER, UiKit.TEXT_PRIMARY, 12, false,
                    v -> image.toggleZoom(image.getWidth() / 2f, image.getHeight() / 2f));
            LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(WRAP, dp(viewerContext, 44));
            zlp.setMarginEnd(dp(viewerContext, 8));
            controls.addView(zoomButton, zlp);

            Button close = UiKit.styledButton(viewerContext, "关闭",
                    UiKit.ACCENT, 0, UiKit.ON_ACCENT, 12, true,
                    v -> full.dismiss());
            controls.addView(close, new LinearLayout.LayoutParams(WRAP, dp(viewerContext, 44)));

            FrameLayout.LayoutParams ctrlLp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            ctrlLp.setMargins(dp(viewerContext, 16), 0, dp(viewerContext, 16), dp(viewerContext, 18));
            stage.addView(controls, ctrlLp);

            full.bindStage(stage);
            full.setOnDismissListener(d -> {
                image.setImageDrawable(null);
                if (viewer == full) {
                    viewer = null;
                    zoom = null;
                }
            });
            if (!tryShow(activity, full)) {
                image.setImageDrawable(null);
                return;
            }
            Window window = full.getWindow();
            if (window != null) {
                window.setLayout(MATCH, MATCH);
                window.setStatusBarColor(VIEWER_BACKGROUND);
                window.setNavigationBarColor(VIEWER_BACKGROUND);
            }
            viewer = full;
            zoom = image;
        }

        void stopLoading() {
            owner = null;
            if (request != null) request.cancel(true);
            request = null;
            ui.removeCallbacksAndMessages(null);
        }

        void dispose() {
            if (disposed) return;
            disposed = true;
            stopLoading();
            // The list, preview, zoom view and render thread can share the same bitmap.
            // Drop drawable references; never recycle an image handed to a View.
            if (zoom != null) zoom.setImageDrawable(null);
            if (viewer != null) viewer.dismissImmediately();
            viewer = null;
            zoom = null;
            preview.setOnClickListener(null);
            preview.setImageDrawable(null);
            cover = null;
        }
    }

    /** Fullscreen viewer with smooth fade+scale enter/exit. */
    private static final class ViewerDialog extends Dialog {
        private final Activity host;
        private View stage;
        private boolean closing;

        ViewerDialog(Activity host) {
            super(host, android.R.style.Theme_Material_NoActionBar);
            this.host = host;
            requestWindowFeature(Window.FEATURE_NO_TITLE);
        }

        void bindStage(View stage) {
            this.stage = stage;
            setContentView(stage);
        }

        @Override public void show() {
            super.show();
            if (stage != null && UiKit.animatorsEnabled(host)) {
                stage.setAlpha(0f);
                stage.setScaleX(0.96f);
                stage.setScaleY(0.96f);
                stage.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(new DecelerateInterpolator(2f))
                        .start();
            }
        }

        @Override public void onBackPressed() { dismiss(); }

        @Override public void dismiss() {
            if (closing) return;
            if (!isShowing() || stage == null || !UiKit.animatorsEnabled(host)
                    || host.isFinishing() || host.isDestroyed()) {
                dismissImmediately();
                return;
            }
            closing = true;
            stage.animate().cancel();
            stage.animate()
                    .alpha(0f)
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .setDuration(180L)
                    .setInterpolator(new AccelerateInterpolator(1.4f))
                    .withEndAction(() -> {
                        if (isShowing()) {
                            try { super.dismiss(); } catch (IllegalArgumentException ignored) {}
                        }
                    })
                    .start();
        }

        void dismissImmediately() {
            closing = true;
            if (stage != null) stage.animate().cancel();
            if (isShowing()) {
                try { super.dismiss(); } catch (IllegalArgumentException ignored) {}
            }
        }

        @Override protected void onStop() {
            if (stage != null) stage.animate().cancel();
            super.onStop();
        }
    }

    private static final class ZoomView extends ImageView {
        private static final float MAX_ZOOM = 5f;
        private final Matrix matrix = new Matrix();
        private final GestureDetector gestures;
        private final ScaleGestureDetector pinch;
        private float fit = 1f;
        private float scale = 1f;
        private float x;
        private float y;
        private boolean multiTouch;

        ZoomView(Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            GestureDetector.SimpleOnGestureListener listener = new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }

                @Override public boolean onDoubleTap(MotionEvent event) {
                    toggleZoom(event.getX(), event.getY());
                    return true;
                }

                @Override public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
                    if (!multiTouch && !pinch.isInProgress()) {
                        x -= dx;
                        y -= dy;
                        drawMatrix();
                    }
                    return true;
                }
            };
            gestures = new GestureDetector(context, listener);
            gestures.setOnDoubleTapListener(listener);
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    zoomTo(scale * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
        }

        void setCover(Bitmap bitmap) {
            setImageDrawable(new BitmapDrawable(getResources(), bitmap));
            reset();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            reset();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) multiTouch = false;
            pinch.onTouchEvent(event);
            if (action == MotionEvent.ACTION_POINTER_DOWN && !multiTouch) {
                multiTouch = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                gestures.onTouchEvent(cancel);
                cancel.recycle();
            }
            if (!multiTouch) gestures.onTouchEvent(event);
            return true;
        }

        void toggleZoom(float focusX, float focusY) {
            zoomTo(scale > fit * 1.01f ? fit : fit * 2.5f, focusX, focusY);
        }

        private void reset() {
            Drawable art = getDrawable();
            if (art == null || getWidth() <= 0 || getHeight() <= 0) return;
            fit = Math.min(getWidth() / (float) art.getIntrinsicWidth(),
                    getHeight() / (float) art.getIntrinsicHeight());
            scale = fit;
            x = y = 0;
            drawMatrix();
        }

        private void zoomTo(float target, float focusX, float focusY) {
            if (!Float.isFinite(target)) return;
            target = Math.max(fit, Math.min(fit * MAX_ZOOM, target));
            float factor = target / scale;
            x = focusX - (focusX - x) * factor;
            y = focusY - (focusY - y) * factor;
            scale = target;
            drawMatrix();
        }

        private void drawMatrix() {
            Drawable art = getDrawable();
            if (art == null) return;
            x = clampOffset(x, getWidth(), art.getIntrinsicWidth() * scale);
            y = clampOffset(y, getHeight(), art.getIntrinsicHeight() * scale);
            matrix.setScale(scale, scale);
            matrix.postTranslate(x, y);
            setImageMatrix(matrix);
        }

        private static float clampOffset(float offset, float viewport, float image) {
            return image <= viewport ? (viewport - image) / 2f
                    : Math.max(viewport - image, Math.min(0f, offset));
        }
    }
}
