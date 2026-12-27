package local.glowsync;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.*;
import android.os.Bundle;

/** Invisible. Asks Android for screen reading and passes the answer to the service. */
public final class PermissionActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) startActivityForResult(getSystemService(MediaProjectionManager.class)
                .createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()), 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && data != null)
            startForegroundService(new Intent(this, SyncService.class).setAction("permission").putExtra("permission", data));
        else
            SyncService.log("Screen reading wasn't allowed.");
        finish();
    }
}
