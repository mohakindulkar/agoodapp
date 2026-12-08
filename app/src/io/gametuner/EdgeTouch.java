package io.gametuner;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs inside the stretch daemon (shell user).
 *
 * While the screen is stretched, Android still thinks the picture is letterboxed, so it throws
 * away every touch that starts in the side strips (the "black bars" it believes are there).
 * That kills edge back-swipes and in-game buttons near the edges.
 *
 * This thread reads the raw touchscreen (like `getevent`). When a gesture starts inside a dead
 * strip, it re-injects the whole gesture at the matching on-screen position. Injected touches
 * are also seen by the system back-gesture handler. Gestures that start in the live area are
 * left to Android as normal.
 */
final class EdgeTouch extends Thread {
    private static final int EV_SYN = 0, EV_ABS = 3, SYN_REPORT = 0;
    private static final int ABS_MT_SLOT = 0x2f, ABS_MT_POSITION_X = 0x35, ABS_MT_POSITION_Y = 0x36,
            ABS_MT_TRACKING_ID = 0x39;
    private static final int MAX = 10;

    private final int physW, physH;   // portrait panel size in pixels
    private final boolean flip;
    private String path;
    private int minX, maxX, minY, maxY;
    private Object injector;
    private Method inject;
    private int deviceId;

    // raw multitouch state per slot
    private final int[] tid = new int[MAX], rx = new int[MAX], ry = new int[MAX];
    private int slot;

    // injected gesture state
    private boolean owned, anyDown;
    private final boolean[] injDown = new boolean[MAX];
    private long downTime;

    EdgeTouch(int physW, int physH, boolean flip) {
        this.physW = physW;
        this.physH = physH;
        this.flip = flip;
        setDaemon(true);
        setName("edge-touch");
        for (int i = 0; i < MAX; i++) tid[i] = -1;
    }

    @Override
    public void run() {
        try {
            if (!findDevice()) { System.out.println("edge: no touchscreen found"); return; }
            setupInjector();
            System.out.println("edge: " + path + " x " + minX + ".." + maxX + " y " + minY + ".." + maxY);
            FileInputStream in = new FileInputStream(path);
            byte[] buf = new byte[24 * 64];
            int have = 0;
            while (true) {
                int n = in.read(buf, have, buf.length - have);
                if (n < 0) break;
                have += n;
                int off = 0;
                while (have - off >= 24) {
                    int type = u16(buf, off + 16), code = u16(buf, off + 18), value = s32(buf, off + 20);
                    handle(type, code, value);
                    off += 24;
                }
                System.arraycopy(buf, off, buf, 0, have - off);
                have -= off;
            }
        } catch (Throwable t) {
            System.out.println("edge: stopped " + t);
        }
    }

    private static int u16(byte[] b, int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8; }
    private static int s32(byte[] b, int o) {
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8 | (b[o + 2] & 0xff) << 16 | b[o + 3] << 24;
    }

    private void handle(int type, int code, int value) {
        if (type == EV_ABS) {
            if (code == ABS_MT_SLOT) slot = Math.max(0, Math.min(MAX - 1, value));
            else if (code == ABS_MT_TRACKING_ID) tid[slot] = value;
            else if (code == ABS_MT_POSITION_X) rx[slot] = value;
            else if (code == ABS_MT_POSITION_Y) ry[slot] = value;
        } else if (type == EV_SYN && code == SYN_REPORT) {
            frame();
        }
    }

    // ---------------- gesture logic ----------------

    private final float[] sx = new float[MAX], sy = new float[MAX];   // screen (rotated physical) coords

    private void frame() {
        int active = 0, first = -1;
        for (int i = 0; i < MAX; i++) if (tid[i] >= 0) { active++; if (first < 0) first = i; }

        if (!anyDown) {
            if (active == 0) return;
            anyDown = true;
            owned = false;
            if (StretchMain.enabled) {
                toScreen(first);
                owned = inDeadZone(sx[first], sy[first]);
            }
            if (owned) downTime = SystemClock.uptimeMillis();
        }
        if (owned) {
            // pointers that went down / up since the last frame
            for (int i = 0; i < MAX; i++) {
                boolean now = tid[i] >= 0;
                if (now) toScreen(i);
                if (now && !injDown[i]) { injDown[i] = true; send(i, true); }
            }
            for (int i = 0; i < MAX; i++) {
                if (tid[i] < 0 && injDown[i]) { send(i, false); injDown[i] = false; }
            }
            if (active > 0) sendMove();
        }
        if (active == 0) { anyDown = false; owned = false; }
    }

    /** Raw panel coords -> current-rotation physical screen coords. */
    private void toScreen(int i) {
        float px = (rx[i] - minX) * (float) physW / (maxX - minX + 1);
        float py = (ry[i] - minY) * (float) physH / (maxY - minY + 1);
        int rot = StretchMain.rot;
        if (flip && (rot == 1 || rot == 3)) rot = rot == 1 ? 3 : 1;
        switch (rot) {
            case 1: sx[i] = py; sy[i] = physW - px; break;
            case 2: sx[i] = physW - px; sy[i] = physH - py; break;
            case 3: sx[i] = physH - py; sy[i] = px; break;
            default: sx[i] = px; sy[i] = py;
        }
    }

    private boolean rotated() { int r = StretchMain.rot; return r == 1 || r == 3; }
    private float pw() { return rotated() ? physH : physW; }
    private float ph() { return rotated() ? physW : physH; }

    /** Outside the area Android believes is on screen (its letterbox frame). */
    private boolean inDeadZone(float x, float y) {
        float lw = StretchMain.lw, lh = StretchMain.lh, pw = pw(), ph = ph();
        if (lw <= 0 || lh <= 0) return false;
        float s = Math.min(pw / lw, ph / lh);
        float w = lw * s, h = lh * s;
        float ox = (pw - w) / 2f, oy = (ph - h) / 2f;
        return x < ox || x >= ox + w || y < oy || y >= oy + h;
    }

    // ---------------- injection ----------------

    private void setupInjector() throws Exception {
        try {
            Class<?> g = Class.forName("android.hardware.input.InputManagerGlobal");   // Android 14+
            injector = g.getMethod("getInstance").invoke(null);
            inject = g.getMethod("injectInputEvent", InputEvent.class, int.class);
        } catch (Throwable t) {
            Class<?> im = Class.forName("android.hardware.input.InputManager");
            injector = im.getMethod("getInstance").invoke(null);
            inject = im.getMethod("injectInputEvent", InputEvent.class, int.class);
        }
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) { deviceId = id; break; }
        }
    }

    private int[] order() {
        int n = 0;
        for (int i = 0; i < MAX; i++) if (injDown[i]) n++;
        int[] o = new int[n];
        n = 0;
        for (int i = 0; i < MAX; i++) if (injDown[i]) o[n++] = i;
        return o;
    }

    private void send(int slot, boolean down) {
        int[] ids = order();
        int idx = 0;
        for (int k = 0; k < ids.length; k++) if (ids[k] == slot) idx = k;
        int action;
        if (ids.length == 1) action = down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP;
        else action = (down ? MotionEvent.ACTION_POINTER_DOWN : MotionEvent.ACTION_POINTER_UP)
                | (idx << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        dispatch(action, ids);
    }

    private void sendMove() {
        int[] ids = order();
        if (ids.length > 0) dispatch(MotionEvent.ACTION_MOVE, ids);
    }

    private void dispatch(int action, int[] ids) {
        try {
            float lw = StretchMain.lw, lh = StretchMain.lh, pw = pw(), ph = ph();
            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[ids.length];
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.length];
            for (int k = 0; k < ids.length; k++) {
                int i = ids[k];
                props[k] = new MotionEvent.PointerProperties();
                props[k].id = i;
                props[k].toolType = MotionEvent.TOOL_TYPE_FINGER;
                coords[k] = new MotionEvent.PointerCoords();
                // stretched picture: screen position -> logical position actually drawn there
                coords[k].x = Math.max(0, Math.min(lw - 1, sx[i] * lw / pw));
                coords[k].y = Math.max(0, Math.min(lh - 1, sy[i] * lh / ph));
                coords[k].pressure = 1f;
                coords[k].size = 0.05f;
            }
            MotionEvent e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, ids.length,
                    props, coords, 0, 0, 1f, 1f, deviceId, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
            inject.invoke(injector, e, 0);   // async
            e.recycle();
        } catch (Throwable t) {
            System.out.println("edge: inject failed " + t);
        }
    }

    /** Device check: touchscreen found and injection available? */
    static String check(int w, int h) {
        EdgeTouch e = new EdgeTouch(w, h, false);
        String s;
        try {
            s = e.findDevice() ? "✓ touchscreen " + e.path + " x " + e.minX + ".." + e.maxX + " y " + e.minY + ".." + e.maxY
                    : "✗ touchscreen not found";
        } catch (Throwable t) { s = "✗ touchscreen: " + t; }
        try {
            e.setupInjector();
            s += "\n✓ touch injection";
        } catch (Throwable t) {
            Throwable c = t;
            while (c.getCause() != null) c = c.getCause();
            s += "\n✗ touch injection: " + c;
        }
        return s;
    }

    // ---------------- device discovery ----------------

    private boolean findDevice() throws Exception {
        Process p = Runtime.getRuntime().exec(new String[]{"getevent", "-pl"});
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        String line, dev = null;
        boolean direct = false;
        int[] x = null, y = null;
        Pattern add = Pattern.compile("add device \\d+: (\\S+)");
        Pattern axis = Pattern.compile("(ABS_MT_POSITION_[XY])\\s*:.*?min (-?\\d+), max (-?\\d+)");
        StringBuilder all = new StringBuilder();
        while ((line = r.readLine()) != null) all.append(line).append('\n');
        p.waitFor();
        for (String l : (all + "add device 0: END\n").split("\n")) {
            Matcher m = add.matcher(l);
            if (m.find()) {
                if (dev != null && x != null && y != null && (direct || path == null)) {
                    path = dev; minX = x[0]; maxX = x[1]; minY = y[0]; maxY = y[1];
                    if (direct) return true;
                }
                dev = m.group(1);
                direct = false; x = null; y = null;
                continue;
            }
            if (l.contains("INPUT_PROP_DIRECT")) direct = true;
            Matcher a = axis.matcher(l);
            if (a.find()) {
                int[] v = {Integer.parseInt(a.group(2)), Integer.parseInt(a.group(3))};
                if (a.group(1).endsWith("X")) x = v; else y = v;
            }
        }
        return path != null;
    }
}
