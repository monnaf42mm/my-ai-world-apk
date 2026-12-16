package com.monnaf.myaiworld;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

// v7.1: fired by the exact alarm at waqt time (app may be closed).
public class AzanReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String name = intent.getStringExtra("name");
        if (name == null) name = "নামাজ";
        int index = intent.getIntExtra("index", -1);
        Intent svc = new Intent(context, AzanService.class);
        svc.putExtra("name", name);
        svc.putExtra("index", index);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        } catch (Exception ignored) {
        }
        // Book tomorrow's same waqt (and refresh the rest).
        AzanScheduler.scheduleAll(context);
    }
}
