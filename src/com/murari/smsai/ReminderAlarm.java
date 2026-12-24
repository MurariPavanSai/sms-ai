package com.murari.smsai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.util.List;

/** Texts due reminders to the saved number, starts due tasks, and books the next alarm. Android forgets alarms on a restart, so this also runs after one. */
public final class ReminderAlarm extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { check(c); }

    static void check(Context c) {
        Prefs p = new Prefs(c);
        Phone phone = new AndroidPhone(c, p);
        Reminders reminders = new Reminders(p, phone);
        List<Reminders.Item> all = reminders.all();
        if (all.isEmpty()) return;
        String to = p.get(Prefs.PHONE);
        if (!p.enabled() || to.isEmpty()) {
            phone.wakeAt(0);   // they stay saved, and go on when the owner switches it back on
            return;
        }
        try {
            long now = System.currentTimeMillis();
            if (phone.on(Phone.Part.TASKS)) for (Reminders.Item t : reminders.dueTasks(now)) TaskJob.start(c, t.id, p);
            if (phone.on(Phone.Part.REMINDERS)) for (Reminders.Item r : reminders.takeDue(now)) {
                String sms = Reminders.sms(r, now);
                if (sms == null) { p.log("Reminder #" + r.id + " not sent: it was due more than a day ago"); continue; }
                try {
                    SmsSender.send(c, p, to, sms, p.lastSim(), sms);
                } catch (RuntimeException e) {
                    p.log("Reminder #" + r.id + " could not be sent: " + e);
                }
            }
            reminders.book(now);
        } catch (Exception e) {
            p.log("Reminders failed: " + e);
        }
    }
}
