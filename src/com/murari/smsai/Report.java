package com.murari.smsai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/** Finished researches: as chapters for SMS, as a text to share, and as a page that shows the whole work. */
final class Report {
    static final int KEEP = 30;
    private static final String MEMORY = "reports";
    private static final Pattern FACT = Pattern.compile("[\\[(]\\s*(F\\s?\\d+(?:\\s*[,;]\\s*F?\\s?\\d+)*)\\s*[\\])]");

    /** From a finished story. sms: the first is the answer, then one for each chapter. */
    static JSONObject make(JSONObject s, String when) throws Exception {
        JSONObject story = s.getJSONObject("story"), frame = s.getJSONObject("frame"), web = s.getJSONObject("web");
        JSONArray chapters = story.getJSONArray("chapters"), sms = new JSONArray();
        Map<Integer, Integer> cited = new LinkedHashMap<>();   // number of a source in the research -> its number in the report
        String title = story.optString("title").isEmpty() ? s.getString("q") : story.getString("title");
        sms.put(story.getString("short"));
        StringBuilder t = new StringBuilder("In short: ").append(story.getString("short")).append("\n");
        for (int i = 0; i < chapters.length(); i++) {
            JSONObject c = chapters.getJSONObject(i);
            t.append("\n").append(i + 1).append(". ").append(c.getString("title")).append("\n").append(numbered(c.getString("text"), s, cited)).append("\n");
            sms.put((i + 1) + "/" + chapters.length() + " " + c.getString("title").replaceFirst("[.:]+$", "") + ": " + c.getString("sms"));
        }
        t.append("\nHOW THE DOTS CONNECT\n");
        JSONArray chain = web.getJSONArray("chain");
        for (int i = 0; i < chain.length(); i++) {
            JSONObject l = chain.getJSONObject(i);
            t.append("- ").append(Story.bare(l.getString("how"))).append(l.optBoolean("said") ? " (a source says so" : " (a conclusion, no source says it").append(", from ").append(sources(l, s, cited)).append(")\n");
        }
        StringBuilder open = new StringBuilder();
        JSONArray conflicts = s.getJSONObject("gaps").getJSONArray("conflicts"), asks = s.getJSONArray("asks");
        for (int i = 0; i < conflicts.length(); i++) open.append("- Sources disagree: ").append(Story.bare(conflicts.getJSONObject(i).optString("verdict"))).append("\n");
        for (int i = 0; i < asks.length(); i++) if (asks.getJSONObject(i).optInt("kept") == 0) open.append("- Nothing reliable was found on: ").append(asks.getJSONObject(i).getString("question")).append("\n");
        if (open.length() > 0) t.append("\nWHAT IS NOT CERTAIN\n").append(open);
        JSONArray sources = s.getJSONArray("sources");
        JSONObject checked = s.getJSONObject("checked");
        t.append("\nHOW THIS WAS MADE\nYour question: ").append(s.getString("q")).append("\nWhat I assumed about you: ").append(frame.optString("assumed")).append("\n").append(asks.length()).append(" questions, ").append(s.optInt("searches")).append(" searches, ")
                .append(s.optInt("opened")).append(" pages opened. ").append(s.getJSONArray("facts").length()).append(" facts were kept, because their words are on the page. ").append(s.optInt("dropped")).append(" were thrown out, because they are not. ")
                .append(checked.optInt("problems")).append(" problems were found in the first version and repaired where possible").append(checked.optInt("removed") > 0 ? ". " + checked.optInt("removed") + " sentences with unproven numbers were taken out" : "").append(".\nAn AI wrote this. Check what matters before you act on it.\n");
        t.append("\nSOURCES\n");
        for (Map.Entry<Integer, Integer> c : cited.entrySet()) {
            JSONObject o = sources.getJSONObject(c.getKey() - 1);
            t.append(c.getValue()).append(". ").append(o.getString("title")).append(" (").append(o.getString("host")).append(o.optString("date").isEmpty() ? "" : ", " + o.getString("date")).append(o.optBoolean("voice") ? ", what someone says" : Story.unedited(o.getString("host")) ? ", private page" : "").append(")\n").append(o.getString("url")).append("\n");
        }
        return new JSONObject().put("title", title).put("when", when).put("q", s.getString("q")).put("sms", sms).put("text", t.toString());
    }

    /** Turns the numbers of facts into the numbers of their sources: [F12, F3] becomes [4]. */
    private static String numbered(String text, JSONObject s, Map<Integer, Integer> cited) throws Exception {
        Matcher m = FACT.matcher(text);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            List<Integer> n = new ArrayList<>();
            for (int id : Story.cites(m.group())) { int x = source(id, s, cited); if (x > 0 && !n.contains(x)) n.add(x); }
            m.appendReplacement(b, n.isEmpty() ? "" : n.toString());
        }
        return m.appendTail(b).toString().replaceAll("\\s+([.,;!?])", "$1");
    }

    private static String sources(JSONObject link, JSONObject s, Map<Integer, Integer> cited) throws Exception {
        List<Integer> n = new ArrayList<>();
        for (String k : new String[]{"from", "to"}) for (int i = 0; i < link.getJSONArray(k).length(); i++) { int x = source(link.getJSONArray(k).getInt(i), s, cited); if (x > 0 && !n.contains(x)) n.add(x); }
        return n.toString();
    }

    private static int source(int fact, JSONObject s, Map<Integer, Integer> cited) throws Exception {
        if (fact < 1 || fact > s.getJSONArray("facts").length()) return 0;
        int src = s.getJSONArray("facts").getJSONObject(fact - 1).getInt("src");
        if (!cited.containsKey(src)) cited.put(src, cited.size() + 1);
        return cited.get(src);
    }

    // ---- The page for the screen, with the whole work: every question, search, fact and quote

    /** Shows what there is so far, so it works for a running research as well. */
    static String page(String title, String when, JSONObject s) throws Exception {
        JSONArray asks = s.getJSONArray("asks"), facts = s.getJSONArray("facts"), sources = s.getJSONArray("sources");
        JSONObject frame = s.optJSONObject("frame"), gaps = s.optJSONObject("gaps"), web = s.optJSONObject("web"), story = s.optJSONObject("story");
        StringBuilder b = new StringBuilder(head(title, when, title.equals(s.getString("q")) ? "" : s.getString("q")));
        if (!Story.done(s)) b.append("<p class=short>Working on it: ").append(safe(Story.progress(s))).append("</p>\n");
        if (story != null) {
            if (Story.done(s)) b.append("<p class=short>").append(safe(story.optString("short"))).append("</p>\n");
            JSONArray chapters = story.getJSONArray("chapters");
            for (int i = 0; i < chapters.length(); i++) b.append("<h2>").append(i + 1).append(". ").append(safe(chapters.getJSONObject(i).optString("title"))).append("</h2>\n<p>").append(linked(chapters.getJSONObject(i).optString("text"))).append("</p>\n");
        }
        if (web != null) {
            JSONArray chain = web.getJSONArray("chain");
            b.append("<h2>How the dots connect</h2>\n<p><b>").append(safe(Story.bare(web.optString("insight")))).append("</b></p>\n<ol>\n");
            for (int i = 0; i < chain.length(); i++) {
                JSONObject l = chain.getJSONObject(i);
                b.append("<li>").append(safe(Story.bare(l.getString("how")))).append("<br><small>").append(l.optBoolean("said") ? "A source says so" : "A conclusion, no source says it").append(": ").append(marks(l.getJSONArray("from"))).append(" &rarr; ").append(marks(l.getJSONArray("to"))).append("</small></li>\n");
            }
            b.append("</ol>\n");
        }
        b.append("<h2>The work behind it</h2>\n");
        if (frame != null) b.append("<p><b>The puzzle:</b> ").append(safe(frame.optString("puzzle"))).append("</p>\n<p><b>What you want:</b> ").append(safe(frame.optString("goal"))).append("</p>\n<p><b>Assumed about you:</b> ").append(safe(frame.optString("assumed"))).append("</p>\n");
        b.append("<p>").append(asks.length()).append(" questions, ").append(s.optInt("searches")).append(" searches, ").append(s.optInt("opened")).append(" pages opened. ").append(facts.length()).append(" facts kept, ").append(s.optInt("dropped")).append(" thrown out because their words are not on the page.</p>\n");
        JSONArray conflicts = gaps == null ? new JSONArray() : gaps.getJSONArray("conflicts");
        for (int i = 0; i < conflicts.length(); i++) b.append("<p><b>Sources disagree:</b> ").append(safe(Story.bare(conflicts.getJSONObject(i).optString("verdict")))).append(" <small>").append(marks(conflicts.getJSONObject(i).getJSONArray("facts"))).append("</small></p>\n");
        b.append("<details").append(Story.done(s) ? "" : " open").append("><summary>Questions (").append(asks.length()).append(")</summary>\n<ol>\n");
        for (int i = 0; i < asks.length(); i++) {
            JSONObject a = asks.getJSONObject(i);
            b.append("<li><b>").append(safe(a.getString("question"))).append("</b>").append(a.optBoolean("more") ? " <small>Added later, because it was missing.</small>" : "").append("<br>").append(safe(!a.optBoolean("done") ? "Not looked up yet." : a.optInt("kept") == 0 ? "Nothing reliable was found." : a.optString("answer")))
                    .append(a.optString("missing").isEmpty() ? "" : "<br><small>Still open: " + safe(a.getString("missing")) + "</small>").append("<br><small>Searches: ");
            for (int n = 0; n < a.getJSONArray("searches").length(); n++) b.append(n == 0 ? "" : " | ").append(safe(a.getJSONArray("searches").getString(n)));
            b.append("</small></li>\n");
        }
        b.append("</ol>\n</details>\n<h2>Facts (").append(facts.length()).append(")</h2>\n");
        for (int i = 0; i < facts.length(); i++) {
            JSONObject f = facts.getJSONObject(i), from = sources.getJSONObject(f.getInt("src") - 1);
            b.append("<p id=f").append(f.getInt("id")).append("><b>").append(f.getInt("id")).append(".</b> ").append(safe(f.getString("claim"))).append("<br><q>").append(safe(f.getString("quote"))).append("</q><br><small>").append(from.optBoolean("voice") ? "What someone says: " : Story.unedited(from.getString("host")) ? "Private page: " : "")
                    .append(link(from.getString("url"), from.getString("title") + " (" + from.getString("host") + (from.optString("date").isEmpty() ? "" : ", " + from.getString("date")) + ")")).append("</small></p>\n");
        }
        return b.append(FOOT).toString();
    }

    /** A quick research: the answer, and what the agent has looked at. */
    static String quick(String question, String when, String answer, String material) {
        return head(question, when, "") + "<p>" + safe(answer).replace("\n", "<br>") + "</p>\n<h2>What the agent looked at</h2>\n<div class=raw>" + web(safe(Brain.shorten(material, 60_000))).replace("\n", "<br>") + "</div>\n" + FOOT;
    }

    private static final String FOOT = "<p><small>An AI made this. Check what matters before you act on it.</small></p>\n</body></html>\n";
    /** No scripts and nothing from outside: the words come from web pages. */
    private static String head(String title, String when, String question) {
        return "<!DOCTYPE html>\n<html><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><meta http-equiv=Content-Security-Policy content=\"default-src 'none'; style-src 'unsafe-inline'\"><title>" + safe(title) + "</title><style>"
                + ":root{color-scheme:light dark}body{font:17px/1.6 sans-serif;margin:0;padding:0 20px 40px;overflow-wrap:anywhere}h1{font-size:1.6em;line-height:1.25}h2{font-size:1.25em;margin-top:1.8em}small{opacity:.75}.short{font-size:1.1em;border-left:4px solid #888;padding-left:12px}q{font-style:italic}li{margin:.7em 0}ol{padding-left:1.4em}.raw{font-size:.85em}summary{font-weight:bold;padding:12px 0}p:target{background:#8883}"
                + "</style></head><body>\n<h1>" + safe(title) + "</h1>\n<p><small>" + safe(when) + "</small>" + (question.isEmpty() ? "" : "<br>" + safe(question)) + "</p>\n";
    }
    static String safe(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    private static String link(String url, String words) { return url.startsWith("https://") ? "<a href=\"" + safe(url) + "\">" + safe(words) + "</a>" : safe(words); }
    private static String web(String safe) { return safe.replaceAll("https://[^\\s<>\\])]+", "<a href=\"$0\">$0</a>"); }
    private static String marks(JSONArray ids) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ids.length(); i++) b.append(i == 0 ? "" : ", ").append("<a href=\"#f").append(ids.getInt(i)).append("\">").append(ids.getInt(i)).append("</a>");
        return b.toString();
    }
    /** On the page, a number leads to the fact with its quote. */
    private static String linked(String text) throws Exception {
        Matcher m = FACT.matcher(text);
        StringBuilder b = new StringBuilder();
        int at = 0;
        while (m.find()) { b.append(safe(text.substring(at, m.start()))).append("<small>[").append(marks(new JSONArray(Story.cites(m.group())))).append("]</small>"); at = m.end(); }
        return b.append(safe(text.substring(at))).toString();
    }

    // ---- The list. The texts are kept in files of their own, because the settings are written anew with every line of the log

    /** Newest first: id, title, when, q, and note, such as "Deep research, 64 facts from 40 pages". */
    static List<JSONObject> all(Brain.Store store) {
        List<JSONObject> all = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.recall(MEMORY));
            for (int i = 0; i < a.length(); i++) all.add(a.getJSONObject(i));
        } catch (org.json.JSONException e) { /* none yet */ }
        return all;
    }

    static synchronized void save(Brain.Store store, Phone phone, String title, String when, String q, String note, String text, String page) throws Exception {
        long number = System.currentTimeMillis();
        for (JSONObject r : all(store)) number = Math.max(number, Long.parseLong(r.getString("id"), 36) + 1);   // never one that is in use
        String id = Long.toString(number, 36);
        phone.saveFile(id + ".txt", text);
        phone.saveFile(id + ".html", page);
        JSONArray a = new JSONArray().put(new JSONObject().put("id", id).put("title", title).put("when", when).put("q", q).put("note", note));
        List<JSONObject> old = all(store);
        for (int i = 0; i < old.size(); i++) if (i < KEEP - 1) a.put(old.get(i)); else erase(phone, old.get(i));
        store.remember(MEMORY, a.toString());
    }

    static synchronized void remove(Brain.Store store, Phone phone, String id) {
        JSONArray a = new JSONArray();
        for (JSONObject r : all(store)) if (r.optString("id").equals(id)) erase(phone, r); else a.put(r);
        store.remember(MEMORY, a.length() == 0 ? "" : a.toString());
    }
    private static void erase(Phone phone, JSONObject r) { phone.deleteFile(r.optString("id") + ".txt"); phone.deleteFile(r.optString("id") + ".html"); }

    /** Lets the owner ask about a finished research. */
    static Tool tool(Brain.Store store, Phone phone) {
        return new Tool("read_report", "Returns a research that the app has finished for the user, with all chapters and sources. Use it when they ask about 'the research', 'the story' or 'the report', want more on a part of it, or ask something that one of these answers: " + titles(store), 0,
                "about", "Words from its title. Leave out for the newest one.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                List<JSONObject> all = all(store);
                if (all.isEmpty()) throw new Problem("There is no finished research yet.");
                JSONObject best = all.get(0);
                int most = 0;
                for (JSONObject r : all) {
                    int n = 0;
                    for (String w : args.optString("about", "").toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (w.length() > 2 && (r.optString("title") + " " + r.optString("q")).toLowerCase(java.util.Locale.ROOT).contains(w)) n++;
                    if (n > most) { most = n; best = r; }
                }
                return new Out(best.optString("title") + " (" + best.optString("when") + ")\n" + Brain.shorten(phone.readFile(best.optString("id") + ".txt"), 14_000), "this phone");
            }
        }.outside();
    }

    private static String titles(Brain.Store store) {
        StringBuilder b = new StringBuilder();
        for (JSONObject r : all(store)) if (b.length() < 400) b.append(b.length() == 0 ? "" : "; ").append(Brain.shorten(r.optString("title"), 80));
        return b.toString();
    }
}
