package com.monnaf.myaiworld;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.core.app.NotificationCompat;

import java.util.Locale;

// v7.1: plays the azan in the background (app closed / phone locked).
// Sound = bundled soft chime (own generated tone, res/raw/azan_chime)
// + the azan words spoken by the phone's own TTS in Arabic.
// No Gemini, no internet, no quota. It is a spoken azan, not a
// muezzin recording — the app says so honestly.
public class AzanService extends Service {
    public static final String ACTION_STOP = "com.monnaf.myaiworld.AZAN_STOP";
    private static final String CHANNEL = "azan_audio";
    private static final int NOTIF_ID = 7101;

    private TextToSpeech tts;
    private MediaPlayer player;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean finished = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            finish();
            return START_NOT_STICKY;
        }
        String name = intent != null ? intent.getStringExtra("name") : null;
        if (name == null) name = "নামাজ";
        int index = intent != null ? intent.getIntExtra("index", -1) : -1;
        boolean test = intent != null && intent.getBooleanExtra("test", false);

        Notification notif = buildNotification(name, test);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            try {
                startForeground(NOTIF_ID, notif);
            } catch (Exception ignored) {
            }
        }

        playChimeThenAzan(name, index, test);
        // Safety stop so the service never hangs.
        handler.postDelayed(this::finish, test ? 60000 : 180000);
        return START_NOT_STICKY;
    }

    private Notification buildNotification(String name, boolean test) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL, "আজান", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("৫ ওয়াক্তের আজান (অ্যাপ বন্ধ থাকলেও বাজবে)");
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
            this, 7300, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, AzanService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
            this, 7301, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("🕌 " + name + "ের আজান")
            .setContentText(test
                ? "আজান পরীক্ষা চলছে — আল্লাহু আকবার, আল্লাহু আকবার"
                : "আল্লাহু আকবার, আল্লাহু আকবার। " + name + " নামাজের সময় হয়েছে।")
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_media_pause, "⏹ আজান বন্ধ করো", stopPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .build();
    }

    private void playChimeThenAzan(String name, int index, boolean test) {
        try {
            player = MediaPlayer.create(this, R.raw.azan_chime);
            if (player != null) {
                player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
                player.setOnCompletionListener(mp -> speakAzan(name, index, test));
                player.setOnErrorListener((mp, what, extra) -> {
                    speakAzan(name, index, test);
                    return true;
                });
                player.start();
                return;
            }
        } catch (Exception ignored) {
        }
        speakAzan(name, index, test);
    }

    private void speakAzan(String name, int index, boolean test) {
        if (finished) return;
        try {
            tts = new TextToSpeech(getApplicationContext(), status -> {
                if (finished) return;
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    finish();
                    return;
                }
                try {
                    tts.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                } catch (Exception ignored) {
                }
                boolean arabic = false;
                try {
                    int r = tts.setLanguage(new Locale("ar"));
                    arabic = r != TextToSpeech.LANG_MISSING_DATA
                        && r != TextToSpeech.LANG_NOT_SUPPORTED;
                } catch (Exception ignored) {
                }
                tts.setSpeechRate(0.82f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) {
                        if ("azan_last".equals(id)) handler.post(() -> finish());
                    }
                    @Override public void onError(String id) {
                        if ("azan_last".equals(id)) handler.post(() -> finish());
                    }
                });

                String[] lines;
                if (test) {
                    lines = arabic
                        ? new String[]{"الله أكبر، الله أكبر", "أشهد أن لا إله إلا الله"}
                        : new String[]{"আল্লাহু আকবার, আল্লাহু আকবার",
                                       "আশহাদু আল্লা ইলাহা ইল্লাল্লাহ"};
                } else if (arabic) {
                    lines = new String[]{
                        "الله أكبر، الله أكبر",
                        "الله أكبر، الله أكبر",
                        "أشهد أن لا إله إلا الله",
                        "أشهد أن لا إله إلا الله",
                        "أشهد أن محمدا رسول الله",
                        "أشهد أن محمدا رسول الله",
                        "حي على الصلاة",
                        "حي على الصلاة",
                        "حي على الفلاح",
                        "حي على الفلاح",
                        // Fajr (index 0): prayer is better than sleep.
                        index == 0 ? "الصلاة خير من النوم" : null,
                        index == 0 ? "الصلاة خير من النوم" : null,
                        "الله أكبر، الله أكبر",
                        "لا إله إلا الله"
                    };
                } else {
                    lines = new String[]{
                        "আল্লাহু আকবার, আল্লাহু আকবার",
                        "আল্লাহু আকবার, আল্লাহু আকবার",
                        "আশহাদু আল্লা ইলাহা ইল্লাল্লাহ",
                        "আশহাদু আল্লা ইলাহা ইল্লাল্লাহ",
                        "আশহাদু আন্না মুহাম্মাদার রাসূলুল্লাহ",
                        "আশহাদু আন্না মুহাম্মাদার রাসূলুল্লাহ",
                        "হাইয়া আলাস সালাহ",
                        "হাইয়া আলাস সালাহ",
                        "হাইয়া আলাল ফালাহ",
                        "হাইয়া আলাল ফালাহ",
                        index == 0 ? "আসসালাতু খাইরুম মিনান নাওম" : null,
                        index == 0 ? "আসসালাতু খাইরুম মিনান নাওম" : null,
                        "আল্লাহু আকবার, আল্লাহু আকবার",
                        "লা ইলাহা ইল্লাল্লাহ"
                    };
                }
                int queued = 0;
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i] == null) continue;
                    boolean last = true;
                    for (int j = i + 1; j < lines.length; j++) {
                        if (lines[j] != null) { last = false; break; }
                    }
                    Bundle params = new Bundle();
                    params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
                    int mode = queued == 0
                        ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
                    tts.speak(lines[i], mode, params, last ? "azan_last" : "azan_" + i);
                    queued++;
                }
                if (queued == 0) finish();
            });
        } catch (Exception e) {
            finish();
        }
    }

    private void finish() {
        if (finished) return;
        finished = true;
        handler.removeCallbacksAndMessages(null);
        try {
            if (player != null) { player.stop(); player.release(); player = null; }
        } catch (Exception ignored) {
        }
        try {
            if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        } catch (Exception ignored) {
        }
        try {
            stopForeground(true);
        } catch (Exception ignored) {
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        finish();
        super.onDestroy();
    }
}
