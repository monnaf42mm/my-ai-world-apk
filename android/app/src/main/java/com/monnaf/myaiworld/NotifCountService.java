package com.monnaf.myaiworld;

import android.content.SharedPreferences;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

// v9.0: counts today's notifications for the Digital Wellbeing card.
// Only a daily counter is stored — never notification text or sender.
// Runs only after the user grants Notification access in phone Settings.
public class NotifCountService extends NotificationListenerService {

    public static final String PREFS = "maw_wellbeing";

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || sbn.isOngoing()) return;
            if (getPackageName().equals(sbn.getPackageName())) return;
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            String key = "count_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply();
        } catch (Exception ignored) {
        }
    }
}
