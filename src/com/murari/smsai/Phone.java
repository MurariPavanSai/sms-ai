package com.murari.smsai;

import java.util.List;

/** What the app may read and do on the phone itself. An interface, so tests can fake it. */
interface Phone {
    /** One switch on the app's screen. All are off until the owner turns them on. */
    enum Part {
        REMINDERS("Reminders", "Texts your keypad phone at the time you ask for, once or repeatedly"),
        TASKS("Tasks", "Researches for some minutes, looks things up at set times, and tells you when something happens. Each result comes by SMS, also when you ask on a call. Text TASKS for the list and STOP 2 to end number 2"),
        NOTES("Notes", "Saves short notes and reads them back"),
        STATUS("Phone status", "Battery, network and SMS used today"),
        CONTACTS("Contacts", "Finds a number by name", "android.permission.READ_CONTACTS"),
        CALENDAR("Calendar", "Reads your events. It cannot add or change them", "android.permission.READ_CALENDAR"),
        CALLS("Missed calls", "Tells you who called this phone", "android.permission.READ_CALL_LOG"),
        NOTIFICATIONS("Read notifications", "Unread messages, only from the apps you choose. Codes and bank messages are left out", true),
        REPLY("Reply to notifications", "For example on WhatsApp. Asks you for YES and a code each time", true),
        ADD_EVENT("Add calendar events", "Asks you for YES and a code each time", "android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"),
        SEND_SMS("SMS to contacts", "Uses this phone's SIM. Asks you for YES and a code each time", "android.permission.READ_CONTACTS", "android.permission.SEND_SMS");

        final String label, help; final String[] permissions;
        final boolean notifications;   // needs Android's notification access, which is a setting and not a permission
        Part(String label, String help, String... permissions) { this.label = label; this.help = help; this.permissions = permissions; this.notifications = false; }
        Part(String label, String help, boolean notifications) { this.label = label; this.help = help; this.permissions = new String[0]; this.notifications = notifications; }
    }

    final class Contact {
        final String name, number, kind;
        Contact(String name, String number, String kind) { this.name = name; this.number = number; this.kind = kind; }
    }
    final class Event {
        final String title, place; final long begin, end; final boolean allDay;
        Event(String title, String place, long begin, long end, boolean allDay) { this.title = title; this.place = place; this.begin = begin; this.end = end; this.allDay = allDay; }
    }
    final class Missed {
        final String name, number; final long at;
        Missed(String name, String number, long at) { this.name = name; this.number = number; this.at = at; }
    }

    final class Notice {
        final String key, app, title, text; final long at; final boolean canReply;
        Notice(String key, String app, String title, String text, long at, boolean canReply) { this.key = key; this.app = app; this.title = title; this.text = text; this.at = at; this.canReply = canReply; }
    }

    /** Switched on, and Android's permission is still there. */
    boolean on(Part part);
    List<Contact> contacts(String name);
    List<Event> events(long from, long to);
    /** Newest first. */
    List<Missed> missedCalls(long since);
    String status();
    /** Calls the app at this time, even after a restart of the phone. 0 for never. */
    void wakeAt(long time);
    /** Texts of this app, in its own storage that no other app can read. */
    void saveFile(String name, String text) throws java.io.IOException;
    /** Empty if there is none. */
    String readFile(String name);
    void deleteFile(String name);
    /** From the apps the owner picked, newest first. */
    List<Notice> notices() throws Tool.Problem;

    // Only Actions calls these, after the owner sent the code. A text says why it did not work, null means it did.
    String sendSms(String number, String text) throws Exception;
    String reply(String key, String title, String text) throws Exception;
    void addEvent(String title, String place, long begin, long end, boolean allDay) throws Exception;
}
