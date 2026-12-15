package com.heladeradragon.hdsclassicmediaplayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Material 3's carousel layout maths, ported from androidx.compose.material3.carousel (Keylines,
 * KeylineList, Strategy, Arrangement, KeylineSnapPosition and the Modifier.carouselItem placement),
 * which is what the real media player's HorizontalCenteredHeroCarousel runs. Lengths are dp (the real
 * code works in px, the maths is linear in it). Pure Java.
 *
 * Scope: the media player's two modes with itemSpacing as the caller passes it and NO content padding:
 *   peek     small items 48dp (min = max), cards [anchor | large | small | anchor], 8dp spacing
 *   full     one large item as wide as the carousel, [anchor | large | anchor], 16dp spacing
 * (a carousel of fewer than three items is left aligned, which is why there is no centred list here.)
 */
public final class CarouselMath {
    private CarouselMath() { }

    /** CarouselDefaults.AnchorSize. */
    public static final float ANCHOR = 10f;
    /** The media player's small item width (minSmallItemWidth = maxSmallItemWidth = 48dp). */
    public static final float SMALL = 48f;

    static final class Keyline {
        final float size, offset, unadjustedOffset, cutoff;
        final boolean focal, anchor, pivot;

        Keyline(float size, float offset, float unadjustedOffset, boolean focal, boolean anchor, boolean pivot, float cutoff) {
            this.size = size;
            this.offset = offset;
            this.unadjustedOffset = unadjustedOffset;
            this.focal = focal;
            this.anchor = anchor;
            this.pivot = pivot;
            this.cutoff = cutoff;
        }
    }

    static final class KeylineList {
        final List<Keyline> k;
        final int pivotIndex, firstNonAnchorIndex, lastNonAnchorIndex, firstFocalIndex, lastFocalIndex;

        KeylineList(List<Keyline> keylines) {
            k = keylines;
            int pivot = -1, firstNon = -1, lastNon = -1, firstFocal = -1, lastFocal = -1;
            for (int i = 0; i < keylines.size(); i++) {
                Keyline x = keylines.get(i);
                if (x.pivot && pivot < 0) pivot = i;
                if (!x.anchor) {
                    if (firstNon < 0) firstNon = i;
                    lastNon = i;
                }
                if (x.focal) {
                    if (firstFocal < 0) firstFocal = i;
                    lastFocal = i;
                }
            }
            pivotIndex = pivot;
            firstNonAnchorIndex = firstNon;
            lastNonAnchorIndex = lastNon;
            firstFocalIndex = firstFocal;
            lastFocalIndex = lastFocal;
        }

        int size() {
            return k.size();
        }

        Keyline get(int i) {
            return k.get(i);
        }

        Keyline first() {
            return k.get(0);
        }

        Keyline last() {
            return k.get(k.size() - 1);
        }

        Keyline pivot() {
            return k.get(pivotIndex);
        }

        Keyline firstFocal() {
            return k.get(firstFocalIndex);
        }

        Keyline lastFocal() {
            return k.get(lastFocalIndex);
        }

        int focalCount() {
            return lastFocalIndex - firstFocalIndex + 1;
        }

        boolean isFirstFocalItemAtStartOfContainer() {
            Keyline f = firstFocal();
            return f.offset - f.size / 2 >= 0 && firstFocalIndex == firstNonAnchorIndex;
        }

        boolean isLastFocalItemAtEndOfContainer(float mainAxis) {
            Keyline f = lastFocal();
            return f.offset + f.size / 2 <= mainAxis && lastFocalIndex == lastNonAnchorIndex;
        }

        int firstIndexAfterFocalRangeWithSize(float size) {
            for (int i = lastFocalIndex; i <= k.size() - 1; i++) if (k.get(i).size == size) return i;
            return k.size() - 1;
        }

        int lastIndexBeforeFocalRangeWithSize(float size) {
            for (int i = firstFocalIndex - 1; i >= 0; i--) if (k.get(i).size == size) return i;
            return 0;
        }

        Keyline before(float unadjusted) {
            for (int i = k.size() - 1; i >= 0; i--) if (k.get(i).unadjustedOffset < unadjusted) return k.get(i);
            return first();
        }

        Keyline after(float unadjusted) {
            for (Keyline x : k) if (x.unadjustedOffset >= unadjusted) return x;
            return last();
        }
    }

    // ---- KeylineListScopeImpl.createKeylinesWithPivot ----------------------------------------------

    private static boolean cutoffLeft(float size, float offset) {
        return offset - size / 2 < 0f && offset + size / 2 > 0f;
    }

    private static boolean cutoffRight(float size, float offset, float mainAxis) {
        return offset - size / 2 < mainAxis && offset + size / 2 > mainAxis;
    }

    /** keylineListOf(mainAxis, spacing, pivotIndex, pivotOffset) { add(size, anchor)... } (pivotIndex &lt; 0: Start aligned). */
    static KeylineList build(float mainAxis, float spacing, int pivotIndexArg, float pivotOffsetArg, float[] sizes, boolean[] anchors) {
        int firstFocal = -1;
        float focalSize = 0f;
        for (int i = 0; i < sizes.length; i++) {
            if (!anchors[i] && sizes[i] > focalSize) {
                firstFocal = i;
                focalSize = sizes[i];
            }
        }
        int lastFocal = firstFocal;
        if (firstFocal >= 0) {
            while (lastFocal < sizes.length - 1 && sizes[lastFocal + 1] == focalSize) lastFocal++;
        }
        int pivotIndex = pivotIndexArg;
        float pivotOffset = pivotOffsetArg;
        if (pivotIndex < 0) {   // CarouselAlignment.Start
            pivotIndex = firstFocal;
            pivotOffset = focalSize / 2;
        }
        List<Keyline> out = new ArrayList<>();
        if (sizes.length == 0 || pivotIndex < 0 || pivotIndex >= sizes.length) return new KeylineList(out);

        float pivotSize = sizes[pivotIndex];
        float pivotCutoff = cutoffLeft(pivotSize, pivotOffset) ? pivotOffset - pivotSize / 2
                : cutoffRight(pivotSize, pivotOffset, mainAxis) ? (pivotOffset + pivotSize / 2) - mainAxis : 0f;
        out.add(new Keyline(pivotSize, pivotOffset, pivotOffset, pivotIndex >= firstFocal && pivotIndex <= lastFocal,
                anchors[pivotIndex], true, pivotCutoff));

        float offset = pivotOffset - focalSize / 2 - spacing;
        float unadjusted = pivotOffset - focalSize / 2 - spacing;
        for (int i = pivotIndex - 1; i >= 0; i--) {
            float size = sizes[i];
            float tmpOffset = offset - size / 2;
            float tmpUnadjusted = unadjusted - focalSize / 2;
            float cutoff = cutoffLeft(size, tmpOffset) ? Math.abs(tmpOffset - size / 2) : 0f;
            out.add(0, new Keyline(size, tmpOffset, tmpUnadjusted, i >= firstFocal && i <= lastFocal, anchors[i], false, cutoff));
            offset -= size + spacing;
            unadjusted -= focalSize + spacing;
        }
        offset = pivotOffset + focalSize / 2 + spacing;
        unadjusted = pivotOffset + focalSize / 2 + spacing;
        for (int i = pivotIndex + 1; i < sizes.length; i++) {
            float size = sizes[i];
            float tmpOffset = offset + size / 2;
            float tmpUnadjusted = unadjusted + focalSize / 2;
            float cutoff = cutoffRight(size, tmpOffset, mainAxis) ? (tmpOffset + size / 2) - mainAxis : 0f;
            out.add(new Keyline(size, tmpOffset, tmpUnadjusted, i >= firstFocal && i <= lastFocal, anchors[i], false, cutoff));
            offset += size + spacing;
            unadjusted += focalSize + spacing;
        }
        return new KeylineList(out);
    }

    /** heroKeylineList for the media carousel (left aligned, one large item, optionally one small one). */
    static KeylineList hero(float mainAxis, float spacing, boolean fullWidth) {
        if (fullWidth) {
            return build(mainAxis, spacing, -1, 0f, new float[] {ANCHOR, mainAxis, ANCHOR}, new boolean[] {true, false, true});
        }
        // Arrangement.fit: 2 items, the small one 48dp, the large one gets the rest after the spacing
        float large = mainAxis - spacing - SMALL;
        return build(mainAxis, spacing, -1, 0f, new float[] {ANCHOR, large, SMALL, ANCHOR}, new boolean[] {true, false, false, true});
    }

    // ---- Strategy ------------------------------------------------------------------------------------

    public static final class Strategy {
        final KeylineList defaults;
        final List<KeylineList> start, end;
        final float available, spacing, startShift, endShift;
        final List<Float> startPoints, endPoints;
        /** itemMainAxisSize: the width of a card's content. */
        public final float itemSize;

        public Strategy(float available, float spacing, boolean fullWidth) {
            this.available = available;
            this.spacing = spacing;
            defaults = hero(available, spacing, fullWidth);
            start = startSteps(defaults, available, spacing);
            end = endSteps(defaults, available, spacing);
            startShift = start.isEmpty() ? 0f : Math.max(start.get(start.size() - 1).first().unadjustedOffset - start.get(0).first().unadjustedOffset, 0f);
            endShift = end.isEmpty() ? 0f : Math.max(end.get(0).last().unadjustedOffset - end.get(end.size() - 1).last().unadjustedOffset, 0f);
            startPoints = stepPoints(startShift, start, true);
            endPoints = stepPoints(endShift, end, false);
            itemSize = defaults.firstFocal().size;
        }

        float maxScroll(int count) {
            return Math.max(0f, itemSize * count + spacing * (count - 1) - available);
        }

        /** getSnapPositionOffset. */
        float snapOffset(int index, int count) {
            float offset = defaults.firstFocal().unadjustedOffset - itemSize / 2f;
            if (index <= start.size() - 1) {
                int step = clamp(start.size() - 1 - index, 0, start.size() - 1);
                offset = start.get(step).firstFocal().unadjustedOffset - itemSize / 2f;
            }
            int lastItem = count - 1;
            if (index >= lastItem - (end.size() - 1) && count > defaults.focalCount()) {
                int step = clamp(end.size() - 1 - (lastItem - index), 0, end.size() - 1);
                offset = end.get(step).lastFocal().unadjustedOffset - itemSize / 2f;
            }
            return offset;
        }

        /** The scroll offset at which page index is settled. */
        public float pageScroll(int index, int count) {
            return index * (itemSize + spacing) - snapOffset(index, count);
        }

        /** getKeylineListForScrollOffset (roundToNearestStep = false). */
        KeylineList keylines(float scrollOffset, float maxScrollOffset) {
            float positive = Math.max(0f, scrollOffset);
            float startShiftOffset = startShift;
            float endShiftOffset = Math.max(0f, maxScrollOffset - endShift);
            if (positive >= startShiftOffset && positive <= endShiftOffset) return defaults;
            float interpolation = lerp(1f, 0f, 0f, startShiftOffset, positive);
            List<Float> points = startPoints;
            List<KeylineList> steps = start;
            if (positive > endShiftOffset) {
                interpolation = lerp(0f, 1f, endShiftOffset, maxScrollOffset, positive);
                points = endPoints;
                steps = end;
                if (endShiftOffset < 0.01f && start.size() == 2 && end.size() == 2) {
                    List<KeylineList> both = new ArrayList<>();
                    both.add(start.get(start.size() - 1));
                    both.add(end.get(end.size() - 1));
                    steps = both;
                }
            }
            int from = 0, to = 0;
            float stepped = 0f;
            float lower = points.get(0);
            for (int i = 1; i < steps.size(); i++) {
                float upper = points.get(i);
                if (interpolation <= upper) {
                    from = i - 1;
                    to = i;
                    stepped = lerp(0f, 1f, lower, upper, interpolation);
                    break;
                }
                lower = upper;
            }
            return lerpList(steps.get(from), steps.get(to), stepped);
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Strategy.kt's lerp(outputMin, outputMax, inputMin, inputMax, value). */
    static float lerp(float outMin, float outMax, float inMin, float inMax, float value) {
        if (value <= inMin) return outMin;
        if (value >= inMax) return outMax;
        return mix(outMin, outMax, (value - inMin) / (inMax - inMin));
    }

    static KeylineList lerpList(KeylineList from, KeylineList to, float f) {
        List<Keyline> out = new ArrayList<>();
        for (int i = 0; i < from.size(); i++) {
            Keyline a = from.get(i), b = to.get(i);
            out.add(new Keyline(mix(a.size, b.size, f), mix(a.offset, b.offset, f), mix(a.unadjustedOffset, b.unadjustedOffset, f),
                    f < .5f ? a.focal : b.focal, f < .5f ? a.anchor : b.anchor, f < .5f ? a.pivot : b.pivot, mix(a.cutoff, b.cutoff, f)));
        }
        return new KeylineList(out);
    }

    private static KeylineList move(KeylineList from, int src, int dst, float mainAxis, float spacing) {
        int dir = src > dst ? 1 : -1;
        float delta = (from.get(src).size - from.get(src).cutoff + spacing) * dir;
        int newPivotIndex = from.pivotIndex + dir;
        float newPivotOffset = from.pivot().offset + delta;
        List<Keyline> moved = new ArrayList<>(from.k);
        Keyline x = moved.remove(src);
        moved.add(dst, x);
        float[] sizes = new float[moved.size()];
        boolean[] anchors = new boolean[moved.size()];
        for (int i = 0; i < sizes.length; i++) {
            sizes[i] = moved.get(i).size;
            anchors[i] = moved.get(i).anchor;
        }
        return build(mainAxis, spacing, newPivotIndex, newPivotOffset, sizes, anchors);
    }

    /** getStartKeylineSteps with no content padding. */
    private static List<KeylineList> startSteps(KeylineList d, float mainAxis, float spacing) {
        List<KeylineList> steps = new ArrayList<>();
        if (d.size() == 0) return steps;
        steps.add(d);
        if (d.isFirstFocalItemAtStartOfContainer()) return steps;
        int startIndex = d.firstNonAnchorIndex;
        int n = d.firstFocalIndex - startIndex;
        if (n <= 0 && d.firstFocal().cutoff > 0) {
            steps.add(move(d, 0, 0, mainAxis, spacing));
            return steps;
        }
        for (int i = 0; i < n; i++) {
            KeylineList prev = steps.get(steps.size() - 1);
            int originalItemIndex = startIndex + i;
            int dst = d.size() - 1;
            if (originalItemIndex > 0) {
                float neighbourSize = d.get(originalItemIndex - 1).size;
                dst = prev.firstIndexAfterFocalRangeWithSize(neighbourSize) - 1;
            }
            steps.add(move(prev, d.firstNonAnchorIndex, dst, mainAxis, spacing));
        }
        return steps;
    }

    /** getEndKeylineSteps with no content padding. */
    private static List<KeylineList> endSteps(KeylineList d, float mainAxis, float spacing) {
        List<KeylineList> steps = new ArrayList<>();
        if (d.size() == 0) return steps;
        steps.add(d);
        if (d.isLastFocalItemAtEndOfContainer(mainAxis)) return steps;
        int startIndex = d.lastFocalIndex;
        int endIndex = d.lastNonAnchorIndex;
        int n = endIndex - startIndex;
        if (n <= 0 && d.lastFocal().cutoff > 0) {
            steps.add(move(d, 0, 0, mainAxis, spacing));
            return steps;
        }
        for (int i = 0; i < n; i++) {
            KeylineList prev = steps.get(steps.size() - 1);
            int originalItemIndex = endIndex - i;
            int dst = 0;
            if (originalItemIndex < d.size() - 1) {
                float neighbourSize = d.get(originalItemIndex + 1).size;
                dst = prev.lastIndexBeforeFocalRangeWithSize(neighbourSize) + 1;
            }
            steps.add(move(prev, d.lastNonAnchorIndex, dst, mainAxis, spacing));
        }
        return steps;
    }

    private static List<Float> stepPoints(float totalShift, List<KeylineList> steps, boolean shiftingLeft) {
        List<Float> points = new ArrayList<>();
        points.add(0f);
        if (totalShift == 0f || steps.isEmpty()) return points;
        for (int i = 1; i < steps.size(); i++) {
            KeylineList prev = steps.get(i - 1), curr = steps.get(i);
            float shifted = shiftingLeft
                    ? curr.first().unadjustedOffset - prev.first().unadjustedOffset
                    : prev.last().unadjustedOffset - curr.last().unadjustedOffset;
            float pct = shifted / totalShift;
            points.add(i == steps.size() - 1 ? 1f : points.get(i - 1) + pct);
        }
        return points;
    }

    // ---- Modifier.carouselItem -----------------------------------------------------------------------

    /** Where an item ends up: the centre of its (fixed width) content and the width of the mask over it. */
    public static final class Placement {
        public final float centre, mask;

        Placement(float centre, float mask) {
            this.centre = centre;
            this.mask = mask;
        }
    }

    /** The placement of item index of count, at carousel scroll offset scroll (px of finger travel). */
    public static Placement place(Strategy s, int index, int count, float scroll) {
        float max = s.maxScroll(count);
        KeylineList list = s.keylines(scroll, max);
        float unadjustedCenter = index * (s.itemSize + s.spacing) + s.itemSize / 2f - scroll;
        Keyline before = list.before(unadjustedCenter);
        Keyline after = list.after(unadjustedCenter);
        float progress = before == after ? 1f : (unadjustedCenter - before.unadjustedOffset) / (after.unadjustedOffset - before.unadjustedOffset);
        float size = mix(before.size, after.size, progress);
        float offset = mix(before.offset, after.offset, progress);
        float unadjusted = mix(before.unadjustedOffset, after.unadjustedOffset, progress);
        float centre = offset;
        if (before == after) centre += (unadjustedCenter - unadjusted) / size;   // out of the keylines' bounds
        return new Placement(centre, size);
    }
}