package com.monnaf.myaiworld;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

// v7.1: background azan. Exact alarms for the 5 waqts, saved in
// SharedPreferences so BootReceiver can reschedule after a restart.
// No Gemini / no internet: native alarm + native TTS azan.
public class AzanScheduler {
    public static final String PREFS = "maw_azan";
    public static final String KEY_WAQTS = "waqts_json";
    public static final String[] DEFAULT_NAMES = {"ফজর", "যোহর", "আসর", "মাগরিব", "এশা"};
    public static final int[][] DEFAULT_TIMES = {{5, 15}, {12, 5}, {15, 35}, {17, 45}, {19, 10}};

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void save(Context ctx, String json) {
        prefs(ctx).edit().putString(KEY_WAQTS, json).apply();
    }

    public static JSONArray load(Context ctx) {
        try {
            String s = prefs(ctx).getString(KEY_WAQTS, null);
            if (s != null) return new JSONArray(s);
        } catch (Exception ignored) {
        }
        JSONArray arr = new JSONArray();
        try {
            for (int i = 0; i < 5; i++) {
                JSONObject o = new JSONObject();
                o.put("name", DEFAULT_NAMES[i]);
                o.put("hour", DEFAULT_TIMES[i][0]);
                o.put("minute", DEFAULT_TIMES[i][1]);
                o.put("enabled", false);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        return arr;
    }

    public static boolean exactAlarmAllowed(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    private static PendingIntent pendingIntent(Context ctx, int index, String name) {
        Intent intent = new Intent(ctx, AzanReceiver.class);
        intent.setAction("com.monnaf.myaiworld.AZAN_" + index);
        intent.putExtra("index", index);
        intent.putExtra("name", name);
        return PendingIntent.getBroadcast(
            ctx, 7100 + index, intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // Schedule (or cancel) every waqt from saved prefs. Returns how many are on.
    public static int scheduleAll(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0;
        JSONArray arr = load(ctx);
        int on = 0;
        for (int i = 0; i < arr.length() && i < 5; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name", DEFAULT_NAMES[i]);
            PendingIntent pi = pendingIntent(ctx, i, name);
            am.cancel(pi);
            if (!o.optBoolean("enabled", false)) continue;
            int hour = o.optInt("hour", DEFAULT_TIMES[i][0]);
            int minute = o.optInt("minute", DEFAULT_TIMES[i][1]);
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, hour);
            cal.set(Calendar.MINUTE, minute);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            long when = cal.getTimeInMillis();
            try {
                if (exactAlarmAllowed(ctx)) {
                    // Alarm-clock style: fires on time even in Doze and may
                    // start the azan foreground service from the background.
                    Intent show = new Intent(ctx, MainActivity.class);
                    PendingIntent showPi = PendingIntent.getActivity(
                        ctx, 7200 + i, show,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(when, showPi), pi);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, when, pi);
                }
                on++;
            } catch (Exception ignored) {
            }
        }
        return on;
    }
}
