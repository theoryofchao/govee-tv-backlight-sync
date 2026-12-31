package local.glowsync;

import android.content.*;
import android.os.*;
import java.io.IOException;
import java.util.*;
import org.json.*;

/**
 * Asks Home Assistant every few seconds whether one of the user's rules wants the camera, such as a console being on.
 * Optional. While it's off or can't be reached, only the picture decides.
 */
final class Inputs implements AutoCloseable {
    private static final int EVERY_MS = 2000, RETRY_MS = 10000;
    private static final int OLD_MS = 15000;  // an answer older than this no longer counts

    static volatile String status = "";

    private final Context context;
    private final Thread thread = new Thread(this::run, "inputs");
    private volatile boolean stop, wanted;
    private volatile long answered;

    Inputs(Context context) {
        this.context = context;
        thread.setDaemon(true);
        thread.start();
    }

    static boolean on(Context context) { return !SyncService.settings(context).getString("ha_token", "").isEmpty(); }

    /** True while a rule wants the camera. */
    boolean camera() { return wanted && SystemClock.elapsedRealtime() - answered < OLD_MS; }

    @Override public void close() {
        stop = true;
        thread.interrupt();
        status = "";
    }

    private void run() {
        PowerManager power = context.getSystemService(PowerManager.class);
        String said = "", refused = "";
        while (!stop) {
            int wait = EVERY_MS;
            SharedPreferences settings = SyncService.settings(context);
            String address = settings.getString("ha_address", ""), token = settings.getString("ha_token", ""),
                    rules = settings.getString("ha_rules", "");
            String setup = address + " " + token;
            if (token.isEmpty() || !power.isInteractive()) {
                wanted = false;
                if (token.isEmpty()) status = said = "";
            } else if (!setup.equals(refused)) {
                String now;
                try {
                    now = ask(address, token, HomeAssistant.rules(rules));
                } catch (HomeAssistant.Refused e) {
                    wanted = false;
                    refused = setup;  // wait for a new token
                    now = e.getMessage();
                } catch (IOException | JSONException | RuntimeException e) {
                    wanted = false;
                    wait = RETRY_MS;
                    // Not e.getMessage() for network errors: those can hold the address.
                    now = e.getClass() == IOException.class ? e.getMessage() : "can't be reached (" + e.getClass().getSimpleName() + ")";
                }
                if (stop) return;
                if (!now.equals(said)) SyncService.log("Home Assistant: " + now + ".");
                status = said = now;
            }
            try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
        }
    }

    /** Stops at the first rule that matches. An entity that doesn't exist doesn't hold up the others. */
    private String ask(String address, String token, List<HomeAssistant.Rule> rules) throws IOException, JSONException {
        Map<String, JSONObject> known = new HashMap<>();
        String missing = null;
        for (HomeAssistant.Rule rule : rules) {
            JSONObject json = known.get(rule.entity);
            if (json == null) {
                try {
                    json = new JSONObject(HomeAssistant.ask(address, token, rule.entity));
                } catch (HomeAssistant.NotFound e) {
                    missing = e.getMessage();
                    continue;
                }
                known.put(rule.entity, json);
            }
            JSONObject attributes = json.optJSONObject("attributes");
            String value = rule.attribute == null || attributes == null || attributes.isNull(rule.attribute) ? null
                    : attributes.optString(rule.attribute);
            if (rule.matches(json.optString("state"), value)) {
                answered = SystemClock.elapsedRealtime();
                wanted = true;
                return "camera, because of " + rule.entity;
            }
        }
        wanted = false;
        return missing != null ? missing : "nothing that needs the camera";
    }
}
