package io.gametuner;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/**
 * Invisible step that asks Android for screen capture. With Shizuku the PROJECT_MEDIA app-op
 * is pre-allowed, so Android answers at once without showing its dialog.
 */
public class RecordStartActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), 9);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        if (req == 9 && result == RESULT_OK && data != null) RecorderService.start(this, result, data);
        finish();
        overridePendingTransition(0, 0);
    }
}
