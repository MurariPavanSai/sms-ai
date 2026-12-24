package com.murari.smsai;

import java.net.URLEncoder;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import org.json.JSONArray;
import org.json.JSONObject;

/** Current weather and a 7-day forecast from Open-Meteo. Needs no key. */
final class Weather extends Tool {
    private final Http http; private final Brain.Store store; private final String city;

    Weather(Http http, Brain.Store store, String city) {
        super("weather", "Returns the weather now, every 3 hours for the next day, and for each of the next 7 days.", 0,
                "place", "City or town, with the country if it is not obvious. Leave out for the user's own town.");
        this.http = http; this.store = store; this.city = city;
    }

    @Override Out run(JSONObject args, long deadline) throws Exception {
        String place = args.optString("place", "").trim();
        if (place.isEmpty()) place = city;
        if (place.isEmpty()) throw new Problem("The user has not saved a town. Ask them which town.", "no town");
        JSONObject places = knownPlaces(), known = places.optJSONObject(place), where = known == null ? null : known.optJSONObject("where");
        boolean exact = known == null || known.optBoolean("exact");
        if (where == null) {
            where = find(place, false, deadline);
            exact = where != null;
            List<String> parts = parts(place);
            for (int i = 0; i < parts.size() && where == null; i++) where = find(parts.get(i), true, deadline);
            if (where != null) store.remember("places", (places.length() < 10 ? places : new JSONObject()).put(place, new JSONObject().put("exact", exact).put("where", where)).toString());
        }
        if (where == null) throw new Problem("No place called " + Brain.shorten(place, 60) + " was found. Try a nearby larger town.");

        JSONObject w = fetch("https://api.open-meteo.com/v1/forecast?latitude=" + where.getDouble("latitude") + "&longitude=" + where.getDouble("longitude")
                + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m"
                + "&hourly=temperature_2m,precipitation_probability,weather_code"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_speed_10m_max,sunrise,sunset"
                + "&timezone=auto&forecast_days=7&forecast_hours=24", deadline);
        String name = where.optString("name") + ", " + where.optString("admin1", where.optString("country")) + ", " + where.optString("country");
        StringBuilder b = new StringBuilder(exact ? "" : "No forecast for " + Brain.shorten(place, 60) + " itself. This is for ").append(name).append(". Local time ");
        JSONObject c = w.getJSONObject("current");
        b.append(c.getString("time").replace('T', ' ')).append(". Now ").append(num(c, "temperature_2m")).append(" C, feels like ").append(num(c, "apparent_temperature"))
                .append(" C, ").append(sky(c.optInt("weather_code", -1))).append(", humidity ").append(num(c, "relative_humidity_2m")).append("%, wind ").append(num(c, "wind_speed_10m")).append(" km/h.\n");

        JSONObject d = w.getJSONObject("daily");
        JSONArray days = d.getJSONArray("time");
        for (int i = 0; i < days.length(); i++) {
            b.append(i == 0 ? "Today, " : i == 1 ? "Tomorrow, " : "").append(weekday(days.getString(i))).append(": ").append(sky(at(d, "weather_code", i).isEmpty() ? -1 : (int) Double.parseDouble(at(d, "weather_code", i))))
                    .append(", ").append(at(d, "temperature_2m_min", i)).append(" to ").append(at(d, "temperature_2m_max", i)).append(" C, rain chance ").append(at(d, "precipitation_probability_max", i))
                    .append("%, rain ").append(at(d, "precipitation_sum", i)).append(" mm, wind up to ").append(at(d, "wind_speed_10m_max", i)).append(" km/h");
            if (i < 2) b.append(", sunrise ").append(clock(at(d, "sunrise", i))).append(", sunset ").append(clock(at(d, "sunset", i)));
            b.append(".\n");
        }
        JSONObject h = w.optJSONObject("hourly");
        JSONArray hours = h == null ? null : h.optJSONArray("time");
        for (int i = 0; hours != null && i < hours.length(); i += 3) {
            b.append(i == 0 ? "Next hours: " : "; ").append(hours.getString(i).substring(5).replace('T', ' ')).append(' ').append(at(h, "temperature_2m", i)).append(" C, rain chance ")
                    .append(at(h, "precipitation_probability", i)).append('%');
        }
        return new Out(b.toString(), "Open-Meteo for " + where.optString("name"));
    }

    /** Places asked for before, so the usual question does not look them up again. */
    private JSONObject knownPlaces() {
        try { return new JSONObject(store.recall("places")); } catch (Exception e) { return new JSONObject(); }
    }

    /** Small places are often unknown: "Montmartre, Paris, France" and "Montmartre Paris" both lead to Paris. */
    private static List<String> parts(String place) {
        List<String> parts = new ArrayList<>();
        if (place.contains(",")) {
            for (String s : place.split(",")) if (!s.trim().isEmpty()) parts.add(s.trim());
        } else {
            String rest = place.trim();
            while (rest.contains(" ")) parts.add(rest = rest.substring(rest.indexOf(' ') + 1).trim());
        }
        return parts.subList(0, Math.min(3, parts.size()));
    }

    private JSONObject find(String place, boolean townsOnly, long deadline) throws Exception {
        JSONArray found = fetch("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + URLEncoder.encode(place.trim(), "UTF-8"), deadline).optJSONArray("results");
        JSONObject first = found == null || found.length() == 0 ? null : found.getJSONObject(0);
        return first != null && townsOnly && !first.optString("feature_code").startsWith("PPL") ? null : first;   // not the middle of a whole state or country
    }

    private JSONObject fetch(String url, long deadline) throws Exception {
        Http.Response r = http.get(url, left(deadline));
        if (r.code != 200) throw new Problem("The weather service answered with code " + r.code + ".");
        return new JSONObject(r.body);
    }

    private static String num(JSONObject o, String key) { return o.isNull(key) ? "?" : String.valueOf(Math.round(o.optDouble(key))); }
    private static String at(JSONObject o, String key, int i) {
        JSONArray a = o.optJSONArray(key);
        if (a == null || a.isNull(i)) return "";
        String v = String.valueOf(a.opt(i));
        return v.matches("-?\\d+\\.\\d+") && !key.equals("precipitation_sum") ? String.valueOf(Math.round(Double.parseDouble(v))) : v;
    }
    private static String clock(String time) { return time.substring(time.indexOf('T') + 1); }
    private static String weekday(String date) throws ParseException {
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), out = new SimpleDateFormat("EEE d MMM", Locale.ENGLISH);
        in.setTimeZone(TimeZone.getTimeZone("UTC"));
        out.setTimeZone(TimeZone.getTimeZone("UTC"));
        return out.format(in.parse(date));
    }

    /** The codes of the World Meteorological Organization that Open-Meteo uses. */
    static String sky(int code) {
        return code == 0 ? "clear" : code == 1 ? "mostly clear" : code == 2 ? "partly cloudy" : code == 3 ? "cloudy" : code == 45 || code == 48 ? "fog"
                : code >= 51 && code <= 57 ? "drizzle" : code == 61 || code == 80 ? "light rain" : code == 63 || code == 81 ? "rain" : code == 65 || code == 82 ? "heavy rain"
                : code == 66 || code == 67 ? "freezing rain" : code >= 71 && code <= 77 || code == 85 || code == 86 ? "snow" : code >= 95 ? "thunderstorm" : "unknown sky";
    }
}
