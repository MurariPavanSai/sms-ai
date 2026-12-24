package com.murari.smsai;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.json.JSONObject;

/** Lets the model use tools until it answers. The limits on rounds and time are kept here, not left to the model. */
final class Agent {
    static final int MAX_CALLS = 4;   // calls the model may make at once

    /**
     * inAll: tool calls in one question, because the free searches of a month are limited. answerMs is kept back for the final answer.
     * least: with fewer calls than this, an answer is sent back with the request to look further. Quick models like to stop after one search.
     */
    static final class Limits {
        static final Limits QUESTION = new Limits(5, 0, 20, 60_000, 15_000, 15_000), LOOKUP = new Limits(6, 0, 10, 90_000, 20_000, 15_000), WATCH = new Limits(6, 1, 10, 90_000, 20_000, 15_000), RESEARCH = new Limits(10, 8, 24, 240_000, 45_000, 20_000);
        final int rounds, least, inAll; final long ms, answerMs, toolMs;
        Limits(int rounds, int least, int inAll, long ms, long answerMs, long toolMs) { this.rounds = rounds; this.least = least; this.inAll = inAll; this.ms = ms; this.answerMs = answerMs; this.toolMs = toolMs; }
        Limits within(long ms, long answerMs) { return ms <= 0 ? this : new Limits(rounds, least, inAll, ms, answerMs, toolMs); }
    }

    static final class Call {
        final String id, name; final JSONObject args;
        Call(String id, String name, JSONObject args) { this.id = id; this.name = name; this.args = args == null ? new JSONObject() : args; }
    }
    static final class Result {
        final Call call; final String text; final boolean error, ends, enough;
        Result(Call call, String text, boolean error) { this(call, text, error, false, false); }
        Result(Call call, String text, boolean error, boolean ends, boolean enough) { this.call = call; this.text = text; this.error = error; this.ends = ends; this.enough = enough; }
    }
    /** Either calls to run, or the final text. */
    static final class Turn {
        final String text, model; final List<Call> calls;
        Turn(String text, List<Call> calls, String model) { this.text = text; this.calls = calls; this.model = model; }
    }
    interface Chat {
        Turn next(boolean mayUseTools, long deadline) throws Exception;
        void add(List<Result> results) throws Exception;
        /** Answers the model's last text, so that it goes on. */
        void push(String text) throws Exception;
    }
    private static final int PUSHES = 3;   // a model that finds nothing more to look up may then answer

    static final String NO_MODEL = "no model";   // the raw result was sent, because no model finished
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    private final Chat chat; private final List<Tool> tools; private final Brain.Store store;
    private final Limits limits; private final long deadline;
    private final Set<String> done = new HashSet<>();
    private final StringBuilder steps = new StringBuilder();
    private final StringBuilder findings = new StringBuilder();
    private String found = "", ended;
    private int used, pushed;
    private boolean outsideRead, calledIn;
    private volatile boolean personal;

    Agent(Chat chat, List<Tool> tools, Brain.Store store, Limits limits) {
        this.chat = chat; this.tools = tools; this.store = store; this.limits = limits;
        this.deadline = System.currentTimeMillis() + limits.ms;
    }

    /** The request comes from a voice call: written down by a voice model that may have read web pages, and the caller's number can be faked. So nothing may be deleted. */
    Agent calledIn(boolean yes) { calledIn = yes; return this; }

    /** Everything the tools returned. */
    String findings() { return findings.toString(); }

    /** True once a tool with private data was used. */
    boolean personal() { return personal; }

    /** What happened and how long it took, for the log. */
    String steps() { return steps.toString(); }

    Turn run() throws Exception {
        try {
            for (int round = 0; ; round++) {
                boolean last = round >= limits.rounds || used >= limits.inAll || deadline - System.currentTimeMillis() <= limits.answerMs;
                long t = System.currentTimeMillis();
                Turn turn = timed(() -> chat.next(!last, deadline), deadline - t);
                step("AI", t);
                boolean noPage = limits.least > 1 && steps.indexOf("read_page") < 0;   // search results are only short extracts
                if (!last && turn.calls.isEmpty() && (used < limits.least || noPage) && pushed++ < PUSHES) {
                    chat.push(used == 0 ? "You have not looked anything up yet. Use the tools now, then answer again."
                            : "Not enough yet: only " + used + " look-ups so far" + (noPage ? ", and not one page was opened. Open the two or three best pages from the results with read_page now" : "") + ". Check your main points in other sources, and look for alternatives and for anything newer. Ask for several tools at once, then answer again.");
                    continue;
                }
                if (last || turn.calls.isEmpty()) {
                    if (turn.text.isEmpty()) throw new IllegalStateException("The AI returned an empty answer");
                    return turn;
                }
                List<Result> results = runTools(turn.calls);
                if (ended != null) return new Turn(ended, new ArrayList<>(), turn.model);
                chat.add(results);
            }
        } catch (Exception e) {
            if (found.isEmpty()) throw e;   // nothing to offer: the caller explains the problem
            store.note("Sent the raw result, because the AI did not finish: " + e.getMessage());
            return new Turn("The AI did not finish. It found: " + found, new ArrayList<>(), NO_MODEL);
        }
    }

    private List<Result> runTools(List<Call> calls) {
        long until = Math.min(deadline - limits.answerMs, System.currentTimeMillis() + limits.toolMs);
        List<Future<Result>> running = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            Call c = calls.get(i);
            String refuse = i >= MAX_CALLS ? "Not run: too many calls at once."
                    : used >= limits.inAll ? "Not run: that was the last allowed call. Answer with what you have."
                    : until - System.currentTimeMillis() < 200 ? "Not run: out of time. Answer with what you have."
                    : !done.add(c.name + c.args) ? "Not run: same call as before. Use the result you already have." : null;
            if (refuse == null) used++;
            running.add(POOL.submit(() -> refuse != null ? new Result(c, refuse, true) : runOne(c, until)));
        }
        List<Result> results = new ArrayList<>();
        List<String> said = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            Result r;
            try { r = running.get(i).get(); } catch (Exception e) { r = new Result(calls.get(i), "Failed.", true); }
            if (!r.error && found.isEmpty()) found = r.text;
            if (r.ends) ended = r.text;
            if (r.enough) said.add(r.text);
            if (!r.error) findings.append(r.call.name).append(' ').append(r.call.args).append(":\n").append(r.text).append("\n\n");
            results.add(r);
        }
        if (ended == null && !results.isEmpty() && said.size() == results.size()) ended = String.join("\n", said);
        for (Result r : results) for (Tool x : tools) if (x.outside && x.name.equals(r.call.name) && !r.error) outsideRead = true;
        return results;
    }

    private Result runOne(Call c, long until) {
        long t = System.currentTimeMillis();
        Tool tool = null;
        for (Tool x : tools) if (x.name.equals(c.name)) tool = x;
        String what = Brain.shorten(c.args.optString("query", c.args.optString("url", c.args.optString("place", ""))), 120);
        try {
            if (tool == null) throw new Tool.Problem("There is no tool called " + Brain.shorten(c.name, 40));
            if (tool.removes && outsideRead) throw new Tool.Problem("Not allowed after reading text from outside. Tell the user to ask for this in a message of its own.");
            if (tool.removes && calledIn) throw new Tool.Problem("Not allowed for a request from a call. Tell the user to text this instead.");
            if (tool.plans && outsideRead) throw new Tool.Problem("Not allowed after reading text from outside. Tell the user to ask for this in a message of its own.");
            personal |= tool.personal;
            final Tool chosen = tool;
            Tool.Out out = timed(() -> chosen.run(c.args, until), until - t);
            store.note(step(c.name, t) + " via " + out.via + (what.isEmpty() ? "" : ": " + what));
            return new Result(c, out.text, false, out.ends, out.enough);
        } catch (Exception e) {
            String why = e instanceof SocketTimeoutException ? "It took too long." : e instanceof java.io.IOException ? "Could not connect." : e instanceof Tool.Problem ? e.getMessage() : "It failed.";
            store.note(step(c.name, t) + " failed: " + (e instanceof Tool.Problem ? ((Tool.Problem) e).log : tool != null && tool.personal ? e.getClass().getSimpleName() : e.toString()) + (what.isEmpty() ? "" : " (" + what + ")"));
            return new Result(c, why, true);
        }
    }

    private synchronized String step(String name, long since) {
        String s = name + " " + sec(System.currentTimeMillis() - since);
        steps.append(steps.length() == 0 ? "" : " > ").append(s);
        return s;
    }

    /** Runs something, but never waits longer than this, even if a server sends its answer drop by drop. */
    static <T> T timed(Callable<T> work, long ms) throws Exception {
        Future<T> f = POOL.submit(work);
        try {
            return f.get(Math.max(1, ms), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            throw new SocketTimeoutException("Stopped after " + sec(ms));
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    static String sec(long ms) { return ms < 9950 ? String.format(Locale.ROOT, "%.1fs", ms / 1000.0) : Math.round(ms / 1000.0) + "s"; }
}
