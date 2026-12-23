package com.murari.smsai;

import java.net.URI;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which pages may be opened for one question: links from search results, and sites the owner typed.
 * A web page could otherwise tell the model to open an address that carries the owner's messages away.
 */
final class Links {
    private static final Pattern TYPED = Pattern.compile("(?i)(?<![@\\w.-])(?:https?://)?((?:[a-z0-9-]+\\.)+[a-z]{2,})(?![\\w@-])");
    private final Set<String> pages = Collections.synchronizedSet(new HashSet<>()), sites = new HashSet<>();

    Links(String typedByOwner) {
        Matcher m = TYPED.matcher(typedByOwner);
        while (m.find()) sites.add(bare(m.group(1)));
    }

    void allow(String url) { String u = tidy(url); if (u != null) pages.add(u); }

    boolean allowed(String url) {
        String u = tidy(url);
        return u != null && (pages.contains(u) || sites.contains(bare(URI.create(u).getHost())));
    }

    /** The same page always gives the same text. Null if it is not a normal web address. Always https. */
    static String tidy(String url) {
        String u = url == null ? "" : url.trim().replaceAll("#.*$", "").replace(" ", "%20");
        if (!u.matches("(?i)[a-z][a-z0-9+.-]*:.*")) u = "https://" + u;
        try {
            URI x = new URI(u);
            String host = x.getHost(), scheme = String.valueOf(x.getScheme()).toLowerCase(Locale.ROOT);
            if (host == null || !host.contains(".") || x.getUserInfo() != null || !scheme.matches("https?")) return null;
            if (x.getPort() != -1 && x.getPort() != 443 && x.getPort() != 80) return null;
            String path = x.getRawPath() == null || x.getRawPath().isEmpty() ? "/" : x.getRawPath();
            return "https://" + host.toLowerCase(Locale.ROOT) + path + (x.getRawQuery() == null ? "" : "?" + x.getRawQuery());
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    private static String bare(String host) { return host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""); }
}
