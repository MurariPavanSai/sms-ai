package com.murari.smsai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** The whole work of one research. While it is still running, new questions and facts appear by themselves. */
public final class ReportActivity extends Activity {
    static final String REPORT = "report", TASK = "task";
    private Prefs prefs;
    private AndroidPhone phone;
    private WebView web;
    private String shown = "";
    private int scroll;
    private final Runnable tick = this::live;

    @Override protected void onCreate(Bundle b) {
        if (Build.VERSION.SDK_INT >= 29) setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(b);
        prefs = new Prefs(this);
        phone = new AndroidPhone(this, prefs);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFitsSystemWindows(true);
        String id = getIntent().getStringExtra(REPORT);
        if (id != null) {
            LinearLayout buttons = new LinearLayout(this);
            buttons.setPadding(dp(12), 0, dp(12), 0);
            buttons.addView(button("Share", () -> share(id)));
            buttons.addView(button("Delete", () -> new AlertDialog.Builder(this).setTitle("Delete this research?").setMessage("It cannot be brought back.").setNegativeButton("Keep it", null)
                    .setPositiveButton("Delete", (d, w) -> { Report.remove(prefs, phone, id); finish(); }).show()));
            page.addView(buttons);
        }
        web = new WebView(this);   // shows only this text: no scripts, no internet, no files
        web.getSettings().setJavaScriptEnabled(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {   // a source opens in the browser
                if ("https".equals(r.getUrl().getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (ActivityNotFoundException e) { /* no browser */ }
                return !"about".equals(r.getUrl().getScheme());   // a number leads to its fact on the same page
            }
            @Override public void onPageFinished(WebView v, String url) { if (scroll > 0) v.postDelayed(() -> v.scrollTo(0, scroll), 60); }
        });
        page.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(page);
        if (id != null) draw(phone.readFile(id + ".html"));
    }

    @Override protected void onResume() { super.onResume(); if (getIntent().getStringExtra(TASK) != null) live(); }
    @Override protected void onPause() { web.removeCallbacks(tick); super.onPause(); }

    /** The state is saved after every step, so that is when something new can be shown. */
    private void live() {
        web.removeCallbacks(tick);
        int task = Integer.parseInt(getIntent().getStringExtra(TASK));
        Reminders.Item i = new Reminders(prefs, phone).find(task);
        if (i == null) { finish(); return; }   // finished or stopped: the list shows it now
        try {
            JSONObject s = Brain.json(prefs.recall(Tasks.STORY + task));
            draw(Report.page(i.text, "Not finished yet", i.text.equals(s.optString("q")) ? s : Story.begin(i.text)));
        } catch (Exception e) { prefs.log("Could not show #" + task + ": " + e.getClass().getSimpleName()); }
        web.postDelayed(tick, 3000);
    }

    private void draw(String html) {
        if (html.equals(shown)) return;
        shown = html;
        scroll = web.getScrollY();
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private void share(String id) {
        String title = "Research";
        for (JSONObject r : Report.all(prefs)) if (r.optString("id").equals(id)) title = r.optString("title");
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, title + "\n\n" + phone.readFile(id + ".txt")), "Share the research"));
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
