# STAGE ZTUNE

A Shizuku-powered game booster for non-rooted Android 13–15 phones (built for an iQOO Z7 Pro / Funtouch OS 15 playing CODM).

## Features
| Feature | How |
|---|---|
| **Render downscale** (e.g. 70%) | Android Game Mode: `cmd game mode performance` + `cmd game set --mode 2 --downscale 0.70` (same as TMPAD) |
| **Close background apps** | Force-stops running user apps that are not on your whitelist, then `am kill-all`. Shizuku, keyboard, launcher and the game are always kept. |
| **FPS overlay** | Game frame rate from SurfaceFlinger: `--latency` per-frame timestamps, falling back to `--timestats`. If it still shows `--`, the app saves a diagnostic report; open it from **FPS diagnostics**. |
| **Wide (stretched) game** | Narrower `wm size`, plus a SurfaceFlinger display projection that stretches the picture across the whole panel. Only active while the game is on screen; home, recents and other apps get the normal screen back. |
| **◀ BACK chip** | Edge back-swipes don't register while stretched, so the overlay has a back key (`input keyevent 4`). |
| **App cache cleaner** | Real sizes from `StorageStatsManager` (same as Settings). Clears per app with `pm clear --cache-only`, or everything with `pm trim-caches`, then rescans and shows the space actually freed. |
| **ZTUNE Play** icon | One tap: boost with your saved settings, then launch the game. |

If the screen ever gets stuck stretched, open STAGE ZTUNE and tap **Restore screen**, or run `wm size reset` in aShell.

## Install
Download `dist/STAGE-ZTUNE.apk` and install it over the old GameTuner (same signing key, so settings are kept).

## Build
No Gradle/SDK needed. See `build.sh` (aapt + javac + dx + apksigner; the Shizuku API jar is put through retrolambda so dx can handle it).
`signing/debug.keystore` is a throwaway debug key (password `android`). Keep it so updates install over the old version.
