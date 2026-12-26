import android.app.Application;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Looper;
import android.os.SystemClock;
import android.telecom.TelecomManager;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
import com.murari.smsai.Guard;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

/**
 * Carries the sound of a phone call between Android and Dotline. Android lets only a program started over USB (the "shell" user)
 * hear a call and speak into it, so this runs with app_process and is no app. It never sees a key and saves no sound.
 *
 *   serve                   waits for calls. Dotline decides which ones may be answered
 *   test FILE.wav ...       no call: plays each file (16 kHz mono) to the AI as if a caller said it, and times the replies
 *   fail                    no call: measures the message a caller hears when Gemini cannot be reached
 *   free                    switches this phone's microphone back on, after the helper was stopped
 */
public final class CallHelper {
    private static final int HEAR = 16000, FRAME_MS = 40, FRAME = HEAR / 1000 * FRAME_MS * 2;   // bytes of 16-bit mono
    private static final int RING_MS = 3000;   // time for someone at home to pick up first
    private static Context context; private static AudioManager audio; private static TelecomManager telecom; private static TelephonyManager phone;
    private static PhoneStateListener listener;   // Android itself keeps only a weak reference. Without this one the listener is cleaned up sooner or later, and then every call just rings
    private static volatile int told; private static volatile boolean busy; private static volatile long spoke;

    // --- a system identity that the audio system accepts from the shell user
    private static final class Shell extends ContextWrapper {
        Shell(Context c) { super(c); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public Context getApplicationContext() { return this; }
        @Override public AttributionSource getAttributionSource() { return new AttributionSource.Builder(2000).setPackageName("com.android.shell").build(); }
    }

    private static Context context() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Constructor<?> k = at.getDeclaredConstructor(); k.setAccessible(true);
        Object thread = k.newInstance();
        Field f = at.getDeclaredField("sCurrentActivityThread"); f.setAccessible(true); f.set(null, thread);
        f = at.getDeclaredField("mSystemThread"); f.setAccessible(true); f.setBoolean(thread, true);
        Method services = at.getDeclaredMethod("initializeMainlineModules"); services.setAccessible(true); services.invoke(null);   // the phone services, which an app gets for free
        Shell c = new Shell((Context) at.getDeclaredMethod("getSystemContext").invoke(thread));
        Application app = new Application();
        f = ContextWrapper.class.getDeclaredField("mBase"); f.setAccessible(true); f.set(app, c);
        f = at.getDeclaredField("mInitialApplication"); f.setAccessible(true); f.set(thread, app);
        return c;
    }

    // --- the call's sound
    /** Asks the phone itself. What the listener was told last may be old. */
    @SuppressWarnings("deprecation") private static int state() { return phone.getCallState(); }
    private static boolean inCall() { return audio.getMode() == AudioManager.MODE_IN_CALL; }

    /**
     * Both sides of the call in one stereo recording: what leaves this phone on the left, the caller on the right.
     * Two separate recordings do not work: the phone fills only the first one, and the other is silent without an error.
     */
    private static AudioRecord ears() throws Exception {
        AudioRecord r = new AudioRecord.Builder().setContext(context).setAudioSource(MediaRecorder.AudioSource.VOICE_CALL).setBufferSizeInBytes(HEAR * 2)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(HEAR).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()).build();
        if (r.getState() != AudioRecord.STATE_INITIALIZED || r.getChannelCount() != 2) throw new IOException("Android gave no sound from the call");
        return r;
    }

    /**
     * Keeps this phone's own microphone out of the call, so nobody can listen to the room. Android's normal mute would
     * silence the AI as well. This Qualcomm setting mutes the microphone alone. A change of route undoes it, so it is repeated.
     */
    private static boolean mic(boolean on) {
        try { return Integer.valueOf(0).equals(Class.forName("android.media.AudioSystem").getMethod("setParameters", String.class).invoke(null, "device_mute=" + !on + ";direction=tx")); }
        catch (Exception e) { return false; }
    }

    /**
     * 48 kHz stereo media sound, sent to the phone network instead of the loudspeaker. Found by testing on the Nothing A059P:
     * mono is played elsewhere, and getCallUplinkInjectionAudioTrack reports the right route while the caller hears nothing.
     */
    private static AudioTrack mouth() throws Exception {
        AudioDeviceInfo network = null;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_TELEPHONY) network = d;
        if (network == null) throw new IOException("This phone has no way to speak into a call");
        AudioTrack t = new AudioTrack.Builder()
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(48000 * 4 / 5)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
        if (!t.setPreferredDevice(network)) { t.release(); throw new IOException("Android refused to send sound into the call"); }
        return t;
    }

    /** What the AI said and the caller has not heard yet: 24 kHz, 16-bit mono. */
    private static final class Queue {
        private final ArrayDeque<byte[]> parts = new ArrayDeque<>(); private int at, size;
        synchronized void add(byte[] b) { parts.add(b); size += b.length; }
        synchronized void clear() { parts.clear(); at = size = 0; }
        synchronized int size() { return size; }
        synchronized int take(byte[] to) {
            int n = 0;
            while (n < to.length && !parts.isEmpty()) {
                byte[] p = parts.peek(); int k = Math.min(p.length - at, to.length - n);
                System.arraycopy(p, at, to, n, k); n += k; at += k; size -= k;
                if (at == p.length) { parts.poll(); at = 0; }
            }
            return n;
        }
    }

    // --- the line to Dotline
    private static final class Line {
        final Socket socket; final DataInputStream in; final DataOutputStream out;
        final Queue queue = new Queue();
        final StringBuilder caller = new StringBuilder(), ai = new StringBuilder();
        volatile boolean ready, over, finished; volatile int allowed; volatile String why = ""; final boolean test; volatile long firstSound, lastSound, soundMs; volatile int hushes;

        /** Starts the app's voice service and accepts only the connection that knows the token. */
        Line(String number, String test) throws Exception {
            this.test = test != null;
            byte[] secret = new byte[24]; new SecureRandom().nextBytes(secret);
            StringBuilder token = new StringBuilder(); for (byte b : secret) token.append(String.format(Locale.ROOT, "%02x", b));
            try (ServerSocket door = new ServerSocket(0, 4, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
                String said = am("start-foreground-service", "-n", "com.murari.smsai/.VoiceService", "--ei", "port", "" + door.getLocalPort(), "--es", "token", token.toString(), "--es", "test", test == null ? "" : test);
                if (said.contains("Error")) throw new IOException("Dotline did not start: " + said.replace(token, "..."));
                long end = SystemClock.elapsedRealtime() + 8000;
                Socket found = null; DataInputStream from = null;
                while (found == null) {
                    door.setSoTimeout((int) Math.max(1, end - SystemClock.elapsedRealtime()));
                    Socket s = door.accept(); s.setSoTimeout(2000); s.setTcpNoDelay(true);
                    DataInputStream i = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                    try {
                        byte[] b = new byte[48];
                        if (i.readUnsignedByte() == 'T' && i.readInt() == 48) { i.readFully(b); if (MessageDigest.isEqual(b, token.toString().getBytes(StandardCharsets.US_ASCII))) { s.setSoTimeout(0); found = s; from = i; } }
                    } catch (IOException e) { /* not ours */ }
                    if (found == null) s.close();
                }
                socket = found; in = from;
            }
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            byte[] who = number.getBytes(StandardCharsets.UTF_8); send('N', who, who.length);
            Thread t = new Thread(this::listen, "line"); t.setDaemon(true); t.start();
        }

        private void listen() {
            try {
                while (true) {
                    int type = in.readUnsignedByte(), n = in.readInt();
                    if (n < 0 || n > 4_000_000) throw new IOException("Bad data");
                    byte[] b = new byte[n]; in.readFully(b);
                    if (type == 'A') { long now = SystemClock.elapsedRealtime(); if (firstSound == 0) firstSound = now; lastSound = now; soundMs += n / 48; queue.add(b); }
                    else if (type == 'F') { queue.clear(); hushes++; }
                    else if (type == 'Y') allowed = 1;
                    else if (type == 'X') { why = new String(b, StandardCharsets.UTF_8); allowed = -1; }
                    else if (type == 'R') { say("connected to " + new String(b, StandardCharsets.UTF_8)); ready = true; }
                    else if (type == 'E') finished = true;
                    else if (!test) continue;   // what is said in a real call is nobody's business here
                    else if (type == 'Q') { flush(ai, "AI"); caller.append(new String(b, StandardCharsets.UTF_8)); }
                    else if (type == 'W') { flush(caller, "Caller"); ai.append(new String(b, StandardCharsets.UTF_8)); }
                }
            } catch (IOException e) { over = true; if (allowed == 0) allowed = -1; }
        }
        static void flush(StringBuilder b, String who) { if (b.length() > 0) { say("  " + who + ": " + b.toString().trim()); b.setLength(0); } }
        void send(char type, byte[] b, int n) throws IOException { synchronized (out) { out.writeByte(type); out.writeInt(n); out.write(b, 0, n); out.flush(); } }
        void close() { flush(caller, "Caller"); flush(ai, "AI"); try { socket.close(); } catch (IOException e) { /* gone */ } }
    }

    private static String am(String... words) throws Exception {
        String[] all = new String[words.length + 1]; all[0] = "am"; System.arraycopy(words, 0, all, 1, words.length);
        Process p = new ProcessBuilder(all).redirectErrorStream(true).start();
        byte[] b = new byte[4000]; int n = 0; for (int k; n < b.length && (k = p.getInputStream().read(b, n, b.length - n)) > 0; ) n += k;
        p.waitFor();
        return new String(b, 0, n, StandardCharsets.UTF_8).trim();
    }

    @SuppressWarnings("deprecation")   // the newer callback does not tell the number
    private static void serve(Context c) throws Exception {
        if (!inCall()) mic(true);   // in case an earlier helper ended in the middle of a call
        phone.listen(listener = new PhoneStateListener() {
            @Override public void onCallStateChanged(int now, String number) {
                int before = told; told = now;
                if (now != TelephonyManager.CALL_STATE_RINGING || before != TelephonyManager.CALL_STATE_IDLE || busy || number == null || number.isEmpty()) return;
                busy = true;
                new Thread(() -> { try { ringing(number); } catch (Throwable e) { say("FAILED: " + root(e)); } finally { busy = false; } }, "call").start();
            }
        }, PhoneStateListener.LISTEN_CALL_STATE);
        Thread watch = new Thread(CallHelper::watch, "watch"); watch.setDaemon(true); watch.start();
        say("ready " + am("broadcast", "-n", "com.murari.smsai/.VoiceReady").contains("result=0"));
    }

    /** If the helper ever hangs, it ends, and the loop in build.sh starts a new one. That also switches the microphone back on. */
    private static void watch() {
        Guard.Watch w = new Guard.Watch();
        while (true) {
            SystemClock.sleep(Guard.Watch.EVERY_MS);
            int now = state();
            if (!w.stuck(now == TelephonyManager.CALL_STATE_IDLE && !inCall(), busy, now == told)) continue;
            say("stuck, so the helper starts again");
            Runtime.getRuntime().halt(1);
        }
    }

    private static boolean ringing() { return state() == TelephonyManager.CALL_STATE_RINGING; }

    private static void ringing(String number) throws Exception {
        long rang = SystemClock.elapsedRealtime();
        Line line = new Line(number, null);
        try {
            while (line.allowed == 0 && ringing() && SystemClock.elapsedRealtime() - rang < 8000) Thread.sleep(20);
            if (line.allowed != 1) { say("left alone: " + line.why); return; }
            while (ringing() && SystemClock.elapsedRealtime() - rang < RING_MS) Thread.sleep(20);
            if (!ringing()) { say("taken or ended before the app picked up"); return; }
            telecom.acceptRingingCall();
            for (int i = 0; i < 250 && !inCall(); i++) { if (state() == TelephonyManager.CALL_STATE_IDLE) return; Thread.sleep(20); }
            if (!inCall()) { say("could not pick up"); return; }
            talk(line);
        } finally { line.close(); }
    }

    /** From here on this helper owns the call, and ends it when Dotline is finished. */
    private static void talk(Line line) throws Exception {
        long start = SystemClock.elapsedRealtime(); boolean muted = mic(false);
        AudioRecord ears = null; AudioTrack mouth = null; Guard guard = new Guard();
        try {
            if (!muted) throw new IOException("The microphone could not be muted");
            ears = ears(); mouth = mouth(); AudioTrack m = mouth;
            ears.startRecording(); mouth.play();
            Thread speaker = new Thread(() -> speak(line, m), "speaker");
            speaker.setDaemon(true); speaker.setPriority(Thread.MAX_PRIORITY); speaker.start();
            spoke = SystemClock.elapsedRealtime();
            line.send('G', new byte[0], 0);
            byte[] both = new byte[FRAME * 2], leaving = new byte[FRAME], caller = new byte[FRAME]; long again = 0, quiet = 0;
            while (inCall() && !line.over) {
                int n = ears.read(both, 0, both.length) / 2; if (n <= 0) break;
                Guard.split(both, n * 2, leaving, caller);
                long now = SystemClock.elapsedRealtime();
                int room = guard.heard(leaving, n, now, spoke);
                if (now > again || room == Guard.MUTE_AGAIN) { mic(false); again = now + (now - start < 3000 ? 100 : 1000); }
                if (room == Guard.OPEN) { say("the microphone is open, so the call ends"); line.send('M', new byte[0], 0); Thread.sleep(100); break; }
                if (!line.finished) line.send('A', caller, n);
                else if (line.queue.size() > 0) quiet = now;
                else if (now - quiet > 700) break;   // the last words are out
            }
        } finally {
            line.close();
            if (state() != TelephonyManager.CALL_STATE_IDLE) telecom.endCall();
            while (state() != TelephonyManager.CALL_STATE_IDLE) { mic(false); Thread.sleep(100); }   // never open while anyone is still on the line
            for (int i = 0; i < 100 && inCall(); i++) Thread.sleep(20);
            mic(true);   // the next call is an ordinary one
            if (ears != null) ears.release();
            if (mouth != null) { say("sent into the call: " + (mouth.getRoutedDevice() != null && mouth.getRoutedDevice().getType() == AudioDeviceInfo.TYPE_TELEPHONY) + ", gaps " + mouth.getUnderrunCount()); mouth.release(); }
            say("call ended after " + (SystemClock.elapsedRealtime() - start) / 1000 + " s, microphone muted: " + muted + ", room heard: " + guard.total() * FRAME_MS + " ms");
        }
    }

    /** Silence is sent too: a steady stream avoids clicks and lost first words. */
    private static void speak(Line line, AudioTrack mouth) {
        byte[] in = new byte[960], out = new byte[in.length * 4]; int last = 0;
        while (inCall()) {
            int n = line.queue.take(in); if (n > 0) spoke = SystemClock.elapsedRealtime(); Arrays.fill(in, n, in.length, (byte) 0);
            for (int i = 0; i < in.length / 2; i++) {
                int x = (short) (in[2 * i] & 255 | in[2 * i + 1] << 8), mid = (last + x) / 2; last = x;
                for (int c = 0; c < 2; c++) { int o = i * 8 + c * 2; out[o] = (byte) mid; out[o + 1] = (byte) (mid >> 8); out[o + 4] = (byte) x; out[o + 5] = (byte) (x >> 8); }
            }
            if (mouth.write(out, 0, out.length) < 0) return;
        }
    }

    /** Asks Dotline for the message a caller hears when Gemini cannot be reached. */
    private static void fail() throws Exception {
        long start = SystemClock.elapsedRealtime(); Line line = new Line("", "fail");
        while (!line.finished && !line.over && SystemClock.elapsedRealtime() - start < 15000) Thread.sleep(20);
        byte[] b = new byte[line.queue.size()]; line.queue.take(b);
        say(String.format(Locale.US, "message after %.1f s, %.1f s long, loudness %.0f dB, finished: %s", (SystemClock.elapsedRealtime() - start) / 1000.0, b.length / 48000.0, Guard.loud(b, 0, b.length), line.finished));
        line.close();
    }

    private static void test(String[] files) throws Exception {
        long start = SystemClock.elapsedRealtime(); Line line = new Line("", "talk"); line.send('G', new byte[0], 0); byte[] quiet = new byte[FRAME];
        try {
            while (!line.ready && !line.over) Thread.sleep(20);
            if (line.over) return;
            say(String.format(Locale.US, "ready after %.1f s", (SystemClock.elapsedRealtime() - start) / 1000.0));
            settle(line, quiet, 6000);
            for (int f = 1; f < files.length && !line.over; f++) {
                byte[] w = Files.readAllBytes(Paths.get(files[f])); int from = 44, end = w.length;
                for (int i = 12; i + 8 < w.length; ) { int n = w[i + 4] & 255 | (w[i + 5] & 255) << 8 | (w[i + 6] & 255) << 16 | w[i + 7] << 24; if (w[i] == 'd' && w[i + 1] == 'a') { from = i + 8; break; } i += 8 + n + (n & 1); }
                while (end - FRAME > from && Guard.loud(w, end - FRAME, FRAME) < -50) end -= FRAME;   // the wait counts from the last spoken sound
                long next = SystemClock.elapsedRealtime();
                for (int i = from; i < end; i += FRAME) { byte[] b = new byte[FRAME]; System.arraycopy(w, i, b, 0, Math.min(FRAME, end - i)); line.send('A', b, FRAME); next += FRAME_MS; SystemClock.sleep(Math.max(0, next - SystemClock.elapsedRealtime())); }
                long spoke = SystemClock.elapsedRealtime(); line.firstSound = 0; line.soundMs = 0;
                settle(line, quiet, 15000);
                Line.flush(line.caller, "Caller"); Line.flush(line.ai, "AI");
                say(line.firstSound == 0 ? "  (no reply in 15 s)" : String.format(Locale.US, "  (first sound after %.1f s, reply lasts %.1f s)", (line.firstSound - spoke) / 1000.0, line.soundMs / 1000.0));
            }
        } finally { line.close(); }
    }

    /** Sends silence, as a listening caller would, until the reply has finished. */
    private static void settle(Line line, byte[] quiet, long patience) throws Exception {
        long begin = SystemClock.elapsedRealtime(), next = begin;
        while (!line.over) {
            line.send('A', quiet, FRAME); next += FRAME_MS; SystemClock.sleep(Math.max(0, next - SystemClock.elapsedRealtime()));
            long now = SystemClock.elapsedRealtime();
            if (line.firstSound == 0 ? now - begin > patience : now - line.lastSound > 5000) break;   // the longest pause while a tool is looking something up
        }
        line.queue.clear();
    }

    private static Throwable root(Throwable e) { while (e.getCause() != null) e = e.getCause(); return e; }
    private static void say(String s) { System.out.println(s); System.out.flush(); }

    public static void main(String[] a) {
        Looper.prepareMainLooper();
        try {
            Constructor<AudioManager> k = AudioManager.class.getDeclaredConstructor(Context.class); k.setAccessible(true);
            Context c = context = context();
            audio = k.newInstance(c);
            Constructor<TelecomManager> t = TelecomManager.class.getDeclaredConstructor(Context.class); t.setAccessible(true);
            telecom = t.newInstance(c);
            Constructor<TelephonyManager> p = TelephonyManager.class.getDeclaredConstructor(Context.class); p.setAccessible(true);
            phone = p.newInstance(c);
            if (a.length == 1 && a[0].equals("serve")) serve(c);
        } catch (Throwable e) { say("FAILED to start: " + root(e)); System.exit(1); }
        if (a.length != 1 || !a[0].equals("serve")) new Thread(() -> {
            int code = 0;
            try {
                if (a.length > 1 && a[0].equals("test")) test(a);
                else if (a.length == 1 && a[0].equals("fail")) fail();
                else if (a.length == 1 && a[0].equals("free")) say(inCall() ? "A call is still on. Run this again when it is over." : "microphone on: " + mic(true));
                else say("Use: serve | test FILE.wav ... | fail | free");
            } catch (Throwable e) { say("FAILED: " + root(e)); code = 1; }
            System.exit(code);
        }).start();
        Looper.loop();
    }
}
