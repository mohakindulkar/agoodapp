# GameTuner

A small Shizuku-powered game booster for non-rooted Android 13–15 phones (built for an iQOO Z7 Pro / Funtouch OS 15 playing CODM).

## What it does
| Feature | How |
|---|---|
| **Render downscale** (e.g. 70%) | Android Game Mode: `cmd game mode performance` + `cmd game set --mode 2 --downscale 0.70` (same as TMPAD) |
| **Close background apps** | Force-stops running user apps that are not on your whitelist, then `am kill-all`. Shizuku, keyboard, launcher and the game are always kept. |
| **FPS overlay** | Reads the game's frame timestamps from `dumpsys SurfaceFlinger --latency`. Drag it by the number. |
| **Wide / stretched game** (experimental) | **A, Resize trick:** the game starts with a narrower screen (`wm size`), and tapping **WIDE** on the overlay puts the full size back while the game runs, like the old split-screen bug. **B, Display stretch:** narrow `wm size` plus a SurfaceFlinger display projection that stretches the picture over the whole panel. |
| **Boost & Play** icon | One tap: boost with your saved settings, then launch the game. |

The screen size is restored automatically when the game process exits, or from the notification's **Stop & restore** button.
If it ever gets stuck, open GameTuner and tap **Restore screen**, or run `wm size reset` in aShell.

## Install
1. Download `dist/GameTuner.apk` and install it (InstallerX works).
2. Start Shizuku, open GameTuner and tap **Connect Shizuku**.
3. Set your options, then use **BOOST & LAUNCH** or the **Boost & Play** icon.

## Build
No Gradle/SDK needed. See `build.sh` (aapt + javac + dx + apksigner; the Shizuku API jar is put through retrolambda so dx can handle it).
`signing/debug.keystore` is a throwaway debug key (password `android`). Keep it so updates install over the old version.
