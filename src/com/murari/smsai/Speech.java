package com.murari.smsai;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The phone's own voice, for the few sentences the app has to say when Gemini cannot. */
final class Speech {
    private Speech() { }

    static byte[] say(Context c, String text) throws Exception {
        File file = File.createTempFile("say", ".wav", c.getCacheDir());
        CountDownLatch started = new CountDownLatch(1), done = new CountDownLatch(1);
        boolean[] ok = new boolean[2];
        TextToSpeech voice = new TextToSpeech(c.getApplicationContext(), status -> { ok[0] = status == TextToSpeech.SUCCESS; started.countDown(); });
        try {
            if (!started.await(5, TimeUnit.SECONDS) || !ok[0]) throw new IOException("The phone has no voice");
            Locale local = new Locale("en", Locale.getDefault().getCountry());   // the sentences are in English
            voice.setLanguage(voice.isLanguageAvailable(local) >= TextToSpeech.LANG_AVAILABLE ? local : Locale.US);
            voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { ok[1] = true; done.countDown(); }
                @Override public void onError(String id) { done.countDown(); }
            });
            if (voice.synthesizeToFile(text, null, file, "say") != TextToSpeech.SUCCESS || !done.await(8, TimeUnit.SECONDS) || !ok[1]) throw new IOException("The phone's voice did not answer");
            return Sound.to24k(Files.readAllBytes(file.toPath()));
        } finally {
            voice.shutdown();
            file.delete();
        }
    }
}
