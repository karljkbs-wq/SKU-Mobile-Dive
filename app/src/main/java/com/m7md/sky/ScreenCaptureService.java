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
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_RESULT_DATA = "resultData";
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private boolean saved = false;

    @Override public void onCreate() {
        super.onCreate();
        String channel = "m7md_screen_capture";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(channel, "مشاركة الشاشة", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
        Notification n = new Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("M7MD SKY")
            .setContentText("التقاط الشاشة بموافقتك جارٍ")
            .setOngoing(true).build();
        startForeground(7, n);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        int code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY; }
        MediaProjectionManager manager = (MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = manager.getMediaProjection(code, data);
        if (projection == null) { stopSelf(); return START_NOT_STICKY; }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { cleanup(); stopSelf(); }
        }, new Handler(Looper.getMainLooper()));
        WindowManager wm = (WindowManager)getSystemService(WINDOW_SERVICE);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int width = dm.widthPixels, height = dm.heightPixels, density = dm.densityDpi;
        reader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> saveOneFrame(), new Handler(Looper.getMainLooper()));
        display = projection.createVirtualDisplay("M7MD-SKY-Capture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        return START_NOT_STICKY;
    }

    private void saveOneFrame() {
        if (saved || reader == null) return;
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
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
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out);
            }
            padded.recycle(); bitmap.recycle();
            saved = true;
            Intent result = new Intent(ACTION_CAPTURED);
            result.setPackage(getPackageName());
            result.putExtra(EXTRA_PATH, file.getAbsolutePath());
            sendBroadcast(result);
            new Handler(Looper.getMainLooper()).postDelayed(() -> { cleanup(); stopSelf(); }, 250);
        } catch (Exception ignored) {
            cleanup(); stopSelf();
        } finally {
            if (image != null) image.close();
        }
    }

    private void cleanup() {
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (projection != null) { projection.stop(); projection = null; }
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    @Override public void onDestroy() { cleanup(); super.onDestroy(); }
    @Override public android.os.IBinder onBind(Intent intent) { return null; }
}