package com.murari.smsai;

import static com.murari.smsai.Fake.*;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** The app belongs to nobody in particular: any country, any phone number, with or without a town. */
public class AnywhereTest {
    static long soon() { return System.currentTimeMillis() + 5000; }
    static void both(String a, String b, boolean want) { for (String[] p : new String[][]{{a, b}, {b, a}}) check(Brain.sameNumber(p[0], p[1]) == want, p[0] + " and " + p[1] + " should be " + (want ? "the same" : "different")); }

    public static void main(String[] x) throws Exception {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"));   // not where the app was written, so that a fixed country shows up
        // --- one phone, written in the ways of its country
        String[][] same = {{"+447700900123", "07700 900123", "0044 7700 900123", "+44 (7700) 900-123", "447700900123"}, {"+15555550123", "(555) 555-0123", "1-555-555-0123", "555.555.0123"},
                {"+919000000001", "90000 00001", "090000 00001", "919000000001", "0091 90000 00001"}, {"+6591234567", "9123 4567", "6591234567"}, {"+4520123456", "20 12 34 56"}, {"+35312345678", "01 234 5678"}, {"+33612345678", "06 12 34 56 78"},
                {"+971501234567", "050 123 4567"}, {"+36301234567", "06 30 123 4567"}, {"+390612345678", "06 1234 5678"}, {"+33612345678", "\uFF0B33 6 12 34 56 78"}, {"+971501234567", "\u0660\u0665\u0660 \u0661\u0662\u0663 \u0664\u0665\u0666\u0667"}};
        for (String[] s : same) for (int i = 0; i < s.length; i++) for (int j = i; j < s.length; j++) if (i == 0 || j == i) both(s[i], s[j], true);
        // --- different phones, which must never be taken for the saved one
        String[][] other = {{"+447700900123", "+447700900124"}, {"+447700900123", "07700 900124"}, {"+919000000001", "+19000000001"}, {"+919000000001", "+929000000001"}, {"+6591234567", "+4591234567"}, {"+6591234567", "1234567890"},
                {"+919000000001", "0000001"}, {"+919000000001", "000 0001"}, {"+447700900123", "900123"}, {"+447700900123", "0900123"}, {"+15555550123", "5550123"}, {"+447700900123", "99447700900123"}, {"+447700900123", "+9447700900123"}, {"+4477009001230", "+447700900123"}};
        for (String[] o : other) both(o[0], o[1], false);
        for (String s : new String[]{"", null, " ", "+", "0", "00", "+0", "0000000000", "57575", "VM-HDFCBK", "AX-9000000001", "Bank9000000001", "9000000001;1", "*21*9000000001#", "9000000001,,1", "900+0000001"}) for (String saved : new String[]{"+919000000001", "9000000001", "", null}) both(s, saved, false);
        both("SMSAI", "SMSAI", false); both("57575", "57575", false); both("+57575", "+57575", false);
        same(Brain.number(" +44 (0)7700-900 123"), "+4407700900123"); same(Brain.number("0044 7700"), "+447700"); same(Brain.number("Amma"), "");
        for (String s : new String[]{"+6591234567", "9123 4567", "07700 900123", "+15555550123"}) check(Brain.fullNumber(s), "full: " + s);
        for (String s : new String[]{"", null, "57575", "112", "0800 12", "+441234", "900123", "HDFCBK", "1234567", "0001234567"}) check(!Brain.fullNumber(s), "not full: " + s);

        // --- contacts with short numbers, and one person saved twice
        Fake f = new Fake(c -> hasResult(c) ? say("no") : use("send_sms", "to", "Mei", "text", "I am late")); f.on.addAll(java.util.EnumSet.allOf(Phone.Part.class));
        f.contacts.add(new Phone.Contact("Mei", "9123 4567", "Mobile")); f.contacts.add(new Phone.Contact("Mei", "+65 9123 4567", "Mobile"));
        has(f.brain("", "").reply("text mei im late"), "to SMS Mei, 9123 4567: I am late");
        f.contacts.add(new Phone.Contact("Mei", "+65 8123 4567", "Work")); f.brain("", "").reply("text mei im late"); has(f.last(Fake::ai).input(), "Several match"); same(f.did.size(), 0);
        f.contacts.clear(); f.contacts.add(new Phone.Contact("Mei", "57575", "")); f.brain("", "").reply("text mei im late"); has(f.last(Fake::ai).input(), "at least 8 digits"); same(f.did.size(), 0);
        f = new Fake(c -> hasResult(c) ? say("ok") : use("find_contact", "name", "Mei")); f.on.add(Phone.Part.CONTACTS); for (String n : new String[]{"9123 4567", "+65 9123 4567", "57575", "57575"}) f.contacts.add(new Phone.Contact("Mei", n, "")); f.contacts.add(new Phone.Contact("Mei Home", "9123 4567", ""));
        f.brain("", "").reply("mei number"); String told = f.last(Fake::ai).input(); has(told, "Mei: 9123 4567"); lacks(told, "+65"); has(told, "Mei: 57575"); same(told.split("57575", -1).length, 2); has(told, "Mei Home: 9123 4567");

        // --- no town saved: nothing is assumed
        f = new Fake(c -> hasResult(c) ? say("Which town?") : use("weather")); Brain b = new Brain(f, f, f, "k", "t", "", " "); same(b.reply("weather"), "Which town?");
        String sent = f.calls.toString(); for (Call c : f.calls) sent += c.body; for (String s : new String[]{"India", "IST", "location is  "}) lacks(sent, s);
        has(sent, "You do not know where they live"); has(sent, java.time.ZoneId.systemDefault().getId()); has(f.last(Fake::ai).input(), "has not saved a town"); same(f.count(c -> c.url.contains("open-meteo")), 0);
        f = new Fake(c -> say("ok")); new Brain(f, f, f, "k", "", "", "Oslo, Norway").reply("q"); has(f.calls.get(0).body.toString(), "Assume their location is Oslo, Norway unless"); lacks(f.calls.get(0).body.toString(), "do not know where");
        f = new Fake(c -> google(c) ? noPlan() : pages("https://x.example/a", "text")); Links l = new Links("");
        for (String town : new String[]{"", "Oslo"}) {
            Tool.Out out = new Places(Google.maps(f, f, "k", "now", town), new WebSearch(f, l, Google.search(f, f, "k", "now"), "t"), town).run(new JSONObject().put("query", "pharmacy"), soon() + 15_000);
            check(out.text.contains("The user lives in") == !town.isEmpty(), "home named only if known"); lacks(out.text, "lives in ."); f.known.clear();
        }
        check(f.count(Fake::maps) >= 2, "Google Maps was asked"); for (Call c : f.calls) lacks(c.body.optString("system_instruction"), "The user is in .");

        // --- when the free limit starts again, on the phone's own clock, in summer, in winter and on the days in between
        for (String[] t : new String[][]{{"2026-12-24T10:00+05:30[Asia/Kolkata]", "1:30 PM"}, {"2026-07-01T10:00+05:30[Asia/Kolkata]", "12:30 PM"}, {"2026-07-01T10:00+01:00[Europe/London]", "8:00 AM"}, {"2026-07-01T10:00-07:00[America/Los_Angeles]", "12:00 AM"},
                {"2026-07-01T10:00-04:00[America/New_York]", "3:00 AM"}, {"2026-12-24T23:50+13:00[Pacific/Auckland]", "9:00 PM"}, {"2026-03-08T01:00-08:00[America/Los_Angeles]", "12:00 AM"}, {"2026-03-20T10:00Z[Europe/London]", "7:00 AM"}}) same(Brain.quotaReset(ZonedDateTime.parse(t[0])), t[1]);
        f = new Fake(c -> new Http.Response(429, "quota")); has(f.brain("t", "").reply("q"), "daily limit resets at " + Brain.quotaReset(ZonedDateTime.now()));

        // --- the length of an SMS: Western letters that are in the basic alphabet do not halve it
        for (String s : new String[]{"plain", "caf\u00E9", "ni\u00F1o", "stra\u00DFe", "\u00FCber", "\u00A35", "\u00E5", "a\nb"}) same(Brain.limit(s), Brain.MAX_CHARS);
        for (String s : new String[]{"\u20B95", "\u00E1", "\u00E7a", "\u041F\u0440", "\u4F60", "\uD83D\uDE42", "a`b", "\u0B85", "\u015F"}) same(Brain.limit(s), Brain.MAX_CHARS_UNICODE);

        // --- the voice before the caller has spoken
        for (String[] a : new String[][]{{"en", "IN", "en-IN"}, {"en", "GB", "en-GB"}, {"hi", "IN", "en-IN"}, {"fr", "FR", "en-US"}, {"en", "", "en-US"}, {"en", "SG", "en-SG"}}) same(Live.accent(new Locale(a[0], a[1])), a[2]);

        for (String[] a : new String[][]{{"en", "GB", "en-GB,en;q=0.8"}, {"pt", "BR", "en-BR,en;q=0.8"}, {"en", "", "en"}, {"es", "419", "en"}}) same(ReadPage.languages(new Locale(a[0], a[1])), a[2]);

        // --- codes and bank messages of other countries
        for (String t : new String[]{"Tu c\u00F3digo es 482913", "Votre code est 482 913", "Ihr Best\u00E4tigungscode lautet 482913", "Il tuo codice: 482913", "Seu c\u00F3digo \u00E9 482913", "Uw code is 482913", "\u041A\u043E\u0434: 482913", "\u041F\u0430\u0440\u043E\u043B\u044C 4829", "\u9A8C\u8BC1\u7801 482913",
                "\u8A8D\u8A3C\u30B3\u30FC\u30C9 482913", "\uC778\uC99D\uBC88\uD638 482913", "\u0631\u0645\u0632 \u0627\u0644\u062A\u062D\u0642\u0642 482913", "Kode OTP 4829", "Kod do\u011Frulama 482913", "M\u00E3 x\u00E1c minh 482913", "Twoje has\u0142o 482913", "\u0993\u099F\u09BF\u09AA\u09BF 482913", "Passwort 482913", "Mot de passe: 482913"}) check(Secrets.hidden("Mei", t), "code hidden: " + t);
        for (String t : new String[]{"You paid $25.00 to Shop", "Payment of \u00A349 received", "\u20AC12,50 bezahlt", "Compra de 45 EUR", "Has recibido 30 EUR", "Pagamento de R$ 50", "Direct debit tomorrow", "IBAN DE00 1234", "\u00A5500 payment", "Balance: USD 1,200", "KES 500 sent", "Transferencia realizada", "Your purchase of $9 was charged"}) check(Secrets.hidden("Alerts", t), "bank hidden: " + t);
        for (String who : new String[]{"Chase Bank", "Wells Fargo", "Barclays", "HSBC", "Revolut", "Monzo", "PayPal", "Venmo", "Banco do Brasil", "Sparkasse K\u00F6ln", "M-PESA", "\u4E2D\u56FD\u94F6\u884C", "\u0421\u0431\u0435\u0440\u0431\u0430\u043D\u043A"}) check(Secrets.hidden(who, "Hello there"), "sender hidden: " + who);
        for (String t : new String[]{"Nos vemos a las 7", "On se voit \u00E0 19h30", "Bis morgen um 10:30", "Flight BA2490 at 18:45", "Dinner was $20 each", "Room 1204, 3rd floor", "\u041F\u0440\u0438\u0432\u0435\u0442, \u0432 7?", "\u660E\u5929 7 \u70B9\u89C1", "Read chapter 12", "The dress code is casual", "Kod adi yok", "Danke, bis 2027!", "The city was lovely", "Chase the dog"}) check(!Secrets.hidden("Mei", t), "readable: " + t);
        for (String[] a : new String[][]{{"com.chase.sig.android", "Chase"}, {"com.revolut.revolut", "Revolut"}, {"com.venmo", "Venmo"}, {"com.x8bit.bitwarden", "Bitwarden"}, {"com.authy.authy", "Authy"}, {"com.ing.mobile", "ING"}, {"com.paypal.android.p2pmobile", "PayPal"}}) check(Secrets.app(a[0], a[1]), "app blocked: " + a[0]);
        for (String[] a : new String[][]{{"com.viber.voip", "Viber"}, {"jp.naver.line.android", "LINE"}, {"com.facebook.orca", "Messenger"}, {"com.tencent.mm", "WeChat"}, {"org.thoughtcrime.securesms", "Signal"}, {"com.kakao.talk", "KakaoTalk"}, {"com.microsoft.teams", "Teams"}, {"com.microsoft.office.outlook", "Outlook"}, {"com.discord", "Discord"}}) check(!Secrets.app(a[0], a[1]), "app allowed: " + a[0]);
        done("AnywhereTest");
    }
}
