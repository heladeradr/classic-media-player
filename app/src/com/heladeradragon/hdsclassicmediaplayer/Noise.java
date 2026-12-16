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
 * A13 turbulence noise of ONE card: either for a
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

    /** Returns false when silent so Balanced can tone the background without running the shader. */
    boolean draw(Canvas canvas, float width, float height, int colour, boolean balanced) {
        if (Looper.myLooper() != Looper.getMainLooper() || !canvas.isHardwareAccelerated()) return false;
        XposedHelpers.callMethod(redraw, "getValue");
        if (!feature.enabled()) return false;  // observe only; never paint/tick while Off
        lastDraw = SystemClock.uptimeMillis();
        bumpedSinceDraw = 0;
        if (!ticking) {
            ticking = true;
            lastTick = lastDraw;
            handler.post(this);
        }
        if (clock.level <= 0f || width <= 0f || height <= 0f) return false;
        // Alternate two shaders: a display list from the previous frame may still reference one.
        current ^= 1;
        if (shaders[current] == null) shaders[current] = new RuntimeShader(NoiseShader.AGSL);
        RuntimeShader shader = shaders[current];
        paint(canvas, shader, paint, width, height, colour, offsetX, offsetY, clock,
                AndroidAppHelper.currentApplication().getResources().getDisplayMetrics().density,
                balanced ? 1f : 0f);
        return true;
    }

    static void paint(Canvas canvas, RuntimeShader shader, Paint paint, float width, float height,
                      int colour, float offsetX, float offsetY, NoiseClock clock, float density, float balance) {
        shader.setFloatUniform("in_gridNum", 1.2f);
        shader.setFloatUniform("in_noiseMove", offsetX, offsetY, clock.z);
        shader.setFloatUniform("in_size", width, height);
        shader.setFloatUniform("in_aspectRatio", width / Math.max(height, 0.001f));
        // PLUS can fade the light itself. Overlay must fade the layer's alpha instead,
        // otherwise a zero-intensity black sample would keep darkening the artwork.
        shader.setFloatUniform("in_opacity", balance > 0 ? 1f : clock.level);
        shader.setFloatUniform("in_coverage", balance > 0 ? 1f : 0f);
        shader.setFloatUniform("in_pixelDensity", density);
        int alpha = balance > 0 ? Math.round(150 * clock.level) : 150;
        shader.setColorUniform("in_color", (colour & 0xFFFFFF) | (alpha << 24));
        if (balance > 0) {
            BalancedArt.draw(canvas, width, height, shader, balance);
            return;
        }
        paint.setShader(shader);
        paint.setBlendMode(BlendMode.PLUS);
        canvas.drawRect(0f, 0f, width, height, paint);
        paint.setShader(null);
    }

    /** A settings change can happen with a static card and no running animation. */
    void refresh() {
        if (!card.alive()) return;
        if (!feature.enabled()) {
            handler.removeCallbacks(this);
            ticking = showing = false;
            clock.level = 0f;
        }
        XposedHelpers.callMethod(redraw, "setValue", ++frame);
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
