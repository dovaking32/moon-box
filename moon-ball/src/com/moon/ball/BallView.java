package com.moon.ball;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

/**
 * Glossy black ball: silver rim, little ears, white oval eyes, small smile.
 * Self-animates: blink, look-around, bounce, squash, tilt, sleep/breathe.
 * Pure Canvas, no assets, no dependencies.
 */
public class BallView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final long startMs = SystemClock.uptimeMillis();

    private boolean running = false;
    private long lastInteractMs = SystemClock.uptimeMillis();
    private long squashStartMs = 0;
    private boolean mini = false;

    // v7 expressions / moods, triggered by chat states.
    public static final int MOOD_NORMAL = 0;
    public static final int MOOD_HAPPY = 1;
    public static final int MOOD_THINKING = 2;
    public static final int MOOD_SURPRISED = 3;
    public static final int MOOD_SLEEPY = 4;
    public static final int MOOD_WINK = 5;
    public static final int MOOD_NOTEBOOK = 6;
    public static final int MOOD_DONE = 7;
    private int mood = MOOD_NORMAL;
    private long moodUntilMs = 0;
    private int peekLook = 0; // -1 look left, +1 look right (toward screen)

    // v8 little idle activities (less sleep, more playing).
    public static final int ACT_NONE = 0;
    public static final int ACT_LOOK = 1;
    public static final int ACT_DOODLE = 2;
    public static final int ACT_PEEK = 3;
    public static final int ACT_BOUNCE = 4;
    public static final int ACT_WINK = 5;
    public static final int ACT_ROLL = 6;
    public static final int ACT_STAR = 7;
    public static final int ACT_MUSIC = 8;
    public static final int ACT_CLOCK = 9;
    public static final int ACT_STRETCH = 10;
    public static final int ACT_HIDESEEK = 11;
    public static final int ACT_DIZZY = 12;
    public static final int ACT_HEART = 13;
    public static final int ACT_RAIN = 14;
    public static final int ACT_SHADES = 15;
    public static final int ACT_JUMPROPE = 16;
    public static final String[] ACTIVITY_NAMES = {"none", "look around",
            "notebook doodle", "peek", "bounce", "wink", "ball roll",
            "star catch", "music bob", "look at clock", "stretch/yawn",
            "hide-seek", "dizzy spin", "heart pop", "rain cloud shake-off",
            "sunglasses pose", "jump rope"};
    private int activity = ACT_NONE;
    private long activityStartMs = 0;
    private long activityUntilMs = 0;
    private long activityDurationMs = 2800;
    // v9 settings (reloaded from Prefs)
    private boolean[] actEnabled = new boolean[17];
    private int sleepMin = 3;
    private float speedFactor = 1f;
    private boolean moodRimOn = true;
    private boolean notebookOn = true;
    private long nextActivityMs = SystemClock.uptimeMillis() + 5000;
    private final java.util.Random random = new java.util.Random();

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            if (!mini && currentMood() == MOOD_NORMAL) {
                if (sleepMin > 0 && now - lastInteractMs > sleepMin * 60000L
                        && currentActivity() == ACT_NONE) {
                    // Idle past sleep timer: brief 12s sleepy, then stretch awake.
                    setMood(MOOD_SLEEPY, 12000);
                    handler.postDelayed(() -> startActivity(ACT_STRETCH, 2800), 12500);
                    lastInteractMs = now; // don't re-sleep right away
                } else if (currentActivity() == ACT_NONE && now >= nextActivityMs) {
                    int act = pickEnabledActivity();
                    long dur = Math.max(900, Math.round(2800 / speedFactor));
                    if (act != ACT_NONE) startActivity(act, dur);
                    nextActivityMs = now + dur + Math.round(
                            (5000 + random.nextInt(6000)) / speedFactor);
                }
            }
            invalidate();
            handler.postDelayed(this, 33);
        }
    };

    public BallView(Context context) {
        super(context);
        stroke.setStyle(Paint.Style.STROKE);
        white.setColor(Color.WHITE);
        white.setStyle(Paint.Style.FILL);
        gloss.setColor(Color.WHITE);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        reloadPrefs();
    }

    /** v9: re-read Settings tab choices (activities, sleep, speed, rim, notebook). */
    public void reloadPrefs() {
        for (int i = 1; i <= 16; i++) actEnabled[i] = Prefs.activityOn(getContext(), i);
        if (!Prefs.notebook(getContext())) actEnabled[ACT_DOODLE] = false;
        sleepMin = Prefs.sleepMinutes(getContext());
        speedFactor = Math.max(0.5f, Math.min(2f, Prefs.speedPercent(getContext()) / 100f));
        moodRimOn = Prefs.moodRim(getContext());
        notebookOn = Prefs.notebook(getContext());
        invalidate();
    }

    private int pickEnabledActivity() {
        int[] on = new int[16];
        int n = 0;
        for (int i = 1; i <= 16; i++) if (actEnabled[i]) on[n++] = i;
        return n == 0 ? ACT_NONE : on[random.nextInt(n)];
    }

    public void setMini(boolean mini) { this.mini = mini; }
    public void poke() {
        lastInteractMs = SystemClock.uptimeMillis();
        long soon = lastInteractMs + 7000;
        if (nextActivityMs < soon) nextActivityMs = soon;
    }
    public void squash() { squashStartMs = SystemClock.uptimeMillis(); poke(); }
    public boolean isSleeping() {
        // v8: sleep is rare and brief (see tick) - activities instead.
        return !mini && currentMood() == MOOD_SLEEPY;
    }
    public void startActivity(int act, long durationMs) {
        activity = act;
        activityStartMs = SystemClock.uptimeMillis();
        activityDurationMs = Math.max(1, durationMs);
        activityUntilMs = activityStartMs + durationMs;
        invalidate();
    }
    public void stopActivity() {
        activity = ACT_NONE;
        activityUntilMs = 0;
        nextActivityMs = SystemClock.uptimeMillis() + 6000 + random.nextInt(5000);
    }
    public int currentActivity() {
        if (activity != ACT_NONE && SystemClock.uptimeMillis() > activityUntilMs) {
            activity = ACT_NONE;
        }
        return activity;
    }
    public void setMood(int newMood, long durationMs) {
        mood = newMood;
        moodUntilMs = durationMs > 0
                ? SystemClock.uptimeMillis() + durationMs : 0;
        poke();
        invalidate();
    }
    public void showNotebook(long durationMs) { setMood(MOOD_NOTEBOOK, durationMs); }
    public int currentMood() {
        if (moodUntilMs > 0 && SystemClock.uptimeMillis() > moodUntilMs) {
            mood = MOOD_NORMAL;
            moodUntilMs = 0;
        }
        return mood;
    }
    public void setPeekLook(int dir) { peekLook = dir; invalidate(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        handler.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float t = (SystemClock.uptimeMillis() - startMs) / 1000f;
        int moodNow = currentMood();
        boolean sleeping = isSleeping();
        int act = mini ? ACT_NONE : currentActivity();
        float actP = act == ACT_NONE ? 0f : Math.min(1f,
                (SystemClock.uptimeMillis() - activityStartMs) / (float) activityDurationMs);
        float actT = actP * 2.8f; // seconds into activity

        // Bounce + breathe + squash.
        float bounce = sleeping ? 0f : (float) Math.abs(Math.sin(t * 2.2)) * h * 0.035f;
        float breathe = 1f + (float) Math.sin(t * (sleeping ? 1.1 : 2.0)) * 0.015f;
        float squashX = 1f, squashY = 1f;
        long sinceSquash = SystemClock.uptimeMillis() - squashStartMs;
        if (squashStartMs > 0 && sinceSquash < 450) {
            float p = sinceSquash / 450f;
            float amt = (float) Math.sin(p * Math.PI) * 0.18f;
            squashX = 1f + amt;
            squashY = 1f - amt;
        }
        float tilt = sleeping ? 4f : (float) Math.sin(t * 0.9) * 5f;
        float actOffX = 0f, actOffY = 0f, actScaleX = 1f, actScaleY = 1f;
        float rr0 = Math.min(w, h) * 0.40f;
        if (act == ACT_BOUNCE) bounce += (float) Math.abs(Math.sin(actT * 6.0)) * h * 0.09f;
        if (act == ACT_MUSIC) { tilt += (float) Math.sin(actT * 7.0) * 9f;
            actOffY = -(float) Math.abs(Math.sin(actT * 7.0)) * rr0 * 0.14f; }
        if (act == ACT_ROLL) tilt += actP * 360f;
        if (act == ACT_DIZZY) tilt += (float) Math.sin(actT * 10.0) * 16f * (1f - actP);
        if (act == ACT_STRETCH) { float k = (float) Math.sin(Math.min(1f, actP * 1.4f) * Math.PI);
            actScaleY = 1f + k * 0.16f; actScaleX = 1f - k * 0.07f; }
        if (act == ACT_JUMPROPE) actOffY = -(float) Math.abs(Math.sin(actT * 5.6)) * rr0 * 0.30f;
        if (act == ACT_PEEK) actOffX = (peekLook != 0 ? peekLook : 1) * rr0 * 0.22f
                * (float) Math.sin(Math.min(1f, actP * 1.2f) * Math.PI);
        if (act == ACT_HIDESEEK) actOffX = rr0 * 0.34f
                * (float) Math.sin(actP * Math.PI * 2.0);
        if (act == ACT_RAIN && actP > 0.68f)
            actOffX = (float) Math.sin(actT * 42.0) * rr0 * 0.07f; // shake off
        if (act == ACT_CLOCK) tilt += (float) Math.sin(actT * 5.0) * 6f; // nod

        float cx = w / 2f + actOffX;
        float cy = h / 2f + h * 0.04f - bounce + actOffY;
        float r = Math.min(w, h) * 0.40f;

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(tilt);
        canvas.scale(breathe * squashX * actScaleX, breathe * squashY * actScaleY);
        canvas.translate(-cx, -cy);

        // Ears: black circles with silver rim, tucked behind the ball.
        float earR = r * 0.34f;
        float earY = cy - r * 0.78f;
        float earDx = r * 0.72f;
        drawEar(canvas, cx - earDx, earY, earR);
        drawEar(canvas, cx + earDx, earY, earR);

        // Soft shadow under ball.
        fill.setShader(null);
        fill.setColor(0x55000000);
        canvas.drawOval(new RectF(cx - r * 0.75f, cy + r * 0.92f,
                cx + r * 0.75f, cy + r * 1.08f), fill);

        // Glossy black body.
        RadialGradient grad = new RadialGradient(
                cx - r * 0.35f, cy - r * 0.45f, r * 1.55f,
                new int[]{0xFF3A3F52, 0xFF14141E, 0xFF050508},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        fill.setShader(grad);
        canvas.drawCircle(cx, cy, r, fill);
        fill.setShader(null);

        // Mood rim: silver normal, purple thinking/notebook, green done.
        int rim = 0xFFC9D1E0;
        if (moodRimOn && (moodNow == MOOD_THINKING || moodNow == MOOD_NOTEBOOK)) rim = 0xFF9B7BFF;
        else if (moodRimOn && moodNow == MOOD_DONE) rim = 0xFF3DDC68;
        stroke.setColor(rim);
        stroke.setStrokeWidth(Math.max(2f, r * 0.055f));
        canvas.drawCircle(cx, cy, r - stroke.getStrokeWidth() / 2f, stroke);
        stroke.setColor(0x66FFFFFF);
        stroke.setStrokeWidth(Math.max(1f, r * 0.02f));
        canvas.drawCircle(cx, cy, r * 0.92f, stroke);

        // Gloss highlight.
        gloss.setAlpha(70);
        canvas.save();
        canvas.rotate(-24f, cx - r * 0.38f, cy - r * 0.55f);
        canvas.drawOval(new RectF(cx - r * 0.62f, cy - r * 0.72f,
                cx - r * 0.14f, cy - r * 0.38f), gloss);
        canvas.restore();
        gloss.setAlpha(255);

        // Eyes: white ovals that look around and blink; closed lines asleep.
        float lookX = sleeping ? 0f : (float) Math.sin(t * 0.55) * r * 0.07f;
        float lookY = sleeping ? 0f : (float) Math.cos(t * 0.42) * r * 0.045f;
        if (peekLook != 0 && !sleeping) { lookX = peekLook * r * 0.13f; lookY = 0f; }
        if (moodNow == MOOD_THINKING) { lookX = r * 0.10f; lookY = -r * 0.07f; }
        if (moodNow == MOOD_NOTEBOOK) { lookX = r * 0.10f; lookY = r * 0.10f; }
        if (act == ACT_LOOK) { lookX = (float) Math.sin(actT * 3.4) * r * 0.15f;
            lookY = (float) Math.cos(actT * 2.6) * r * 0.07f; }
        if (act == ACT_DOODLE) { lookX = r * 0.10f; lookY = r * 0.10f; }
        if (act == ACT_PEEK || act == ACT_HIDESEEK)
            lookX = (peekLook != 0 ? peekLook : 1) * r * 0.14f;
        if (act == ACT_STAR) { lookX = r * 0.06f; lookY = -r * 0.10f; }
        if (act == ACT_CLOCK) { lookX = r * 0.13f; lookY = -r * 0.09f; }
        if (act == ACT_RAIN) lookY = -r * 0.08f;
        float eyeDx = r * 0.36f;
        float eyeY = cy - r * 0.08f + lookY;
        float eyeW = r * 0.155f;
        float eyeH = r * 0.27f;
        float blink = 1f;
        if (!sleeping && !mini) {
            float cycle = t % 3.4f;
            if (cycle > 3.22f) blink = Math.max(0.08f, 1f - (cycle - 3.22f) / 0.09f);
            if (cycle < 0.09f) blink = Math.max(0.08f, cycle / 0.09f);
        }
        if (sleeping) {
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(Math.max(2f, r * 0.05f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(cx - eyeDx - eyeW, eyeY, cx - eyeDx + eyeW, eyeY, stroke);
            canvas.drawLine(cx + eyeDx - eyeW, eyeY, cx + eyeDx + eyeW, eyeY, stroke);
            // Sleepy Z.
            white.setTextSize(r * 0.34f);
            white.setFakeBoldText(true);
            float zx = cx + r * 0.55f + (float) Math.sin(t * 1.4) * r * 0.04f;
            float zy = cy - r * 0.85f - ((t * 0.25f) % 0.3f) * r;
            canvas.drawText("z", zx, zy, white);
        } else if (moodNow == MOOD_HAPPY || moodNow == MOOD_DONE
                || act == ACT_HEART || (act == ACT_STAR && actP > 0.55f)) {
            // Happy crescent eyes.
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(Math.max(2f, r * 0.06f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawArc(new RectF(cx - eyeDx - eyeW * 1.15f, eyeY - eyeH * 0.55f,
                    cx - eyeDx + eyeW * 1.15f, eyeY + eyeH * 0.75f), 200f, 140f, false, stroke);
            canvas.drawArc(new RectF(cx + eyeDx - eyeW * 1.15f, eyeY - eyeH * 0.55f,
                    cx + eyeDx + eyeW * 1.15f, eyeY + eyeH * 0.75f), 200f, 140f, false, stroke);
        } else if (moodNow == MOOD_WINK || act == ACT_WINK) {
            float eh = eyeH * blink;
            canvas.drawOval(new RectF(cx - eyeDx - eyeW + lookX, eyeY - eh,
                    cx - eyeDx + eyeW + lookX, eyeY + eh), white);
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(Math.max(2f, r * 0.055f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(cx + eyeDx - eyeW, eyeY, cx + eyeDx + eyeW, eyeY, stroke);
        } else {
            float scale = moodNow == MOOD_SURPRISED ? 1.35f : 1f;
            float eh = eyeH * blink * scale;
            float ew = eyeW * scale;
            canvas.drawOval(new RectF(cx - eyeDx - ew + lookX, eyeY - eh,
                    cx - eyeDx + ew + lookX, eyeY + eh), white);
            canvas.drawOval(new RectF(cx + eyeDx - ew + lookX, eyeY - eh,
                    cx + eyeDx + ew + lookX, eyeY + eh), white);
        }

        // Mouth by mood (small smile is the resting face).
        stroke.setColor(Color.WHITE);
        stroke.setStrokeWidth(Math.max(2f, r * 0.055f));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        if (act == ACT_STRETCH && actP > 0.35f && actP < 0.8f) {
            canvas.drawOval(new RectF(cx - r * 0.13f, cy + r * 0.26f,
                    cx + r * 0.13f, cy + r * 0.60f), stroke); // yawn
        } else if (moodNow == MOOD_SURPRISED) {
            canvas.drawOval(new RectF(cx - r * 0.11f, cy + r * 0.28f,
                    cx + r * 0.11f, cy + r * 0.58f), stroke);
        } else if (moodNow == MOOD_THINKING) {
            canvas.drawLine(cx - r * 0.13f, cy + r * 0.42f,
                    cx + r * 0.13f, cy + r * 0.38f, stroke);
        } else {
            float smileW = (moodNow == MOOD_HAPPY || moodNow == MOOD_DONE)
                    ? r * 0.32f : r * 0.24f;
            RectF smile = new RectF(cx - smileW + lookX * 0.5f, cy + r * 0.16f,
                    cx + smileW + lookX * 0.5f, cy + r * 0.52f);
            canvas.drawArc(smile, 18f, 144f, false, stroke);
        }

        if (moodNow == MOOD_THINKING && !mini) drawThinkingDots(canvas, cx, cy, r, t);
        if (notebookOn && (moodNow == MOOD_NOTEBOOK || act == ACT_DOODLE) && !mini)
            drawNotebook(canvas, cx, cy, r, t);
        if (!mini) drawActivityProps(canvas, cx, cy, r, t, act, actP, actT);

        canvas.restore();
    }

    private void drawThinkingDots(Canvas canvas, float cx, float cy, float r, float t) {
        for (int i = 0; i < 3; i++) {
            float phase = (t * 2.2f + i * 0.33f) % 1f;
            float lift = (float) Math.sin(phase * Math.PI) * r * 0.10f;
            fill.setShader(null);
            fill.setColor(0xFFB9A7FF);
            fill.setAlpha(120 + (int) (135 * Math.sin(phase * Math.PI)));
            canvas.drawCircle(cx + (i - 1) * r * 0.34f,
                    cy - r * 1.22f - lift, r * 0.085f, fill);
        }
        fill.setAlpha(255);
    }

    private void drawNotebook(Canvas canvas, float cx, float cy, float r, float t) {
        // Tiny notebook pulled out at lower-right, pencil scribbling.
        float nx = cx + r * 0.28f, ny = cy + r * 0.08f;
        float nw = r * 0.92f, nh = r * 0.86f;
        canvas.save();
        canvas.rotate(-8f, nx + nw / 2f, ny + nh / 2f);
        fill.setShader(null);
        fill.setColor(0xFFF4F1E6);
        canvas.drawRoundRect(new RectF(nx, ny, nx + nw, ny + nh), r * 0.08f, r * 0.08f, fill);
        stroke.setColor(0xFF8B8BFF);
        stroke.setStrokeWidth(Math.max(1.5f, r * 0.035f));
        canvas.drawRoundRect(new RectF(nx, ny, nx + nw, ny + nh), r * 0.08f, r * 0.08f, stroke);
        // Spiral rings.
        fill.setColor(0xFF9B7BFF);
        for (int i = 0; i < 4; i++) {
            canvas.drawCircle(nx + r * 0.07f, ny + nh * (0.18f + i * 0.22f), r * 0.035f, fill);
        }
        // Written lines; last line grows as he scribbles.
        stroke.setColor(0xFF55556E);
        stroke.setStrokeWidth(Math.max(1.5f, r * 0.04f));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 3; i++) {
            float ly = ny + nh * (0.28f + i * 0.24f);
            float end = nx + nw * 0.82f;
            if (i == 2) end = nx + nw * (0.35f + 0.45f * ((t * 0.7f) % 1f));
            canvas.drawLine(nx + nw * 0.22f, ly, end, ly, stroke);
        }
        // Pencil wiggling over the last line.
        float px = nx + nw * (0.35f + 0.45f * ((t * 0.7f) % 1f));
        float py = ny + nh * 0.76f + (float) Math.sin(t * 18f) * r * 0.02f;
        Path pencil = new Path();
        pencil.moveTo(px, py);
        pencil.lineTo(px + r * 0.34f, py - r * 0.34f);
        pencil.lineTo(px + r * 0.44f, py - r * 0.24f);
        pencil.lineTo(px + r * 0.10f, py + r * 0.10f);
        pencil.close();
        fill.setColor(0xFFFFC44D);
        canvas.drawPath(pencil, fill);
        canvas.restore();
    }


    private void drawActivityProps(Canvas canvas, float cx, float cy, float r,
            float t, int act, float p, float at) {
        fill.setShader(null);
        if (act == ACT_STAR) {
            float sx = cx + r * 0.55f - p * r * 0.35f;
            float sy = cy - r * 1.55f + Math.min(1f, p / 0.55f) * r * 0.75f;
            drawStar(canvas, sx, sy, r * 0.20f, 0xFFFFD54D);
            if (p > 0.55f) { // catch sparkle
                stroke.setColor(0xFFFFD54D);
                stroke.setStrokeWidth(Math.max(2f, r * 0.045f));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                for (int i = 0; i < 6; i++) {
                    double a = i * Math.PI / 3.0 + t;
                    canvas.drawLine(sx + (float) Math.cos(a) * r * 0.24f,
                            sy + (float) Math.sin(a) * r * 0.24f,
                            sx + (float) Math.cos(a) * r * 0.36f,
                            sy + (float) Math.sin(a) * r * 0.36f, stroke);
                }
            }
        } else if (act == ACT_MUSIC) {
            white.setTextSize(r * 0.42f);
            white.setFakeBoldText(true);
            for (int i = 0; i < 3; i++) {
                float ph = (at * 0.7f + i * 0.33f) % 1f;
                fill.setColor(0xFFB9A7FF);
                canvas.drawText(i % 2 == 0 ? "\u266A" : "\u266B",
                        cx + (i - 1) * r * 0.62f, cy - r * (0.95f + ph * 0.55f), white);
            }
        } else if (act == ACT_CLOCK) {
            float kx = cx + r * 0.78f, ky = cy - r * 0.82f, kr = r * 0.34f;
            fill.setColor(0xFFF4F1E6);
            canvas.drawCircle(kx, ky, kr, fill);
            stroke.setColor(0xFF55556E);
            stroke.setStrokeWidth(Math.max(2f, r * 0.045f));
            canvas.drawCircle(kx, ky, kr, stroke);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(kx, ky, kx + kr * 0.45f, ky - kr * 0.55f, stroke);
            double a = at * 2.4;
            canvas.drawLine(kx, ky, kx + (float) Math.sin(a) * kr * 0.75f,
                    ky - (float) Math.cos(a) * kr * 0.75f, stroke);
        } else if (act == ACT_DIZZY) {
            for (int i = 0; i < 3; i++) {
                double a = t * 4.5 + i * 2.1;
                drawStar(canvas, cx + (float) Math.cos(a) * r * 0.78f,
                        cy - r * 0.95f + (float) Math.sin(a) * r * 0.16f,
                        r * 0.11f, 0xFFFFD54D);
            }
            // Spiral-ish dizzy eyes overlay.
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(Math.max(1.5f, r * 0.04f));
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float ex = cx + sgn * r * 0.36f, ey = cy - r * 0.08f;
                canvas.drawArc(new RectF(ex - r * 0.13f, ey - r * 0.16f,
                        ex + r * 0.13f, ey + r * 0.16f), t * 220f, 300f, false, stroke);
            }
        } else if (act == ACT_HEART) {
            float hp = (float) Math.sin(Math.min(1f, p * 1.25f) * Math.PI);
            drawHeart(canvas, cx + r * 0.42f, cy - r * (0.95f + hp * 0.35f),
                    r * 0.30f * (0.5f + hp * 0.7f));
        } else if (act == ACT_RAIN) {
            float cloudA = p < 0.15f ? p / 0.15f : (p > 0.72f ? Math.max(0f, 1f - (p - 0.72f) / 0.2f) : 1f);
            fill.setColor(0xFF8FA3BF);
            fill.setAlpha((int) (255 * cloudA));
            float kx = cx, ky = cy - r * 1.18f;
            canvas.drawCircle(kx - r * 0.34f, ky, r * 0.30f, fill);
            canvas.drawCircle(kx, ky - r * 0.14f, r * 0.38f, fill);
            canvas.drawCircle(kx + r * 0.34f, ky, r * 0.30f, fill);
            canvas.drawRect(kx - r * 0.34f, ky, kx + r * 0.34f, ky + r * 0.24f, fill);
            stroke.setColor(0xFF7FC4FF);
            stroke.setAlpha((int) (255 * cloudA));
            stroke.setStrokeWidth(Math.max(2f, r * 0.045f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            if (p > 0.15f && p < 0.72f) {
                for (int i = 0; i < 5; i++) {
                    float dx = cx + (i - 2) * r * 0.28f;
                    float dy = ky + r * 0.38f + ((at * 2.2f + i * 0.21f) % 0.45f) * r;
                    canvas.drawLine(dx, dy, dx - r * 0.05f, dy + r * 0.16f, stroke);
                }
            }
            fill.setAlpha(255);
            stroke.setAlpha(255);
        } else if (act == ACT_SHADES) {
            float drop = Math.min(1f, p / 0.25f);
            float ey = cy - r * 0.42f + drop * r * 0.34f;
            fill.setColor(0xFF101018);
            canvas.drawRoundRect(new RectF(cx - r * 0.66f, ey - r * 0.20f,
                    cx - r * 0.06f, ey + r * 0.20f), r * 0.10f, r * 0.10f, fill);
            canvas.drawRoundRect(new RectF(cx + r * 0.06f, ey - r * 0.20f,
                    cx + r * 0.66f, ey + r * 0.20f), r * 0.10f, r * 0.10f, fill);
            stroke.setColor(0xFF101018);
            stroke.setStrokeWidth(Math.max(2.5f, r * 0.07f));
            canvas.drawLine(cx - r * 0.06f, ey - r * 0.06f, cx + r * 0.06f, ey - r * 0.06f, stroke);
            stroke.setColor(0xAAFFFFFF);
            stroke.setStrokeWidth(Math.max(1.5f, r * 0.035f));
            canvas.drawLine(cx - r * 0.52f, ey + r * 0.10f, cx - r * 0.30f, ey - r * 0.12f, stroke);
            canvas.drawLine(cx + r * 0.20f, ey + r * 0.10f, cx + r * 0.42f, ey - r * 0.12f, stroke);
        } else if (act == ACT_JUMPROPE) {
            float ph = (float) Math.sin(at * 5.6);
            stroke.setColor(0xFFFF8FB3);
            stroke.setStrokeWidth(Math.max(2f, r * 0.05f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            RectF rope = new RectF(cx - r * 1.02f, cy - r * 1.05f,
                    cx + r * 1.02f, cy + r * 1.18f);
            // Rope sweeps over head then under feet with the hop.
            if (ph > 0) canvas.drawArc(rope, 180f, 180f, false, stroke);
            else canvas.drawArc(rope, 0f, 180f, false, stroke);
            fill.setColor(0xFFFF8FB3);
            canvas.drawCircle(cx - r * 1.02f, cy + r * 0.06f, r * 0.07f, fill);
            canvas.drawCircle(cx + r * 1.02f, cy + r * 0.06f, r * 0.07f, fill);
        }
    }

    private void drawStar(Canvas canvas, float x, float y, float rad, int color) {
        Path star = new Path();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5.0;
            float radI = i % 2 == 0 ? rad : rad * 0.45f;
            float px = x + (float) Math.cos(a) * radI;
            float py = y + (float) Math.sin(a) * radI;
            if (i == 0) star.moveTo(px, py); else star.lineTo(px, py);
        }
        star.close();
        fill.setShader(null);
        fill.setColor(color);
        canvas.drawPath(star, fill);
    }

    private void drawHeart(Canvas canvas, float x, float y, float s) {
        Path heart = new Path();
        heart.moveTo(x, y + s * 0.85f);
        heart.cubicTo(x - s * 1.25f, y + s * 0.05f, x - s * 0.72f, y - s * 0.95f, x, y - s * 0.28f);
        heart.cubicTo(x + s * 0.72f, y - s * 0.95f, x + s * 1.25f, y + s * 0.05f, x, y + s * 0.85f);
        heart.close();
        fill.setShader(null);
        fill.setColor(0xFFFF5C7A);
        canvas.drawPath(heart, fill);
    }

    private void drawEar(Canvas canvas, float x, float y, float r) {
        fill.setShader(null);
        fill.setColor(0xFF0B0B12);
        canvas.drawCircle(x, y, r, fill);
        stroke.setColor(0xFFB9C2D4);
        stroke.setStrokeWidth(Math.max(1.5f, r * 0.14f));
        canvas.drawCircle(x, y, r - stroke.getStrokeWidth() / 2f, stroke);
        fill.setColor(0xFF23232F);
        canvas.drawCircle(x, y, r * 0.52f, fill);
    }
}
