package com.murari.smsai;

import org.json.JSONArray;
import org.json.JSONObject;

/** Google Search or Google Maps through Gemini, for keys that allow it. Remembers which models may use it. */
final class Google {
    /** Cheapest first. On the free tier Google only offers these on 2.5 Flash-Lite, and not to new users. The newer ones need billing. */
    static final String[] MODELS = {"gemini-2.5-flash-lite", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite"};
    private static final long HOUR = 3600_000L, DAY = 24 * HOUR, WEEK = 7 * DAY, ASK_MS = 10_000;
    private static final Object LOCK = new Object();

    private final Http http; private final Brain.Store store;
    private final String key, type, memory, instructions;

    static Google search(Http http, Brain.Store store, String key, String now) {
        return new Google(http, store, key, "google_search", "google", "Now: " + now + ". Search Google for the user's query, then report what the results say in up to 200 words of plain text. "
                + "Give exact names, numbers and dates. Say when each fact was reported if you can. If sources disagree, give the newest and most official first. Report only what the results say.");
    }
    static Google maps(Http http, Brain.Store store, String key, String now, String city) {
        return new Google(http, store, key, "google_maps", "maps", "Now: " + now + ". " + (city.isEmpty() ? "" : "The user is in " + city + ". ") + "Use Google Maps to answer, in up to 200 words of plain English text. "
                + "Give exact names, areas, ratings, opening hours, distances and travel times where Google Maps has them. Report only what Google Maps says.");
    }
    private Google(Http http, Brain.Store store, String key, String type, String memory, String instructions) {
        this.http = http; this.store = store; this.key = key; this.type = type; this.memory = memory; this.instructions = instructions;
    }

    /** The answer, or null if no model can give one now. Keeps `reserveMs` free for another source. */
    Tool.Out ask(String query, long deadline, long reserveMs) throws Exception {
        for (String model : MODELS) {
            if (key.isEmpty() || refused(model)) continue;
            long ms = Math.min(ASK_MS, Tool.left(deadline) - reserveMs);
            if (ms < 1000) return null;
            try {
                return new Tool.Out(one(model, query, ms), (type.equals("google_maps") ? "Google Maps (" : "Google (") + model + ")");
            } catch (Brain.ApiException e) {
                if (refused(model)) continue;
                store.note(type + " failed: " + e.getMessage());
                return null;
            } catch (java.io.IOException e) {
                store.note(type + " failed: " + e.getMessage());
                return null;
            }
        }
        return null;
    }

    /** Asks one model. Remembers whether the key allows it. */
    String one(String model, String query, long ms) throws Exception {
        JSONObject body = new JSONObject().put("model", model).put("store", false).put("system_instruction", instructions)
                .put("input", new JSONArray().put(Gemini.userInput(query)))
                .put("tools", new JSONArray().put(new JSONObject().put("type", type)));
        JSONObject reply;
        try {
            reply = Agent.timed(() -> Gemini.post(http, key, model, body, ms), ms);
        } catch (Brain.ApiException e) {
            // Google gives the same 429 for "not on your plan" and "used up for now". If it never worked, assume the first.
            if (e.code == 400 || e.code == 403 || e.code == 404) remember(model, false, WEEK);
            else if (e.code == 429) remember(model, false, worked(model) ? HOUR : DAY);
            throw e;
        }
        String text = Gemini.text(reply);
        boolean looked = false;
        JSONArray steps = reply.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) looked |= steps.optJSONObject(i) != null && steps.optJSONObject(i).optString("type").startsWith(type);
        // Without a look-up it would be answering from memory, which is what this exists to avoid.
        if (!looked || text.isEmpty()) throw new Brain.ApiException(model, 200, looked ? "empty answer" : "answered without looking anything up");
        remember(model, true, WEEK);
        return Brain.shorten(text, 3000);
    }

    /** {"model": {"ok": true, "worked": true, "until": time}} */
    private JSONObject known() {
        try { return new JSONObject(store.recall(memory)); } catch (org.json.JSONException e) { return new JSONObject(); }
    }
    private boolean refused(String model) {
        JSONObject m = known().optJSONObject(model);
        return m != null && !m.optBoolean("ok") && System.currentTimeMillis() < m.optLong("until");
    }
    private boolean worked(String model) { JSONObject m = known().optJSONObject(model); return m != null && m.optBoolean("worked"); }
    private void remember(String model, boolean ok, long ms) throws Exception {
        synchronized (LOCK) {
            store.remember(memory, known().put(model, new JSONObject().put("ok", ok).put("worked", ok || worked(model)).put("until", System.currentTimeMillis() + ms)).toString());
        }
    }
    /** For a new key, which may allow different models. */
    static void forget(Brain.Store store) { store.remember("google", ""); store.remember("maps", ""); }
}
