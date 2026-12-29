# STAGE Z-Tune

A Shizuku-powered game booster for non-rooted Android 13–15 phones (built for an iQOO Z7 Pro / Funtouch OS 15 playing CODM).

## Features
| Feature | How |
|---|---|
| **Render downscale** (e.g. 70%) | Android Game Mode: `cmd game mode performance` + `cmd game set --mode 2 --downscale 0.70` (same as TMPAD) |
| **Apps & memory** | Each app is **Keep** (never closed), **Close** (closed once before playing, the default) or **Block** (closed and kept closed for the whole session: background running is blocked through appops and the app is closed again if it restarts; everything is undone when the session ends). Free RAM is measured before and after. |
| **FPS overlay** | Game frame rate from SurfaceFlinger: `--latency` per-frame timestamps, falling back to `--timestats`. If it still shows `--`, the app saves a diagnostic report; open it from **Device check**. |
| **Wide (stretched) game** | Narrower `wm size`, plus a SurfaceFlinger display projection that stretches the picture across the whole panel. Only active while the game is on screen; home, recents and other apps get the normal screen back. |
| **Edge touch fix** | While stretched, Android still thinks the screen is letterboxed and drops touches that start in the side strips, which kills edge back-swipes and buttons at the far edges. The stretch helper reads the raw touchscreen (as `getevent` does) and re-sends those gestures at the right on-screen position. |
| **▴ dock** | Docks the overlay at top centre as just the FPS number. Tap the number to bring the full overlay back where it was. |
| **Free up RAM screen** | **Free up** first lists the running apps that will be closed, with the memory each holds (`ps` resident size, biggest first), then closes them one at a time: each row is zapped out (flash, CRT-style collapse, sparks) the moment its app is stopped, while free RAM counts up live. Ends with `am kill-all` and the real before/after. |
| **App cache cleaner** | Real sizes from `StorageStatsManager` (same as Settings). Clears per app with `pm clear --cache-only`, or everything with `pm trim-caches`, then rescans and shows the space actually freed. |
| **ZTUNE Play** icon and Quick Settings tile | One tap: boost with your saved settings, then launch the game. |
| **Home-screen widget** | Stylized PLAY button plus a clean button (closes apps and clears caches, never the game's). |
| **Low-ping mode** (Tweaks → Network, on by default) | During the session only. Mobile data and Wi-Fi: Data Saver (`cmd netpolicy set restrict-background true`) so other apps can't download or upload in the background (updates, backups and media clog the connection and cause ping spikes); the game is added to the unrestricted list. Wi-Fi: `force-low-latency-mode` and `force-hi-perf-mode`, background Wi-Fi scanning and the Wi-Fi / Bluetooth "scan always" settings off; if Wi-Fi drops, scanning comes back so it can reconnect. Everything goes back to how it was when the game closes. |
| **Device check** (More → Tools) | Only when tapped: tests Shizuku, the game, overlay and usage access, screen size, Game Mode, the wide-mode internals (display token, projection), the touchscreen and touch injection, Data Saver control and the FPS meter, and shows a report to copy. Nothing is saved or sent. |
| **Monster mode (learned)** (Tweaks) | Phones' own performance modes (iQOO Monster mode) aren't a public setting, so Z-Tune learns it once: it snapshots all `settings` (system/secure/global), you turn the mode on, snapshot, off, snapshot. Keys that flipped and came back are saved. PLAY then switches them on, and the session end restores the old values. |
| **Session end** | When the game closes: screen, blocked apps, network and Monster mode are restored and RAM is cleaned once more, all before the service stops (so the system can't kill it halfway). Data Saver is also only on while the game is on screen. |
| **Updates** (More → Settings) | Opening the app checks `dist/version.txt` in this repo (one small request, nothing sent). If a newer build exists the button lights up; tapping it downloads `dist/STAGE-ZTUNE.apk`, checks it is this app, newer, and signed with the same key, then installs it through Shizuku (`pm install`) and reopens the app. Otherwise the button is greyed out. |
| **Light by design** | Stock Android widgets only, no splash or looping animations; the home screen closes itself when the game launches. The app is software-rendered by default (the overlay never creates a GPU context); only the app's own screens turn hardware drawing on. During play, the FPS reader and the monitor reuse two long-lived shells instead of starting a process per command, the FPS parser allocates nothing per frame, and the stretch helper polls at 4 Hz once stable. Overlay is just the FPS number, ⇔ (wide) and ▴ (dock). |

If the screen ever gets stuck stretched, open STAGE Z-Tune and tap **Restore screen**, or run `wm size reset` in aShell.

## Install
Download `dist/STAGE-ZTUNE.apk` and install it over the old GameTuner (same signing key, so settings are kept).

## Build
No Gradle/SDK needed. See `build.sh` (aapt + javac + dx + apksigner; the Shizuku API jar is put through retrolambda so dx can handle it).
`signing/debug.keystore` is a throwaway debug key (password `android`). Keep it so updates install over the old version.
