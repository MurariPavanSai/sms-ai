package com.murari.smsai;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.json.JSONObject;

/**
 * What a caller may hand over during a voice call. The number of a caller can be faked, so nothing private is ever said on the call:
 * the caller only hears that it was passed on, and every result goes by SMS to the saved number.
 */
final class Handover {
    static final int A_CALL = 3, A_DAY = 10;

    /** How it leaves the call. An interface, so tests can fake it. */
    interface Desk { void text(String sms) throws Exception; void ask(String request) throws Exception; }

    private final Brain.Store store; private final Desk desk;
    private final List<String> done = new ArrayList<>();

    Handover(Brain.Store store, Desk desk) { this.store = store; this.desk = desk; }

    List<Tool> tools() {
        return Arrays.asList(
                new Tool("text_to_caller", "Sends an SMS to the caller's own phone with something you said on this call, such as an address, a phone number or a list. Only when they ask for it.", 1,
                        "text", "The complete text. Plain, at most 280 characters.") {
                    @Override Out run(JSONObject args, long deadline) throws Exception {
                        String text = Brain.fit("From your call: " + Brain.toSmsText(need(args, "text")));   // the owner can tell if they never called
                        return pass(text, () -> desk.text(text), "It is on its way to their phone as an SMS.");
                    }
                },
                new Tool("do_by_text", "Hands a request to the caller's SMS assistant, which does it and texts them the result. It can research something for several minutes, look something up at set times, tell them when something happens, set reminders, save notes, read their calendar, contacts and messages, and prepare an SMS to a contact. Use it for everything that takes long, happens later or is private.", 1,
                        "request", "The whole request in the caller's words and language, understandable without this call, with all names, days, times and conditions.") {
                    @Override Out run(JSONObject args, long deadline) throws Exception {
                        String request = Brain.shorten(need(args, "request"), 600);
                        return pass(request, () -> desk.ask(request), "Passed on. You will not learn the result: it goes to their phone as an SMS. Tell them that. If it reaches other people, the SMS asks them to confirm with a code.");
                    }
                });
    }

    private interface Step { void run() throws Exception; }

    private synchronized Tool.Out pass(String what, Step step, String said) throws Exception {
        if (done.contains(what)) return new Tool.Out(said, "handed over before");   // the voice model sometimes asks twice
        if (done.size() >= A_CALL) throw new Tool.Problem("Not passed on: " + A_CALL + " requests in one call is the limit. Tell them to text the rest.");
        String today = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
        JSONObject used = Brain.json(store.recall("handedOver"));
        int n = today.equals(used.optString("day")) ? used.optInt("n") : 0;
        if (n >= A_DAY) throw new Tool.Problem("Not passed on: the limit for requests from calls is reached for today. Tell them to text it.");
        store.remember("handedOver", new JSONObject().put("day", today).put("n", n + 1).toString());
        done.add(what);
        step.run();
        return new Tool.Out(said, "goes on by SMS");
    }
}
