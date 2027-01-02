package com.m7md.sky;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class VoiceWakeService extends Service {
    public static final String ACTION_STATUS="com.m7md.sky.VOICE_STATUS", EXTRA_MESSAGE="message";
    public static final String ACTION_PROCESS_TEXT="com.m7md.sky.PROCESS_TEXT", EXTRA_TEXT="recognized_text";
    private static final String CHANNEL="m7md_voice";
    private static final String MODEL_URL="https://huggingface.co/rhasspy/vosk-models/resolve/main/ar/vosk-model-ar-mgb2-0.4.zip";
    private static final String LOCAL_LLM_URL="http://127.0.0.1:8081/v1/chat/completions";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean active=false, wakeHandled=false, processingQuestion=false;
    private Model model;
    private TextToSpeech tts;
    private boolean ttsReady=false;
    private Thread worker;
    private AudioRecord recorder;
    private final Runnable resumeAfterAnswer=()->{
        if(active){
            processingQuestion=false;
            wakeHandled=true;
            // Keep the conversation open after the first wake word.
            // If no follow-up question is spoken, the question listener
            // times out and returns to wake-word listening.
            startQuestionListening();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        if(Build.VERSION.SDK_INT>=26) {
            NotificationChannel ch=new NotificationChannel(CHANNEL,"استماع M7MD SKY",NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        Intent stop=new Intent(this,VoiceWakeService.class).setAction("STOP");
        PendingIntent pi=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder nb=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        startForeground(8,nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("M7MD SKY").setContentText("تهيئة الاستماع الصوتي")
            .setOngoing(true).addAction(android.R.drawable.ic_media_pause,"إيقاف الاستماع",pi).build());
        tts=new TextToSpeech(this,status->{
            if(status==TextToSpeech.SUCCESS) {
                int result=tts.setLanguage(new Locale("ar","IQ"));
                if(result==TextToSpeech.LANG_MISSING_DATA||result==TextToSpeech.LANG_NOT_SUPPORTED)
                    result=tts.setLanguage(new Locale("ar"));
                ttsReady=result!=TextToSpeech.LANG_MISSING_DATA&&result!=TextToSpeech.LANG_NOT_SUPPORTED;
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) {
                        if("wake_prompt".equals(id)) handler.postDelayed(()->startQuestionListening(),300);
                        else if("ai_answer".equals(id)) {
                            handler.removeCallbacks(resumeAfterAnswer);
                            handler.postDelayed(resumeAfterAnswer,500);
                        }
                    }
                    @Override public void onError(String id) {
                        if("wake_prompt".equals(id)) handler.post(()->startQuestionListening());
                        else if("ai_answer".equals(id)) {
                            handler.removeCallbacks(resumeAfterAnswer);
                            handler.post(resumeAfterAnswer);
                        }
                    }
                });
            }
        });
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&"STOP".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if(intent!=null&&ACTION_PROCESS_TEXT.equals(intent.getAction())) {
            String spoken=intent.getStringExtra(EXTRA_TEXT);
            if(spoken!=null&&!spoken.trim().isEmpty()) {
                processRecognizedText(spoken.trim());
            }
            return START_NOT_STICKY;
        }
        if(active) return START_NOT_STICKY;
        active=true;
        new Thread(this::prepareModel,"VoskModelSetup").start();
        return START_NOT_STICKY;
    }

    private void prepareModel() {
        try {
            File base=new File(getFilesDir(),"vosk-ar-model");
            File modelDir=findModel(base);
            if(modelDir==null) {
                report("أول تشغيل: جارٍ تنزيل نموذج العربية. اترك التطبيق يعمل والإنترنت متصلاً.");
                if(!base.exists()&&!base.mkdirs()) throw new IOException("تعذر إنشاء مجلد النموذج");
                File zip=new File(getCacheDir(),"vosk-ar-model.zip");
                downloadModel(zip); unzip(zip,base); zip.delete();
                modelDir=findModel(base);
            }
            if(modelDir==null) throw new IOException("ملفات النموذج غير مكتملة");
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            model=new Model(modelDir.getAbsolutePath());
            if(active) {
                report("النموذج العربي جاهز — قل: سكاي");
                startListening();
            }
        } catch(Exception e) {
            report("تعذر تجهيز التعرف الصوتي: "+e.getMessage());
            stopSelf();
        }
    }

    private File findModel(File root) {
        if(!root.exists()) return null;
        File[] files=root.listFiles();
        if(files==null) return null;
        for(File f:files) if(f.isDirectory()) {
            if(new File(f,"am/final.mdl").isFile()&&new File(f,"conf").isDirectory()) return f;
            File nested=findModel(f); if(nested!=null) return nested;
        }
        return null;
    }

    private void downloadModel(File destination) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(MODEL_URL).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(60000); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent","M7MD-SKY-Android");
        try {
            int code=c.getResponseCode();
            if(code<200||code>=300) throw new IOException("فشل تنزيل النموذج: "+code);
            try(InputStream in=new BufferedInputStream(c.getInputStream());
                OutputStream out=new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] b=new byte[32768]; int n;
                while(active&&(n=in.read(b))!=-1) out.write(b,0,n);
                if(!active) throw new IOException("تم إيقاف التنزيل");
            }
        } finally { c.disconnect(); }
    }

    private void unzip(File zip,File destination) throws IOException {
        String root=destination.getCanonicalPath()+File.separator;
        try(ZipInputStream in=new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry e; byte[] b=new byte[32768];
            while(active&&(e=in.getNextEntry())!=null) {
                File outFile=new File(destination,e.getName());
                if(!outFile.getCanonicalPath().startsWith(root)) throw new IOException("مسار ملف غير صالح");
                if(e.isDirectory()) outFile.mkdirs();
                else {
                    File parent=outFile.getParentFile(); if(parent!=null) parent.mkdirs();
                    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(outFile))) {
                        int n; while((n=in.read(b))!=-1) out.write(b,0,n);
                    }
                }
                in.closeEntry();
            }
        }
        if(!active) throw new IOException("تم إيقاف فك ضغط النموذج");
    }

    private void startListening() {
        if(!active||model==null||wakeHandled||processingQuestion) return;
        wakeHandled=false;
        startCapture(false);
    }

    private void startQuestionListening() {
        if(!active||model==null||processingQuestion) return;
        wakeHandled=true; processingQuestion=true;
        report("أسمع سؤالك الآن...");
        startCapture(true);
    }

    private void startCapture(boolean questionMode) {
        worker=new Thread(()->captureLoop(questionMode),questionMode?"VoskQuestion":"VoskWake");
        worker.start();
    }

    private void captureLoop(boolean questionMode) {
        Recognizer recognizer=null; AudioRecord local=null; String question=null;
        try {
            recognizer=new Recognizer(model,16000.0f);
            int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0) throw new IOException("إعداد المايكروفون غير مدعوم");
            int size=Math.max(min,8192);
            local=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,
                AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,size);
            if(local.getState()!=AudioRecord.STATE_INITIALIZED) throw new IOException("تعذر تشغيل المايكروفون");
            recorder=local; local.startRecording();
            short[] audio=new short[size/2];
            long deadline=SystemClock.elapsedRealtime()+(questionMode?60000:Long.MAX_VALUE/4);
            while(active && SystemClock.elapsedRealtime()<deadline) {
                int count=local.read(audio,0,audio.length);
                if(count<=0) continue;
                byte[] bytes=new byte[count*2];
                for(int i=0;i<count;i++){bytes[i*2]=(byte)(audio[i]&255);bytes[i*2+1]=(byte)((audio[i]>>8)&255);}
                if(recognizer.acceptWaveForm(bytes,bytes.length)) {
                    String result=recognizer.getResult();
                    if(questionMode) {
                        JSONObject obj=new JSONObject(result);
                        String text=obj.optString("text","").trim();
                        if(text.length()>1){question=text;break;}
                    } else if(checkWake(result)) break;
                } else if(!questionMode && checkWake(recognizer.getPartialResult())) break;
            }
        } catch(Exception e) {
            if(active) report("مشكلة بالاستماع: "+e.getMessage());
        } finally {
            if(local!=null){try{local.stop();}catch(Exception ignored){}local.release();}
            if(recognizer!=null) recognizer.close();
            if(recorder==local) recorder=null;
        }
        if(questionMode && active) {
            if(question!=null) askLocalModel(question);
            else {
                report("ما سمعت السؤال. قل سكاي وحاول مرة ثانية.");
                processingQuestion=false; wakeHandled=false; startListening();
            }
        }
    }

    private boolean checkWake(String json) {
        try {
            JSONObject obj=new JSONObject(json);
            String text=obj.optString("text",obj.optString("partial",""));
            String normalized=text.replaceAll("[\\p{Punct}\\s\\p{M}]","");
            if(normalized.contains("سكاي")||normalized.contains("سكاى")) {
                wakeHandled=true;
                report("نعم، تفضل. أسمعك.");
                if(ttsReady) tts.speak("نعم، تفضل. أسمعك.",TextToSpeech.QUEUE_FLUSH,null,"wake_prompt");
                else handler.postDelayed(()->startQuestionListening(),1800);
                return true;
            }
        } catch(Exception ignored) {}
        return false;
    }

    private boolean handlePhoneCommand(String question) {
        String q = question == null ? "" : question.trim().toLowerCase(new Locale("ar"));
        String compact = q.replaceAll("[\\p{Punct}\\s\\p{M}]", "");
        String command = null;

        if ((compact.contains("تيكتوك") || compact.contains("تيك توك")) && (compact.contains("افتح") || compact.contains("شغل") || compact.contains("روح"))) {
            return launchApp("com.zhiliaoapp.musically", "com.zhiliaoapp.musically.go", "تيك توك");
        } else if (compact.contains("يوتيوب") && (compact.contains("افتح") || compact.contains("شغل") || compact.contains("روح"))) {
            return launchApp("com.google.android.youtube", null, "يوتيوب");
        } else if (compact.contains("افتحالكاميرا") || compact.contains("شغلالكاميرا")) {
            Intent camera = new Intent("android.media.action.IMAGE_CAPTURE");
            camera.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(camera); report("فتحت الكاميرا."); }
            catch (Exception e) { report("ما كدرت أفتح الكاميرا."); }
            return true;
        } else if (compact.contains("ارفعالصوت") || compact.contains("عليالصوت") || compact.contains("زيدالصوت")) {
            adjustVolume(AudioManager.ADJUST_RAISE); return true;
        } else if (compact.contains("اخفضالصوت") || compact.contains("وطيالصوت") || compact.contains("نقصالصوت")) {
            adjustVolume(AudioManager.ADJUST_LOWER); return true;
        } else if (compact.contains("اكتمالصوت") || compact.contains("اسكتالصوت")) {
            adjustVolume(AudioManager.ADJUST_MUTE); return true;
        } else if (compact.contains("افتحالرئيسية") || compact.equals("للرئيسية") || compact.equals("هوم")) {
            command = "HOME";
        } else if (compact.contains("التطبيقاتالاخيرة") || compact.contains("افتحالتطبيقات")) {
            command = "RECENTS";
        } else if (compact.contains("افتحالاشعارات")) {
            command = "NOTIFICATIONS";
        } else if (compact.contains("الاعداداتالسريعة")) {
            command = "QUICK_SETTINGS";
        } else if (compact.contains("وقفالفيديو") || compact.contains("وقفالمقطع") || compact.contains("ايقافالفيديو") || compact.contains("شغلالفيديو") || compact.contains("كملالفيديو") || compact.contains("استمر")) {
            command = "MEDIA_PLAY_PAUSE";
        } else if (compact.contains("سكيب") || compact.contains("المقطعالتالي") || compact.contains("الفيديوالتالي") || compact.equals("التالي")) {
            command = "NEXT_VIDEO";
        } else if (compact.equals("ارجع") || compact.contains("رجوع") || compact.contains("ارجعللخلف")) {
            command = "BACK";
        } else if (compact.contains("ادخلكومنتات") || compact.contains("افتحالتعليقات") || compact.contains("التعليقات")) {
            command = "OPEN_COMMENTS";
        } else if (compact.contains("انشرالتعليق") || compact.equals("انشر") || compact.equals("اضغطعلىنشر")) {
            command = "PUBLISH_COMMENT";
        } else if (q.startsWith("اكتب ") || q.startsWith("اكتبلي ") || q.startsWith("اكتب لي ")) {
            String value = q.replaceFirst("^اكتب(?:لي| لي)?\\s*", "").trim();
            if (value.isEmpty()) { report("شنو النص اللي تريد أكتبه؟"); return true; }
            command = "TYPE:" + value;
        }
        if (command == null) return false;
        Intent action = new Intent(TouchControlService.ACTION_CONTROL).setPackage(getPackageName());
        action.putExtra(TouchControlService.EXTRA_COMMAND, command);
        sendBroadcast(action);
        if ("NEXT_VIDEO".equals(command)) report("أنتقل للمقطع التالي.");
        else if ("BACK".equals(command)) report("رجعت للخلف.");
        else if ("HOME".equals(command)) report("رجعت للشاشة الرئيسية.");
        else if ("RECENTS".equals(command)) report("فتحت التطبيقات الأخيرة.");
        else if ("NOTIFICATIONS".equals(command)) report("فتحت الإشعارات.");
        else if ("QUICK_SETTINGS".equals(command)) report("فتحت الإعدادات السريعة.");
        else if ("OPEN_COMMENTS".equals(command)) report("أحاول أفتح التعليقات.");
        else if ("PUBLISH_COMMENT".equals(command)) report("أحاول نشر التعليق الموجود في خانة التعليق.");
        else report("كتبت النص في خانة الكتابة إذا كانت مفتوحة. ما راح أنشره بدون أمرك.");
        return true;
    }

    private boolean launchApp(String packageName, String fallbackPackage, String appName) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null && fallbackPackage != null)
            launch = getPackageManager().getLaunchIntentForPackage(fallbackPackage);
        if (launch == null) { report("ما لكيت تطبيق " + appName + " مثبت."); return true; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(launch); report("فتحت " + appName + "."); }
        catch (Exception e) { report("ما كدرت أفتح " + appName + "."); }
        return true;
    }

    private void adjustVolume(int direction) {
        AudioManager audio = (AudioManager)getSystemService(AUDIO_SERVICE);
        if (audio == null) { report("التحكم بالصوت غير متاح."); return; }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        if (direction == AudioManager.ADJUST_RAISE) report("رفعت الصوت.");
        else if (direction == AudioManager.ADJUST_LOWER) report("خفضت الصوت.");
        else report("كتمت صوت الوسائط.");
    }

    private void processRecognizedText(String text) {
        if(handlePhoneCommand(text)) {
            if(active) handler.postDelayed(()->startListening(),700);
        } else {
            askLocalModel(text);
        }
    }

    private void askLocalModel(String question) {
        if (handlePhoneCommand(question)) {
            processingQuestion=false;
            wakeHandled=false;
            handler.postDelayed(() -> startListening(), 700);
            return;
        }
        report("جارٍ التفكير محلياً على الهاتف...");
        new Thread(()->{
            HttpURLConnection c=null;
            try {
                JSONObject body=new JSONObject();
                body.put("model","local-model");
                body.put("temperature",0.7);
                body.put("max_tokens",400);
                org.json.JSONArray messages=new org.json.JSONArray();
                messages.put(new JSONObject().put("role","system")
                    .put("content","أنت M7MD SKY، مساعد صوتي عراقي من البصرة. اسمك M7MD SKY وليس اسم المستخدم. خاطب المستخدم باحترام. تكلم بالعربية العراقية البصرية الطبيعية، وتجنب اللهجات الأخرى. اجعل إجاباتك مختصرة وواضحة، ولا تخترع معلومات."));
                messages.put(new JSONObject().put("role","user").put("content",question));
                body.put("messages",messages);
                c=(HttpURLConnection)new URL(LOCAL_LLM_URL).openConnection();
                c.setRequestMethod("POST"); c.setConnectTimeout(5000); c.setReadTimeout(120000);
                c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                byte[] payload=body.toString().getBytes(StandardCharsets.UTF_8);
                try(OutputStream out=c.getOutputStream()){out.write(payload);}
                int code=c.getResponseCode();
                InputStream stream=code>=200&&code<300?c.getInputStream():c.getErrorStream();
                StringBuilder response=new StringBuilder();
                if(stream!=null) try(BufferedReader reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){
                    String line; while((line=reader.readLine())!=null) response.append(line);
                }
                if(code<200||code>=300) throw new IOException("خطأ الخادم المحلي ("+code+"): "+response);
                JSONObject result=new JSONObject(response.toString());
                String answer=result.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").optString("content","ما حصلت جواب.");
                answer=answer.trim();
                if(answer.isEmpty()) answer="ما حصلت جواب.";
                report(answer);
                if(ttsReady) {
                    int speakResult=tts.speak(answer,TextToSpeech.QUEUE_FLUSH,null,"ai_answer");
                    if(speakResult==TextToSpeech.ERROR) handler.postDelayed(resumeAfterAnswer,1000);
                    else handler.postDelayed(resumeAfterAnswer,30000);
                } else handler.postDelayed(resumeAfterAnswer,5000);
            } catch(Exception e) {
                String message=e instanceof java.net.ConnectException || e instanceof java.net.SocketException
                    ? "تعذر الاتصال بالمحرك المحلي. تأكد أن llama-server يعمل في Termux على المنفذ 8081."
                    : "تعذر الحصول على جواب محلي: "+e.getMessage();
                report(message);
                if(ttsReady) {
                    int speakResult=tts.speak(message,TextToSpeech.QUEUE_FLUSH,null,"ai_answer");
                    if(speakResult==TextToSpeech.ERROR) handler.postDelayed(resumeAfterAnswer,1000);
                    else handler.postDelayed(resumeAfterAnswer,30000);
                } else handler.postDelayed(resumeAfterAnswer,3000);
            } finally { if(c!=null)c.disconnect(); }
        },"LocalAIRequest").start();
    }

    private void report(String message) {
        Intent b=new Intent(ACTION_STATUS).setPackage(getPackageName()).putExtra(EXTRA_MESSAGE,message);
        sendBroadcast(b);
        Notification.Builder nb=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        getSystemService(NotificationManager.class).notify(8,nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("M7MD SKY").setContentText(message).setOngoing(true).build());
    }

    @Override public void onDestroy() {
        active=false; handler.removeCallbacksAndMessages(null);
        if(recorder!=null){try{recorder.stop();}catch(Exception ignored){}}
        if(worker!=null)worker.interrupt();
        if(tts!=null){tts.stop();tts.shutdown();}
        if(model!=null)model.close();
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}