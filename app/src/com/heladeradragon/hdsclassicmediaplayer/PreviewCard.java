package com.heladeradragon.hdsclassicmediaplayer;

import android.animation.ValueAnimator;
import android.app.WallpaperColors;
import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.*;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import java.io.InputStream;

import com.heladeradragon.hdsclassicmediaplayer.a13.A13Palette;

/**
 * A look-alike of the media player carousel for the settings page, drawn here from the saved options.
 * It plays nothing and creates no media session: "playback" is only a clock.
 * Sizes are dp and follow what the hooks do to the real card. Every option change glides to its
 * new look instead of jumping.
 */
final class PreviewCard extends View {
    private static final long LENGTH = 197_000;   // 3:17
    private static final String PACKAGE = "com.heladeradragon.hdsclassicmediaplayer";
    private static final float SIDE = 16;         // card edge to screen edge
    private static final float CARD_TOP = 8;      // room above the card
    private static final float TALL = 184;        // the view always has room for the tallest card

    // touch targets with a press effect
    private static final int PLAY = 0, PREVIOUS = 1, NEXT = 2, SHUFFLE = 3, REPEAT = 4, TARGETS = 5;

    /** One card: its artwork, colours and pretend playback. */
    private static final class Player {
        Bitmap art;
        A13Palette colours;
        boolean playing, shuffle;
        int repeat;                  // 0 off, 1 all, 2 one
        long position;
        float morph, wave;           // 0 = paused, 1 = playing
        long bounceAt = -1;          // when the play button was last clicked
        boolean shown;               // which icon is settled: false = play (triangle), true = pause (bars)
        boolean busy;                // an icon animation is running
        float fg;                    // opacity of the controls layer: 1 on the current card, fades to 0 as it turns into a thumbnail
        boolean fgSet;
        boolean resetting;           // we are resetting the vectors ourselves: ignore their end callbacks
        AnimatedVectorDrawable playIcon, pauseIcon;
        final ButtonFx.Ripple[] touch = new ButtonFx.Ripple[TARGETS];
        final NoiseClock clock = new NoiseClock();
        final PressWindow presses = new PressWindow();
        final Paint noisePaint = new Paint();
        RuntimeShader shader;
        /** The card ripples (SystemUI's RippleShader) running: every click on a button starts its own, like Media.kt's activeRipples. */
        final java.util.ArrayList<Rip> ripples = new java.util.ArrayList<>();
        final java.util.ArrayList<RuntimeShader> shaderPool = new java.util.ArrayList<>();
        final Paint ripplePaint = new Paint();

        Player() {
            for (int i = 0; i < TARGETS; i++) touch[i] = new ButtonFx.Ripple();
        }
    }

    /** One running card ripple: when it started and where (card dp); it has its own shader, as in SystemUI. */
    private static final class Rip {
        long at;
        float x, y;
        RuntimeShader shader;
    }

    private static final int MAX_RIPPLES = 40;

    private final Player[] players = new Player[2];
    private final Drawable cast, shuffle, repeat, repeatOne, previous, next, note;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path containerPath = new Path();
    private final RectF rect = new RectF();
    private final float d;
    private final int slop;
    private final Typeface titleFace, artistFace;
    private Config.Snapshot options;
    private boolean firstOptions = true;

    // the look: every number glides to its target when an option changes
    private final Anim aSquare = new Anim(0, 0.002f);   // 0 = 72dp pill button, 1 = 48dp
    private final Anim aTall = new Anim(0, 0.002f);     // 0 = stock spacing, 1 = A13 spacing and taller card
    private final Anim aCentred = new Anim(0, 0.002f);  // 1 = title block centred on the play button
    private final Anim aTint = new Anim(0, 0.002f);     // 1 = A13 artwork colours
    private final Anim aBalanced = new Anim(0, 0.002f); // highlight roll-off and artist accent
    private final Anim aPeek = new Anim(0, 0.002f);     // 1 = next card peeks in
    private final Anim aDots = new Anim(0, 0.002f);

    private float scroll;            // 0 = first card, 1 = second
    private ValueAnimator settle;
    private VelocityTracker velocity;
    private boolean scrubbing, swiping, moved, failed;
    private int held = -1;           // button under the finger
    private float downX, downY, dragStart;
    private long frameTime;
    private float area, margin;

    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean self) {
            reload();
        }
    };

    PreviewCard(Context context) throws Exception {
        super(context);
        d = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        Context module = context.createPackageContext(PACKAGE, 0);
        players[0] = player(module, "preview_art.webp");
        players[1] = player(module, "preview_art_2.jpg");
        for (Player p : players) {
            p.playIcon = avd(module, "preview_play_button", p);
            p.pauseIcon = avd(module, "preview_pause_button", p);
        }
        cast = icon(module, "cast");
        shuffle = icon(module, "shuffle");
        repeat = icon(module, "repeat");
        repeatOne = icon(module, "repeat_one");
        previous = icon(module, "skip_previous");
        next = icon(module, "skip_next");
        note = icon(module, "music_note");
        // the card's fonts, picked like the real Text styles do
        titleFace = Typeface.create(Typeface.create("variable-title-medium-emphasized", Typeface.NORMAL), 600, false);
        artistFace = Typeface.create(Typeface.create(bodyFamily(), Typeface.NORMAL), 400, false);
        reload();
    }

    private static String bodyFamily() {
        try {
            Resources system = Resources.getSystem();
            int id = system.getIdentifier("config_bodyFontFamily", "string", "android");
            if (id != 0) {
                String name = system.getString(id);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Throwable ignored) {
        }
        return "sans-serif";
    }

    private static Player player(Context module, String asset) throws Exception {
        Player p = new Player();
        try (InputStream in = module.getAssets().open(asset)) {
            p.art = BitmapFactory.decodeStream(in);
        }
        p.colours = MainHook.palette(WallpaperColors.fromBitmap(p.art));
        return p;
    }

    private static Drawable icon(Context module, String name) {
        int id = module.getResources().getIdentifier("preview_" + name, "drawable", PACKAGE);
        return module.getDrawable(id).mutate();
    }

    /** One of SystemUI's play/pause animated vectors (copied from AOSP); calls back when it has run. */
    private AnimatedVectorDrawable avd(Context module, String name, Player p) {
        int id = module.getResources().getIdentifier(name, "drawable", PACKAGE);
        AnimatedVectorDrawable a = (AnimatedVectorDrawable) module.getDrawable(id).mutate();
        a.registerAnimationCallback(new Animatable2.AnimationCallback() {
            @Override
            public void onAnimationEnd(Drawable drawable) {
                iconDone(p);
            }
        });
        return a;
    }

    // ---- options -----------------------------------------------------------------------------------

    private void reload() {
        options = Config.parse(k -> Settings.Secure.getString(getContext().getContentResolver(), k));
        boolean snap = firstOptions;
        firstOptions = false;
        set(aSquare, options.play ? 1 : 0, snap);
        set(aTall, options.layout ? 1 : 0, snap);
        set(aCentred, options.centred || !options.layout ? 1 : 0, snap);
        set(aTint, options.tint ? 1 : 0, snap);
        set(aBalanced, options.balanced ? 1 : 0, snap);
        set(aPeek, options.cards ? 0 : 1, snap);
        set(aDots, options.dots ? 1 : 0, snap);
        invalidate();
    }

    private static void set(Anim a, float target, boolean snap) {
        if (snap) a.snap(target);
        else a.to(target);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        overlapList();
        if (fadeH != 0) {
            getViewTreeObserver().removeOnPreDrawListener(strengthWatcher);
            getViewTreeObserver().addOnPreDrawListener(strengthWatcher);
        }
        for (String key : Config.ALL_KEYS) {
            getContext().getContentResolver().registerContentObserver(Settings.Secure.getUriFor(key), false, observer);
        }
        reload();
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(strengthWatcher);
        getContext().getContentResolver().unregisterContentObserver(observer);
        if (settle != null) settle.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), fadeH == 0 ? Math.round((TALL + 2 * CARD_TOP) * d) : Math.round((TALL + CARD_TOP) * d) + fadeH);
    }

    // ---- the fade under the pinned preview -----------------------------------------------------------

    private static final float FADE = 64;    // dp of gradient (page colour -> transparent) visible below the card, over the list
    private static final float UNDER = TALL / 2f;   // the backdrop is opaque down to the card's middle, then fades out past its end
    private int fadeH;                       // px, 0 until the overlap is set up
    private int pageColour;
    private Shader fadeShader;
    private int fadeShaderH, fadeShaderColour;

    /**
     * Settings stacks [pinned frame][list]. The frame gets a negative bottom margin, so the list starts under the
     * gradient strip, and the list gets the same top padding, so its first row still starts below it while later
     * rows scroll under the fade. Anything unexpected: leave it all as it was (hard edge).
     */
    private void overlapList() {
        try {
            if (fadeH != 0 || !(getParent() instanceof android.view.ViewGroup)) return;
            android.view.ViewGroup frame = (android.view.ViewGroup) getParent();
            if (!(frame.getParent() instanceof android.widget.LinearLayout)
                    || !(frame.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams)) return;
            Integer colour = null;
            Drawable bg = frame.getBackground();
            if (bg instanceof android.graphics.drawable.ColorDrawable) {
                colour = ((android.graphics.drawable.ColorDrawable) bg).getColor();
            } else {
                TypedValue tv = new TypedValue();
                if (getContext().getTheme().resolveAttribute(android.R.attr.windowBackground, tv, true)
                        && tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    colour = tv.data;
                }
            }
            if (colour == null || Color.alpha(colour) != 255) return;
            android.widget.LinearLayout column = (android.widget.LinearLayout) frame.getParent();
            int at = column.indexOfChild(frame);
            View list = at >= 0 && at + 1 < column.getChildCount() ? findList(column.getChildAt(at + 1), 0) : null;
            if (list == null) return;
            int px = Math.round(FADE * d), under = Math.round(UNDER * d);
            android.widget.LinearLayout.LayoutParams lp = (android.widget.LinearLayout.LayoutParams) frame.getLayoutParams();
            int blockH = Math.round((TALL + CARD_TOP) * d) + px;   // the whole frame: card block + the fade tail
            lp.bottomMargin = -blockH;   // the list starts at the very top, under the frame ...
            frame.setLayoutParams(lp);
            frame.setBackground(null);
            frame.setClipChildren(false);
                        // the frame stays above the list (its own 1dp elevation) so the fade tints rows that scroll up into it;
            // at rest it is invisible (strength 0), so the first row is never touched and no padding is needed
            listView = list;
            // ... and keeps blank space at its top for the card; rows scrolled up pass under the card and its fade
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop() + Math.round((TALL + CARD_TOP) * d), list.getPaddingRight(), list.getPaddingBottom());
            // rows scrolled up keep going UNDER the preview: nothing clips them at the list's top edge, and the
            // frame is far above the list in z (no background, so no shadow), so card + page colour cover them
            ((android.view.ViewGroup) list).setClipToPadding(false);
            ((android.view.ViewGroup) list).setClipChildren(false);
            if (list.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) list.getParent()).setClipChildren(false);
            column.setClipChildren(false);
            frame.setElevation(16 * d);
            pageColour = colour;
            fadeH = px;
            requestLayout();
        } catch (Throwable t) {
            MainHook.log("preview fade not set up: " + t);
        }
    }

    private static View findList(View v, int depth) {
        if (v == null || depth > 4) return null;
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().endsWith("RecyclerView")) return v;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findList(g.getChildAt(i), depth + 1);
                if (r != null) return r;
            }
        }
        return null;
    }

    private View listView;
    private float fadeStrength;   // 0 while the list is at rest (presets untouched), 1 once it has scrolled a little
    private java.lang.reflect.Method positionOf;
    private final android.view.ViewTreeObserver.OnPreDrawListener strengthWatcher = () -> {
        float v = strength();
        if (v != fadeStrength) {
            fadeStrength = v;
            invalidate();
        }
        return true;
    };

    /** 0 while the list is at rest, up to 1 once it has scrolled 24dp. */
    private float strength() {
        try {
            android.view.ViewGroup g = (android.view.ViewGroup) listView;
            if (g == null || g.getChildCount() == 0 || fadeH == 0) return 0;
            if (positionOf == null) positionOf = g.getClass().getMethod("getChildAdapterPosition", View.class);
            View first = g.getChildAt(0);
            if ((Integer) positionOf.invoke(g, first) > 0) return 1;
            return Math.max(0, Math.min(1, (g.getPaddingTop() - first.getTop()) / (24 * d)));
        } catch (Throwable t) {
            return 1;   // cannot tell: behave like a plain fade
        }
    }

    private void drawFade(Canvas canvas) {
        if (fadeH == 0) return;
        int under = Math.round(UNDER * d);
        float blockBottom = getHeight() - fadeH;   // where the card block ends
        float start = blockBottom - under;         // the gradient starts here, behind the card
        paint.setColor(pageColour);
        canvas.drawRect(0, 0, getWidth(), start, paint);
        int total = under + fadeH;
        if (fadeShader == null || fadeShaderH != total || fadeShaderColour != pageColour) {
            int c = pageColour & 0xFFFFFF, a = Color.alpha(pageColour);
            fadeShader = new LinearGradient(0, 0, 0, total, c | (a << 24), c, Shader.TileMode.CLAMP);
            fadeShaderH = total;
            fadeShaderColour = pageColour;
        }
        canvas.save();
        canvas.translate(0, start);
        paint.setShader(fadeShader);
        paint.setAlpha(Math.round(255 * fadeStrength));
        if (fadeStrength > 0) canvas.drawRect(0, 0, getWidth(), total, paint);
        paint.setAlpha(255);
        paint.setShader(null);
        canvas.restore();
    }

    private long now() {
        return SystemClock.uptimeMillis();
    }

    /** sp -> the dp units this view draws in (follows the user's font size). */
    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()) / d;
    }

    // ---- geometry (dp, card coordinates) -----------------------------------------------------------

    private float height() {
        return 176 + 8 * aTall.value;
    }

    private float rowY() {
        return 64 + 8 * aTall.value;
    }

    private float rowTop() {
        return height() - 56 + 8 * aTall.value;
    }

    private float buttonWidth() {
        return 72 - 24 * aSquare.value;
    }

    private float iconSize() {
        return 22 + 2 * aTall.value;
    }

    private float gap() {
        return 8 * (1 - aTall.value);   // stock row spacing that A13 did not have
    }

    /** Where the card area sits: SIDE dp from each window edge, whatever the parents do. */
    private void measureArea() {
        int[] at = new int[2];
        getLocationInWindow(at);
        float left = Math.max(0, SIDE * d - at[0]);
        float right = Math.max(0, SIDE * d - (getRootView().getWidth() - at[0] - getWidth()));
        margin = left;
        area = (getWidth() - left - right) / d;
    }

    // The carousel is Material 3's: a card's content keeps its width and a mask over it grows and
    // shrinks. Both modes run through the port of M3's keyline strategy, blended while the option animates.
    private CarouselMath.Strategy peekStrategy, fullStrategy;
    private float strategyArea;

    private boolean strategies() {
        if (area < 120) return false;   // M3's own full-screen threshold: too narrow for a peek
        if (strategyArea != area || peekStrategy == null) {
            peekStrategy = new CarouselMath.Strategy(area, 8, false);
            fullStrategy = new CarouselMath.Strategy(area, 16, true);
            strategyArea = area;
        }
        return true;
    }

    /** Card i: {content left, content width, mask left, mask width}, dp in the card area. */
    private float[] layoutOf(int i) {
        if (!strategies()) return new float[] {0, area, 0, area};
        float f = aPeek.value;
        CarouselMath.Placement full = CarouselMath.place(fullStrategy, i, 2, scroll * fullStrategy.pageScroll(1, 2));
        CarouselMath.Placement peek = CarouselMath.place(peekStrategy, i, 2, scroll * peekStrategy.pageScroll(1, 2));
        float content = Anim.lerp(fullStrategy.itemSize, peekStrategy.itemSize, f);
        float centre = Anim.lerp(full.centre, peek.centre, f);
        float mask = Anim.lerp(full.mask, peek.mask, f);
        return new float[] {centre - content / 2, content, centre - mask / 2, mask};
    }

    private float cardWidth(int i) {
        return layoutOf(i)[1];
    }

    private float cardX(int i) {
        return layoutOf(i)[0];
    }

    /** How far the finger travels between the two cards. */
    private float pageStep() {
        if (!strategies()) return Math.max(1, area);
        return Anim.lerp(fullStrategy.pageScroll(1, 2), peekStrategy.pageScroll(1, 2), aPeek.value);
    }

    // ---- drawing -----------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        int saved = canvas.save();
        try {
            drawFade(canvas);
            frame(canvas);
        } catch (Throwable t) {
            fail(t);
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void fail(Throwable t) {
        if (!failed) MainHook.log("preview card failed: " + t);
        failed = true;
    }

    private void frame(Canvas canvas) {
        if (failed) return;
        measureArea();
        long t = now();
        float dt = frameTime == 0 ? 0 : Math.min(0.1f, (t - frameTime) / 1000f);
        frameTime = t;

        boolean again = false;
        again |= aSquare.step(dt);
        again |= aTall.step(dt);
        again |= aCentred.step(dt);
        again |= aTint.step(dt);
        again |= aBalanced.step(dt);
        again |= aPeek.step(dt);
        again |= aDots.step(dt);

        float height = height();
        canvas.translate(margin, CARD_TOP * d);
        canvas.scale(d, d);
        containerPath.reset();
        containerPath.addRoundRect(0, 0, area, height, 26, 26, Path.Direction.CW);
        canvas.clipPath(containerPath);   // the carousel container: rounded like the cards, not a flat cut while swiping
        int current = Math.round(scroll);
        for (int k = 0; k < players.length; k++) {
            int i = current == 0 ? 1 - k : k;   // farther card first, so the current one is on top (M3's zIndex)
            Player p = players[i];
            if (p.playing && !(scrubbing && i == current)) p.position = (p.position + Math.round(dt * 1000)) % LENGTH;
            p.morph = step(p.morph, p.playing, dt / 0.25f);
            p.wave = step(p.wave, p.playing && !(scrubbing && i == current), dt / 0.4f);
            boolean show = options.noise && (options.noiseAlways ? p.playing : p.presses.showing(t));
            p.clock.advance(show, dt);

            float[] g = layoutOf(i);   // content left, content width, mask left, mask width
            float x = g[0], w = g[1];
            if (g[2] < area && g[2] + g[3] > 0 && g[3] > 0.5f) {
                canvas.save();
                path.reset();
                path.addRoundRect(g[2], 0, g[2] + g[3], height, 26, 26, Path.Direction.CW);
                canvas.clipPath(path);   // the mask
                canvas.translate(x, 0);  // the content keeps its own width
                background(canvas, p, w, height);
                noise(canvas, p, w, height);
                if (!p.fgSet) {
                    p.fg = i == current ? 1 : 0;
                    p.fgSet = true;
                }
                p.fg = step(p.fg, i == current, dt / 0.25f);   // thumbnail <-> full: the controls cross-fade, like the scene change
                if (p.fg > 0) {
                    boolean fade = p.fg < 1;
                    if (fade) canvas.saveLayerAlpha(0, 0, w, height, Math.round(255 * p.fg));
                    foreground(canvas, p, w, height, t);
                    if (fade) canvas.restore();
                }
                if (i == current) ripple(canvas, p, w, height, t);       // over everything, like Media.kt's multiRippleEffect
                canvas.restore();
            }
            again |= p.playing || p.morph != (p.playing ? 1 : 0) || p.wave != (p.playing && !scrubbing ? 1 : 0)
                    || p.clock.level > 0 || p.presses.pending(t) || p.presses.showing(t)
                    || p.fg != (i == current ? 1 : 0) || p.busy || !p.ripples.isEmpty() || (p.bounceAt >= 0 && t - p.bounceAt < 500);
            for (ButtonFx.Ripple r : p.touch) again |= r.active(t);
        }
        if (aDots.value > 0) {
            paint.setColor(getContext().getColor(android.R.color.system_neutral2_200));
            for (int i = 0; i < players.length; i++) {
                float share = i == 0 ? 1 - scroll : scroll;
                paint.setAlpha(Math.round(255 * aDots.value * (0.42f + 0.58f * share)));
                canvas.drawCircle(area / 2 - 4.8f + 9.6f * i, height - 8, 3.2f, paint);
            }
            paint.setAlpha(255);
        }
        if (again) postInvalidateOnAnimation();
        else frameTime = 0;
    }

    private static float step(float value, boolean up, float by) {
        return up ? Math.min(1, value + by) : Math.max(0, value - by);
    }

    /** Artwork, centre-cropped, under the scrim. */
    private void background(Canvas canvas, Player p, float w, float height) {
        float cover = Math.max(w / p.art.getWidth(), height / p.art.getHeight());
        float aw = p.art.getWidth() * cover, ah = p.art.getHeight() * cover;
        paint.setColor(Color.BLACK);
        paint.setFilterBitmap(true);
        rect.set((w - aw) / 2, (height - ah) / 2, (w + aw) / 2, (height + ah) / 2);
        canvas.drawBitmap(p.art, null, rect, paint);
        float f = aTint.value;
        float radius = Anim.lerp(Math.max(w, height) / 2,
                A13Palette.scrimRadius(w, height, p.art.getWidth(), p.art.getHeight()), f);
        int centre = Anim.lerpColour(alpha(p.colours.playIcon, 0xA6), alpha(p.colours.scrimStart, 0x3F), f);
        int edge = Anim.lerpColour(alpha(p.colours.playIcon, 0xBF), alpha(p.colours.scrimEnd, 0xFF), f);
        if (aBalanced.value < 1f) {
            paint.setShader(new RadialGradient(w / 2, height / 2, radius, centre, edge, Shader.TileMode.CLAMP));
            paint.setAlpha(Math.round(255f * (1f - aBalanced.value)));
            canvas.drawRect(0, 0, w, height, paint);
            paint.setShader(null);
            paint.setAlpha(255);
        }
        ColorFilm.draw(canvas, p.art, w, height, 1f, p.colours.playBg,
                p.colours.textPrimary, p.colours.scrimEnd, aBalanced.value);
    }

    private void noise(Canvas canvas, Player p, float w, float height) {
        if (p.clock.level <= 0 || !canvas.isHardwareAccelerated()) return;
        if (p.shader == null) p.shader = new RuntimeShader(NoiseShader.AGSL);
        canvas.save();
        canvas.scale(1 / d, 1 / d);   // the shader works in pixels
        Noise.paint(canvas, p.shader, p.noisePaint, w * d, height * d, p.colours.playBg,
                0.3f, 0.7f, p.clock, d, aBalanced.value);
        canvas.restore();
    }

    /**
     * The card-wide ripple SystemUI runs from the clicked button: the CIRCLE RippleShader, 1500 ms,
     * no sparkle, no distortion, in the card's accent colour at opacity 100, over the whole card.
     */
    private void ripple(Canvas canvas, Player p, float w, float height, long t) {
        for (int i = 0; i < p.ripples.size(); ) {   // oldest first, like the real card
            Rip r = p.ripples.get(i);
            long elapsed = t - r.at;
            if (RippleMath.done(elapsed)) {
                p.ripples.remove(i);
                if (r.shader != null) p.shaderPool.add(r.shader);
                continue;
            }
            i++;
            if (!canvas.isHardwareAccelerated()) continue;
            if (r.shader == null) {
                r.shader = p.shaderPool.isEmpty() ? new RuntimeShader(RippleSource.AGSL)
                        : p.shaderPool.remove(p.shaderPool.size() - 1);
            }
            RippleMath.Frame f = RippleMath.at(elapsed, w * d, height * d, r.x * d, r.y * d);
            RuntimeShader s = r.shader;
            s.setFloatUniform("in_center", r.x * d, r.y * d);
            s.setFloatUniform("in_size", f.width, f.height);
            s.setFloatUniform("in_cornerRadius", f.cornerRadius);
            s.setFloatUniform("in_thickness", f.thickness);
            s.setFloatUniform("in_time", f.time);
            s.setFloatUniform("in_distort_radial", 0f);
            s.setFloatUniform("in_distort_xy", 0f);
            s.setFloatUniform("in_fadeSparkle", f.fadeSparkle);
            s.setFloatUniform("in_fadeFill", f.fadeFill);
            s.setFloatUniform("in_fadeRing", f.fadeRing);
            s.setFloatUniform("in_blur", f.blur);
            s.setFloatUniform("in_pixelDensity", d);
            s.setColorUniform("in_color", alpha(p.colours.playBg, 100));
            s.setFloatUniform("in_sparkle_strength", 0f);
            p.ripplePaint.setShader(s);
            canvas.save();
            canvas.scale(1 / d, 1 / d);   // the shader works in pixels
            canvas.drawRect(0, 0, w * d, height * d, p.ripplePaint);
            canvas.restore();
            p.ripplePaint.setShader(null);
        }
    }

    /** Centre of a button in card dp. */
    private float[] centreOf(int target, float w) {
        if (target == PLAY) return new float[] {w - 16 - buttonWidth() / 2, rowY() + 24};
        float x = target == PREVIOUS ? 24 : target == NEXT ? w - 120 : target == SHUFFLE ? w - 72 : w - 24;
        return new float[] {x, rowTop() + 24};
    }

    private void startRipple(Player p, int target, float w, long t) {
        float[] c = centreOf(target, w);
        Rip r = new Rip();
        r.x = c[0];
        r.y = c[1];
        r.at = t;
        if (p.ripples.size() >= MAX_RIPPLES) {
            Rip old = p.ripples.remove(0);
            if (old.shader != null) p.shaderPool.add(old.shader);
        }
        p.ripples.add(r);
    }

    private String time(Player p) {
        return clockText(p.position) + " / " + clockText(LENGTH);
    }

    private float seekStart(Player p) {
        paint.setTypeface(artistFace);
        paint.setTextSize(12);
        return (scrubbing ? paint.measureText(time(p)) + 24 : 48) + gap();
    }

    private float seekEnd(float w) {
        return w - 144 - gap();
    }

    private void foreground(Canvas canvas, Player p, float w, float height, long t) {
        float f = aTint.value;
        int accent = p.colours.playBg;
        int text = Anim.lerpColour(Color.WHITE, p.colours.textPrimary, f);
        int second = Anim.lerpColour(Color.WHITE, p.colours.textSecondary, f);
        second = Anim.lerpColour(second, accent, aBalanced.value);

        // app icon and the output button
        draw(canvas, note, 28, 28, 24, accent);
        paint.setColor(accent);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        canvas.drawRoundRect(w - 48, 16, w - 16, 40, 12, 12, paint);
        paint.setStyle(Paint.Style.FILL);
        draw(canvas, cast, w - 32, 28, 16, accent);

        // title and artist, beside the play button: the real Column of a 24sp and a 20sp line
        float rowY = rowY();
        float titleLine = sp(24), artistLine = sp(20);
        float block = titleLine + artistLine;
        float centredTop = rowY + (48 - block) / 2;
        float bottomTop = rowY + 48 - block;
        float textTop = Anim.lerp(bottomTop, centredTop, aCentred.value);
        float buttonWidth = buttonWidth();
        float textEnd = w - 16 - buttonWidth - (8 + 8 * aTall.value);
        canvas.save();
        canvas.clipRect(16, rowY - 8, textEnd, rowY + 56);
        text(canvas, "Song title", 16, textTop, titleLine, titleFace, sp(16), text);
        text(canvas, "Song artist", 16, textTop + titleLine, artistLine, artistFace, sp(14), second);
        canvas.restore();

        playButton(canvas, p, w, rowY, buttonWidth, accent, t);

        // previous | seek bar | next | shuffle | repeat
        float mid = rowTop() + 24;
        float size = iconSize();
        float from = seekStart(p), to = seekEnd(w);
        int rippleColour = text;
        if (scrubbing) label(canvas, time(p), 12, mid + 4, 12, text);
        else iconButton(canvas, p, PREVIOUS, previous, 24, mid, size, text, rippleColour, t);
        iconButton(canvas, p, NEXT, next, w - 120, mid, size, text, rippleColour, t);
        iconButton(canvas, p, SHUFFLE, shuffle, w - 72, mid, size, text, rippleColour, t);
        iconButton(canvas, p, REPEAT, p.repeat == 2 ? repeatOne : repeat, w - 24, mid, size, text, rippleColour, t);
        paint.setColor(text);
        if (p.shuffle) canvas.drawCircle(w - 72, mid + 16, 2, paint);
        if (p.repeat > 0) canvas.drawCircle(w - 24, mid + 16, 2, paint);
        if (to - from < 8) return;

        // seek bar with the squiggle
        float thumb = from + (to - from) * p.position / LENGTH;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(alpha(text, 0x4D));
        canvas.drawLine(thumb, mid, to, mid, paint);
        paint.setColor(text);
        canvas.save();
        canvas.clipRect(from, mid - 8, thumb, mid + 8);
        float phase = p.playing ? (now() % 2500) / 2500f * 20 : 0;
        path.reset();
        path.moveTo(from - phase, mid);
        int i = 0;
        for (float x = from - phase; x < thumb; x += 10, i++) {
            path.rQuadTo(5, (i % 2 == 0 ? -3 : 3) * p.wave, 10, 0);
        }
        canvas.drawPath(path, paint);
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
        if (options.classic) {   // A13's round start of the squiggle
            canvas.drawCircle(from, mid + SquiggleCap.startY(phase / 20, 20, 3 * p.wave, thumb - from), 1, paint);
        }
        canvas.drawRoundRect(thumb - 2, mid - 8, thumb + 2, mid + 8, 2, 2, paint);
    }

    /** The play/pause button: corners on A13's curve, the click bounce, the pressed ripple, the icon animation. */
    private void playButton(Canvas canvas, Player p, float w, float rowY, float buttonWidth, int accent, long t) {
        float bounce = p.bounceAt < 0 ? 1f : ButtonFx.bounce(t - p.bounceAt);
        rect.set(w - 16 - buttonWidth, rowY, w - 16, rowY + 48);
        float eased = new Bezier(p.playing ? 0.518f : 0.526f, 0, 0, 1).at(p.playing ? p.morph : 1 - p.morph);
        float corner = 24 - 8 * (p.playing ? eased : 1 - eased);
        canvas.save();
        canvas.scale(bounce, bounce, rect.centerX(), rect.centerY());
        paint.setColor(accent);
        canvas.drawRoundRect(rect, corner, corner, paint);
        ButtonFx.Ripple r = p.touch[PLAY];
        if (r.active(t)) {
            canvas.save();
            path.reset();
            path.addRoundRect(rect, corner, corner, Path.Direction.CW);
            canvas.clipPath(path);
            paint.setColor(alpha(p.colours.playIcon, Math.round(0.1f * 255 * r.alpha(t))));
            canvas.drawCircle(r.x(t), r.y(t), r.radius(t), paint);
            canvas.restore();
        }
        // while an animation runs it is the settled icon's own animation (triangle -> bars, or back)
        draw(canvas, p.shown ? p.pauseIcon : p.playIcon, rect.centerX(), rect.centerY(), 24, p.colours.playIcon);
        canvas.restore();
    }

    private void iconButton(Canvas canvas, Player p, int target, Drawable icon, float cx, float cy, float size,
                            int colour, int rippleColour, long t) {
        ButtonFx.Ripple r = p.touch[target];
        if (r.active(t)) {
            paint.setColor(alpha(rippleColour, Math.round(0.1f * 255 * r.alpha(t))));
            canvas.drawCircle(r.x(t), r.y(t), r.radius(t), paint);
        }
        draw(canvas, icon, cx, cy, size, colour);
    }

    private void draw(Canvas canvas, Drawable icon, float cx, float cy, float size, int colour) {
        canvas.save();
        canvas.translate(cx - size / 2, cy - size / 2);
        canvas.scale(size / 24, size / 24);
        icon.setTint(colour);
        icon.setBounds(0, 0, 24, 24);
        icon.draw(canvas);
        canvas.restore();
    }

    /** Text in a line box of lineHeight dp starting at top, placed like Compose's proportional line height. */
    private void text(Canvas canvas, String s, float x, float top, float lineHeight, Typeface face, float size, int colour) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(colour);
        paint.setStyle(Paint.Style.FILL);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = top + (-fm.ascent) / (fm.descent - fm.ascent) * lineHeight;
        canvas.drawText(s, x, baseline, paint);
    }

    private void label(Canvas canvas, String s, float x, float baseline, float size, int colour) {
        paint.setTypeface(artistFace);
        paint.setTextSize(size);
        paint.setColor(colour);
        canvas.drawText(s, x, baseline, paint);
    }

    private static int alpha(int colour, int a) {
        return (colour & 0xFFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static String clockText(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    // ---- play / pause icon animation ---------------------------------------------------------------

    /**
     * Like A13: a click runs the animation of the icon that is showing (triangle to bars, or back),
     * and the other, settled, icon only takes over once it has finished.
     */
    private void startIcon(Player p) {
        if (p.busy || p.shown == p.playing) return;
        AnimatedVectorDrawable a = p.shown ? p.pauseIcon : p.playIcon;
        p.resetting = true;
        a.reset();
        p.resetting = false;
        p.busy = true;
        a.start();
    }

    private void iconDone(Player p) {
        if (p.resetting || !p.busy) return;
        p.busy = false;
        p.shown = !p.shown;
        p.resetting = true;
        p.playIcon.reset();
        p.pauseIcon.reset();
        p.resetting = false;
        startIcon(p);   // it was toggled again while animating
        invalidate();
    }

    // ---- touch -------------------------------------------------------------------------------------

    private void seek(Player p, float x) {
        float from = seekStart(p), to = seekEnd(cardWidth(Math.round(scroll)));
        float f = Math.max(0, Math.min(1, (x - from) / Math.max(1, to - from)));
        p.position = Math.min(LENGTH - 1, (long) (f * LENGTH));
    }

    private void slideTo(int page) {
        if (settle != null) settle.cancel();
        settle = ValueAnimator.ofFloat(scroll, page);
        settle.setDuration(300);
        settle.setInterpolator(new DecelerateInterpolator(1.5f));
        settle.addUpdateListener(a -> {
            scroll = (float) a.getAnimatedValue();
            invalidate();
        });
        settle.start();
    }

    /** Which button is at (cx, y) in dp, in the coordinates of a card w wide; -1 for none. */
    private int hit(float cx, float y, float w) {
        float rowY = rowY();
        if (cx >= w - 16 - buttonWidth() && cx <= w - 16 && y >= rowY && y <= rowY + 48) return PLAY;
        if (y >= rowTop() && y <= rowTop() + 48) {
            if (cx >= w - 48) return REPEAT;
            if (cx >= w - 96) return SHUFFLE;
            if (cx >= w - 144) return NEXT;
            if (cx < 48) return PREVIOUS;
        }
        return -1;
    }

    private void press(Player p, int target, float cx, float y, float w, long t) {
        ButtonFx.Ripple r = p.touch[target];
        if (target == PLAY) {
            float bw = buttonWidth();
            float left = w - 16 - bw, top = rowY();
            r.press(t, cx, y, left + bw / 2, top + 24, Math.max(bw, 48) * 0.3f,
                    (float) Math.hypot(bw, 48) / 2, true);
        } else {
            float centreX = target == PREVIOUS ? 24 : target == NEXT ? w - 120 : target == SHUFFLE ? w - 72 : w - 24;
            r.press(t, cx, y, centreX, rowTop() + 24, 48 * 0.3f, 20, false);
        }
        held = target;
    }

    private void letGo(Player p, long t) {
        if (held >= 0) p.touch[held].release(t);
        held = -1;
    }

    /** A tap at (x, y) in dp inside the card area. */
    private void tap(float x, float y) {
        int current = Math.round(scroll);
        float[] g = layoutOf(current);
        float cx = x - g[0], w = g[1];
        if (x < g[2] || x > g[2] + g[3]) {      // the neighbour peeking in
            slideTo(1 - current);
            return;
        }
        Player p = players[current];
        int target = hit(cx, y, w);
        long t = now();
        if (target >= 0) startRipple(p, target, w, t);
        if (target == PLAY) {
            p.playing = !p.playing;
            if (p.playing) players[1 - current].playing = false;   // one at a time
            p.bounceAt = t;
            startIcon(p);
            p.presses.press(t);
        } else if (target >= 0) {
            if (target == REPEAT) p.repeat = (p.repeat + 1) % 3;
            else if (target == SHUFFLE) p.shuffle = !p.shuffle;
            else p.position = 0;
            p.presses.press(t);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && fadeH > 0 && e.getY() > getHeight() - fadeH) return false;   // the list below shows through the fade
        try {
            touch(e);
        } catch (Throwable t) {
            fail(t);
        }
        invalidate();
        return true;
    }

    private void touch(MotionEvent e) {
        float x = (e.getX() - margin) / d, y = e.getY() / d - CARD_TOP;
        if (velocity != null) velocity.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (settle != null) settle.cancel();
                downX = e.getX();
                downY = e.getY();
                dragStart = scroll;
                swiping = moved = false;
                velocity = VelocityTracker.obtain();
                velocity.addMovement(e);
                int current = Math.round(scroll);
                Player p = players[current];
                float cx = x - cardX(current), w = cardWidth(current);
                if (scroll == current && y >= rowTop() && cx >= seekStart(p) && cx <= seekEnd(w)) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    seek(p, cx);             // before the time label moves the bar
                    scrubbing = true;
                } else if (scroll == current) {
                    int target = hit(cx, y, w);
                    if (target >= 0) press(p, target, cx, y, w, now());
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (scrubbing) {
                    int current = Math.round(scroll);
                    seek(players[current], x - cardX(current));
                    break;
                }
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                    moved = true;
                    letGo(players[Math.round(scroll)], now());
                }
                if (!swiping && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                    swiping = true;
                    downX = e.getX();
                    dx = 0;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (swiping) {
                    scroll = Math.max(0, Math.min(1, dragStart - dx / (pageStep() * d)));
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                letGo(players[Math.round(scroll)], now());
                if (scrubbing) {
                    scrubbing = false;
                } else if (swiping) {
                    velocity.computeCurrentVelocity(1000);
                    float vx = velocity.getXVelocity() / d;
                    slideTo(up && vx < -300 ? 1 : up && vx > 300 ? 0 : Math.round(scroll));
                } else {
                    if (up && !moved && scroll == Math.round(scroll)) tap(x, y);
                    else slideTo(Math.round(scroll));
                }
                swiping = false;
                if (velocity != null) velocity.recycle();
                velocity = null;
                break;
            }
            default:
                break;
        }
    }
}
