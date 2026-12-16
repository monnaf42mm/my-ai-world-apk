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
import android.speech.tts.Voice;

import androidx.core.app.NotificationCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// v7.1: plays the azan in the background (app closed / phone locked).
// Sound = bundled soft chime (own generated tone, res/raw/azan_chime)
// + the azan words spoken by the phone's own TTS in Arabic.
// No Gemini, no internet, no quota. It is a spoken azan, not a
// muezzin recording — the app says so honestly.
// v8.3: azan must sound like a male muezzin, never a female character
// voice. Android TTS has no gender API, so pick the best male-marked
// voice by name, avoid female-marked ones, and force a deep low pitch
// + slow rate so even a neutral default voice sounds male.
// v8.4: Bangladesh mosque style — before the azan, announce in Bengali
// which waqt's azan is about to be given ("আসসালামু আলাইকুম...
// সম্মানিত মুসল্লিগণ, এখন ফজর নামাজের আজান দেওয়া হবে। ওঠো, নামাজ
// পড়ো..."), then the azan, then the dua after azan, then a dua for
// the time of day (Fajr: wake-up dua, Maghrib: evening dua, Isha:
// sleep dua). All in the same male voice, never a female voice.
public class AzanService extends Service {
    public static final String ACTION_STOP = "com.monnaf.myaiworld.AZAN_STOP";
    private static final String CHANNEL = "azan_audio";
    private static final int NOTIF_ID = 7101;

    private TextToSpeech tts;
    private MediaPlayer player;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean finished = false;

    // v8.4: one spoken piece (intro / azan line / dua / meaning).
    private static class Seg {
        final String text;
        final String lang; // "bn" or "ar"
        final float pitch;
        final float rate;
        final int pauseAfterMs;
        Seg(String text, String lang, float pitch, float rate, int pauseAfterMs) {
            this.text = text;
            this.lang = lang;
            this.pitch = pitch;
            this.rate = rate;
            this.pauseAfterMs = pauseAfterMs;
        }
    }

    private final List<Seg> segs = new ArrayList<>();
    private int segIdx = 0;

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
        // Safety stop so the service never hangs. v8.4 intro+azan+dua
        // is longer, so allow more time.
        handler.postDelayed(this::finish, test ? 90000 : 300000);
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
                ? "আজান পরীক্ষা চলছে — আসসালামু আলাইকুম, এখন " + name + " নামাজের আজান দেওয়া হবে।"
                : "আসসালামু আলাইকুম। এখন " + name + " নামাজের আজান দেওয়া হবে। ওঠো, নামাজ পড়ো।")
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

    // v8.3: choose a male-sounding voice for the given language.
    private void pickMaleVoice(String lang) {
        try {
            java.util.Set<Voice> voices = tts.getVoices();
            if (voices == null || voices.isEmpty()) return;
            Voice best = null;
            int bestScore = Integer.MIN_VALUE;
            for (Voice v : voices) {
                if (v == null || v.getLocale() == null) continue;
                if (!lang.equals(v.getLocale().getLanguage())) continue;
                String n = v.getName() == null ? "" : v.getName().toLowerCase(Locale.ROOT);
                int score = 0;
                if (n.contains("male") && !n.contains("female")) score += 100;
                if (n.contains("-m-") || n.contains("_m_") || n.contains(" man")
                        || n.contains("-man") || n.contains("boy")) score += 80;
                if (n.contains("female") || n.contains("woman") || n.contains("-f-")
                        || n.contains("_f_") || n.contains("girl")) score -= 200;
                if (!v.isNetworkConnectionRequired()) score += 10;
                score += Math.min(v.getQuality(), 500) / 100;
                if (score > bestScore) { bestScore = score; best = v; }
            }
            if (best != null) tts.setVoice(best);
        } catch (Exception ignored) {
        }
    }

    private boolean langAvailable(Locale loc) {
        try {
            int r = tts.setLanguage(loc);
            return r != TextToSpeech.LANG_MISSING_DATA
                && r != TextToSpeech.LANG_NOT_SUPPORTED;
        } catch (Exception e) {
            return false;
        }
    }

    private static String arWaqt(int index) {
        switch (index) {
            case 0: return "الفجر";
            case 1: return "الظهر";
            case 2: return "العصر";
            case 3: return "المغرب";
            case 4: return "العشاء";
            default: return "الصلاة";
        }
    }

    // v8.4: build intro announcement + azan + duas, segment by segment.
    private void buildSegments(String name, int index, boolean test,
                               boolean arabic, boolean bengali) {
        segs.clear();
        // ---- 1) Bangladesh-style announcement before the azan ----
        if (bengali) {
            segs.add(new Seg("আসসালামু আলাইকুম ওয়া রাহমাতুল্লাহ।", "bn", 0.8f, 0.85f, 400));
            segs.add(new Seg(test
                ? "এটা আজানের পরীক্ষা। এখন " + name + " নামাজের আজান দেওয়া হবে।"
                : "সম্মানিত মুসল্লিগণ, এখন " + name + " নামাজের আজান দেওয়া হবে।",
                "bn", 0.8f, 0.85f, 400));
            String call;
            switch (index) {
                case 0:
                    call = "ওঠো, নামাজ পড়ো। নামাজ ঘুমের চেয়ে উত্তম। "
                         + "ওজু করে মসজিদে আসো, জামাতের সঙ্গে ফজরের নামাজ পড়ো।";
                    break;
                case 1:
                    call = "যোহরের নামাজের সময় হয়েছে। কাজ রেখে ওজু করে নাও, "
                         + "মসজিদে এসে জামাতের সঙ্গে নামাজ পড়ো।";
                    break;
                case 2:
                    call = "আসরের নামাজের সময় হয়েছে। ওজু করে মসজিদে আসো, "
                         + "জামাতের সঙ্গে নামাজ পড়ো।";
                    break;
                case 3:
                    call = "মাগরিবের নামাজের সময় হয়েছে। সময় কম, "
                         + "তাড়াতাড়ি ওজু করে মসজিদে আসো।";
                    break;
                case 4:
                    call = "এশার নামাজের সময় হয়েছে। ওজু করে মসজিদে আসো, "
                         + "নামাজ পড়ে তারপর ঘুমাও।";
                    break;
                default:
                    call = name + " নামাজের সময় হয়েছে। ওজু করে নামাজের জন্য প্রস্তুত হও।";
                    break;
            }
            segs.add(new Seg(call, "bn", 0.8f, 0.85f, 400));
            if (!test) {
                segs.add(new Seg("আল্লাহ আমাদের সবাইকে নামাজের তৌফিক দান করুন। আমীন।",
                    "bn", 0.8f, 0.85f, 900));
            }
        } else if (arabic) {
            // No Bengali voice on this phone: announce in Arabic instead.
            segs.add(new Seg("السلام عليكم ورحمة الله", "ar", 0.75f, 0.8f, 400));
            segs.add(new Seg("حان الآن وقت صلاة " + arWaqt(index), "ar", 0.75f, 0.8f, 400));
            segs.add(new Seg(index == 0
                ? "الصلاة خير من النوم، قوموا إلى الصلاة"
                : "قوموا إلى الصلاة", "ar", 0.75f, 0.8f, 900));
        }

        // ---- 2) The azan itself (deep male muezzin style) ----
        String[] lines;
        if (arabic) {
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
        int azanCount = test ? 2 : lines.length;
        for (int i = 0; i < azanCount && i < lines.length; i++) {
            if (lines[i] == null) continue;
            segs.add(new Seg(lines[i], arabic ? "ar" : "bn", 0.68f, 0.78f, 500));
        }

        if (test) {
            if (bengali) {
                segs.add(new Seg("আজান পরীক্ষা শেষ। আসল ওয়াক্তে পুরো আজান, "
                    + "আজানের দোয়া আর সময় অনুযায়ী দোয়া শোনানো হবে।",
                    "bn", 0.8f, 0.85f, 0));
            }
            return;
        }

        // ---- 3) Dua after the azan (Bukhari 614) ----
        if (bengali) {
            segs.add(new Seg("আজান শেষ হলো। এখন আজানের দোয়া পড়ো।",
                "bn", 0.8f, 0.85f, 400));
        }
        segs.add(new Seg(arabic
            ? "اللهم رب هذه الدعوة التامة، والصلاة القائمة، آت محمدا الوسيلة والفضيلة، وابعثه مقاما محمودا الذي وعدته"
            : "আল্লাহুম্মা রাব্বা হাজিহিদ দাওয়াতিত তাম্মাহ, ওয়াস সালাতিল কায়িমাহ, "
              + "আতি মুহাম্মাদানিল ওয়াসিলাতা ওয়াল ফাদিলাহ, "
              + "ওয়াবআসহু মাকামাম মাহমুদানিল্লাজি ওয়াআদতাহ।",
            arabic ? "ar" : "bn", 0.75f, 0.8f, 500));
        if (bengali) {
            segs.add(new Seg("অর্থ: হে আল্লাহ, এই পরিপূর্ণ আহ্বান ও প্রতিষ্ঠিত নামাজের রব, "
                + "মুহাম্মাদ সাল্লাল্লাহু আলাইহি ওয়াসাল্লামকে ওয়াসিলা ও মর্যাদা দান করুন, "
                + "এবং তাঁকে সেই প্রশংসিত স্থানে পৌঁছে দিন, যার ওয়াদা আপনি করেছেন।",
                "bn", 0.85f, 0.9f, 600));
        }

        // ---- 4) Dua for the time of day ----
        switch (index) {
            case 0: // Fajr: wake-up dua (Bukhari 6312)
                if (bengali) segs.add(new Seg("ঘুম থেকে ওঠার দোয়া পড়ো।",
                    "bn", 0.8f, 0.85f, 400));
                segs.add(new Seg(arabic
                    ? "الحمد لله الذي أحيانا بعد ما أماتنا وإليه النشور"
                    : "আলহামদু লিল্লাহিল্লাজি আহইয়ানা বাআদা মা আমাতানা, ওয়া ইলাইহিন নুশুর।",
                    arabic ? "ar" : "bn", 0.75f, 0.8f, 500));
                if (bengali) {
                    segs.add(new Seg("অর্থ: সব প্রশংসা আল্লাহর, যিনি আমাদের ঘুমের পর "
                        + "আবার জীবিত করলেন, আর তাঁর কাছেই ফিরে যেতে হবে।",
                        "bn", 0.85f, 0.9f, 500));
                    segs.add(new Seg("এবার ওজু করে ফজরের নামাজ পড়ো। আল্লাহ হাফেজ।",
                        "bn", 0.8f, 0.85f, 0));
                }
                break;
            case 3: // Maghrib: evening dua (Muslim 2723)
                if (bengali) segs.add(new Seg("সন্ধ্যার দোয়া পড়ো।",
                    "bn", 0.8f, 0.85f, 400));
                segs.add(new Seg(arabic
                    ? "أمسينا وأمسى الملك لله، والحمد لله"
                    : "আমসাইনা ওয়া আমসাল মুলকু লিল্লাহ, ওয়ালহামদু লিল্লাহ।",
                    arabic ? "ar" : "bn", 0.75f, 0.8f, 500));
                if (bengali) {
                    segs.add(new Seg("অর্থ: আমরা সন্ধ্যায় উপনীত হলাম, আর সমস্ত রাজত্ব "
                        + "আল্লাহরই, সব প্রশংসা আল্লাহর।",
                        "bn", 0.85f, 0.9f, 500));
                    segs.add(new Seg("এবার মাগরিবের নামাজ পড়ে নাও। আল্লাহ হাফেজ।",
                        "bn", 0.8f, 0.85f, 0));
                }
                break;
            case 4: // Isha: sleep dua (Bukhari 6324)
                if (bengali) segs.add(new Seg("এবার ঘুমের দোয়া পড়ো।",
                    "bn", 0.8f, 0.85f, 400));
                segs.add(new Seg(arabic
                    ? "اللهم باسمك أموت وأحيا"
                    : "আল্লাহুম্মা বিসমিকা আমুতু ওয়া আহইয়া।",
                    arabic ? "ar" : "bn", 0.75f, 0.8f, 500));
                if (bengali) {
                    segs.add(new Seg("অর্থ: হে আল্লাহ, আপনার নামেই আমি মরি ও বাঁচি।",
                        "bn", 0.85f, 0.9f, 500));
                    segs.add(new Seg("এশার নামাজ পড়ে ঘুমাও। আল্লাহ হাফেজ। শুভ রাত্রি।",
                        "bn", 0.8f, 0.85f, 0));
                }
                break;
            default: // Zuhr / Asr: dua for dhikr and worship (Abu Dawud 1522)
                if (bengali) segs.add(new Seg("এই দোয়াটা পড়ো।",
                    "bn", 0.8f, 0.85f, 400));
                segs.add(new Seg(arabic
                    ? "اللهم أعني على ذكرك وشكرك وحسن عبادتك"
                    : "আল্লাহুম্মা আন্নি আলা জিকরিকা ওয়া শুকরিকা ওয়া হুসনি ইবাদাতিক।",
                    arabic ? "ar" : "bn", 0.75f, 0.8f, 500));
                if (bengali) {
                    segs.add(new Seg("অর্থ: হে আল্লাহ, আপনার জিকির, শুকরিয়া ও "
                        + "সুন্দর ইবাদতে আমাকে সাহায্য করুন।",
                        "bn", 0.85f, 0.9f, 500));
                    segs.add(new Seg("এবার " + name + " নামাজ পড়ে নাও। আল্লাহ হাফেজ।",
                        "bn", 0.8f, 0.85f, 0));
                }
                break;
        }
    }

    private void speakNextSeg() {
        if (finished) return;
        if (segIdx >= segs.size()) {
            finish();
            return;
        }
        Seg seg = segs.get(segIdx);
        try {
            if ("ar".equals(seg.lang)) {
                tts.setLanguage(new Locale("ar"));
            } else {
                if (!langAvailable(new Locale("bn", "BD"))) {
                    tts.setLanguage(new Locale("bn"));
                }
            }
            pickMaleVoice(seg.lang);
            tts.setPitch(seg.pitch);
            tts.setSpeechRate(seg.rate);
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            int r = tts.speak(seg.text, TextToSpeech.QUEUE_FLUSH, params, "seg_" + segIdx);
            if (r == TextToSpeech.ERROR) {
                segIdx++;
                handler.postDelayed(this::speakNextSeg, 200);
            }
        } catch (Exception e) {
            segIdx++;
            handler.postDelayed(this::speakNextSeg, 200);
        }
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
                boolean arabic = langAvailable(new Locale("ar"));
                boolean bengali = langAvailable(new Locale("bn", "BD"))
                    || langAvailable(new Locale("bn"));
                if (!arabic && !bengali) {
                    finish();
                    return;
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { advance(id); }
                    @Override public void onError(String id) { advance(id); }
                    private void advance(String id) {
                        if (finished || id == null) return;
                        if (!id.equals("seg_" + segIdx)) return;
                        int pause = segIdx < segs.size() ? segs.get(segIdx).pauseAfterMs : 0;
                        segIdx++;
                        handler.postDelayed(() -> speakNextSeg(), Math.max(pause, 0));
                    }
                });
                buildSegments(name, index, test, arabic, bengali);
                segIdx = 0;
                speakNextSeg();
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
