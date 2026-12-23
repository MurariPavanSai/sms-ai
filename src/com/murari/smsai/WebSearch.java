package com.murari.smsai;

import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** Google Search through Gemini if the key allows it, otherwise Tavily. */
final class WebSearch extends Tool {
    private final Http http; private final Links links; private final Google google; private final String tavilyKey;

    WebSearch(Http http, Links links, Google google, String tavilyKey) {
        super("web_search", "Searches the web and returns facts from current pages. Use it for anything that can change or that you might not know: any film, show, book, "
                + "person, company, product, place or event, and reviews, news, prices, scores, schedules, laws and people in office. When in doubt, search. Not for maths, constants such as pi, definitions or translations.", 1,
                "query", "A complete search query in good English. Fix typos, use the most likely current meaning, include names from the conversation, and add the year or place when it helps. For reviews, ask for the Rotten Tomatoes and IMDb score.",
                "recent", "How new the pages must be: day, week, month, year or any. Leave out for any.");
        this.http = http; this.links = links; this.google = google; this.tavilyKey = tavilyKey;
    }

    @Override Out run(JSONObject args, long deadline) throws Exception {
        String query = Brain.shorten(need(args, "query"), 300), recent = args.optString("recent", "").trim().toLowerCase(java.util.Locale.ROOT);
        Out found = google.ask(query, deadline, tavilyKey.isEmpty() ? 0 : 4000);
        if (found != null) return found;
        if (tavilyKey.isEmpty()) throw new Problem("Web search is not available.");
        return new Out(tavily(query, recent.matches("day|week|month|year") ? recent : null, deadline), "Tavily");
    }

    private String tavily(String query, String recent, long deadline) throws Exception {
        JSONArray found = tavilyOnce(query, recent, deadline);
        if (recent != null && found.length() < 2) found = tavilyOnce(query, null, deadline);   // too strict: search all dates
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < found.length(); i++) {
            JSONObject o = found.getJSONObject(i);
            String date = o.optString("published_date", ""), url = o.optString("url");
            links.allow(url);
            b.append(i + 1).append(". ").append(o.optString("title")).append(date.isEmpty() || "null".equals(date) ? "" : " (" + date + ")").append(": ")
                    .append(Brain.shorten(o.optString("content"), 800)).append(" [").append(url).append("]\n");
        }
        if (b.length() == 0) throw new Problem("No results. Try other words.");
        return b.toString();
    }

    private JSONArray tavilyOnce(String query, String recent, long deadline) throws Exception {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + tavilyKey);
        JSONObject body = new JSONObject().put("query", query).put("search_depth", "basic").put("max_results", 6);
        if (recent != null) body.put("time_range", recent);
        Http.Response r = http.post("https://api.tavily.com/search", h, body.toString(), left(deadline));
        if (r.code != 200) throw new Problem("Web search failed with code " + r.code + (r.code == 401 ? ": the Tavily key was refused" : ""));
        JSONArray found = new JSONObject(r.body).optJSONArray("results");
        return found == null ? new JSONArray() : found;
    }
}
