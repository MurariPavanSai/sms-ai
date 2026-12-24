package com.murari.smsai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Connects a phone call to Gemini. Android lets no app near the sound of a call, so a helper started over USB carries it
 * (voice/CallHelper.java) and starts this service. The manifest allows only that helper to do so.
 * The key stays here: the helper gets sound and words, nothing else.
 */
public final class VoiceService extends Service {
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("voice", "Voice calls", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "voice").setSmallIcon(android.R.drawable.sym_action_call).setContentTitle("Talking to a caller").build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
        int port = i == null ? 0 : i.getIntExtra("port", 0);
        String token = i == null ? null : i.getStringExtra("token"), test = i == null || "".equals(i.getStringExtra("test")) ? null : i.getStringExtra("test");
        if (port <= 0 || token == null || !BUSY.compareAndSet(false, true)) { stopSelf(id); return START_NOT_STICKY; }
        new Thread(() -> {
            Prefs p = new Prefs(this);
            try { talk(p, port, token, test); } catch (Exception e) { p.log("Voice call failed: " + e.getClass().getSimpleName()); } finally { BUSY.set(false); stopSelf(id); }
        }, "voice").start();
        return START_NOT_STICKY;
    }

    /**
     * The helper names the caller, this app decides, and only then does the helper pick up.
     * A test from the computer ("talk", or "fail" to hear the error message) has no caller, so it skips that decision.
     * From the helper: N number, G picked up, A sound, M microphone open. From the app: Y or X (leave it ringing), R connected, A sound, F stop speaking, Q and W words, E finished.
     */
    private void talk(Prefs p, int port, String token, String test) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port), 3000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(3000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            send(out, 'T', token.getBytes(StandardCharsets.UTF_8));
            if (in.readUnsignedByte() != 'N') return;
            String caller = new String(read(in), StandardCharsets.UTF_8), no = test != null ? null : Live.refusal(p.voice(), p.get(Prefs.PHONE), caller, p.get(Prefs.GEMINI), p.voiceSecondsToday());
            if (no != null) {
                if (!no.startsWith("not the")) p.log("Voice call not answered: " + no);   // other people's calls are not this app's business
                send(out, 'X', no.getBytes(StandardCharsets.UTF_8));
                return;
            }
            send(out, 'Y', new byte[0]);
            s.setSoTimeout(0);
            long start = System.currentTimeMillis();
            AtomicLong pickedUp = new AtomicLong();
            Live live = new Live((host, path, headers) -> WebSocket.open(host, path, headers, 8000), p, new Live.Caller() {
                @Override public void ready(String model) throws IOException { p.log("Voice call: connected in " + Agent.sec(System.currentTimeMillis() - start) + ", " + model); send(out, 'R', model.getBytes(StandardCharsets.UTF_8)); }
                @Override public void play(byte[] sound) throws IOException { send(out, 'A', sound); }
                @Override public void hush() throws IOException { send(out, 'F', new byte[0]); }
                @Override public void words(boolean caller, String text) throws IOException { send(out, caller ? 'Q' : 'W', text.getBytes(StandardCharsets.UTF_8)); }
            }, p.get(Prefs.GEMINI), p.get(Prefs.CITY), Live.tools(new Net(), p, p.get(Prefs.GEMINI), p.get(Prefs.TAVILY), p.get(Prefs.CITY), desk(p, test != null)));
            Thread ears = new Thread(() -> {
                try {
                    while (true) {
                        int type = in.readUnsignedByte();
                        byte[] b = read(in);
                        if (type == 'A') live.hear(b);
                        else if (type == 'G') { pickedUp.set(System.currentTimeMillis()); live.answered(); }
                        else if (type == 'M') p.log("Voice call ended for safety: this phone's microphone could not be kept out of it");
                    }
                } catch (IOException e) { /* the caller hung up, or someone at home took the call */ }
                live.end();
            }, "voice-ears");
            ears.start();
            String last = "fail".equals(test) ? Live.UNREACHABLE : live.run();
            if (last != null) {
                p.log("Voice call: the phone says '" + last + "'");
                try { send(out, 'A', Speech.say(this, last)); } catch (Exception e) { p.log("Could not say it: " + e.getMessage()); }
                send(out, 'E', new byte[0]);
                ears.join(20_000);   // the helper hangs up once the caller has heard it
            }
            if (pickedUp.get() > 0) {
                long took = System.currentTimeMillis() - pickedUp.get();
                p.addVoiceSeconds((int) (took / 1000) + 1);
                p.log("Voice call ended after " + Agent.sec(took));
            } else p.log("Voice call was not picked up by the app");
        }
    }

    /** Requests from a call go on by SMS, to the saved number only. Null while answering SMS or the tasks are switched off, and in a test, where nobody has called. */
    private Handover.Desk desk(Prefs p, boolean test) {
        if (test || !p.enabled() || !new AndroidPhone(this, p).on(Phone.Part.TASKS)) return null;
        return new Handover.Desk() {
            @Override public void text(String sms) throws Tool.Problem {
                if (p.smsUsedToday() + 2 > Prefs.DAILY_SMS_CAP) throw new Tool.Problem("Not sent: today's limit of SMS is used up.");
                SmsSender.send(VoiceService.this, p, p.get(Prefs.PHONE), sms, p.lastSim(), "(from the call, " + sms.length() + " characters)");
            }
            @Override public void ask(String request) {
                p.log("Request from a call, " + request.length() + " characters. The answer goes out by SMS");
                AnswerJob.enqueue(VoiceService.this, request, p.lastSim(), true);
            }
        };
    }

    private static byte[] read(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 64_000) throw new IOException("Bad data");
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    private static void send(DataOutputStream out, char type, byte[] data) throws IOException {
        synchronized (out) { out.writeByte(type); out.writeInt(data.length); out.write(data); out.flush(); }
    }
}
