package local.glowsync;

import android.content.*;

/** Starts the sync again after the TV restarts or the app is updated. */
public final class StartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        // Only the system can send these two. Other apps can reach this receiver, but not with them.
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        if (SyncService.settings(context).getBoolean("automatic", false))
            context.startForegroundService(new Intent(context, SyncService.class).setAction("auto"));
    }
}
