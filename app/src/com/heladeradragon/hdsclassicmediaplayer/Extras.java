package com.heladeradragon.hdsclassicmediaplayer;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Two drawings Android 17 lost: the round start of the squiggle and the page dots. */
final class Extras {
    private final ClassLoader cl;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Set<Class<?>> seen = new HashSet<>();

    Extras(ClassLoader cl) {
        this.cl = cl;
    }

    private static Canvas nativeCanvas(Object scope) {
        Object context = XposedHelpers.callMethod(scope, "getDrawContext");
        Object canvas = XposedHelpers.callMethod(context, "getCanvas");
        return (Canvas) XposedHelpers.getObjectField(canvas, "internalCanvas");
    }

    // ---- squiggle cap ----------------------------------------------------------------------

    /**
     * The seek bar is a CanvasKt.Canvas(...) whose draw lambda is a compiler-named class. It is
     * recognised when it is passed to Canvas, by the types it captures, never by its name.
     */
    void installSquiggleCap(MainHook.Feature f) throws Throwable {
        Class<?> canvasKt = XposedHelpers.findClass("androidx.compose.foundation.CanvasKt", cl);
        Class<?> function1 = XposedHelpers.findClass("kotlin.jvm.functions.Function1", cl);
        Class<?>[] wanted = {
                XposedHelpers.findClass("androidx.compose.material3.SliderState", cl),
                XposedHelpers.findClass("androidx.compose.ui.graphics.AndroidPath", cl),
                XposedHelpers.findClass("androidx.compose.animation.core.Animatable", cl),
                XposedHelpers.findClass("androidx.compose.animation.core.AnimateAsState", cl),
                XposedHelpers.findClass("androidx.compose.material3.SliderColors", cl)};
        for (Method m : canvasKt.getDeclaredMethods()) {
            if (!m.getName().equals("Canvas")) continue;
            f.hooks.add(XposedBridge.hookMethod(m, MainHook.hook(f, p -> {
                for (Object arg : p.args) {
                    if (function1.isInstance(arg)) consider(f, arg.getClass(), wanted);
                }
            }, null)));
        }
        if (f.hooks.isEmpty()) throw new NoSuchMethodException("CanvasKt.Canvas");
    }

    private synchronized void consider(MainHook.Feature f, Class<?> lambda, Class<?>[] wanted) {
        if (!seen.add(lambda)) return;
        Field[] found = new Field[wanted.length];
        Field[] floats = new Field[2];
        int floatCount = 0;
        for (Field field : lambda.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            if (field.getType() == float.class) {
                if (floatCount < 2) floats[floatCount] = field;
                floatCount++;
            }
            for (int i = 0; i < wanted.length; i++) {
                if (field.getType() == wanted[i]) found[i] = field;
            }
        }
        for (Field field : found) if (field == null) return;
        if (floatCount != 2) return;
        for (Method m : lambda.getDeclaredMethods()) {
            if (!m.getName().equals("invoke") || m.getParameterTypes().length != 1) continue;
            f.hooks.add(XposedBridge.hookMethod(m, MainHook.hook(f, null, p -> {
                if (!f.enabled()) return;   // after-hooks are not gated by the settings
                Object self = p.thisObject;
                Object scope = p.args[0];
                float density = (Float) XposedHelpers.callMethod(scope, "getDensity");
                long size = (Long) XposedHelpers.callMethod(scope, "getSize-NH-jbRc");
                float thumb = Float.intBitsToFloat((int) (size >>> 32))
                        * (Float) XposedHelpers.callMethod(found[0].get(self), "getCoercedValueAsFraction");
                if (thumb <= 0f) return;
                // two captured Dp values: amplitude (3dp) and wave length (20dp)
                float wave = Math.max(floats[0].getFloat(self), floats[1].getFloat(self)) * density;
                float amplitude = XposedHelpers.getFloatField(
                        XposedHelpers.callMethod(found[3].get(self), "getValue"), "value") * density;
                float offset = (Float) XposedHelpers.callMethod(found[2].get(self), "getValue");
                long colour = XposedHelpers.getLongField(found[4].get(self), "activeTrackColor");
                paint.setColor((int) (colour >>> 32));
                // the track is a 2dp stroke
                nativeCanvas(scope).drawCircle(0f,
                        SquiggleCap.startY(offset, wave, amplitude, thumb), density, paint);
                MainHook.fired("round squiggle cap");
            })));
            MainHook.log("seek bar draw lambda found");
        }
    }

    // ---- page dots -------------------------------------------------------------------------

    /** Modifiers this class already wrapped (a restarted composable gets them back). */
    private final Set<Object> wrapped = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Object, Object> painters = new WeakHashMap<>();

    /**
     * A13's PageIndicator sat on the bottom of the carousel: 6.4dp dots, 9.6dp apart, centred 8dp
     * above the edge, the others at 42% alpha. Here they are drawn over the carousel's content.
     */
    void installPageDots(MainHook.Feature f) throws Throwable {
        Class<?> carouselKt = XposedHelpers.findClass("androidx.compose.material3.carousel.CarouselKt", cl);
        Class<?> drawKt = XposedHelpers.findClass("androidx.compose.ui.draw.DrawModifierKt", cl);
        Class<?> modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", cl);
        Class<?> function1 = XposedHelpers.findClass("kotlin.jvm.functions.Function1", cl);
        XposedHelpers.findField(XposedHelpers.findClass(
                "androidx.compose.material3.carousel.CarouselState", cl), "pagerState");
        XposedHelpers.findMethodExact(XposedHelpers.findClass(
                "androidx.compose.ui.node.LayoutNodeDrawScope", cl), "drawContent");
        Method draw = XposedHelpers.findMethodExact(drawKt, "drawWithContent", modifier, function1);
        Method carousel = MainHook.only(carouselKt, "HorizontalCenteredHeroCarousel-p2lB3Bg");
        if (carousel.getParameterTypes().length != 12 || carousel.getParameterTypes()[1] != modifier) {
            throw new NoSuchMethodException("HorizontalCenteredHeroCarousel signature changed");
        }
        f.hooks.add(XposedBridge.hookMethod(carousel, MainHook.hook(f, p -> {
            Object state = p.args[0];
            Object original = p.args[1];
            if (state == null || original == null || wrapped.contains(original)) return;
            Object painter = painters.get(state);
            if (painter == null) {
                painter = painter(f, function1, new WeakReference<>(state));
                painters.put(state, painter);
            }
            Object result = draw.invoke(null, original, painter);
            wrapped.add(result);
            p.args[1] = result;
            p.args[11] = ComposeBits.different((Integer) p.args[11], 4);
        }, null)));
    }

    private Object painter(MainHook.Feature f, Class<?> function1, WeakReference<Object> state) {
        return Proxy.newProxyInstance(cl, new Class<?>[] {function1}, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "toString": return "A13PageDots";
                case "invoke":
                    // the content must be drawn whatever happens to the dots
                    XposedHelpers.callMethod(args[0], "drawContent");
                    try {
                        Object s = state.get();
                        if (s != null && f.enabled()) dots(args[0], s);
                    } catch (Throwable t) {
                        f.fail(t);
                    }
                    return null;
                default: return null;
            }
        });
    }

    private void dots(Object scope, Object state) {
        Object pager = XposedHelpers.getObjectField(state, "pagerState");
        int count = (Integer) XposedHelpers.callMethod(pager, "getPageCount");
        if (count < 2) return;
        float position = (Integer) XposedHelpers.callMethod(pager, "getCurrentPage")
                + (Float) XposedHelpers.callMethod(pager, "getCurrentPageOffsetFraction");
        float density = (Float) XposedHelpers.callMethod(scope, "getDensity");
        long size = (Long) XposedHelpers.callMethod(scope, "getSize-NH-jbRc");
        float width = Float.intBitsToFloat((int) (size >>> 32));
        float height = Float.intBitsToFloat((int) size);
        Context context = AndroidAppHelper.currentApplication();
        boolean rtl = context.getResources().getConfiguration().getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL;
        int colour = context.getColor(android.R.color.system_neutral2_200);
        float radius = 3.2f * density;
        float pitch = 9.6f * density;
        float left = (width - pitch * (count - 1)) / 2f;
        Canvas canvas = nativeCanvas(scope);
        for (int i = 0; i < count; i++) {
            float weight = Math.max(0f, 1f - Math.abs(position - i));
            paint.setColor(colour);
            paint.setAlpha(Math.round(255 * (0.42f + 0.58f * weight)));
            canvas.drawCircle(left + pitch * (rtl ? count - 1 - i : i), height - 8f * density, radius, paint);
        }
        MainHook.fired("page dots");
    }
}