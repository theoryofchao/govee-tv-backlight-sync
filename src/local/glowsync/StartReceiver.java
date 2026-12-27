package local.glowsync;

import android.content.*;

/** Starts the sync again after the TV restarts or the app is updated. */
public final class StartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (SyncService.settings(context).getBoolean("automatic", false))
            context.startForegroundService(new Intent(context, SyncService.class).setAction("auto"));
    }
}
