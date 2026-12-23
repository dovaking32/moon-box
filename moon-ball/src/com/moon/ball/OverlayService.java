package com.moon.ball;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

/**
 * Foreground service owning the floating ball + chat panel overlays.
 * Ball: draggable, snaps to edge, peeks half off after idle, tap toggles chat.
 * Panel: focusable overlay so the keyboard works; no Termux/app opening.
 */
public class OverlayService extends Service {
    public static final String ACTION_STOP = "com.moon.ball.STOP";
    public static final String ACTION_APPLY = "com.moon.ball.APPLY_SETTINGS";
    public static volatile boolean running = false;

    private static final int NOTIF_ID = 6106;
    private static final String CHANNEL = "moon_ball";

    private WindowManager wm;
    private BallView ball;
    private WindowManager.LayoutParams ballParams;
    private ChatPanel panel;
    private WindowManager.LayoutParams panelParams;
    private boolean panelShown = false;
    private boolean peeked = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable peekRunnable;
    private Runnable animRunnable;
    private int lastSeenActivity = BallView.ACT_NONE;
    private final Runnable activityPoll = new Runnable() {
        @Override public void run() {
            if (ball != null && !panelShown) {
                int act = ball.currentActivity();
                if (act != lastSeenActivity) {
                    lastSeenActivity = act;
                    if (act != BallView.ACT_NONE) {
                        schedulePeek(); // push peek back while he plays
                        if (act == BallView.ACT_ROLL && !peeked) rollAlongEdge();
                        if (act == BallView.ACT_HIDESEEK && !peeked) hideSeekDuck();
                    }
                }
            } else {
                lastSeenActivity = BallView.ACT_NONE;
            }
            handler.postDelayed(this, 400);
        }
    };

    private void rollAlongEdge() {
        // Roll down the edge and back while the ball spins.
        final int fromY = ballParams.y;
        final int toY = clampY(fromY + dp(110));
        animateBallY(toY, 1300, () -> animateBallY(fromY, 1300, null));
    }

    private void hideSeekDuck() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        boolean left = ballParams.x + ballParams.width / 2 < screenW / 2;
        final int homeX = ballParams.x;
        int duckX = left ? -ballParams.width / 2 : screenW - ballParams.width / 2;
        animateBallX(duckX, () -> handler.postDelayed(
                () -> animateBallX(homeX, null), 700));
    }

    private void animateBallY(final int targetY, final long durMs, final Runnable after) {
        if (animRunnable != null) handler.removeCallbacks(animRunnable);
        final int fromY = ballParams.y;
        final long start = System.currentTimeMillis();
        animRunnable = new Runnable() {
            @Override public void run() {
                if (ball == null) return;
                float p = Math.min(1f, (System.currentTimeMillis() - start) / (float) durMs);
                float ease = p < 0.5f ? 2 * p * p : 1f - (float) Math.pow(-2 * p + 2, 2) / 2f;
                ballParams.y = Math.round(fromY + (targetY - fromY) * ease);
                updateBall();
                if (p < 1f) handler.postDelayed(this, 16);
                else if (after != null) after.run();
            }
        };
        handler.post(animRunnable);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundWithNotification();
        if (Settings.canDrawOverlays(this)) {
            addBall();
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ball == null && Settings.canDrawOverlays(this)) addBall();
        applySettings(); // v9: size/peek/theme/activity choices, live
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        removePanel();
        if (ball != null) {
            try { wm.removeView(ball); } catch (Exception ignored) {}
            ball = null;
        }
        super.onDestroy();
    }

    // ---------- notification / foreground ----------

    private void startForegroundWithNotification() {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    "Moon Ball", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Floating Moon ball");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        Notification notif = b
                .setContentTitle("Moon Ball is floating")
                .setContentText("Tap the ball to chat. Brain: Termux, type moon")
                .setSmallIcon(R.drawable.ic_moon)
                .setContentIntent(openPi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        "Stop ball", stopPi)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            // Never crash the service over the FGS type; retry plain.
            try { startForeground(NOTIF_ID, notif); } catch (Exception ignored) {}
        }
    }

    // ---------- ball ----------

    private void addBall() {
        ball = new BallView(this);
        ball.setContentDescription("Moon floating ball. Tap to chat, drag to move.");
        ball.setMood(BallView.MOOD_HAPPY, 2000);
        int size = dp(Prefs.ballSizeDp(this));
        ballParams = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        ballParams.x = dm.widthPixels - size - dp(10);
        ballParams.y = dm.heightPixels / 3;
        ball.setOnTouchListener(new BallTouch());
        try {
            wm.addView(ball, ballParams);
            schedulePeek();
            handler.removeCallbacks(activityPoll);
            handler.post(activityPoll);
        } catch (Exception e) {
            ball = null;
        }
    }

    private class BallTouch implements View.OnTouchListener {
        private float downRawX, downRawY;
        private int startX, startY;
        private long downMs;
        private boolean dragged;

        @Override public boolean onTouch(View v, MotionEvent e) {
            ball.poke();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    ball.stopActivity();
                    if (animRunnable != null) handler.removeCallbacks(animRunnable);
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    startX = ballParams.x;
                    startY = ballParams.y;
                    downMs = System.currentTimeMillis();
                    dragged = false;
                    cancelPeek();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downRawX;
                    float dy = e.getRawY() - downRawY;
                    if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) dragged = true;
                    if (dragged) {
                        peeked = false;
                        ball.setPeekLook(0);
                        ballParams.x = startX + Math.round(dx);
                        ballParams.y = clampY(startY + Math.round(dy));
                        updateBall();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    long held = System.currentTimeMillis() - downMs;
                    if (!dragged && held < 600) {
                        ball.squash();
                        if (peeked) {
                            unpeek(() -> togglePanel());
                        } else {
                            togglePanel();
                            schedulePeek();
                        }
                    } else {
                        ball.squash();
                        snapToEdge();
                    }
                    return true;
                }
                default:
                    return false;
            }
        }
    }

    private int clampY(int y) {
        int h = getResources().getDisplayMetrics().heightPixels;
        return Math.max(dp(24), Math.min(y, h - ballParams.height - dp(24)));
    }

    private void updateBall() {
        if (ball == null) return;
        try { wm.updateViewLayout(ball, ballParams); } catch (Exception ignored) {}
    }

    private void snapToEdge() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int targetX = (ballParams.x + ballParams.width / 2 < screenW / 2)
                ? dp(6) : screenW - ballParams.width - dp(6);
        animateBallX(targetX, this::schedulePeek);
    }

    /** v9: Settings changed - resize ball, reload face/panel, honor peek toggle. */
    private void applySettings() {
        if (ball != null) {
            ball.reloadPrefs();
            int size = dp(Prefs.ballSizeDp(this));
            if (ballParams != null && ballParams.width != size) {
                int cx = ballParams.x + ballParams.width / 2;
                ballParams.width = size;
                ballParams.height = size;
                ballParams.x = cx - size / 2;
                ballParams.y = clampY(ballParams.y);
                updateBall();
            }
        }
        if (panel != null) panel.applyTheme();
        if (!Prefs.peek(this)) {
            cancelPeek();
            if (peeked) unpeek(null);
        } else if (!panelShown && !peeked) {
            schedulePeek();
        }
    }

    private void schedulePeek() {
        cancelPeek();
        if (panelShown || !Prefs.peek(this)) return;
        peekRunnable = () -> {
            if (ball == null || panelShown) return;
            int screenW = getResources().getDisplayMetrics().widthPixels;
            boolean left = ballParams.x + ballParams.width / 2 < screenW / 2;
            int targetX = left ? -ballParams.width / 2
                    : screenW - ballParams.width / 2;
            peeked = true;
            if (ball != null) ball.setPeekLook(left ? 1 : -1);
            animateBallX(targetX, null);
        };
        handler.postDelayed(peekRunnable, 18000); // v8: activities first, peek later
    }

    private void cancelPeek() {
        if (peekRunnable != null) handler.removeCallbacks(peekRunnable);
        peekRunnable = null;
    }

    private void unpeek(Runnable after) {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        boolean left = ballParams.x + ballParams.width / 2 < screenW / 2;
        int targetX = left ? dp(6) : screenW - ballParams.width - dp(6);
        peeked = false;
        if (ball != null) ball.setPeekLook(0);
        animateBallX(targetX, after);
    }

    private void animateBallX(final int targetX, final Runnable after) {
        if (animRunnable != null) handler.removeCallbacks(animRunnable);
        final int fromX = ballParams.x;
        final long start = System.currentTimeMillis();
        animRunnable = new Runnable() {
            @Override public void run() {
                if (ball == null) return;
                float p = Math.min(1f, (System.currentTimeMillis() - start) / 260f);
                float ease = 1f - (1f - p) * (1f - p);
                ballParams.x = Math.round(fromX + (targetX - fromX) * ease);
                updateBall();
                if (p < 1f) {
                    handler.postDelayed(this, 16);
                } else if (after != null) {
                    after.run();
                }
            }
        };
        handler.post(animRunnable);
    }

    // ---------- chat panel ----------

    private void togglePanel() {
        if (panelShown) hidePanel(); else showPanel();
    }

    private void showPanel() {
        if (panelShown) return;
        cancelPeek();
        if (panel == null) {
            panel = new ChatPanel(this, this::hidePanel,
                    (mood, durationMs) -> { if (ball != null) ball.setMood(mood, durationMs); });
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = Math.min(dm.widthPixels - dp(24), dp(440));
        // v11: higher on screen + shorter, so keyboard never covers input
        int height = Math.min((int) (dm.heightPixels * 0.52f), dp(500));
        panelParams = new WindowManager.LayoutParams(
                width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Focusable (no FLAG_NOT_FOCUSABLE) so EditText + keyboard work.
                // No WATCH_OUTSIDE_TOUCH: tapping the ball must toggle-close,
                // not race an outside-touch close into reopening.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        panelParams.y = dp(36);
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        try {
            wm.addView(panel, panelParams);
            panelShown = true;
            panel.onOpened();
            // Bring ball above panel so tap-to-close still works if they overlap.
            if (ball != null) {
                try {
                    wm.removeView(ball);
                    wm.addView(ball, ballParams);
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            panelShown = false;
        }
    }

    private void hidePanel() {
        removePanel();
        schedulePeek();
    }

    private void removePanel() {
        if (panel != null && panelShown) {
            hideKeyboard();
            try { wm.removeView(panel); } catch (Exception ignored) {}
        }
        panelShown = false;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && panel != null) {
                imm.hideSoftInputFromWindow(panel.getWindowToken(), 0);
            }
        } catch (Exception ignored) {}
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
