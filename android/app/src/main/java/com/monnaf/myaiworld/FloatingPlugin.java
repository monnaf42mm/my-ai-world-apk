package com.monnaf.myaiworld;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "Floating")
public class FloatingPlugin extends Plugin {

    // v5.0: bubble tap/long-press asks the app to start continuous talk.
    // MainActivity sets this from the intent extra; JS consumes it once.
    private static volatile boolean pendingTalk = false;

    public static void requestTalk() {
        pendingTalk = true;
    }

    @PluginMethod
    public void consumeTalkRequest(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("talk", pendingTalk);
        pendingTalk = false;
        call.resolve(ret);
    }

    @PluginMethod
    public void setTalkState(PluginCall call) {
        boolean talking = Boolean.TRUE.equals(call.getBoolean("talking", false));
        FloatingService.setTalking(getContext(), talking);
        JSObject ret = new JSObject();
        ret.put("talking", talking);
        call.resolve(ret);
    }

    private boolean overlayGranted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return Settings.canDrawOverlays(getContext());
    }

    @PluginMethod
    public void checkPermission(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("granted", overlayGranted());
        ret.put("running", FloatingService.isRunning());
        call.resolve(ret);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        if (overlayGranted()) {
            JSObject ret = new JSObject();
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        try {
            Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getContext().getPackageName())
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            JSObject ret = new JSObject();
            ret.put("granted", false);
            ret.put("opened", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("অনুমতির পেজ খোলা গেল না: " + e.getMessage());
        }
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (!overlayGranted()) {
            JSObject ret = new JSObject();
            ret.put("granted", false);
            ret.put("running", false);
            call.resolve(ret);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && getActivity() != null) {
            ActivityCompat.requestPermissions(
                getActivity(),
                new String[] { "android.permission.POST_NOTIFICATIONS" },
                2901
            );
        }
        Intent intent = new Intent(getContext(), FloatingService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getContext().startForegroundService(intent);
        } else {
            getContext().startService(intent);
        }
        JSObject ret = new JSObject();
        ret.put("granted", true);
        ret.put("running", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getContext().stopService(new Intent(getContext(), FloatingService.class));
        JSObject ret = new JSObject();
        ret.put("running", false);
        call.resolve(ret);
    }
}
