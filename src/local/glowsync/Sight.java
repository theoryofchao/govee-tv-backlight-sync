package local.glowsync;

/**
 * Decides whether there's a picture to follow, or whether the camera should have the lights.
 * Slow on purpose, so fades and volume bars don't flip it. No Android code.
 *
 * HDMI inputs come out black, but the TV may draw something small on top: an input name, a game mode badge
 * or the recording icon. So a nearly black picture also counts as nothing to follow, after a longer wait
 * because a film can be that dark for a while too.
 */
final class Sight {
    static final int BLACK_MS = 8000;   // all black this long: hand over to the camera
    static final int SPARSE_MS = 20000; // nearly all black this long: the same
    static final int LIT_MS = 4000;     // picture this long: take over again (ignores volume bars)
    private static final double ENOUGH = .05;  // share of the picture that must be lit to count as one

    private long blackSince, sparseSince, litSince;
    private boolean visible;
    private int peak = -1;
    private double lit;

    /** Nothing has been seen yet, which counts as black until a picture arrives. */
    Sight(long now) { blackSince = sparseSince = now; litSince = -1; }

    /** Takes the latest picture, or null if there is none yet. True if there's a picture to follow. */
    boolean look(byte[] rgb, long now) {
        if (rgb != null) {
            peak = Picture.peak(rgb);
            lit = Picture.lit(rgb);
            if (peak >= 12) blackSince = -1; else if (blackSince < 0) blackSince = now;
            if (lit >= ENOUGH) {
                sparseSince = -1;
                if (litSince < 0) litSince = now;
            } else {
                litSince = -1;
                if (sparseSince < 0) sparseSince = now;
            }
        }
        if (blank(now)) visible = false;
        else if (litSince >= 0 && now - litSince >= LIT_MS) visible = true;
        return visible;
    }

    boolean visible() { return visible; }

    /** True once the camera should have the lights. */
    boolean blank(long now) {
        return blackSince >= 0 && now - blackSince >= BLACK_MS || sparseSince >= 0 && now - sparseSince >= SPARSE_MS;
    }

    /** For the log: what the TV lets the app see, in numbers only. */
    @Override public String toString() {
        return peak < 0 ? "no picture yet" : String.format(java.util.Locale.US, "brightest %d, %.1f%% lit", peak, lit * 100);
    }
}
