package com.moon.bridge;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Moon Bridge: accessibility service + localhost-only command server.
 *  Termux Moon connects to 127.0.0.1:8765, sends one JSON line, gets one back.
 *  Commands: ping, screen, tap_text, tap_xy, type, open, back, home, recents, scroll
 *  Clean-room own code. No data leaves the phone (loopback bind only). */
public class BridgeService extends AccessibilityService {
    public static volatile BridgeService instance;
    public static volatile String lastCommand = "(none yet)";
    public static volatile boolean listening = false;
    private ServerSocket server;
    private Thread thread;

    @Override public void onServiceConnected() {
        instance = this;
        startServer();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(Intent intent) {
        instance = null;
        listening = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        return super.onUnbind(intent);
    }

    private void startServer() {
        if (thread != null && thread.isAlive()) return;
        thread = new Thread(() -> {
            try {
                server = new ServerSocket(8765, 4, InetAddress.getByName("127.0.0.1"));
                listening = true;
                while (!server.isClosed()) {
                    try (Socket s = server.accept()) {
                        handle(s);
                    } catch (Exception ignored) { }
                }
            } catch (Exception e) {
                listening = false;
                lastCommand = "server failed: " + e.getMessage();
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private void handle(Socket s) throws Exception {
        BufferedReader in = new BufferedReader(
            new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String line = in.readLine();
        JSONObject out = new JSONObject();
        try {
            JSONObject req = new JSONObject(line == null ? "{}" : line);
            String cmd = req.optString("cmd", "ping");
            lastCommand = cmd;
            switch (cmd) {
                case "ping":
                    out.put("ok", true).put("text", "Moon Bridge alive");
                    break;
                case "screen":
                    out.put("ok", true).put("text", screenText());
                    break;
                case "tap_text":
                    out = tapText(req.optString("text", ""));
                    break;
                case "tap_xy":
                    out.put("ok", tapXy(req.optInt("x"), req.optInt("y")));
                    break;
                case "type":
                    out = typeText(req.optString("text", ""));
                    break;
                case "open":
                    out = openApp(req.optString("package", ""));
                    break;
                case "back":
                    out.put("ok", performGlobalAction(GLOBAL_ACTION_BACK));
                    break;
                case "home":
                    out.put("ok", performGlobalAction(GLOBAL_ACTION_HOME));
                    break;
                case "recents":
                    out.put("ok", performGlobalAction(GLOBAL_ACTION_RECENTS));
                    break;
                case "scroll":
                    out.put("ok", scroll(req.optBoolean("down", true)));
                    break;
                default:
                    out.put("ok", false).put("error", "unknown cmd " + cmd);
            }
        } catch (Exception e) {
            out.put("ok", false).put("error", String.valueOf(e.getMessage()));
        }
        OutputStream os = s.getOutputStream();
        os.write((out.toString() + "\n").getBytes(StandardCharsets.UTF_8));
        os.flush();
    }

    private void collect(AccessibilityNodeInfo n, List<String> lines, int depth) {
        if (n == null || depth > 40 || lines.size() > 300) return;
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        String label = t != null && t.length() > 0 ? t.toString()
                : (d != null ? d.toString() : "");
        if (!label.isEmpty()) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            lines.add(label + (n.isClickable() ? " [tap]" : "")
                    + " @ " + b.centerX() + "," + b.centerY());
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            collect(c, lines, depth + 1);
            if (c != null) c.recycle();
        }
    }

    public String screenText() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "(no active window)";
        List<String> lines = new ArrayList<>();
        lines.add("app: " + root.getPackageName());
        collect(root, lines, 0);
        root.recycle();
        return lines.size() > 1 ? String.join("\n", lines) : "(no text on screen)";
    }

    private AccessibilityNodeInfo findByText(AccessibilityNodeInfo n, String want) {
        if (n == null) return null;
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        String label = (t != null ? t.toString() : "") + " " + (d != null ? d.toString() : "");
        if (label.toLowerCase().contains(want.toLowerCase())) {
            AccessibilityNodeInfo cur = n;
            while (cur != null && !cur.isClickable()) cur = cur.getParent();
            return cur != null ? cur : n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo hit = findByText(n.getChild(i), want);
            if (hit != null) return hit;
        }
        return null;
    }

    private JSONObject tapText(String text) throws Exception {
        JSONObject out = new JSONObject();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return out.put("ok", false).put("error", "no active window");
        AccessibilityNodeInfo hit = findByText(root, text);
        if (hit == null) return out.put("ok", false).put("error", "text not on screen: " + text);
        Rect b = new Rect();
        hit.getBoundsInScreen(b);
        boolean ok = hit.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                || tapXy(b.centerX(), b.centerY());
        return out.put("ok", ok).put("text", "tapped " + text);
    }

    private boolean tapXy(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, 80)).build();
        return dispatchGesture(g, null, null);
    }

    private boolean scroll(boolean down) {
        Path p = new Path();
        p.moveTo(540, down ? 1600 : 700);
        p.lineTo(540, down ? 700 : 1600);
        GestureDescription g = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, 300)).build();
        return dispatchGesture(g, null, null);
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isEditable() && n.isFocused()) return n;
        AccessibilityNodeInfo fallback = n.isEditable() ? n : null;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo hit = findEditable(n.getChild(i));
            if (hit != null && hit.isFocused()) return hit;
            if (hit != null && fallback == null) fallback = hit;
        }
        return fallback;
    }

    private JSONObject typeText(String text) throws Exception {
        JSONObject out = new JSONObject();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return out.put("ok", false).put("error", "no active window");
        AccessibilityNodeInfo field = findEditable(root);
        if (field == null) return out.put("ok", false).put("error", "no text field - tap one first");
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle args = new Bundle();
        CharSequence cur = field.getText();
        String existing = cur != null && !cur.toString().contains("…") ? cur.toString() : "";
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                existing + text);
        boolean ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        return out.put("ok", ok);
    }

    private JSONObject openApp(String pkg) throws Exception {
        JSONObject out = new JSONObject();
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return out.put("ok", false).put("error", "no launcher for " + pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        return out.put("ok", true).put("text", "opened " + pkg);
    }
}
