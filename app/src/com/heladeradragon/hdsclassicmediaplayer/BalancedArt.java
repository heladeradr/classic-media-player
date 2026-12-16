package com.heladeradragon.hdsclassicmediaplayer;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.RuntimeXfermode;
import android.os.Build;

/** Final pass on the artwork only, after the A13 scrim and before the controls. */
final class BalancedArt {
    private BalancedArt() {}

    // The v2.6.1 signed noise composite, without either of its global tone knees.
    // ColorFilm supplies contrast before this pass, and pure artwork is unchanged with noise Off.
    static final String AGSL = ""
            + "uniform float amount;\n"
            + "uniform float hasNoise;\n"
            + "half4 main(half4 src, half4 dst) {\n"
            + "    float3 art = clamp(float3(dst.rgb), 0.0, 1.0);\n"
            + "    float3 plus = clamp(float3(src.rgb), 0.0, src.a) * hasNoise;\n"
            + "    float a = src.a * hasNoise;\n"
            + "    float peak = max(plus.r, max(plus.g, plus.b));\n"
            + "    float3 n = min(mix(plus, float3(peak), 0.50) * 1.65, 1.0);\n"
            + "    a = min(a * 1.65, 1.0);\n"
            + "    float3 b = art * (1.0 - 0.12 * a) + 0.12 * n;\n"
            + "    float3 overlay = mix(2.0*b*n, a - 2.0*(1.0-b)*(a-n), step(0.5, b));\n"
            + "    float3 rgb = clamp(b * (1.0-a) + overlay, 0.0, 1.0);\n"
            + "    return half4(mix(min(art + plus, 1.0), rgb, amount), dst.a);\n"
            + "}\n";


    private static final ThreadLocal<Paint> PAINT = ThreadLocal.withInitial(Paint::new);
    private static volatile boolean fallback = Build.VERSION.SDK_INT < 36;

    static void draw(Canvas canvas, float width, float height, RuntimeShader noise, float amount) {
        if (noise == null || amount <= 0 || width <= 0 || height <= 0) return;
        Paint paint = PAINT.get();
        try {
            paint.setShader(noise);
            if (!fallback) {
                try {
                    Api36.apply(paint, noise != null, amount);
                    canvas.drawRect(0, 0, width, height, paint);
                    return;
                } catch (RuntimeException | LinkageError e) {
                    fallback = true;
                    MainHook.log("Dynamic artwork: using standard blend modes: " + e);
                }
            }
            paint.setBlendMode(BlendMode.SRC_OVER);
            paint.setAlpha(Math.round(255 * 0.12f));
            canvas.drawRect(0, 0, width, height, paint);
            paint.setBlendMode(BlendMode.OVERLAY);
            paint.setAlpha(255);
            canvas.drawRect(0, 0, width, height, paint);
        } finally {
            paint.setShader(null);
            paint.setColor(Color.WHITE);
        }
    }

    // Isolate SDK 36 classes from the verifier on older devices. Avoid recompiling the
    // effect, or invalidating its native instance on each animation frame.
    private static final class Api36 {
        private static final ThreadLocal<Api36> LOCAL = ThreadLocal.withInitial(Api36::new);
        private final RuntimeXfermode mode = new RuntimeXfermode(AGSL);
        private float lastAmount = -1, lastNoise = -1;

        static void apply(Paint paint, boolean noisy, float amount) {
            Api36 state = LOCAL.get();
            float value = noisy ? 1 : 0;
            if (state.lastNoise != value) {
                state.mode.setFloatUniform("hasNoise", value);
                state.lastNoise = value;
            }
            if (state.lastAmount != amount) {
                state.mode.setFloatUniform("amount", amount);
                state.lastAmount = amount;
            }
            if (paint.getXfermode() != state.mode) paint.setXfermode(state.mode);
        }
    }
}
