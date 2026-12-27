package local.glowsync;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

/** Runs on the PC during the build, against a simulated debugging system. */
public final class AdbTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static int word(String s) { return ByteBuffer.wrap(s.getBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(); }
    static void send(OutputStream out, String type, int a, int b, byte[] data) throws IOException {
        out.write(ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN).putInt(word(type)).putInt(a).putInt(b)
                .putInt(data.length).putInt(0).putInt(~word(type)).put(data).array());
    }
    static byte[] expect(DataInputStream in, String type, int a) throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        check(b.getInt() == word(type) && b.getInt() == a, "expected " + type);
        b.getInt();
        byte[] data = new byte[b.getInt()];
        in.readFully(data);
        return data;
    }

    static String session(KeyPair key, boolean known, boolean ask) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Throwable[] failed = new Throwable[1];
            Thread tv = new Thread(() -> {
                try (Socket s = server.accept()) {
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    OutputStream out = s.getOutputStream();
                    expect(in, "CNXN", 0x01000000);
                    byte[] token = new byte[20];
                    new Random(1).nextBytes(token);
                    send(out, "AUTH", 1, 0, token);
                    byte[] signature = expect(in, "AUTH", 2);
                    // Raw RSA: must be the padded SHA-1 block Android checks, ending in our token.
                    RSAPublicKey open = (RSAPublicKey) key.getPublic();
                    byte[] block = new BigInteger(1, signature).modPow(open.getPublicExponent(), open.getModulus()).toByteArray();
                    check(block[0] == 1 && Arrays.equals(token, Arrays.copyOfRange(block, block.length - 20, block.length)), "signature");
                    if (!known) {
                        send(out, "AUTH", 1, 0, token);
                        if (!ask) return;
                        String sent = new String(expect(in, "AUTH", 3));
                        byte[] raw = Base64.getDecoder().decode(sent.substring(0, sent.indexOf(' ')));
                        check(raw.length == 524 && raw[0] == 64, "public key format");
                        byte[] n = new byte[256];
                        for (int i = 0; i < 256; i++) n[i] = raw[8 + 255 - i];
                        check(new BigInteger(1, n).equals(open.getModulus()), "public key value");
                    }
                    send(out, "CNXN", 0x01000000, 4096, "device::\0".getBytes());
                    check(new String(expect(in, "OPEN", 1)).equals("shell:hello\0"), "command");
                    send(out, "OKAY", 7, 1, new byte[0]);
                    send(out, "WRTE", 7, 1, "fal".getBytes());
                    expect(in, "OKAY", 1);
                    send(out, "WRTE", 7, 1, "se\n".getBytes());
                    expect(in, "OKAY", 1);
                    send(out, "CLSE", 7, 1, new byte[0]);
                } catch (Throwable e) { failed[0] = e; }
            });
            tv.start();
            try {
                return new Adb(key).run(server.getLocalPort(), "hello", ask);
            } finally {
                tv.join();
                if (failed[0] != null) throw new AssertionError(failed[0]);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair key = generator.generateKeyPair();
        check(session(key, true, false).equals("false"), "known key");
        check(session(key, false, true).equals("false"), "new key, allowed");
        try {
            session(key, false, false);
            throw new AssertionError("must not ask by itself");
        } catch (IOException e) { check(e.getMessage().contains("isn't allowed"), "clear message"); }
        System.out.println("Debugging tests passed");
    }
}
