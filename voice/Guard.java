package com.murari.smsai;

/**
 * Decides whether this phone's microphone is open during a voice call, from the sound that leaves the phone.
 * While the AI is silent that has to be nothing at all. If the room can be heard, a phone ignores the mute, or an
 * update broke it, and the call must end. Part of the helper, but without Android in it, so it can be tested.
 */
public final class Guard {
    public static final int FINE = 0, MUTE_AGAIN = 1, OPEN = 2;
    static final int AFTER_AI_MS = 800, FORGET_MS = 3000, WARN = 3, END = 12;   // 12 pieces of 40 ms: half a second of the room
    static final double SILENCE_DB = -60;
    private int leaks, total; private long last;

    /** One 40 ms piece of leaving sound, and when the AI was last speaking. */
    public int heard(byte[] leaving, int n, long now, long aiSpoke) {
        if (now - last > FORGET_MS) leaks = 0;   // a single click is not a room
        if (now - aiSpoke < AFTER_AI_MS || loud(leaving, 0, n) < SILENCE_DB) return FINE;
        last = now; total++;
        return ++leaks >= END ? OPEN : leaks >= WARN ? MUTE_AGAIN : FINE;
    }

    /** How many pieces should have been silent but were not. */
    public int total() { return total; }

    /** A stereo recording of a call has the sound that leaves this phone on the left and the caller on the right. */
    public static void split(byte[] both, int n, byte[] leaving, byte[] caller) {
        for (int i = 0; i + 3 < n; i += 4) {
            leaving[i / 2] = both[i]; leaving[i / 2 + 1] = both[i + 1];
            caller[i / 2] = both[i + 2]; caller[i / 2 + 1] = both[i + 3];
        }
    }

    /** Loudness of 16-bit sound. 0 is the loudest possible, -90 is silence. */
    public static double loud(byte[] b, int from, int n) {
        double e = 0;
        for (int i = 0; i + 1 < n; i += 2) { double x = (short) (b[from + i] & 255 | b[from + i + 1] << 8); e += x * x; }
        return 20 * Math.log10(Math.max(1, Math.sqrt(e / Math.max(1, n / 2))) / 32768);
    }

    /** Notices a helper that hangs: still busy although the line is free, or not told what the phone is doing. A short moment of either is normal. */
    public static final class Watch {
        public static final int EVERY_MS = 5000, TIMES = 4;
        private int bad;
        public boolean stuck(boolean free, boolean busy, boolean informed) { bad = free && busy || !informed ? bad + 1 : 0; return bad >= TIMES; }
    }
}
