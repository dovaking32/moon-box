package com.moon.bridge;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One-time setup + diagnostics. After accessibility is on, Professor
 *  never needs to open this again - Termux Moon drives it in background. */
public class MainActivity extends Activity {
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 64, 48, 48);
        root.setBackgroundColor(Color.rgb(12, 12, 18));

        TextView title = new TextView(this);
        title.setText("Moon Bridge");
        title.setTextSize(28);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Helper for your Termux Moon AI. Turn accessibility ON once, "
            + "then just use Termux. Local only - nothing leaves the phone.");
        sub.setTextColor(Color.LTGRAY);
        sub.setPadding(0, 16, 0, 32);
        root.addView(sub);

        Button enable = new Button(this);
        enable.setText("1. OPEN ACCESSIBILITY SETTINGS");
        enable.setOnClickListener(v ->
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(enable);

        Button diag = new Button(this);
        diag.setText("2. DIAGNOSTICS");
        diag.setOnClickListener(v -> refresh());
        root.addView(diag);

        Button test = new Button(this);
        test.setText("3. TEST: READ THIS SCREEN");
        test.setOnClickListener(v -> {
            BridgeService s = BridgeService.instance;
            status.setText(s == null
                ? "Service OFF. Tap button 1, find Moon Bridge, turn it on."
                : s.screenText());
        });
        root.addView(test);

        status = new TextView(this);
        status.setTextColor(Color.rgb(140, 255, 170));
        status.setPadding(0, 32, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(status);
        root.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        if (status == null) return;
        boolean on = BridgeService.instance != null;
        status.setText("Accessibility service: " + (on ? "ON" : "OFF")
            + "\nBridge server 127.0.0.1:8765: "
            + (BridgeService.listening ? "LISTENING" : "not listening")
            + "\nLast command from Termux: " + BridgeService.lastCommand
            + "\n\nIn Termux Moon, try: screen / tap <text> / open <package>");
    }
}
