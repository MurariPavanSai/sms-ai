package com.murari.smsai;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Lets the app ask Android what is waiting in the notification list. It does nothing when a notification arrives, and stores none. */
public final class NoticeListener extends NotificationListenerService {
    private static volatile NoticeListener live;

    @Override public void onListenerConnected() { live = this; }
    @Override public void onListenerDisconnected() { live = null; }
    @Override public void onDestroy() { live = null; super.onDestroy(); }

    static boolean allowed(Context c) {
        ComponentName me = new ComponentName(c, NoticeListener.class);
        if (Build.VERSION.SDK_INT >= 27) return c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(me);
        String all = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return all != null && all.contains(me.flattenToString());
    }

    static StatusBarNotification[] waiting(Context c) throws Tool.Problem {
        if (live == null && allowed(c)) requestRebind(new ComponentName(c, NoticeListener.class));   // Android drops the connection when the app is updated
        for (int i = 0; i < 30 && live == null; i++) SystemClock.sleep(100);
        NoticeListener l = live;
        StatusBarNotification[] all = l == null ? null : l.getActiveNotifications();
        if (all == null) throw new Tool.Problem("Android is not giving access to notifications right now. Turning the switch off and on in the Dotline app can help.");
        return all;
    }
}
