package com.murari.smsai;

import static com.murari.smsai.Fake.*;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Commands, memory, SMS length and error replies. */
public class BrainTest {
    public static void main(String[] args) {
        Fake f; Brain b;

        // formatting, key clean-up, raw text
        f = new Fake(c -> say("**Chennai**: 29\u00B0C, \u20B950 \u201Cok\u201D \uD83D\uDE42")); b = f.brain("t", "");
        same(b.reply("weather today?"), "Chennai: 29 deg C, Rs 50 \"ok\"");
        same(f.calls.get(0).headers.get("x-goog-api-key"), "k1");
        same(f.calls.size(), 1);   // no separate "should I search?" call any more
        b.reply("and tomorrow?"); has(f.last(Fake::ai).input(), "weather today?");
        f = new Fake(c -> say("ok")); b = f.brain("t", ""); b.reply("what is \"a\\b\"\n50% & c?");
        check(f.last(Fake::ai).body.getJSONArray("input").getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text").endsWith("what is \"a\\b\"\n50% & c?"), "raw text");
        same(f.last(Fake::ai).body.getBoolean("store"), false);   // Google is asked not to keep the conversation

        // long answers are split, and M continues without asking the AI
        StringBuilder w = new StringBuilder(); for (int i = 0; i < 120; i++) w.append(i == 0 ? "" : " ").append("word").append(i);
        String longText = w.toString();
        f = new Fake(c -> say(longText)); b = f.brain("t", "");
        List<String> parts = new ArrayList<>(); parts.add(b.reply("q")); int before = f.calls.size();
        while (parts.get(parts.size() - 1).endsWith("(M=more)")) parts.add(b.reply("m"));
        same(f.calls.size(), before);
        StringBuilder joined = new StringBuilder();
        for (String s : parts) { check(s.length() <= 300, "length"); joined.append(joined.length() == 0 ? "" : " ").append(s.replace(" (M=more)", "")); }
        same(joined.toString(), longText);
        b.reply("More"); check(f.calls.size() > before, "more asks the AI once nothing is left");
        f = new Fake(c -> say("\u0BB5\u0BA3\u0B95\u0BCD\u0B95\u0BAE\u0BCD ".repeat(60))); check(f.brain("t", "").reply("hi").length() <= 130, "Tamil length");
        same(new Fake(c -> say("x")).brain("t", "").reply("m"), "Nothing to continue. Ask me a question first.");

        // N forgets, and at most 4 turns are kept
        f = new Fake(c -> say("a")); b = f.brain("", ""); b.reply("q"); same(b.reply("NEW"), "OK, fresh start. Ask me anything."); b.reply("z");
        lacks(f.last(Fake::ai).input(), "Conversation"); for (int i = 0; i < 9; i++) b.reply("q" + i);
        same(new JSONObject(f.state).getJSONArray("turns").length(), 4);

        // + and ++
        f = new Fake(c -> say(c.model())); b = f.brain("t", "");
        same(b.reply("+ explain x"), "gemini-4-hydrogen"); same(b.reply("+91 which country"), "gemini-3.5-flash-lite"); has(b.reply("++ hi"), "not set up");
        f = new Fake(c -> c.url.contains("anthropic") ? Fake.ok("{\"content\":[{\"type\":\"thinking\",\"thinking\":\"\"},{\"type\":\"text\",\"text\":\"from claude\"}]}") : say("x"));
        same(f.brain("", "c").reply("++ hi"), "from claude");

        // problems always give a useful reply
        f = new Fake(c -> new Http.Response(429, "quota")); has(f.brain("t", "").reply("q"), "limit");
        f = new Fake(c -> new Http.Response(403, "no")); has(f.brain("", "").reply("q"), "key"); same(f.calls.size(), 1);
        f = new Fake(c -> new Http.Response(400, "{\"error\":{\"message\":\"API key not valid. Please pass a valid API key.\"}}")); has(f.brain("", "").reply("q"), "key"); same(f.calls.size(), 1);
        f = new Fake(c -> new Http.Response(500, "x")); b = f.brain("", ""); b.patienceMs = 50; has(b.reply("q"), "again"); same(f.calls.size(), 6);   // each model twice
        f = new Fake(c -> Fake.ok("not json")); has(f.brain("", "").reply("q"), "again");
        f = new Fake(c -> { throw new java.net.UnknownHostException("h"); }); has(f.brain("", "").reply("q"), "internet");
        f = new Fake(c -> { throw new java.net.SocketTimeoutException("Read timed out"); }); b = f.brain("", ""); b.patienceMs = 50; has(b.reply("q"), "too long");
        Fake none = new Fake(c -> say("a"));
        has(new Brain(none, none, none, "", "", "", "").reply("q"), "No Gemini key"); same(new Brain(none, none, none, "", "", "", "").reply("  "), "Empty message. Text me any question.");

        // the log shows the time, the steps and the model, and never the key
        f = new Fake(c -> say("a")); f.brain("", "").reply("q"); has(f.notes.toString(), "Took 0.0s (AI 0.0s), gemini-3.5-flash-lite, 1 chars"); lacks(f.notes.toString(), "k1");

        // the key test records which models may search
        f = new Fake(c -> google(c) ? (c.model().equals("gemini-2.5-flash-lite") ? steps(new JSONObject().put("type", "google_search_call"), textStep("news")) : noPlan())
                : c.model().equals("gemini-helium") ? new Http.Response(404, "gone") : say("OK"));
        f.brain("", "").testKey();
        String log = f.notes.toString();
        has(log, "Test gemini-3.5-flash-lite: works"); has(log, "Test gemini-helium: no"); has(log, "Google Search with gemini-2.5-flash-lite: works"); has(log, "Google Search with gemini-3.5-flash-lite: no: gemini-3.5-flash-lite 429"); has(log, "Google Maps with gemini-3.5-flash-lite: no");
        check(new JSONObject(f.recall("google")).getJSONObject("gemini-2.5-flash-lite").getBoolean("ok") && !new JSONObject(f.recall("google")).getJSONObject("gemini-3.5-flash-lite").getBoolean("ok"), "remembered");

        // only the saved number counts
        check(Brain.sameNumber("+91 98765-43210", "098765 43210"), "same"); check(!Brain.sameNumber("+919876543211", "9876543210"), "different");
        check(!Brain.sameNumber("VM-HDFCBK", "9876543210"), "bank"); check(!Brain.sameNumber("", "") && !Brain.sameNumber(null, "9876543210"), "empty");
        done("BrainTest");
    }
}
