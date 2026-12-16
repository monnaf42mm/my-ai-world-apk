package com.monnaf.myaiworld;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// v9.0 Digital Wellbeing + Health.
// Screen time / unlocks come from UsageStatsManager, which needs the special
// "Usage access" permission the user grants in phone Settings (no runtime
// dialog exists for it). Notification count comes from NotifCountService,
// which needs Notification access. Steps come from the phone's step-counter
// sensor (ACTIVITY_RECOGNITION on Android 10+). Everything degrades to a
// clear "permission needed" state instead of fake numbers.
@CapacitorPlugin(name = "Wellbeing")
public class WellbeingPlugin extends Plugin {

    private boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) getContext().getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), getContext().getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasNotifAccess() {
        try {
            return NotificationManagerCompat.getEnabledListenerPackages(getContext())
                    .contains(getContext().getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasActivityPerm() {
        if (Build.VERSION.SDK_INT < 29) return true;
        return ContextCompat.checkSelfPermission(getContext(),
                Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasStepSensor() {
        try {
            SensorManager sm = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
            return sm != null && sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null;
        } catch (Exception e) {
            return false;
        }
    }

    @PluginMethod
    public void checkStatus(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("usageAccess", hasUsageAccess());
        ret.put("notifAccess", hasNotifAccess());
        ret.put("activityPerm", hasActivityPerm());
        ret.put("stepSensor", hasStepSensor());
        ret.put("sdk", Build.VERSION.SDK_INT);
        call.resolve(ret);
    }

    @PluginMethod
    public void openUsageSettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve(new JSObject().put("opened", true));
        } catch (Exception e) {
            call.resolve(new JSObject().put("opened", false).put("error", String.valueOf(e.getMessage())));
        }
    }

    @PluginMethod
    public void openNotifSettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve(new JSObject().put("opened", true));
        } catch (Exception e) {
            call.resolve(new JSObject().put("opened", false).put("error", String.valueOf(e.getMessage())));
        }
    }

    @PluginMethod
    public void requestActivity(PluginCall call) {
        JSObject ret = new JSObject();
        if (hasActivityPerm()) {
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        try {
            ActivityCompat.requestPermissions(getActivity(),
                    new String[] { Manifest.permission.ACTIVITY_RECOGNITION }, 9009);
            ret.put("granted", false);
            ret.put("requested", true);
        } catch (Exception e) {
            ret.put("granted", false);
            ret.put("error", String.valueOf(e.getMessage()));
        }
        call.resolve(ret);
    }

    private long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getContext().getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {
        }
        int dot = pkg.lastIndexOf('.');
        return dot >= 0 ? pkg.substring(dot + 1) : pkg;
    }

    @PluginMethod
    public void getUsage(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("usageAccess", hasUsageAccess());
        ret.put("notifAccess", hasNotifAccess());
        // Notification count for today, written by NotifCountService.
        try {
            SharedPreferences prefs = getContext()
                    .getSharedPreferences(NotifCountService.PREFS, Context.MODE_PRIVATE);
            String key = "count_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            ret.put("notifications", prefs.getInt(key, 0));
        } catch (Exception e) {
            ret.put("notifications", 0);
        }
        if (!hasUsageAccess()) {
            ret.put("totalMs", 0);
            ret.put("unlocks", 0);
            ret.put("apps", new JSArray());
            call.resolve(ret);
            return;
        }
        try {
            long begin = startOfToday();
            long end = System.currentTimeMillis();
            UsageStatsManager usm = (UsageStatsManager) getContext()
                    .getSystemService(Context.USAGE_STATS_SERVICE);
            Map<String, Long> byPkg = new HashMap<>();
            List<UsageStats> stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY, begin, end);
            if (stats != null) {
                for (UsageStats s : stats) {
                    long fg = s.getTotalTimeInForeground();
                    if (fg <= 0) continue;
                    Long prev = byPkg.get(s.getPackageName());
                    byPkg.put(s.getPackageName(), (prev == null ? 0 : prev) + fg);
                }
            }
            List<Map.Entry<String, Long>> entries = new ArrayList<>(byPkg.entrySet());
            Collections.sort(entries, (a, b) -> Long.compare(b.getValue(), a.getValue()));
            long total = 0;
            JSArray apps = new JSArray();
            for (Map.Entry<String, Long> e : entries) {
                total += e.getValue();
                if (apps.length() < 12) {
                    JSObject a = new JSObject();
                    a.put("pkg", e.getKey());
                    a.put("label", appLabel(e.getKey()));
                    a.put("ms", e.getValue());
                    apps.put(a);
                }
            }
            ret.put("totalMs", total);
            ret.put("apps", apps);
            // Unlocks today = keyguard hidden events.
            int unlocks = 0;
            try {
                UsageEvents events = usm.queryEvents(begin, end);
                UsageEvents.Event ev = new UsageEvents.Event();
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev);
                    if (ev.getEventType() == UsageEvents.Event.KEYGUARD_HIDDEN) unlocks++;
                }
            } catch (Exception ignored) {
            }
            ret.put("unlocks", unlocks);
        } catch (Exception e) {
            ret.put("error", String.valueOf(e.getMessage()));
            ret.put("totalMs", 0);
            ret.put("unlocks", 0);
            ret.put("apps", new JSArray());
        }
        call.resolve(ret);
    }

    // ---- Steps: TYPE_STEP_COUNTER is cumulative since boot. Keep a per-day
    // baseline in prefs; reboot (value drops below baseline) resets baseline.
    private static volatile long lastSensorValue = -1;
    private static boolean listenerOn = false;

    private void ensureStepListener() {
        if (listenerOn) return;
        try {
            SensorManager sm = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return;
            Sensor sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
            if (sensor == null) return;
            sm.registerListener(new SensorEventListener() {
                @Override
                public void onSensorChanged(SensorEvent event) {
                    if (event.values.length > 0) lastSensorValue = (long) event.values[0];
                }

                @Override
                public void onAccuracyChanged(Sensor s, int accuracy) {
                }
            }, sensor, SensorManager.SENSOR_DELAY_NORMAL);
            listenerOn = true;
        } catch (Exception ignored) {
        }
    }

    @PluginMethod
    public void getSteps(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("stepSensor", hasStepSensor());
        ret.put("activityPerm", hasActivityPerm());
        if (!hasStepSensor() || !hasActivityPerm()) {
            ret.put("steps", -1);
            call.resolve(ret);
            return;
        }
        ensureStepListener();
        long value = lastSensorValue;
        if (value < 0) {
            // Sensor has not delivered yet; JS polls again in a moment.
            ret.put("steps", -1);
            ret.put("waiting", true);
            call.resolve(ret);
            return;
        }
        try {
            SharedPreferences prefs = getContext()
                    .getSharedPreferences("maw_health", Context.MODE_PRIVATE);
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            String savedDay = prefs.getString("step_day", "");
            long base = prefs.getLong("step_base", -1);
            long carried = prefs.getLong("step_carried", 0);
            if (!today.equals(savedDay) || base < 0) {
                base = value;
                carried = 0;
                prefs.edit().putString("step_day", today)
                        .putLong("step_base", base).putLong("step_carried", 0).apply();
            } else if (value < base) {
                // Phone rebooted: keep steps already counted today, re-baseline.
                carried = carried + Math.max(0, prefs.getLong("step_last_today", 0));
                base = value;
                prefs.edit().putLong("step_base", base)
                        .putLong("step_carried", carried).apply();
            }
            long todaySteps = carried + Math.max(0, value - base);
            prefs.edit().putLong("step_last_today", todaySteps - carried).apply();
            ret.put("steps", todaySteps);
        } catch (Exception e) {
            ret.put("steps", -1);
            ret.put("error", String.valueOf(e.getMessage()));
        }
        call.resolve(ret);
    }
}
