package com.dsh.jmdown.standalone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Minimalist geometric open-book + warm amber download emblem (Obsidian Studio V2). */
public final class MascotView extends View {
    private final Paint baseFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint baseStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bookPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leftWing = new Path();
    private final Path rightWing = new Path();
    private final Path arrowStem = new Path();
    private final Path arrowHead = new Path();

    public MascotView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        baseFill.setStyle(Paint.Style.FILL);
        baseFill.setShader(new LinearGradient(
                0f, 0f, 100f, 100f,
                0xFF202636, 0xFF141823,
                Shader.TileMode.CLAMP
        ));

        baseStroke.setStyle(Paint.Style.STROKE);
        baseStroke.setColor(UiKit.BORDER_HIGHLIGHT);
        baseStroke.setStrokeWidth(2.4f);

        glowPaint.setStyle(Paint.Style.FILL);
        glowPaint.setColor(0x1FF29B63);

        bookPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        bookPaint.setColor(UiKit.TEXT_PRIMARY);
        bookPaint.setStrokeWidth(3.2f);
        bookPaint.setStrokeCap(Paint.Cap.ROUND);
        bookPaint.setStrokeJoin(Paint.Join.ROUND);

        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setColor(UiKit.ACCENT);
        arrowPaint.setStrokeWidth(6.6f);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);
        arrowPaint.setShader(new LinearGradient(
                50f, 18f, 50f, 58f,
                UiKit.ACCENT_END, UiKit.ACCENT,
                Shader.TileMode.CLAMP
        ));

        // Symmetrical open-book V-wing planes in 100x100 virtual coordinates
        leftWing.moveTo(21f, 51f);
        leftWing.lineTo(44f, 63f);
        leftWing.lineTo(44f, 77f);
        leftWing.lineTo(21f, 65f);
        leftWing.close();

        rightWing.moveTo(79f, 51f);
        rightWing.lineTo(56f, 63f);
        rightWing.lineTo(56f, 77f);
        rightWing.lineTo(79f, 65f);
        rightWing.close();

        // Precision downward download chevron arrow above center crease
        arrowStem.moveTo(50f, 21f);
        arrowStem.lineTo(50f, 49f);

        arrowHead.moveTo(36.5f, 38.5f);
        arrowHead.lineTo(50f, 52f);
        arrowHead.lineTo(63.5f, 38.5f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 100f, getHeight() / 100f);
        if (scale <= 0f) return;
        canvas.save();
        float size = 100f * scale;
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(scale, scale);

        // Dark obsidian squircle badge container with warm top ambient glow
        canvas.drawRoundRect(3f, 3f, 97f, 97f, 27f, 27f, baseFill);
        canvas.drawCircle(50f, 34f, 28f, glowPaint);
        canvas.drawRoundRect(3f, 3f, 97f, 97f, 27f, 27f, baseStroke);

        // Platinum open-book V-wings
        canvas.drawPath(leftWing, bookPaint);
        canvas.drawPath(rightWing, bookPaint);

        // Warm amber download chevron arrow
        canvas.drawPath(arrowStem, arrowPaint);
        canvas.drawPath(arrowHead, arrowPaint);

        canvas.restore();
    }
}
