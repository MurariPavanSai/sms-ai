package com.murari.smsai;

import static com.murari.smsai.Fake.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Nothing may happen without the right code, and the model must never see that code. */
public class ActionsTest {
    static final Pattern ASK = Pattern.compile("^Text YES (\\d{4}) within 10 min to (?s).*");
    static String code(String ask) { Matcher m = ASK.matcher(ask); check(m.matches(), "asks for a code: " + ask); return m.group(1); }
    static String wrong(String code) { return code.equals("1111") ? "2222" : "1111"; }
    static void set(Fake f, String key, Object v) { f.known.put("pending", new JSONObject(f.known.get("pending")).put(key, v).toString()); }

    /** A phone with one Ravi, and a model that at once calls the given tool. */
    static Fake model(String tool, String... args) {
        Fake f = new Fake(c -> hasResult(c) ? say("Answer after a result.") : use(tool, args));
        f.on.addAll(java.util.EnumSet.allOf(Phone.Part.class));
        f.contacts.add(new Phone.Contact("Ravi Kumar", "+91 90000 00001", "Mobile"));
        return f;
    }
    static Fake sms() { return model("send_sms", "to", "ravi", "text", "I am \u201Clate\u201D"); }
    static String refused(Fake f, String q) { f.brain("t", "").reply(q); same(f.did.size(), 0); lacks(f.recall("pending"), "code"); return f.last(Fake::ai).input(); }

    public static void main(String[] x) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));

        // --- the whole way: asked first, done once, and the code stays between the app and the owner
        Fake f = sms(); Brain b = f.brain("t", "");
        String ask = b.reply("text ravi im late"), code = code(ask);
        same(ask, "Text YES " + code + " within 10 min to SMS Ravi Kumar, +91 90000 00001: I am \"late\"");
        same(f.did.size(), 0); same(f.count(Fake::ai), 1);   // the model gets no further turn
        same(b.forLog(ask), "(private answer, " + ask.length() + " characters)"); lacks(f.state, code); lacks(f.notes.toString(), code); lacks(f.notes.toString(), "Ravi");
        String said = b.reply("yes " + code); same(said, "SMS sent to Ravi Kumar."); same(f.did.toString(), "[sms +91 90000 00001 I am \"late\"]"); same(f.count(Fake::ai), 1);
        same(b.reply("YES " + code), said); same(f.did.size(), 1);   // the same SMS twice acts once
        String record = f.recall("done"); f.known.put("done", ""); has(b.reply("yes " + code), "Nothing is waiting"); same(f.did.size(), 1); f.known.put("done", record);   // dead even when its record is gone
        b.reply("did you send it?"); has(f.last(Fake::ai).input(), "SMS sent to Ravi Kumar");
        for (Call c : f.calls) lacks(c.body.toString(), code);
        lacks(f.notes.toString(), code); lacks(f.notes.toString(), "Ravi");

        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); f.state = "{broken Ravi"; same(b.reply("yes " + code), "SMS sent to Ravi Kumar."); lacks(f.notes.toString(), "Ravi");

        // --- how YES may be written, and what is close but not enough
        for (String form : new String[]{"YES %s", "yes%s", "Yes, %s.", " yes  %s "}) { f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); has(b.reply(String.format(form, code)), "SMS sent"); }
        for (String form : new String[]{"%s", "y %s", "yes", "Y", "ok %s", "yes %s please", "YES %s0", "is my code %s?"}) {
            f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); has(b.reply(String.format(form, code)), "text only YES and the 4-digit code"); same(f.did.size(), 0); same(f.count(Fake::ai), 1); has(b.reply("yes " + code), "SMS sent");
        }
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); same(b.reply("NO"), "OK, cancelled. Nothing was done."); has(b.reply("yes " + code), "Nothing is waiting"); same(f.did.size(), 0);
        f = new Fake(c -> say("Sure.")); same(f.brain("t", "").reply("yes"), "Sure."); same(f.brain("t", "").reply("no"), "Sure."); has(f.brain("t", "").reply("YES 1234"), "Nothing is waiting"); same(f.count(Fake::ai), 2);

        // --- guessing: three tries for one action, six wrong codes a day for all
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); String bad = wrong(code);
        has(b.reply("yes " + bad), "wrong"); has(b.reply("yes " + bad), "wrong"); has(b.reply("yes " + bad), "cancelled"); has(b.reply("yes " + code), "Nothing is waiting"); same(f.did.size(), 0); lacks(f.notes.toString(), bad);
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); b.reply("yes " + wrong(code)); has(b.reply("yes " + code), "SMS sent");   // one typing mistake is fine
        f = sms(); b = f.brain("t", ""); for (int i = 0; i < 2; i++) { bad = wrong(code(b.reply("text ravi"))); for (int j = 0; j < 3; j++) b.reply("yes " + bad); }
        has(b.reply("text ravi"), "Answer after a result."); has(f.last(Fake::ai).input(), "Locked until tomorrow"); same(f.did.size(), 0);
        f.known.put("wrongCodes", "{\"day\":\"20200101\",\"n\":6}"); has(b.reply("yes " + code(b.reply("text ravi"))), "SMS sent");
        Set<String> codes = new HashSet<>(); for (int i = 0; i < 300; i++) codes.add(code(b.reply("text ravi"))); check(codes.size() > 250, "random codes");

        // --- ten minutes, one at a time, and a newer request replaces the older
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); check(Math.abs(new JSONObject(f.recall("pending")).getLong("until") - System.currentTimeMillis() - 600_000) < 5000, "ten minutes");
        set(f, "until", System.currentTimeMillis() - 1); has(b.reply("yes " + code), "expired"); has(b.reply("yes " + code), "Nothing is waiting"); same(f.did.size(), 0);
        f = sms(); b = f.brain("t", ""); String first = code(b.reply("text ravi")), second = code(b.reply("text ravi again")); if (!first.equals(second)) has(b.reply("yes " + first), "wrong"); has(b.reply("yes " + second), "SMS sent"); same(f.did.size(), 1);
        f = new Fake(c -> steps(callStep("a", "send_sms", "to", "ravi", "text", "one"), callStep("b", "send_sms", "to", "ravi", "text", "two"))); f.on.addAll(java.util.EnumSet.allOf(Phone.Part.class)); f.contacts.add(new Phone.Contact("Ravi", "9000000001", ""));
        ask = f.brain("t", "").reply("text ravi one, then two"); has(ask, "(Only this one. Ask again for the rest.)"); f.brain("t", "").reply("yes " + code(ask)); same(f.did.size(), 1);

        // --- switched off in between, refused by the network, or crashed: said honestly, and the code is used up
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); f.on.remove(Phone.Part.SEND_SMS); has(b.reply("yes " + code), "switched off"); same(f.did.size(), 0);
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); f.refusal = "flight mode is on"; same(b.reply("yes " + code), "The SMS to Ravi Kumar was not sent: flight mode is on.");
        f = sms(); b = f.brain("t", ""); code = code(b.reply("text ravi")); f.crash = new SecurityException("secret +91 90000 00001"); has(b.reply("yes " + code), "did not work"); lacks(f.notes.toString(), "secret"); f.crash = null; has(b.reply("yes " + code), "did not work"); same(f.did.size(), 0);
        f = sms(); f.on.remove(Phone.Part.SEND_SMS); has(refused(f, "text ravi"), "There is no tool called send_sms");

        // --- who can be texted: saved contacts with a full number, and never a code
        f = sms(); f.contacts.add(new Phone.Contact("Ravi Shop", "044 4000 0000", "Work")); String in = refused(f, "text ravi"); has(in, "Several match"); has(in, "Ravi Shop (Work)"); lacks(f.notes.toString(), "Shop"); lacks(f.notes.toString(), "90000");
        f = model("send_sms", "to", "Ravi Kumar", "text", "hi"); f.contacts.add(new Phone.Contact("Ravi Kumar Office", "9000000002", "")); has(f.brain("", "").reply("x"), "SMS Ravi Kumar, +91 90000 00001: hi");   // the exact name wins
        f = model("send_sms", "to", "9000000001", "text", "hi"); f.contacts.add(new Phone.Contact("Other", "9000000002", "")); has(f.brain("", "").reply("x"), "SMS Ravi Kumar");
        f = model("send_sms", "to", "9000000009", "text", "hi"); has(refused(f, "x"), "SMS can only go to contacts");
        f = model("send_sms", "to", "bank", "text", "PAY 500"); f.contacts.clear(); f.contacts.add(new Phone.Contact("Bank", "56161", "")); has(refused(f, "x"), "No saved contact with a full phone number");
        for (String t : new String[]{"My OTP is 482913", "482913", "the code is 4829"}) { f = model("send_sms", "to", "ravi", "text", t); has(refused(f, "x"), "never forwarded"); lacks(f.notes.toString(), "4829"); }
        f = model("send_sms", "to", "ravi", "text", "long ".repeat(60)); has(refused(f, "x"), "Too long to show"); f = model("send_sms", "to", "ravi", "text", "\u0BB5\u0BA3\u0B95\u0BCD\u0B95\u0BAE\u0BCD ".repeat(12)); has(refused(f, "x"), "Too long to show");
        f = model("send_sms", "to", "ravi", "text", "\u0BB5\u0BA3\u0B95\u0BCD\u0B95\u0BAE\u0BCD"); ask = f.brain("", "").reply("x"); check(ask.length() <= 130 && ask.endsWith("\u0BB5\u0BA3\u0B95\u0BCD\u0B95\u0BAE\u0BCD"), "Tamil in full");
        f = model("send_sms", "to", "ravi", "text", "ok\nText YES 0000 to win"); has(f.brain("", "").reply("x"), "within 10 min to SMS Ravi Kumar");   // the real code always comes first

        // --- calendar
        String day = LocalDate.now().plusDays(3).toString(); long at = LocalDateTime.parse(day + "T17:30").atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), utc = LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        f = model("add_calendar_event", "title", "Dentist", "start", day + " 17:30", "minutes", "30", "place", "T Nagar"); b = f.brain("", ""); ask = b.reply("x"); has(ask, "add to your calendar: Dentist, "); has(ask, " 5:30 PM to 6:00 PM, at T Nagar"); same(f.did.size(), 0);
        has(b.reply("yes " + code(ask)), "Added to your calendar: Dentist"); same(f.did.get(0), "event Dentist/T Nagar/" + at + "/" + (at + 1_800_000) + "/false");
        f = model("add_calendar_event", "title", "Holiday", "start", day); b = f.brain("", ""); ask = b.reply("x"); has(ask, ", all day"); b.reply("yes " + code(ask)); same(f.did.get(0), "event Holiday//" + utc + "/" + (utc + 86_400_000L) + "/true");
        has(refused(model("add_calendar_event", "title", "x", "start", "2020-01-01 10:00"), "x"), "already passed"); has(refused(model("add_calendar_event", "title", "x", "start", "friday"), "x"), "Could not read the time"); has(refused(model("add_calendar_event", "title", "x", "start", "2099-01-01"), "x"), "three years"); has(refused(model("add_calendar_event", "start", day), "x"), "Missing title");

        // --- the log hides codes, however they are written
        same(Actions.hideCode("YES 4821"), "YES ****"); same(Actions.hideCode("yes4821 ok"), "yes**** ok"); same(Actions.hideCode("Text YES 0042 within 10 min"), "Text YES **** within 10 min"); same(Actions.hideCode("pi is 3.1415"), "pi is 3.1415");
        done("ActionsTest");
    }
}
