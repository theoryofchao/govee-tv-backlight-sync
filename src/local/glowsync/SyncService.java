package local.glowsync;

import android.app.*;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioManager;
import android.media.projection.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.security.GeneralSecurityException;
import java.util.*;

/**
 * Stays running while the TV is on, and picks who drives the backlight:
 *   a picture the app can read (Plex, menus)   -> the app
 *   a black one (HDMI inputs, protected apps)  -> the Govee camera, in its own video mode
 *   one the TV copies too slowly (4K video)    -> the camera too, and reading stops until the sound does
 *   a rule for Home Assistant matches (optional) -> the camera at once, whatever the picture
 *   TV asleep                                  -> camera mode is left set, and nothing is read
 * It never switches the backlight on or off; that is left to you or your smart home.
 *
 * Actions: auto, permission, off, and check (a self-test for adb that leaves the lights alone).
 */
public final class SyncService extends Service {
    private static final int WINDOW = 3;       // updates in flight; more would only add lag
    private static final int GAP_MS = 1000 / 30;
    private static final int ICON_MS = 300000; // Google's settings sync can bring the recording icon back any time
    private static final int REST_MS = 10000, MAX_REST_MS = 600000;  // least time to leave slow video alone
    private static final int QUIET_MS = 3000;  // no sound this long: the slow video has probably stopped
    static final String[] LOOKS = {"Natural", "Vivid", "Extra vivid"};

    static volatile boolean running;
    static volatile int brightness = 75, look = 2;
    static volatile boolean smooth = true;  // stop reading when it slows the video down
    static volatile String status = "Off";
    private static final ArrayDeque<String> recent = new ArrayDeque<>();
    private static File file;

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("settings", MODE_PRIVATE);
    }

    /** To the app's screen, the system log and a file that survives the app being closed. */
    static void log(String line) {
        Log.i("GlowSync", line);
        synchronized (recent) {
            recent.add(line);
            if (recent.size() > 6) recent.remove();
            if (file == null) return;
            if (file.length() > 300000) file.renameTo(new File(file.getPath() + ".old"));
            try (FileWriter out = new FileWriter(file, true)) {
                out.write(String.format(Locale.US, "%tF %<tT %s%n", new Date(), line));
            } catch (IOException e) {
                Log.w("GlowSync", "couldn't save the log", e);
            }
        }
    }
    static String text() { synchronized (recent) { return String.join("\n", recent); } }

    private enum Lights { UNKNOWN, OURS, CAMERA }

    private volatile boolean stop;
    private volatile MediaProjection projection;
    private Thread worker;
    private int asked;
    private final Handler main = new Handler(Looper.getMainLooper());

    // Only used by the worker thread.
    private BluetoothDevice device;
    private Link link;
    private int count = 14;
    private Lights lights = Lights.UNKNOWN;
    private long nextTry;
    private Sight sight;
    private Inputs inputs;
    private boolean resting;
    private long restFrom, restMs = REST_MS, restEnded, quietSince;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        // A null intent means Android restarted us after closing the app for memory.
        String action = intent == null || intent.getAction() == null ? "auto" : intent.getAction();
        SharedPreferences settings = settings(this);
        brightness = settings.getInt("brightness", 75);
        look = settings.getInt("look", 2);
        smooth = settings.getBoolean("smooth", true);
        if (file == null) file = new File(getExternalFilesDir(null), "log.txt");
        int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        if (action.equals("permission") || projection != null) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("sync", "Backlight sync", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "sync").setContentTitle("Backlight sync is on")
                .setSmallIcon(android.R.drawable.ic_menu_view).build(), type);
        running = true;
        switch (action) {
            case "auto":
                settings.edit().putBoolean("automatic", true).apply();
                if (projection == null) askPermission();
                break;
            case "permission":
                begin(intent.getParcelableExtra("permission", Intent.class));
                break;
            case "off":
                settings.edit().putBoolean("automatic", false).apply();
                stop = true;
                if (worker == null) finish();
                break;
            case "check":
            case "check-video":
                if (worker == null && !settings.getBoolean("automatic", false))
                    work(() -> check(action.equals("check")));
                else log("Self-test skipped: the sync is running.");
                break;
        }
        return settings.getBoolean("automatic", false) || action.equals("auto") ? START_STICKY : START_NOT_STICKY;
    }

    private void finish() {
        running = false;
        status = "Off";
        stopSelf();
    }

    private void askPermission() {
        if (++asked > 3) {
            log("Android didn't allow screen reading. Open Backlight Sync and turn it on.");
            finish();
            return;
        }
        status = "Waiting for permission to read the screen";
        startActivity(new Intent(this, PermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main.postDelayed(() -> { if (projection == null && !stop && worker == null) askPermission(); }, 60000);
    }

    private void begin(Intent permission) {
        if (worker != null || permission == null) return;
        asked = 0;
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, permission);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { projection = null; }
        }, main);
        work(this::sync);
        main.removeCallbacks(regularly);
        main.postDelayed(regularly, ICON_MS);
    }

    private final Runnable regularly = new Runnable() {
        @Override public void run() {
            if (worker == null) return;
            RecordingIcon.repeat(SyncService.this);
            main.postDelayed(this, ICON_MS);
        }
    };

    private interface Job { void run() throws Exception; }

    private void work(Job job) {
        stop = false;
        worker = new Thread(() -> {
            try {
                job.run();
            } catch (Exception e) {
                log("STOPPED: " + e);
            }
            if (link != null) link.close();
            link = null;
            main.post(() -> {
                worker = null;
                boolean again = !stop && settings(this).getBoolean("automatic", false);
                if (projection != null) projection.stop();
                projection = null;
                if (again) main.postDelayed(this::askPermission, 5000); else finish();
            });
        }, "glow");
        worker.start();
    }

    // ---- Who drives the lights ---------------------------------------------------------------

    private void sync() throws Exception {
        PowerManager power = getSystemService(PowerManager.class);
        VirtualDisplay display = projection.createVirtualDisplay("glow", 640, 360, 160,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, null);
        Eyes eyes = null;
        log("Automatic sync started.");
        inputs = new Inputs(this);
        try {
            while (!stop && projection != null) {
                try {
                    if (!power.isInteractive()) {
                        resting = false;
                        if (eyes != null) {
                            display.setSurface(null);
                            eyes.close();
                            eyes = null;
                            log("TV asleep.");
                        }
                        status = "TV asleep";
                        if (lights == Lights.OURS) {
                            lights = Lights.UNKNOWN;  // one try only, not all night
                            camera();
                        }
                        Thread.sleep(1500);
                        continue;
                    }
                    if (resting) {
                        if (!smooth || stopped()) {
                            resting = false;
                            restEnded = SystemClock.elapsedRealtime();
                            log("Reading the screen again.");
                        } else {
                            if (lights != Lights.CAMERA && ready()) camera();
                            if (lights == Lights.CAMERA) status = "This video is too heavy to read: the Govee camera is in charge";
                            Thread.sleep(500);
                            continue;
                        }
                    }
                    if (eyes != null && eyes.slow && smooth) {
                        display.setSurface(null);  // first, so the video recovers at once
                        eyes.close();
                        eyes = null;
                        rest();
                        continue;
                    }
                    if (eyes == null || eyes.error != null) {
                        if (eyes != null) {
                            log(eyes.error);
                            display.setSurface(null);
                            eyes.close();
                            eyes = null;
                            Thread.sleep(3000);
                        }
                        eyes = new Eyes();
                        display.setSurface(eyes.surface);
                        RecordingIcon.repeat(this);
                        sight = new Sight(SystemClock.elapsedRealtime());
                        nextTry = 0;
                        lights = Lights.UNKNOWN;  // it may have been changed while the TV was asleep
                    }
                    long now = SystemClock.elapsedRealtime();
                    boolean picture = sight.look(eyes.latest, now);
                    if (inputs.camera()) {
                        if (lights != Lights.CAMERA && ready()) {
                            log("Home Assistant asks for the camera (" + sight + ").");
                            camera();
                        }
                        if (lights == Lights.CAMERA) status = "Home Assistant asked for it: the Govee camera is in charge";
                    } else if (picture) {
                        if (ready()) follow(eyes, power);
                    } else if (lights != Lights.CAMERA && sight.blank(now) && ready()) {
                        log("Nothing to follow (" + sight + "), so the camera is next.");
                        camera();
                    }
                } catch (IOException | GeneralSecurityException e) {
                    log("Will retry: " + e.getMessage());
                    drop();
                    nextTry = SystemClock.elapsedRealtime() + 20000;
                }
                Thread.sleep(200);
            }
            if (lights != Lights.CAMERA) {
                try { camera(); } catch (IOException | GeneralSecurityException e) {
                    log("Couldn't switch to the camera: " + e.getMessage() + ". Choose Video in Govee Home.");
                }
            }
            log("Automatic sync stopped.");
        } finally {
            inputs.close();
            display.release();
            if (eyes != null) eyes.close();
        }
    }

    private boolean ready() { return SystemClock.elapsedRealtime() >= nextTry; }

    /** Leaves slow video alone. Waits longer each time if the last try was slow again soon after. */
    private void rest() {
        long now = SystemClock.elapsedRealtime();
        restMs = restEnded != 0 && now - restEnded < 60000 ? Math.min(MAX_REST_MS, restMs * 2) : REST_MS;
        restFrom = now;
        quietSince = 0;
        resting = true;
        log("Reading the screen slows this video down, so reading stopped.");
    }

    /** The app can't see the screen while it rests, so it goes by the sound. */
    private boolean stopped() {
        long now = SystemClock.elapsedRealtime();
        if (getSystemService(AudioManager.class).isMusicActive()) quietSince = 0;
        else if (quietSince == 0) quietSince = now;
        return quietSince != 0 && now - quietSince >= QUIET_MS && now - restFrom >= restMs;
    }

    // ---- Backlight -----------------------------------------------------------------------------

    private void drop() {
        if (link != null) link.close();
        link = null;
    }

    private void connect() throws IOException, InterruptedException {
        String last = "";
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                drop();
                if (device == null) device = Link.find(this, 15000);
                link = new Link(this, device);
                return;
            } catch (IOException | GeneralSecurityException e) {
                last = e.getMessage();
                if (attempt > 1) device = null;  // look for it afresh
                Thread.sleep(1000);
            }
        }
        throw new IOException("couldn't reach the backlight: " + last);
    }

    /** Connects and returns the current mode, or null when the backlight is off. */
    private byte[] arrive() throws IOException, InterruptedException, GeneralSecurityException {
        connect();
        if (link.ask(1, 0)[0] != 1) {
            drop();
            status = "Backlight is off";
            nextTry = SystemClock.elapsedRealtime() + 10000;
            return null;
        }
        byte[] mode = link.ask(5, 0);
        if (mode[0] == 0) {  // camera mode: remember the settings chosen in Govee Home
            byte[] body = Arrays.copyOf(mode, 7);
            StringBuilder text = new StringBuilder();
            for (byte b : body) text.append(String.format("%02x", b));
            SharedPreferences settings = settings(this);
            if (!text.toString().equals(settings.getString("camera", ""))) log("Camera settings remembered.");
            settings.edit().putString("camera", text.toString()).apply();
        }
        return mode;
    }

    /** Puts the strip in Govee's own video mode, with the settings last chosen in Govee Home. */
    private void camera() throws IOException, InterruptedException, GeneralSecurityException {
        byte[] mode = arrive();
        if (mode == null) return;
        if (mode[0] != 0) {
            // Default: what this strip reported before the app existed (Movie mode).
            byte[] want = Protocol.hex(settings(this).getString("camera", "00000801000232"));
            int[] data = new int[2 + want.length];
            data[0] = 0x33;
            data[1] = 5;
            for (int i = 0; i < want.length; i++) data[2 + i] = want[i] & 255;
            link.send(Protocol.frame(data));
            link.send(Protocol.frame(0x33, 4, brightness));
            Thread.sleep(300);
            byte[] now = Arrays.copyOf(link.ask(5, 0), want.length);
            if (!Arrays.equals(now, want)) throw new IOException("camera mode wasn't confirmed");
        }
        lights = Lights.CAMERA;
        status = "No readable picture: the Govee camera is in charge";
        log("The Govee camera is in charge (confirmed).");
        drop();  // leaves Bluetooth free for Govee Home
    }

    private void follow(Eyes eyes, PowerManager power) throws IOException, InterruptedException, GeneralSecurityException {
        byte[] mode = arrive();
        if (mode == null) return;
        count = link.ask(0x40, 0)[2];
        if (count < 2 || count > 16) throw new IOException("unexpected segment count " + count);
        lights = Lights.OURS;
        status = "Following the screen";
        log("Following the screen.");
        Picture picture = new Picture(count);
        ArrayDeque<Long> waiting = new ArrayDeque<>();
        List<Integer> delays = new ArrayList<>();
        int[][] shown = null, colors = null;
        byte[] seen = null;
        int level = 0, updates = 0, drops = 0, frames = eyes.frames, brightest = 0;
        boolean prepared = false;
        long lastTalk = 0, lastPower = 0, report = SystemClock.elapsedRealtime();
        while (!stop && projection != null && eyes.error == null) {
            long now = SystemClock.elapsedRealtime();
            byte[] rgb = eyes.latest;
            if (!sight.look(rgb, now) || inputs.camera() || eyes.slow && smooth) break;
            if (now - lastPower > 1000) {
                if (!power.isInteractive()) break;
                lastPower = now;
            }
            try {
                while (!waiting.isEmpty() && (waiting.size() >= WINDOW || link.hasReply())) {
                    if (link.reply(1, 0, 3000)[0] == 0) {
                        log("The backlight was turned off.");
                        lights = Lights.UNKNOWN;
                        break;
                    }
                    delays.add((int) (SystemClock.elapsedRealtime() - waiting.poll()));
                }
                if (lights == Lights.UNKNOWN) break;
                if (!prepared) {
                    link.send(Protocol.frame(0x33, 0xA3, 0));  // no cross-fade between segments
                    prepared = true;
                }
                if (level != brightness) {
                    link.send(Protocol.frame(0x33, 4, brightness));
                    level = brightness;
                }
                boolean sent = false;
                if (rgb != null) {
                    // Same picture again: keep easing towards it, but don't count it as new evidence.
                    colors = picture.next(rgb, look, now, rgb != seen);
                    seen = rgb;
                    brightest = Math.max(brightest, Picture.peak(rgb));
                    byte[][] pages = Protocol.paint(colors);
                    if (shown == null) shown = new int[colors.length][];
                    for (int page = 0; page < pages.length; page++) {
                        int from = page * Protocol.STRIDE, to = Math.min(colors.length, from + Protocol.STRIDE);
                        if (!changed(shown, colors, from, to)) continue;
                        link.send(pages[page]);
                        System.arraycopy(colors, from, shown, from, to - from);
                        sent = true;
                    }
                }
                if (sent) updates++;
                if (sent || now - lastTalk > 1000) {  // an idle link is dropped, so keep talking
                    link.send(Protocol.frame(0xAA, 1));
                    lastTalk = SystemClock.elapsedRealtime();
                    waiting.add(lastTalk);
                }
            } catch (IOException | GeneralSecurityException e) {
                drops++;
                log("Link lost (" + drops + "): " + e.getMessage());
                waiting.clear();
                shown = null;
                prepared = false;
                level = 0;
                connect();
            }
            if (now - report >= 60000) {
                double took = (now - report) / 1000.0;
                Collections.sort(delays);
                int n = delays.size();
                // Unchanged colours are normal for a still menu, but on an HDMI input they mean the TV keeps showing us an old picture.
                if (updates == 0) log("Still following, but nothing changed for a minute (" + sight + ", "
                        + (eyes.frames - frames) + " pictures).");
                else log(String.format(Locale.US, "%.1f updates/s from %.1f pictures/s, reply %d ms (slowest %d), "
                        + "picture delay %d ms, brightest %d, bars %d top %d side, drops %d, %s", updates / took,
                        (eyes.frames - frames) / took, n == 0 ? -1 : delays.get(n / 2), n == 0 ? -1 : delays.get(n - 1),
                        eyes.delay, brightest, picture.topBars.size, picture.sideBars.size, drops, LOOKS[look]));
                report = now;
                updates = brightest = 0;
                frames = eyes.frames;
                delays.clear();
            }
            Thread.sleep(Math.max(1, now + GAP_MS - SystemClock.elapsedRealtime()));
        }
        drop();
    }

    private static boolean changed(int[][] shown, int[][] colors, int from, int to) {
        for (int s = from; s < to; s++) {
            if (shown[s] == null) return true;
            for (int c = 0; c < 3; c++) if (Math.abs(shown[s][c] - colors[s][c]) > 1) return true;
        }
        return false;
    }

    // ---- Self-test, run over adb ---------------------------------------------------------------

    private void check(boolean includeStrip) throws Exception {
        Eyes eyes = new Eyes();
        try {
            Paint paint = new Paint();
            int[] sides = {Color.rgb(200, 0, 0), Color.rgb(0, 0, 200)};
            for (int i = 0; i < 45; i++) {
                Canvas canvas = eyes.surface.lockHardwareCanvas();
                for (int side = 0; side < 2; side++) {
                    paint.setColor(sides[side]);
                    canvas.drawRect(side * 320, 0, side * 320 + 320, 360, paint);
                }
                eyes.surface.unlockCanvasAndPost(canvas);
                Thread.sleep(66);
            }
            if (eyes.error != null) throw new IOException(eyes.error);
            if (eyes.latest == null) throw new IOException("no picture came through");
            int[][] colors = new Picture(14).next(eyes.latest, look, 0, true);
            if (colors[0][0] <= colors[0][2] || colors[7][2] <= colors[7][0])
                throw new IOException("expected red on the left and blue on the right");
            log("Self-test: " + eyes.names() + ", " + eyes.frames + " pictures in 3 s. Left red " + Arrays.toString(colors[0])
                    + ", right blue " + Arrays.toString(colors[7]));
        } finally {
            eyes.close();
        }
        if (!includeStrip) return;
        byte[] mode = arrive();
        log("Self-test: backlight " + (mode == null ? "off" : "on") + ". Lights not touched.");
    }
}
