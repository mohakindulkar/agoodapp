package io.gametuner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Surface;
import android.view.WindowManager;
import android.widget.Toast;

import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * ZTUNE Beta lightweight recorder: hardware H.264 at 720p / 60 fps / 8 Mbps + game audio
 * (AAC 128 kbps), straight into Movies/STAGE Z-Tune. No settings.
 */
public class RecorderService extends Service {
    private static final String TAG = "ZT-REC";
    private static final String CH = "rec";
    private static final int SHORT_SIDE = 720, FPS = 60, VIDEO_BPS = 6_000_000, AUDIO_BPS = 128_000, RATE = 48000;

    static volatile boolean recording;
    static volatile long startedAt;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection mp;
    private VirtualDisplay vd;
    private MediaCodec venc, aenc;
    private AudioRecord ar;
    private MediaMuxer muxer;
    private ParcelFileDescriptor pfd;
    private Uri uri;
    private final Object lock = new Object();
    private int vTrack = -1, aTrack = -1;
    private boolean muxing, audioOn;
    private volatile boolean stopping;
    private Thread vThread, aThread;

    static void start(Context c, int code, Intent data) {
        c.startForegroundService(new Intent(c, RecorderService.class).putExtra("code", code).putExtra("data", data));
    }

    static void stop(Context c) {
        c.startService(new Intent(c, RecorderService.class).setAction("stop"));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && "stop".equals(intent.getAction())) {
            finishAsync();
            return START_NOT_STICKY;
        }
        startForeground(3, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (recording || intent == null) return START_NOT_STICKY;
        final int code = intent.getIntExtra("code", 0);
        final Intent data = intent.getParcelableExtra("data");
        new Thread(new Runnable() {
            public void run() {
                try {
                    begin(code, data);
                } catch (Throwable t) {
                    Log.e(TAG, "start failed", t);
                    toast("Recorder couldn't start: " + t.getMessage());
                    cleanup(false);
                }
            }
        }, "zt-rec-start").start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, "Screen recording", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 5,
                new Intent(this, RecorderService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("STAGE Z-Tune is recording")
                .setContentText("720p · 60 fps · tap Stop to save")
                .addAction(new Notification.Action.Builder(null, "Stop & save", stop).build())
                .setOngoing(true)
                .build();
    }

    // ---------------- start ----------------

    private void begin(int code, Intent data) throws Exception {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        mp = mpm.getMediaProjection(code, data);
        if (mp == null) throw new IllegalStateException("no permission");
        mp.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { finishAsync(); }
        }, main);

        // size: current screen, scaled so the short side is 720 px
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Rect b = wm.getMaximumWindowMetrics().getBounds();
        float s = Math.min(1f, SHORT_SIDE / (float) Math.min(b.width(), b.height()));
        int w = even(b.width() * s), h = even(b.height() * s);
        int dpi = Math.max(120, (int) (getResources().getDisplayMetrics().densityDpi * s));

        // video encoder
        MediaFormat vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        vf.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        vf.setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BPS);
        vf.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        vf.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, FPS);          // cap 120 Hz screen to 60 fps
        vf.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        vf.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
        vf.setInteger(MediaFormat.KEY_PRIORITY, 1);                     // best effort: the game comes first
        venc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        venc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface input = venc.createInputSurface();
        venc.start();

        // output file in Movies/STAGE Z-Tune
        String name = "ZTune_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/STAGE Z-Tune");
        cv.put(MediaStore.Video.Media.IS_PENDING, 1);
        uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
        pfd = getContentResolver().openFileDescriptor(uri, "rw");
        muxer = new MediaMuxer(pfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

        audioOn = setupAudio();

        vd = mirror60(w, h, dpi, input);
        if (vd == null)
            vd = mp.createVirtualDisplay("ztune-rec", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    input, null, null);

        recording = true;
        startedAt = System.currentTimeMillis();
        vThread = new Thread(new Runnable() { public void run() { drain(venc, true); } }, "zt-rec-v");
        vThread.start();
        if (audioOn) {
            aThread = new Thread(new Runnable() { public void run() { audioLoop(); } }, "zt-rec-a");
            aThread.start();
        }
        toast("Recording" + (audioOn ? "" : " (no game audio)"));
    }

    /**
     * The screen runs at 120 Hz, and a normal mirror makes SurfaceFlinger redraw the recording copy
     * 120 times a second on the GPU, fighting the game. Android 14+ can cap that copy at 60 Hz, which
     * halves the extra GPU work. The call is not public, so it goes through reflection (Shizuku adds a
     * hidden-API exemption for it); null = not available, use the normal mirror.
     */
    private VirtualDisplay mirror60(int w, int h, int dpi, Surface input) {
        if (android.os.Build.VERSION.SDK_INT < 34) return null;
        try {
            Class<?> cfgClass = Class.forName("android.hardware.display.VirtualDisplayConfig");
            Class<?> bc = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
            Object b = bc.getConstructor(String.class, int.class, int.class, int.class).newInstance("ztune-rec", w, h, dpi);
            bc.getMethod("setFlags", int.class).invoke(b, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);
            bc.getMethod("setSurface", Surface.class).invoke(b, input);
            bc.getMethod("setRequestedRefreshRate", float.class).invoke(b, (float) FPS);
            Object cfg = bc.getMethod("build").invoke(b);
            java.lang.reflect.Method m = MediaProjection.class.getMethod("createVirtualDisplay",
                    cfgClass, VirtualDisplay.Callback.class, Handler.class);
            VirtualDisplay v = (VirtualDisplay) m.invoke(mp, cfg, null, null);
            Log.i(TAG, "mirror capped at " + FPS + " Hz");
            return v;
        } catch (Throwable t) {
            Log.w(TAG, "60 Hz mirror not available, using normal mirror", t);
            return null;
        }
    }

    private static int even(float v) { int i = Math.round(v); return i - (i % 2); }

    private boolean setupAudio() {
        try {
            AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mp)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                    .build();
            AudioFormat af = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build();
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            ar = new AudioRecord.Builder().setAudioFormat(af).setBufferSizeInBytes(Math.max(min * 2, 16384))
                    .setAudioPlaybackCaptureConfig(cfg).build();
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) { ar.release(); ar = null; return false; }

            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2);
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            f.setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BPS);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            aenc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            aenc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            aenc.start();
            ar.startRecording();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "no audio capture", t);
            if (ar != null) { ar.release(); ar = null; }
            return false;
        }
    }

    // ---------------- encode loops ----------------

    private void audioLoop() {
        byte[] pcm = new byte[4096];
        long base = -1, frames = 0;
        boolean eosSent = false;
        Thread drainer = new Thread(new Runnable() { public void run() { drain(aenc, false); } }, "zt-rec-ad");
        drainer.start();
        try {
            while (!eosSent) {
                int idx = aenc.dequeueInputBuffer(10_000);
                if (idx < 0) continue;
                ByteBuffer in = aenc.getInputBuffer(idx);
                in.clear();
                int n = stopping ? 0 : ar.read(pcm, 0, Math.min(pcm.length, in.remaining()));
                if (base < 0) base = System.nanoTime() / 1000;
                long pts = base + frames * 1_000_000L / RATE;
                if (stopping || n < 0) {
                    aenc.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    eosSent = true;
                } else {
                    in.put(pcm, 0, n);
                    aenc.queueInputBuffer(idx, 0, n, pts, 0);
                    frames += n / 4;   // 16-bit stereo
                }
            }
            drainer.join(3000);
        } catch (Throwable t) {
            Log.w(TAG, "audio loop", t);
        }
    }

    private void drain(MediaCodec codec, boolean video) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (true) {
                int idx = codec.dequeueOutputBuffer(info, 10_000);
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    addTrack(codec.getOutputFormat(), video);
                    continue;
                }
                if (idx < 0) continue;
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                if (info.size > 0 && waitMuxer()) {
                    ByteBuffer out = codec.getOutputBuffer(idx);
                    out.position(info.offset);
                    out.limit(info.offset + info.size);
                    synchronized (lock) {
                        if (muxing) muxer.writeSampleData(video ? vTrack : aTrack, out, info);
                    }
                }
                codec.releaseOutputBuffer(idx, false);
                if (eos) break;
            }
        } catch (Throwable t) {
            Log.w(TAG, "drain " + (video ? "video" : "audio"), t);
        }
    }

    private void addTrack(MediaFormat f, boolean video) {
        synchronized (lock) {
            if (video) vTrack = muxer.addTrack(f); else aTrack = muxer.addTrack(f);
            if (vTrack >= 0 && (!audioOn || aTrack >= 0)) {
                muxer.start();
                muxing = true;
                lock.notifyAll();
            }
        }
    }

    private boolean waitMuxer() throws InterruptedException {
        synchronized (lock) {
            long until = System.currentTimeMillis() + 2000;
            while (!muxing && System.currentTimeMillis() < until && !stopping) lock.wait(100);
            return muxing;
        }
    }

    // ---------------- stop ----------------

    private void finishAsync() {
        if (stopping) return;
        stopping = true;
        new Thread(new Runnable() { public void run() { cleanup(true); } }, "zt-rec-stop").start();
    }

    private void cleanup(boolean save) {
        stopping = true;
        recording = false;
        try { if (venc != null) venc.signalEndOfInputStream(); } catch (Throwable ignored) { }
        try { if (vThread != null) vThread.join(3000); } catch (Throwable ignored) { }
        try { if (aThread != null) aThread.join(3000); } catch (Throwable ignored) { }
        boolean ok;
        synchronized (lock) {
            ok = muxing;
            try { if (muxing) muxer.stop(); } catch (Throwable t) { ok = false; }
            try { if (muxer != null) muxer.release(); } catch (Throwable ignored) { }
            muxing = false;
        }
        try { if (vd != null) vd.release(); } catch (Throwable ignored) { }
        try { if (venc != null) { venc.stop(); venc.release(); } } catch (Throwable ignored) { }
        try { if (aenc != null) { aenc.stop(); aenc.release(); } } catch (Throwable ignored) { }
        try { if (ar != null) { ar.stop(); ar.release(); } } catch (Throwable ignored) { }
        try { if (mp != null) mp.stop(); } catch (Throwable ignored) { }
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        if (uri != null) {
            ContentResolver cr = getContentResolver();
            if (ok && save) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.IS_PENDING, 0);
                cr.update(uri, cv, null, null);
                long secs = (System.currentTimeMillis() - startedAt) / 1000;
                toast("Saved " + secs / 60 + ":" + String.format(Locale.US, "%02d", secs % 60)
                        + " clip to Movies/STAGE Z-Tune");
            } else {
                cr.delete(uri, null, null);
            }
        }
        main.post(new Runnable() {
            public void run() {
                stopForeground(true);
                stopSelf();
            }
        });
    }

    private void toast(final String s) {
        main.post(new Runnable() { public void run() { Toast.makeText(RecorderService.this, s, Toast.LENGTH_SHORT).show(); } });
    }
}
