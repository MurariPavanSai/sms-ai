package com.murari.smsai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Every research in one place: what is being worked on right now, and all finished ones. A tap opens the whole work. */
public final class ResearchActivity extends Activity {
    private Prefs prefs;
    private LinearLayout page;
    private String shown = "";
    private final List<TextView> states = new ArrayList<>();
    private final Runnable tick = this::show;

    @Override protected void onCreate(Bundle b) {
        if (Build.VERSION.SDK_INT >= 29) setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(b);
        prefs = new Prefs(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(12), dp(20), dp(32));
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() { super.onResume(); show(); }
    @Override protected void onPause() { page.removeCallbacks(tick); super.onPause(); }

    private void show() {
        page.removeCallbacks(tick);
        page.postDelayed(tick, 1500);
        Reminders list = new Reminders(prefs, new AndroidPhone(this, prefs));
        List<Reminders.Item> running = new ArrayList<>();
        for (Reminders.Item i : list.all()) if (i.kind == Reminders.Kind.RESEARCH || i.kind == Reminders.Kind.STORY) running.add(i);
        List<JSONObject> done = Report.all(prefs);
        StringBuilder key = new StringBuilder();
        for (Reminders.Item i : running) key.append(i.id).append(',');
        for (JSONObject r : done) key.append(r.optString("id")).append(',');
        if (key.toString().equals(shown)) {   // only the texts change, so that no tap gets lost
            for (int n = 0; n < running.size(); n++) states.get(n).setText(state(running.get(n)));
            return;
        }
        shown = key.toString();
        states.clear();
        page.removeAllViews();
        page.addView(text("Research", 28, true));
        if (running.isEmpty() && done.isEmpty()) page.addView(text("Nothing here yet. Text for example:\n\nresearch the best phone under 200\n\ndeep research: how do I become an AI engineer", 16, false));
        if (!running.isEmpty()) page.addView(text("Working on it now", 20, true));
        for (Reminders.Item i : running) {
            boolean deep = i.kind == Reminders.Kind.STORY;
            LinearLayout card = card(i.text, deep ? () -> open(ReportActivity.TASK, String.valueOf(i.id)) : null);
            TextView state = text(state(i), 14, false);
            states.add(state);
            card.addView(state);
            LinearLayout buttons = new LinearLayout(this);
            if (deep) buttons.addView(button("See the work so far", () -> open(ReportActivity.TASK, String.valueOf(i.id))));
            buttons.addView(button("Stop", () -> new AlertDialog.Builder(this).setTitle("Stop this research?").setMessage(i.text).setNegativeButton("Keep it", null)
                    .setPositiveButton("Stop", (d, w) -> { try { if (list.remove(i.id)) prefs.log("#" + i.id + " was stopped on this screen"); } catch (Exception e) { prefs.log("Could not stop #" + i.id); } show(); }).show()));
            card.addView(buttons);
        }
        if (!done.isEmpty()) page.addView(text("Finished", 20, true));
        for (JSONObject r : done) card(r.optString("title"), () -> open(ReportActivity.REPORT, r.optString("id"))).addView(text(r.optString("when") + "\n" + r.optString("note"), 14, false));
    }

    private String state(Reminders.Item i) {
        Tasks.Run run = Tasks.RUNNING.get(i.id);
        String where = i.kind == Reminders.Kind.STORY ? Story.progress(Brain.json(prefs.recall(Tasks.STORY + i.id))) : "searching and reading";
        return where.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + where.substring(1) + "\n" + (run != null ? "Now: " + run.step : i.at > System.currentTimeMillis() ? "Goes on: " + Reminders.when(i.at) : "Starting, or waiting for internet");
    }

    private void open(String what, String id) { startActivity(new Intent(this, ReportActivity.class).putExtra(what, id)); }

    private LinearLayout card(String title, Runnable tap) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setCornerRadius(dp(14));
        back.setColor(0x22888888);
        card.setBackground(back);
        if (tap != null) {
            TypedValue touch = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, touch, true);
            card.setForeground(getDrawable(touch.resourceId));
            card.setOnClickListener(v -> tap.run());
        }
        card.addView(text(title, 17, true));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(6), 0, dp(6));
        page.addView(card, p);
        return card;
    }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, dp(4), 0, dp(4));
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    private Button button(String label, Runnable action) {
        Button x = new Button(this);
        x.setText(label);
        x.setAllCaps(false);
        x.setOnClickListener(v -> action.run());
        return x;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
