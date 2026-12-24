package com.murari.smsai;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Everything the app remembers, in its own private storage. */
final class Prefs implements Brain.Store {
    static final String PHONE = "phone", GEMINI = "gemini", TAVILY = "tavily", CLAUDE = "claude", CITY = "city", ENABLED = "enabled";
    static final int DAILY_SMS_CAP = 90;   // so that a fault cannot use up an SMS plan. Many allow 100 a day
    private static final Object LOCK = new Object();
    private final SharedPreferences p;

    Prefs(Context c) { p = c.getApplicationContext().getSharedPreferences("smsai", Context.MODE_PRIVATE); }

    String get(String key) { return p.getString(key, ""); }
    void set(String key, String value) { p.edit().putString(key, value.trim()).apply(); }
    boolean enabled() { return p.getBoolean(ENABLED, false); }
    void setEnabled(boolean on) { p.edit().putBoolean(ENABLED, on).apply(); }

    @Override public String load() { return p.getString("state", ""); }
    @Override public void save(String s) { p.edit().putString("state", s).apply(); }
    @Override public void note(String m) { log(m); }
    @Override public String recall(String name) { return p.getString("known." + name, ""); }
    @Override public void remember(String name, String value) { p.edit().putString("known." + name, value).commit(); }

    boolean isOn(Phone.Part part) { return p.getBoolean("tool." + part.name(), false); }
    void setOn(Phone.Part part, boolean on) { p.edit().putBoolean("tool." + part.name(), on).commit(); }

    boolean voice() { return p.getBoolean("voice", false); }
    void setVoice(boolean on) { p.edit().putBoolean("voice", on).commit(); }
    int voiceSecondsToday() { return today().equals(p.getString("voiceDay", "")) ? p.getInt("voiceUsed", 0) : 0; }
    void addVoiceSeconds(int s) { synchronized (LOCK) { p.edit().putInt("voiceUsed", voiceSecondsToday() + s).putString("voiceDay", today()).commit(); } }

    /** The helper for voice calls ends when the phone restarts, or when USB debugging is turned off. */
    void setHelper(Context c, boolean started) { p.edit().putInt("helperBoot", started ? boot(c) : -1).commit(); }
    boolean helperRunning(Context c) { return p.getInt("helperBoot", -1) == boot(c) && Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1; }
    private static int boot(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    /** Package names of the apps whose notifications may be read. */
    java.util.Set<String> noticeApps() { return new java.util.HashSet<>(p.getStringSet("noticeApps", new java.util.HashSet<>())); }
    void setNoticeApps(java.util.Set<String> apps) { p.edit().putStringSet("noticeApps", new java.util.HashSet<>(apps)).commit(); }

    /** The SIM that received the last question, so that reminders come from the same number. */
    int lastSim() { return p.getInt("lastSim", -1); }
    void setLastSim(int sim) { if (sim >= 0) p.edit().putInt("lastSim", sim).apply(); }

    String lastSent() { return p.getString("lastSent", ""); }
    void setLastSent(String s) { p.edit().putString("lastSent", s).apply(); }

    int nextId() {
        synchronized (LOCK) {
            int id = p.getInt("nextId", 1);
            p.edit().putInt("nextId", id >= 1_000_000 ? 1 : id + 1).commit();
            return id;
        }
    }

    /** Counts SMS parts sent today. Returns false once the daily cap would be passed. */
    boolean reserveSms(int parts) {
        synchronized (LOCK) {
            String today = today();
            int used = smsUsedToday();
            if (used + parts > DAILY_SMS_CAP) return false;
            p.edit().putString("day", today).putInt("used", used + parts).commit();
            return true;
        }
    }

    int smsUsedToday() { return today().equals(p.getString("day", "")) ? p.getInt("used", 0) : 0; }
    private static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()); }

    void log(String line) {
        synchronized (LOCK) {
            String entry = new SimpleDateFormat("d MMM HH:mm:ss", Locale.ENGLISH).format(new Date()) + "  " + Brain.shorten(line.replace('\n', ' '), 400);
            String[] old = p.getString("log", "").split("\n");
            StringBuilder b = new StringBuilder(entry);
            for (int i = 0; i < old.length && i < 149; i++) if (!old[i].isEmpty()) b.append('\n').append(old[i]);
            p.edit().putString("log", b.toString()).commit();
        }
    }
    String logText() { return p.getString("log", ""); }
    void clearLog() { p.edit().remove("log").apply(); Reminders.forgetEnded(this); }

    Brain brain(Context c) { return new Brain(new Net(), this, new AndroidPhone(c, this), get(GEMINI), get(TAVILY), get(CLAUDE), get(CITY)); }
}
