package com.murari.smsai;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.CalendarContract.Attendees;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;
import android.provider.CallLog.Calls;
import android.provider.ContactsContract.CommonDataKinds;
import android.provider.Telephony;
import android.service.notification.StatusBarNotification;
import android.telephony.PhoneNumberUtils;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** The real phone. The last three methods act on it, and only Actions may call them. */
final class AndroidPhone implements Phone {
    private final Context c; private final Prefs prefs;
    AndroidPhone(Context c, Prefs prefs) { this.c = c.getApplicationContext(); this.prefs = prefs; }

    @Override public boolean on(Part part) { return prefs.isOn(part) && allowed(c, part); }
    static boolean allowed(Context c, Part part) {
        for (String p : part.permissions) if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return !part.notifications || NoticeListener.allowed(c);
    }

    /** With the country code, as +44..., taking the country from the SIM. Null if this is not a phone number. */
    static String international(Context c, String number) {
        TelephonyManager t = c.getSystemService(TelephonyManager.class);
        String country = t == null ? "" : t.getSimCountryIso();
        if (country == null || country.isEmpty()) country = t == null ? "" : t.getNetworkCountryIso();
        if (country == null || country.isEmpty()) country = Locale.getDefault().getCountry();
        String full = PhoneNumberUtils.formatNumberToE164(number, country.toUpperCase(Locale.ROOT)), typed = Brain.number(number);
        return full != null ? full : typed.startsWith("+") && Brain.fullNumber(typed) && typed.length() <= 16 ? typed : null;   // the phone may not know the newest numbers
    }

    @Override public List<Contact> contacts(String name) {
        List<Contact> found = new ArrayList<>();
        Uri uri = Uri.withAppendedPath(CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(name));
        String[] columns = {CommonDataKinds.Phone.DISPLAY_NAME, CommonDataKinds.Phone.NUMBER, CommonDataKinds.Phone.TYPE, CommonDataKinds.Phone.LABEL};
        try (Cursor q = c.getContentResolver().query(uri, columns, null, null, null)) {
            while (q != null && q.moveToNext() && found.size() < 40) {
                CharSequence kind = CommonDataKinds.Phone.getTypeLabel(c.getResources(), q.getInt(2), q.getString(3));
                found.add(new Contact(text(q, 0), text(q, 1), kind == null ? "" : kind.toString()));
            }
        }
        return found;
    }

    @Override public List<Event> events(long from, long to) {
        List<Event> found = new ArrayList<>();
        Uri.Builder uri = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(uri, from);
        ContentUris.appendId(uri, to);
        String[] columns = {Instances.TITLE, Instances.EVENT_LOCATION, Instances.BEGIN, Instances.END, Instances.ALL_DAY};
        // Only calendars the owner has switched on, and nothing cancelled or declined. The description is never read.
        String where = Instances.VISIBLE + "=1 AND " + Instances.SELF_ATTENDEE_STATUS + "!=" + Attendees.ATTENDEE_STATUS_DECLINED
                + " AND (" + Instances.STATUS + " IS NULL OR " + Instances.STATUS + "!=" + Instances.STATUS_CANCELED + ")";
        try (Cursor q = c.getContentResolver().query(uri.build(), columns, where, null, Instances.BEGIN + " ASC")) {
            while (q != null && q.moveToNext() && found.size() < 100) found.add(new Event(text(q, 0), text(q, 1), q.getLong(2), q.getLong(3), q.getInt(4) == 1));
        }
        return found;
    }

    @Override public List<Missed> missedCalls(long since) {
        List<Missed> found = new ArrayList<>();
        String[] columns = {Calls.CACHED_NAME, Calls.NUMBER, Calls.DATE};
        try (Cursor q = c.getContentResolver().query(Calls.CONTENT_URI, columns, Calls.TYPE + "=" + Calls.MISSED_TYPE + " AND " + Calls.DATE + ">=?", new String[]{String.valueOf(since)}, Calls.DATE + " DESC")) {
            while (q != null && q.moveToNext() && found.size() < 200) found.add(new Missed(text(q, 0), text(q, 1), q.getLong(2)));
        }
        return found;
    }

    @Override public String status() {
        BatteryManager battery = c.getSystemService(BatteryManager.class);
        ConnectivityManager net = c.getSystemService(ConnectivityManager.class);
        TelephonyManager sim = c.getSystemService(TelephonyManager.class);
        NetworkCapabilities n = net.getNetworkCapabilities(net.getActiveNetwork());
        String internet = n == null ? "none" : (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "mobile data" : "other")
                + (n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? ", working" : ", but not reaching the internet");
        SignalStrength s = Build.VERSION.SDK_INT >= 28 ? sim.getSignalStrength() : null;
        return "Battery " + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%, " + (battery.isCharging() ? "charging" : "not charging") + ". Internet: " + internet + ". Mobile network: "
                + (sim.getNetworkOperatorName().isEmpty() ? "none" : sim.getNetworkOperatorName()) + (s == null ? "" : ", signal " + s.getLevel() + " of 4") + ". SMS sent today: " + prefs.smsUsedToday() + " of " + Prefs.DAILY_SMS_CAP + ".";
    }

    private java.io.File file(String name) { return new java.io.File(c.getFilesDir(), "research-" + name); }
    @Override public void saveFile(String name, String text) throws java.io.IOException {
        try (java.io.OutputStream o = new java.io.FileOutputStream(file(name))) { o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }
    @Override public String readFile(String name) {
        try { return new String(java.nio.file.Files.readAllBytes(file(name).toPath()), java.nio.charset.StandardCharsets.UTF_8); } catch (java.io.IOException e) { return ""; }
    }
    @Override public void deleteFile(String name) { file(name).delete(); }

    @Override public void wakeAt(long time) {
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, new Intent(c, ReminderAlarm.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (time <= 0) alarms.cancel(alarm);
        else if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);   // may be some minutes late
        else alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);
    }

    @Override public List<Notice> notices() throws Tool.Problem {
        List<Notice> found = new ArrayList<>();
        for (StatusBarNotification s : picked()) {
            Notification n = s.getNotification();
            String text = words(n);
            if (!text.isEmpty()) found.add(new Notice(s.getKey(), label(s.getPackageName()), title(n), text, s.getPostTime(), replyAction(n) != null));
        }
        Collections.sort(found, (a, b) -> Long.compare(b.at, a.at));
        return found;
    }

    /** What is waiting from the picked apps. Nothing is kept: this asks Android each time. */
    private List<StatusBarNotification> picked() throws Tool.Problem {
        Set<String> apps = prefs.noticeApps();
        if (apps.isEmpty()) throw new Tool.Problem("The user has not chosen any apps yet. That is done in the Dotline app on the home phone, under Read notifications.");
        List<StatusBarNotification> found = new ArrayList<>();
        for (StatusBarNotification s : NoticeListener.waiting(c)) {
            Notification n = s.getNotification();
            if (apps.contains(s.getPackageName()) && !blocked(c, s.getPackageName(), label(s.getPackageName())) && !s.isOngoing() && (n.flags & Notification.FLAG_GROUP_SUMMARY) == 0) found.add(s);
        }
        return found;
    }

    /** Bank, payment, authenticator and SMS apps, which are never read, even if one was picked before. */
    static boolean blocked(Context c, String packageName, String label) { return packageName.equals(Telephony.Sms.getDefaultSmsPackage(c)) || Secrets.app(packageName, label); }

    private String label(String packageName) {
        try { return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(packageName, 0)).toString(); } catch (PackageManager.NameNotFoundException e) { return packageName; }
    }

    private static String title(Notification n) {
        CharSequence t = n.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        if (t == null || t.length() == 0) t = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        return t == null ? "" : t.toString().replaceFirst("\\s*\\(\\d+ [^)]*\\)\\s*$", "").trim();   // "Family (3 messages)"
    }

    private static String words(Notification n) {
        StringBuilder b = new StringBuilder();
        Parcelable[] messages = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        for (int i = messages == null ? 0 : Math.max(0, messages.length - 6); messages != null && i < messages.length; i++) {
            if (!(messages[i] instanceof Bundle)) continue;
            Bundle m = (Bundle) messages[i];
            CharSequence text = m.getCharSequence("text"), sender = m.getCharSequence("sender");
            if (text != null) b.append(b.length() == 0 ? "" : "\n").append(sender == null ? "" : sender + ": ").append(text);
        }
        if (b.length() > 0) return b.toString();
        CharSequence big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT), small = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence[] lines = n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) for (CharSequence l : lines) b.append(b.length() == 0 ? "" : "\n").append(l);
        return big != null && big.length() > 0 ? big.toString() : b.length() > 0 ? b.toString() : small == null ? "" : small.toString();
    }

    private static Notification.Action replyAction(Notification n) {
        if (n.actions != null) for (Notification.Action a : n.actions) if (a.getRemoteInputs() != null) for (RemoteInput r : a.getRemoteInputs()) if (r.getAllowFreeFormInput()) return a;
        return null;
    }

    @Override public String reply(String key, String title, String text) throws Exception {
        for (StatusBarNotification s : picked()) {
            if (!s.getKey().equals(key)) continue;
            Notification n = s.getNotification();
            Notification.Action a = replyAction(n);
            if (!title(n).equals(title) || a == null) break;   // the same slot now belongs to another chat
            Bundle answers = new Bundle();
            for (RemoteInput r : a.getRemoteInputs()) if (r.getAllowFreeFormInput()) answers.putCharSequence(r.getResultKey(), text);
            Intent i = new Intent();
            RemoteInput.addResultsToIntent(a.getRemoteInputs(), i, answers);
            a.actionIntent.send(c, 0, i);
            return null;
        }
        return "that message is no longer waiting on the phone";
    }

    @Override public String sendSms(String number, String text) throws Exception { return SmsSender.sendToContact(c, prefs, number, text, prefs.lastSim()); }

    @Override public void addEvent(String title, String place, long begin, long end, boolean allDay) throws Exception {
        long calendar = -1;
        int best = -1;
        String[] columns = {Calendars._ID, Calendars.ACCOUNT_TYPE, Calendars.IS_PRIMARY};
        String where = Calendars.VISIBLE + "=1 AND " + Calendars.CALENDAR_ACCESS_LEVEL + ">=" + Calendars.CAL_ACCESS_CONTRIBUTOR;
        try (Cursor q = c.getContentResolver().query(Calendars.CONTENT_URI, columns, where, null, null)) {
            while (q != null && q.moveToNext()) {
                int score = (q.getInt(2) == 1 ? 2 : 0) + ("com.google".equals(q.getString(1)) ? 1 : 0);
                if (score > best) { best = score; calendar = q.getLong(0); }
            }
        }
        if (calendar < 0) throw new Tool.Problem("there is no calendar on the phone that can be written to.");
        ContentValues v = new ContentValues();
        v.put(Events.CALENDAR_ID, calendar);
        v.put(Events.TITLE, title);
        if (!place.isEmpty()) v.put(Events.EVENT_LOCATION, place);
        v.put(Events.DTSTART, begin);
        v.put(Events.DTEND, end);
        v.put(Events.ALL_DAY, allDay ? 1 : 0);
        v.put(Events.EVENT_TIMEZONE, allDay ? "UTC" : TimeZone.getDefault().getID());
        if (c.getContentResolver().insert(Events.CONTENT_URI, v) == null) throw new IllegalStateException("not added");
    }

    private static String text(Cursor q, int column) { String s = q.getString(column); return s == null ? "" : s; }
}
