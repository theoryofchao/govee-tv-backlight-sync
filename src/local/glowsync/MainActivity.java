package local.glowsync;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int[] LEVELS = {50, 75, 100};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView output;
    private Button button, level, look;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SyncService.brightness = SyncService.settings(this).getInt("brightness", 75);
        SyncService.look = SyncService.settings(this).getInt("look", 2);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(80, 50, 80, 50);
        page.setBackgroundColor(Color.rgb(16, 18, 24));
        TextView intro = new TextView(this);
        intro.setTextSize(20);
        intro.setTextColor(Color.WHITE);
        intro.setText("The backlight follows apps this TV lets us read, such as Plex.\n"
                + "For HDMI inputs and protected apps, the Govee camera takes over.\n"
                + "The picture is only used in memory and never leaves the TV.\n");
        button = new Button(this);
        button.setOnClickListener(v -> press());
        level = new Button(this);
        level.setOnClickListener(v -> {
            int i = 0;
            while (i < LEVELS.length - 1 && LEVELS[i] != SyncService.brightness) i++;
            SyncService.brightness = LEVELS[(i + 1) % LEVELS.length];
            SyncService.settings(this).edit().putInt("brightness", SyncService.brightness).apply();
            show();
        });
        look = new Button(this);
        look.setOnClickListener(v -> {
            SyncService.look = (SyncService.look + 1) % SyncService.LOOKS.length;
            SyncService.settings(this).edit().putInt("look", SyncService.look).apply();
            show();
        });
        output = new TextView(this);
        output.setTextSize(15);
        output.setTextColor(Color.LTGRAY);
        output.setPadding(0, 30, 0, 0);
        page.addView(intro);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(600, LinearLayout.LayoutParams.WRAP_CONTENT);
        page.addView(button, size);
        page.addView(level, size);
        page.addView(look, size);
        page.addView(output);
        setContentView(page);
        button.requestFocus();
    }

    private void press() {
        if (SyncService.running) {
            startForegroundService(new Intent(this, SyncService.class).setAction("off"));
        } else if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}, 1);
        } else {
            startForegroundService(new Intent(this, SyncService.class).setAction("auto"));
        }
    }

    private void show() {
        button.setText(SyncService.running ? "Turn off (camera takes over)" : "Turn on");
        level.setText("Brightness: " + SyncService.brightness + "%");
        look.setText("Colours: " + SyncService.LOOKS[SyncService.look]);
        output.setText("Now: " + SyncService.status + "\n\n" + SyncService.text());
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            show();
            handler.postDelayed(this, 500);
        }
    };
    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }
}
