package com.murari.smsai;

import java.io.IOException;

/** Turns a WAV file into the 24 kHz, 16-bit mono sound that is spoken into a call. */
final class Sound {
    private Sound() { }

    static byte[] to24k(byte[] wav) throws IOException {
        if (wav.length < 12 || number(wav, 0, 4) != 0x46464952 || number(wav, 8, 4) != 0x45564157) throw new IOException("Not a WAV file");
        int channels = 0, rate = 0;
        for (int i = 12; i + 8 <= wav.length; ) {
            int id = number(wav, i, 4), n = number(wav, i + 4, 4), from = i + 8;
            if (n < 0 || n > wav.length - from) n = wav.length - from;   // some voice engines leave the length open
            if (id == 0x20746d66 && n >= 16) {   // "fmt "
                channels = number(wav, from + 2, 2); rate = number(wav, from + 4, 4);
                if (number(wav, from, 2) != 1 || number(wav, from + 14, 2) != 16 || channels < 1 || channels > 2 || rate < 8000 || rate > 48000) throw new IOException("Unusual sound format");
            } else if (id == 0x61746164) {   // "data"
                if (rate == 0) throw new IOException("Not a WAV file");
                return resample(wav, from, n / (2 * channels), channels, rate);
            }
            i = from + n + (n & 1);
        }
        throw new IOException("No sound in the file");
    }

    private static byte[] resample(byte[] b, int from, int frames, int channels, int rate) {
        int n = (int) ((long) frames * 24000 / rate);
        byte[] out = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            double at = (double) i * rate / 24000;
            int k = (int) at, next = Math.min(k + 1, frames - 1);
            double x = sample(b, from, k, channels), y = sample(b, from, next, channels), v = x + (y - x) * (at - k);
            out[2 * i] = (byte) (int) v; out[2 * i + 1] = (byte) ((int) v >> 8);
        }
        return out;
    }

    private static int sample(byte[] b, int from, int frame, int channels) { return (short) number(b, from + frame * 2 * channels, 2); }
    private static int number(byte[] b, int at, int bytes) { int v = 0; for (int i = 0; i < bytes; i++) v |= (b[at + i] & 255) << 8 * i; return v; }
}
