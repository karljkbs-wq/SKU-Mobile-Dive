package com.m7md.sky;

import android.app.Activity;
import android.content.*;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.widget.*;
import java.util.ArrayList;

// M7MD SKY V2: screen capture service is included in the same package.
public class MainActivity extends Activity {
    private static final int VOICE_REQUEST = 41;
    private static final int SCREEN_REQUEST = 42;
    private TextView status;
    private LinearLayout root;
    private ImageView preview;
    private final BroadcastReceiver captureReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String path = intent.getStringExtra(ScreenCaptureService.EXTRA_PATH);
            if (path != null) {
                preview.setImageBitmap(BitmapFactory.decodeFile(path));
                preview.setVisibility(android.view.View.VISIBLE);
                status.setText("تم التقاط صورة من الشاشة بموافقتك. الصورة محفوظة محلياً داخل التطبيق ولم تُرسل إلى أي خادم.");
            }
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(9, 14, 27));
        getWindow().setNavigationBarColor(Color.rgb(9, 14, 27));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 30, 24, 24);
        root.setBackgroundColor(Color.rgb(9, 14, 27));
        root.setGravity(Gravity.TOP);
        TextView logo = new TextView(this);
        logo.setText("M7MD SKY"); logo.setTextSize(30); logo.setTextColor(Color.WHITE); logo.setGravity(Gravity.CENTER);
        logo.setTypeface(null, 1); root.addView(logo, match());
        TextView sub = new TextView(this);
        sub.setText("ANDROID AI ASSISTANT"); sub.setTextColor(Color.rgb(90, 190, 255)); sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 8, 0, 24); root.addView(sub, match());
        status = new TextView(this);
        status.setText("جاهز — اختر ميزة للبدء"); status.setTextColor(Color.WHITE); status.setTextSize(16);
        status.setGravity(Gravity.CENTER); status.setPadding(12, 18, 12, 18);
        status.setBackgroundColor(Color.rgb(24, 34, 54)); root.addView(status, match());
        addButton("🎙️  الأوامر الصوتية", v -> startVoice());
        addButton("📱  مشاركة الشاشة", v -> requestScreenCapture());
        addButton("👆  التحكم باللمس", v -> status.setText("التحكم باللمس يحتاج خدمة وصول يفعّلها المستخدم يدوياً من إعدادات أندرويد. غير مفعّل حالياً."));
        addButton("💬  المساعد الذكي", v -> status.setText("التقاط الشاشة المحلي جاهز. ربط الذكاء الاصطناعي يحتاج خادماً آمناً لحماية مفتاح API."));
        preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams imageParams = match(); imageParams.topMargin = 14;
        root.addView(preview, imageParams);
        TextView note = new TextView(this);
        note.setText("الخصوصية أولاً: لا تسجيل أو إرسال خفي. مشاركة الشاشة تتطلب موافقة أندرويد، واللقطة التجريبية تبقى على الجهاز.");
        note.setTextColor(Color.LTGRAY); note.setGravity(Gravity.CENTER); note.setPadding(8, 20, 8, 0); root.addView(note, match());
        setContentView(root);
        IntentFilter filter = new IntentFilter(ScreenCaptureService.ACTION_CAPTURED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(captureReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(captureReceiver, filter);
    }

    private LinearLayout.LayoutParams match() { return new LinearLayout.LayoutParams(-1, -2); }
    private void addButton(String label, android.view.View.OnClickListener click) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); b.setTextSize(16);
        LinearLayout.LayoutParams p = match(); p.topMargin = 12; root.addView(b, p); b.setOnClickListener(click);
    }
    private void requestScreenCapture() {
        MediaProjectionManager manager = (MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_REQUEST);
    }
    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-IQ");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "احچي الأمر");
        try { startActivityForResult(i, VOICE_REQUEST); }
        catch (Exception e) { status.setText("التعرّف الصوتي غير متوفر على هذا الجهاز حالياً."); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SCREEN_REQUEST) {
            if (result == RESULT_OK && data != null) {
                Intent service = new Intent(this, ScreenCaptureService.class);
                service.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result);
                service.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
                status.setText("تم منح الإذن. جارٍ التقاط لقطة واحدة...");
            } else status.setText("تم إلغاء مشاركة الشاشة. لم يتم التقاط أي شيء.");
        } else if (request == VOICE_REQUEST && result == RESULT_OK && data != null) {
            ArrayList<String> words = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (words != null && !words.isEmpty()) status.setText("سمعت: " + words.get(0) + "\nسيتم ربط الأوامر بوظائف المساعد في المرحلة التالية.");
        }
    }
    @Override protected void onDestroy() {
        try { unregisterReceiver(captureReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}