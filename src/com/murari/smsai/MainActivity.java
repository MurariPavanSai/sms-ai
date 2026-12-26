package com.murari.smsai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The only screen: number, keys, on/off switch, a test box and a log. */
public final class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int PART = 100;   // permission requests for phone tools start here
    private Prefs prefs;
    private SharedPreferences raw;
    private LinearLayout page, tasks;
    private String shown = "";   // what the list of tasks shows now, so it is only drawn again when something changed
    private final Runnable tick = this::showTasks;
    private final List<TextView> taskLines = new ArrayList<>();
    private TextView status, voiceStatus, testResult, log;
    private Switch power, voice;
    private Button allowSms, allowBattery, tryButton, testKey, pickApps, research;
    private Phone.Part wanted;   // waiting for the owner to come back from Android's notification page
    private EditText phone, gemini, tavily, claude, city, question;
    private final Map<Phone.Part, Switch> tools = new EnumMap<>(Phone.Part.class);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override protected void onCreate(Bundle b) {
        if (Build.VERSION.SDK_INT >= 29) setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(b);
        prefs = new Prefs(this);
        raw = getSharedPreferences("smsai", MODE_PRIVATE);

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(12), dp(20), dp(32));

        status = text("", 16);
        power = new Switch(this);
        power.setText("Answer SMS from my keypad phone");
        power.setTextSize(17);
        power.setMinHeight(dp(56));
        page.addView(power);
        allowSms = button("Allow SMS permission", v -> requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS}, 1));
        allowBattery = button("Allow running in the background", v -> askBattery());

        phone = field("Keypad phone number, with country code", InputType.TYPE_CLASS_PHONE, Prefs.PHONE, "For example +44 7700 900123");
        gemini = field("Gemini key (free, required)", secret(), Prefs.GEMINI, "Paste key");
        button("Get a Gemini key", v -> open("https://aistudio.google.com/apikey"));
        tavily = field("Tavily key (free, for live web search)", secret(), Prefs.TAVILY, "Paste key");
        button("Get a Tavily key", v -> open("https://app.tavily.com"));
        claude = field("Claude key (optional, paid)", secret(), Prefs.CLAUDE, "Leave empty to use Gemini only");
        city = field("Your city and country (for weather and places)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, Prefs.CITY, "For example Paris, France");
        button("Save", v -> { if (save()) toast("Saved"); });

        heading("Tasks and reminders");
        tasks = new LinearLayout(this);
        tasks.setOrientation(LinearLayout.VERTICAL);
        page.addView(tasks, wide());
        research = button("Research", v -> startActivity(new Intent(this, ResearchActivity.class)));

        heading("Phone tools");
        text("Each one works only while its switch is on. What it finds is sent to Gemini to write the answer. On the free plan, Google may use that to improve its products.", 14);
        for (Phone.Part part : Phone.Part.values()) {
            Switch s = new Switch(this);
            s.setText(part.label);
            s.setTextSize(17);
            s.setMinHeight(dp(48));
            s.setOnClickListener(v -> toggle(part, s.isChecked()));
            page.addView(s, wide());
            text(part.help, 13).setPadding(0, 0, dp(64), dp(8));
            tools.put(part, s);
            if (part == Phone.Part.NOTIFICATIONS) pickApps = button("Choose the apps", v -> chooseApps());
        }

        heading("Voice calls");
        text("Call this phone from your keypad phone and talk to Gemini. Only your saved number is answered, after about 3 seconds. Pick up sooner to take the call yourself.\n\n"
                + "On a call it can search the web and look up weather and places. With Tasks switched on above, you can also ask it to research something, remind you or text someone: the result, or the code to confirm, comes by SMS. Nothing private is said on a call, because a caller's number can be faked. On the free plan, Google may use what is said to improve its products.", 14);
        voice = new Switch(this);
        voice.setText("Answer calls from my keypad phone");
        voice.setTextSize(17);
        voice.setMinHeight(dp(56));
        voice.setOnClickListener(v -> { boolean on = voice.isChecked() && ready(); prefs.setVoice(on); refresh(); });
        page.addView(voice, wide());
        voiceStatus = text("", 14);

        heading("Test");
        question = new EditText(this);
        question.setHint("Weather tomorrow?");
        question.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        page.addView(question, wide());
        tryButton = button("Ask here (sends no SMS)", v -> tryHere());
        testResult = text("", 16);
        testResult.setTextIsSelectable(true);
        testKey = button("Test my Gemini key (models, Google Search and Maps)", v -> testKey());
        button("Send a test SMS to the keypad phone", v -> testSms());

        heading("Log");
        button("Share log", v -> shareLog());
        button("Clear log", v -> prefs.clearLog());
        log = text("", 13);
        log.setTextIsSelectable(true);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);

        power.setOnClickListener(v -> {
            boolean on = power.isChecked();
            if (on && !ready()) { power.setChecked(false); on = false; }
            prefs.setEnabled(on);
            ReminderAlarm.check(this);
            refresh();
        });
    }

    /** Android's permission is only asked for at the moment the owner turns a tool on. */
    private void toggle(Phone.Part part, boolean on) {
        if (on && !AndroidPhone.allowed(this, part)) {
            tools.get(part).setChecked(false);
            if (part.notifications) askNotifications(part); else requestPermissions(part.permissions, PART + part.ordinal());
            return;
        }
        prefs.setOn(part, on);
        if (on && part.notifications && prefs.noticeApps().isEmpty()) chooseApps();
        if (part == Phone.Part.REMINDERS || part == Phone.Part.TASKS) ReminderAlarm.check(this);
        refresh();
    }

    private void askNotifications(Phone.Part part) {
        wanted = part;
        new AlertDialog.Builder(this).setTitle(part.label + " needs Android's notification access")
                .setMessage("Android has its own page for this. Turn on Dotline there and come back.\n\nIf Android says 'Restricted setting': open the app's settings, tap the three dots at the top right, tap 'Allow restricted settings', and try again.\n\nDotline only looks at the apps you choose, only when you ask, and keeps nothing.")
                .setPositiveButton("Open the page", (d, w) -> {
                    Intent page = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                    if (Build.VERSION.SDK_INT >= 30) page = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, new ComponentName(this, NoticeListener.class).flattenToString());
                    startActivity(page);
                })
                .setNeutralButton("App settings", (d, w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Not now", (d, w) -> wanted = null).show();
    }

    /** All apps with an icon, except those that are never read. */
    private void chooseApps() {
        Set<String> chosen = prefs.noticeApps();
        worker.execute(() -> {
            List<String> usual = Arrays.asList("com.whatsapp", "com.whatsapp.w4b", "com.google.android.gm", "org.telegram.messenger", "com.instagram.android");
            Map<String, String> apps = new HashMap<>();
            for (ResolveInfo r : getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String name = r.activityInfo.packageName, label = r.activityInfo.applicationInfo.loadLabel(getPackageManager()).toString();
                if (!AndroidPhone.blocked(this, name, label)) apps.put(name, label);
            }
            List<String> order = new ArrayList<>(apps.keySet());
            Collections.sort(order, (a, b) -> {
                int x = chosen.contains(a) ? 0 : usual.contains(a) ? 1 : 2, y = chosen.contains(b) ? 0 : usual.contains(b) ? 1 : 2;
                return x != y ? x - y : apps.get(a).compareToIgnoreCase(apps.get(b));
            });
            String[] labels = new String[order.size()];
            boolean[] on = new boolean[order.size()];
            for (int i = 0; i < labels.length; i++) { labels[i] = apps.get(order.get(i)); on[i] = chosen.contains(order.get(i)); }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(this).setTitle("Read notifications from")
                        .setMultiChoiceItems(labels, on, (d, i, checked) -> on[i] = checked)
                        .setPositiveButton("Save", (d, w) -> {
                            Set<String> now = new HashSet<>();
                            for (int i = 0; i < on.length; i++) if (on[i]) now.add(order.get(i));
                            prefs.setNoticeApps(now);
                            refresh();
                        }).setNegativeButton("Cancel", null).show();
            });
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (wanted != null && AndroidPhone.allowed(this, wanted)) {
            Phone.Part part = wanted;
            wanted = null;
            toggle(part, true);
        }
        raw.registerOnSharedPreferenceChangeListener(this);
        ReminderAlarm.check(this);
        refresh();
    }
    @Override protected void onPause() { raw.unregisterOnSharedPreferenceChangeListener(this); tasks.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { worker.shutdown(); super.onDestroy(); }
    @Override public void onSharedPreferenceChanged(SharedPreferences s, String key) { runOnUiThread(this::refresh); }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r >= PART) {
            Phone.Part part = Phone.Part.values()[r - PART];
            if (AndroidPhone.allowed(this, part)) prefs.setOn(part, true);
            else permissionHelp(part.label + " needs a permission", "Open the app's settings, then Permissions, and allow it for " + part.label + ".");
        } else if (!hasSms()) {
            permissionHelp("SMS permission is off", "Open the app's settings, then Permissions > SMS > Allow.\n\nIf Android does not let you: tap the three dots at the top right of that page, tap 'Allow restricted settings', and try again. Android asks for this when an app was not installed from a store.");
        }
        refresh();
    }

    private void permissionHelp(String title, String message) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Not now", null).show();
    }

    private void refresh() {
        boolean sms = hasSms(), battery = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        allowSms.setVisibility(sms ? View.GONE : View.VISIBLE);
        allowBattery.setVisibility(battery ? View.GONE : View.VISIBLE);
        power.setChecked(prefs.enabled());
        for (Map.Entry<Phone.Part, Switch> t : tools.entrySet()) t.getValue().setChecked(prefs.isOn(t.getKey()) && AndroidPhone.allowed(this, t.getKey()));
        int apps = prefs.noticeApps().size();
        pickApps.setText(apps == 0 ? "Choose the apps (none yet)" : "Choose the apps (" + apps + " chosen)");
        status.setText(!prefs.enabled() ? "Off. To start: allow SMS, fill in the number of your keypad phone and a Gemini key, tap Save, then switch it on."
                : !sms ? "On, but it cannot read SMS until you allow the permission."
                : "On. Waiting for SMS from " + prefs.get(Prefs.PHONE) + ".");
        voice.setChecked(prefs.voice());
        voiceStatus.setText(!prefs.voice() ? "Off. Calls ring as usual."
                : prefs.helperRunning(this) ? "On. Waiting for a call from " + prefs.get(Prefs.PHONE) + ". Used today: " + (prefs.voiceSecondsToday() + 59) / 60 + " of " + Live.DAILY_SECONDS / 60 + " minutes."
                : "On, but the helper is not running, so calls ring as usual. It has to be started after each restart: connect this phone to a computer with this project and run ./build.sh voice, as the README explains");
        showTasks();
        String l = prefs.logText();
        log.setText(l.isEmpty() ? "Nothing yet." : l);
    }

    /** Everything that runs, waits or has just ended. While something runs, its text changes every second. The buttons stay, so that no tap on Stop gets lost. */
    private void showTasks() {
        tasks.removeCallbacks(tick);
        int finished = Report.all(prefs).size();
        research.setText(finished == 0 ? "Research" : "Research (" + finished + " finished)");
        Reminders list = new Reminders(prefs, new AndroidPhone(this, prefs));
        List<Reminders.Item> all = list.all();
        List<String[]> ended = list.ended();
        List<String> lines = new ArrayList<>();
        boolean running = false;
        for (Reminders.Item i : all) {
            Tasks.Run run = Tasks.RUNNING.get(i.id);
            running |= run != null;
            lines.add(describe(i, run));
        }
        List<String> stopping = new ArrayList<>();
        for (Integer id : Tasks.RUNNING.keySet()) if (list.find(id) == null) stopping.add("#" + id + " is stopping. Nothing will be sent.");
        running |= !stopping.isEmpty();
        StringBuilder rows = new StringBuilder(stopping.toString());
        for (Reminders.Item i : all) rows.append(i.id).append(' ').append(i.text).append('\n');
        for (String[] e : ended) rows.append(e[0]).append(e[1]).append('\n');
        String now = rows.toString();
        if (running) tasks.postDelayed(tick, 1000);
        if (now.equals(shown)) {
            for (int n = 0; n < all.size(); n++) if (!lines.get(n).contentEquals(taskLines.get(n).getText())) taskLines.get(n).setText(lines.get(n));
            return;
        }
        shown = now;
        tasks.removeAllViews();
        taskLines.clear();
        for (String s : stopping) tasks.addView(line(s), wide());
        if (all.isEmpty() && stopping.isEmpty()) tasks.addView(line("Nothing is planned or running. Text for example: research the best phone under 200, or: every day 7am weather."), wide());
        for (int n = 0; n < all.size(); n++) {
            Reminders.Item i = all.get(n);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            taskLines.add(line(lines.get(n)));
            row.addView(taskLines.get(n), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button stop = new Button(this);
            stop.setText("Stop");
            stop.setAllCaps(false);
            stop.setContentDescription("Stop number " + i.id);
            stop.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Stop this?").setMessage(i.line()).setNegativeButton("Keep it", null)
                    .setPositiveButton("Stop", (d, w) -> {
                        try { if (list.remove(i.id)) prefs.log("#" + i.id + " was stopped on this screen"); } catch (Exception e) { toast("Could not stop it"); }
                        refresh();
                    }).show());
            row.addView(stop);
            tasks.addView(row, wide());
        }
        for (int n = 0; n < ended.size(); n++) tasks.addView(line((n == 0 ? "Ended:\n" : "") + ended.get(n)[0] + "\n" + ended.get(n)[1]), wide());
    }

    private String describe(Reminders.Item i, Tasks.Run run) {
        boolean on = prefs.enabled() && prefs.isOn(i.task() ? Phone.Part.TASKS : Phone.Part.REMINDERS);
        String state = run != null ? "RUNNING for " + (System.currentTimeMillis() - run.since) / 1000 + " s, last step: " + run.step
                : !on ? "Paused, because it is switched off"
                : i.at <= System.currentTimeMillis() ? "Starting, or waiting for internet" : (i.task() ? "Next run: " : "Next SMS: ") + Reminders.when(i.at);
        return i.line() + "\n" + state + (i.last.isEmpty() ? "" : "\nLast time: " + i.last);
    }

    private TextView line(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setPadding(0, dp(6), dp(8), dp(6));
        return t;
    }

    private boolean ready() {
        if (!save()) return false;
        if (prefs.get(Prefs.PHONE).isEmpty()) { phone.setError("Enter the keypad phone's number"); phone.requestFocus(); return false; }
        if (prefs.get(Prefs.GEMINI).isEmpty()) { gemini.setError("Paste your Gemini key"); gemini.requestFocus(); return false; }
        if (!hasSms()) { toast("Allow the SMS permission first"); return false; }
        return true;
    }

    private boolean save() {
        String n = phone.getText().toString().trim();
        if (!n.isEmpty()) {
            String full = AndroidPhone.international(this, n);
            if (full == null) {
                phone.setError("Enter the full number with the country code, such as +44 7700 900123");
                phone.requestFocus();
                return false;
            }
            if (!full.equals(n)) phone.setText(full);
            n = full;
        }
        prefs.set(Prefs.PHONE, n);
        String key = gemini.getText().toString().trim();
        if (!key.equals(prefs.get(Prefs.GEMINI))) Google.forget(prefs);   // a new key may allow other models
        prefs.set(Prefs.GEMINI, key);
        prefs.set(Prefs.TAVILY, tavily.getText().toString());
        prefs.set(Prefs.CLAUDE, claude.getText().toString());
        prefs.set(Prefs.CITY, city.getText().toString());
        if (n.isEmpty() || prefs.get(Prefs.GEMINI).isEmpty()) prefs.setEnabled(false);
        return true;
    }

    private void tryHere() {
        if (!save()) return;
        String q = question.getText().toString().trim();
        if (q.isEmpty()) q = "Weather tomorrow?";
        final String ask = q;
        tryButton.setEnabled(false);
        testResult.setText("Asking...");
        worker.execute(() -> {
            String a = prefs.brain(this).reply(ask);
            runOnUiThread(() -> { testResult.setText(a); tryButton.setEnabled(true); });
        });
    }

    private void testKey() {
        if (!save()) return;
        if (prefs.get(Prefs.GEMINI).isEmpty()) { gemini.setError("Paste your Gemini key"); gemini.requestFocus(); return; }
        testKey.setEnabled(false);
        toast("Testing. The results appear in the log.");
        worker.execute(() -> {
            try { prefs.brain(this).testKey(); } finally { runOnUiThread(() -> testKey.setEnabled(true)); }
        });
    }

    private void testSms() {
        if (!save()) return;
        if (prefs.get(Prefs.PHONE).isEmpty()) { phone.setError("Enter the keypad phone's number"); phone.requestFocus(); return; }
        if (!hasSms()) { toast("Allow the SMS permission first"); return; }
        try {
            SmsSender.send(this, prefs, prefs.get(Prefs.PHONE), "Dotline is ready. Text any question to this number.", -1, "Dotline is ready.");
            toast("Sending. The log shows the result.");
        } catch (Exception e) {
            prefs.log("Test SMS failed: " + e);
        }
    }

    private void shareLog() {
        String text = "Dotline " + version() + ", " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n" + prefs.logText();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share log"));
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { return "?"; }
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private boolean hasSms() {
        return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
    }
    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { toast("Open " + url + " in a browser"); }
    }

    private static int secret() { return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD; }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private LinearLayout.LayoutParams wide() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setPadding(0, dp(6), 0, dp(6));
        page.addView(t, wide());
        return t;
    }
    private void heading(String s) {
        TextView t = text(s, 20);
        t.setPadding(0, dp(28), 0, dp(4));
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
    }
    private EditText field(String label, int type, String key, String hint) {
        TextView l = text(label, 14);
        l.setPadding(0, dp(18), 0, 0);
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        l.setLabelFor(e.getId());
        e.setSingleLine(true);   // must come first: it would switch off the dots that hide a key
        e.setInputType(type);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setHint(hint);
        e.setText(prefs.get(key));
        page.addView(e, wide());
        return e;
    }
    private Button button(String s, View.OnClickListener a) {
        Button x = new Button(this);
        x.setText(s);
        x.setAllCaps(false);
        x.setMinHeight(dp(48));
        x.setOnClickListener(a);
        page.addView(x, wide());
        return x;
    }
}
