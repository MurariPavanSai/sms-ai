package com.murari.smsai;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** The tools that work on the phone itself. A tool that is switched off is not offered to the model at all, so it cannot be used. */
final class PhoneTools {
    private static final long DAY = 24 * 3600_000L;
    private static final int MAX_NOTES = 200, MAX_NOTE = 500;
    private static final Object NOTES_LOCK = new Object();
    static final String REPEAT = "Only if it repeats: daily, weekdays, weekends, weekly, monthly, or days such as mon,thu. Leave out for once.";

    static List<Tool> all(Phone phone, Brain.Store store, Actions actions) {
        List<Tool> t = new ArrayList<>();
        if (phone.on(Phone.Part.REMINDERS)) t.add(setReminder(phone, store));
        if (phone.on(Phone.Part.TASKS)) t.addAll(Tasks.tools(phone, store));
        if (phone.on(Phone.Part.REMINDERS) || phone.on(Phone.Part.TASKS)) { t.add(listReminders(phone, store).looks()); t.add(cancelReminder(phone, store).removes()); }
        if (phone.on(Phone.Part.NOTES)) { t.add(saveNote(store)); t.add(listNotes(store).looks()); t.add(deleteNote(store).removes()); }
        if (phone.on(Phone.Part.STATUS)) t.add(status(phone).looks());
        if (phone.on(Phone.Part.CONTACTS)) t.add(findContact(phone).outside().personal());
        if (phone.on(Phone.Part.CALENDAR)) t.add(readCalendar(phone).outside().personal().looks());
        if (phone.on(Phone.Part.CALLS)) t.add(missedCalls(phone).outside().personal().looks());
        t.addAll(ActionTools.all(phone, actions));
        return t;
    }

    private static Tool setReminder(Phone phone, Brain.Store store) {
        return new Tool("set_reminder", "Texts the user at a given time. Give either at or in_minutes. If they gave no time at all, do not guess: ask when.", 1,
                "text", "What to remind them of, in their words, without the time.",
                "at", "Local date and time as yyyy-MM-dd HH:mm, 24-hour clock. For a time without a day, use the next time it occurs.",
                "in_minutes", "For 'in 20 minutes' or 'in 2 hours': the number of minutes from now.",
                "repeat", REPEAT) {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String text = Brain.shorten(need(args, "text").replaceAll("\\s+", " "), 250);
                long now = System.currentTimeMillis(), at = time(args, now);
                String every = Every.rule(args.optString("repeat", ""), at);
                at = first(at, every, now);
                Reminders.Item i = new Reminders(store, phone).add(Reminders.Kind.REMIND, text, at, every, 0);
                return new Out("Done. Reminder #" + i.id + " is set for " + (every.isEmpty() ? Reminders.when(at) : Every.words(every) + ", first on " + Reminders.day(at)) + ": " + text + ". Tell the user this day and time.", "this phone");
            }
        };
    }

    /** Checks the time. If it repeats, this is the next time that fits, whatever day was given. */
    static long first(long at, String every, long now) throws Tool.Problem {
        if (!every.isEmpty()) return Every.next(every, Math.max(now, Math.min(at, now + 366 * DAY) - 1));
        if (at <= now) throw new Tool.Problem("That time has already passed. It is now " + Reminders.when(now) + ".");
        if (at > now + 366 * DAY) throw new Tool.Problem("That is more than a year away. It can be at most a year ahead.");
        return at;
    }

    static long time(JSONObject args, long now) throws Tool.Problem {
        String minutes = args.optString("in_minutes", "").trim(), at = args.optString("at", "").trim();
        try {
            if (!minutes.isEmpty()) return now + Math.round(Double.parseDouble(minutes) * 60_000);
            if (at.isEmpty()) throw new Tool.Problem("Give a time: at or in_minutes.");
            at = at.replace('T', ' ');
            return LocalDateTime.parse(Brain.shorten(at, 16), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (DateTimeException | NumberFormatException e) {
            throw new Tool.Problem("Could not read that time. Use yyyy-MM-dd HH:mm, or a number of minutes.");
        }
    }

    private static Tool listReminders(Phone phone, Brain.Store store) {
        return new Tool("list_reminders", "Lists the reminders and tasks that are still to come, with their numbers.", 0) {
            @Override Out run(JSONObject args, long deadline) {
                StringBuilder b = new StringBuilder();
                for (Reminders.Item i : new Reminders(store, phone).all()) b.append(i.line()).append('\n');
                return new Out(b.length() == 0 ? "There are no reminders or tasks." : b.toString(), "this phone");
            }
        };
    }

    private static Tool cancelReminder(Phone phone, Brain.Store store) {
        return new Tool("cancel_reminder", "Cancels one reminder or task.", 1, "which", "Its number, such as 3, or words from its text.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String which = need(args, "which").toLowerCase(Locale.ROOT).replaceFirst("^#", "");
                Reminders list = new Reminders(store, phone);
                List<Reminders.Item> hits = new ArrayList<>();
                for (Reminders.Item i : list.all()) if (which.matches("\\d+") ? which.equals(String.valueOf(i.id)) : i.text.toLowerCase(Locale.ROOT).contains(which)) hits.add(i);
                if (hits.isEmpty()) throw new Problem("No reminder or task matches that. Look at list_reminders.");
                if (hits.size() > 1) {
                    StringBuilder b = new StringBuilder("Several match. Ask which one, or give its number:");
                    for (Reminders.Item i : hits) b.append(' ').append(i.line()).append(';');
                    throw new Problem(b.toString(), "several match");
                }
                if (!list.remove(hits.get(0).id)) throw new Problem("It is already gone.");
                return new Out("Cancelled: " + hits.get(0).line(), "this phone");
            }
        };
    }

    private static JSONArray notes(Brain.Store store) {
        try { return new JSONArray(store.recall("notes")); } catch (org.json.JSONException e) { return new JSONArray(); }
    }

    private static Tool saveNote(Brain.Store store) {
        return new Tool("save_note", "Saves a short note when the user asks to note, save or remember something without a time.", 1, "text", "The note, complete, in the user's words.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String text = need(args, "text");
                if (text.length() > MAX_NOTE) throw new Problem("Too long. A note can have " + MAX_NOTE + " characters.");
                synchronized (NOTES_LOCK) {
                    JSONArray a = notes(store);
                    if (a.length() > 0 && a.getJSONObject(a.length() - 1).optString("text").equals(text)) return new Out("Already saved.", "this phone");
                    if (a.length() >= MAX_NOTES) throw new Problem("There are already " + MAX_NOTES + " notes, which is the limit.");
                    store.remember("notes", a.put(new JSONObject().put("at", System.currentTimeMillis()).put("text", text)).toString());
                    return new Out("Saved. There are now " + a.length() + " notes.", "this phone");
                }
            }
        };
    }

    private static Tool listNotes(Brain.Store store) {
        return new Tool("list_notes", "Returns the user's saved notes, newest first. Use it whenever they ask for something they saved.", 0, "find", "Only notes that contain this word. Leave out for all.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String find = args.optString("find", "").trim().toLowerCase(Locale.ROOT);
                JSONArray a = notes(store);
                StringBuilder b = new StringBuilder();
                int shown = 0;
                for (int i = a.length() - 1; i >= 0 && shown < 20; i--) {
                    JSONObject n = a.getJSONObject(i);
                    if (!n.optString("text").toLowerCase(Locale.ROOT).contains(find)) continue;
                    b.append(Reminders.when(n.optLong("at"))).append(": ").append(n.optString("text")).append('\n');
                    shown++;
                }
                return new Out(a.length() == 0 ? "There are no notes." : shown == 0 ? "No note contains '" + find + "'. There are " + a.length() + " notes in all. Try list_notes without find." : b.toString(), "this phone");
            }
        };
    }

    private static Tool deleteNote(Brain.Store store) {
        return new Tool("delete_note", "Deletes one saved note, only when the user asks for it.", 1, "which", "Words that appear only in that note.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String which = need(args, "which").toLowerCase(Locale.ROOT);
                synchronized (NOTES_LOCK) {
                    JSONArray a = notes(store), kept = new JSONArray();
                    String gone = null;
                    int hits = 0;
                    for (int i = 0; i < a.length(); i++) {
                        String text = a.getJSONObject(i).optString("text");
                        if (text.toLowerCase(Locale.ROOT).contains(which)) { hits++; gone = text; } else kept.put(a.getJSONObject(i));
                    }
                    if (hits == 0) throw new Problem("No note contains that. Look at list_notes.");
                    if (hits > 1) throw new Problem(hits + " notes contain that. Ask for words that appear in only one.");
                    store.remember("notes", kept.toString());
                    return new Out("Deleted: " + gone, "this phone");
                }
            }
        };
    }

    private static Tool status(Phone phone) {
        return new Tool("phone_status", "Returns the home phone's battery, charging, network, signal and how many SMS were used today.", 0) {
            @Override Out run(JSONObject args, long deadline) { return new Out(phone.status(), "this phone"); }
        };
    }

    /** The same number is often saved twice, with and without the country code. Only the first one counts. */
    static void addNumber(Map<String, Phone.Contact> found, Phone.Contact c, boolean perName) {
        for (Phone.Contact f : found.values()) if (Brain.sameNumber(f.number, c.number) && (!perName || f.name.equals(c.name))) return;
        found.put(c.name + "/" + c.number, c);
    }

    private static Tool findContact(Phone phone) {
        return new Tool("find_contact", "Finds phone numbers in the user's contacts by name.", 1, "name", "The name or part of it, as saved. Without words like 'number' or 'phone'.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                String name = need(args, "name");
                if (name.replaceAll("[^\\p{L}\\p{N}]", "").length() < 2) throw new Problem("Give at least two letters of the name.");   // never the whole address book
                Map<String, Phone.Contact> found = new LinkedHashMap<>();
                for (Phone.Contact c : phone.contacts(name)) addNumber(found, c, true);
                List<String> lines = new ArrayList<>();
                for (Phone.Contact c : found.values()) if (lines.size() < 8) lines.add(clean(c.name, 60) + ": " + c.number + (c.kind.isEmpty() ? "" : " (" + clean(c.kind, 20) + ")"));
                if (lines.isEmpty()) throw new Problem("No contact matches " + Brain.shorten(name, 40) + ". Try a shorter or different spelling.", "no match");
                return new Out(String.join("\n", lines), "contacts");
            }
        };
    }

    private static Tool readCalendar(Phone phone) {
        return new Tool("read_calendar", "Returns the events in the user's calendar. It can only read.", 0,
                "from", "First day as yyyy-MM-dd. Leave out for today.", "days", "How many days, 1 to 31. Leave out for 1. For 'next meeting' use 7.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                ZoneId zone = ZoneId.systemDefault();
                LocalDate from;
                int days;
                try {
                    String f = args.optString("from", "").trim(), d = args.optString("days", "").trim();
                    from = f.isEmpty() ? LocalDate.now(zone) : LocalDate.parse(Brain.shorten(f, 10));
                    days = d.isEmpty() ? 1 : Math.max(1, Math.min(31, (int) Double.parseDouble(d)));
                } catch (DateTimeException | NumberFormatException e) {
                    throw new Problem("Could not read the dates. Use yyyy-MM-dd and a number of days.");
                }
                LocalDate until = from.plusDays(days);
                DateTimeFormatter day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH), clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
                StringBuilder b = new StringBuilder();
                int shown = 0;
                for (Phone.Event e : phone.events(from.atStartOfDay(zone).toInstant().toEpochMilli(), until.atStartOfDay(zone).toInstant().toEpochMilli())) {
                    // Android keeps all-day events in UTC. Read in local time they could also show up on the next or the previous day.
                    ZoneId z = e.allDay ? ZoneOffset.UTC : zone;
                    java.time.ZonedDateTime begin = Instant.ofEpochMilli(e.begin).atZone(z), end = Instant.ofEpochMilli(e.end).atZone(z);
                    if (e.allDay && (!begin.toLocalDate().isBefore(until) || !end.toLocalDate().isAfter(from))) continue;
                    if (++shown > 40) { b.append("and more\n"); break; }
                    b.append(day.format(begin)).append(e.allDay ? " all day" : " " + clock.format(begin) + " to " + (end.toLocalDate().equals(begin.toLocalDate()) ? "" : day.format(end) + " ") + clock.format(end))
                            .append(": ").append(clean(e.title, 100).isEmpty() ? "(no title)" : clean(e.title, 100)).append(clean(e.place, 80).isEmpty() ? "" : " at " + clean(e.place, 80)).append('\n');
                }
                String range = day.format(from) + (days == 1 ? "" : " to " + day.format(until.minusDays(1)));
                return new Out(b.length() == 0 ? "No events on " + range + "." : "Events on " + range + ":\n" + b, "calendar");
            }
        };
    }

    private static Tool missedCalls(Phone phone) {
        return new Tool("missed_calls", "Returns missed calls on the home phone, newest first. WhatsApp calls are not included.", 0, "days", "How many days back, 1 to 30. Leave out for the last 24 hours.") {
            @Override Out run(JSONObject args, long deadline) throws Exception {
                double days;
                try { days = args.optString("days", "").trim().isEmpty() ? 1 : Math.max(1, Math.min(30, Double.parseDouble(args.optString("days").trim()))); }
                catch (NumberFormatException e) { throw new Problem("Give days as a number."); }
                Map<String, String> who = new LinkedHashMap<>();
                Map<String, Integer> times = new LinkedHashMap<>();
                for (Phone.Missed m : phone.missedCalls(System.currentTimeMillis() - (long) (days * DAY))) {
                    String number = m.number.isEmpty() ? "hidden number" : m.number;
                    if (!who.containsKey(number)) who.put(number, (m.name.isEmpty() ? number : clean(m.name, 60) + ", " + number) + ", last at " + Reminders.when(m.at));
                    times.merge(number, 1, Integer::sum);
                }
                if (who.isEmpty()) return new Out("No missed calls in that time.", "call log");
                StringBuilder b = new StringBuilder();
                int shown = 0;
                for (String n : who.keySet()) if (++shown <= 20) b.append(who.get(n)).append(times.get(n) > 1 ? " (" + times.get(n) + " calls)" : "").append('\n');
                return new Out(b.toString(), "call log");
            }
        };
    }

    /** One line, limited in length. Other people choose these texts, for example the title of an invitation. */
    static String clean(String s, int max) { return s == null ? "" : Brain.shorten(s.replaceAll("[\\s\\p{Cntrl}]+", " ").trim(), max); }
}
