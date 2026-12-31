package local.glowsync;

import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** Runs on the PC during the build: published frames, plus a session with a simulated controller. */
public final class ProtocolTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] args) throws Exception {
        int[][] ramp = {{0x93, 0xe2, 0x44}, {0x81, 0xe9, 0x70}, {0x6f, 0xf0, 0x9d}, {0x5d, 0xf7, 0xc9}};
        check(Arrays.equals(Arrays.copyOf(Protocol.paint(ramp)[0], 17),
                Protocol.hex("330515040193e24481e9706ff09d5df7c9")), "paint frame");
        check(Protocol.paint(new int[14][3]).length == 4, "14 segments take 4 frames");

        Protocol app = new Protocol();
        byte[] hello = app.hello();
        check(hello.length == 40, "hello length");
        byte[] appIv = Protocol.gcm(Cipher.DECRYPT_MODE, Protocol.HANDSHAKE_KEY, Arrays.copyOfRange(hello, 3, 15),
                Arrays.copyOf(hello, 16), Arrays.copyOfRange(hello, 16, 40));
        byte[] info = Protocol.join("H2A41".getBytes(), new byte[] {1, 2, 3, 4, 5, 6});
        byte[] stripIv = {9, 8, 7, 6, 5, 4, 3, 2};
        byte[] head = Protocol.join(new byte[] {(byte) 0xE7, 0x11, 0}, new byte[12]);
        app.welcome(Protocol.join(head, Protocol.gcm(Cipher.ENCRYPT_MODE, Protocol.HANDSHAKE_KEY, new byte[12], head,
                Protocol.join(stripIv, info))));
        Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
        ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Protocol.DEVICE_KEY, "AES"));
        byte[] key = ecb.doFinal(Arrays.copyOf(info, 16));

        byte[] query = Protocol.frame(0xAA, 1), sent = app.seal(query), count = Arrays.copyOf(sent, 4);
        check(sent.length == 40 && count[3] == 2, "first message is number 2");
        check(Arrays.equals(query, Protocol.gcm(Cipher.DECRYPT_MODE, key, Protocol.join(appIv, count), count,
                Arrays.copyOfRange(sent, 4, 40))), "strip can read the app");
        byte[] one = {0, 0, 0, 1};
        check(Arrays.equals(query, app.open(Protocol.join(one, Protocol.gcm(Cipher.ENCRYPT_MODE, key,
                Protocol.join(stripIv, one), one, query)))), "app can read the strip");
        if (Protocol.percent("1") != 1 || Protocol.percent(" 37 ") != 37 || Protocol.percent("100") != 100) throw new AssertionError("percentages");
        for (String bad : new String[] {"", "0", "101", "-5", "7.5", "abc", "99999999999"})
            if (Protocol.percent(bad) != -1) throw new AssertionError("not a percentage: " + bad);
        System.out.println("Protocol tests passed");
    }
}
