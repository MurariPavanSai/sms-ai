package com.murari.smsai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** Android calls this for every incoming SMS. Anything not from the saved number is ignored and never stored. */
public final class SmsReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(i.getAction())) return;
        Prefs p = new Prefs(c);
        if (!p.enabled()) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(i);
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        if (!Brain.sameNumber(parts[0].getOriginatingAddress(), p.get(Prefs.PHONE))) return;

        StringBuilder text = new StringBuilder();
        for (SmsMessage m : parts) if (m != null && m.getMessageBody() != null) text.append(m.getMessageBody());
        if (text.toString().equals(p.lastSent())) return;   // our own reply came back: never answer ourselves

        int sim = i.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", i.getIntExtra("subscription", -1));
        p.setLastSim(sim);
        p.log("Received: " + Actions.hideCode(text.toString()));
        AnswerJob.enqueue(c, text.toString(), sim, false);
    }
}
