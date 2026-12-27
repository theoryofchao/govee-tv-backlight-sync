package local.glowsync;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Turns small RGB pictures into segment colours. Port of plex_sync.py; no Android code. */
final class Picture {
    static final int WIDTH = 64, HEIGHT = 36, ROW = WIDTH * 3, SIZE = ROW * HEIGHT;
    private static final double ASPECT = 16 / 9.0, DEPTH = 0.2;

    private final int count;
    private final Map<Integer, int[][]> zones = new HashMap<>();
    /** Up to 2.9:1 films, and up to upright phone video. */
    final Bars topBars = new Bars(HEIGHT / 4), sideBars = new Bars(22);
    private static final int HUES = 24;
    private static final double[] LINEAR = new double[256];
    static { for (int i = 0; i < 256; i++) LINEAR[i] = Math.pow(i / 255.0, 2.2); }

    private double[][] smooth, target, votes;
    private int lastLook = -1;
    private long lastTime;

    Picture(int count) { this.count = count; }

    /**
     * Finds black bars along one direction. Bars are only learned from clear evidence: solid black
     * on both sides, ending in a broad lit edge at the same depth, seen for a while. Dark scenes
     * prove nothing, so they change nothing. Picture inside a supposed bar shrinks it at once.
     * Something small in one bar (subtitles, a clock) doesn't count as picture.
     */
    static final class Bars {
        private final int limit;
        private int shrink, shrinkTo, grow, growTo = Integer.MAX_VALUE;
        private boolean known;
        int size;

        Bars(int limit) { this.limit = limit; }

        /** lit: for each row (or column), the share of its pixels that aren't black. */
        void look(double[] lit) {
            int edge = -1, reach = Integer.MAX_VALUE;
            for (int n = 0; n <= limit; n++) {
                double a = lit[n], b = lit[lit.length - 1 - n];
                if (Math.min(a, b) >= .4) edge = n;
                if (Math.min(a, b) > .02 || Math.max(a, b) >= .5) { reach = n; break; }
            }
            if (reach < size) {
                shrinkTo = shrink == 0 ? reach : Math.max(shrinkTo, reach);
                if (++shrink >= 8) { size = shrinkTo; shrink = 0; }
            } else {
                shrink = 0;
            }
            if (edge == size) known = true;
            if (edge > size) {
                growTo = Math.min(growTo, edge);
                if (++grow >= (known ? 90 : 15)) {  // about 3 s of pictures, or half a second the first time
                    size = growTo;
                    known = true;
                    grow = 0;
                    growTo = Integer.MAX_VALUE;
                }
            } else if (reach != Integer.MAX_VALUE && reach < growTo) {
                grow = 0;
                growTo = Integer.MAX_VALUE;
            }
        }
    }

    private static final int BLACK = 20;
    private static int max(byte[] rgb, int at) {
        return Math.max(rgb[at] & 255, Math.max(rgb[at + 1] & 255, rgb[at + 2] & 255));
    }

    /** Brightest value in the picture, 0-255. */
    static int peak(byte[] rgb) {
        int peak = 0;
        for (byte b : rgb) peak = Math.max(peak, b & 255);
        return peak;
    }
    /** Share of the picture that isn't black. */
    static double lit(byte[] rgb) {
        int n = 0;
        for (int at = 0; at < SIZE; at += 3) if (max(rgb, at) > BLACK) n++;
        return n * 3.0 / SIZE;
    }

    void findBars(byte[] rgb) {
        double[] rows = new double[HEIGHT], columns = new double[WIDTH];
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++)
            if (max(rgb, y * ROW + x * 3) > BLACK) rows[y] += 1.0 / WIDTH;
        topBars.look(rows);
        int top = topBars.size, tall = HEIGHT - 2 * top;
        for (int y = top; y < HEIGHT - top; y++) for (int x = 0; x < WIDTH; x++)
            if (max(rgb, y * ROW + x * 3) > BLACK) columns[x] += 1.0 / tall;
        sideBars.look(columns);
    }

    /** Pixel offsets per segment. The strip starts bottom left and runs clockwise (checked by photo). */
    private int[][] zones(int top, int side) {
        int[][] known = zones.get(top * WIDTH + side);
        if (known != null) return known;
        int rows = HEIGHT - 2 * top, columns = WIDTH - 2 * side;
        int[][] found = new int[count][SIZE / 3];
        int[] used = new int[count];
        for (int y = 0; y < rows; y++) for (int x = 0; x < columns; x++) {
            double u = (x + .5) / columns * ASPECT, v = (y + .5) / rows;
            double depth = u, at = 1 - v;                                                      // left, going up
            if (v < depth) { depth = v; at = 1 + u; }                                          // top
            if (ASPECT - u < depth) { depth = ASPECT - u; at = 1 + ASPECT + v; }                // right, going down
            if (1 - v < depth) { depth = 1 - v; at = 2 + ASPECT + ASPECT - u; }                 // bottom
            if (depth >= DEPTH) continue;
            int segment = (int) (at / (2 * (ASPECT + 1)) * count);
            found[segment][used[segment]++] = (y + top) * ROW + (x + side) * 3;
        }
        for (int i = 0; i < count; i++) found[i] = Arrays.copyOf(found[i], used[i]);
        zones.put(top * WIDTH + side, found);
        return found;
    }

    /** Zone average, pushed away from grey, then dark colours lifted the most. Near-black stays black. */
    double[][] colors(byte[] rgb, int top, int side) {
        double[][] out = new double[count][3];
        for (int s = 0; s < count; s++) {
            int[] zone = zones(top, side)[s];
            for (int at : zone) for (int c = 0; c < 3; c++) out[s][c] += (rgb[at + c] & 255) / (double) zone.length;
            finish(out[s], 1.4);
        }
        return out;
    }

    private static void finish(double[] rgb, double boost) {
        double grey = (rgb[0] + rgb[1] + rgb[2]) / 3, top = 0;
        for (int c = 0; c < 3; c++) {
            rgb[c] = Math.min(255, Math.max(0, grey + (rgb[c] - grey) * boost));
            top = Math.max(top, rgb[c]);
        }
        double gain = top < 5 ? 0 : Math.sqrt(top / 255) * 255 / top;
        for (int c = 0; c < 3; c++) rgb[c] *= gain;
    }

    /** 0..HUES around the colour wheel. */
    private static double hue(int r, int g, int b, int max, int chroma) {
        double h = max == r ? (g - b) / (double) chroma : max == g ? 2 + (b - r) / (double) chroma : 4 + (r - g) / (double) chroma;
        return (h + 6) % 6 * HUES / 6;
    }

    /**
     * The strongest colour in each zone wins, instead of everything being mixed together.
     * Pixels vote for their hue by how colourful they are; pixels near the winning hue then count
     * most. Greys and whites keep a small say, so a red dot in snow doesn't turn the wall red.
     */
    double[][] vivid(byte[] rgb, int top, int side, double boost) {
        if (votes == null) votes = new double[count][HUES];
        double[][] out = new double[count][3];
        for (int s = 0; s < count; s++) {
            int[] zone = zones(top, side)[s];
            double[] fresh = new double[HUES], weight = new double[zone.length], hue = new double[zone.length];
            for (int i = 0; i < zone.length; i++) {
                int r = rgb[zone[i]] & 255, g = rgb[zone[i] + 1] & 255, b = rgb[zone[i] + 2] & 255;
                int max = Math.max(r, Math.max(g, b)), chroma = max - Math.min(r, Math.min(g, b));
                if (chroma == 0) continue;
                hue[i] = hue(r, g, b, max, chroma);
                weight[i] = Math.pow(chroma / 255.0, 1.5);
                fresh[(int) hue[i] % HUES] += weight[i] / zone.length;
            }
            // Remember votes for a moment, so two equally strong colours don't flicker back and forth.
            for (int h = 0; h < HUES; h++) votes[s][h] = .75 * votes[s][h] + .25 * fresh[h];
            int best = 0;
            double most = -1;
            for (int h = 0; h < HUES; h++) {
                double sum = votes[s][h] + votes[s][(h + 1) % HUES] + votes[s][(h + HUES - 1) % HUES]
                        + .5 * (votes[s][(h + 2) % HUES] + votes[s][(h + HUES - 2) % HUES]);
                if (sum > most) { most = sum; best = h; }
            }
            double total = 0;
            for (int i = 0; i < zone.length; i++) {
                double away = Math.abs(hue[i] - best - .5);
                away = Math.min(away, HUES - away) / HUES;
                int max = max(rgb, zone[i]);
                double w = weight[i] * Math.max(.1, 1 - 5 * away) + .06 * (.3 + .7 * max / 255);
                total += w;
                for (int c = 0; c < 3; c++) out[s][c] += w * LINEAR[rgb[zone[i] + c] & 255];
            }
            for (int c = 0; c < 3; c++) out[s][c] = 255 * Math.pow(out[s][c] / total, 1 / 2.2);
            finish(out[s], boost);
        }
        return out;
    }

    /** look: 0 natural (plain average), 1 vivid, 2 extra vivid. */
    int[][] next(byte[] rgb, int look, long now, boolean fresh) {
        if (fresh || target == null || look != lastLook) {
            findBars(rgb);
            int top = topBars.size, side = sideBars.size;
            target = look == 0 ? colors(rgb, top, side) : vivid(rgb, top, side, look == 1 ? 1.8 : 2.6);
            lastLook = look;
        }
        if (smooth == null) smooth = target;
        double[][] eased = new double[count][3];
        int[][] out = new int[count][3];
        for (int s = 0; s < count; s++) {
            double jump = 0;
            for (int c = 0; c < 3; c++) jump = Math.max(jump, Math.abs(target[s][c] - smooth[s][c]));
            // Big changes (a cut, an explosion) follow fast; small ones ease in, so fine movement doesn't shimmer.
            double settle = 120 - 85 * Math.min(1, jump / 60), step = 1 - Math.exp(-(now - lastTime) / settle);
            for (int c = 0; c < 3; c++) {
                eased[s][c] = smooth[s][c] + (target[s][c] - smooth[s][c]) * step;
                out[s][c] = (int) Math.round(eased[s][c]);
            }
        }
        smooth = eased;
        lastTime = now;
        return out;
    }
}
