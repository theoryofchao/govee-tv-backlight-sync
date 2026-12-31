package local.glowsync;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.text.InputType;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int[] LEVELS = {10, 25, 50, 75, 100};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView output;
    private Button button, level, look, icon, smooth, home;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SyncService.brightness = SyncService.settings(this).getInt("brightness", 75);
        SyncService.look = SyncService.settings(this).getInt("look", 2);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int margin = getResources().getDisplayMetrics().widthPixels / 24;
        page.setPadding(margin, 24, margin, 24);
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
        level.setOnClickListener(v -> chooseLevel());
        look = new Button(this);
        look.setOnClickListener(v -> {
            SyncService.look = (SyncService.look + 1) % SyncService.LOOKS.length;
            SyncService.settings(this).edit().putInt("look", SyncService.look).apply();
            show();
        });
        icon = new Button(this);
        icon.setOnClickListener(v -> {
            if (RecordingIcon.hidden(this)) RecordingIcon.show(getApplicationContext()); else warn();
        });
        SyncService.smooth = SyncService.settings(this).getBoolean("smooth", true);
        smooth = new Button(this);
        smooth.setOnClickListener(v -> {
            SyncService.smooth = !SyncService.smooth;
            SyncService.settings(this).edit().putBoolean("smooth", SyncService.smooth).apply();
            show();
        });
        home = new Button(this);
        home.setOnClickListener(v -> connect());
        output = new TextView(this);
        output.setTextSize(15);
        output.setTextColor(Color.LTGRAY);
        output.setPadding(0, 30, 0, 0);
        page.addView(intro);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        for (Button[] pair : new Button[][] {{button, icon}, {level, look}}) {
            LinearLayout row = new LinearLayout(this);
            for (Button b : pair) row.addView(b, size);
            page.addView(row);
        }
        for (Button b : new Button[] {smooth, home})
            page.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        page.addView(output);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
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

    private void warn() {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Give this app control over your TV?")
                .setMessage(RecordingIcon.WARNING)
                .setNegativeButton("Keep the icon", null)
                .setPositiveButton("I understand, hide it", (d, which) -> RecordingIcon.hide(getApplicationContext()))
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();  // a stray OK press keeps the icon
    }

    private void chooseLevel() {
        String[] names = new String[LEVELS.length + 1];
        int now = LEVELS.length;  // anything else was typed in
        for (int i = 0; i < LEVELS.length; i++) {
            names[i] = LEVELS[i] + "%";
            if (LEVELS[i] == SyncService.brightness) now = i;
        }
        names[LEVELS.length] = now == LEVELS.length ? "Other: " + SyncService.brightness + "%" : "Other...";
        new AlertDialog.Builder(this).setTitle("Brightness").setNegativeButton("Cancel", null)
                .setSingleChoiceItems(names, now, (d, which) -> {
                    d.dismiss();
                    if (which < LEVELS.length) setLevel(LEVELS[which]); else typeLevel();
                }).show();
    }

    private void typeLevel() {
        LinearLayout form = new LinearLayout(this);
        form.setPadding(48, 16, 48, 0);
        EditText percent = new EditText(this);
        percent.setInputType(InputType.TYPE_CLASS_NUMBER);
        percent.setHint("1 to 100, now " + SyncService.brightness);
        form.addView(percent, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Brightness in percent").setView(form)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int value = Protocol.percent(percent.getText().toString());
            if (value < 0) percent.setError("Enter a number from 1 to 100");
            else {
                setLevel(value);
                dialog.dismiss();
            }
        });
    }

    private void setLevel(int percent) {
        SyncService.brightness = percent;
        SyncService.settings(this).edit().putInt("brightness", percent).apply();
        show();
    }

    /** Asks for the Home Assistant details. The token is never shown again. */
    private void connect() {
        SharedPreferences settings = SyncService.settings(this);
        String before = settings.getString("ha_address", "");
        boolean on = Inputs.on(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(48, 16, 48, 0);
        EditText address = field(form, "Address, such as 192.168.1.10:8123", before, InputType.TYPE_TEXT_VARIATION_URI);
        EditText rules = field(form, "Camera when, such as binary_sensor.console = on; media_player.tv source = HDMI 1",
                settings.getString("ha_rules", ""), 0);
        EditText token = field(form, on ? "Access token (leave empty to keep it)" : "Long-lived access token", "",
                InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("Let Home Assistant say when the camera is needed")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (!before.isEmpty()) builder.setNeutralButton("Disconnect", (d, which) ->
                settings.edit().remove("ha_address").remove("ha_rules").remove("ha_token").apply());
        AlertDialog dialog = builder.create();
        dialog.show();
        // Set here so a mistake doesn't close the form.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String where = HomeAssistant.address(address.getText().toString());
            String wanted = rules.getText().toString().trim(), key = token.getText().toString().trim();
            String wrong = null;
            try { HomeAssistant.rules(wanted); } catch (IllegalArgumentException e) { wrong = e.getMessage(); }
            if (where == null) address.setError("This isn't an address the app can use");
            else if (wrong != null) rules.setError(wrong);
            else if (!key.isEmpty() && !HomeAssistant.token(key)) token.setError("This isn't a token");
            else {
                SharedPreferences.Editor edit = settings.edit().putString("ha_address", where).putString("ha_rules", wanted);
                if (!key.isEmpty()) edit.putString("ha_token", key);
                else if (!where.equals(before)) edit.remove("ha_token");  // never send it to another address
                edit.apply();
                dialog.dismiss();
            }
        });
    }

    private EditText field(LinearLayout form, String hint, String text, int kind) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | kind);
        field.setText(text);
        form.addView(field);
        return field;
    }

    private void show() {
        home.setText(!Inputs.on(this) ? SyncService.settings(this).contains("ha_address") ? "Home Assistant: add a token" : "Home Assistant: not used"
                : "Home Assistant: " + (Inputs.status.isEmpty() ? "set up" : Inputs.status));
        button.setText(SyncService.running ? "Turn off (camera takes over)" : "Turn on");
        level.setText("Brightness: " + SyncService.brightness + "%");
        look.setText("Colours: " + SyncService.LOOKS[SyncService.look]);
        smooth.setText(SyncService.smooth ? "When 4K video slows down: camera takes over"
                : "When 4K video slows down: keep following (video may stutter)");
        icon.setText(RecordingIcon.hidden(this) ? "Recording icon: hidden by this app" : "Recording icon: not changed by this app");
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
