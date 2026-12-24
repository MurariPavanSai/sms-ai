package com.murari.smsai;

import org.json.JSONObject;

/** Places, opening hours and directions from Google Maps if the key allows it, otherwise from a web search. */
final class Places extends Tool {
    private final Google maps; private final Tool webSearch; private final String city;

    /** webSearch may be null. */
    Places(Google maps, Tool webSearch, String city) {
        super("places_and_directions", "Finds shops, restaurants, hospitals and other places, with ratings and opening hours, and gives distances, routes and travel times.", 1,
                "query", "A complete question in English, with the town. For directions, name both the start and the destination, and how they travel if known.");
        this.maps = maps; this.webSearch = webSearch; this.city = city;
    }

    @Override Out run(JSONObject args, long deadline) throws Exception {
        String query = Brain.shorten(need(args, "query"), 300);
        Out found = maps.ask(query, deadline, webSearch == null ? 0 : 5000);
        if (found != null) return found;
        if (webSearch == null) throw new Problem("Places cannot be looked up right now.");
        Out web = webSearch.run(new JSONObject().put("query", query), deadline);
        return new Out("From a web search, not a live map, so distances and opening hours may be off." + (city.isEmpty() ? "" : " The user lives in " + city + ".") + "\n" + web.text, web.via);
    }
}
