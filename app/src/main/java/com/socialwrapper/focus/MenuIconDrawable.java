package com.socialwrapper.focus;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

final class MenuIconDrawable extends Drawable {
    static final int SETTINGS = -1;

    private final int kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    MenuIconDrawable(int kind, int color) {
        this.kind = kind;
        paint.setColor(color);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int save = canvas.save();
        float scale = Math.min(bounds.width(), bounds.height()) / 24f;
        canvas.translate(bounds.left + (bounds.width() - 24 * scale) / 2f,
                bounds.top + (bounds.height() - 24 * scale) / 2f);
        canvas.scale(scale, scale);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.1f);

        switch (kind) {
            case 0 -> {
                canvas.drawLine(4.5f, 4.5f, 19.5f, 19.5f, paint);
                canvas.drawLine(19.5f, 4.5f, 4.5f, 19.5f, paint);
            }
            case 1 -> {
                paint.setStrokeWidth(3.2f);
                canvas.drawLine(10.5f, 21, 10.5f, 8, paint);
                canvas.drawLine(8, 11, 15.5f, 11, paint);
                Path f = new Path();
                f.moveTo(10.5f, 8.5f);
                f.cubicTo(10.5f, 4.8f, 12.6f, 3.7f, 16.1f, 4.3f);
                canvas.drawPath(f, paint);
            }
            case 2 -> {
                canvas.drawRoundRect(new RectF(3.5f, 3.5f, 20.5f, 20.5f), 5, 5, paint);
                canvas.drawCircle(12, 12, 4, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(17.5f, 6.7f, 1, paint);
            }
            case 3 -> {
                canvas.drawRoundRect(new RectF(3.5f, 3.5f, 20.5f, 20.5f), 3, 3, paint);
                canvas.drawLine(8, 10.8f, 8, 16.8f, paint);
                canvas.drawLine(11.6f, 10.8f, 11.6f, 16.8f, paint);
                Path n = new Path();
                n.moveTo(11.6f, 13.2f);
                n.cubicTo(11.6f, 11.6f, 12.8f, 10.6f, 14.2f, 10.6f);
                n.cubicTo(15.6f, 10.6f, 16.6f, 11.5f, 16.6f, 13.2f);
                n.lineTo(16.6f, 16.8f);
                canvas.drawPath(n, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(8, 7.6f, 1.2f, paint);
            }
            default -> {
                canvas.drawCircle(12, 12, 6.4f, paint);
                canvas.drawCircle(12, 12, 2.8f, paint);
                for (int angle = 0; angle < 360; angle += 45) {
                    double radians = Math.toRadians(angle);
                    float x1 = 12 + (float) Math.cos(radians) * 7.6f;
                    float y1 = 12 + (float) Math.sin(radians) * 7.6f;
                    float x2 = 12 + (float) Math.cos(radians) * 10f;
                    float y2 = 12 + (float) Math.sin(radians) * 10f;
                    canvas.drawLine(x1, y1, x2, y2, paint);
                }
            }
        }
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
