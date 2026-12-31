package local.glowsync;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Govee V2 encryption and commands. Port of strip_v2.py; no Android code, so it runs on a PC too. */
final class Protocol {
    static final int STRIDE = 4;
    // Constants shipped in the Govee app, the same for every device. Not account secrets.
    static final byte[] HANDSHAKE_KEY = hex("FC03783C7C42CB83E202A1643648AFF6");
    static final byte[] DEVICE_KEY = hex("AE028B630BAE6ECC4BFF1B249E22F955");

    private final byte[] txIv = new byte[8];
    private byte[] rxIv, key;
    private int counter = 2;

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    /** 20 bytes: data, zero padding, XOR checksum. */
    static byte[] frame(int... data) {
        byte[] out = new byte[20];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) data[i];
            out[19] ^= out[i];
        }
        return out;
    }

    /** A brightness the strip takes, 1-100, from typed text. -1 if it isn't one. */
    static int percent(String text) {
        if (!text.trim().matches("[0-9]{1,3}")) return -1;
        int value = Integer.parseInt(text.trim());
        return value >= 1 && value <= 100 ? value : -1;
    }

    static byte[][] paint(int[][] colors) {
        byte[][] out = new byte[(colors.length + STRIDE - 1) / STRIDE][];
        for (int page = 0; page < out.length; page++) {
            int[] data = new int[17];
            data[0] = 0x33; data[1] = 5; data[2] = 0x15; data[3] = 4; data[4] = page + 1;
            for (int i = 0; i < STRIDE && page * STRIDE + i < colors.length; i++)
                System.arraycopy(colors[page * STRIDE + i], 0, data, 5 + 3 * i, 3);
            out[page] = frame(data);
        }
        return out;
    }

    static byte[] gcm(int mode, byte[] key, byte[] nonce, byte[] aad, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(aad);
        return cipher.doFinal(data);
    }

    static byte[] join(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    byte[] hello() throws GeneralSecurityException {
        SecureRandom random = new SecureRandom();
        random.nextBytes(txIv);
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        byte[] head = join(join(new byte[] {(byte) 0xE7, 0x11, 1}, nonce), new byte[] {16});
        return join(head, gcm(Cipher.ENCRYPT_MODE, HANDSHAKE_KEY, nonce, head, txIv));
    }

    void welcome(byte[] reply) throws GeneralSecurityException {
        if (reply.length < 34 || reply[0] != (byte) 0xE7 || reply[1] != 0x11 || reply[2] != 0)
            throw new GeneralSecurityException("handshake refused");
        byte[] plain = gcm(Cipher.DECRYPT_MODE, HANDSHAKE_KEY, Arrays.copyOfRange(reply, 3, 15),
                Arrays.copyOf(reply, 15), Arrays.copyOfRange(reply, 15, reply.length));
        if (!new String(plain, 8, 5).equals("H2A41")) throw new GeneralSecurityException("another model");
        rxIv = Arrays.copyOf(plain, 8);
        Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");  // one block only
        ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(DEVICE_KEY, "AES"));
        key = ecb.doFinal(Arrays.copyOf(Arrays.copyOfRange(plain, 8, 19), 16));
    }

    byte[] seal(byte[] plain) throws GeneralSecurityException {
        int n = counter++;
        byte[] count = {(byte) (n >> 24), (byte) (n >> 16), (byte) (n >> 8), (byte) n};
        return join(count, gcm(Cipher.ENCRYPT_MODE, key, join(txIv, count), count, plain));
    }

    byte[] open(byte[] data) throws GeneralSecurityException {
        byte[] count = Arrays.copyOf(data, 4);
        return gcm(Cipher.DECRYPT_MODE, key, join(rxIv, count), count, Arrays.copyOfRange(data, 4, data.length));
    }
}
