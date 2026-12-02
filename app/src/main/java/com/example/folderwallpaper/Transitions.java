package com.example.folderwallpaper;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * 420 transitions = 15 reveal shapes x 7 motions x 4 easing curves.
 * Id = shape * 28 + motion * 4 + ease.
 * Do not reorder these tables: the saved on/off list uses these ids.
 */
public final class Transitions {

    static final String[] SHAPE_NAMES = {
            "Wipe right", "Wipe left", "Wipe down", "Wipe up",
            "Circle in", "Circle out", "Diamond", "Square",
            "Vertical blinds", "Horizontal blinds", "Checker", "Random cells",
            "Clock sweep", "Cross", "Diagonal"
    };
    /** Reversed shapes shrink: the new photo is the background and the old photo is revealed. */
    static final boolean[] SHAPE_REVERSE = {
            false, false, false, false, false, true, false, false,
            false, false, false, false, false, false, false
    };
    static final String[] MOTION_NAMES = {"Plain", "Fade", "Slide", "Zoom", "Twist", "Drift", "Pop"};
    static final String[] EASE_NAMES = {"Linear", "Ease in", "Ease out", "Ease in-out"};

    /** Direction the incoming photo slides from, for shapes 0-3. Other shapes slide from the bottom. */
    private static final float[][] SLIDE_DIRS = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
    private static final Path.Direction CW = Path.Direction.CW;

    public static final class Spec {
        final int id, shape, motion, ease;

        Spec(int id, int shape, int motion, int ease) {
            this.id = id;
            this.shape = shape;
            this.motion = motion;
            this.ease = ease;
        }

        public String name() {
            return SHAPE_NAMES[shape] + " - " + MOTION_NAMES[motion] + " - " + EASE_NAMES[ease];
        }
    }

    public static final List<Spec> ALL = new ArrayList<>();

    static {
        // 15 shapes x 7 motions x 4 easing curves = 420 transitions.
        for (int shape = 0; shape < 15; shape++)
            for (int motion = 0; motion < 7; motion++)
                for (int ease = 0; ease < 4; ease++)
                    ALL.add(new Spec(ALL.size(), shape, motion, ease));
    }

    private Transitions() {}

    /** Draws one frame. t runs 0..1 over the transition's length. */
    public static void draw(Canvas c, Bitmap from, Bitmap to, float t, Spec s, int w, int h, Paint p) {
        float x = ease(t, s.ease);
        boolean rev = SHAPE_REVERSE[s.shape];
        if (rev) x = 1 - x;

        Bitmap base = rev ? to : from;     // drawn across the whole screen
        Bitmap inner = rev ? from : to;    // drawn only inside the reveal shape

        p.setAlpha(255);
        c.drawBitmap(base, 0, 0, p);
        c.save();
        c.clipPath(shapePath(s.shape, x, w, h));
        drawMotion(c, inner, s.motion, x, s.shape, w, h, p);
        c.restore();
        p.setAlpha(255);
    }

    private static void drawMotion(Canvas c, Bitmap bmp, int motion, float x, int shape, int w, int h, Paint p) {
        float cx = w / 2f, cy = h / 2f;
        switch (motion) {
            case 1: // fade in
                p.setAlpha(Math.round(255 * x));
                c.drawBitmap(bmp, 0, 0, p);
                p.setAlpha(255);
                break;
            case 2: { // slide in
                float[] d = SLIDE_DIRS[shape < 4 ? shape : 3];
                c.drawBitmap(bmp, d[0] * w * (1 - x), d[1] * h * (1 - x), p);
                break;
            }
            case 3: { // zoom settle
                float k = 1 + 0.3f * (1 - x);
                c.save();
                c.scale(k, k, cx, cy);
                c.drawBitmap(bmp, 0, 0, p);
                c.restore();
                break;
            }
            case 4: { // twist settle
                c.save();
                c.rotate(25f * (1 - x), cx, cy);
                c.drawBitmap(bmp, 0, 0, p);
                c.restore();
                break;
            }
            case 5: { // drift in diagonally
                c.drawBitmap(bmp, -w * 0.3f * (1 - x), -h * 0.3f * (1 - x), p);
                break;
            }
            case 6: { // pop: grow with a small overshoot
                float u = x - 1;
                float back = 1 + 2.70158f * u * u * u + 1.70158f * u * u; // easeOutBack
                float k = 0.6f + 0.4f * back;
                c.save();
                c.scale(k, k, cx, cy);
                c.drawBitmap(bmp, 0, 0, p);
                c.restore();
                break;
            }
            default: // plain
                c.drawBitmap(bmp, 0, 0, p);
        }
    }

    /** The reveal area for progress k (0 = nothing shown, 1 = whole screen). */
    private static Path shapePath(int shape, float k, int w, int h) {
        float cx = w / 2f, cy = h / 2f;
        Path p = new Path();
        switch (shape) {
            case 0: p.addRect(0, 0, w * k, h, CW); break;
            case 1: p.addRect(w * (1 - k), 0, w, h, CW); break;
            case 2: p.addRect(0, 0, w, h * k, CW); break;
            case 3: p.addRect(0, h * (1 - k), w, h, CW); break;
            case 4:
            case 5:
                p.addCircle(cx, cy, (float) Math.hypot(cx, cy) * k, CW);
                break;
            case 6: {
                float r = (cx + cy) * k;
                p.moveTo(cx, cy - r);
                p.lineTo(cx + r, cy);
                p.lineTo(cx, cy + r);
                p.lineTo(cx - r, cy);
                p.close();
                break;
            }
            case 7: {
                float s = Math.max(cx, cy) * k;
                p.addRect(cx - s, cy - s, cx + s, cy + s, CW);
                break;
            }
            case 8: stripes(p, w, h, 8, true, k); break;
            case 9: stripes(p, w, h, 8, false, k); break;
            case 10:
                return cells(w, h, 6, 6, k, (r, c, cols, rows) -> 0.8f * (r + c) / (float) (cols + rows - 2));
            case 11:
                return cells(w, h, 10, 10, k, (r, c, cols, rows) -> hash(r * cols + c, 7));
            case 12: {
                if (k <= 0) break;
                float R = (float) Math.hypot(cx, cy) * 2;
                p.moveTo(cx, cy);
                p.arcTo(new RectF(cx - R, cy - R, cx + R, cy + R), -90, 360 * k);
                p.close();
                break;
            }
            case 13:
                p.addRect(0, cy - h * k / 2, w, cy + h * k / 2, CW);
                p.addRect(cx - w * k / 2, 0, cx + w * k / 2, h, CW);
                break;
            case 14: {
                float a = (w + h) * k;
                p.moveTo(0, 0);
                p.lineTo(a, 0);
                p.lineTo(0, a);
                p.close();
                break;
            }
            default:
                p.addRect(0, 0, w, h, CW);
        }
        return p;
    }

    private static void stripes(Path p, int w, int h, int n, boolean vertical, float k) {
        if (vertical) {
            float sw = w / (float) n;
            for (int i = 0; i < n; i++) p.addRect(i * sw, 0, i * sw + sw * k, h, CW);
        } else {
            float sh = h / (float) n;
            for (int i = 0; i < n; i++) p.addRect(0, i * sh, w, i * sh + sh * k, CW);
        }
    }

    private interface CellValue {
        /** Cells with value <= k are revealed. Values are 0..1, so k = 1 reveals every cell. */
        float at(int row, int col, int cols, int rows);
    }

    private static Path cells(int w, int h, int cols, int rows, float k, CellValue v) {
        Path p = new Path();
        float cw = w / (float) cols, ch = h / (float) rows;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (v.at(r, c, cols, rows) <= k) {
                    p.addRect(c * cw, r * ch, (c + 1) * cw, (r + 1) * ch, CW);
                }
            }
        }
        return p;
    }

    /** Stateless pseudo-random value in [0,1) for a cell index. */
    private static float hash(int i, int seed) {
        int x = i * 0x9E3779B1 + seed * 0x85EBCA6B;
        x ^= x >>> 15;
        x *= 0x2C1B3C6D;
        x ^= x >>> 12;
        return (x >>> 8) / (float) (1 << 24);
    }

    static float ease(float t, int kind) {
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        switch (kind) {
            case 1: return t * t;                       // ease in
            case 2: return 1 - (1 - t) * (1 - t);       // ease out
            case 3: return t * t * (3 - 2 * t);         // ease in-out
            default: return t;                          // linear
        }
    }
}
