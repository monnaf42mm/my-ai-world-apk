package com.monnaf.myaiworld;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

// v7.1: alarms do not survive a reboot / clock change — re-book them.
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            AzanScheduler.scheduleAll(context);
        } catch (Exception ignored) {
        }
    }
}
