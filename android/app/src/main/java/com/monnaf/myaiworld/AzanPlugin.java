package com.monnaf.myaiworld;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

// v7.1: JS bridge for background azan (exact alarms + spoken azan).
@CapacitorPlugin(name = "Azan")
public class AzanPlugin extends Plugin {

    @PluginMethod
    public void schedule(PluginCall call) {
        try {
            JSArray waqts = call.getArray("waqts");
            JSONArray arr = new JSONArray();
            if (waqts != null) {
                for (int i = 0; i < waqts.length() && i < 5; i++) {
                    JSONObject in = waqts.getJSONObject(i);
                    JSONObject o = new JSONObject();
                    o.put("name", in.optString("name", AzanScheduler.DEFAULT_NAMES[i]));
                    o.put("hour", in.optInt("hour", AzanScheduler.DEFAULT_TIMES[i][0]));
                    o.put("minute", in.optInt("minute", AzanScheduler.DEFAULT_TIMES[i][1]));
                    o.put("enabled", in.optBoolean("enabled", false));
                    arr.put(o);
                }
            }
            AzanScheduler.save(getContext(), arr.toString());
            int on = AzanScheduler.scheduleAll(getContext());
            JSObject ret = new JSObject();
            ret.put("scheduled", on);
            ret.put("exactAlarm", AzanScheduler.exactAlarmAllowed(getContext()));
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("আজানের অ্যালার্ম বসানো গেল না: " + e.getMessage());
        }
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("exactAlarm", AzanScheduler.exactAlarmAllowed(getContext()));
        JSONArray arr = AzanScheduler.load(getContext());
        int on = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optBoolean("enabled", false)) on++;
        }
        ret.put("scheduled", on);
        call.resolve(ret);
    }

    @PluginMethod
    public void test(PluginCall call) {
        try {
            Intent svc = new Intent(getContext(), AzanService.class);
            svc.putExtra("name", call.getString("name", "ফজর"));
            svc.putExtra("index", call.getInt("index", 0));
            // v8.3: full=true plays the whole azan (voice command), still male native voice.
            svc.putExtra("test", !call.getBoolean("full", false));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getContext().startForegroundService(svc);
            } else {
                getContext().startService(svc);
            }
            JSObject ret = new JSObject();
            ret.put("started", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("আজান পরীক্ষা চালু করা গেল না: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        try {
            Intent svc = new Intent(getContext(), AzanService.class);
            svc.setAction(AzanService.ACTION_STOP);
            getContext().startService(svc);
        } catch (Exception ignored) {
        }
        call.resolve(new JSObject());
    }

    @PluginMethod
    public void requestExactAlarm(PluginCall call) {
        JSObject ret = new JSObject();
        if (AzanScheduler.exactAlarmAllowed(getContext())) {
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        try {
            Intent intent = new Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + getContext().getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            ret.put("granted", false);
            ret.put("opened", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("অনুমতির পেজ খোলা গেল না: " + e.getMessage());
        }
    }
}
