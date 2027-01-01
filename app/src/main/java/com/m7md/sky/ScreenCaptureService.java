package com.m7md.sky;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.view.WindowManager;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

public class ScreenCaptureService extends Service {
    public static final String ACTION_CAPTURED = "com.m7md.sky.SCREEN_CAPTURED";
    public static final String ACTION_STOP = "com.m7md.sky.STOP_SCREEN_SHARE";
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_RESULT_DATA = "resultData";
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private long lastFrameMs = 0;
    private boolean capturing = false;

    @Override public void onCreate() {
        super.onCreate();
        String channel = "m7md_screen_capture";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(channel, "مشاركة الشاشة", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
        Intent stopIntent = new Intent(this, ScreenCaptureService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 71, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("M7MD SKY — مشاركة الشاشة")
            .setContentText("مشاركة الشاشة مستمرة بموافقتك")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "إيقاف المشاركة", stopPending)
            .build();
        startForeground(7, n);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection != null) return START_NOT_STICKY;
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        int code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY; }
        MediaProjectionManager manager = (MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = manager.getMediaProjection(code, data);
        if (projection == null) { stopSelf(); return START_NOT_STICKY; }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, new Handler(Looper.getMainLooper()));
        WindowManager wm = (WindowManager)getSystemService(WINDOW_SERVICE);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int width = dm.widthPixels, height = dm.heightPixels, density = dm.densityDpi;
        reader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> saveFrame(), new Handler(Looper.getMainLooper()));
        display = projection.createVirtualDisplay("M7MD-SKY-Live-Capture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        if (display == null) { stopSelf(); return START_NOT_STICKY; }
        return START_NOT_STICKY;
    }

    private void saveFrame() {
        if (capturing || reader == null) return;
        Image image = null;
        capturing = true;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastFrameMs < 1000) return;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride(), rowStride = plane.getRowStride();
            int rowPadding = rowStride - pixelStride * image.getWidth();
            Bitmap padded = Bitmap.createBitmap(image.getWidth() + rowPadding / pixelStride,
                image.getHeight(), Bitmap.Config.ARGB_8888);
            padded.copyPixelsFromBuffer(buffer);
            Bitmap bitmap = Bitmap.createBitmap(padded, 0, 0, image.getWidth(), image.getHeight());
            File file = new File(getCacheDir(), "m7md_sky_screen.jpg");
            try (FileOutputStream out = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 72, out);
            }
            padded.recycle();
            bitmap.recycle();
            lastFrameMs = now;
            Intent result = new Intent(ACTION_CAPTURED);
            result.setPackage(getPackageName());
            result.putExtra(EXTRA_PATH, file.getAbsolutePath());
            sendBroadcast(result);
        } catch (Exception ignored) {
            // Keep the visible sharing session alive; the user can stop it from the app or notification.
        } finally {
            if (image != null) image.close();
            capturing = false;
        }
    }

    private void cleanup() {
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (projection != null) {
            MediaProjection old = projection;
            projection = null;
            old.stop();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    @Override public void onDestroy() { cleanup(); super.onDestroy(); }
    @Override public android.os.IBinder onBind(Intent intent) { return null; }
}