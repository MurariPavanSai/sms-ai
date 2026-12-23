package com.murari.smsai;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONObject;

/**
 * Actions that reach other people or change something. SMS senders can be faked, so the model can only prepare one.
 * The app texts the exact action and a random code to the saved number, and only "YES code" runs what was prepared.
 * The code never enters the conversation, so the model cannot see or repeat it.
 */
final class Actions {
    static final long VALID_MS = 10 * 60_000L;
    static final int TRIES = 3, WRONG_A_DAY = 6;   // six guesses in 10,000 a day, however many actions a faked sender asks for
    private static final String PENDING = "pending", DONE = "done", WRONG = "wrongCodes";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Object LOCK = new Object();
    private static final Pattern YES = Pattern.compile("(?i)yes\\W*(\\d{4})\\W*"), ALMOST = Pattern.compile("(?i)y(es)?\\W*(\\d[\\d ]{0,9})?\\W*"), CODE_IN_TEXT = Pattern.compile("(?i)\\b(y(?:es)?\\W*)\\d{3,6}\\b");

    private final Brain.Store store; private final Phone phone;
    private String message, what;   // set once an action was prepared for this question
    private boolean more;

    Actions(Brain.Store store, Phone phone) { this.store = store; this.phone = phone; }

    /** The app's own question to the owner, with the code. Null if nothing was prepared. */
    String message() {
        String all = message + " (Only this one. Ask again for the rest.)";
        return message == null ? null : more && all.length() <= Brain.limit(all) ? all : message;
    }
    /** The same without the code, for the conversation. */
    String what() { return what; }

    /** action: what to run later, exactly. what: the same in words, for the owner, such as "send this SMS to ...". */
    void prepare(Phone.Part part, JSONObject action, String what) throws Exception {
        synchronized (LOCK) {
            if (message != null) { more = true; throw new Tool.Problem("Only one action at a time. The first one is waiting for the user."); }
            if (wrongToday() >= WRONG_A_DAY) throw new Tool.Problem("Locked until tomorrow, because too many wrong codes came in today. Tell the user.");
            String code;
            do code = String.format(Locale.ROOT, "%04d", RANDOM.nextInt(10_000)); while (code.equals(read(DONE).optString("code")));
            String ask = "Text YES " + code + " within 10 min to " + what;
            int over = ask.length() - Brain.limit(ask);   // the owner must see all of it
            if (over > 0) throw new Tool.Problem("Too long to show the user in full. Shorten it by " + (over + 5) + " characters.");
            store.remember(PENDING, new JSONObject().put("code", code).put("until", System.currentTimeMillis() + VALID_MS).put("tries", 0)
                    .put("part", part.name()).put("what", what).put("action", action).toString());
            this.message = ask;
            this.what = what;
        }
    }

    /** The reply to a YES or NO, or null if this text is something else and may go to the model. */
    String answer(String sms) throws Exception {
        String text = sms.trim();
        JSONObject ready, action;
        String code;
        synchronized (LOCK) {
            ready = read(PENDING);
            boolean waiting = ready.has("code") && System.currentTimeMillis() < ready.getLong("until");
            Matcher yes = YES.matcher(text);
            if (!yes.matches()) {
                boolean almost = ALMOST.matcher(text).matches();
                if (!waiting) return almost && text.matches(".*\\d.*") ? "Nothing is waiting for a YES. Nothing was done." : null;
                if (text.matches("(?i)(no|cancel|stop)[.!]?")) { store.remember(PENDING, ""); return "OK, cancelled. Nothing was done."; }
                // The code must not reach the model, not even in a message that is not a proper YES.
                if (almost || Pattern.compile("(?<!\\d)" + ready.getString("code") + "(?!\\d)").matcher(text).find()) return "To confirm, text only YES and the 4-digit code. To cancel, text NO.";
                return null;
            }
            code = yes.group(1);
            JSONObject done = read(DONE);
            if (code.equals(done.optString("code")) && System.currentTimeMillis() < done.optLong("until")) return done.getString("said");   // the same SMS came twice: never act twice
            if (!ready.has("code")) return "Nothing is waiting for a YES. Nothing was done.";
            if (!waiting) { store.remember(PENDING, ""); return "That code has expired, so nothing was done. Send your request again."; }
            if (!code.equals(ready.getString("code"))) {
                int tries = ready.getInt("tries") + 1, wrong = wrongToday() + 1;
                store.remember(WRONG, new JSONObject().put("day", today()).put("n", wrong).toString());
                boolean stop = tries >= TRIES || wrong >= WRONG_A_DAY;
                store.remember(PENDING, stop ? "" : ready.put("tries", tries).toString());
                store.note("A wrong confirmation code came in");
                return stop ? "Wrong code again, so the request was cancelled. Nothing was done." : "That code is wrong. Nothing was done. Check it and text YES and the code again.";
            }
            store.remember(PENDING, "");   // used up before it runs, so that nothing can run it a second time
            action = ready.getJSONObject("action");
            store.remember(DONE, new JSONObject().put("code", code).put("until", System.currentTimeMillis() + VALID_MS).put("said", "That code was already used. Check whether it was done before you ask again.").toString());
        }
        String said;
        Phone.Part part = Phone.Part.valueOf(ready.getString("part"));
        long t = System.currentTimeMillis();
        try {
            said = phone.on(part) ? run(part, action) : part.label + " is switched off now, so nothing was done.";
            store.note("Confirmed with a code: " + part.label + ", " + Agent.sec(System.currentTimeMillis() - t));
        } catch (Exception e) {
            store.note(part.label + " failed: " + e.getClass().getSimpleName());   // the message could contain private text
            said = e instanceof Tool.Problem ? "Not done: " + e.getMessage() : "That did not work, and the code is used up. Ask again to retry.";
        }
        what = ready.getString("what");
        store.remember(DONE, new JSONObject().put("code", code).put("until", System.currentTimeMillis() + VALID_MS).put("said", said).toString());
        return said;
    }

    private String run(Phone.Part part, JSONObject a) throws Exception {
        String why;
        switch (part) {
            case SEND_SMS:
                why = phone.sendSms(a.getString("number"), a.getString("text"));
                return why == null ? "SMS sent to " + a.getString("name") + "." : "The SMS to " + a.getString("name") + " was not sent: " + why + ".";
            case REPLY:
                why = phone.reply(a.getString("key"), a.getString("name"), a.getString("text"));
                return why == null ? "Your reply to " + a.getString("name") + " was handed to " + a.getString("app") + "." : "Not replied: " + why + ".";
            case ADD_EVENT:
                phone.addEvent(a.getString("title"), a.getString("place"), a.getLong("begin"), a.getLong("end"), a.getBoolean("allDay"));
                return "Added to your calendar: " + a.getString("shown") + ".";
            default:
                throw new IllegalStateException("not an action");
        }
    }

    private int wrongToday() { JSONObject w = read(WRONG); return today().equals(w.optString("day")) ? w.optInt("n") : 0; }
    private static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()); }
    private JSONObject read(String name) {
        try { return new JSONObject(store.recall(name)); } catch (org.json.JSONException e) { return new JSONObject(); }
    }

    /** For the log. */
    static String hideCode(String s) { return CODE_IN_TEXT.matcher(s).replaceAll("$1****"); }
}
