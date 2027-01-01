package com.m7md.sky;
import android.app.*;
import android.content.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import java.util.*;

public class VoiceWakeService extends Service {
    public static final String ACTION_STATUS="com.m7md.sky.VOICE_STATUS", EXTRA_MESSAGE="message";
    static final String CHANNEL="m7md_voice";
    SpeechRecognizer sr;
    Intent speech;
    boolean active=false, restarting=false, wakeHandled=false, ttsReady=false;
    TextToSpeech tts;
    Handler h=new Handler(Looper.getMainLooper());

    public void onCreate() {
        super.onCreate();
        if(Build.VERSION.SDK_INT>=26)
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"استماع M7MD SKY",NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(this,VoiceWakeService.class).setAction("STOP");
        PendingIntent pi=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        startForeground(8,n.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("M7MD SKY يستمع").setContentText("بانتظار: يا الجابري")
            .setOngoing(true).addAction(android.R.drawable.ic_media_pause,"إيقاف الاستماع",pi).build());
        tts=new TextToSpeech(this,status->{
            if(status==TextToSpeech.SUCCESS){
                int r=tts.setLanguage(new Locale("ar","IQ"));
                if(r==TextToSpeech.LANG_MISSING_DATA||r==TextToSpeech.LANG_NOT_SUPPORTED)
                    r=tts.setLanguage(new Locale("ar"));
                ttsReady=r!=TextToSpeech.LANG_MISSING_DATA&&r!=TextToSpeech.LANG_NOT_SUPPORTED;
                if(wakeHandled){
                    if(ttsReady)speakReply();
                    else report("تم سماعك، لكن صوت العربية غير متوفر بمحرك النطق.");
                }
            }
        });
    }

    public int onStartCommand(Intent i,int f,int id) {
        if(i!=null&&"STOP".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        begin();
        return START_NOT_STICKY;
    }

    void begin() {
        if(!SpeechRecognizer.isRecognitionAvailable(this)){report("التعرف الصوتي غير متوفر.");stopSelf();return;}
        if(Build.VERSION.SDK_INT>=31&&!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){
            report("التعرف المحلي غير متوفر؛ لم يبدأ الاستماع حفاظاً على الخصوصية.");stopSelf();return;
        }
        try {
            sr=Build.VERSION.SDK_INT>=31?SpeechRecognizer.createOnDeviceSpeechRecognizer(this):SpeechRecognizer.createSpeechRecognizer(this);
            speech=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-IQ");
            speech.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true);
            // Keep each listening session open longer so it does not restart every few seconds.
            speech.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,60000L);
            speech.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,30000L);
            speech.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,60000L);
            sr.setRecognitionListener(new RecognitionListener(){
                public void onReadyForSpeech(Bundle b){}
                public void onBeginningOfSpeech(){}
                public void onRmsChanged(float x){}
                public void onBufferReceived(byte[] b){}
                public void onEndOfSpeech(){}
                public void onError(int e){restart(1800);}
                public void onResults(Bundle b){check(b);restart(1500);}
                public void onPartialResults(Bundle b){showHeard(b);check(b);}
                public void onEvent(int e,Bundle b){}
            });
            active=true;
            sr.startListening(speech);
            report("الاستماع المحلي يعمل — قل: يا الجابري");
        } catch(Exception e) {
            report("تعذر تشغيل الاستماع: "+e.getMessage());
            stopSelf();
        }
    }

    void showHeard(Bundle b) {
        if(b==null||!active||wakeHandled)return;
        ArrayList<String>a=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if(a!=null&&!a.isEmpty())reportStatus("أسمعك... التعرّف على الكلام: "+a.get(0));
    }

    void check(Bundle b) {
        if(b==null||!active||wakeHandled)return;
        ArrayList<String>a=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if(a!=null)for(String s:a){
            String t=s.replaceAll("[^\\p{L}]","");
            if(t.contains("الجابري")||t.contains("جابري")||t.contains("ياجابر")){
                wakeHandled=true;
                report("سمعتك: "+s+" — جارٍ الرد بالصوت.");
                if(sr!=null)try{sr.cancel();}catch(Exception e){}
                if(ttsReady)speakReply();
                else h.postDelayed(()->{if(ttsReady&&wakeHandled)speakReply();},1200);
                break;
            } else reportStatus("تم التعرّف على كلامك: "+s+" — لم تُطابق كلمة التنبيه.");
        }
    }

    void speakReply() {
        if(tts==null||!ttsReady)return;
        tts.speak("نعم، تفضل. أسمعك.",TextToSpeech.QUEUE_FLUSH,null,"m7md_wake_reply");
        h.postDelayed(()->{if(active){wakeHandled=false;restart(900);}},3000);
    }

    void restart(long ms) {
        if(!active||restarting||wakeHandled)return;
        restarting=true;
        h.postDelayed(()->{
            restarting=false;
            if(active&&sr!=null&&!wakeHandled)try{sr.startListening(speech);}catch(Exception e){}
        },ms);
    }

    void reportStatus(String m) {
        Intent i=new Intent(ACTION_STATUS).setPackage(getPackageName()).putExtra(EXTRA_MESSAGE,m);
        sendBroadcast(i);
    }

    void report(String m) {
        Intent i=new Intent(ACTION_STATUS).setPackage(getPackageName()).putExtra(EXTRA_MESSAGE,m);
        sendBroadcast(i);
        Notification.Builder n=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        getSystemService(NotificationManager.class).notify(8,n.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("M7MD SKY").setContentText(m).setOngoing(true).build());
    }

    public void onDestroy() {
        active=false;
        h.removeCallbacksAndMessages(null);
        if(sr!=null){sr.cancel();sr.destroy();}
        if(tts!=null){tts.stop();tts.shutdown();}
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    public IBinder onBind(Intent i){return null;}
}