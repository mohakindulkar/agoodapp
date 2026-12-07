package io.gametuner;

import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: boost + launch the game in one tap. */
public class PlayTile extends TileService {
    @Override
    public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(GameService.isRunning() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("ZTUNE Play");
        t.setSubtitle(GameService.isRunning() ? "In game" : "Boost & launch");
        t.updateTile();
    }

    @Override
    public void onClick() {
        Runnable go = new Runnable() {
            public void run() {
                Intent i = new Intent(PlayTile.this, PlayActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivityAndCollapse(i);
            }
        };
        if (isLocked()) unlockAndRun(go); else go.run();
    }
}
