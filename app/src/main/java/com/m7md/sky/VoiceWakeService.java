package com.m7md.sky;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class VoiceWakeService extends Service {
    public static final String ACTION_STATUS="com.m7md.sky.VOICE_STATUS", EXTRA_MESSAGE="message";
    private static final String CHANNEL="m7md_voice";
    private static final String MODEL_URL="https://huggingface.co/rhasspy/vosk-models/resolve/main/ar/vosk-model-ar-mgb2-0.4.zip";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean active=false, wakeHandled=false;
    private Model model;
    private TextToSpeech tts;
    private boolean ttsReady=false;
    private Thread worker;
    private AudioRecord recorder;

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
            }
        });
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&"STOP".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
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
                report("أول تشغيل: جارٍ تنزيل نموذج العربية (حوالي 333 ميغابايت). اترك التطبيق يعمل والإنترنت متصلاً.");
                if(!base.exists()&&!base.mkdirs()) throw new IOException("تعذر إنشاء مجلد النموذج");
                File zip=new File(getCacheDir(),"vosk-ar-model.zip");
                downloadModel(zip);
                unzip(zip,base);
                zip.delete();
                modelDir=findModel(base);
            }
            if(modelDir==null) throw new IOException("ملفات النموذج غير مكتملة");
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            model=new Model(modelDir.getAbsolutePath());
            if(active) {
                report("النموذج العربي جاهز — الاستماع المحلي يعمل. قل: يا الجابري");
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
        for(File f:files) {
            if(f.isDirectory()) {
                if(new File(f,"am/final.mdl").isFile() && new File(f,"conf").isDirectory()) return f;
                File nested=findModel(f);
                if(nested!=null) return nested;
            }
        }
        return null;
    }

    private void downloadModel(File destination) throws IOException {
        HttpURLConnection connection=(HttpURLConnection)new URL(MODEL_URL).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent","M7MD-SKY-Android");
        try {
            int code=connection.getResponseCode();
            if(code<200||code>=300) throw new IOException("فشل تنزيل النموذج، رمز الشبكة: "+code);
            try(InputStream in=new BufferedInputStream(connection.getInputStream());
                OutputStream out=new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] buffer=new byte[32768]; int count;
                while(active&&(count=in.read(buffer))!=-1) out.write(buffer,0,count);
                if(!active) throw new IOException("تم إيقاف التنزيل");
            }
        } finally { connection.disconnect(); }
    }

    private void unzip(File zip,File destination) throws IOException {
        String root=destination.getCanonicalPath()+File.separator;
        try(ZipInputStream input=new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry entry;
            byte[] buffer=new byte[32768];
            while(active&&(entry=input.getNextEntry())!=null) {
                File outFile=new File(destination,entry.getName());
                String path=outFile.getCanonicalPath();
                if(!path.startsWith(root)) throw new IOException("مسار ملف غير صالح");
                if(entry.isDirectory()) outFile.mkdirs();
                else {
                    File parent=outFile.getParentFile();
                    if(parent!=null&&!parent.exists()) parent.mkdirs();
                    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(outFile))) {
                        int n; while((n=input.read(buffer))!=-1) out.write(buffer,0,n);
                    }
                }
                input.closeEntry();
            }
        }
        if(!active) throw new IOException("تم إيقاف فك ضغط النموذج");
    }

    private void startListening() {
        if(!active||model==null||wakeHandled) return;
        worker=new Thread(this::captureLoop,"VoskMicrophone");
        worker.start();
    }

    private void captureLoop() {
        Recognizer recognizer=null;
        AudioRecord local=null;
        try {
            recognizer=new Recognizer(model,16000.0f);
            int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0) throw new IOException("إعداد المايكروفون غير مدعوم");
            int bufferSize=Math.max(min,8192);
            local=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,
                AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,bufferSize);
            if(local.getState()!=AudioRecord.STATE_INITIALIZED) throw new IOException("تعذر تشغيل المايكروفون");
            recorder=local;
            local.startRecording();
            short[] audio=new short[bufferSize/2];
            while(active&&!wakeHandled) {
                int count=local.read(audio,0,audio.length);
                if(count>0) {
                    byte[] bytes=new byte[count*2];
                    for(int i=0;i<count;i++) { bytes[i*2]=(byte)(audio[i]&0xff); bytes[i*2+1]=(byte)((audio[i]>>8)&0xff); }
                    if(recognizer.acceptWaveForm(bytes,bytes.length)) {
                        if(checkWake(recognizer.getResult())) break;
                    } else if(checkWake(recognizer.getPartialResult())) break;
                }
            }
        } catch(Exception e) {
            if(active&&!wakeHandled) report("مشكلة بالاستماع: "+e.getMessage());
        } finally {
            if(local!=null) { try{local.stop();}catch(Exception ignored){} local.release(); }
            if(recognizer!=null) recognizer.close();
            if(recorder==local) recorder=null;
        }
    }

    private boolean checkWake(String json) {
        try {
            JSONObject object=new JSONObject(json);
            String text=object.optString("text",object.optString("partial",""));
            String normalized=text.replaceAll("[\\p{Punct}\\s\\p{M}]","");
            if(normalized.contains("الجابري")||normalized.contains("جابري")||normalized.contains("ياجابر")) {
                wakeHandled=true;
                report("سمعت كلمة التنبيه — تفضل.");
                if(ttsReady) tts.speak("نعم، تفضل. أسمعك.",TextToSpeech.QUEUE_FLUSH,null,"m7md_reply");
                handler.postDelayed(()->{
                    if(active) { wakeHandled=false; startListening(); }
                },3500);
                return true;
            }
        } catch(Exception ignored) {}
        return false;
    }

    private void report(String message) {
        Intent broadcast=new Intent(ACTION_STATUS).setPackage(getPackageName()).putExtra(EXTRA_MESSAGE,message);
        sendBroadcast(broadcast);
        Notification.Builder nb=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        getSystemService(NotificationManager.class).notify(8,nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("M7MD SKY").setContentText(message).setOngoing(true).build());
    }

    @Override public void onDestroy() {
        active=false;
        handler.removeCallbacksAndMessages(null);
        if(recorder!=null) { try{recorder.stop();}catch(Exception ignored){} }
        if(worker!=null) worker.interrupt();
        if(tts!=null) { tts.stop(); tts.shutdown(); }
        if(model!=null) model.close();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}