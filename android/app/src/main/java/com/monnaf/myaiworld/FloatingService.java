package com.monnaf.myaiworld;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import java.io.InputStream;

public class FloatingService extends Service {

    private static boolean running = false;

    public static boolean isRunning() {
        return running;
    }

    // v5.0: talk state shown on the bubble (red mic badge + red ring while listening)
    private static volatile boolean talking = false;
    private static FloatingService instance = null;

    public static void setTalking(Context context, boolean value) {
        talking = value;
        FloatingService svc = instance;
        if (svc != null) {
            svc.handler.post(svc::applyTalkState);
        }
    }

    private WindowManager windowManager;
    private FrameLayout bubble;
    private ImageView bubbleImage;
    private GradientDrawable bubbleRing;
    private TextView micBadge;
    private WindowManager.LayoutParams params;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable longPressRunnable;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        startAsForeground();
        if (bubble == null) {
            showBubble();
        }
        running = true;
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        talking = false;
        if (instance == this) instance = null;
        if (longPressRunnable != null) handler.removeCallbacks(longPressRunnable);
        if (bubble != null && windowManager != null) {
            try {
                windowManager.removeView(bubble);
            } catch (Exception ignored) {}
            bubble = null;
        }
        super.onDestroy();
    }

    private void startAsForeground() {
        String channelId = "floating_character";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                channelId,
                "ভাসমান ক্যারেক্টার",
                NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("maw_talk", true);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, piFlags);
        Notification notification = new NotificationCompat.Builder(this, channelId)
            .setContentTitle("My AI World")
            .setContentText("ক্যারেক্টার ভাসছে — ট্যাপ করলেই কথা শুনবে")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pending)
            .setOngoing(true)
            .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(2901, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(2901, notification);
        }
    }

    private Bitmap loadRoundCharacter() {
        try {
            InputStream in = getAssets().open("public/character.webp");
            Bitmap src = BitmapFactory.decodeStream(in);
            in.close();
            if (src == null) return null;
            int size = Math.min(src.getWidth(), src.getHeight());
            int x = (src.getWidth() - size) / 2;
            Bitmap square = Bitmap.createBitmap(src, x, 0, size, size);
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            canvas.drawOval(new RectF(0, 0, size, size), paint);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(square, new Rect(0, 0, size, size), new Rect(0, 0, size, size), paint);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private void applyTalkState() {
        try {
            float density = getResources().getDisplayMetrics().density;
            if (bubbleRing != null) {
                bubbleRing.setStroke((int) ((talking ? 4 : 3) * density),
                    Color.parseColor(talking ? "#dc2626" : "#ec4899"));
            }
            if (micBadge != null) {
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(Color.parseColor(talking ? "#dc2626" : "#374151"));
                micBadge.setBackground(bg);
            }
            if (bubbleImage != null) bubbleImage.invalidate();
        } catch (Exception ignored) {}
    }

    // v5.0: tap or long-press -> open app and start continuous talk immediately.
    // Honest limit: listening/replying happens inside the app (WebView + plugins);
    // the bubble itself cannot hear while another app is in front.
    private void openTalk() {
        Toast.makeText(this, "🎤 কথা বলা চালু হচ্ছে — বলো", Toast.LENGTH_SHORT).show();
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("maw_talk", true);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(open);
    }

    private void showBubble() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        float density = getResources().getDisplayMetrics().density;
        int bubbleSize = (int) (72 * density);
        int closeSize = (int) (24 * density);

        bubble = new FrameLayout(this);

        ImageView image = new ImageView(this);
        bubbleImage = image;
        Bitmap round = loadRoundCharacter();
        if (round != null) {
            image.setImageBitmap(round);
        } else {
            image.setImageResource(android.R.drawable.ic_dialog_info);
        }
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable ring = new GradientDrawable();
        bubbleRing = ring;
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke((int) (3 * density), Color.parseColor("#ec4899"));
        image.setBackground(ring);
        image.setPadding((int) (3 * density), (int) (3 * density), (int) (3 * density), (int) (3 * density));
        bubble.addView(image, new FrameLayout.LayoutParams(bubbleSize, bubbleSize));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(13);
        close.setGravity(Gravity.CENTER);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setShape(GradientDrawable.OVAL);
        closeBg.setColor(Color.parseColor("#dc2626"));
        close.setBackground(closeBg);
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(closeSize, closeSize);
        closeParams.gravity = Gravity.TOP | Gravity.END;
        bubble.addView(close, closeParams);
        close.setOnClickListener(v -> {
            Toast.makeText(this, "ভাসমান ক্যারেক্টার বন্ধ", Toast.LENGTH_SHORT).show();
            stopSelf();
        });

        // v5.0 mic badge: grey mic = tap to talk, red mic = listening now
        micBadge = new TextView(this);
        micBadge.setText("🎤");
        micBadge.setTextSize(12);
        micBadge.setGravity(Gravity.CENTER);
        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.parseColor("#374151"));
        micBadge.setBackground(micBg);
        int micSize = (int) (28 * density);
        FrameLayout.LayoutParams micParams = new FrameLayout.LayoutParams(micSize, micSize);
        micParams.gravity = Gravity.BOTTOM | Gravity.START;
        bubble.addView(micBadge, micParams);
        applyTalkState();

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = (int) (16 * density);
        params.y = (int) (180 * density);

        image.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private long downTime;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        downTime = System.currentTimeMillis();
                        moved = false;
                        longPressRunnable = () -> {
                            // v5.0: long-press also starts talk; only red X closes the bubble
                            openTalk();
                        };
                        handler.postDelayed(longPressRunnable, 600);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - touchX);
                        int dy = (int) (event.getRawY() - touchY);
                        float slop = 10 * getResources().getDisplayMetrics().density;
                        if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                            moved = true;
                            if (longPressRunnable != null) handler.removeCallbacks(longPressRunnable);
                        }
                        params.x = startX + dx;
                        params.y = startY + dy;
                        try {
                            windowManager.updateViewLayout(bubble, params);
                        } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (longPressRunnable != null) handler.removeCallbacks(longPressRunnable);
                        if (!moved && event.getAction() == MotionEvent.ACTION_UP
                                && System.currentTimeMillis() - downTime < 600) {
                            openTalk();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            windowManager.addView(bubble, params);
        } catch (Exception e) {
            Toast.makeText(this, "ভাসমান ক্যারেক্টার চালু করা গেল না", Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }
}
