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

/** The list of reminders. The phone only has to wake the app for the next one. */
final class Reminders {
    static final int MAX = 50;                                  // a faked SMS must not be able to book hundreds of texts
    static final long TOO_LATE_MS = 24 * 3600_000L, LATE_MS = 10 * 60_000L;
    private static final String MEMORY = "reminders";
    private static final Object LOCK = new Object();

    static final class Item {
        final int id; final long at; final String text;
        Item(int id, long at, String text) { this.id = id; this.at = at; this.text = text; }
        String line() { return "#" + id + " " + when(at) + ": " + text; }
    }

    private final Brain.Store store; private final Phone phone;
    Reminders(Brain.Store store, Phone phone) { this.store = store; this.phone = phone; }

    /** Soonest first. */
    List<Item> all() {
        List<Item> items = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.recall(MEMORY));
            for (int i = 0; i < a.length(); i++) items.add(new Item(a.getJSONObject(i).getInt("id"), a.getJSONObject(i).getLong("at"), a.getJSONObject(i).getString("text")));
        } catch (org.json.JSONException e) {
            return new ArrayList<>();   // nothing saved yet
        }
        Collections.sort(items, (x, y) -> Long.compare(x.at, y.at));
        return items;
    }

    Item add(String text, long at) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all();
            int id = 1;
            for (Item i : items) {
                if (i.at == at && i.text.equals(text)) return i;   // Android ran the same question twice
                id = Math.max(id, i.id + 1);
            }
            if (items.size() >= MAX) throw new Tool.Problem("There are already " + MAX + " reminders. Cancel some first.");
            Item added = new Item(id, at, text);
            items.add(added);
            save(items);
            return added;
        }
    }

    boolean remove(int id) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all();
            boolean found = items.removeIf(i -> i.id == id);
            if (found) save(items);
            return found;
        }
    }

    /** Takes out what is due by now. Each one is returned once, so it cannot be sent twice. */
    List<Item> takeDue(long now) throws Exception {
        synchronized (LOCK) {
            List<Item> items = all(), due = new ArrayList<>();
            for (Item i : items) if (i.at <= now) due.add(i);
            items.removeAll(due);
            save(items);
            return due;
        }
    }

    /** The SMS for a due reminder. Null if it is more than a day late, when it would only confuse. */
    static String sms(Item i, long now) {
        if (now - i.at > TOO_LATE_MS) return null;
        return Brain.fit("Reminder: " + Brain.toSmsText(i.text) + (now - i.at > LATE_MS ? " (was due " + when(i.at) + ")" : ""));
    }

    private void save(List<Item> items) throws Exception {
        JSONArray a = new JSONArray();
        long next = 0;
        for (Item i : items) {
            a.put(new JSONObject().put("id", i.id).put("at", i.at).put("text", i.text));
            if (next == 0 || i.at < next) next = i.at;
        }
        store.remember(MEMORY, a.toString());
        phone.wakeAt(next);
    }

    static String when(long at) { return DateTimeFormatter.ofPattern("EEE d MMM h:mm a", Locale.ENGLISH).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())); }
}
