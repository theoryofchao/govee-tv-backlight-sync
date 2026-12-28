package local.glowsync;

/**
 * Notices when the TV can't copy the screen fast enough, which also makes the video itself stutter.
 *
 * Moving video normally arrives 24 or more times a second. When the TV is struggling, clearly different
 * pictures arrive a few times a second instead. Pictures that didn't change never count as slow: a still menu
 * is also repeated only now and then. But they do show that pictures keep coming, as in anime, which often
 * holds one drawing for several pictures.
 */
final class Slowness {
    private static final int GAPS = 8, ENOUGH = 6, LONG_MS = 150, PAUSE_MS = 1500;
    private static final double CHANGED = .3;  // average difference per colour value, 0-255
    private final boolean[] slow = new boolean[GAPS];
    private byte[] last;
    private long lastMs;
    private int count, same;

    /** Takes each picture as it arrives. True while the TV can't keep up. */
    boolean add(long ms, byte[] rgb) {
        if (last != null) {
            long sum = 0;
            for (int i = 0; i < rgb.length; i++) sum += Math.abs((rgb[i] & 255) - (last[i] & 255));
            if (sum <= CHANGED * rgb.length) {
                same++;
                return busy();
            }
            if (ms - lastMs > PAUSE_MS) count = 0;  // a new scene after a still one says nothing about speed
            else slow[count++ % GAPS] = (ms - lastMs) / (same + 1) >= LONG_MS;
        }
        last = rgb;
        same = 0;
        lastMs = ms;
        return busy();
    }

    private boolean busy() {
        if (count < GAPS) return false;
        int n = 0;
        for (boolean s : slow) if (s) n++;
        return n >= ENOUGH;
    }
}
