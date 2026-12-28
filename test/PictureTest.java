package local.glowsync;

/** Runs on the PC. */
public final class PictureTest {
    public static void main(String[] args) throws Exception {
        double[][] spots = {{1, 0, .8}, {4, .2, 0}, {8, 1, .2}, {11, .78, 1}};  // from the photo
        for (int crop : new int[] {0, 4}) for (double[] spot : spots) {
            byte[] rgb = new byte[Picture.SIZE];
            int rows = Picture.HEIGHT - 2 * crop;
            for (int y = 0; y < rows; y++) for (int x = 0; x < Picture.WIDTH; x++)
                if (Math.abs((x + .5) / Picture.WIDTH - spot[1]) < .08 && Math.abs((y + .5) / rows - spot[2]) < .12)
                    for (int c = 0; c < 3; c++) rgb[(y + crop) * Picture.ROW + x * 3 + c] = (byte) 200;
            double[][] colors = new Picture(14).colors(rgb, crop, 0);
            int best = 0;
            for (int s = 1; s < 14; s++) if (colors[s][0] > colors[best][0]) best = s;
            if (best + 1 != (int) spot[0]) throw new AssertionError("segment " + (best + 1) + " lit, not " + (int) spot[0]);
        }
        // 60% blue, 25% orange, 15% grey: average is muddy, vivid must be clearly blue.
        double[] mixed = fill(p -> p % 20 < 12 ? new int[] {30, 60, 190} : p % 20 < 17 ? new int[] {220, 120, 40} : new int[] {90, 90, 90});
        check(mixed[2] > 240 && mixed[0] < mixed[2] * .35, "blue wins", mixed);
        // White with a few red pixels must stay light, not turn red. Grey and black stay neutral.
        double[] snow = fill(p -> p % 20 == 0 ? new int[] {220, 20, 20} : new int[] {235, 235, 235});
        check(snow[1] > 120, "snow stays light", snow);
        double[] grey = fill(p -> new int[] {120, 120, 120});
        check(Math.abs(grey[0] - grey[2]) < .01 && grey[0] > 100, "grey stays grey", grey);
        check(fill(p -> new int[3])[0] == 0, "black stays black", grey);
        // Match the synthetic Android codec check in SyncService.
        byte[] split = new byte[Picture.SIZE];
        for (int p = 0; p < split.length / 3; p++)
            split[p * 3 + (p % Picture.WIDTH < Picture.WIDTH / 2 ? 0 : 2)] = (byte) 200;
        for (int look = 0; look < 3; look++) {
            int[][] colors = new Picture(14).next(split, look, 0, true);
            if (colors[0][0] <= colors[0][2] || colors[7][2] <= colors[7][0])
                throw new AssertionError("red and blue halves, look " + look);
        }
        bars();
        speed();
        System.out.println("Picture tests passed");
    }

    static double[] fill(java.util.function.IntFunction<int[]> pixel) {
        byte[] rgb = new byte[Picture.SIZE];
        java.util.Random random = new java.util.Random(1);
        for (int p = 0; p < rgb.length / 3; p++) {
            int[] c = pixel.apply(random.nextInt(1000));
            for (int k = 0; k < 3; k++) rgb[p * 3 + k] = (byte) c[k];
        }
        return new Picture(14).vivid(rgb, 0, 0, 2.6)[4];
    }
    static void check(boolean ok, String what, double[] got) {
        if (!ok) throw new AssertionError(what + ": " + java.util.Arrays.toString(got));
    }

    static Picture show(Picture p, int frames, int top, int side, int value, java.util.function.IntBinaryOperator extra) {
        byte[] rgb = new byte[Picture.SIZE];
        for (int y = 0; y < Picture.HEIGHT; y++) for (int x = 0; x < Picture.WIDTH; x++) {
            boolean in = y >= top && y < Picture.HEIGHT - top && x >= side && x < Picture.WIDTH - side;
            int v = Math.max(in ? value : 0, extra.applyAsInt(x, y));
            for (int c = 0; c < 3; c++) rgb[y * Picture.ROW + x * 3 + c] = (byte) v;
        }
        for (int i = 0; i < frames; i++) p.findBars(rgb);
        return p;
    }
    static void expect(Picture p, int top, int side, String what) {
        if (p.topBars.size != top || p.sideBars.size != side)
            throw new AssertionError(what + ": " + p.topBars.size + " top, " + p.sideBars.size + " side");
    }

    static void bars() {
        java.util.function.IntBinaryOperator none = (x, y) -> 0;
        Picture p = show(new Picture(14), 20, 5, 0, 120, none);
        expect(p, 5, 0, "wide film found");
        expect(show(p, 500, 5, 0, 8, none), 5, 0, "long dark scene keeps the bars");
        expect(show(p, 500, 5, 0, 5, (x, y) -> x > 28 && x < 36 && y > 14 && y < 20 ? 250 : 0), 5, 0, "one lamp in the dark");
        expect(show(p, 200, 5, 0, 120, (x, y) -> y > 32 && y < 35 && x > 16 && x < 46 ? 255 : 0), 5, 0, "subtitles in the bar");
        expect(show(p, 200, 5, 0, 120, (x, y) -> y == 2 && x > 58 && x < 62 ? 255 : 0), 5, 0, "icon in the bar");
        expect(show(p, 9, 0, 0, 120, none), 0, 0, "full-height scene, right away");
        expect(show(p, 20, 5, 0, 120, none), 0, 0, "not sure yet");
        expect(show(p, 80, 5, 0, 120, none), 5, 0, "wide again after 3 s");
        expect(show(new Picture(14), 20, 0, 8, 120, none), 0, 8, "old 4:3 show");
        expect(show(new Picture(14), 200, 0, 0, 5, (x, y) -> x > 28 && x < 36 && y > 10 && y < 26 ? 250 : 0), 0, 0, "lamp only, no bars invented");
        expect(show(new Picture(14), 100, 0, 0, 0, none), 0, 0, "black screen");
    }

    /** A hard cut should be nearly done within 0.1 s; a slight change should take longer. */
    static void speed() {
        for (int[] step : new int[][] {{0, 200, 90, 101}, {100, 104, 0, 75}}) {
            Picture p = new Picture(14);
            byte[] before = new byte[Picture.SIZE], after = new byte[Picture.SIZE];
            java.util.Arrays.fill(before, (byte) step[0]);
            java.util.Arrays.fill(after, (byte) step[1]);
            double from = 0, got = 0;
            for (int t = 0; t <= 330; t += 33) from = p.next(before, 2, 1000 + t, true)[0][0];
            for (int t = 363; t <= 429; t += 33) got = p.next(after, 2, 1000 + t, true)[0][0];
            double to = got;
            for (int t = 462; t < 3000; t += 33) to = p.next(after, 2, 1000 + t, true)[0][0];
            double done = 100 * (got - from) / (to - from);
            if (done < step[2] || done > step[3]) throw new AssertionError("after 0.1 s: " + done + "% of " + from + " to " + to);
        }
    }
}
