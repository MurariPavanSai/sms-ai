package com.murari.smsai;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.json.JSONObject;

/** Opens one web page and returns its main text, without menus, scripts and adverts. */
final class ReadPage extends Tool {
    private static final int MAX_CHARS = 6000, MAX_HOPS = 5;
    private static final char LINK = 1, LINK_END = 2;   // mark link text while a page is being read
    private final Http http; private final Links links;

    ReadPage(Http http, Links links) {
        super("read_page", "Opens a web page and returns its main text. Always use it, not web_search, when the message contains a web address such as site.com/page. Also use it when the search results are too short to answer.", 1,
                "url", "A link the user sent, or one copied exactly from the web_search results. Other links are refused.");
        this.http = http; this.links = links;
    }

    @Override Out run(JSONObject args, long deadline) throws Exception { return read(need(args, "url"), MAX_CHARS, deadline); }

    Out read(String address, int max, long deadline) throws Problem, java.io.IOException {
        String url = Links.tidy(address);
        if (url == null) throw new Problem("That is not a web address.");
        if (!links.allowed(url)) throw new Problem("Only links from the user or from web_search results can be opened.");
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            Http.Response r = http.get(url, left(deadline));
            if (r.code >= 300 && r.code < 400 && r.location != null) {
                url = Links.tidy(URI.create(url).resolve(r.location.trim().replace(" ", "%20")).toString());
                if (url == null) throw new Problem("The page forwards to an address that cannot be opened.");
                continue;
            }
            if (r.code != 200) throw new Problem("The site answered with code " + r.code + ". Try another page.");
            String text = mainText(r.body);
            if (text.length() < 80) throw new Problem("The page has no readable text. Try another page.");
            return new Out(Brain.shorten(text, max), URI.create(url).getHost());
        }
        throw new Problem("The page keeps forwarding. Try another page.");
    }

    private static final Set<String> CODE = set("script", "style", "noscript", "svg", "template", "iframe", "title", "canvas", "object");
    private static final Set<String> MENUS = set("nav", "footer", "aside", "form", "button", "select", "dialog");
    private static final Set<String> BLOCKS = set("p", "div", "br", "li", "ul", "ol", "tr", "table", "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "main",
            "header", "blockquote", "pre", "dt", "dd", "figcaption", "hr", "option");

    static String mainText(String html) {
        if (html.indexOf('<') < 0) return tidyLines(html);
        String title = between(html, "<title", "</title>");
        String text = strip(html, true, true);                              // the article alone
        if (text.length() < 400) text = strip(html, false, true);           // no article marked: the page without its menus
        if (text.length() < 200) text = strip(html, false, false);          // a menu was never closed: everything
        return (title.isEmpty() ? "" : tidyLines(decode(title)) + "\n") + text;
    }

    /** Walks through the page once. Regular expressions are too slow for large pages on a phone. */
    private static String strip(String s, boolean articleOnly, boolean dropMenus) {
        StringBuilder out = new StringBuilder();
        String skipping = null;
        int depth = 0, article = 0, n = s.length();
        for (int i = 0; i < n; ) {
            char c = s.charAt(i);
            if (c != '<') {
                int next = s.indexOf('<', i);
                if (next < 0) next = n;
                if (skipping == null && (!articleOnly || article > 0)) out.append(s, i, next);
                i = next;
                continue;
            }
            if (s.startsWith("<!--", i)) { int e = s.indexOf("-->", i + 4); i = e < 0 ? n : e + 3; continue; }
            int j = i + 1;
            boolean close = j < n && s.charAt(j) == '/';
            if (close) j++;
            int from = j;
            while (j < n && Character.isLetterOrDigit(s.charAt(j))) j++;
            String tag = s.substring(from, j).toLowerCase(Locale.ROOT);
            if (tag.isEmpty() && !close && j < n && s.charAt(j) != '!' && s.charAt(j) != '?') { if (skipping == null && (!articleOnly || article > 0)) out.append('<'); i++; continue; }
            char quote = 0;
            while (j < n) {   // the end of the tag, ignoring any > inside quotes
                char d = s.charAt(j);
                if (quote != 0) { if (d == quote) quote = 0; } else if (d == '"' || d == '\'') quote = d; else if (d == '>') break;
                j++;
            }
            boolean empty = j > 0 && j <= n && s.charAt(j - 1) == '/';
            i = Math.min(n, j + 1);
            if (skipping != null) {
                if (tag.equals(skipping)) { if (close) depth--; else if (!empty) depth++; if (depth <= 0) skipping = null; }
                continue;
            }
            if (!close && !empty && (CODE.contains(tag) || dropMenus && MENUS.contains(tag))) {
                if (tag.equals("script") || tag.equals("style")) {   // their text may contain anything, so jump to the end
                    int e = indexOfIgnoreCase(s, "</" + tag, i);
                    i = e < 0 ? n : e;
                }
                skipping = tag; depth = 1;
                continue;
            }
            if (tag.equals("article") || tag.equals("main")) article = Math.max(0, article + (close ? -1 : 1));
            if (tag.equals("a")) out.append(close ? LINK_END : LINK);
            if (BLOCKS.contains(tag)) out.append('\n'); else if (tag.equals("td") || tag.equals("th")) out.append(' ');
        }
        return tidyLines(decode(dropLinkLists(out.toString())));
    }

    /** Leaves out runs of short lines that are only links, such as a list of 160 languages. Headlines are longer, so they stay. */
    private static String dropLinkLists(String s) {
        StringBuilder out = new StringBuilder(), run = new StringBuilder();
        int inRun = 0;
        boolean inLink = false;
        for (String raw : s.split("\n")) {
            boolean onlyLinks = true;
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == LINK || c == LINK_END) { inLink = c == LINK; continue; }
                if (!inLink && Character.isLetterOrDigit(c)) onlyLinks = false;
                line.append(c);
            }
            String t = line.toString().trim();
            if (t.isEmpty()) continue;
            if (onlyLinks && t.length() < 30) { run.append(t).append('\n'); inRun++; continue; }
            if (inRun < 6) out.append(run);
            run.setLength(0);
            inRun = 0;
            out.append(t).append('\n');
        }
        return inRun < 6 ? out.append(run).toString() : out.toString();
    }

    private static int indexOfIgnoreCase(String s, String what, int from) {
        for (int i = s.indexOf('<', from); i >= 0; i = s.indexOf('<', i + 1)) if (s.regionMatches(true, i, what, 0, what.length())) return i;
        return -1;
    }

    private static String between(String s, String open, String close) {
        int a = indexOfIgnoreCase(s, open, 0), b = a < 0 ? -1 : s.indexOf('>', a), e = b < 0 ? -1 : indexOfIgnoreCase(s, close, b);
        return e < 0 ? "" : Brain.shorten(s.substring(b + 1, e), 200);
    }

    private static String tidyLines(String s) {
        StringBuilder b = new StringBuilder();
        for (String line : s.split("\n")) {
            String t = line.replaceAll("[\\s\\u00A0]+", " ").trim();
            if (!t.isEmpty()) b.append(b.length() == 0 ? "" : "\n").append(t);
        }
        return b.toString();
    }

    static String decode(String s) {
        if (s.indexOf('&') < 0) return s;
        String[][] names = {{"nbsp", " "}, {"lt", "<"}, {"gt", ">"}, {"quot", "\""}, {"apos", "'"}, {"rsquo", "'"}, {"lsquo", "'"}, {"ldquo", "\""}, {"rdquo", "\""},
                {"ndash", "-"}, {"mdash", "-"}, {"hellip", "..."}, {"deg", "\u00B0"}, {"rupee", "\u20B9"}, {"bull", "-"}, {"amp", "&"}};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int end = s.charAt(i) == '&' ? s.indexOf(';', i) : -1;
            String put = null;
            if (end > i + 1 && end - i <= 10) {
                String e = s.substring(i + 1, end);
                if (e.charAt(0) == '#') {
                    try {
                        int code = e.length() > 1 && (e.charAt(1) == 'x' || e.charAt(1) == 'X') ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                        put = new String(Character.toChars(code));
                    } catch (IllegalArgumentException x) { put = ""; }
                } else for (String[] n : names) if (n[0].equals(e)) put = n[1];
            }
            if (put == null) b.append(s.charAt(i)); else { b.append(put); i = end; }
        }
        return b.toString();
    }

    private static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    /** Asks websites for English pages, for the phone's own country. */
    static String languages(Locale phone) { return phone.getCountry().matches("[A-Z]{2}") ? "en-" + phone.getCountry() + ",en;q=0.8" : "en"; }
}
