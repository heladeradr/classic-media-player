package com.heladeradragon.hdsclassicmediaplayer;

/** Compose compiler $changed words: 3 bits per parameter, above one "force" bit. Pure Java. */
public final class ComposeBits {
    private ComposeBits() {}

    /**
     * If the caller vouched for the parameter at {@code shift} (so the callee will not call
     * composer.changed() for it), say "different" instead: the callee then re-runs, and its slot
     * table layout stays the same. A zero group is left as it is.
     */
    public static int different(int changed, int shift) {
        if ((changed & (3 << shift)) == 0) return changed;
        return (changed & ~(7 << shift)) | (2 << shift);
    }
}
