package com.moon.ball;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Floating dark chatbox popup: header + status dot, bubbles, spell bar,
 * Ask Moon input + send, Search/Tasks/Code/Apps mode buttons.
 * Talks to the Termux brain through TermuxClient; never opens Termux.
 */
public class ChatPanel extends LinearLayout {
    public interface Listener { void onClose(); }
    /** v7: chat-state -> ball expression. */
    public interface MoodListener { void onMood(int mood, long durationMs); }

    private final Context ctx;
    private final Listener listener;
    private final MoodListener moodListener;
    private final LinearLayout messages;
    private final ScrollView scroll;
    private final EditText input;
    private final LinearLayout spellBar;
    private final TextView spellWord;
    private final View statusDot;
    private final TextView statusText;
    private final Button[] modeButtons = new Button[4];
    private final String[] modes = {"search", "tasks", "code", "apps"};
    private String mode = "chat";
    private Spell.Hit currentHit = null;
    private boolean greeted = false;
    private BallView headerBall;
    // v11 root/task approval popup inside chatbox
    private LinearLayout approvalBar;
    private TextView approvalWhat;
    private String approvalId = "";
    private boolean awaitingReply = false;
    private final Handler approvalHandler = new Handler(Looper.getMainLooper());
    private final Runnable approvalPoll = new Runnable() {
        @Override public void run() {
            if (!awaitingReply) return;
            TermuxClient.pollApproval((id, what) -> {
                if (id != null && !id.isEmpty()) showApproval(id, what);
                else if (approvalBar != null && approvalBar.getVisibility() == VISIBLE
                        && approvalId.isEmpty()) hideApproval();
            });
            approvalHandler.postDelayed(this, 700);
        }
    };
    // v9 chatbox theme colors
    private int themePanel = 0xF212121C, themeInput = 0xFF1C1C28;
    private int themeUser = 0xFF5B5BD6, themeMoon = 0xFF23232F;
    private int themeStroke = 0xFF3A3A58;

    public ChatPanel(Context context, Listener listener) {
        this(context, listener, null);
    }

    public ChatPanel(Context context, Listener listener, MoodListener moodListener) {
        super(context);
        this.ctx = context;
        this.listener = listener;
        this.moodListener = moodListener;
        setOrientation(VERTICAL);
        int pad = dp(14);
        setPadding(pad, pad, pad, pad);
        applyTheme();
        setElevation(dp(12));

        // ---- Header ----
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        headerBall = new BallView(ctx);
        headerBall.setMini(true);
        header.addView(headerBall, new LayoutParams(dp(40), dp(40)));

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(VERTICAL);
        titleCol.setPadding(dp(8), 0, 0, 0);
        TextView title = new TextView(ctx);
        title.setText("Moon \u2014 Termux Brain");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(ctx);
        statusDot.setBackground(rounded(0xFF8A8A9A, 10, 0, 0));
        statusRow.addView(statusDot, new LayoutParams(dp(9), dp(9)));
        statusText = new TextView(ctx);
        statusText.setText("  Checking\u2026");
        statusText.setTextColor(0xFFB8B8CC);
        statusText.setTextSize(13);
        statusRow.addView(statusText);
        titleCol.addView(statusRow);
        header.addView(titleCol, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(ctx);
        close.setText("\u2715");
        close.setTextColor(0xFFD8D8EA);
        close.setTextSize(16);
        close.setGravity(Gravity.CENTER);
        close.setBackground(rounded(0xFF23232F, 20, 0xFF3A3A58, 1));
        close.setContentDescription("Close chat");
        close.setOnClickListener(v -> listener.onClose());
        header.addView(close, new LayoutParams(dp(36), dp(36)));
        addView(header);

        // ---- Messages ----
        scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        messages = new LinearLayout(ctx);
        messages.setOrientation(VERTICAL);
        messages.setPadding(0, dp(10), 0, dp(6));
        scroll.addView(messages);
        LayoutParams scrollLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        addView(scroll, scrollLp);

        // ---- v11 Root/task approval popup (inside chatbox) ----
        approvalBar = new LinearLayout(ctx);
        approvalBar.setOrientation(VERTICAL);
        approvalBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        approvalBar.setBackground(rounded(0xFF2A1D47, 14, 0xFF8B8BFF, 1));
        TextView approvalTitle = new TextView(ctx);
        approvalTitle.setText("\u26A0 Root / task permission");
        approvalTitle.setTextColor(Color.WHITE);
        approvalTitle.setTextSize(15);
        approvalTitle.setTypeface(Typeface.DEFAULT_BOLD);
        approvalBar.addView(approvalTitle);
        approvalWhat = new TextView(ctx);
        approvalWhat.setTextColor(0xFFE6E6F5);
        approvalWhat.setTextSize(14);
        approvalWhat.setPadding(0, dp(6), 0, dp(8));
        approvalWhat.setTextIsSelectable(true); // hold to select/copy
        approvalBar.addView(approvalWhat);
        LinearLayout approvalBtns = new LinearLayout(ctx);
        approvalBtns.setOrientation(HORIZONTAL);
        Button denyBtn = new Button(ctx);
        denyBtn.setText("Deny");
        denyBtn.setAllCaps(false);
        denyBtn.setTextColor(Color.WHITE);
        denyBtn.setBackground(rounded(0xFF4A2A35, 12, 0xFF8A4A5A, 1));
        denyBtn.setOnClickListener(v -> answerApproval(false));
        approvalBtns.addView(denyBtn, new LayoutParams(0, dp(44), 1f));
        Button allowBtn = new Button(ctx);
        allowBtn.setText("Allow");
        allowBtn.setAllCaps(false);
        allowBtn.setTextColor(Color.WHITE);
        allowBtn.setTypeface(Typeface.DEFAULT_BOLD);
        allowBtn.setBackground(rounded(0xFF2E7D46, 12, 0xFF3DDC68, 1));
        allowBtn.setOnClickListener(v -> answerApproval(true));
        LayoutParams allowLp = new LayoutParams(0, dp(44), 1f);
        allowLp.leftMargin = dp(8);
        approvalBtns.addView(allowBtn, allowLp);
        approvalBar.addView(approvalBtns);
        approvalBar.setVisibility(GONE);
        LayoutParams approvalLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        approvalLp.topMargin = dp(6);
        addView(approvalBar, approvalLp);

        // ---- Spell bar ----
        spellBar = new LinearLayout(ctx);
        spellBar.setOrientation(HORIZONTAL);
        spellBar.setGravity(Gravity.CENTER_VERTICAL);
        spellBar.setPadding(dp(12), dp(7), dp(8), dp(7));
        GradientDrawable spellBg = rounded(0xFF1A1A28, 12, 0xFF55557A, 1);
        spellBg.setStroke(dp(1), 0xFF55557A, dp(5), dp(4));
        spellBar.setBackground(spellBg);
        TextView spellLabel = new TextView(ctx);
        spellLabel.setText("\u2726 Did you mean: ");
        spellLabel.setTextColor(0xFFCFCFE2);
        spellLabel.setTextSize(14);
        spellBar.addView(spellLabel);
        spellWord = new TextView(ctx);
        spellWord.setTextColor(0xFF9DB4FF);
        spellWord.setTextSize(14);
        spellWord.setTypeface(Typeface.DEFAULT_BOLD);
        spellWord.setPaintFlags(spellWord.getPaintFlags()
                | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        spellWord.setOnClickListener(v -> applySpell());
        spellBar.addView(spellWord, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView spellX = new TextView(ctx);
        spellX.setText("\u2715");
        spellX.setTextColor(0xFF9A9AB2);
        spellX.setTextSize(14);
        spellX.setPadding(dp(8), 0, dp(4), 0);
        spellX.setContentDescription("Dismiss spelling suggestion");
        spellX.setOnClickListener(v -> hideSpell());
        spellBar.addView(spellX);
        spellBar.setVisibility(GONE);
        LayoutParams spellLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        spellLp.topMargin = dp(6);
        addView(spellBar, spellLp);

        // ---- Input row ----
        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(ctx);
        input.setHint("Ask Moon...");
        input.setHintTextColor(0xFF7A7A92);
        input.setTextColor(Color.WHITE);
        input.setTextSize(15);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setPadding(dp(16), dp(10), dp(10), dp(10));
        input.setBackground(rounded(themeInput, 26, themeStroke, 1));
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                send();
                return true;
            }
            return false;
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { checkSpell(s.toString()); }
        });
        inputRow.addView(input, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView sendBtn = new TextView(ctx);
        sendBtn.setText("\u27A4");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(17);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setBackground(rounded(0xFF5B5BD6, 24, 0, 0));
        sendBtn.setContentDescription("Send");
        sendBtn.setOnClickListener(v -> send());
        LayoutParams sendLp = new LayoutParams(dp(46), dp(46));
        sendLp.leftMargin = dp(8);
        inputRow.addView(sendBtn, sendLp);
        LayoutParams inputLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = dp(8);
        addView(inputRow, inputLp);

        // ---- Mode buttons ----
        LinearLayout modeRow = new LinearLayout(ctx);
        modeRow.setOrientation(HORIZONTAL);
        String[] labels = {"\u2315 Search", "\u2713 Tasks", "</> Code", "\u25A6 Apps"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = new Button(ctx);
            b.setText(labels[i]);
            b.setTextSize(13);
            b.setAllCaps(false);
            b.setOnClickListener(v -> setMode(
                    mode.equals(modes[idx]) ? "chat" : modes[idx]));
            modeButtons[i] = b;
            LayoutParams blp = new LayoutParams(0, dp(42), 1f);
            if (i > 0) blp.leftMargin = dp(7);
            modeRow.addView(b, blp);
        }
        LayoutParams modeLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        modeLp.topMargin = dp(9);
        addView(modeRow, modeLp);
        refreshModeButtons();
    }

    // ---------- public API used by OverlayService ----------

    private void mood(int m, long durationMs) {
        if (headerBall != null) headerBall.setMood(m, durationMs);
        if (moodListener != null) moodListener.onMood(m, durationMs);
    }

    private static boolean isNoteText(String text) {
        String t = text.toLowerCase(java.util.Locale.US);
        return t.startsWith("remember") || t.startsWith("note")
                || t.contains("remember ") || t.contains("bookmark")
                || t.contains("save this") || t.contains("take a note")
                || t.contains("notes");
    }

    /** v9: Dark / Purple / Black chatbox theme from Settings. */
    public void applyTheme() {
        switch (Prefs.theme(ctx)) {
            case Prefs.THEME_PURPLE:
                themePanel = 0xF21E1433; themeInput = 0xFF2A1D47;
                themeUser = 0xFF7B4DFF; themeMoon = 0xFF2E2148; themeStroke = 0xFF6A4DB8;
                break;
            case Prefs.THEME_BLACK:
                themePanel = 0xF8000000; themeInput = 0xFF0A0A0A;
                themeUser = 0xFF333340; themeMoon = 0xFF111116; themeStroke = 0xFF444452;
                break;
            default: // dark
                themePanel = 0xF212121C; themeInput = 0xFF1C1C28;
                themeUser = 0xFF5B5BD6; themeMoon = 0xFF23232F; themeStroke = 0xFF3A3A58;
        }
        setBackground(rounded(themePanel, 22, themeStroke, 1));
        if (input != null) input.setBackground(rounded(themeInput, 26, themeStroke, 1));
        if (modeButtons[0] != null) refreshModeButtons();
        if (messages != null) { // recolor bubbles already on screen
            for (int i = 0; i < messages.getChildCount(); i++) {
                android.view.View row = messages.getChildAt(i);
                if (row instanceof LinearLayout) {
                    LinearLayout r = (LinearLayout) row;
                    for (int j = 0; j < r.getChildCount(); j++) {
                        android.view.View v = r.getChildAt(j);
                        if (v instanceof TextView && v.getTag() instanceof Boolean) {
                            boolean user = (Boolean) v.getTag();
                            v.setBackground(user ? rounded(themeUser, 18, 0, 0)
                                    : rounded(themeMoon, 18, themeStroke, 1));
                        }
                    }
                }
            }
        }
        if (headerBall != null) headerBall.reloadPrefs();
        invalidate();
    }

    public void onOpened() {
        applyTheme();
        mood(BallView.MOOD_HAPPY, 1800);
        if (!greeted) {
            greeted = true;
            addBubble("Hey Professor. Ask me anything \u2014 I run through "
                    + "your Termux brain.", false);
        }
        setStatusChecking();
        TermuxClient.ping((online, detail) -> setOnline(online));
        input.requestFocus();
    }

    public void setOnline(boolean online) {
        statusDot.setBackground(rounded(online ? 0xFF3DDC68 : 0xFFE05252, 10, 0, 0));
        statusText.setText(online ? "  Online" : "  Offline");
        statusText.setTextColor(online ? 0xFF8FE8AC : 0xFFF0A0A0);
    }

    public void setStatusChecking() {
        statusDot.setBackground(rounded(0xFF8A8A9A, 10, 0, 0));
        statusText.setText("  Checking\u2026");
        statusText.setTextColor(0xFFB8B8CC);
    }

    public EditText input() { return input; }

    // ---------- internals ----------

    private void setMode(String newMode) {
        mode = newMode;
        refreshModeButtons();
    }

    private void refreshModeButtons() {
        for (int i = 0; i < 4; i++) {
            boolean selected = mode.equals(modes[i]);
            modeButtons[i].setTextColor(selected ? Color.WHITE : 0xFFCFCFE2);
            modeButtons[i].setBackground(selected
                    ? rounded(themeUser, 14, 0xFF8B8BFF, 2)
                    : rounded(themeInput, 14, themeStroke, 1));
        }
    }

    private void checkSpell(String text) {
        Spell.Hit hit = Spell.find(text);
        if (hit == null) {
            hideSpell();
        } else {
            currentHit = hit;
            spellWord.setText(hit.correction + "?");
            spellBar.setVisibility(VISIBLE);
        }
    }

    private void hideSpell() {
        currentHit = null;
        spellBar.setVisibility(GONE);
    }

    private void applySpell() {
        if (currentHit == null) return;
        String current = input.getText().toString();
        // Server suggestion after send: input is empty, so drop the
        // corrected text straight in. Client typo: fix it in place.
        String fixed = current.trim().isEmpty()
                ? currentHit.correction
                : Spell.apply(current, currentHit);
        if (fixed.equals(current)) fixed = currentHit.correction;
        hideSpell();
        mood(BallView.MOOD_WINK, 1600);
        input.setText(fixed);
        input.setSelection(fixed.length());
        input.requestFocus();
        showKeyboard();
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        addBubble(text, true);
        input.setText("");
        hideSpell();
        final TextView placeholder = addBubble("\u2026", false);
        final String sentText = text;
        final boolean noteText = isNoteText(text);
        mood(noteText ? BallView.MOOD_NOTEBOOK : BallView.MOOD_THINKING, 0);
        awaitingReply = true;
        approvalHandler.removeCallbacks(approvalPoll);
        approvalHandler.postDelayed(approvalPoll, 500);
        TermuxClient.send(text, mode, (reply, suggestion, online) -> {
            awaitingReply = false;
            approvalHandler.removeCallbacks(approvalPoll);
            hideApproval();
            placeholder.setText(reply);
            setOnline(online);
            if (!online) {
                mood(BallView.MOOD_SURPRISED, 2200);
            } else if (noteText || isNoteText(reply)) {
                mood(BallView.MOOD_NOTEBOOK, 3600);
            } else {
                mood(BallView.MOOD_DONE, 2400);
            }
            scrollToBottom();
            if (suggestion != null && !suggestion.trim().isEmpty()
                    && !suggestion.trim().equalsIgnoreCase(sentText)) {
                // Server-side suggestion: offer it in the spell bar; tapping
                // puts the corrected text back in the input to resend/edit.
                currentHit = new Spell.Hit(sentText, suggestion.trim());
                spellWord.setText(suggestion.trim() + "?");
                spellBar.setVisibility(VISIBLE);
            }
        });
        scrollToBottom();
    }

    private void showApproval(String id, String what) {
        if (id.equals(approvalId) && approvalBar.getVisibility() == VISIBLE) return;
        approvalId = id;
        approvalWhat.setText(what == null || what.isEmpty() ? "Allow this task?" : what);
        approvalBar.setVisibility(VISIBLE);
        mood(BallView.MOOD_SURPRISED, 0);
        scrollToBottom();
    }

    private void hideApproval() {
        approvalId = "";
        if (approvalBar != null) approvalBar.setVisibility(GONE);
    }

    private void answerApproval(boolean allow) {
        String id = approvalId;
        hideApproval();
        if (!id.isEmpty()) TermuxClient.approve(id, allow);
        mood(allow ? BallView.MOOD_THINKING : BallView.MOOD_DONE, allow ? 0 : 1600);
    }

    private TextView addBubble(String text, boolean user) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(user ? Gravity.END : Gravity.START);
        if (!user) {
            BallView mini = new BallView(ctx);
            mini.setMini(true);
            LayoutParams mlp = new LayoutParams(dp(30), dp(30));
            mlp.rightMargin = dp(6);
            mlp.topMargin = dp(2);
            row.addView(mini, mlp);
        }
        TextView bubble = new TextView(ctx);
        bubble.setText(text);
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(15);
        bubble.setPadding(dp(14), dp(9), dp(14), dp(9));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.72f));
        bubble.setTag(user);
        // v11: hold down word/sentence/paragraph -> selection handles + Copy
        bubble.setTextIsSelectable(true);
        bubble.setFocusable(true);
        bubble.setLongClickable(true);
        bubble.setBackground(user
                ? rounded(themeUser, 18, 0, 0)
                : rounded(themeMoon, 18, themeStroke, 1));
        row.addView(bubble);
        LayoutParams rlp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(7);
        messages.addView(row, rlp);
        scrollToBottom();
        return bubble;
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager)
                ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
