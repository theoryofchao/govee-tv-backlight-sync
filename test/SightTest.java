package local.glowsync;

public final class SightTest {
    /** A black picture with `cells` of its 2304 cells at `value`. */
    private static byte[] picture(int cells, int value) {
        byte[] p = new byte[Picture.SIZE];
        java.util.Arrays.fill(p, 0, cells * 3, (byte) value);
        return p;
    }
    private static final byte[] MENU = picture(2304, 120), BLACK = picture(0, 0), BADGE = picture(12, 200), BANNER = picture(400, 200);
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private long now = 1000;
    private final Sight sight = new Sight(now);

    /** Shows a picture and returns the ms until the camera should take over, or -1. */
    private long show(byte[] rgb, int ms) {
        long from = now, found = -1;
        for (; now < from + ms; now += 200) {
            sight.look(rgb, now);
            if (found < 0 && sight.blank(now)) found = now - from;
        }
        return found;
    }

    public static void main(String[] args) {
        SightTest t = new SightTest();
        check(t.show(MENU, 10000) == -1 && t.sight.visible(), "a menu is followed");
        check(t.show(BLACK, 5000) == -1 && t.sight.visible(), "a fade changes nothing");
        t.show(MENU, 1000);
        check(t.show(BLACK, 30000) == Sight.BLACK_MS && !t.sight.visible(), "a black HDMI input goes to the camera");
        check(t.show(BANNER, 3000) == 0 || !t.sight.visible(), "a volume bar doesn't take over");
        t.show(BLACK, 30000);
        t.show(MENU, 5000);
        check(t.sight.visible(), "back to an app: followed again");

        check(t.show(BADGE, 60000) == Sight.SPARSE_MS && !t.sight.visible(), "an HDMI input with a badge goes to the camera");

        t = new SightTest();
        check(t.show(BADGE, 60000) == Sight.SPARSE_MS, "started on an HDMI input with a badge");
        t = new SightTest();
        check(t.show(null, 60000) == Sight.BLACK_MS, "no picture at all");

        t = new SightTest();
        t.show(MENU, 10000);
        t.show(BANNER, 5000);  // the input name, shown for a moment
        check(t.show(BADGE, 3000) == -1 && t.show(BLACK, 30000) == Sight.BLACK_MS, "input name, badge, then black");

        t = new SightTest();
        t.show(MENU, 10000);
        for (int i = 0; i < 20; i++)
            check(t.show(BADGE, 10000) == -1 && t.show(MENU, 1000) == -1, "short dark scenes stay with the app");
        System.out.println("Sight tests passed");
    }
}
