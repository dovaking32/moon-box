package com.moon.ball;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * v10: Home / Connect / GGUF / Settings tabs.
 * Home: overlay permission, Start/Stop ball, previews, diagnostics.
 * Connect: easy 1-2-3-4 to Termux brain + pick your own GGUF.
 * GGUF: offline-brain model manager - pick GGUF or Zip (unzips inside
 * to Download/MoonModels), Use / Delete each model, in-use delete locked.
 * Settings: activities on/off, sleep/size/speed, toggles, theme, brain.
 * Chatting happens in the floating popup, not here and not in Termux.
 * Typing `moon` in Termux still starts everything online.
 */
public class MainActivity extends Activity {
    private static final int REQ_GGUF = 42;

    private TextView status;
    private TextView diag;
    private BallView ball;
    private LinearLayout homeTab, connectTab, ggufTab, settingsTab;
    private Button[] tabButtons = new Button[4];
    private TextView connectStatus;
    private TextView connectChecks;
    private TextView ggufStatus;
    private TextView brainStatus;
    private TextView ggufBrainStatus;
    private TextView ggufTabStatus;
    private LinearLayout modelsList;
    private ProgressBar ggufProgress;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }

        LinearLayout rootAll = new LinearLayout(this);
        rootAll.setOrientation(LinearLayout.VERTICAL);
        rootAll.setBackgroundColor(0xFF0D0D14);

        // ---- Tab bar ----
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(14), dp(14), dp(14), dp(4));
        String[] tabs = {"Home", "Connect", "GGUF", "Settings"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(tabs[i]);
            b.setTextSize(15);
            b.setAllCaps(false);
            b.setOnClickListener(v -> showTab(idx));
            tabButtons[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(50), 1f);
            if (i > 0) lp.leftMargin = dp(8);
            tabBar.addView(b, lp);
        }
        rootAll.addView(tabBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(22), dp(10), dp(22), dp(28));
        scroll.addView(holder);
        rootAll.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        homeTab = buildHome();
        connectTab = buildConnect();
        ggufTab = buildGguf();
        settingsTab = buildSettings();
        holder.addView(homeTab);
        holder.addView(connectTab);
        holder.addView(ggufTab);
        holder.addView(settingsTab);

        setContentView(rootAll);
        showTab(0);
        refreshStatus();
    }

    private void showTab(int idx) {
        homeTab.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        connectTab.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        ggufTab.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        settingsTab.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 4; i++) {
            boolean sel = i == idx;
            tabButtons[i].setTextColor(sel ? Color.WHITE : 0xFFB8B8CC);
            tabButtons[i].setBackground(bg(sel ? 0xFF34346E : 0xFF1C1C28,
                    sel ? 0xFF8B8BFF : 0xFF3A3A58));
        }
        if (idx == 1) refreshConnect();
        if (idx == 2) refreshGgufTab();
        if (idx == 3) refreshBrain();
        refreshStatus();
    }

    // ================= Home =================

    private LinearLayout buildHome() {
        LinearLayout root = col();
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        ball = new BallView(this);
        root.addView(ball, new LinearLayout.LayoutParams(dp(130), dp(130)));

        TextView title = text("Moon Ball", 26, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = text("Glossy black ball over your apps.\n"
                + "Tap it: chat popup opens right there.\n"
                + "Brain lives in Termux: just type  moon",
                15, 0xFFB8B8CC, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(14));
        root.addView(sub);

        status = text("", 15, 0xFF8FE8AC, true);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 0, 0, dp(14));
        root.addView(status);

        root.addView(button("1. Allow overlay", v -> allowOverlay()));
        root.addView(button("2. Start ball", v -> startBall()));
        root.addView(button("Stop ball", v -> stopBall()));
        root.addView(button("Test Termux link", v -> testLink()));
        root.addView(button("Diagnostics", v -> diagnostics()));
        final int[] moodIdx = {0};
        final int[] moods = {BallView.MOOD_HAPPY, BallView.MOOD_THINKING,
                BallView.MOOD_NOTEBOOK, BallView.MOOD_SURPRISED,
                BallView.MOOD_WINK, BallView.MOOD_SLEEPY, BallView.MOOD_DONE};
        final String[] moodNames = {"happy", "thinking", "notebook",
                "surprised", "wink", "sleepy", "done (green rim)"};
        root.addView(button("Preview expressions", v -> {
            int i = moodIdx[0]++ % moods.length;
            ball.setMood(moods[i], 2600);
            diag.setText("Expression: " + moodNames[i] + " (tap again for next)");
        }));

        final int[] actIdx = {0};
        root.addView(button("Preview activities", v -> {
            int act = 1 + (actIdx[0]++ % 16);
            ball.startActivity(act, 2800);
            diag.setText("Activity: " + BallView.ACTIVITY_NAMES[act]
                    + (Prefs.activityOn(this, act) ? "" : "  (OFF in Settings)")
                    + " (tap again for next)");
        }));

        diag = text("", 13, 0xFFCFCFE2, false);
        diag.setPadding(dp(4), dp(16), dp(4), 0);
        root.addView(diag, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return root;
    }

    // ================= Connect =================

    private LinearLayout buildConnect() {
        LinearLayout root = col();
        TextView title = text("Connect to Termux", 24, Color.WHITE, true);
        root.addView(title);
        TextView sub = text("Easy way. No code. Follow 1-2-3, green check = online.",
                15, 0xFFB8B8CC, false);
        sub.setPadding(0, dp(6), 0, dp(10));
        root.addView(sub);

        connectStatus = text("\u25CF Checking brain\u2026", 18, 0xFFB8B8CC, true);
        connectStatus.setGravity(Gravity.CENTER);
        connectStatus.setPadding(dp(10), dp(14), dp(10), dp(14));
        connectStatus.setBackground(bg(0xFF1C1C28, 0xFF3A3A58));
        root.addView(connectStatus);

        root.addView(step("1", "Open Termux",
                "Tap the button below. Termux opens."));
        root.addView(button("Open Termux", v -> openTermux()));
        root.addView(step("2", "Type:  moon",
                "In Termux type moon and press Enter. Wait for "
                        + "\"Floating ball link up\". That starts him online."));
        root.addView(button("Copy \"moon\" to paste", v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("moon", "moon"));
            toast("Copied: moon  - paste it in Termux, press Enter");
        }));
        root.addView(step("3", "Tap Connect, wait for green check",
                "Come back here and tap the big button."));
        Button connect = button("CONNECT TO TERMUX", v -> refreshConnect());
        connect.setTextSize(19);
        connect.setBackground(bg(0xFF1E5C34, 0xFF3DDC68));
        root.addView(connect);

        root.addView(step("4", "Add your own GGUF (optional)",
                "Pick a .gguf or .zip model. It lands in Download/MoonModels "
                        + "(zip unzips inside) and the Termux brain switches "
                        + "to it. Manage/delete brains in the GGUF tab. Keep "
                        + "brains about 2-4 GB on this Moto or he gets slow."));
        ggufStatus = text("", 14, 0xFFCFCFE2, false);
        ggufStatus.setPadding(0, dp(8), 0, 0);
        root.addView(ggufStatus);
        root.addView(button("Pick GGUF or Zip", v -> pickGguf()));

        TextView checksTitle = text("Checks", 18, Color.WHITE, true);
        checksTitle.setPadding(0, dp(18), 0, dp(4));
        root.addView(checksTitle);
        connectChecks = text("", 14, 0xFFCFCFE2, false);
        root.addView(connectChecks);
        return root;
    }

    private LinearLayout step(String num, String head, String body) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(16), 0, 0);
        TextView n = text(num, 20, Color.WHITE, true);
        n.setGravity(Gravity.CENTER);
        n.setBackground(bg(0xFF5B5BD6, 0xFF8B8BFF));
        row.addView(n, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout col = col();
        col.setPadding(dp(12), 0, 0, 0);
        col.addView(text(head, 17, Color.WHITE, true));
        col.addView(text(body, 14, 0xFFB8B8CC, false));
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void refreshConnect() {
        if (connectStatus == null) return;
        String picked = Prefs.ggufName(this);
        ggufStatus.setText(picked.isEmpty()
                ? "Current GGUF: the one already in Termux ~/models"
                : "Picked GGUF: " + picked);
        connectStatus.setText("\u25CF Checking brain\u2026");
        connectStatus.setTextColor(0xFFB8B8CC);
        final StringBuilder checks = new StringBuilder();
        checks.append(checkLine("Overlay allowed", Settings.canDrawOverlays(this),
                "Home tab > 1. Allow overlay"));
        checks.append(checkLine("Ball floating", OverlayService.running,
                "Home tab > 2. Start ball"));
        checks.append(checkLine("Termux installed", installed("com.termux"),
                "Install Termux app"));
        checks.append(checkLine("Termux:Boot installed", installed("com.termux.boot"),
                "Optional: auto-start after reboot"));
        checks.append(checkLine("Moon Bridge installed", installed("com.moon.bridge"),
                "Optional: lets him control apps"));
        checks.append(checkLine("Notifications allowed",
                Build.VERSION.SDK_INT < 33
                        || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                == PackageManager.PERMISSION_GRANTED,
                "Allow notifications for Moon Ball"));
        connectChecks.setText(checks.toString() + "\u2026 Brain: checking");
        TermuxClient.ping((online, detail) -> {
            connectStatus.setText(online
                    ? "\u2713 Termux Brain Online"
                    : "\u2715 Offline - open Termux, type: moon");
            connectStatus.setTextColor(online ? 0xFF3DDC68 : 0xFFF0A0A0);
            connectChecks.setText(checks.toString()
                    + checkLine("Brain online (127.0.0.1:8770)", online,
                            "Termux > type moon > Enter")
                    + (online ? "\nBrain says: " + detail : ""));
        });
    }

    private String checkLine(String label, boolean ok, String fix) {
        return (ok ? "\u2713 " : "\u2715 ") + label
                + (ok ? "\n" : "  ->  " + fix + "\n");
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openTermux() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.termux");
        if (i == null) {
            toast("Termux not found - install the Termux app first");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        toast("Now type:  moon   then Enter");
    }

    // ---- GGUF picker: copy to Download/MoonModels, tell brain to switch ----

    private void pickGguf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_GGUF);
        } catch (Exception e) {
            toast("No file picker found on this phone");
        }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_GGUF || result != RESULT_OK || data == null
                || data.getData() == null) return;
        final Uri uri = data.getData();
        String name = displayName(uri);
        String lower = name == null ? "" : name.toLowerCase();
        if (!lower.endsWith(".gguf") && !lower.endsWith(".zip")) {
            toast("Pick a .gguf brain, or a .zip with a GGUF inside");
            return;
        }
        final boolean isZip = lower.endsWith(".zip");
        final String pickedName = name;
        final long total = displaySize(uri);
        showTab(2); // GGUF tab shows progress + list
        setGgufStatus((isZip ? "Unzipping inside\u2026 " : "Copying\u2026 ")
                + pickedName + "  (big file, keep app open)");
        showProgress(0);
        new Thread(() -> {
            List<String> added = new ArrayList<>();
            String err;
            try {
                if (isZip) err = unzipGgufs(uri, total, added);
                else {
                    String fn = sanitize(pickedName);
                    err = copyOne(uri, fn, total, "Copying " + fn);
                    if (err == null) added.add(fn);
                }
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final String ferr = err;
            runOnUiThread(() -> {
                hideProgress();
                if (ferr != null) {
                    setGgufStatus((isZip ? "Unzip" : "Copy") + " failed: " + ferr);
                    refreshGgufTab();
                    return;
                }
                String first = added.get(0);
                Prefs.setGgufName(this, first);
                writeMarker(first);
                setGgufStatus((isZip
                        ? "Unzipped inside: " + String.join(", ", added)
                                + " -> Download/MoonModels\n"
                        : "Copied to Download/MoonModels/" + first + "\n")
                        + "Switching brain\u2026");
                TermuxClient.command("set_model", first, (reply, s2, online) -> {
                    setGgufStatus(online ? reply
                            : "Saved " + first + ". Brain offline: open Termux, "
                                    + "type moon - he will load this GGUF.");
                    refreshGgufTab();
                    refreshConnect();
                });
            });
        }, "moon-gguf-copy").start();
    }

    private String sanitize(String name) {
        String base = name.substring(name.lastIndexOf('/') + 1);
        return base.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private long displaySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) {}
        return -1;
    }

    private void showProgress(int pct) {
        if (ggufProgress == null) return;
        ggufProgress.setVisibility(View.VISIBLE);
        ggufProgress.setProgress(Math.max(0, Math.min(100, pct)));
    }

    private void hideProgress() {
        if (ggufProgress != null) ggufProgress.setVisibility(View.GONE);
    }

    private void progressUi(int pct, String label) {
        runOnUiThread(() -> {
            showProgress(pct);
            setGgufStatus(label + "  " + pct + "%  (keep app open)");
        });
    }

    /** Counts bytes read so copy/unzip can show real progress. */
    private static class Counting extends FilterInputStream {
        long count = 0;
        Counting(InputStream in) { super(in); }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
        @Override public int read() throws IOException {
            int n = super.read();
            if (n >= 0) count++;
            return n;
        }
    }

    private String copyOne(Uri uri, String fileName, long total, String label) {
        try (InputStream raw = getContentResolver().openInputStream(uri)) {
            if (raw == null) return "could not open picked file";
            Counting in = new Counting(raw);
            return writeMoonModel(in, fileName, () -> {
                if (total > 0) progressUi((int) (in.count * 100 / total), label);
            });
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    /** Unzip inside: every .gguf in the zip lands in Download/MoonModels. */
    private String unzipGgufs(Uri uri, long total, List<String> added) {
        try (InputStream raw = getContentResolver().openInputStream(uri)) {
            if (raw == null) return "could not open picked zip";
            Counting counting = new Counting(raw);
            ZipInputStream zip = new ZipInputStream(counting);
            ZipEntry entry;
            int skipped = 0;
            while ((entry = zip.getNextEntry()) != null) {
                String en = entry.getName();
                if (entry.isDirectory()
                        || !en.toLowerCase().endsWith(".gguf")) {
                    skipped++;
                    continue;
                }
                String fn = sanitize(en);
                String label = "Unzipping inside\u2026 " + fn;
                String err = writeMoonModel(zip, fn, () -> {
                    if (total > 0)
                        progressUi((int) (counting.count * 100 / total), label);
                });
                if (err != null) return err;
                added.add(fn);
            }
            if (added.isEmpty())
                return "no .gguf found inside that zip"
                        + (skipped > 0 ? " (" + skipped + " other files skipped)" : "");
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    private interface ProgressTick { void tick(); }

    /**
     * Stream one GGUF into public Download/MoonModels (Termux can read it).
     * Replaces a same-name model we own, unless it is the brain in use.
     * Does NOT close `in` (zip stream keeps going); caller owns it.
     */
    private String writeMoonModel(InputStream in, String fileName,
                                  ProgressTick tick) {
        try {
            if (fileName.equals(Prefs.ggufName(this))
                    && !mediaStoreModels().isEmpty()) {
                for (ModelRow r : mediaStoreModels()) {
                    if (r.inUse && r.name.equals(fileName))
                        return fileName + " is IN USE - switch brain first, "
                                + "then replace it";
                }
            }
            deleteOwnedMoonModel(fileName);
            byte[] buf = new byte[1024 * 1024];
            long sinceTick = 0;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/MoonModels");
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri dest = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (dest == null) return "could not create file in Downloads";
                try (OutputStream out = getContentResolver().openOutputStream(dest)) {
                    if (out == null) return "could not open output";
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        sinceTick += n;
                        if (sinceTick >= 8L * 1024 * 1024) {
                            sinceTick = 0;
                            tick.tick();
                        }
                    }
                }
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(dest, cv, null, null);
            } else {
                java.io.File dir = new java.io.File(
                        Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_DOWNLOADS), "MoonModels");
                if (!dir.exists() && !dir.mkdirs()) return "could not make folder";
                try (OutputStream out = new java.io.FileOutputStream(
                        new java.io.File(dir, fileName))) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        sinceTick += n;
                        if (sinceTick >= 8L * 1024 * 1024) {
                            sinceTick = 0;
                            tick.tick();
                        }
                    }
                }
            }
            tick.tick();
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    private void deleteOwnedMoonModel(String fileName) {
        for (ModelRow r : mediaStoreModels()) {
            if (r.name.equals(fileName) && r.uri != null && !r.inUse) {
                try { getContentResolver().delete(r.uri, null, null); }
                catch (Exception ignored) {}
            }
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        String seg = uri.getLastPathSegment();
        return seg == null ? null : seg.substring(seg.lastIndexOf('/') + 1);
    }

    private void writeMarker(String fileName) {
        try {
            deleteOwnedMarker();
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, ".moon-selected-model.txt");
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/MoonModels");
                Uri dest = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (dest != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(dest)) {
                        if (out != null) out.write(fileName.getBytes("UTF-8"));
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void deleteOwnedMarker() {
        if (Build.VERSION.SDK_INT < 29) return;
        try (Cursor c = getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID,
                        MediaStore.Downloads.DISPLAY_NAME,
                        MediaStore.Downloads.RELATIVE_PATH},
                null, null, null)) {
            while (c != null && c.moveToNext()) {
                String name = c.getString(1);
                String rel = c.getString(2);
                if (name != null && name.startsWith(".moon-selected-model")
                        && rel != null && rel.contains("MoonModels")) {
                    getContentResolver().delete(
                            android.content.ContentUris.withAppendedId(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    c.getLong(0)), null, null);
                }
            }
        } catch (Exception ignored) {}
    }

    // ================= GGUF tab (v10 model manager) =================

    private LinearLayout buildGguf() {
        LinearLayout root = col();
        root.addView(text("GGUF Brains", 24, Color.WHITE, true));
        TextView badge = text("\u2B24 OFFLINE BRAIN", 14, 0xFF8FE8AC, true);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        badge.setBackground(bg(0xFF14301E, 0xFF3DDC68));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        badge.setLayoutParams(blp);
        root.addView(badge);
        TextView sub = text("Brains run on this phone, no internet needed. "
                + "Pick a .gguf, or a .zip with a GGUF inside - it unzips "
                + "inside to Download/MoonModels. Keep brains about 2-4 GB "
                + "on this Moto or he gets slow.",
                15, 0xFFB8B8CC, false);
        sub.setPadding(0, dp(10), 0, dp(10));
        root.addView(sub);

        ggufBrainStatus = text("\u25CF Checking brain\u2026", 16, 0xFFB8B8CC, true);
        ggufBrainStatus.setGravity(Gravity.CENTER);
        ggufBrainStatus.setPadding(dp(10), dp(12), dp(10), dp(12));
        ggufBrainStatus.setBackground(bg(0xFF1C1C28, 0xFF3A3A58));
        root.addView(ggufBrainStatus);

        Button pick = button("Pick GGUF or Zip", v -> pickGguf());
        pick.setTextSize(18);
        pick.setBackground(bg(0xFF34346E, 0xFF8B8BFF));
        root.addView(pick);

        ggufProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        ggufProgress.setMax(100);
        ggufProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(14));
        plp.topMargin = dp(14);
        ggufProgress.setLayoutParams(plp);
        root.addView(ggufProgress);

        ggufTabStatus = text("", 14, 0xFFCFCFE2, false);
        ggufTabStatus.setPadding(0, dp(8), 0, 0);
        root.addView(ggufTabStatus);

        root.addView(section("Your brains"));
        modelsList = col();
        root.addView(modelsList);
        root.addView(button("Refresh list", v -> refreshGgufTab()));
        TextView note = text("Use = switch brain to that GGUF (restarts him). "
                + "Delete asks first. The brain IN USE can't be deleted - "
                + "switch to another brain first. Brain offline? List shows "
                + "Download/MoonModels; type moon in Termux for the full list.",
                13, 0xFF9A9AB2, false);
        note.setPadding(0, dp(14), 0, 0);
        root.addView(note);
        return root;
    }

    private void refreshGgufTab() {
        if (ggufBrainStatus == null) return;
        ggufBrainStatus.setText("\u25CF Checking brain\u2026");
        ggufBrainStatus.setTextColor(0xFFB8B8CC);
        TermuxClient.command("list_models", null, (reply, s, online) -> {
            ggufBrainStatus.setText(online
                    ? "\u2713 Termux Brain Online"
                    : "\u2715 Brain offline - open Termux, type: moon");
            ggufBrainStatus.setTextColor(online ? 0xFF3DDC68 : 0xFFF0A0A0);
            if (online) renderModels(parseModels(reply), true);
            else renderModels(mediaStoreModels(), false);
        });
    }

    private static class ModelRow {
        String name; long size; boolean inUse; String path; Uri uri;
    }

    private List<ModelRow> parseModels(String reply) {
        List<ModelRow> rows = new ArrayList<>();
        if (reply == null) return rows;
        for (String line : reply.split("\n")) {
            String[] f = line.trim().split("\t");
            if (f.length < 5 || !"MODEL".equals(f[0])) continue;
            ModelRow r = new ModelRow();
            r.name = f[1];
            try { r.size = Long.parseLong(f[2]); } catch (Exception e) { r.size = 0; }
            r.inUse = "1".equals(f[3]);
            r.path = f[4];
            rows.add(r);
        }
        return rows;
    }

    /** Offline fallback: GGUFs this app put in Download/MoonModels. */
    private List<ModelRow> mediaStoreModels() {
        List<ModelRow> rows = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 29) return rows;
        String picked = Prefs.ggufName(this);
        try (Cursor c = getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID,
                        MediaStore.Downloads.DISPLAY_NAME,
                        MediaStore.Downloads.SIZE,
                        MediaStore.Downloads.RELATIVE_PATH},
                null, null, MediaStore.Downloads.DISPLAY_NAME)) {
            while (c != null && c.moveToNext()) {
                String name = c.getString(1);
                String rel = c.getString(3);
                if (name == null || !name.toLowerCase().endsWith(".gguf")) continue;
                if (rel == null || !rel.contains("MoonModels")) continue;
                ModelRow r = new ModelRow();
                r.name = name;
                r.size = c.getLong(2);
                r.inUse = name.equals(picked);
                r.uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                rows.add(r);
            }
        } catch (Exception ignored) {}
        return rows;
    }

    private void renderModels(List<ModelRow> rows, boolean brainOnline) {
        if (modelsList == null) return;
        modelsList.removeAllViews();
        if (rows.isEmpty()) {
            modelsList.addView(text(brainOnline
                    ? "No GGUFs found yet. Pick one above."
                    : "No GGUFs in Download/MoonModels yet. Pick one above, "
                            + "or type moon in Termux to see ~/models too.",
                    15, 0xFFB8B8CC, false));
            return;
        }
        for (ModelRow r : rows) {
            LinearLayout card = col();
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.setBackground(bg(0xFF1C1C28,
                    r.inUse ? 0xFF3DDC68 : 0xFF3A3A58));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(10);
            card.setLayoutParams(clp);
            card.addView(text(r.name, 16, Color.WHITE, true));
            card.addView(text(fmtSize(r.size)
                    + (r.inUse ? "   \u00B7   \u2713 IN USE" : "")
                    + (r.path != null && r.path.contains("/models/")
                            ? "   \u00B7   Termux ~/models"
                            : "   \u00B7   Download/MoonModels"),
                    13, r.inUse ? 0xFF8FE8AC : 0xFF9A9AB2, false));
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button use = smallButton(r.inUse ? "In use" : "Use",
                    v -> useModel(r));
            use.setEnabled(!r.inUse);
            if (r.inUse) use.setTextColor(0xFF8FE8AC);
            Button del = smallButton(r.inUse ? "Delete locked" : "Delete",
                    v -> confirmDelete(r));
            del.setEnabled(!r.inUse);
            del.setTextColor(r.inUse ? 0xFF77778C : 0xFFF0A0A0);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            bp.topMargin = dp(10);
            btns.addView(use, bp);
            LinearLayout.LayoutParams bp2 = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            bp2.topMargin = dp(10);
            bp2.leftMargin = dp(8);
            btns.addView(del, bp2);
            card.addView(btns);
            modelsList.addView(card);
        }
    }

    private Button smallButton(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(bg(0xFF23233A, 0xFF55557A));
        b.setOnClickListener(click);
        return b;
    }

    private String fmtSize(long bytes) {
        if (bytes <= 0) return "size unknown";
        if (bytes >= 1000L * 1000 * 1000)
            return String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9);
        return String.format(java.util.Locale.US, "%.0f MB", bytes / 1e6);
    }

    private void useModel(ModelRow r) {
        Prefs.setGgufName(this, r.name);
        writeMarker(r.name);
        setGgufStatus("Switching brain to " + r.name + " \u2026");
        TermuxClient.command("set_model",
                r.path != null ? r.path : r.name, (reply, s, online) -> {
            setGgufStatus(online ? reply
                    : "Saved " + r.name + ". Brain offline: open Termux, "
                            + "type moon - he will load this GGUF.");
            refreshGgufTab();
            refreshConnect();
        });
    }

    private void confirmDelete(ModelRow r) {
        if (r.inUse) {
            toast("That brain is IN USE - switch first, then delete");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete this brain?")
                .setMessage(r.name + " (" + fmtSize(r.size) + ")\n\n"
                        + "This deletes the GGUF file for good. "
                        + "You would have to download it again.")
                .setNegativeButton("Keep it", null)
                .setPositiveButton("Delete", (d, w) -> deleteModel(r))
                .show();
    }

    private void deleteModel(ModelRow r) {
        setGgufStatus("Deleting " + r.name + " \u2026");
        TermuxClient.command("delete_model",
                r.path != null ? r.path : r.name, (reply, s, online) -> {
            if (online) {
                setGgufStatus(reply);
            } else if (r.uri != null) {
                // Brain offline: delete our own MoonModels file directly.
                int n = 0;
                try { n = getContentResolver().delete(r.uri, null, null); }
                catch (Exception ignored) {}
                setGgufStatus(n > 0
                        ? "Deleted " + r.name + "."
                        : "Could not delete offline. Type moon in Termux, "
                                + "then delete here.");
            } else {
                setGgufStatus("Brain offline. Type moon in Termux, "
                        + "then delete here.");
            }
            refreshGgufTab();
            refreshConnect();
        });
    }

    private void setGgufStatus(String msg) {
        if (ggufTabStatus != null) ggufTabStatus.setText(msg);
        if (ggufStatus != null) ggufStatus.setText(msg);
    }

    // ================= Settings =================

    private LinearLayout buildSettings() {
        LinearLayout root = col();
        root.addView(text("Settings", 24, Color.WHITE, true));
        TextView sub = text("Control the avatar. Changes apply right away.",
                15, 0xFFB8B8CC, false);
        sub.setPadding(0, dp(6), 0, dp(6));
        root.addView(sub);

        // Brain status + restart
        root.addView(section("Termux brain"));
        brainStatus = text("Checking\u2026", 15, 0xFFCFCFE2, false);
        root.addView(brainStatus);
        root.addView(button("Restart brain", v -> {
            brainStatus.setText("Restarting brain\u2026 can take a minute");
            TermuxClient.command("restart", null, (reply, s, online) -> {
                brainStatus.setText(reply);
                refreshConnect();
            });
        }));
        root.addView(button("Check brain now", v -> refreshBrain()));

        // Sliders
        root.addView(section("Sleep timer"));
        root.addView(slider("Sleep after idle: ", 0, 30,
                Prefs.sleepMinutes(this),
                v -> v == 0 ? "never" : v + " min",
                v -> Prefs.sp(this).edit().putInt("sleep_min", v).apply()));
        root.addView(section("Ball size"));
        root.addView(slider("Size: ", 52, 112, Prefs.ballSizeDp(this),
                v -> v + " dp",
                v -> Prefs.sp(this).edit().putInt("ball_size", v).apply()));
        root.addView(section("Activity speed"));
        root.addView(slider("Speed: ", 50, 200, Prefs.speedPercent(this),
                v -> v + "%",
                v -> Prefs.sp(this).edit().putInt("speed", v).apply()));

        // Toggles
        root.addView(section("Avatar"));
        root.addView(toggle("Mood rim (purple thinking, green done)",
                Prefs.moodRim(this),
                on -> Prefs.sp(this).edit().putBoolean("mood_rim", on).apply()));
        root.addView(toggle("Notebook (pulls out when remembering)",
                Prefs.notebook(this),
                on -> Prefs.sp(this).edit().putBoolean("notebook", on).apply()));
        root.addView(toggle("Edge peek (hide half off screen)",
                Prefs.peek(this),
                on -> Prefs.sp(this).edit().putBoolean("peek", on).apply()));
        root.addView(toggle("Auto-start after reboot",
                Prefs.autoStart(this),
                on -> Prefs.sp(this).edit().putBoolean("autostart", on).apply()));

        // Chatbox theme
        root.addView(section("Chatbox theme"));
        RadioGroup themes = new RadioGroup(this);
        String[] names = {"Dark", "Purple", "Black"};
        for (int i = 0; i < 3; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(names[i]);
            rb.setTextColor(Color.WHITE);
            rb.setTextSize(16);
            rb.setId(i + 1);
            themes.addView(rb);
        }
        themes.check(Prefs.theme(this) + 1);
        themes.setOnCheckedChangeListener((g, id) -> {
            Prefs.sp(this).edit().putInt("theme", id - 1).apply();
            applySettings();
        });
        root.addView(themes);

        // Activities on/off, each of the 16
        root.addView(section("Little activities"));
        root.addView(button("All activities ON", v -> {
            for (int i = 1; i <= 16; i++) Prefs.setActivity(this, i, true);
            rebuildSettings();
        }));
        root.addView(button("All activities OFF", v -> {
            for (int i = 1; i <= 16; i++) Prefs.setActivity(this, i, false);
            rebuildSettings();
        }));
        for (int i = 1; i <= 16; i++) {
            final int act = i;
            String label = BallView.ACTIVITY_NAMES[act];
            label = label.substring(0, 1).toUpperCase() + label.substring(1);
            root.addView(toggle(label, Prefs.activityOn(this, act),
                    on -> Prefs.setActivity(this, act, on)));
        }
        return root;
    }

    private void rebuildSettings() {
        // Simplest reliable refresh of every switch: rebuild the tab content.
        LinearLayout parent = (LinearLayout) settingsTab.getParent();
        int idx = parent.indexOfChild(settingsTab);
        parent.removeView(settingsTab);
        settingsTab = buildSettings();
        parent.addView(settingsTab, idx);
        settingsTab.setVisibility(View.VISIBLE);
        applySettings();
        refreshBrain();
    }

    private interface IntFmt { String fmt(int v); }
    private interface IntSet { void set(int v); }
    private interface BoolSet { void set(boolean on); }

    private LinearLayout slider(String label, int min, int max, int value,
                                IntFmt fmt, IntSet setter) {
        LinearLayout col = col();
        final TextView tv = text(label + fmt.fmt(value), 16, Color.WHITE, false);
        col.addView(tv);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, value - min)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                int v = min + p;
                tv.setText(label + fmt.fmt(v));
                if (user) setter.set(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { applySettings(); }
        });
        col.addView(bar);
        return col;
    }

    private Switch toggle(String label, boolean on, BoolSet setter) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(16);
        sw.setChecked(on);
        sw.setPadding(0, dp(8), 0, dp(8));
        sw.setOnCheckedChangeListener((b, checked) -> {
            setter.set(checked);
            applySettings();
        });
        return sw;
    }

    private TextView section(String s) {
        TextView t = text(s, 18, 0xFF9DB4FF, true);
        t.setPadding(0, dp(20), 0, dp(6));
        return t;
    }

    private void refreshBrain() {
        if (brainStatus == null) return;
        brainStatus.setText("Checking brain\u2026");
        TermuxClient.command("model_info", null, (reply, s, online) ->
                brainStatus.setText(online ? reply
                        : "Brain offline. Open Termux, type: moon"));
    }

    /** Push Settings choices to the floating ball/panel, live. */
    private void applySettings() {
        if (ball != null) ball.reloadPrefs();
        if (OverlayService.running) {
            try {
                startService(new Intent(this, OverlayService.class)
                        .setAction(OverlayService.ACTION_APPLY));
            } catch (Exception ignored) {}
        }
    }

    // ================= shared actions =================

    @Override protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        if (status == null) return;
        boolean overlay = Settings.canDrawOverlays(this);
        status.setText("Overlay: " + (overlay ? "allowed" : "NOT allowed")
                + "   \u00B7   Ball: " + (OverlayService.running ? "running" : "stopped"));
        status.setTextColor(overlay ? 0xFF8FE8AC : 0xFFF0A0A0);
    }

    private void allowOverlay() {
        if (Settings.canDrawOverlays(this)) {
            toast("Overlay already allowed");
            refreshStatus();
            return;
        }
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception e2) {
                toast("Open Settings > Apps > Moon Ball > Display over other apps");
            }
        }
    }

    private void startBall() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow overlay first");
            allowOverlay();
            return;
        }
        Intent svc = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }
        toast("Ball started \u2014 look for Moon over your apps");
        status.postDelayed(this::refreshStatus, 600);
    }

    private void stopBall() {
        stopService(new Intent(this, OverlayService.class));
        toast("Ball stopped");
        status.postDelayed(this::refreshStatus, 600);
    }

    private void testLink() {
        diag.setText("Pinging Termux brain at 127.0.0.1:8770 \u2026");
        TermuxClient.ping((online, detail) -> diag.setText(online
                ? "Termux link: ONLINE\n" + detail
                : "Termux link: OFFLINE (" + detail + ")\n"
                        + "Open Termux and type: moon"));
    }

    private void diagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append("Moon Ball v11.0 (code 11)  \u00B7  com.moon.ball\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Overlay allowed: ").append(Settings.canDrawOverlays(this)).append("\n");
        sb.append("Ball service running: ").append(OverlayService.running).append("\n");
        sb.append("Notifications granted: ").append(
                Build.VERSION.SDK_INT < 33
                        || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                == PackageManager.PERMISSION_GRANTED).append("\n");
        sb.append("Termux installed: ").append(installed("com.termux"))
                .append("  Termux:Boot: ").append(installed("com.termux.boot"))
                .append("  Bridge: ").append(installed("com.moon.bridge")).append("\n");
        sb.append("Brain endpoint: tcp://127.0.0.1:8770 newline JSON\n");
        sb.append("Start brain: Termux > type moon (serve also works)\n");
        sb.append("Picked GGUF: ").append(Prefs.ggufName(this).isEmpty()
                ? "(Termux ~/models default)" : Prefs.ggufName(this)).append("\n");
        sb.append("Pinging brain \u2026");
        diag.setText(sb.toString());
        TermuxClient.ping((online, detail) -> diag.setText(
                sb.toString().replace("Pinging brain \u2026",
                        "Brain ping: " + (online ? "ONLINE" : "OFFLINE")
                                + " (" + detail + ")")
                + "\n\nChecks to run on the phone:\n"
                + "1. Connect tab: steps 1-3, green check when moon runs?\n"
                + "2. GGUF tab: pick GGUF/Zip, unzips inside, Use/Delete, in-use locked?\n"
                + "3. Settings: turn an activity OFF, idle ball skips it?\n"
                + "4. Settings sliders: ball size/speed/sleep change live?\n"
                + "5. Theme Dark/Purple/Black changes chatbox?\n"
                + "6. Restart brain button brings him back online?\n"
                + "7. Exit Termux = Offline; type moon = back Online?\n"
                + "8. Tap ball: chat popup, spell bar, modes still work?"));
    }

    // ---------- ui helpers ----------

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable bg(int color, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(16));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(bg(0xFF23233A, 0xFF55557A));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
