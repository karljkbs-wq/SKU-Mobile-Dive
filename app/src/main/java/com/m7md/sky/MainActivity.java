package com.m7md.sky;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.graphics.Color;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int VOICE_REQUEST = 41;
    private TextView status;
    private LinearLayout root;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(9, 14, 27));
        getWindow().setNavigationBarColor(Color.rgb(9, 14, 27));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 42, 24, 24);
        root.setBackgroundColor(Color.rgb(9, 14, 27));
        root.setGravity(Gravity.TOP);

        TextView logo = new TextView(this);
        logo.setText("M7MD SKY"); logo.setTextSize(30); logo.setTextColor(Color.WHITE); logo.setGravity(Gravity.CENTER);
        logo.setTypeface(null, 1); root.addView(logo, match());
        TextView sub = new TextView(this);
        sub.setText("ANDROID AI ASSISTANT"); sub.setTextColor(Color.rgb(90, 190, 255)); sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 8, 0, 32); root.addView(sub, match());

        status = new TextView(this);
        status.setText("جاهز — اختر ميزة للبدء"); status.setTextColor(Color.WHITE); status.setTextSize(16);
        status.setGravity(Gravity.CENTER); status.setPadding(12, 20, 12, 20);
        status.setBackgroundColor(Color.rgb(24, 34, 54)); root.addView(status, match());
        addButton("🎙️  الأوامر الصوتية", v -> startVoice());
        addButton("📱  مشاركة الشاشة", v -> status.setText("مشاركة الشاشة ستطلب إذن أندرويد قبل بدء أي التقاط. هذه النسخة التمهيدية لا تبث الشاشة بعد."));
        addButton("👆  التحكم باللمس", v -> status.setText("التحكم باللمس غير مفعّل بعد. لن يتم تنفيذ أي نقر أو سحب دون موافقة واضحة من المستخدم."));
        addButton("💬  المساعد الذكي", v -> status.setText("واجهة المساعد جاهزة مبدئياً. ربط نموذج الذكاء الاصطناعي يحتاج إعداد API آمن."));
        TextView note = new TextView(this);
        note.setText("الخصوصية أولاً: لا تسجيل أو مشاركة خفية. أي صلاحية مستقبلية ستكون واضحة وبموافقتك.");
        note.setTextColor(Color.LTGRAY); note.setGravity(Gravity.CENTER); note.setPadding(8, 28, 8, 0); root.addView(note, match());
        setContentView(root);
    }

    private LinearLayout.LayoutParams match() { return new LinearLayout.LayoutParams(-1, -2); }
    private void addButton(String label, android.view.View.OnClickListener click) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); b.setTextSize(16);
        LinearLayout.LayoutParams p = match(); p.topMargin = 14; root.addView(b, p); b.setOnClickListener(click);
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
        if (request == VOICE_REQUEST && result == RESULT_OK && data != null) {
            ArrayList<String> words = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (words != null && !words.isEmpty()) status.setText("سمعت: " + words.get(0) + "\nالأوامر الصوتية ستُربط بوظائف التطبيق في المرحلة التالية.");
        }
    }
}
