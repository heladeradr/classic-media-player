package com.heladeradragon.hdsclassicmediaplayer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import android.graphics.Matrix;
import android.graphics.Paint;

import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.Arrays;
import java.util.WeakHashMap;

/** Sample the displayed crop once, then paint a uniform adaptive album-hued film. */
final class ColorFilm {
    private static final int W = 160, H = 96;

    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final Paint FILM = new Paint();
    private static final WeakHashMap<Bitmap, Profile> CACHE = new WeakHashMap<>();
    private static Profile unknown;

    private ColorFilm() {}

    static void draw(Canvas canvas, Drawable drawable, float w, float h, float density,
                     int accent, int title, int tint, float amount) {
        draw(canvas, drawable instanceof BitmapDrawable ? ((BitmapDrawable) drawable).getBitmap() : null,
                w, h, density, accent, title, tint, amount);
    }

    static void draw(Canvas canvas, Bitmap art, float w, float h, float density,
                     int accent, int title, int tint, float amount) {
        if (amount <= 0f || w <= 0f || h <= 0f) return;
        // Bucket viewport sizes to avoid scanning every changing frame during carousel motion.
        int dpW = Math.max(1, Math.round(w / density / 4f) * 4);
        int dpH = Math.max(1, Math.round(h / density / 4f) * 4);
        int generation = art == null ? 0 : art.getGenerationId();
        Profile p = art == null ? unknown : CACHE.get(art);
        if (p == null) {
            p = new Profile();
            if (art == null) unknown = p;
            else CACHE.put(art, p);
        }
        int type = h / density > 180f ? 1 : 0;
        if (p.dpW != dpW || p.dpH != dpH || p.generation != generation || p.type != type) {
            p.scan(art, dpW, dpH, type, generation);
        }
        // Foreground palette may crossfade each frame. Decode/scan only for the actual
        // artwork/crop. Coarse palette buckets reuse the previous tint and solve.
        int keyTint = tint | 0xff000000;

        if (!p.solved || p.keyTint != keyTint)
            p.solve(keyTint);
        if (p.opacity <= 0) return;
        canvas.save();
        canvas.scale(w, h);

        FILM.setColor(p.film);
        FILM.setAlpha(Math.round(255f * amount * p.opacity));
        canvas.drawRect(0f, 0f, 1f, 1f, FILM);

        canvas.restore();
    }

    private static final class Profile {
        int dpW, dpH, type, generation, keyTint;
        float edge, opacity;
        int[] left;
        int leftW, leftH, startX, startY;
        int film;
        boolean solved;

        void scan(Bitmap art, int w, int h, int tall, int version) {
            dpW = w;
            dpH = h;
            generation = version;
            type = tall;
            solved = false;
            // The real foreground has 16dp start/end padding, a play button at
            // the end and an 8/16dp gap. Leave a few dp for crop/layout rounding.
            edge = FilmMath.clamp(1f - (tall != 0 ? 104f : 92f) / w, .44f, .88f);
            startX = Math.max(0, Math.round(16f * W / w));
            leftW = Math.max(1, Math.min(W - startX, (int)Math.ceil(W * edge) - startX));
            float row = tall != 0 ? 72f : 64f;
            if(h < 176) row = Math.max(0, h - 112f);
            startY = Math.max(0, Math.min(H - 1, (int)Math.floor(row * H / h)));
            leftH = Math.max(1, Math.min(H-startY, (int)Math.ceil(48f * H / h)));
            left = new int[leftW * leftH];
            if (art == null) {
                Arrays.fill(left, Color.WHITE);

                return;
            }

            Bitmap copy = null;
            Bitmap sample = null;
            try {
                Bitmap pixels = art;
                if (art.getConfig() == Bitmap.Config.HARDWARE) {
                    copy = art.copy(Bitmap.Config.ARGB_8888, false);
                    if (copy == null) throw new IllegalArgumentException("unreadable artwork");
                    pixels = copy;
                }
                sample = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas scratch = new Canvas(sample);
                scratch.drawColor(0xFF202124); // treat alpha as composited, not invisible white
                float scale = Math.max((float) w / art.getWidth(), (float) h / art.getHeight());
                Matrix crop = new Matrix();
                crop.setScale(scale * W / w, scale * H / h);
                crop.postTranslate((w - scale * art.getWidth()) * W / (2f * w),
                        (h - scale * art.getHeight()) * H / (2f * h));
                scratch.drawBitmap(pixels, crop, FILTER);
                sample.getPixels(left, 0, leftW, startX, startY, leftW, leftH);
            } catch (RuntimeException ex) {
                Arrays.fill(left, Color.WHITE);

            } finally {
                if (copy != null) copy.recycle();
                if (sample != null) sample.recycle();
            }
        }

        void solve(int tint) {
            keyTint = tint;


            // Colour is strictly the A13 tint with its OKLab lightness capped.

            film = FilmMath.filmColor(tint);
            opacity = FilmMath.opacity(left, leftW, leftH);
            solved = true;
        }
    }
}
