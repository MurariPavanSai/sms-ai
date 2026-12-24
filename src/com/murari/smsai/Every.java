package com.murari.smsai;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.TreeSet;

/** When something repeats, kept as text: "12345 07:00" is Monday to Friday, "M15 09:30" the 15th of each month. Empty means once. */
final class Every {
    private static final String[] NAMES = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    /** repeat: as the model gives it. first: the time of day comes from here, and the day for weekly and monthly. */
    static String rule(String repeat, long first) throws Tool.Problem {
        String r = repeat.trim().toLowerCase(Locale.ROOT).replaceFirst("^every ?", "");
        if (r.isEmpty() || r.matches("no|none|never|once|false")) return "";
        ZonedDateTime t = Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault());
        String time = " " + DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(t);
        if (r.matches("day|daily|days")) return "1234567" + time;
        if (r.matches("weekdays?|working days?")) return "12345" + time;
        if (r.matches("weekends?")) return "67" + time;
        if (r.matches("week|weekly")) return t.getDayOfWeek().getValue() + time;
        if (r.matches("month|monthly")) return "M" + t.getDayOfMonth() + time;
        TreeSet<Integer> days = new TreeSet<>();
        for (String w : r.split("[^a-z0-9]+")) {
            if (w.isEmpty() || w.matches("and|on")) continue;
            int day = 0;
            for (int i = 0; i < 7; i++) if (w.length() >= 3 && w.startsWith(NAMES[i].toLowerCase(Locale.ROOT))) day = i + 1;
            if (day == 0) throw new Tool.Problem("It can only repeat daily, weekdays, weekends, weekly, monthly, or on days such as mon,thu. Never more than once a day: for two times a day, call this twice.");
            days.add(day);
        }
        StringBuilder b = new StringBuilder();
        for (int d : days) b.append(d);
        return b + time;
    }

    /** The next time after this moment, in the phone's own time zone, also when the clocks change. */
    static long next(String rule, long after) {
        String[] r = rule.split(" ");
        LocalTime time = LocalTime.parse(r[1]);
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = Instant.ofEpochMilli(after).atZone(zone).toLocalDate();
        while (true) {
            // The 31st is the last day in a shorter month.
            boolean fits = r[0].startsWith("M") ? day.getDayOfMonth() == Math.min(Integer.parseInt(r[0].substring(1)), day.lengthOfMonth()) : r[0].indexOf('0' + day.getDayOfWeek().getValue()) >= 0;
            long at = day.atTime(time).atZone(zone).toInstant().toEpochMilli();
            if (fits && at > after) return at;
            day = day.plusDays(1);
        }
    }

    /** For the owner, such as "every day 7:00 AM". */
    static String words(String rule) {
        String[] r = rule.split(" ");
        String time = " " + DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).format(LocalTime.parse(r[1]));
        if (r[0].startsWith("M")) return "every month on day " + r[0].substring(1) + "," + time;
        if (r[0].equals("1234567")) return "every day" + time;
        if (r[0].equals("12345")) return "Mon to Fri" + time;
        StringBuilder b = new StringBuilder("every ");
        for (char c : r[0].toCharArray()) b.append(b.length() > 6 ? ", " : "").append(NAMES[c - '1']);
        return b + time;
    }
}
