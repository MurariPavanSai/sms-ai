package com.murari.smsai;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.json.JSONArray;
import org.json.JSONObject;

/** A pretend internet, a pretend phone and its storage, plus small helpers for the tests. */
class Fake implements Http, Brain.Store, Phone {
    static {   // a failed check ends the run at once, instead of waiting for idle threads
        Thread.currentThread().setUncaughtExceptionHandler((t, e) -> { e.printStackTrace(); System.exit(1); });
    }
    static final class Call {
        final String url; final Map<String, String> headers; final JSONObject body;
        Call(String url, Map<String, String> headers, JSONObject body) { this.url = url; this.headers = headers; this.body = body; }
        String model() { return body.optString("model"); }
        /** Everything the model was sent, except the system prompt and the tool list. */
        String input() { return String.valueOf(body.opt(body.has("messages") ? "messages" : "input")); }
        boolean mayUseTools() { JSONObject g = body.optJSONObject("generation_config"); return body.has("tools") && (g == null || !"none".equals(g.optString("tool_choice"))); }
    }
    interface Server { Http.Response answer(Call c) throws IOException; }

    final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
    final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    final Map<String, String> known = new HashMap<>();
    final Server server;
    String state = "";
    Fake(Server server) { this.server = server; }

    public Http.Response post(String url, Map<String, String> h, String json, long ms) throws IOException { return handle(new Call(url, h, new JSONObject(json))); }
    public Http.Response get(String url, long ms) throws IOException { return handle(new Call(url, new HashMap<>(), new JSONObject())); }
    private Http.Response handle(Call c) throws IOException { calls.add(c); return server.answer(c); }
    public String load() { return state; }
    public void save(String s) { state = s; }
    public void note(String m) { notes.add(m); }
    public synchronized String recall(String n) { return known.getOrDefault(n, ""); }
    public synchronized void remember(String n, String v) { known.put(n, v); }

    // --- the phone, with everything switched off
    final java.util.Set<Phone.Part> on = java.util.EnumSet.noneOf(Phone.Part.class);
    final List<Phone.Contact> contacts = new ArrayList<>();
    final List<Phone.Event> events = new ArrayList<>();
    final List<Phone.Missed> missed = new ArrayList<>();
    final List<String> asked = new ArrayList<>();
    long wake = -1;
    public boolean on(Phone.Part p) { return on.contains(p); }
    public List<Phone.Contact> contacts(String name) { asked.add("contacts " + name); return contacts; }
    public List<Phone.Event> events(long from, long to) { asked.add("events " + from + " " + to); return events; }
    public List<Phone.Missed> missedCalls(long since) { asked.add("calls " + since); return missed; }
    public String status() { asked.add("status"); return "Battery 80%"; }
    public void wakeAt(long t) { wake = t; }
    final Map<String, String> files = Collections.synchronizedMap(new java.util.LinkedHashMap<>());
    public void saveFile(String name, String text) { files.put(name, text); }
    public String readFile(String name) { return files.getOrDefault(name, ""); }
    public void deleteFile(String name) { files.remove(name); }
    final List<Phone.Notice> notices = new ArrayList<>();
    final List<String> did = new ArrayList<>();   // everything that reached the outside world
    String refusal; RuntimeException crash;
    private String act(String what) { if (crash != null) throw crash; if (refusal == null) did.add(what); return refusal; }
    public List<Phone.Notice> notices() throws Tool.Problem { asked.add("notices"); return notices; }
    public String sendSms(String number, String text) { return act("sms " + number + " " + text); }
    public String reply(String key, String title, String text) { return act("reply " + key + " " + title + " " + text); }
    public void addEvent(String title, String place, long begin, long end, boolean allDay) { act("event " + title + "/" + place + "/" + begin + "/" + end + "/" + allDay); }

    Brain brain(String tavily, String claude) { return new Brain(this, this, this, "k\n1 ", tavily, claude, "Lisbon, Portugal"); }
    int count(Predicate<Call> p) { int n = 0; synchronized (calls) { for (Call c : calls) if (p.test(c)) n++; } return n; }
    Call last(Predicate<Call> p) { Call r = null; synchronized (calls) { for (Call c : calls) if (p.test(c)) r = c; } return r; }

    // --- answers
    static boolean ai(Call c) { return c.url.contains("generativelanguage") && !google(c); }
    static boolean google(Call c) { return c.body.optJSONArray("tools") != null && c.body.getJSONArray("tools").toString().contains("\"google_"); }
    static boolean maps(Call c) { return google(c) && c.body.getJSONArray("tools").toString().contains("google_maps"); }
    static boolean tavily(Call c) { return c.url.contains("tavily"); }
    /** True once the model has been given a tool result. */
    static boolean hasResult(Call c) { return c.input().contains("function_result") || c.input().contains("tool_result"); }

    static Http.Response ok(String body) { return new Http.Response(200, body); }
    static JSONObject textStep(String t) { return new JSONObject().put("type", "model_output").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", t))); }
    static JSONObject callStep(String id, String name, String... args) {
        JSONObject a = new JSONObject();
        for (int i = 0; i < args.length; i += 2) a.put(args[i], args[i + 1]);
        return new JSONObject().put("type", "function_call").put("id", id).put("name", name).put("arguments", a).put("signature", "sig-" + id);
    }
    static Http.Response steps(JSONObject... s) {
        JSONArray a = new JSONArray().put(new JSONObject().put("type", "thought").put("signature", "sig-thought"));
        for (JSONObject x : s) a.put(x);
        return ok(new JSONObject().put("steps", a).toString());
    }
    static Http.Response say(String t) { return steps(textStep(t)); }
    static Http.Response use(String name, String... args) { return steps(callStep("c-" + name, name, args)); }
    static Http.Response pages(String... urlAndText) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < urlAndText.length; i += 2) a.put(new JSONObject().put("title", "T" + i / 2).put("url", urlAndText[i]).put("content", urlAndText[i + 1]));
        return ok(new JSONObject().put("results", a).toString());
    }
    static Http.Response noPlan() { return new Http.Response(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\",\"message\":\"Quota exceeded, limit: 0\"}}"); }
    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    // --- checks
    static int passed = 0;
    static synchronized void check(boolean c, String what) { if (!c) throw new AssertionError(what); passed++; }
    static void same(Object got, Object want) { check(Objects.equals(got, want), "got <" + got + "> want <" + want + ">"); }
    static void has(String text, String part) { check(text != null && text.contains(part), "<" + part + "> not in <" + text + ">"); }
    static void lacks(String text, String part) { check(text != null && !text.contains(part), "<" + part + "> should not be in <" + text + ">"); }
    static void done(String name) { System.out.println(name + ": " + passed + " checks passed"); System.exit(0); }
}
