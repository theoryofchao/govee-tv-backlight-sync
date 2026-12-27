package local.glowsync;

import android.content.Context;
import java.io.*;
import java.nio.file.Files;
import java.security.*;
import java.security.spec.*;

/**
 * Optional, off by default: hides Android's "screen is being recorded" icon.
 * Android only lets its debugging system do that, so this uses the TV's own network debugging.
 * Google's settings sync can bring the icon back, so it's repeated while the sync runs.
 */
final class RecordingIcon {
    private static final int PORT = 5555;
    private static final String FLAG = "privacy media_projection_indicators_enabled";
    static final String SETTING = "hideIcon";

    static final String WARNING = "Android shows an icon in the corner whenever an app reads the screen. Only the TV's "
            + "debugging system can hide it, so this option connects the app to that system.\n\n"
            + "•  It gives this app deep control over your TV: enough to change settings, read data, and install or remove "
            + "apps. The app only uses it to show or hide the icon.\n"
            + "•  The icon is hidden for EVERY app. You won't be warned if another app records your screen.\n"
            + "•  Network debugging has to stay on, which makes the TV easier to attack from your home network.\n\n"
            + "Most people should keep the icon. If you continue, the TV asks whether to allow debugging: tick "
            + "\"Always allow\" and choose Allow.";

    static boolean hidden(Context context) { return SyncService.settings(context).getBoolean(SETTING, false); }

    /** Chosen by the user, after the warning. */
    static void hide(Context context) {
        run(() -> {
            SyncService.log("Asking the TV to hide the recording icon...");
            put(context, true);
            SyncService.settings(context).edit().putBoolean(SETTING, true).commit();
            SyncService.log("Recording icon hidden, for all apps.");
        });
    }

    static void show(Context context) {
        run(() -> {
            new Adb(key(context)).run(PORT, "device_config delete " + FLAG, false);
            SyncService.settings(context).edit().putBoolean(SETTING, false).commit();
            // Without its key, the app can't use debugging any more.
            for (String name : new String[] {"adb.key", "adb.pub"}) new File(context.getFilesDir(), name).delete();
            SyncService.log("Recording icon is back, and this app gave up its debugging access.");
        });
    }

    /** Never asks anything; does nothing unless the user turned the option on. */
    static void repeat(Context context) {
        if (hidden(context)) run(() -> put(context, false));
    }

    private static void put(Context context, boolean ask) throws Exception {
        String answer = new Adb(key(context)).run(PORT, "device_config put " + FLAG + " false default; device_config get " + FLAG, ask);
        if (!answer.equals("false")) throw new IOException("the TV refused the setting");
    }

    private interface Job { void run() throws Exception; }

    private static void run(Job job) {
        new Thread(() -> {
            synchronized (RecordingIcon.class) {
                try {
                    job.run();
                } catch (Exception e) {
                    SyncService.log("Recording icon not changed: " + e.getMessage());
                }
            }
        }, "icon").start();
    }

    /** Made on this TV and kept in the app's private storage. */
    private static KeyPair key(Context context) throws IOException, GeneralSecurityException {
        File secret = new File(context.getFilesDir(), "adb.key"), open = new File(context.getFilesDir(), "adb.pub");
        if (secret.exists() && open.exists()) {
            KeyFactory factory = KeyFactory.getInstance("RSA");
            return new KeyPair(factory.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(open.toPath()))),
                    factory.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(secret.toPath()))));
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        Files.write(secret.toPath(), pair.getPrivate().getEncoded());
        Files.write(open.toPath(), pair.getPublic().getEncoded());
        return pair;
    }
}
