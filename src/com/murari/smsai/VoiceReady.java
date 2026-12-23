package com.murari.smsai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The helper for voice calls says that it has started or was stopped, so the screen can show it. Only the helper may send this. */
public final class VoiceReady extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Prefs p = new Prefs(c);
        boolean started = !i.getBooleanExtra("stopped", false);
        p.setHelper(c, started);
        p.log(!started ? "Voice helper stopped" : "Voice helper started" + (p.voice() ? "" : ". Voice calls are switched off"));
    }
}
