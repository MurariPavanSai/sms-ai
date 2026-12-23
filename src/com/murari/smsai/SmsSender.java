package com.murari.smsai;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Sends SMS from the SIM that received the question, and logs whether the network took them. */
public final class SmsSender extends BroadcastReceiver {
    private static final int WAIT_S = 20;
    private static final Map<Integer, Wait> WAITING = new ConcurrentHashMap<>();
    private static final class Wait {
        final CountDownLatch parts; volatile String why;
        Wait(int n) { parts = new CountDownLatch(n); }
    }

    /** To the owner. forLog is what the log may show of it. */
    static void send(Context c, Prefs p, String to, String text, int sim, String forLog) {
        SmsManager m = manager(c, sim);
        ArrayList<String> parts = m.divideMessage(text);
        if (!p.reserveSms(parts.size())) {
            p.log("Not sent: today's limit of " + Prefs.DAILY_SMS_CAP + " SMS is used up");
            return;
        }
        p.setLastSent(text);
        p.log("Replying: " + Actions.hideCode(forLog));
        start(c, p, m, to, parts, "the keypad phone", 0);
    }

    /** To a contact, only after the owner's YES. Waits for the network. Null if it was sent, otherwise why not. */
    static String sendToContact(Context c, Prefs p, String to, String text, int sim) throws InterruptedException {
        SmsManager m = manager(c, sim);
        ArrayList<String> parts = m.divideMessage(text);
        // Two are kept back, so that the owner can still be told what happened.
        if (p.smsUsedToday() + parts.size() + 2 > Prefs.DAILY_SMS_CAP || !p.reserveSms(parts.size())) return "today's limit of " + Prefs.DAILY_SMS_CAP + " SMS is used up";
        int id = p.nextId();
        Wait w = new Wait(parts.size());
        WAITING.put(id, w);
        try {
            start(c, p, m, to, parts, "a contact", id);
            boolean answered = w.parts.await(WAIT_S, TimeUnit.SECONDS);
            return w.why != null ? w.why : answered ? null : "the mobile network has not answered yet. It may still go out, so do not send it again right away";
        } finally {
            WAITING.remove(id);
        }
    }

    private static SmsManager manager(Context c, int sim) {
        SmsManager m = Build.VERSION.SDK_INT >= 31 ? c.getSystemService(SmsManager.class) : SmsManager.getDefault();
        return sim < 0 ? m : Build.VERSION.SDK_INT >= 31 ? m.createForSubscriptionId(sim) : SmsManager.getSmsManagerForSubscriptionId(sim);
    }

    private static void start(Context c, Prefs p, SmsManager m, String to, ArrayList<String> parts, String who, int wait) {
        ArrayList<PendingIntent> sent = new ArrayList<>(), delivered = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Intent result = new Intent(c, SmsSender.class).putExtra("part", (i + 1) + " of " + parts.size()).putExtra("who", who).putExtra("wait", wait);
            sent.add(PendingIntent.getBroadcast(c, p.nextId(), result, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            // Android writes the delivery report into this one, so it has to be mutable. Only the last part asks for a report.
            Intent report = new Intent(c, SmsSender.class).setAction("delivered").putExtra("at", System.currentTimeMillis()).putExtra("who", who);
            int mutable = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            delivered.add(i < parts.size() - 1 ? null : PendingIntent.getBroadcast(c, p.nextId(), report, mutable | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        m.sendMultipartTextMessage(to, null, parts, sent, delivered);
    }

    @Override public void onReceive(Context c, Intent i) {
        if ("delivered".equals(i.getAction())) { logDelivery(c, i); return; }
        int code = getResultCode();
        String why = code == Activity.RESULT_OK ? null
                : code == SmsManager.RESULT_ERROR_RADIO_OFF ? "flight mode is on"
                : code == SmsManager.RESULT_ERROR_NO_SERVICE ? "no mobile signal"
                : code == SmsManager.RESULT_ERROR_LIMIT_EXCEEDED ? "Android's SMS limit was reached"
                : "error " + code + ", check the SIM's SMS pack";
        new Prefs(c).log("SMS " + i.getStringExtra("part") + " to " + i.getStringExtra("who") + (why == null ? " sent" : " failed: " + why));
        Wait w = WAITING.get(i.getIntExtra("wait", 0));
        if (w == null) return;
        if (why != null) w.why = why;
        w.parts.countDown();
    }

    private static void logDelivery(Context c, Intent i) {
        byte[] pdu = i.getByteArrayExtra("pdu");
        SmsMessage m = pdu == null ? null : SmsMessage.createFromPdu(pdu, i.getStringExtra("format"));
        int status = m == null ? 0 : m.getStatus();
        if (status >= 0x20 && status < 0x40) return;   // the network is still trying
        long s = (System.currentTimeMillis() - i.getLongExtra("at", System.currentTimeMillis())) / 1000;
        new Prefs(c).log((status < 0x40 ? "Delivered to " : "Not delivered to ") + i.getStringExtra("who") + (status < 0x40 ? " after " + s + "s" : " (status " + status + ")"));
    }
}
