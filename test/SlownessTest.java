package local.glowsync;

public final class SlownessTest {
    private static byte[] picture(int value) {
        byte[] p = new byte[Picture.SIZE];
        java.util.Arrays.fill(p, (byte) value);
        return p;
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    /** Feeds `n` pictures, `gap` ms apart, and returns when it was first called slow, or -1. */
    private static long run(Slowness s, long from, int n, int gap, int step) {
        for (int i = 0; i < n; i++) if (s.add(from + (long) i * gap, picture(i * step % 200))) return (long) i * gap;
        return -1;
    }

    public static void main(String[] args) {
        check(run(new Slowness(), 0, 500, 42, 7) == -1, "24 a second is fine");
        check(run(new Slowness(), 0, 500, 100, 7) == -1, "10 a second is fine");
        long at = run(new Slowness(), 0, 50, 600, 7);
        check(at > 0 && at <= 5000, "a 4K stall is noticed within 5 s, was " + at);
        check(run(new Slowness(), 0, 50, 300, 7) <= 3000, "3 a second is noticed");
        check(run(new Slowness(), 0, 200, 500, 0) == -1, "a still menu is fine");
        check(run(new Slowness(), 0, 50, 5000, 7) == -1, "a slide show is fine");

        Slowness repeats = new Slowness();  // the encoder repeats a picture while it waits for the next
        boolean found = false;
        for (int i = 0; i < 12; i++) {
            found |= repeats.add(i * 650, picture(i * 9));
            found |= repeats.add(i * 650 + 500, picture(i * 9));
        }
        check(found, "repeats in between don't hide a stall");

        for (int hold = 2; hold <= 12; hold++) {
            Slowness anime = new Slowness();  // 24 pictures a second, but a new drawing only every few
            for (int i = 0; i < 600; i++)
                check(!anime.add(i * 1000L / 24, picture(i / hold * 9 % 200)), "anime is fine, hold " + hold);
        }

        Slowness keys = new Slowness();  // someone moving through a menu: short animations with pauses between
        for (int press = 0; press < 20; press++) for (int i = 0; i < 5; i++)
            check(!keys.add(press * 700 + i * 33, picture((press * 5 + i) * 7 % 200)), "menu animations are fine");

        Slowness recovers = new Slowness();
        run(recovers, 0, 20, 600, 7);
        run(recovers, 12000, 10, 42, 7);
        check(!recovers.add(12500, picture(190)), "it recovers when pictures speed up");
        System.out.println("Slowness tests passed");
    }
}
