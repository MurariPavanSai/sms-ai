package com.murari.smsai;

import java.util.Arrays;

import static com.murari.smsai.Fake.check;
import static com.murari.smsai.Fake.same;

/** The safeguard that ends a voice call when the room can be heard. */
public final class GuardTest {
    static byte[] tone(int height) { byte[] b = new byte[1280]; for (int i = 0; i < 640; i++) { int v = i % 2 == 0 ? height : -height; b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); } return b; }

    /** Plays the pieces 40 ms apart and tells after how many the call ends, or -1. */
    static int ends(int height, int pieces, int everyMs, long aiSpoke) {
        Guard g = new Guard(); byte[] b = tone(height);
        for (int i = 0; i < pieces; i++) if (g.heard(b, b.length, 100_000 + (long) i * everyMs, aiSpoke) == Guard.OPEN) return i + 1;
        return -1;
    }

    public static void main(String[] a) {
        same(Math.round(Guard.loud(tone(32767), 0, 1280)), 0L); same(Math.round(Guard.loud(tone(328), 0, 1280)), -40L); same(Math.round(Guard.loud(tone(0), 0, 1280)), -90L);
        same(Math.round(Guard.loud(new byte[0], 0, 0)), -90L);

        same(ends(0, 5000, 40, 0), -1);        // muted: silent for minutes
        same(ends(20, 5000, 40, 0), -1);       // -64 dB: the line's own noise
        same(ends(400, 5000, 40, 0), 12);      // a quiet room is already too much
        same(ends(5000, 5000, 40, 0), 12);
        same(ends(5000, 5000, 1000, 0), 12);   // the room in short bursts
        same(ends(5000, 5000, 3100, 0), -1);   // a click now and then
        same(ends(5000, 19, 40, 100_000), -1); // the AI's own voice, and its last echo
        same(ends(5000, 5000, 40, 100_000), 32);   // 20 pieces of grace, then 12

        Guard g = new Guard(); byte[] loud = tone(5000), quiet = tone(0); StringBuilder all = new StringBuilder();
        for (int i = 0; i < 14; i++) all.append(g.heard(i < 2 ? quiet : loud, 1280, 100_000 + i * 40, 0));
        same(all.toString(), "00001111111112"); same(g.total(), 12);   // it is muted again before the call is given up

        // the AI speaks all the time, with the room open: found in the pauses
        g = new Guard(); int result = 0; long now = 100_000, spoke = 0;
        for (int turn = 0; turn < 3 && result != Guard.OPEN; turn++) {
            for (int i = 0; i < 25; i++, now += 40) { spoke = now; same(g.heard(loud, 1280, now, spoke), Guard.FINE); }
            for (int i = 0; i < 40 && result != Guard.OPEN; i++, now += 40) result = g.heard(loud, 1280, now, spoke);
        }
        same(result, Guard.OPEN);

        byte[] both = {1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 9}, left = new byte[4], right = new byte[4];
        Guard.split(both, 8, left, right);
        same(Arrays.toString(left), "[1, 2, 5, 6]"); same(Arrays.toString(right), "[3, 4, 7, 8]");
        // a helper that hangs is replaced, one that works is left alone
        Guard.Watch w = new Guard.Watch(); for (int i = 0; i < 200; i++) check(!w.stuck(true, false, true), "waiting"); for (int i = 0; i < 200; i++) check(!w.stuck(false, true, true), "a long call");
        for (int i = 1; i <= 4; i++) check(w.stuck(true, true, true) == (i == 4), "busy without a call, " + i);
        w = new Guard.Watch(); for (int i = 1; i <= 4; i++) check(w.stuck(i % 2 == 0, false, false) == (i == 4), "deaf, " + i);
        w = new Guard.Watch(); for (int i = 0; i < 50; i++) check(!w.stuck(true, i % 4 != 3, true), "short moments");
        Fake.done("GuardTest");
    }
}
