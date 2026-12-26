# Dotline

**Carry a simple phone. Leave the smartphone at home. Still get answers.**

Dotline turns an Android phone you leave at home into an assistant you can text. Send it a question from any keypad phone, and it replies by SMS. It can search the web, check the weather, set reminders, find a contact, read your calendar, and tell you what is waiting on WhatsApp. It can also research a topic while you do other things, and tell you the result as a story.

You can also **call** the phone at home and talk to Gemini, if your phone supports it. See [Voice calls](#voice-calls).

The phone in your pocket needs no internet, no apps and no data plan. It only needs SMS and calls.

```
You:    weather tomorrow
Reply:  Tomorrow in Lisbon: cloudy, 11 to 16 C, no rain expected.

You:    remind me to call the bank tomorrow 10am
Reply:  Reminder set for Thu 24 Dec 10:00 AM: call the bank.

You:    research a good 4G keypad phone under 100 euros
Reply:  Researching: good 4G keypad phone under 100 euros. I will text you the result in a few minutes. STOP 1 ends it.

You:    text ravi im running late
Reply:  Text YES 4821 within 10 min to SMS Ravi, +44 7700 900123: I'm running late
You:    YES 4821
Reply:  SMS sent to Ravi.
```

## Why this exists

A smartphone is useful for a few minutes a day and distracting for hours. You open it to check the weather, and twenty minutes later you are still scrolling. The answer took five seconds. The rest was the phone.

Many people try a simple phone and give up, because a few things are hard to live without: a quick search, directions, a reminder, a contact's number, knowing if someone important wrote.

Dotline separates the two. **You keep the answers and leave the feed behind.**

- **You ask, it answers, and it stops.** There is nothing to scroll, no suggestions and no "you may also like".
- **It never starts a conversation.** The only messages it sends on its own are reminders and results you asked for, and you can end each of them with one text.
- **Answers are short on purpose.** One or two SMS. Text `M` if you want more.
- **Other people's messages wait until you ask.** "Any WhatsApp from Mom?" replaces checking the phone forty times.

## Who it can help

| Who | What changes for them |
|---|---|
| People who carry a second, simple phone | Leave the smartphone in a drawer during work, study, prayer, holidays or family time, and still reach what matters |
| Feature phone users | Web search, weather and reminders on a phone that has no apps |
| Parents and elders who find smartphones hard | They already know how to send an SMS. A family member sets up the Android phone once |
| Students | Look up a fact without opening the phone that also holds every game and feed |
| Places with weak mobile data | SMS often gets through where data does not. Only the phone at home needs internet |
| Anyone with an old Android phone | It gets a second life as a home assistant instead of lying unused |

## What it can do

| Ask for | Example text |
|---|---|
| Web search, news, reviews, prices | `Doomsday review?` |
| Reading a web page | `summarise example.com/article` |
| Weather | `weather tomorrow` |
| Places and directions | `good bakery near the central station` |
| Reminders, once or repeating, which survive a restart | `remind me in 20 min to check the stove`, `every day 8am take tablets` |
| Research that takes a few minutes | `research the best phone for my parents` |
| Deep research, told as a story that connects the dots | `deep research: how do I become an AI engineer` |
| Looking something up at a set time | `every day 7am weather and first meeting` |
| Watching for something | `tell me when tickets for the final are on sale` |
| Notes | `note gas booking 12345`, later `what did I note about gas` |
| Contacts | `Ravi number` |
| Calendar | `what is on my calendar friday` |
| Missed calls | `any missed calls` |
| Home phone status | `battery?` |
| Unread messages from apps you choose | `any whatsapp from Mom` |
| SMS to a contact, with a YES code | `text ravi im late` |
| Replying to a waiting message, with a YES code | `reply to Mom: home by 8` |
| New calendar events, with a YES code | `add dentist friday 5pm` |

**Short commands**

| Text | Meaning |
|---|---|
| `M` | More of the last answer |
| `N` | New conversation, forget the last one |
| `+ question` | Use a stronger, slower model |
| `++ question` | Use Claude (needs your own paid key) |
| `YES 1234` / `NO` | Confirm or cancel an action |
| `TASKS` | What is running or planned |
| `STOP 2` | End number 2 |

It replies in the language you write in. An SMS holds fewer characters in scripts such as Arabic, Chinese, Hindi, Russian or Tamil, so those answers are shorter.

## Tasks

A task works without you and texts you when there is something to say. There are four kinds:

| Kind | What it does | Limits |
|---|---|---|
| Research | Searches several times, opens pages, checks its own draft, then texts you the conclusion. `M` gives more | 5 a day, about 5 minutes each |
| **Deep research** | Plans questions from many sides, collects facts and proves them, connects them by cause and effect, and tells them as a story in chapters | 2 a day, 15 a month, about 5 to 30 minutes each |
| Planned look-up | Looks something up at the time you set, once or repeating: daily, on certain weekdays, or monthly | Not more often than once a day |
| Tell me when | Checks at 8, 12, 16 and 20 o'clock and texts you once, when it has happened | 3 at a time, for two weeks unless you say otherwise, 60 days at most |

**You can see all of them on the app's screen**, under **Tasks and reminders**: what runs right now and its last step, when each one runs next, how it went last time, and a **Stop** button for each. Stop ends the work at once, and nothing is sent. The log below shows every search and every page a task opened. By text, `TASKS` and `STOP 2` do the same.

### Deep research

Most AI research searches a few times and writes a summary. This works more like a person who makes a documentary:

1. **It looks for the puzzle** behind your question, and writes eight questions from different sides: what changed, who decides, who pays, what is really asked for, what people report who did it, what speaks against it, and what you should do.
2. **It collects facts, and the app proves them.** The words of each fact must be on the page, or the fact is thrown out. The AI cannot talk its way around this.
3. **It looks for gaps** and searches once more.
4. **It connects the dots** in a chain of because, but and so. You can see for each link whether a source says it or whether it is a conclusion.
5. **It tells the story** in chapters. An expert and a beginner, both played by the AI, look for mistakes and for words nobody explained. Numbers that no fact supports are cut out by the app.

By SMS you get the answer first, and `M` brings one chapter after the other. **On the app's screen, tap Research** to see all of it: what is being worked on right now, live, and every finished research with all questions, searches, facts, quotes and sources. You can also ask about it later: `what did the research say about salaries?`

The method, the design and its limits are in [docs/RESEARCH.md](docs/RESEARCH.md).

**A task can look things up, and nothing else.** It cannot send a message to anyone, change your calendar, set reminders or start other tasks. Research uses only the web, never your contacts, notes or messages. In a deep research the AI has no tools at all: it writes text, and the app decides what to search and open.

If the AI or the internet is down, a task tries again and tells you if it had to give up. All results count towards the 90 SMS a day.

## Voice calls

Call the Android phone at home from your keypad phone. It answers after about 3 seconds, and you talk with Gemini as in any call. You can interrupt it, and it understands several languages.

This part is experimental, optional and off by default.

- **On a call it can search the web, and look up weather and places.** It never tells you anything private, because a caller's number can be faked.
- **It can take a request along.** Say "research this and text me" or "text Ravi that I am late", and the app handles it like an SMS from you after you asked. Results and YES codes come by SMS, and are never spoken. Say "text me that" to get an address or a name as SMS. This needs the **Tasks** switch.
- **Only your saved number is answered.** Every other call rings as usual.
- **Pick up within 3 seconds** and the call is an ordinary call. The AI stays out.
- **At most 10 minutes per call and one hour a day.**
- If Gemini cannot be reached, the phone says so and hangs up, so you are not left in silence.

**It needs a small helper.** Android does not let normal apps hear or speak in a call. The helper is started from your computer and runs with the rights of USB debugging:

```bash
./build.sh voice        # start it, then unplug the cable
./build.sh voice-stop   # stop it
```

Then switch on **Answer calls from my keypad phone** in the app. After every restart of the Android phone, the helper has to be started again. USB debugging has to stay on.

**It may not work on your phone.** It was built and tested on one phone only, a Nothing phone with a Qualcomm chip and Android 17. Other phones may not let the helper into the call, or may ignore the microphone setting. In that case the call ends instead of staying open.

## How it works

```mermaid
flowchart LR
    A[Keypad phone] -- SMS --> B[Android phone at home]
    B --> C{Dotline app}
    C <--> D[Gemini decides what to look up]
    C <--> E[Web, weather, places]
    C <--> F[Reminders, notes, contacts, calendar, notifications]
    C <--> G[Tasks that run later]
    C -- SMS --> A
```

1. The Android phone receives your SMS. Texts from any other number are ignored.
2. The app gives the question to Gemini, together with a list of tools it may ask for.
3. Gemini asks for tools, and the app runs them. At most 5 rounds and 60 seconds.
4. The answer is cut to SMS length and sent back. If something fails, you get a short text that says so.

There is no server in between. The app talks straight from your phone to the services you set up.

## Set it up

The app comes empty: no keys, no number and no town. Everyone enters their own, and it is made to work in any country.

You need:

- An Android phone (Android 8 or newer) with a SIM and an SMS plan, left at home on a charger with Wi-Fi
- Any other phone that can send SMS
- Your own free [Gemini key](https://aistudio.google.com/apikey), and your own free [Tavily key](https://app.tavily.com) for web search. Do not share keys: the free limits count for each account

### 1. Get the app onto the Android phone

**With the app file.** If someone you trust gave you `Dotline.apk`, open it on the Android phone and allow the installation. You need no computer.

**Or build it yourself.** You need a Mac or Linux computer with JDK 17 and the Android command line tools, with `platforms;android-36`, `build-tools;36.0.0` and `platform-tools`. Connect the phone by USB, allow USB debugging, and run:

```bash
./build.sh key       # only once: creates your own signing key. Keep a copy of it
./build.sh install
```

The script looks for the tools in the usual places. If it does not find them, set `ANDROID_HOME` and `JAVA_HOME`. Stay with one way: Android refuses an update that was signed with another key.

### 2. Set up the app

1. Enter the number of your simple phone with the country code, such as `+44 7700 900123`. Paste both keys, enter your city and country, and tap **Save**. The city is optional. Without it, the app asks for the town when it matters.
2. Tap **Allow SMS permission** and **Allow running in the background**.
3. Switch on **Answer SMS from my keypad phone**.
4. Under **Phone tools**, switch on only what you want. All of them are off at first, and each asks for its permission when you turn it on.
5. Try a question in the **Ask here** box. It sends no SMS.

If Android says "Restricted setting", open the app's settings, tap the three dots at the top right, and choose **Allow restricted settings**.

## Safety

Anyone can fake the sender of an SMS, and any web page or message can contain text written to trick an AI. So the limits are in the code, not in the instructions to the AI.

- **Replies go only to your saved number.** A stranger who fakes your number gets nothing back.
- **Nothing reaches other people without a code.** The app texts you the exact action and a random 4-digit code. It works once and for 10 minutes. The AI never sees it.
- **Guessing does not work.** Three wrong codes cancel the action. Six in a day lock all actions until the next day.
- **One-time codes and bank messages are left out.** Bank, payment, authenticator and SMS apps cannot be picked for reading at all. The filter hides too much rather than too little, but no filter is perfect.
- **SMS go only to saved contacts** with a full phone number of at least 8 digits.
- **Text from outside cannot delete anything.** After the app has read a web page or a message, it refuses to cancel reminders or delete notes in that same question.
- **A web page cannot plant a task.** Planned look-ups and watches can only be started before anything from outside was read.
- **At most 90 SMS a day**, so a mistake cannot use up your plan.
- The app makes no payments and changes no phone settings.

For voice calls:

- **Nobody can listen to your room.** The home phone's microphone is muted for the whole call. The helper also listens to what leaves the phone, and ends the call if it hears the room for half a second.
- **A caller with a faked number** hears nothing private. They can talk to the AI, use web search, weather and places, and pass on at most 3 requests per call and 10 a day. The results go to your phone, not to the caller. Such requests cannot delete anything, stop a task or confirm a YES code.
- **The helper has no keys and does not log what you say.** It only passes on sound, and the app decides which calls it may answer.
- **USB debugging stays on.** Computers you have already allowed can then control the phone over a cable, so allow only your own.

## Privacy

- Your keys, notes, reminders and settings stay on the Android phone. The app has no account and no tracking.
- To answer, the app sends your question and what the tools found to Google Gemini. **On Gemini's free plan, Google may use that text to improve its products.** That includes messages, contacts or calendar entries you ask about. If you do not want this, leave those switches off or use a paid key.
- In a voice call, the sound of your voice goes to Google Gemini, under the same rules. The app keeps no recording and does not log your words. A request you pass on is handled like an SMS, so what it searches for is in the log.
- Tasks send the same kind of text to Gemini each time they run, also while you are asleep.
- Finished researches stay in the app's own storage. No other app can read them, unless you share one.
- Web searches go to Tavily, and weather requests to Open-Meteo.
- SMS itself is not encrypted. Your mobile operator can read it. Do not text passwords.

## What it costs

The app is free. You pay your normal SMS rates for replies from the home phone, and your normal call rates when you call it. The free plans of Gemini and Tavily have been enough for one person so far, but both have limits, and those can change.

## Status

Version 1.9, used so far on one phone with Android 17 and one mobile network. It is built for Android 8 and newer, but other versions and phones are untested.

| Part | State |
|---|---|
| Questions and answers by real SMS | Works. Most answers take 2 to 15 seconds |
| Reminders | Tested with a real SMS. After a restart they are booked again. Repeating ones: the first SMS came on time and the next day was booked. Not yet watched over several days |
| Research, planned look-ups, "tell me when" | Each tested on the phone, with the result as a real SMS. Not yet used for days on end |
| Deep research | Three full runs on the phone, each with a finished story as SMS and on the screen. The stories were read, and their key facts compared with the quotes. What was wrong is listed in [docs/RESEARCH.md](docs/RESEARCH.md). The checks for years, countries and private pages came after the third run: tried on its facts, but not in a run of their own |
| The Research page | Seen on the phone with a running and a finished research |
| The list of tasks on the screen, and its Stop button | Tested while a task was running: nothing was sent. That Stop also ends the searching at once is newer, and only covered by automatic tests |
| Passing a request on during a call | Tested in one real call: a research and a "text me that", both arrived as SMS |
| Reading contacts, calendar, missed calls and notifications | Tested on the phone |
| YES codes for replies and calendar events | Tested in the app's Ask here box |
| `YES 1234` sent as a real SMS | Reaches the app and is answered. Confirming a real action this way is not tested yet |
| SMS to a contact, and replying in WhatsApp itself | **Only tested with stand-ins so far** |
| Voice calls | Tested with real calls, also with the cable unplugged. Nothing from the room was heard. A helper that hangs is replaced by itself. Not yet used for days on end |
| Phone numbers, time zones and languages of other countries | Covered by automatic tests. **Not tried on real networks in other countries yet** |
| Ending a call when the microphone is open | Tested in a real call with the mute broken on purpose |
| Leaving other callers alone, and picking up by hand first | **Not tested with real calls yet.** The number check has its own tests |

Known limits:

- One owner and one number per phone.
- One task works at a time, so a planned look-up can be a few minutes late when another task is busy. Android may also delay it a little.
- The free plan of Gemini is often busy. Then a quicker model does the research, and the result can be weaker.
- "The words are on the page" does not mean that the page is right. Look at the sources before you act on something.
- After a restart, the Android phone has to be unlocked once before the app works. For voice calls, the helper also has to be started again.
- Places come from a web search on a free Gemini key, not from a live map. Check opening hours and distances.
- AI makes mistakes. Do not rely on it for medical, legal, money or emergency matters. **For an emergency, call.**

## Ideas that would add more value

None of this is built yet. If you want to help, these would make life with a simple phone easier:

- **Important people only.** One SMS when a person you chose writes, with quiet hours. Everyone else waits.
- **Family mode.** A few trusted numbers on one home phone, each with their own notes and limits.
- **Voice without a computer.** Calls work now, but the helper has to be started from a computer after every restart. That is too hard for most families.
- **More services by voice and SMS**, such as lists, mail or lights at home. What is possible, and what is not, is in [docs/CONNECTORS.md](docs/CONNECTORS.md).
- **Listening to a story.** Call the phone and let it tell you a finished research.
- **Buses and trains.** Live timings, which matter most to people without a map in their hand.
- **More languages.** Short commands and answers, tested by people who speak them.

A good test for any new idea: **does it give someone their answer and let them put the phone away?** If it gives them a reason to stay, it does not belong here.

## For developers

Plain Java, no libraries, no Gradle. `build.sh` calls the Android tools directly.

```bash
./build.sh           # build and sign out/Dotline.apk
./build.sh test      # over 3,400 checks with a fake internet and a fake phone
./build.sh install   # update the app on the USB phone and keep its data
```

The tests need the `org.json` library. The script looks for it in the Gradle cache. If it is not there, it shows you the command to download it.

| Folder | Contents |
|---|---|
| `src/com/murari/smsai/` | The app. Everything except the Android classes runs in plain Java tests |
| `voice/` | The helper for voice calls. It runs outside the app |
| `test/` | Test suites, and the fakes they use |
| `docs/` | How deep research works, and which connectors could follow |
| [`CLAUDE.md`](CLAUDE.md) | What each file does, API facts, and the rules that must not be broken |

To add a tool, start with `Tool.java` and one of the short tools in `PhoneTools.java`. Anything that reaches other people has to go through `Actions.java`.

## License

[MIT](LICENSE). Use it, change it and share it, as long as you keep the copyright notice.
