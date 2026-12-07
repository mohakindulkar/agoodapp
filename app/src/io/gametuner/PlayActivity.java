package io.gametuner;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** One-tap launcher icon: run the boost with saved settings, then open the game. */
public class PlayActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Sh.ready()) {
            Toast.makeText(this, "Shizuku is not running. Open GameTuner to connect it.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Toast.makeText(this, "Boosting…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = Boost.prepare(PlayActivity.this, new Boost.Log() {
                    public void log(String s) { android.util.Log.i("GameTuner", s); }
                });
                ui.post(new Runnable() {
                    public void run() {
                        if (ok) {
                            Intent i = getPackageManager().getLaunchIntentForPackage(new Prefs(PlayActivity.this).game());
                            if (i != null) {
                                long f = Boost.lastFreed;
                                Toast.makeText(PlayActivity.this, "Free RAM " + Boost.gb(Boost.freeRam(PlayActivity.this))
                                        + (f > 0 ? "  (+" + Boost.gb(f) + ")" : ""), Toast.LENGTH_SHORT).show();
                                GameService.start(PlayActivity.this);
                                startActivity(i);
                            } else {
                                Toast.makeText(PlayActivity.this, "Game not installed", Toast.LENGTH_LONG).show();
                            }
                        }
                        finish();
                    }
                });
            }
        }).start();
    }
}
