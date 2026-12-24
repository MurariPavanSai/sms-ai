package com.murari.smsai;

import org.json.JSONArray;
import org.json.JSONObject;

/** Something the model may ask the app to do. The app decides whether and how it happens. */
abstract class Tool {
    /** What the model gets back, and a short note for the log. */
    static final class Out {
        final String text, via;
        final boolean ends;     // the app answers the owner itself, so the model is not asked again
        final boolean enough;   // the same, but only if nothing else was asked for at the same time. The text is what the owner gets
        Out(String text, String via) { this(text, via, false); }
        Out(String text, String via, boolean ends) { this(text, via, ends, false); }
        private Out(String text, String via, boolean ends, boolean enough) { this.text = text; this.via = via; this.ends = ends; this.enough = enough; }
        static Out enough(String text, String via) { return new Out(text, via, false, true); }
    }

    /** A failure the model may be told about, so it can try something else. */
    static final class Problem extends Exception {
        final String log;   // for the log, when the message itself holds names or numbers
        Problem(String m) { this(m, m); }
        Problem(String m, String log) { super(m); this.log = log; }
    }

    final String name, description;
    final JSONObject parameters;
    boolean outside, personal, removes, plans, looks;

    /** Returns text written by other people. */
    Tool outside() { outside = true; return this; }
    /** Returns or uses private data, so the answer is not written to the log. */
    Tool personal() { personal = true; return this; }
    /** Deletes something. Not allowed once text from outside was read, because that text could have asked for it. */
    Tool removes() { removes = true; return this; }
    /** Books work for later. Not allowed once text from outside was read, because that text could have asked for it. */
    Tool plans() { plans = true; return this; }
    /** Only looks something up, so a task may use it while nobody is watching. Tools without this mark are never given to a task. */
    Tool looks() { looks = true; return this; }

    /** params: name, description, name, description... The first `required` of them must be given. */
    Tool(String name, String description, int required, String... params) {
        this.name = name;
        this.description = description;
        try {
            JSONObject properties = new JSONObject();
            JSONArray must = new JSONArray();
            for (int i = 0; i < params.length; i += 2) {
                properties.put(params[i], new JSONObject().put("type", "string").put("description", params[i + 1]));
                if (i / 2 < required) must.put(params[i]);
            }
            parameters = new JSONObject().put("type", "object").put("properties", properties).put("required", must);
        } catch (org.json.JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }

    abstract Out run(JSONObject args, long deadline) throws Exception;

    static long left(long deadline) { return Math.max(1, deadline - System.currentTimeMillis()); }

    static String need(JSONObject args, String key) throws Problem {
        String v = args.optString(key, "").trim();
        if (v.isEmpty()) throw new Problem("Missing " + key);
        return v;
    }
}
