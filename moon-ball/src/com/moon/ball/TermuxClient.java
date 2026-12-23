package com.moon.ball;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Localhost client for the Termux brain server.
 * TCP 127.0.0.1:8770, one newline-terminated JSON request, one JSON line back.
 *   request:  {"text":"...","mode":"chat|search|tasks|code|apps"}  or {"cmd":"ping"}
 *   response: {"reply":"...","suggestion":"search","online":true}
 */
public final class TermuxClient {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 8770;
    public static final String OFFLINE_MSG =
            "Termux brain offline \u2014 open Termux, type: moon";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TermuxClient() {}

    public interface PingCallback { void onPing(boolean online, String detail); }
    public interface ReplyCallback {
        void onReply(String reply, String suggestion, boolean online);
    }
    /** v11: root/task approval pending in Termux script. */
    public interface ApprovalCallback { void onApproval(String id, String what); }

    public static void pollApproval(final ApprovalCallback cb) {
        new Thread(() -> {
            String id = "", what = "";
            try {
                JSONObject resp = exchange(new JSONObject().put("cmd", "pending_approval"), 1500, 3000);
                id = resp.optString("approval_id", "");
                what = resp.optString("approval_what", "");
            } catch (Exception ignored) {}
            final String i = id, w = what;
            MAIN.post(() -> cb.onApproval(i, w));
        }, "moon-approval-poll").start();
    }

    public static void approve(String id, boolean allow) {
        command("approve", id + ":" + (allow ? "1" : "0"),
                (reply, suggestion, online) -> {});
    }

    public static void ping(final PingCallback cb) {
        new Thread(() -> {
            String detail;
            boolean online = false;
            try {
                JSONObject resp = exchange(new JSONObject().put("cmd", "ping"), 1500, 3000);
                online = resp.optBoolean("online", true);
                detail = resp.optString("reply", online ? "pong" : "offline");
                if (detail.isEmpty()) detail = online ? "pong" : "offline";
            } catch (Exception e) {
                detail = String.valueOf(e.getMessage());
            }
            final boolean o = online;
            final String d = detail;
            MAIN.post(() -> cb.onPing(o, d));
        }, "moon-ping").start();
    }

    /** v9: one-off command to script: restart / set_model / model_info. */
    public static void command(final String cmd, final String arg,
                               final ReplyCallback cb) {
        new Thread(() -> {
            String reply; boolean online = false;
            try {
                JSONObject req = new JSONObject();
                req.put("cmd", cmd);
                if (arg != null) req.put("arg", arg);
                JSONObject resp = exchange(req, 2000, 240000);
                reply = resp.optString("reply", "");
                online = resp.optBoolean("online", true);
                if (reply.isEmpty()) reply = online ? "Done." : OFFLINE_MSG;
            } catch (Exception e) {
                reply = OFFLINE_MSG; online = false;
            }
            final String r = reply; final boolean o = online;
            MAIN.post(() -> cb.onReply(r, "", o));
        }, "moon-cmd").start();
    }

    public static void send(final String text, final String mode, final ReplyCallback cb) {
        new Thread(() -> {
            String reply;
            String suggestion = "";
            boolean online = false;
            try {
                JSONObject req = new JSONObject();
                req.put("text", text);
                req.put("mode", mode == null || mode.isEmpty() ? "chat" : mode);
                // Brain generation can take a while on-device; give it room.
                JSONObject resp = exchange(req, 2000, 600000);
                reply = resp.optString("reply", "");
                suggestion = resp.optString("suggestion", "");
                online = resp.optBoolean("online", true);
                if (reply.isEmpty()) reply = "(Moon sent an empty reply)";
            } catch (Exception e) {
                reply = OFFLINE_MSG;
                online = false;
            }
            final String r = reply, s = suggestion;
            final boolean o = online;
            MAIN.post(() -> cb.onReply(r, s, o));
        }, "moon-send").start();
    }

    private static JSONObject exchange(JSONObject req, int connectMs, int readMs)
            throws Exception {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(HOST, PORT), connectMs);
            socket.setSoTimeout(readMs);
            OutputStream out = socket.getOutputStream();
            out.write((req.toString() + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null || line.trim().isEmpty()) {
                throw new Exception("empty response from Termux brain");
            }
            return new JSONObject(line.trim());
        } finally {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }
}
