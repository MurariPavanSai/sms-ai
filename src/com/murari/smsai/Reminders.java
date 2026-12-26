package com.murari.smsai;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/** Reminders and tasks, in one list, so that a number means one thing. The phone only has to wake the app for the next one. */
final class Reminders {
    static final int MAX = 50, MAX_TASKS = 10, MAX_WATCHES = 3, MAX_ENDED = 5;   // a faked SMS must not be able to book hundreds of texts
    static final long TOO_LATE_MS = 24 * 3600_000L, LATE_MS = 10 * 60_000L, LOOK_AGAIN_MS = 30 * 60_000L;
    private static final String MEMORY = "reminders", LAST = "lastReminder", ENDED = "endedTasks";
    private static final Object LOCK = new Object();

    /** REMIND texts the owner's own words. The others are tasks: they look something up and text what they found, see Tasks. */
    enum Kind { REMIND, LOOKUP, WATCH, RESEARCH, STORY }

    static final class Item {
        final int id, tries; final Kind kind; final long at, until; final String text, every, last;
        Item(int id, long at, String text) { this(id, Kind.REMIND, at, text, "", 0, 0, ""); }
        /** every: see Every. until: when a WATCH gives up. tries: how often a task was started without success. last: how the last run went, for the screen. */
        Item(int id, Kind kind, long at, String text, String every, long until, int tries, String last) { this.id = id; this.kind = kind; this.at = at; this.text = text; this.every = every; this.until = until; this.tries = tries; this.last = last; }
        boolean task() { return kind != Kind.REMIND; }
        String line() {
            return "#" + id + " " + (kind == Kind.RESEARCH ? "research, under way" : kind == Kind.STORY ? "deep research, under way" : kind == Kind.WATCH ? "watching until " + day(until) : (every.isEmpty() ? when(at) : Every.words(every)) + (kind == Kind.LOOKUP ? ", look up" : "")) + ": " + text;
        }
    }

    private final Brain.Store store; private final Phone phone;
    Reminders(Brain.Store store, Phone phone) { this.store = store; this.phone = phone; }

    /** Soonest first. */
    List<Item> all() {
        List<Item> items = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.recall(MEMORY));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                items.add(new Item(o.getInt("id"), Kind.valueOf(o.optString("kind", "REMIND")), o.getLong("at"), o.getString("text"), o.optString("every"), o.optLong("until"), o.optInt("tries"), o.optString("last")));
            }
        } catch (org.json.JSONException e) {
            return new ArrayList<>();   // nothing saved yet
        }
        Collections.sort(items, (x, y) -> Long.compare(x.at, y.at));
        return items;
    }

    Item find(int id) {
        for (Item i : all()) if (i.id == id) return i;
        return null;
    }

    Item add(String text, long at) throws Exception { return add(Kind.REMIND, text, at, "", 0); }

    Item add(Kind kind, String text, long at, String every, long until) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all();
            int tasks = 0, watches = 0;
            for (Item i : items) {
                boolean sameTime = i.at == at || kind == Kind.WATCH || kind == Kind.RESEARCH || kind == Kind.STORY;   // these start when they are asked for
                if (i.kind == kind && i.text.equals(text) && i.every.equals(every) && sameTime) return i;   // Android ran the same question twice
                if (i.task()) tasks++;
                if (i.kind == Kind.WATCH) watches++;
            }
            if (items.size() >= MAX) throw new Tool.Problem("There are already " + MAX + " reminders. Cancel some first.");
            if (kind != Kind.REMIND && tasks >= MAX_TASKS) throw new Tool.Problem("There are already " + MAX_TASKS + " tasks, which is the limit. The user can end one: TASKS lists them, STOP and a number ends one.");
            if (kind == Kind.WATCH && watches >= MAX_WATCHES) throw new Tool.Problem("Already watching for " + MAX_WATCHES + " things, which is the limit. The user can end one: TASKS lists them, STOP and a number ends one.");
            Item added = new Item(number(items), kind, at, text, every, until, 0, "");
            items.add(added);
            save(items);
            return added;
        }
    }

    /** Small numbers, which are easy to type, but not one that was just used: its work could still be under way. */
    private int number(List<Item> items) {
        String last = store.recall(LAST);
        int id = last.isEmpty() ? 0 : Integer.parseInt(last);
        boolean taken;
        do {
            id = id % 99 + 1;
            taken = false;
            for (Item i : items) taken |= i.id == id;
        } while (taken);
        store.remember(LAST, String.valueOf(id));
        return id;
    }

    /** The owner ends it. */
    boolean remove(int id) throws Exception { return remove(id, "stopped"); }

    private boolean remove(int id, String how) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all();
            Item gone = null;
            for (Item i : items) if (i.id == id) gone = i;
            if (gone == null) return false;
            items.remove(gone);
            save(items);
            if (gone.kind == Kind.STORY) store.remember(Tasks.STORY + id, "");   // what was collected so far
            if (gone.task()) {
                JSONArray kept = new JSONArray().put(new JSONObject().put("text", "#" + id + " " + gone.text).put("how", stamp(how)));
                List<String[]> old = ended();
                for (int i = 0; i < old.size() && i < MAX_ENDED - 1; i++) kept.put(new JSONObject().put("text", old.get(i)[0]).put("how", old.get(i)[1]));
                store.remember(ENDED, kept.toString());
            }
            return true;
        }
    }

    /** The tasks that ended last, newest first: what it was, and how it ended. */
    List<String[]> ended() {
        List<String[]> e = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.recall(ENDED));
            for (int i = 0; i < a.length(); i++) e.add(new String[]{a.getJSONObject(i).getString("text"), a.getJSONObject(i).getString("how")});
        } catch (org.json.JSONException x) { /* none yet */ }
        return e;
    }
    static void forgetEnded(Brain.Store store) { store.remember(ENDED, ""); }
    private static String stamp(String how) { return when(System.currentTimeMillis()) + ", " + how; }

    /** Gives a task another time. how: how this run went. Null if the owner has stopped it. */
    Item move(Item task, long at, int tries, String how) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all();
            for (int i = 0; i < items.size(); i++) {
                Item x = items.get(i);
                if (x.id != task.id) continue;
                Item moved = new Item(x.id, x.kind, at, x.text, x.every, x.until, tries, how.isEmpty() ? x.last : stamp(how));
                items.set(i, moved);
                save(items);
                return moved;
            }
            return null;
        }
    }

    /** A task is over, at least for this time. False if the owner has stopped it, so that nothing more may be sent. */
    boolean finish(Item task, long now, String how) throws Exception { return task.every.isEmpty() ? remove(task.id, how) : move(task, Every.next(task.every, now), 0, how) != null; }

    /** Takes out the reminders that are due by now. Each one is returned once, so it cannot be sent twice. Repeating ones get their next time. */
    List<Item> takeDue(long now) throws Exception {
        synchronized (LOCK) {
            List<Item> due = new ArrayList<>(), left = new ArrayList<>();
            for (Item i : all()) {
                if (i.task() || i.at > now) { left.add(i); continue; }
                due.add(i);
                if (!i.every.isEmpty()) left.add(new Item(i.id, i.kind, Every.next(i.every, now), i.text, i.every, 0, 0, stamp(now - i.at > TOO_LATE_MS ? "missed" : "sent")));
            }
            save(left);
            return due;
        }
    }

    /** Tasks whose time has come. They stay in the list until they are done, so a restart in between loses none. */
    List<Item> dueTasks(long now) {
        List<Item> due = new ArrayList<>();
        for (Item i : all()) if (i.task() && i.at <= now) due.add(i);
        return due;
    }

    /** The SMS for a due reminder. Null if it is more than a day late, when it would only confuse. */
    static String sms(Item i, long now) {
        if (now - i.at > TOO_LATE_MS) return null;
        return Brain.fit("Reminder: " + Brain.toSmsText(i.text) + (now - i.at > LATE_MS ? " (was due " + when(i.at) + ")" : ""));
    }

    private void save(List<Item> items) throws Exception {
        JSONArray a = new JSONArray();
        for (Item i : items) {
            JSONObject o = new JSONObject().put("id", i.id).put("at", i.at).put("text", i.text);
            if (i.task()) o.put("kind", i.kind.name());
            if (!i.every.isEmpty()) o.put("every", i.every);
            if (i.until > 0) o.put("until", i.until);
            if (i.tries > 0) o.put("tries", i.tries);
            if (!i.last.isEmpty()) o.put("last", i.last);
            a.put(o);
        }
        store.remember(MEMORY, a.toString());
        wake(items, 0);
    }

    /** Books the alarm again, after the due tasks were started. If one of them gets lost, this alarm finds it. */
    void book(long now) { synchronized (LOCK) { wake(all(), now); } }

    /** started: tasks due by then are already being worked on. 0 if none is. */
    private void wake(List<Item> items, long started) {
        long next = 0;
        for (Item i : items) {
            if (!phone.on(i.task() ? Phone.Part.TASKS : Phone.Part.REMINDERS)) continue;   // stays saved, and goes on when it is switched on again
            long at = i.task() && i.at <= started ? started + LOOK_AGAIN_MS : i.at;
            if (next == 0 || at < next) next = at;
        }
        phone.wakeAt(next);
    }

    static String when(long at) { return format("EEE d MMM h:mm a", at); }
    static String day(long at) { return format("EEE d MMM", at); }
    private static String format(String pattern, long at) { return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())); }
}
