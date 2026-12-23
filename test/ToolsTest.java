package com.murari.smsai;

import static com.murari.smsai.Fake.*;
import java.net.InetAddress;
import org.json.JSONObject;

/** Each tool on its own. */
public class ToolsTest {
    static long soon() { return System.currentTimeMillis() + 10_000; }
    static JSONObject args(String... a) { JSONObject o = new JSONObject(); for (int i = 0; i < a.length; i += 2) o.put(a[i], a[i + 1]); return o; }
    static WebSearch search(Fake f, Links l, String tavily) { return new WebSearch(f, l, Google.search(f, f, "k1", "now"), tavily); }
    static String fails(Tool t, JSONObject a) { try { return "no failure: " + t.run(a, soon()).text; } catch (Exception e) { return String.valueOf(e.getMessage()); } }
    static Http.Response googled(String t) { return steps(new JSONObject().put("type", "google_search_call").put("arguments", new JSONObject()), new JSONObject().put("type", "google_search_result"), textStep(t)); }

    static long wait(Fake f, String model) { return new JSONObject(f.recall("google")).getJSONObject(model).getLong("until") - System.currentTimeMillis(); }

    public static void main(String[] a) throws Exception {
        // --- web_search: Google first
        Fake f = new Fake(c -> google(c) ? googled("Runtime is 2 h 30 m") : pages("https://x.in/a", "tavily text"));
        Tool.Out out = search(f, new Links(""), "t").run(args("query", "doomsday runtime"), soon());
        same(out.text, "Runtime is 2 h 30 m"); same(out.via, "Google (gemini-2.5-flash-lite)"); same(f.count(Fake::tavily), 0);

        // refused by Google: Tavily answers, and the refusal is remembered
        f = new Fake(c -> google(c) ? noPlan() : pages("https://x.in/a", "tavily text")); Links l = new Links("");
        out = search(f, l, "t").run(args("query", "q"), soon()); has(out.text, "tavily text"); same(out.via, "Tavily"); same(f.count(Fake::google), 3);
        search(f, l, "t").run(args("query", "q2"), soon()); same(f.count(Fake::google), 3);
        check(l.allowed("https://x.in/a") && !l.allowed("https://x.in/b"), "only links from the results");
        Google.forget(f); search(f, l, "t").run(args("query", "q3"), soon()); same(f.count(Fake::google), 6);   // new key: tries again
        // the next model is tried when only the first is refused
        f = new Fake(c -> google(c) ? c.model().equals("gemini-2.5-flash-lite") ? new Http.Response(404, "not for new users") : googled("g") : pages());
        same(search(f, l, "t").run(args("query", "q"), soon()).via, "Google (gemini-3.5-flash-lite)");
        // a busy or slow Google, or one that did not search, is skipped once but not written off
        for (Server s : new Server[]{c -> new Http.Response(503, "busy"), c -> { throw new java.net.SocketTimeoutException("slow"); }, c -> say("from memory")}) {
            f = new Fake(c -> google(c) ? s.answer(c) : pages("https://x.in/a", "tavily text"));
            same(search(f, l, "t").run(args("query", "q"), soon()).via, "Tavily"); same(f.count(Fake::google), 1); lacks(f.recall("google"), "false");
        }
        // out of quota: if search worked before, wait an hour; if it never did, the plan does not include it, so wait a day
        boolean[] full = {false};
        f = new Fake(c -> google(c) ? full[0] ? new Http.Response(429, "{\"error\":{\"message\":\"You exceeded your current quota\"}}") : googled("g") : pages("https://x.in/a", "p"));
        search(f, l, "t").run(args("query", "q"), soon()); full[0] = true; same(search(f, l, "t").run(args("query", "q"), soon()).via, "Tavily");
        check(wait(f, "gemini-2.5-flash-lite") <= 3600_000L && wait(f, "gemini-3.5-flash-lite") > 23 * 3600_000L, "one hour or one day");
        // Tavily: date limit, retry without it, and failures
        f = new Fake(c -> google(c) ? noPlan() : c.body.has("time_range") ? pages() : pages("https://x.in/old", "old"));
        has(search(f, l, "t").run(args("query", "q", "recent", "month"), soon()).text, "old"); same(f.count(Fake::tavily), 2);
        search(f, l, "t").run(args("query", "q", "recent", "sometime"), soon()); same(f.count(Fake::tavily), 3);
        f = new Fake(c -> google(c) ? noPlan() : new Http.Response(500, "x")); has(fails(search(f, l, "t"), args("query", "q")), "500");
        f = new Fake(c -> google(c) ? noPlan() : pages()); has(fails(search(f, l, "t"), args("query", "q")), "No results");
        f = new Fake(c -> noPlan()); has(fails(search(f, l, ""), args("query", "q")), "not available"); has(fails(search(f, l, "t"), args()), "Missing query");

        // --- places: Google Maps if allowed, otherwise the web search
        f = new Fake(c -> maps(c) ? steps(new JSONObject().put("type", "google_maps_call"), textStep("Saravana Bhavan, 4.2 stars")) : pages("https://x.in/a", "tavily text"));
        out = new Places(Google.maps(f, f, "k1", "now", "Chennai"), search(f, l, "t"), "Chennai").run(args("query", "good dosa in Mylapore"), soon());
        has(out.text, "Saravana Bhavan"); same(out.via, "Google Maps (gemini-2.5-flash-lite)"); has(f.calls.get(0).body.getString("system_instruction"), "Chennai"); check(!f.recall("maps").isEmpty() && f.recall("google").isEmpty(), "Maps is remembered on its own");
        f = new Fake(c -> google(c) ? noPlan() : pages("https://x.in/a", "tavily text")); Places places = new Places(Google.maps(f, f, "k1", "now", "Chennai"), search(f, l, "t"), "Chennai");
        out = places.run(args("query", "bus from Adyar to Tambaram"), soon()); has(out.text, "not a live map"); has(out.text, "tavily text"); same(out.via, "Tavily"); same(f.count(Fake::maps), 3);
        places.run(args("query", "again"), soon()); same(f.count(Fake::maps), 3);
        has(fails(places, args()), "Missing query"); has(fails(new Places(Google.maps(f, f, "", "now", "x"), null, "x"), args("query", "q")), "cannot be looked up");

        // --- which links may be opened
        l = new Links("read www.example.com/news and thehindu.com pls, mail me at a@evil.com");
        check(l.allowed("https://example.com/x?y=1") && l.allowed("http://www.thehindu.com") && l.allowed("https://www.example.com/news"), "sites the owner typed");
        check(!l.allowed("https://evil.com/?q=secret") && !l.allowed("https://example.com.evil.io/") && !l.allowed("https://sub.other.org"), "other sites");
        l.allow("http://News.site/a#top"); check(l.allowed("https://news.site/a") && !l.allowed("https://news.site/a?d=secret"), "exact page");
        for (String bad : new String[]{"file:///sdcard/x", "content://sms", "https://user:pw@example.com/", "https://localhost/", "https://example.com:8080/", "javascript:alert(1)", "", null}) check(Links.tidy(bad) == null, "refuse " + bad);
        for (String home : new String[]{"192.168.1.1", "10.0.0.5", "127.0.0.1", "169.254.1.1", "172.16.0.1", "100.64.0.1", "0.0.0.0", "::1", "fe80::1", "fd00::1"}) check(!Net.isPublic(InetAddress.getByName(home)), "home address " + home);
        check(Net.isPublic(InetAddress.getByName("8.8.8.8")) && Net.isPublic(InetAddress.getByName("2606:4700::1111")), "public address");

        // --- read_page
        String html = "<!doctype html><html><head><title>Big &amp; bold</title><script>var a='<p>code</p>';</script><style>p{}</style><body><nav><ul><li>Home</li></ul></nav><header>Site</header>"
                + "<article><h1>Doomsday</h1><!-- hidden <p>comment</p> --><p title='a > b'>Runtime is&nbsp;150 min &#8377;200.</p><aside>Advert</aside><p>" + "Good film. ".repeat(50) + "</p></article><footer>Copyright</footer></body></html>";
        String text = ReadPage.mainText(html);
        has(text, "Big & bold\nDoomsday\nRuntime is 150 min \u20B9200."); for (String no : new String[]{"code", "Home", "Advert", "Copyright", "comment", "p{}", "Site"}) lacks(text, no);
        has(ReadPage.mainText("<p>" + "word ".repeat(60) + "</p><nav>never closed"), "word word"); has(ReadPage.mainText("<nav>never closed<p>" + "word ".repeat(60)), "word word");
        same(ReadPage.mainText("just text"), "just text"); has(ReadPage.mainText("<p>if a < b then</p>"), "if a < b then"); has(ReadPage.mainText("<p>x</p><script>never closed"), "x"); ReadPage.mainText("<"); ReadPage.mainText("<p"); ReadPage.mainText("&#xZZ; <a href='");
        text = ReadPage.mainText("<ul>" + "<li><a href=x>Deutsch</a></li>".repeat(8) + "</ul><p>See <a href=y>the film</a> now. " + "word ".repeat(60) + "</p><li><a href=z>One link</a></li>" + "<h3><a href=h>A headline that is long enough to be news</a></h3>".repeat(8));
        lacks(text, "Deutsch"); has(text, "See the film now."); has(text, "One link"); has(text, "A headline that is long enough");
        long t = System.currentTimeMillis(); ReadPage.mainText("<div><p>text &amp; more</p><nav>".repeat(50_000)); check(System.currentTimeMillis() - t < 3000, "large page in time");
        f = new Fake(c -> c.url.equals("https://example.com/a") ? new Http.Response(301, "", "/b?x=1") : c.url.equals("https://example.com/b?x=1") ? Fake.ok(html) : new Http.Response(404, ""));
        ReadPage page = new ReadPage(f, new Links("example.com")); out = page.run(args("url", "example.com/a"), soon()); has(out.text, "Runtime is 150 min"); same(out.via, "example.com");
        has(fails(page, args("url", "https://example.com/none")), "404"); has(fails(page, args("url", "https://evil.com/?d=secret")), "Only links from the user"); same(f.count(c -> c.url.contains("evil")), 0);
        f = new Fake(c -> new Http.Response(302, "", "https://example.com/loop")); has(fails(new ReadPage(f, new Links("example.com")), args("url", "example.com")), "keeps forwarding");
        f = new Fake(c -> new Http.Response(302, "", "https://localhost/admin")); has(fails(new ReadPage(f, new Links("example.com")), args("url", "example.com")), "cannot be opened");
        f = new Fake(c -> Fake.ok("<div id=root></div><script>x</script>")); has(fails(new ReadPage(f, new Links("example.com")), args("url", "example.com")), "no readable text");
        f = new Fake(c -> Fake.ok("<p>" + "long ".repeat(9000) + "</p>")); check(new ReadPage(f, new Links("example.com")).run(args("url", "example.com"), soon()).text.length() <= 6000, "cut");

        // --- weather
        String geo = "{\"results\":[{\"name\":\"Chennai\",\"latitude\":13.08,\"longitude\":80.27,\"country\":\"India\",\"admin1\":\"Tamil Nadu\"}]}";
        String wx = "{\"current\":{\"time\":\"2026-12-23T19:45\",\"temperature_2m\":26.4,\"apparent_temperature\":28.0,\"relative_humidity_2m\":80,\"weather_code\":1,\"wind_speed_10m\":9.2},"
                + "\"hourly\":{\"time\":[\"2026-12-23T20:00\",\"2026-12-23T21:00\",\"2026-12-23T22:00\",\"2026-12-23T23:00\"],\"temperature_2m\":[26.1,26,25.9,25.4],\"precipitation_probability\":[0,1,2,60],\"weather_code\":[1,1,1,61]},"
                + "\"daily\":{\"time\":[\"2026-12-23\",\"2026-12-24\",\"2026-12-25\"],\"weather_code\":[1,61,null],\"temperature_2m_max\":[30.4,29.6,null],\"temperature_2m_min\":[22.4,23.1,22],\"precipitation_sum\":[0.0,3.4,0],"
                + "\"precipitation_probability_max\":[5,70,10],\"wind_speed_10m_max\":[14.2,18,12],\"sunrise\":[\"2026-12-23T06:27\",\"2026-12-24T06:27\",\"2026-12-25T06:28\"],\"sunset\":[\"2026-12-23T17:48\",\"2026-12-24T17:48\",\"2026-12-25T17:49\"]}}";
        f = new Fake(c -> Fake.ok(c.url.contains("geocoding") ? geo : wx)); out = new Weather(f, f, "Chennai, India").run(args(), soon());
        has(out.text, "Chennai, Tamil Nadu, India"); has(out.text, "Now 26 C, feels like 28 C, mostly clear"); has(out.text, "Tomorrow, Thu 24 Dec: light rain, 23 to 30 C, rain chance 70%, rain 3.4 mm"); has(out.text, "12-23 23:00 25 C, rain chance 60%");
        has(f.calls.get(0).url, "name=Chennai%2C+India"); has(f.calls.get(1).url, "latitude=13.08");
        String town = geo.replace("\"name\"", "\"feature_code\":\"PPLA\",\"name\""), country = geo.replace("\"name\":\"Chennai\"", "\"feature_code\":\"PCLI\",\"name\":\"India\"");
        f = new Fake(c -> Fake.ok(c.url.endsWith("name=Chennai") ? town : c.url.endsWith("name=India") ? country : c.url.contains("geocoding") ? "{}" : wx));
        for (String s : new String[]{"Adyar Chennai", "Some Street, Chennai, India", "North West Chennai"}) { text = new Weather(f, f, "x").run(args("place", s), soon()).text; has(text, "No forecast for " + s + " itself. This is for Chennai"); }
        has(fails(new Weather(f, f, "x"), args("place", "Nowhere, India")), "No place called");   // not the middle of India
        same(new Weather(f, f, "Chennai").run(args(), soon()).text.startsWith("Chennai, Tamil Nadu"), true);
        f = new Fake(c -> Fake.ok(c.url.contains("geocoding") ? geo : wx)); for (int i = 0; i < 3; i++) new Weather(f, f, "Chennai").run(args(), soon()); same(f.calls.size(), 4);   // looked up once
        new Weather(f, f, "Chennai").run(args("place", "Pune"), soon()); new Weather(f, f, "Chennai").run(args(), soon()); same(f.calls.size(), 7);
        f = new Fake(c -> Fake.ok("{}")); has(fails(new Weather(f, f, "x"), args("place", "Nowhereville")), "No place called Nowhereville");
        f = new Fake(c -> new Http.Response(502, "")); has(fails(new Weather(f, f, "x"), args()), "502");
        same(Weather.sky(95), "thunderstorm"); same(Weather.sky(-1), "unknown sky");
        done("ToolsTest");
    }
}
