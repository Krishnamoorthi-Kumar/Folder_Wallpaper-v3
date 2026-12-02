package com.example.folderwallpaper;

import android.app.WallpaperManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import androidx.documentfile.provider.DocumentFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Rules that keep transitions stable:
 * 1. Only one photo is decoded at a time (the "loading" flag).
 * 2. A decoded photo waits in "next" until a transition takes it. Nothing replaces it mid-animation.
 * 3. When a transition starts, its photos and effect are fixed for its whole length.
 * 4. All state changes happen on the UI thread. The loader thread only decodes.
 */
public class SlideshowWallpaperService extends WallpaperService {

    private static final int FRAME_MS = 16;
    private static final int RETRY_MS = 500;
    private static final int MAX_FAILS_BEFORE_PAUSE = 2000;

    @Override
    public Engine onCreateEngine() {
        return new SlideshowEngine();
    }

    /** One decoded, screen-sized photo and the transition chosen for it. */
    private static final class Slot {
        final Bitmap bmp;
        final Uri uri;
        final int specId;

        Slot(Bitmap bmp, Uri uri, int specId) {
            this.bmp = bmp;
            this.uri = uri;
            this.specId = specId;
        }
    }

    private class SlideshowEngine extends Engine {

        private final Handler ui = new Handler(Looper.getMainLooper());
        private final Random random = new Random();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Prefs prefs = new Prefs(SlideshowWallpaperService.this);

        private HandlerThread loader;
        private Handler loadHandler;

        private final List<Uri> queue = new ArrayList<>();
        private int queueIndex = 0;
        private int failures = 0;
        private int lastSpecId = -1;
        private int lockIndex = 0;

        private Slot current;   // photo on screen
        private Slot next;      // decoded and waiting for its turn
        private boolean loading; // true while one decode is in flight
        private int generation;  // bumped on size change; older decodes are dropped

        private Slot toSlot;                   // incoming photo, only during a transition
        private Transitions.Spec activeSpec;   // effect, only during a transition
        private boolean transitioning;
        private long transitionStart;

        private boolean visible;
        private int screenW, screenH;

        private final Runnable frameTick = this::onFrame;
        private final Runnable advanceTick = this::startTransition;

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            loader = new HandlerThread("wallpaper-loader");
            loader.start();
            loadHandler = new Handler(loader.getLooper());
            rebuildQueue();
        }

        @Override
        public void onDestroy() {
            super.onDestroy();
            ui.removeCallbacksAndMessages(null);
            loader.quitSafely();
            recycle(current);
            recycle(next);
            recycle(toSlot);
            current = next = toSlot = null;
        }

        @Override
        public void onVisibilityChanged(boolean isVisible) {
            visible = isVisible;
            if (visible) {
                rebuildQueue();
                ensurePreloaded();
                if (current != null) {
                    render();
                    scheduleAdvance(prefs.intervalMs());
                }
            } else {
                ui.removeCallbacks(advanceTick);
                if (transitioning) finishTransition(); // hidden: jump to the new photo, no animation
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            boolean sizeChanged = width != screenW || height != screenH;
            screenW = width;
            screenH = height;
            if (!sizeChanged) return;

            if (transitioning) finishTransition();
            generation++;       // drop any decode that was started for the old size
            loading = false;
            recycle(next);
            next = null;

            if (current != null) {
                reloadCurrent(current.uri, generation);
            } else {
                ensurePreloaded();
            }
        }

        // ---- Queue ---------------------------------------------------------

        private void rebuildQueue() {
            loadHandler.post(() -> {
                List<Uri> found = collectImages();
                if (prefs.shuffle()) Collections.shuffle(found, random);
                ui.post(() -> {
                    queue.clear();
                    queue.addAll(found);
                    queueIndex = 0;
                    failures = 0;
                    if (visible) {
                        ensurePreloaded();
                        updateLockPhoto();
                    }
                });
            });
        }

        private List<Uri> collectImages() {
            List<Uri> out = new ArrayList<>();
            for (String s : prefs.folders()) {
                DocumentFile dir = DocumentFile.fromTreeUri(SlideshowWallpaperService.this, Uri.parse(s));
                if (dir != null) walk(dir, out, prefs.subfolders());
            }
            return out;
        }

        private void walk(DocumentFile dir, List<Uri> out, boolean recurse) {
            if (dir == null || !dir.isDirectory()) return;
            for (DocumentFile f : dir.listFiles()) {
                if (f.isDirectory() && recurse) walk(f, out, true);
                else if (f.isFile() && isImage(f)) out.add(f.getUri());
            }
        }

        private boolean isImage(DocumentFile f) {
            String type = f.getType();
            if (type != null && type.startsWith("image/")) return true;
            String name = f.getName();
            if (name == null) return false;
            name = name.toLowerCase();
            return name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png")
                    || name.endsWith(".webp") || name.endsWith(".bmp");
        }

        // ---- Preloading ----------------------------------------------------

        /** The only place a photo is decoded for "next". Safe to call often: it does nothing if busy. */
        private void ensurePreloaded() {
            if (!visible || loading || next != null || queue.isEmpty() || screenW <= 0) return;

            final Uri uri = queue.get(queueIndex % queue.size());
            queueIndex++;
            loading = true;

            final int gen = generation;
            final int w = screenW, h = screenH;
            final boolean crop = prefs.crop();
            final int bg = prefs.background();
            final int specId = pickTransitionId();

            loadHandler.post(() -> {
                Bitmap b = decode(uri, w, h, crop, bg);
                ui.post(() -> onDecoded(gen, uri, b, specId));
            });
        }

        private void onDecoded(int gen, Uri uri, Bitmap b, int specId) {
            if (gen != generation) { // screen size changed while decoding: discard
                recycleBitmap(b);
                return;
            }
            loading = false;

            if (b == null) { // unreadable file: skip it
                failures++;
                if (failures < Math.max(1, queue.size())) {
                    ensurePreloaded();
                } else { // every file failed: pause before trying again
                    failures = 0;
                    ui.postDelayed(this::ensurePreloaded, 2000);
                }
                return;
            }
            failures = 0;

            if (current == null) { // very first photo: show it without a transition
                current = new Slot(b, uri, specId);
                render();
                if (visible) scheduleAdvance(prefs.intervalMs());
                ensurePreloaded();
                return;
            }
            next = new Slot(b, uri, specId);
        }

        private void reloadCurrent(Uri uri, int gen) {
            final int w = screenW, h = screenH;
            final boolean crop = prefs.crop();
            final int bg = prefs.background();
            loadHandler.post(() -> {
                Bitmap b = decode(uri, w, h, crop, bg);
                ui.post(() -> {
                    if (gen != generation) { recycleBitmap(b); return; }
                    if (b == null) { ensurePreloaded(); return; }
                    recycle(current);
                    current = new Slot(b, uri, current != null ? current.specId : 0);
                    render();
                    ensurePreloaded();
                });
            });
        }

        /** Random pick that never repeats the previous effect back to back. */
        private int pickTransitionId() {
            int[] ids = prefs.enabledTransitionIds();
            if (!prefs.randomTransition()) return ids[0];
            int pick = ids[random.nextInt(ids.length)];
            for (int i = 0; i < 5 && ids.length > 1 && pick == lastSpecId; i++) {
                pick = ids[random.nextInt(ids.length)];
            }
            lastSpecId = pick;
            return pick;
        }

        // ---- Decoding (loader thread only) ---------------------------------

        private Bitmap decode(Uri uri, int w, int h, boolean crop, int bg) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) return null;
                    BitmapFactory.decodeStream(in, null, bounds);
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, w, h);
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap raw;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) return null;
                    raw = BitmapFactory.decodeStream(in, null, opts);
                }
                if (raw == null) return null;
                return fitToScreen(raw, w, h, crop, bg);
            } catch (Exception e) {
                return null;
            }
        }

        private static int sampleSize(int imgW, int imgH, int w, int h) {
            int s = 1;
            while (imgW / (s * 2) >= w && imgH / (s * 2) >= h) s *= 2;
            return s;
        }

        /** Produces one screen-sized bitmap with the background colour behind the photo. */
        private static Bitmap fitToScreen(Bitmap raw, int w, int h, boolean crop, int bg) {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(out);
            c.drawColor(bg);
            float sx = w / (float) raw.getWidth();
            float sy = h / (float) raw.getHeight();
            float scale = crop ? Math.max(sx, sy) : Math.min(sx, sy);
            float dw = raw.getWidth() * scale, dh = raw.getHeight() * scale;
            float left = (w - dw) / 2f, top = (h - dh) / 2f;
            c.drawBitmap(raw, null, new RectF(left, top, left + dw, top + dh), new Paint(Paint.FILTER_BITMAP_FLAG));
            raw.recycle();
            return out;
        }

        // ---- Lock screen photo (loader thread decodes, WallpaperManager sets) ----

        /** Sets the lock screen wallpaper to the next folder photo. The home screen keeps the live wallpaper. */
        private void updateLockPhoto() {
            if (!prefs.lockPhoto() || queue.isEmpty() || screenW <= 0) return;
            final Uri uri = queue.get(lockIndex % queue.size());
            lockIndex++;
            final int w = screenW, h = screenH;
            final boolean crop = prefs.crop();
            final int bg = prefs.background();
            loadHandler.post(() -> {
                Bitmap b = decode(uri, w, h, crop, bg);
                if (b == null) return;
                try {
                    WallpaperManager.getInstance(SlideshowWallpaperService.this)
                            .setBitmap(b, null, true, WallpaperManager.FLAG_LOCK);
                } catch (Exception ignored) {
                    // the system or the phone refused; the home screen is unaffected
                } finally {
                    b.recycle();
                }
            });
        }

        // ---- Transitions (UI thread only) ----------------------------------

        private void scheduleAdvance(long delayMs) {
            ui.removeCallbacks(advanceTick);
            if (visible && !transitioning) ui.postDelayed(advanceTick, delayMs);
        }

        private void startTransition() {
            if (!visible || transitioning) return;
            if (current == null || next == null) {
                ensurePreloaded();
                scheduleAdvance(RETRY_MS);
                return;
            }

            // Lock in the photos and effect for this transition.
            toSlot = next;
            next = null;
            activeSpec = Transitions.ALL.get(toSlot.specId);
            transitioning = true;
            transitionStart = SystemClock.uptimeMillis();

            ensurePreloaded(); // fetch the photo after this one while the animation runs
            onFrame();
        }

        private void onFrame() {
            ui.removeCallbacks(frameTick);
            if (!transitioning) {
                render();
                return;
            }
            if (progress() >= 1f) {
                finishTransition();
                return;
            }
            render();
            ui.postDelayed(frameTick, FRAME_MS);
        }

        private float progress() {
            return Math.min(1f, (SystemClock.uptimeMillis() - transitionStart) / (float) prefs.speedMs());
        }

        private void finishTransition() {
            ui.removeCallbacks(frameTick);
            if (transitioning && toSlot != null) {
                recycle(current);
                current = toSlot;
            } else {
                recycle(toSlot);
            }
            toSlot = null;
            activeSpec = null;
            transitioning = false;

            render();
            if (visible) scheduleAdvance(prefs.intervalMs());
            ensurePreloaded();
        }

        /** Draws the current frame: the static photo, or the transition at its current progress. */
        private void render() {
            if (!visible || screenW <= 0) return;
            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas == null) return;
                if (transitioning && current != null && toSlot != null && activeSpec != null) {
                    Transitions.draw(canvas, current.bmp, toSlot.bmp, progress(), activeSpec,
                            screenW, screenH, paint);
                } else {
                    canvas.drawColor(prefs.background());
                    if (current != null) canvas.drawBitmap(current.bmp, 0, 0, paint);
                }
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas);
            }
        }

        // ---- Memory --------------------------------------------------------

        private void recycle(Slot s) {
            if (s != null) recycleBitmap(s.bmp);
        }

        private void recycleBitmap(Bitmap b) {
            if (b != null && !b.isRecycled()) b.recycle();
        }
    }
}
