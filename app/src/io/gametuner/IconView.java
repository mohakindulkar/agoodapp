package io.gametuner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Crisp vector icons drawn on a 24-unit grid (Material Symbols style, rounded 2-unit strokes),
 * so every icon has the same size and weight. Color can be changed for selected states.
 */
final class IconView extends View {
    static final int PLAY = 0, TUNE = 1, CLEAN = 2, MORE = 3, GAUGE = 4, WIDE = 5, CLOSE_APPS = 6, EDGE = 7;

    private final int type;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    void setColor(int color) {
        p.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / 24f;
        c.save();
        c.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
        c.scale(s, s);
        p.setStrokeWidth(2f);
        path.reset();
        switch (type) {
            case PLAY: {           // rounded play triangle
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                path.moveTo(8, 5.5f);
                path.lineTo(18.5f, 12);
                path.lineTo(8, 18.5f);
                path.close();
                c.drawPath(path, p);
                break;
            }
            case TUNE: {           // three sliders
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(4, 7, 20, 7, p);
                c.drawLine(4, 12, 20, 12, p);
                c.drawLine(4, 17, 20, 17, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(15, 7, 2.6f, p);
                c.drawCircle(8.5f, 12, 2.6f, p);
                c.drawCircle(13, 17, 2.6f, p);
                break;
            }
            case CLEAN: {          // four-point sparkle + small one
                p.setStyle(Paint.Style.FILL);
                star(c, 10.5f, 13, 7.5f);
                star(c, 18, 6, 3.2f);
                break;
            }
            case MORE: {           // three dots
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(5.5f, 12, 2.1f, p);
                c.drawCircle(12, 12, 2.1f, p);
                c.drawCircle(18.5f, 12, 2.1f, p);
                break;
            }
            case GAUGE: {          // speedometer
                p.setStyle(Paint.Style.STROKE);
                r.set(3, 5, 21, 23);
                c.drawArc(r, 160, 220, false, p);
                c.drawLine(12, 14, 16.5f, 9, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 14, 1.8f, p);
                break;
            }
            case WIDE: {           // left-right arrows from a center bar
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(12, 6, 12, 18, p);
                c.drawLine(3, 12, 9, 12, p);
                c.drawLine(15, 12, 21, 12, p);
                path.moveTo(5.5f, 9); path.lineTo(3, 12); path.lineTo(5.5f, 15);
                path.moveTo(18.5f, 9); path.lineTo(21, 12); path.lineTo(18.5f, 15);
                c.drawPath(path, p);
                break;
            }
            case CLOSE_APPS: {     // stacked window with an x
                p.setStyle(Paint.Style.STROKE);
                r.set(4, 4, 20, 20);
                c.drawRoundRect(r, 4, 4, p);
                c.drawLine(9, 9, 15, 15, p);
                c.drawLine(15, 9, 9, 15, p);
                break;
            }
            case EDGE: {           // swipe in from the edge
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(4, 4, 4, 20, p);
                c.drawLine(8, 12, 20, 12, p);
                path.moveTo(16, 8); path.lineTo(20, 12); path.lineTo(16, 16);
                c.drawPath(path, p);
                break;
            }
        }
        c.restore();
    }

    private void star(Canvas c, float cx, float cy, float rad) {
        path.reset();
        float k = rad * 0.28f;
        path.moveTo(cx, cy - rad);
        path.quadTo(cx + k, cy - k, cx + rad, cy);
        path.quadTo(cx + k, cy + k, cx, cy + rad);
        path.quadTo(cx - k, cy + k, cx - rad, cy);
        path.quadTo(cx - k, cy - k, cx, cy - rad);
        path.close();
        c.drawPath(path, p);
    }
}
