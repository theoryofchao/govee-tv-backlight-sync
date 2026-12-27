package local.glowsync;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.*;
import java.util.*;

/**
 * Runs one shell command through the TV's own network debugging (ADB), and nothing else.
 * Only used by the "hide the recording icon" option. It only ever connects to this device.
 * No Android code, so it can be tested on a PC.
 */
final class Adb {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final byte[] SHA1_PREFIX = Protocol.hex("3021300906052b0e03021a05000414");

    private final KeyPair key;
    private DataInputStream in;
    private OutputStream out;
    private int arg0;

    Adb(KeyPair key) { this.key = key; }

    /** @param ask whether the TV may show its "allow debugging?" question if it doesn't know our key yet */
    String run(int port, String command, boolean ask) throws IOException, GeneralSecurityException {
        try (Socket socket = new Socket()) {
            try {
                socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2000);
            } catch (IOException e) {
                throw new IOException("network debugging is off (port " + port + ")");
            }
            return talk(socket, command, ask);
        }
    }

    String talk(Socket socket, String command, boolean ask) throws IOException, GeneralSecurityException {
        socket.setSoTimeout(5000);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();
        send(CNXN, 0x01000000, 4096, text("host::"));
        boolean signed = false, asked = false;
        ByteBuffer data = ByteBuffer.allocate(0);
        for (int type; (type = receive()) != CNXN; ) {
            if (type != AUTH) throw new IOException("unexpected answer from the debugging system");
            if (!signed) {
                Signature signature = Signature.getInstance("NONEwithRSA");
                signature.initSign(key.getPrivate());
                signature.update(SHA1_PREFIX);
                signature.update(payload);
                send(AUTH, 2, 0, signature.sign());
                signed = true;
            } else if (ask && !asked) {
                send(AUTH, 3, 0, text(publicKey((RSAPublicKey) key.getPublic()) + " backlight-sync"));
                socket.setSoTimeout(60000);  // someone has to press Allow
                asked = true;
            } else {
                throw new IOException("this app isn't allowed to use debugging");
            }
        }
        socket.setSoTimeout(10000);
        send(OPEN, 1, 0, text("shell:" + command));
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        while (true) {
            int type = receive();
            if (type == WRTE) {
                answer.write(payload);
                if (answer.size() > 65536) throw new IOException("answer too long");
                send(OKAY, 1, arg0, new byte[0]);
            } else if (type == CLSE) {
                return answer.toString("UTF-8").trim();
            }
        }
    }

    private byte[] payload;

    private int receive() throws IOException {
        byte[] head = new byte[24];
        try {
            in.readFully(head);
        } catch (SocketTimeoutException e) {
            throw new IOException("no answer in time");
        }
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        int type = b.getInt();
        arg0 = b.getInt();
        b.getInt();
        int size = b.getInt();
        if (size < 0 || size > 1 << 20) throw new IOException("bad message");
        payload = new byte[size];
        in.readFully(payload);
        return type;
    }

    private void send(int type, int a, int b, byte[] data) throws IOException {
        int sum = 0;
        for (byte v : data) sum += v & 255;
        ByteBuffer message = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        message.putInt(type).putInt(a).putInt(b).putInt(data.length).putInt(sum).putInt(~type).put(data);
        out.write(message.array());
        out.flush();
    }

    private static byte[] text(String s) { return (s + "\0").getBytes(StandardCharsets.UTF_8); }

    /** Android's own format for a 2048-bit RSA public key. */
    static String publicKey(RSAPublicKey key) {
        BigInteger n = key.getModulus(), word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(word.subtract(n.modInverse(word)).intValue());
        b.put(littleEndian(n)).put(littleEndian(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(key.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static byte[] littleEndian(BigInteger v) {
        byte[] big = v.toByteArray(), out = new byte[256];
        for (int i = 0; i < 256 && i < big.length; i++) out[i] = big[big.length - 1 - i];
        return out;
    }
}
