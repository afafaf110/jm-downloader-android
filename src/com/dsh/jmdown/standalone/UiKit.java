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

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.WeakHashMap;
import java.util.function.IntConsumer;

/**
 * Shared Obsidian Studio x Luminous Warm Amber native Android UI & motion primitives (pure SDK API 24-34).
 * Motion & queue-progress inspirations adapted from Lucian UX/UI Prompt (#083):
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#083
 */
final class UiKit {
    // ── Surface & Canvas Palette ──
    static final int BG = 0xFF0C0E13;
    static final int TOPBAR = 0xFF0C0E13;
    static final int TOPBAR_SCROLLED = 0xFF141822;
    static final int SURFACE_1 = 0xFF151923;
    static final int SURFACE_SHEET = 0xFF171C27;
    static final int SURFACE_2 = 0xFF1F2534;
    static final int INSET = 0xFF0F1219;
    static final int CONSOLE = 0xFF0A0C11;

    // ── Borders & Highlights ──
    static final int BORDER = 0xFF252C3C;
    static final int BORDER_SUBTLE = 0xFF1D2230;
    static final int BORDER_HIGHLIGHT = 0xFF343E54;
    static final int HANDLE_COLOR = 0xFF3A4356;

    // ── Typography ──
    static final int TEXT_PRIMARY = 0xFFF3F5F9;
    static final int TEXT_SECONDARY = 0xFF9AA4B8;
    static final int TEXT_MUTED = 0xFF6B768B;

    // ── Brand & Semantic Accents ──
    static final int ACCENT = 0xFFF29B63;
    static final int ACCENT_END = 0xFFF8C28B;
    static final int ACCENT_GLOW = 0x33F29B63;
    static final int ACCENT_SOFT = 0xFF2A211C;
    static final int ACCENT_BORDER = 0x78F29B63;
    static final int ACCENT_LABEL = 0xFFE6A97C;
    static final int SELECTED_CARD_BG = 0xFF1E1A1D;
    static final int SELECTED_CARD_BORDER = 0x78F29B63;
    static final int ON_ACCENT = 0xFF140F0B;

    static final int SUCCESS = 0xFF34D399;
    static final int SUCCESS_BG = 0xFF132922;
    static final int SUCCESS_BORDER = 0x4D34D399;
    static final int WARN = 0xFFF5B749;
    static final int WARN_BG = 0xFF2B2214;
    static final int WARN_BORDER = 0x59F5B749;
    static final int ERROR = 0xFFF87171;
    static final int ERROR_BG = 0xFF2D181C;
    static final int ERROR_BORDER = 0x59F87171;

    // Search studio
    static final int TAG_NEUTRAL_BG = 0xFF1A202E;
    static final int TAG_NEUTRAL_BORDER = 0xFF2A3347;
    static final int TAG_NEUTRAL_TEXT = 0xFFB8C2D4;
    static final int TAG_INCLUDE_BG = 0xFF2D2118;
    static final int TAG_INCLUDE_BORDER = 0xB8F29B63;
    static final int TAG_INCLUDE_TEXT = 0xFFF8C28B;
    static final int TAG_EXCLUDE_BG = 0xFF2F171C;
    static final int TAG_EXCLUDE_BORDER = 0xB8F87171;
    static final int TAG_EXCLUDE_TEXT = 0xFFFCA5A5;
    static final int SKELETON_BASE = 0xFF1C2230;
    static final int SKELETON_HIGHLIGHT = 0xFF2D364B;
    static final int FLOATING_DOCK_BG = 0xF21B2130;
    static final int FLOATING_DOCK_BORDER = 0xFF39445C;

    static final int SCRIM = 0xB8040508;
    static final int RIPPLE_DARK = 0x26FFFFFF;
    static final int RIPPLE_ACCENT = 0x2E000000;

    // ── Canvas Vector Icon Kinds ──
    static final int IC_PASTE = 1;
    static final int IC_CLEAR = 2;
    static final int IC_BOLT = 3;
    static final int IC_IMAGE = 4;
    static final int IC_PDF = 5;
    static final int IC_ZIP = 6;
    static final int IC_SHIELD = 7;
    static final int IC_SYNC = 8;
    static final int IC_LAUNCH = 9;
    static final int IC_LOG = 10;
    static final int IC_CHEVRON = 11;
    static final int IC_CHEVRON_RIGHT = 12;
    static final int IC_PLAY = 13;
    static final int IC_COPY = 14;
    static final int IC_SEARCH = 15;
    static final int ICON_FOLDER = 16;
    static final int IC_FILTER = 17;
    static final int IC_DOWNLOAD = 18;
    static final int IC_PLUS = 19;
    static final int IC_BAN = 20;
    static final int IC_HISTORY = 21;
    static final int IC_TRASH = 22;
    static final int IC_CHECK = 23;

    private static final WeakHashMap<View, ValueAnimator> HEIGHT_ANIMATORS = new WeakHashMap<>();
    private static final WeakHashMap<View, ValueAnimator> SELECTION_ANIMATORS = new WeakHashMap<>();
    // Animator callbacks hold their target strongly, even when the map key is weak.
    private static final View.OnAttachStateChangeListener STOP_ON_DETACH =
            new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    cancelHeightAnimation(v);
                    finishSelectionAnimation(v);
                }
            };

    private static void startTracked(WeakHashMap<View, ValueAnimator> animations,
                                     View view, ValueAnimator animator) {
        if (!HEIGHT_ANIMATORS.containsKey(view) && !SELECTION_ANIMATORS.containsKey(view)) {
            view.addOnAttachStateChangeListener(STOP_ON_DETACH);
        }
        animations.put(view, animator);
        animator.start();
    }

    private static ValueAnimator untrack(WeakHashMap<View, ValueAnimator> animations, View view) {
        ValueAnimator animator = animations.remove(view);
        if (animator != null && !HEIGHT_ANIMATORS.containsKey(view) && !SELECTION_ANIMATORS.containsKey(view)) {
            view.removeOnAttachStateChangeListener(STOP_ON_DETACH);
        }
        return animator;
    }

    private UiKit() {}

    static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    static float dpf(Context ctx, float value) {
        return value * ctx.getResources().getDisplayMetrics().density;
    }

    static boolean animatorsEnabled(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            return ValueAnimator.areAnimatorsEnabled();
        }
        try {
            return Settings.Global.getFloat(ctx.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static long animDuration(Context ctx, long durationMs) {
        return animatorsEnabled(ctx) ? durationMs : 1L;
    }

    static GradientDrawable shape(Context ctx, int fill, int strokeColor, float strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dpf(ctx, radiusDp));
        if (strokeColor != 0 && strokeDp > 0f) {
            d.setStroke(Math.max(1, Math.round(dpf(ctx, strokeDp))), strokeColor);
        }
        return d;
    }

    static GradientDrawable topRoundedShape(Context ctx, int fill, int strokeColor, float strokeDp, int topRadiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        float r = dpf(ctx, topRadiusDp);
        d.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        if (strokeColor != 0 && strokeDp > 0f) {
            d.setStroke(Math.max(1, Math.round(dpf(ctx, strokeDp))), strokeColor);
        }
        return d;
    }

    static Drawable cardBg(Context ctx) {
        return shape(ctx, SURFACE_1, BORDER, 1f, 22);
    }

    static GradientDrawable insetBg(Context ctx, int radiusDp) {
        return shape(ctx, INSET, BORDER_SUBTLE, 1f, radiusDp);
    }

    static StateListDrawable focusInputBg(Context ctx, int radiusDp) {
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, shape(ctx, INSET, ACCENT, 1.5f, radiusDp));
        sld.addState(new int[0], shape(ctx, INSET, BORDER, 1f, radiusDp));
        return sld;
    }

    static GradientDrawable pillBg(Context ctx, int fill, int strokeColor) {
        return shape(ctx, fill, strokeColor, strokeColor != 0 ? 1f : 0f, 999);
    }

    static Drawable accentGradientDrawable(Context ctx, int radiusDp) {
        StateListDrawable content = new StateListDrawable();
        content.addState(new int[]{-android.R.attr.state_enabled}, shape(ctx, INSET, BORDER_SUBTLE, 1f, radiusDp));
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ACCENT, ACCENT_END}
        );
        grad.setCornerRadius(dpf(ctx, radiusDp));
        content.addState(new int[0], grad);
        GradientDrawable mask = shape(ctx, 0xFFFFFFFF, 0, 0f, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_ACCENT), content, mask);
    }

    static Drawable buttonDrawable(Context ctx, int fill, int strokeColor, int radiusDp, boolean isAccent) {
        if (isAccent) return accentGradientDrawable(ctx, radiusDp);
        StateListDrawable content = new StateListDrawable();
        if (fill != 0) {
            content.addState(new int[]{-android.R.attr.state_enabled}, shape(ctx, INSET, BORDER_SUBTLE, 1f, radiusDp));
        } else {
            content.addState(new int[]{-android.R.attr.state_enabled}, shape(ctx, 0, 0, 0f, radiusDp));
        }
        content.addState(new int[0], shape(ctx, fill, strokeColor, strokeColor != 0 ? 1f : 0f, radiusDp));
        GradientDrawable mask = shape(ctx, 0xFFFFFFFF, 0, 0f, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_DARK), content, mask);
    }

    static Drawable iconRipple(Context ctx, int radiusDp) {
        GradientDrawable mask = shape(ctx, 0xFFFFFFFF, 0, 0f, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_DARK), null, mask);
    }

    static Drawable cardRipple(Context ctx, int fill, int strokeColor, int radiusDp) {
        GradientDrawable content = shape(ctx, fill, strokeColor, strokeColor != 0 ? 1f : 0f, radiusDp);
        GradientDrawable mask = shape(ctx, 0xFFFFFFFF, 0, 0f, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_DARK), content, mask);
    }

    static Drawable createProgressDrawable(Context ctx) {
        GradientDrawable bg = shape(ctx, INSET, BORDER_SUBTLE, 1f, 999);
        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ACCENT, 0xFFFAD19B}
        );
        fill.setCornerRadius(dpf(ctx, 999));
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layer = new LayerDrawable(new Drawable[]{bg, clip});
        layer.setId(0, android.R.id.background);
        layer.setId(1, android.R.id.progress);
        return layer;
    }

    static void attachSpringPress(View v) {
        v.setOnTouchListener((view, event) -> {
            if (!view.isEnabled() || !animatorsEnabled(view.getContext())) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate()
                        .setStartDelay(0)
                        .scaleX(0.965f)
                        .scaleY(0.965f)
                        .setDuration(animDuration(view.getContext(), 85L))
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate()
                        .setStartDelay(0)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(animDuration(view.getContext(), 240L))
                        .setInterpolator(new OvershootInterpolator(1.6f))
                        .start();
            }
            return false;
        });
    }

    static Button styledButton(Context ctx, String text, int fill, int strokeColor,
                               int textColor, int radiusDp, boolean isAccent,
                               View.OnClickListener listener) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setTextSize(14f);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create(isAccent ? Typeface.DEFAULT : Typeface.create("sans-serif-medium", Typeface.NORMAL),
                isAccent ? Typeface.BOLD : Typeface.NORMAL));
        b.setMinWidth(dp(ctx, 48));
        b.setMinimumWidth(dp(ctx, 48));
        b.setMinHeight(dp(ctx, 48));
        b.setMinimumHeight(dp(ctx, 48));
        b.setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6));
        int[][] states = {new int[]{-android.R.attr.state_enabled}, new int[0]};
        b.setTextColor(new ColorStateList(states, new int[]{TEXT_MUTED, textColor}));
        b.setBackground(buttonDrawable(ctx, fill, strokeColor, radiusDp, isAccent));
        b.setStateListAnimator(null);
        attachSpringPress(b);
        if (listener != null) b.setOnClickListener(listener);
        return b;
    }

    static Button dialogCloseButton(Context ctx, View.OnClickListener listener) {
        Button close = new Button(ctx);
        close.setText("×");
        close.setTextSize(20f);
        close.setTextColor(TEXT_SECONDARY);
        close.setAllCaps(false);
        close.setPadding(0, 0, 0, 0);
        close.setMinWidth(0);
        close.setMinimumWidth(0);
        close.setMinHeight(0);
        close.setMinimumHeight(0);
        close.setGravity(Gravity.CENTER);
        close.setBackground(buttonDrawable(ctx, SURFACE_2, BORDER, 999, false));
        close.setStateListAnimator(null);
        close.setContentDescription("关闭");
        attachSpringPress(close);
        close.setOnClickListener(listener);
        return close;
    }

    static Drawable createCustomCheckboxDrawable(Context ctx) {
        int hitSize = dp(ctx, 48);
        int boxSize = dp(ctx, 24);
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_checked}, new RoundedCheckDrawable(ctx, hitSize, boxSize, true));
        sld.addState(new int[0], new RoundedCheckDrawable(ctx, hitSize, boxSize, false));
        return sld;
    }

    static Drawable vectorIcon(Context ctx, int kind, int sizeDp, int color) {
        int px = dp(ctx, sizeDp);
        VectorIconDrawable d = new VectorIconDrawable(ctx, kind, px, color);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** Inline vertically-centered vector icon + text so wide buttons center icon & label together. */
    static CharSequence iconText(Context ctx, int kind, int iconSizeDp, int iconColor, String text) {
        Drawable icon = vectorIcon(ctx, kind, iconSizeDp, iconColor);
        SpannableStringBuilder sb = new SpannableStringBuilder("\u200B  ");
        sb.append(text);
        sb.setSpan(new CenteredImageSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private static final class CenteredImageSpan extends ImageSpan {
        CenteredImageSpan(Drawable d) {
            super(d, ALIGN_BOTTOM);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            Drawable b = getDrawable();
            Paint.FontMetricsInt fm = paint.getFontMetricsInt();
            int transY = y + (fm.descent + fm.ascent - b.getBounds().bottom) / 2;
            canvas.save();
            canvas.translate(x, transY);
            b.draw(canvas);
            canvas.restore();
        }
    }

    // ── Height Expand / Collapse Animator (Zero Jump) ──

    static void cancelHeightAnimation(View target) {
        if (target == null) return;
        ValueAnimator running = untrack(HEIGHT_ANIMATORS, target);
        if (running != null) {
            running.removeAllUpdateListeners();
            running.removeAllListeners();
            running.cancel();
            ViewGroup.LayoutParams lp = target.getLayoutParams();
            if (lp != null) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setLayoutParams(lp);
            }
            target.setAlpha(1f);
        }
    }

    static void finishHeightAnimation(View target) {
        ValueAnimator running = HEIGHT_ANIMATORS.get(target);
        if (running != null) running.end();
    }

    static void animateHeight(View target, boolean expand, long durationMs, Runnable onEnd) {
        if (target == null) return;
        float startAlpha = target.getVisibility() == View.VISIBLE ? target.getAlpha() : 0f;
        cancelHeightAnimation(target);
        ViewGroup.LayoutParams rawLp = target.getLayoutParams();
        if (rawLp == null) return;

        Context ctx = target.getContext();
        long dur = target.isAttachedToWindow() ? animDuration(ctx, durationMs) : 0L;

        if (expand) {
            int parentW = 0;
            if (target.getParent() instanceof View) {
                View p = (View) target.getParent();
                parentW = p.getWidth() - p.getPaddingLeft() - p.getPaddingRight();
            }
            if (parentW <= 0) {
                DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
                parentW = Math.min(dm.widthPixels, dp(ctx, 600)) - dp(ctx, 64);
            }
            if (rawLp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
                parentW = Math.max(1, parentW - mlp.leftMargin - mlp.rightMargin);
            }

            int startH = (target.getVisibility() == View.VISIBLE && target.getHeight() > 0) ? target.getHeight() : 0;
            target.setVisibility(View.VISIBLE);
            target.measure(
                    View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            );
            int targetH = target.getMeasuredHeight();
            if (dur <= 1L || targetH <= 0 || startH == targetH) {
                rawLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setLayoutParams(rawLp);
                target.setAlpha(1f);
                if (onEnd != null) onEnd.run();
                return;
            }

            rawLp.height = startH;
            target.setLayoutParams(rawLp);
            target.setAlpha(startAlpha);

            ValueAnimator anim = ValueAnimator.ofInt(startH, targetH);
            anim.setDuration(dur);
            anim.setInterpolator(new DecelerateInterpolator(2.2f));
            anim.addUpdateListener(a -> {
                ViewGroup.LayoutParams lp = target.getLayoutParams();
                if (lp == null) return;
                lp.height = (Integer) a.getAnimatedValue();
                target.setLayoutParams(lp);
                float f = a.getAnimatedFraction();
                target.setAlpha(startAlpha + (1f - startAlpha) * Math.min(1f, f * 1.35f));
            });
            anim.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
                @Override public void onAnimationEnd(Animator animation) {
                    untrack(HEIGHT_ANIMATORS, target);
                    if (cancelled) return;
                    ViewGroup.LayoutParams lp = target.getLayoutParams();
                    if (lp != null) {
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                        target.setLayoutParams(lp);
                    }
                    target.setAlpha(1f);
                    if (onEnd != null) onEnd.run();
                }
            });
            startTracked(HEIGHT_ANIMATORS, target, anim);
        } else {
            if (target.getVisibility() == View.GONE) {
                if (onEnd != null) onEnd.run();
                return;
            }
            int startH = target.getHeight();
            if (dur <= 1L || startH <= 0) {
                target.setVisibility(View.GONE);
                rawLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setLayoutParams(rawLp);
                target.setAlpha(1f);
                if (onEnd != null) onEnd.run();
                return;
            }

            ValueAnimator anim = ValueAnimator.ofInt(startH, 0);
            anim.setDuration(dur);
            anim.setInterpolator(new AccelerateDecelerateInterpolator());
            anim.addUpdateListener(a -> {
                ViewGroup.LayoutParams lp = target.getLayoutParams();
                if (lp == null) return;
                lp.height = (Integer) a.getAnimatedValue();
                target.setLayoutParams(lp);
                float f = a.getAnimatedFraction();
                target.setAlpha(startAlpha * Math.max(0f, 1f - f * 1.3f));
            });
            anim.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
                @Override public void onAnimationEnd(Animator animation) {
                    untrack(HEIGHT_ANIMATORS, target);
                    if (cancelled) return;
                    target.setVisibility(View.GONE);
                    ViewGroup.LayoutParams lp = target.getLayoutParams();
                    if (lp != null) {
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                        target.setLayoutParams(lp);
                    }
                    target.setAlpha(1f);
                    if (onEnd != null) onEnd.run();
                }
            });
            startTracked(HEIGHT_ANIMATORS, target, anim);
        }
    }

    // ── Smooth Card Selection Color & Border Interpolation ──

    static void cancelSelectionAnimation(View card) {
        if (card == null) return;
        ValueAnimator running = untrack(SELECTION_ANIMATORS, card);
        if (running != null) {
            running.removeAllUpdateListeners();
            running.removeAllListeners();
            running.cancel();
        }
    }

    static void finishSelectionAnimation(View card) {
        ValueAnimator running = SELECTION_ANIMATORS.get(card);
        if (running != null) running.end();
    }

    static void applyCardSelectionImmediate(View card, boolean selected, int radiusDp) {
        cancelSelectionAnimation(card);
        Context ctx = card.getContext();
        int fill = selected ? SELECTED_CARD_BG : INSET;
        int stroke = selected ? SELECTED_CARD_BORDER : BORDER_SUBTLE;
        SelectionCardDrawable d = new SelectionCardDrawable(ctx, fill, stroke, radiusDp);
        card.setBackground(d);
    }

    static void animateCardSelection(View card, boolean selected, int radiusDp) {
        animateCardSelection(card, selected, radiusDp, INSET, BORDER_SUBTLE);
    }

    static void animateCardSelection(View card, boolean selected, int radiusDp, int fill, int stroke) {
        animateSelection(card, selected ? SELECTED_CARD_BG : fill,
                selected ? SELECTED_CARD_BORDER : stroke, radiusDp);
    }

    static void animateThreadChip(View chip, boolean expanded) {
        animateSelection(chip, expanded ? ACCENT_SOFT : SURFACE_2, expanded ? ACCENT_BORDER : BORDER, 999);
    }

    static void animateSelection(View card, int toFill, int toStroke, int radiusDp) {
        cancelSelectionAnimation(card);
        Context ctx = card.getContext();

        Drawable bg = card.getBackground();
        if (!(bg instanceof SelectionCardDrawable) || !card.isAttachedToWindow() || !animatorsEnabled(ctx)) {
            card.setBackground(new SelectionCardDrawable(ctx, toFill, toStroke, radiusDp));
            return;
        }
        SelectionCardDrawable scd = (SelectionCardDrawable) bg;
        int fromFill = scd.currentFill;
        int fromStroke = scd.currentStroke;
        if (fromFill == toFill && fromStroke == toStroke) return;

        ArgbEvaluator eval = new ArgbEvaluator();
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(200L);
        anim.setInterpolator(new DecelerateInterpolator(1.8f));
        anim.addUpdateListener(a -> {
            float t = (Float) a.getAnimatedValue();
            int f = (Integer) eval.evaluate(t, fromFill, toFill);
            int s = (Integer) eval.evaluate(t, fromStroke, toStroke);
            scd.setColors(f, s);
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                untrack(SELECTION_ANIMATORS, card);
            }
        });
        startTracked(SELECTION_ANIMATORS, card, anim);
    }

    private static final class SelectionCardDrawable extends GradientDrawable {
        private final int strokePx;
        int currentFill;
        int currentStroke;

        SelectionCardDrawable(Context ctx, int fill, int stroke, int radiusDp) {
            this.strokePx = Math.max(1, Math.round(dpf(ctx, 1f)));
            setCornerRadius(dpf(ctx, radiusDp));
            setColors(fill, stroke);
        }

        void setColors(int fill, int stroke) {
            this.currentFill = fill;
            this.currentStroke = stroke;
            setColor(fill);
            setStroke(strokePx, stroke);
        }
    }

    // Lucian UX/UI Prompt #464 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#464
    // Lucian UX/UI Prompt #017 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#017
    // Lucian UX/UI Prompt #044 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#044
    // The needle stays centered while the ruler follows the finger in thread units.
    static final class ThreadRulerSliderView extends View {
        private static final String[] LABELS = {null, "1", null, null, "4", null, "6", null, "8", null, null, null, "12"};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private final int slop;
        private final IntConsumer onChange;
        private int value;
        private float position, downX, downY, downPosition;
        private boolean dragging;
        private VelocityTracker tracker;
        private ValueAnimator motion;

        ThreadRulerSliderView(Context context, int initial, IntConsumer onChange) {
            super(context);
            this.onChange = onChange;
            position = value = initial;
            unit = dpf(context, 1f);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(12 * unit);
            paint.setTypeface(Typeface.MONOSPACE);
            setFocusable(true);
            setContentDescription("并发下载线程，" + value + " 线程");
        }

        private float spacing() {
            return Math.max(30 * unit, getWidth() / 8.5f);
        }

        @Override protected void onDraw(Canvas canvas) {
            float gap = spacing(), center = getWidth() * .5f, y = 22 * unit;
            paint.setStrokeWidth(unit);
            paint.setColor(BORDER_HIGHLIGHT);
            canvas.drawLine(0, y, getWidth(), y, paint);
            for (int i = 1; i <= 12; i++) {
                float tick = center + (i - position) * gap;
                if (tick <= 0 || tick >= getWidth()) continue;
                float fade = Math.min(1f, Math.min(tick, getWidth() - tick) / (gap * .65f));
                boolean major = LABELS[i] != null;
                float half = (major ? 10 : 6) * unit;
                paint.setStrokeWidth((major ? 2 : 1.5f) * unit);
                paint.setColor(i >= 4 && i <= 6 ? ACCENT_LABEL : major ? TEXT_SECONDARY : TEXT_MUTED);
                paint.setAlpha(Math.round(255 * fade));
                canvas.drawLine(tick, y - half, tick, y + half, paint);
                if (major) {
                    paint.setColor(i == value ? ACCENT_END : TEXT_SECONDARY);
                    paint.setAlpha(Math.round(255 * fade));
                    canvas.drawText(LABELS[i], tick, 53 * unit, paint);
                }
            }
            paint.setColor(ACCENT_GLOW);
            float radius = (dragging || isFocused() ? 8 : 6) * unit;
            canvas.drawRoundRect(center - radius, y - 19 * unit, center + radius, y + 19 * unit,
                    radius, radius, paint);
            paint.setColor(ACCENT);
            paint.setStrokeWidth(3 * unit);
            canvas.drawLine(center, y - 15 * unit, center, y + 15 * unit, paint);
            canvas.drawCircle(center, y - 15 * unit, 3 * unit, paint);
        }

        private float clamp(float v) {
            return Math.max(1f, Math.min(12f, v));
        }

        private void select(int next) {
            if (next == value) return;
            value = next;
            setContentDescription("并发下载线程，" + value + " 线程");
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            onChange.accept(value);
        }

        private void moveTo(float next) {
            position = clamp(next);
            select(Math.round(position));
            invalidate();
        }

        private void cancelMotion() {
            if (motion == null) return;
            motion.removeAllListeners();
            motion.cancel();
            motion = null;
        }

        // Decelerate for at most 180 ms. Cap the travel so a flick can still pick a nearby value.
        private void release(float speed) {
            if (Math.abs(speed) < 5f || !animatorsEnabled(getContext())) {
                snap(value);
                return;
            }
            float end = clamp(position + Math.max(-2.5f, Math.min(2.5f, speed * .09f)));
            motion = ValueAnimator.ofFloat(position, end);
            motion.setDuration(180L);
            motion.setInterpolator(new DecelerateInterpolator());
            motion.addUpdateListener(a -> moveTo((float) a.getAnimatedValue()));
            motion.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    motion = null;
                    snap(Math.round(end));
                }
            });
            motion.start();
        }

        private void snap(int target) {
            cancelMotion();
            select(target);
            if (!animatorsEnabled(getContext()) || Math.abs(position - target) < .001f) {
                moveTo(target);
                return;
            }
            // Commit once. The spring crossing other ticks must not change the selected value.
            motion = ValueAnimator.ofFloat(position, target);
            motion.setDuration(290L);
            motion.setInterpolator(new OvershootInterpolator(1.35f));
            motion.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) { motion = null; }
            });
            motion.addUpdateListener(a -> {
                position = clamp((float) a.getAnimatedValue());
                invalidate();
            });
            motion.start();
        }

        private void endTouch() {
            if (tracker == null) return;
            tracker.recycle();
            tracker = null;
            dragging = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
        }

        void stop() {
            endTouch();
            cancelMotion();
            position = value;
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!isEnabled()) return false;
            int action = event.getActionMasked();
            float x = event.getX();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelMotion();
                endTouch();
                downPosition = position;
                downX = x;
                downY = event.getY();
                tracker = VelocityTracker.obtain();
                tracker.addMovement(event);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if (tracker == null) return false;
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                stop();
                return true;
            }
            tracker.addMovement(event);
            float dx = Math.abs(x - downX), dy = Math.abs(event.getY() - downY);
            if (!dragging && dy > slop && dy > dx) {
                stop(); // Give vertical gestures back to the enclosing ScrollView.
                return true;
            }
            if (dx > slop) dragging = true;
            if (dragging) moveTo(downPosition + (downX - x) / spacing());
            if (action == MotionEvent.ACTION_UP) {
                if (dragging) {
                    tracker.computeCurrentVelocity(1000);
                    float speed = -tracker.getXVelocity() / spacing();
                    endTouch();
                    release(speed);
                } else {
                    endTouch();
                    snap(Math.round(clamp(downPosition + (x - getWidth() * .5f) / spacing())));
                    performClick();
                }
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }

        @Override public boolean onKeyDown(int code, KeyEvent event) {
            if (isEnabled() && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                snap((int) clamp(value + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)));
                return true;
            }
            return super.onKeyDown(code, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.SeekBar");
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                    AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 1, 12, value));
            if (!isEnabled()) return;
            if (value < 12) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            if (value > 1) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
            if (isEnabled()) {
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && value < 12) {
                    snap(value + 1);
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && value > 1) {
                    snap(value - 1);
                    return true;
                }
                if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                        && args != null && args.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) {
                    float requested = args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE);
                    if (!Float.isFinite(requested)) return false;
                    snap(Math.round(clamp(requested)));
                    return true;
                }
            }
            return super.performAccessibilityAction(action, args);
        }
    }

    /** Rows share the same wrapping algorithm during measurement and layout. */
    static final class FlowLayout extends ViewGroup {
        private final int horizontal, vertical;

        FlowLayout(Context context, int horizontalDp, int verticalDp) {
            super(context);
            horizontal = dp(context, horizontalDp);
            vertical = dp(context, verticalDp);
            setClipChildren(false);
        }

        @Override protected LayoutParams generateDefaultLayoutParams() {
            return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() != GONE) measureChild(child, widthSpec, heightSpec);
            }
            int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec);
            arrange(width, false, widthSpec, heightSpec);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            arrange(r - l, true, 0, 0);
        }

        private void arrange(int width, boolean layout, int widthSpec, int heightSpec) {
            int padding = getPaddingLeft() + getPaddingRight();
            int available = Math.max(0, width - padding);
            int x = 0, y = getPaddingTop(), rowHeight = 0, longest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
                if (x > 0 && x + horizontal + w > available) {
                    x = 0;
                    y += rowHeight + vertical;
                    rowHeight = 0;
                }
                if (x > 0) x += horizontal;
                if (layout) {
                    int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                            ? width - getPaddingRight() - x - w : getPaddingLeft() + x;
                    child.layout(left, y, left + w, y + h);
                }
                x += w;
                longest = Math.max(longest, x);
                rowHeight = Math.max(rowHeight, h);
            }
            if (!layout) {
                setMeasuredDimension(resolveSize(Math.max(getSuggestedMinimumWidth(), longest + padding), widthSpec),
                        resolveSize(Math.max(getSuggestedMinimumHeight(), y + rowHeight + getPaddingBottom()), heightSpec));
            }
        }
    }

    // #039. The indicator follows the actual laid-out tab, including after a resize.
    static final class SlidingPillGroup extends FrameLayout {
        private final View indicator;
        private final LinearLayout tabs;
        private int selected;
        private ValueAnimator slide;

        SlidingPillGroup(Context ctx, String[] labels, IntConsumer onChange) {
            super(ctx);
            int pad = dp(ctx, 3);
            setPadding(pad, pad, pad, pad);
            setBackground(insetBg(ctx, 15));
            indicator = new View(ctx);
            indicator.setBackground(shape(ctx, ACCENT_SOFT, ACCENT_BORDER, 1, 12));
            addView(indicator, new LayoutParams(0, -1, Gravity.LEFT));
            tabs = new LinearLayout(ctx);
            addView(tabs, new LayoutParams(-1, -1));
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView tab = new TextView(ctx) {
                    @Override protected void onMeasure(int w, int h) {
                        // Keep counts legible on small screens, including API 24/25.
                        float width = getPaint().measureText(getText().toString()) / getTextScaleX();
                        float available = Math.max(1, MeasureSpec.getSize(w) - dp(ctx, 4));
                        float scale = width > available ? available / width : 1f;
                        if (Math.abs(getTextScaleX() - scale) > .001f) setTextScaleX(scale);
                        super.onMeasure(w, h);
                    }
                };
                tab.setText(labels[i]);
                tab.setTextSize(labels.length == 5 ? 12.5f : 12f);
                tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                tab.setGravity(Gravity.CENTER);
                tab.setSingleLine();
                tab.setBackground(iconRipple(ctx, 12));
                tab.setFocusable(true);
                tab.setOnClickListener(v -> {
                    if (index == selected) return;
                    select(index);
                    onChange.accept(index);
                });
                tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
            }
            settle();
        }

        void setLabel(int index, String label) {
            TextView tab = (TextView) tabs.getChildAt(index);
            if (!label.contentEquals(tab.getText())) tab.setText(label);
        }

        void select(int index) {
            if (index == selected) return;
            if (slide != null) slide.cancel();
            selected = index;
            View target = tabs.getChildAt(index);
            if (!isShown() || target.getWidth() == 0 || !animatorsEnabled(getContext())) {
                settle();
                return;
            }
            float fromX = indicator.getTranslationX();
            int fromW = indicator.getLayoutParams().width;
            int[] fromColors = new int[tabs.getChildCount()];
            for (int i = 0; i < fromColors.length; i++) {
                TextView tab = (TextView) tabs.getChildAt(i);
                tab.setSelected(i == selected);
                fromColors[i] = tab.getCurrentTextColor();
            }
            ArgbEvaluator colors = new ArgbEvaluator();
            slide = ValueAnimator.ofFloat(0f, 1f);
            slide.setDuration(280L);
            slide.setInterpolator(new DecelerateInterpolator(2.2f));
            slide.addUpdateListener(a -> {
                float f = a.getAnimatedFraction();
                position(fromX + (target.getLeft() - fromX) * f,
                        Math.round(fromW + (target.getWidth() - fromW) * f));
                for (int i = 0; i < fromColors.length; i++) {
                    ((TextView) tabs.getChildAt(i)).setTextColor((int) colors.evaluate(
                            f, fromColors[i], i == selected ? ACCENT_END : TEXT_SECONDARY));
                }
            });
            slide.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) { slide = null; }
            });
            slide.start();
        }

        private void position(float x, int width) {
            indicator.setTranslationX(x);
            ViewGroup.LayoutParams lp = indicator.getLayoutParams();
            if (lp.width != width) {
                lp.width = width;
                indicator.setLayoutParams(lp);
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (slide == null) {
                View tab = tabs.getChildAt(selected);
                indicator.getLayoutParams().width = tab.getWidth();
                indicator.layout(getPaddingLeft(), getPaddingTop(), getPaddingLeft() + tab.getWidth(),
                        b - t - getPaddingBottom());
                indicator.setTranslationX(tab.getLeft());
            }
        }

        void settle() {
            if (slide != null) slide.cancel();
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView tab = (TextView) tabs.getChildAt(i);
                tab.setSelected(i == selected);
                tab.setTextColor(i == selected ? ACCENT_END : TEXT_SECONDARY);
            }
            View target = tabs.getChildAt(selected);
            position(target.getLeft(), target.getWidth());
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

    abstract static class LoopView extends View {
        private final long duration;
        private ValueAnimator animator;
        float phase;

        LoopView(Context ctx, long duration) {
            super(ctx);
            this.duration = duration;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if (!visible || !animatorsEnabled(getContext())) {
                stop();
            } else if (animator == null && isAttachedToWindow()) {
                animator = ValueAnimator.ofFloat(0, 1);
                animator.setDuration(duration);
                animator.setRepeatCount(ValueAnimator.INFINITE);
                animator.setInterpolator(new AccelerateDecelerateInterpolator());
                animator.addUpdateListener(a -> {
                    phase = a.getAnimatedFraction();
                    invalidate();
                });
                animator.start();
            }
        }

        void stop() {
            if (animator != null) animator.cancel();
            animator = null;
            phase = 0;
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }
    }

    static final class SkeletonShimmerView extends LoopView {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final float density;
        private final LinearGradient light;

        SkeletonShimmerView(Context ctx) {
            super(ctx, 1250L);
            density = dpf(ctx, 1);
            setBackground(shape(ctx, SURFACE_1, BORDER, 1, 16));
            light = new LinearGradient(0, 0, 152, 28,
                    new int[]{SKELETON_BASE, SKELETON_HIGHLIGHT, SKELETON_BASE}, null, Shader.TileMode.CLAMP);
            paint.setShader(light);
            setMinimumHeight(dp(ctx, 112));
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth() / density;
            matrix.setTranslate(-180 + phase * (width + 200), 0);
            light.setLocalMatrix(matrix);
            canvas.save();
            canvas.scale(density, density);
            canvas.drawRoundRect(10, 10, 78, 102, 12, 12, paint);
            float span = Math.max(0, width - 88 - 64);
            canvas.drawRoundRect(88, 16, 88 + span, 29, 5, 5, paint);
            canvas.drawRoundRect(88, 36, 88 + span * .74f, 49, 5, 5, paint);
            canvas.drawRoundRect(88, 57, 88 + span * .36f, 74, 7, 7, paint);
            canvas.drawRoundRect(94 + span * .36f, 57, 94 + span * .62f, 74, 7, 7, paint);
            canvas.drawRoundRect(88, 84, 88 + span * .82f, 95, 5, 5, paint);
            canvas.restore();
        }
    }

    static final class EmptyScanView extends LoopView {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final DashPathEffect dashes = new DashPathEffect(new float[]{4, 4}, 0);
        private final RadialGradient glow = new RadialGradient(0, 0, 22, ACCENT_BORDER, 0x00F29B63, Shader.TileMode.CLAMP);

        EmptyScanView(Context ctx) {
            super(ctx, 3400L);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.scale(getWidth() / 112f, getHeight() / 64f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setColor(BORDER_HIGHLIGHT);
            paint.setPathEffect(dashes);
            for (int y = 12; y <= 52; y += 20) canvas.drawLine(5, y, 107, y, paint);
            paint.setPathEffect(null);
            float angle = phase * (float) Math.PI * 2;
            canvas.translate(52 - 27 * (float) Math.cos(angle), 27 + 7 * (float) Math.sin(angle));
            canvas.rotate(9 * (float) Math.sin(angle));
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(glow);
            canvas.drawCircle(0, 0, 22, paint);
            paint.setShader(null);
            paint.setColor(ACCENT_SOFT);
            canvas.drawCircle(0, 0, 12, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(ACCENT_END);
            canvas.drawCircle(0, 0, 12, paint);
            paint.setStrokeWidth(4);
            canvas.drawLine(9, 9, 18, 18, paint);
            canvas.restore();
        }
    }

    private static final WeakHashMap<View, ObjectAnimator> SHAKES = new WeakHashMap<>();

    static void finishShake(View target) {
        ObjectAnimator active = SHAKES.get(target);
        if (active != null) active.end();
    }

    static void shakeHorizontal(View target) {
        finishShake(target);
        Context ctx = target.getContext();
        if (!animatorsEnabled(ctx) || !target.isShown()) return;
        ObjectAnimator shake = ObjectAnimator.ofFloat(target, View.TRANSLATION_X,
                0, -dp(ctx, 6), dp(ctx, 5), -dp(ctx, 3), 0);
        shake.setDuration(320L);
        shake.addUpdateListener(a -> {
            if (!target.isShown() || target.getWindowVisibility() != View.VISIBLE) a.cancel();
        });
        View.OnAttachStateChangeListener detach = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { finishShake(v); }
        };
        target.addOnAttachStateChangeListener(detach);
        shake.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                SHAKES.remove(target);
                target.removeOnAttachStateChangeListener(detach);
                target.setTranslationX(0);
            }
        });
        SHAKES.put(target, shake);
        shake.start();
    }

    // ── Pulsing Status Dot View ──

    static final class PulsingDotView extends View {
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int dotColor = TEXT_MUTED;
        private boolean pulsing;
        private boolean paused;
        private float phase;
        private ValueAnimator animator;

        PulsingDotView(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            corePaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.FILL);
        }

        void setState(int color, boolean shouldPulse) {
            this.dotColor = color;
            this.pulsing = shouldPulse;
            if (shouldPulse && !paused && isAttachedToWindow()) {
                startPulse();
            } else {
                stopPulseAnimator();
                invalidate();
            }
        }

        void pausePulse() {
            paused = true;
            stopPulseAnimator();
            invalidate();
        }

        void resumePulse() {
            paused = false;
            if (pulsing && isAttachedToWindow()) startPulse();
        }

        void stopPulse() {
            pulsing = false;
            stopPulseAnimator();
            invalidate();
        }

        private void startPulse() {
            if (!isShown() || getWindowVisibility() != VISIBLE || !animatorsEnabled(getContext())) {
                stopPulseAnimator();
                invalidate();
                return;
            }
            if (animator != null && animator.isRunning()) return;
            stopPulseAnimator();
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(1400L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setRepeatMode(ValueAnimator.RESTART);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        private void stopPulseAnimator() {
            if (animator != null) {
                animator.removeAllUpdateListeners();
                animator.cancel();
                animator = null;
            }
            phase = 0f;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (pulsing && !paused) startPulse();
        }

        @Override public void onVisibilityAggregated(boolean isVisible) {
            super.onVisibilityAggregated(isVisible);
            if (isVisible && pulsing && !paused && isAttachedToWindow()) startPulse();
            else stopPulseAnimator();
        }

        @Override protected void onDetachedFromWindow() {
            stopPulseAnimator();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float coreR = Math.min(cx, cy) * 0.44f;
            if (pulsing && animator != null && animator.isRunning()) {
                float ringR = coreR * (1.0f + phase * 1.25f);
                int alpha = Math.max(0, Math.round(255f * 0.58f * (1f - phase)));
                ringPaint.setColor((dotColor & 0x00FFFFFF) | (alpha << 24));
                canvas.drawCircle(cx, cy, ringR, ringPaint);
            } else {
                ringPaint.setColor((dotColor & 0x00FFFFFF) | (0x2E << 24));
                canvas.drawCircle(cx, cy, coreR * 1.55f, ringPaint);
            }
            corePaint.setColor(dotColor);
            canvas.drawCircle(cx, cy, coreR, corePaint);
        }
    }

    // ── Bidirectional Animated Dark Bottom Sheet ──

    static class AnimatedBottomSheet extends Dialog {
        protected final Activity hostActivity;
        private final Handler main = new Handler(Looper.getMainLooper());
        private FrameLayout overlayRoot;
        private View scrimView;
        private LinearLayout sheetCard;
        private float maxHeightRatio = 0.88f;
        private float fixedHeightRatio = 0f;
        private boolean dismissing;
        private boolean entered;
        private boolean dismissPosted;
        private ViewTreeObserver.OnPreDrawListener pendingEnterListener;

        AnimatedBottomSheet(Activity activity) {
            super(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
            this.hostActivity = activity;
            requestWindowFeature(Window.FEATURE_NO_TITLE);
        }

        void setMaxHeightRatio(float ratio) {
            this.maxHeightRatio = ratio;
        }

        void setFixedHeightRatio(float ratio) {
            this.fixedHeightRatio = ratio;
        }

        boolean isDismissing() {
            return dismissing;
        }

        protected void setSheetContent(View content) {
            setSheetContent(content, true);
        }

        void setScrollableContent(View content) {
            ScrollView scroll = new ScrollView(hostActivity);
            scroll.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setSheetContent(scroll);
        }

        protected void setSheetContent(View content, boolean showGrabHandle) {
            overlayRoot = new FrameLayout(hostActivity);
            overlayRoot.setBackgroundColor(0x00000000);

            scrimView = new View(hostActivity);
            scrimView.setBackgroundColor(SCRIM);
            scrimView.setAlpha(0f);
            scrimView.setOnClickListener(v -> dismiss());
            overlayRoot.addView(scrimView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            sheetCard = new LinearLayout(hostActivity) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    DisplayMetrics dm = getResources().getDisplayMetrics();
                    int maxW = Math.min(MeasureSpec.getSize(widthSpec), dp(hostActivity, 560));
                    int wSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY);
                    int availH = MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED
                            ? MeasureSpec.getSize(heightSpec) : dm.heightPixels;
                    int capH = Math.min(availH, Math.round(dm.heightPixels * maxHeightRatio));
                    int hSpec;
                    if (fixedHeightRatio > 0f) {
                        int targetH = Math.min(availH, Math.round(dm.heightPixels * fixedHeightRatio));
                        hSpec = MeasureSpec.makeMeasureSpec(targetH, MeasureSpec.EXACTLY);
                    } else {
                        hSpec = MeasureSpec.makeMeasureSpec(capH, MeasureSpec.AT_MOST);
                    }
                    super.onMeasure(wSpec, hSpec);
                }
            };
            sheetCard.setOrientation(LinearLayout.VERTICAL);
            sheetCard.setBackground(topRoundedShape(hostActivity, SURFACE_SHEET, BORDER_HIGHLIGHT, 1f, 26));
            sheetCard.setClickable(true); // Prevent taps inside the sheet from hitting scrim.
            sheetCard.setElevation(dpf(hostActivity, 16f));

            if (showGrabHandle) {
                View handle = new View(hostActivity);
                handle.setBackground(pillBg(hostActivity, HANDLE_COLOR, 0));
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(hostActivity, 38), dp(hostActivity, 4));
                hlp.gravity = Gravity.CENTER_HORIZONTAL;
                hlp.topMargin = dp(hostActivity, 10);
                hlp.bottomMargin = dp(hostActivity, 6);
                sheetCard.addView(handle, hlp);
            }

            if (content.getParent() instanceof ViewGroup) {
                ((ViewGroup) content.getParent()).removeView(content);
            }
            LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    fixedHeightRatio > 0f ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT,
                    fixedHeightRatio > 0f ? 1f : 0f
            );
            sheetCard.addView(content, contentLp);

            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            overlayRoot.addView(sheetCard, cardLp);

            super.setContentView(overlayRoot);
            configureWindow();
        }

        protected void configureWindow() {
            Window window = getWindow();
            if (window == null) return;
            window.setBackgroundDrawable(new ColorDrawable(0x00000000));
            window.setWindowAnimations(0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            View decor = window.getDecorView();
            if (decor != null) decor.setPadding(0, 0, 0, 0);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setGravity(Gravity.BOTTOM);
            window.setStatusBarColor(0x00000000);
            window.setNavigationBarColor(SURFACE_SHEET);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
        }

        boolean safeShow() {
            if (hostActivity.isFinishing() || hostActivity.isDestroyed()) return false;
            try {
                show();
                return isShowing();
            } catch (WindowManager.BadTokenException expired) {
                return false;
            }
        }

        @Override
        public void show() {
            if (isShowing() || dismissing || hostActivity.isFinishing() || hostActivity.isDestroyed()) return;
            super.show();
            configureWindow();
            if (sheetCard != null && !entered) {
                entered = true;
                playEnterAnimation();
            }
        }

        private void playEnterAnimation() {
            if (sheetCard == null || scrimView == null) return;
            if (!animatorsEnabled(hostActivity)) {
                scrimView.setAlpha(1f);
                sheetCard.setTranslationY(0f);
                return;
            }
            sheetCard.setAlpha(0f);
            pendingEnterListener = new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (sheetCard == null) return true;
                    sheetCard.getViewTreeObserver().removeOnPreDrawListener(this);
                    pendingEnterListener = null;
                    if (dismissing) return true;
                    int h = sheetCard.getHeight();
                    if (h <= 0) h = dp(hostActivity, 320);
                    sheetCard.setTranslationY(h);
                    sheetCard.setAlpha(1f);
                    scrimView.animate().cancel();
                    scrimView.animate()
                            .alpha(1f)
                            .setDuration(260L)
                            .setInterpolator(new DecelerateInterpolator(1.8f))
                            .start();
                    sheetCard.animate().cancel();
                    sheetCard.animate()
                            .translationY(0f)
                            .setDuration(340L)
                            .setInterpolator(new DecelerateInterpolator(2.4f))
                            .start();
                    return true;
                }
            };
            sheetCard.getViewTreeObserver().addOnPreDrawListener(pendingEnterListener);
        }

        @Override
        public void cancel() {
            dismiss();
        }

        @Override
        public void onBackPressed() {
            dismiss();
        }

        @Override
        public void dismiss() {
            if (Looper.myLooper() != main.getLooper()) {
                main.post(this::dismiss);
                return;
            }
            if (dismissing) return;
            if (!isShowing() || sheetCard == null || scrimView == null || pendingEnterListener != null
                    || !animatorsEnabled(hostActivity)
                    || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                dismissImmediately();
                return;
            }
            dismissing = true;
            onDismissStarted();
            if (dismissPosted) return;
            removePendingPreDraw();
            int h = sheetCard.getHeight();
            if (h <= 0) h = dp(hostActivity, 320);
            scrimView.animate().cancel();
            scrimView.animate()
                    .alpha(0f)
                    .setDuration(200L)
                    .setInterpolator(new AccelerateInterpolator(1.2f))
                    .start();
            sheetCard.animate().cancel();
            sheetCard.animate()
                    .translationY(h)
                    .alpha(0.72f)
                    .setDuration(220L)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(this::finishDismiss)
                    .start();
        }

        protected void onDismissStarted() {}

        void dismissImmediately() {
            if (Looper.myLooper() != main.getLooper()) {
                main.post(this::dismissImmediately);
                return;
            }
            if (dismissPosted) return;
            boolean firstDismiss = !dismissing;
            dismissing = true;
            if (firstDismiss) onDismissStarted();
            removePendingPreDraw();
            if (scrimView != null) scrimView.animate().cancel();
            if (sheetCard != null) sheetCard.animate().cancel();
            finishDismiss();
        }

        private void removePendingPreDraw() {
            if (pendingEnterListener != null && sheetCard != null) {
                sheetCard.getViewTreeObserver().removeOnPreDrawListener(pendingEnterListener);
                pendingEnterListener = null;
            }
        }

        private void finishDismiss() {
            if (dismissPosted) return;
            dismissPosted = true;
            // A hidden Dialog can still own an attached window.
            try {
                super.dismiss();
            } catch (IllegalArgumentException ignored) {
            }
        }

        @Override
        protected void onStop() {
            removePendingPreDraw();
            if (scrimView != null) scrimView.animate().cancel();
            if (sheetCard != null) sheetCard.animate().cancel();
            super.onStop();
        }
    }

    // ── Dark Bottom-Sheet Message & List Builders ──

    static AnimatedBottomSheet createDarkSheet(Activity activity, String title, String subtitle,
                                               View body, String positiveText, Runnable onPositive,
                                               String negativeText, Runnable onNegative) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        AnimatedBottomSheet sheet = new AnimatedBottomSheet(activity);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), dp(activity, 20));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextSize(17.5f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(TEXT_PRIMARY);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(titleView);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subView = new TextView(activity);
            subView.setText(subtitle);
            subView.setTextSize(12f);
            subView.setTextColor(TEXT_MUTED);
            subView.setPadding(0, dp(activity, 3), 0, 0);
            titleCol.addView(subView);
        }
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button closeBtn = dialogCloseButton(activity, v -> sheet.dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44));
        closeLp.setMarginStart(dp(activity, 8));
        header.addView(closeBtn, closeLp);
        container.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(activity);
        divider.setBackgroundColor(BORDER_SUBTLE);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 1));
        divLp.topMargin = dp(activity, 12);
        divLp.bottomMargin = dp(activity, 14);
        container.addView(divider, divLp);

        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        container.addView(body, bodyLp);

        if (positiveText != null || negativeText != null) {
            LinearLayout footer = new LinearLayout(activity);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            footerLp.topMargin = dp(activity, 16);
            if (negativeText != null) {
                Button neg = styledButton(activity, negativeText, SURFACE_2, BORDER, TEXT_PRIMARY, 14, false, v -> {
                    if (sheet.isDismissing()) return;
                    sheet.dismiss();
                    if (onNegative != null && !activity.isFinishing() && !activity.isDestroyed()) onNegative.run();
                });
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, dp(activity, 48), 1f);
                if (positiveText != null) nlp.setMarginEnd(dp(activity, 10));
                footer.addView(neg, nlp);
            }
            if (positiveText != null) {
                Button pos = styledButton(activity, positiveText, ACCENT, 0, ON_ACCENT, 14, true, v -> {
                    if (sheet.isDismissing()) return;
                    sheet.dismiss();
                    if (onPositive != null && !activity.isFinishing() && !activity.isDestroyed()) onPositive.run();
                });
                footer.addView(pos, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
            }
            container.addView(footer, footerLp);
        }

        sheet.setSheetContent(container);
        return sheet.safeShow() ? sheet : null;
    }

    static AnimatedBottomSheet showDarkMessageDialog(Activity activity, String title, String message,
                                                     String positiveText, Runnable onPositive,
                                                     String negativeText) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        ScrollView scroll = new ScrollView(activity);
        TextView tv = new TextView(activity);
        tv.setText(message);
        tv.setTextSize(13.5f);
        tv.setTextColor(TEXT_SECONDARY);
        tv.setLineSpacing(dp(activity, 4), 1f);
        tv.setTextIsSelectable(true);
        boolean looksLikeLog = message != null && (message.contains("\n") && message.length() > 140);
        if (looksLikeLog) {
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(11.5f);
            tv.setBackground(shape(activity, CONSOLE, BORDER_SUBTLE, 1f, 14));
            tv.setPadding(dp(activity, 13), dp(activity, 11), dp(activity, 13), dp(activity, 11));
        } else {
            tv.setPadding(dp(activity, 2), dp(activity, 2), dp(activity, 2), dp(activity, 4));
        }
        scroll.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return createDarkSheet(activity, title, null, scroll, positiveText, onPositive, negativeText, null);
    }

    static AnimatedBottomSheet showDarkListDialog(Activity activity, String title, String[] items, IntConsumer onPick) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        ScrollView scroll = new ScrollView(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AnimatedBottomSheet[] ref = new AnimatedBottomSheet[1];
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            String raw = items[i] == null ? "" : items[i];
            int nl = raw.indexOf('\n');
            String line1 = nl >= 0 ? raw.substring(0, nl) : raw;
            String line2 = nl >= 0 ? raw.substring(nl + 1) : "";

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(activity, 54));
            row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 12), dp(activity, 10));
            row.setBackground(cardRipple(activity, INSET, BORDER_SUBTLE, 14));
            row.setClickable(true);
            row.setFocusable(true);
            attachSpringPress(row);

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView t1 = new TextView(activity);
            t1.setText(line1);
            t1.setTextSize(13.5f);
            t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t1.setTextColor(TEXT_PRIMARY);
            t1.setMaxLines(1);
            t1.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            texts.addView(t1);

            if (!line2.isEmpty()) {
                TextView t2 = new TextView(activity);
                t2.setText(line2);
                t2.setTextSize(11.5f);
                t2.setTextColor(TEXT_MUTED);
                t2.setPadding(0, dp(activity, 3), 0, 0);
                texts.addView(t2);
            }
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            View arrow = new View(activity);
            arrow.setBackground(vectorIcon(activity, IC_CHEVRON_RIGHT, 16, TEXT_MUTED));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(activity, 16), dp(activity, 16));
            alp.setMarginStart(dp(activity, 8));
            row.addView(arrow, alp);

            row.setOnClickListener(v -> {
                if (ref[0] == null || ref[0].isDismissing()) return;
                ref[0].dismiss();
                if (onPick != null && !activity.isFinishing() && !activity.isDestroyed()) onPick.accept(index);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(activity, 8);
            list.addView(row, rlp);
        }
        ref[0] = createDarkSheet(activity, title, "点击条目查看完整日志内容", scroll, "关闭", null, null, null);
        return ref[0];
    }

    // ── Custom Checkbox Drawable (24dp Visual Box inside 48dp Touch Area) ──

    private static final class RoundedCheckDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int hitSize;
        private final int boxSize;
        private final float corner;
        private final float strokeW;
        private final boolean checked;

        RoundedCheckDrawable(Context ctx, int hitSize, int boxSize, boolean checked) {
            this.hitSize = hitSize;
            this.boxSize = boxSize;
            this.corner = dpf(ctx, 8f);
            this.strokeW = dpf(ctx, 1.7f);
            this.checked = checked;
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float half = boxSize * 0.5f;
            float left = cx - half + strokeW * 0.5f;
            float top = cy - half + strokeW * 0.5f;
            float right = cx + half - strokeW * 0.5f;
            float bottom = cy + half - strokeW * 0.5f;
            if (checked) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(ACCENT);
                canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(ON_ACCENT);
                paint.setStrokeWidth(strokeW * 1.45f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                float w = right - left;
                float h = bottom - top;
                Path p = new Path();
                p.moveTo(left + w * 0.25f, top + h * 0.52f);
                p.lineTo(left + w * 0.44f, top + h * 0.71f);
                p.lineTo(left + w * 0.76f, top + h * 0.31f);
                canvas.drawPath(p, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF141822);
                canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xFF475267);
                paint.setStrokeWidth(strokeW);
                canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint);
            }
        }

        @Override public int getIntrinsicWidth() { return hitSize; }
        @Override public int getIntrinsicHeight() { return hitSize; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ── Pure-Code Anti-Aliased Vector Icon Drawable (24x24 Virtual Viewport) ──

    private static final class VectorIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind;
        private final int sizePx;

        VectorIconDrawable(Context ctx, int kind, int sizePx, int color) {
            this.kind = kind;
            this.sizePx = sizePx;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.9f);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            if (s <= 0f) return;
            canvas.save();
            canvas.translate(b.left + (b.width() - 24f * s) * 0.5f,
                    b.top + (b.height() - 24f * s) * 0.5f);
            canvas.scale(s, s);

            Path p = new Path();
            switch (kind) {
                case IC_PASTE:
                    canvas.drawRoundRect(new RectF(5f, 5.5f, 19f, 20.5f), 2.5f, 2.5f, paint);
                    canvas.drawRoundRect(new RectF(8.5f, 3f, 15.5f, 7f), 1.5f, 1.5f, paint);
                    canvas.drawLine(8.5f, 12f, 15.5f, 12f, paint);
                    canvas.drawLine(8.5f, 15.8f, 13.5f, 15.8f, paint);
                    break;
                case IC_CLEAR:
                    canvas.drawLine(7f, 7f, 17f, 17f, paint);
                    canvas.drawLine(17f, 7f, 7f, 17f, paint);
                    break;
                case IC_BOLT:
                    p.moveTo(13.5f, 2.8f);
                    p.lineTo(5.8f, 13.2f);
                    p.lineTo(11.6f, 13.2f);
                    p.lineTo(10.5f, 21.2f);
                    p.lineTo(18.2f, 10.8f);
                    p.lineTo(12.4f, 10.8f);
                    p.close();
                    canvas.drawPath(p, paint);
                    break;
                case IC_IMAGE:
                    canvas.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 19.5f), 2.8f, 2.8f, paint);
                    canvas.drawCircle(8.8f, 9.5f, 1.5f, paint);
                    p.moveTo(5.5f, 18.2f);
                    p.lineTo(10.5f, 13.2f);
                    p.lineTo(13.6f, 16.0f);
                    p.lineTo(16.6f, 12.6f);
                    p.lineTo(19.5f, 16.2f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_PDF:
                    p.moveTo(6.5f, 3.5f);
                    p.lineTo(14f, 3.5f);
                    p.lineTo(18.5f, 8f);
                    p.lineTo(18.5f, 20.5f);
                    p.lineTo(6.5f, 20.5f);
                    p.close();
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(14f, 3.5f);
                    p.lineTo(14f, 8f);
                    p.lineTo(18.5f, 8f);
                    canvas.drawPath(p, paint);
                    canvas.drawLine(9.5f, 12.5f, 15.5f, 12.5f, paint);
                    canvas.drawLine(9.5f, 16f, 14f, 16f, paint);
                    break;
                case IC_ZIP:
                    canvas.drawRoundRect(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 2.8f, 2.8f, paint);
                    canvas.drawLine(12f, 4.8f, 12f, 19.2f, paint);
                    canvas.drawLine(10f, 8.2f, 14f, 8.2f, paint);
                    canvas.drawLine(10f, 11.8f, 14f, 11.8f, paint);
                    canvas.drawLine(10f, 15.4f, 14f, 15.4f, paint);
                    break;
                case IC_SHIELD:
                    p.moveTo(12f, 3.2f);
                    p.lineTo(19f, 6.2f);
                    p.lineTo(19f, 12f);
                    p.quadTo(19f, 17.6f, 12f, 20.8f);
                    p.quadTo(5f, 17.6f, 5f, 12f);
                    p.lineTo(5f, 6.2f);
                    p.close();
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(8.8f, 12.2f);
                    p.lineTo(11.1f, 14.5f);
                    p.lineTo(15.6f, 9.8f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_SYNC:
                    canvas.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), -35f, 145f, false, paint);
                    canvas.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 145f, 145f, false, paint);
                    p.moveTo(17.5f, 4.2f);
                    p.lineTo(19.2f, 8.0f);
                    p.lineTo(15.2f, 7.6f);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(6.5f, 19.8f);
                    p.lineTo(4.8f, 16.0f);
                    p.lineTo(8.8f, 16.4f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_LAUNCH:
                    p.moveTo(14f, 4.5f);
                    p.lineTo(19.5f, 4.5f);
                    p.lineTo(19.5f, 10f);
                    canvas.drawPath(p, paint);
                    canvas.drawLine(10.5f, 13.5f, 19.2f, 4.8f, paint);
                    p.reset();
                    p.moveTo(18.5f, 14f);
                    p.lineTo(18.5f, 18.5f);
                    p.quadTo(18.5f, 19.8f, 17.2f, 19.8f);
                    p.lineTo(6.0f, 19.8f);
                    p.quadTo(4.7f, 19.8f, 4.7f, 18.5f);
                    p.lineTo(4.7f, 7.3f);
                    p.quadTo(4.7f, 6.0f, 6.0f, 6.0f);
                    p.lineTo(10.5f, 6.0f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_LOG:
                    canvas.drawRoundRect(new RectF(3.8f, 4.8f, 20.2f, 19.2f), 2.8f, 2.8f, paint);
                    p.moveTo(7.4f, 9.6f);
                    p.lineTo(10.6f, 12.2f);
                    p.lineTo(7.4f, 14.8f);
                    canvas.drawPath(p, paint);
                    canvas.drawLine(12.2f, 14.8f, 16.6f, 14.8f, paint);
                    break;
                case IC_CHEVRON:
                    p.moveTo(6.5f, 9.2f);
                    p.lineTo(12f, 14.8f);
                    p.lineTo(17.5f, 9.2f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_CHEVRON_RIGHT:
                    p.moveTo(9.4f, 6.5f);
                    p.lineTo(15f, 12f);
                    p.lineTo(9.4f, 17.5f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_PLAY:
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    p.moveTo(8.2f, 6.2f);
                    p.lineTo(17.8f, 12f);
                    p.lineTo(8.2f, 17.8f);
                    p.close();
                    canvas.drawPath(p, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case IC_COPY:
                    canvas.drawRoundRect(new RectF(8.5f, 8.5f, 19.2f, 19.2f), 2.2f, 2.2f, paint);
                    p.moveTo(15.5f, 8.5f);
                    p.lineTo(15.5f, 6.2f);
                    p.quadTo(15.5f, 4.8f, 14.1f, 4.8f);
                    p.lineTo(6.2f, 4.8f);
                    p.quadTo(4.8f, 4.8f, 4.8f, 6.2f);
                    p.lineTo(4.8f, 14.1f);
                    p.quadTo(4.8f, 15.5f, 6.2f, 15.5f);
                    p.lineTo(8.5f, 15.5f);
                    canvas.drawPath(p, paint);
                    break;
                case IC_SEARCH:
                    canvas.drawCircle(10.5f, 10.5f, 6.2f, paint);
                    canvas.drawLine(15.2f, 15.2f, 20f, 20f, paint);
                    break;
                case IC_FILTER:
                    for (int i = 0; i < 3; i++) {
                        int x = i == 1 ? 15 : 8, y = 5 + i * 7;
                        canvas.drawLine(3, y, x - 2, y, paint);
                        canvas.drawCircle(x, y, 2, paint);
                        canvas.drawLine(x + 2, y, 21, y, paint);
                    }
                    break;
                case IC_DOWNLOAD:
                    canvas.drawLine(12, 3, 12, 15, paint);
                    p.moveTo(7, 10); p.lineTo(12, 15); p.lineTo(17, 10);
                    p.moveTo(4, 15); p.lineTo(4, 18); p.quadTo(4, 20, 6, 20);
                    p.lineTo(18, 20); p.quadTo(20, 20, 20, 18); p.lineTo(20, 15);
                    canvas.drawPath(p, paint);
                    break;
                case IC_PLUS:
                case IC_BAN:
                    canvas.drawLine(4, 12, 20, 12, paint);
                    if (kind == IC_PLUS) canvas.drawLine(12, 4, 12, 20, paint);
                    break;
                case IC_HISTORY:
                    canvas.drawArc(3, 3, 21, 21, 205, 310, false, paint);
                    p.moveTo(3, 3); p.lineTo(3, 9); p.lineTo(9, 9);
                    p.moveTo(12, 7); p.lineTo(12, 12); p.lineTo(15.5f, 14);
                    canvas.drawPath(p, paint);
                    break;
                case IC_TRASH:
                    canvas.drawLine(4, 6, 20, 6, paint);
                    canvas.drawLine(9, 3, 15, 3, paint);
                    p.moveTo(6, 6); p.lineTo(7, 20); p.lineTo(17, 20); p.lineTo(18, 6);
                    canvas.drawPath(p, paint);
                    canvas.drawLine(10, 10, 10, 16, paint);
                    canvas.drawLine(14, 10, 14, 16, paint);
                    break;
                case IC_CHECK:
                    p.moveTo(4, 12); p.lineTo(10, 18); p.lineTo(20, 6);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_FOLDER:
                    p.moveTo(3.5f, 7.2f);
                    p.quadTo(3.5f, 5.2f, 5.5f, 5.2f);
                    p.lineTo(9.4f, 5.2f);
                    p.lineTo(11.4f, 7.6f);
                    p.lineTo(18.5f, 7.6f);
                    p.quadTo(20.5f, 7.6f, 20.5f, 9.6f);
                    p.lineTo(20.5f, 17.0f);
                    p.quadTo(20.5f, 19.0f, 18.5f, 19.0f);
                    p.lineTo(5.5f, 19.0f);
                    p.quadTo(3.5f, 19.0f, 3.5f, 17.0f);
                    p.close();
                    canvas.drawPath(p, paint);
                    break;
            }
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
