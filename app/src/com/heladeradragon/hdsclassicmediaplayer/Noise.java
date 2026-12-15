package com.heladeradragon.hdsclassicmediaplayer;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Random;

import de.robv.android.xposed.XposedHelpers;

/**
 * A13 turbulence noise (separate PLUS layer over the artwork and scrim) of ONE card: either for a
 * while after one of its buttons is pressed (as A13), or all the time its session plays.
 * Everything happens on the main thread: draw() is called from Compose's draw phase, run() from a
 * Handler. Each card has its own instance (own clock, own redraw state, own shader).
 */
final class Noise implements Runnable {
    private static final long FRAME_MS = 16;
    private static final long HIDDEN_MS = 500;
    private static final long IDLE_MS = 1000;
    private static final long PRESS_MS = 100;   // waiting for a press's ripple to end

    private final MainHook.Feature feature;
    private final CardRegistry.Entry card;
    /** Compose MutableState: read while drawing, so that writing it redraws this card. */
    private final Object redraw;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final NoiseClock clock = new NoiseClock();
    private final Random random = new Random();
    private final RuntimeShader[] shaders = new RuntimeShader[2];
    private final Paint paint = new Paint();
    private int current;
    private PowerManager power;
    private boolean ticking;
    private boolean showing;
    private boolean sessionPlaying;
    private boolean awake;
    private int frame;
    private long lastTick;
    private long lastDraw;
    private long lastPoll;
    private long bumpedSinceDraw;
    private float offsetX;
    private float offsetY;

    Noise(MainHook.Feature feature, Object redraw, CardRegistry.Entry card) {
        this.feature = feature;
        this.redraw = redraw;
        this.card = card;
    }

    /**
     * Draws the noise as its own layer, BlendMode.PLUS over what is already on the canvas (the art
     * and its scrim), exactly like A13's TurbulenceNoiseView did. Nothing is drawn while faded out.
     */
    void draw(Canvas canvas, float width, float height, int colour) {
        if (Looper.myLooper() != Looper.getMainLooper()) return;
        XposedHelpers.callMethod(redraw, "getValue");
        lastDraw = SystemClock.uptimeMillis();
        bumpedSinceDraw = 0;
        if (!ticking) {
            ticking = true;
            lastTick = lastDraw;
            handler.post(this);
        }
        if (clock.level <= 0f || width <= 0f || height <= 0f) return;
        // Alternate two shaders: a display list from the previous frame may still reference one.
        current ^= 1;
        if (shaders[current] == null) shaders[current] = new RuntimeShader(NoiseShader.AGSL);
        RuntimeShader shader = shaders[current];
        paint(canvas, shader, paint, width, height, colour, offsetX, offsetY, clock,
                AndroidAppHelper.currentApplication().getResources().getDisplayMetrics().density);
    }
    static void paint(Canvas canvas, RuntimeShader shader, Paint paint, float width, float height,
                      int colour, float offsetX, float offsetY, NoiseClock clock, float density) {
        shader.setFloatUniform("in_gridNum", 1.2f);
        shader.setFloatUniform("in_noiseMove", offsetX, offsetY, clock.z);
        shader.setFloatUniform("in_size", width, height);
        shader.setFloatUniform("in_aspectRatio", width / Math.max(height, 0.001f));
        shader.setFloatUniform("in_opacity", clock.level);
        shader.setFloatUniform("in_pixelDensity",
                density);
        shader.setColorUniform("in_color", (colour & 0xFFFFFF) | (150 << 24));
        paint.setShader(shader);
        paint.setBlendMode(BlendMode.PLUS);
        canvas.drawRect(0f, 0f, width, height, paint);
        paint.setShader(null);
    }

    @Override
    public void run() {
        try {
            if (!feature.on || !card.alive()) {
                ticking = false;   // card gone: stop for good (a new draw would start it again)
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (power == null) {
                Context context = AndroidAppHelper.currentApplication();
                power = context.getSystemService(PowerManager.class);
            }
            if (now - lastPoll >= HIDDEN_MS) {
                lastPoll = now;
                awake = power.isInteractive();
                // this card's own session, not "some audio is playing somewhere"
                sessionPlaying = card.playing();
            }
            boolean was = showing;
            showing = feature.enabled() && awake
                    && (ConfigWatcher.current.noiseAlways ? sessionPlaying : card.presses.showing(now));
            if (showing && !was && clock.level <= 0f) {
                offsetX = random.nextFloat();   // avoid repeating the same noise
                offsetY = random.nextFloat();
            }
            boolean changed = clock.advance(showing, (now - lastTick) / 1000f);
            lastTick = now;
            // Bumps that no draw answers mean the card is off screen: slow right down.
            boolean hidden = bumpedSinceDraw != 0 && now - bumpedSinceDraw > 200;
            if (changed) {
                XposedHelpers.callMethod(redraw, "setValue", ++frame);
                if (bumpedSinceDraw == 0) bumpedSinceDraw = now;
            }
            long delay = hidden ? HIDDEN_MS : (showing || clock.level > 0f) ? FRAME_MS
                    : card.presses.pending(now) ? PRESS_MS : IDLE_MS;
            handler.postDelayed(this, delay);
        } catch (Throwable t) {
            ticking = false;
            feature.fail(t);
        }
    }
}