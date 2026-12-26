# Dotline

Android app, `com.murari.smsai`. Its owner texts a question from a keypad phone to an Android phone at home. The app answers with Gemini by SMS. "The owner" is whoever installed it. Plain Java, no libraries, no Gradle, UI built in code.

## Flow
`SmsReceiver` (only the saved number) -> `AnswerJob` (expedited job, one at a time) -> `Brain.reply()` -> `Agent` (tool loop) -> `SmsSender` (same SIM, sent and delivery reports).

| File | Job |
|---|---|
| `Brain.java` | Commands, memory, prompt, SMS length, error replies, key test |
| `Agent.java` | The tool loop. Enforces 5 rounds, 4 calls at once, 60 s with 15 s kept for the answer |
| `Gemini.java` | Interactions API, model fallback. Asks the next model too if one takes over 5 s (15 s for `+`), and gives busy or slow models a second try |
| `Claude.java` | The same loop for `++` |
| `Tool.java` | Base class of a tool: name, description, parameters, `run` |
| `Google.java` | Google Search and Google Maps through Gemini. Remembers which models the key allows, separately for each |
| `WebSearch.java`, `Places.java` | Google if allowed, otherwise Tavily. Places says when its answer is not from a live map |
| `Phone.java`, `AndroidPhone.java` | The phone as an interface, and for real. `Phone.Part` lists the switches and their permissions |
| `PhoneTools.java` | Reminders, notes, phone status, contacts, calendar and missed calls, as tools |
| `Actions.java` | The YES-code lock. The only place that may send to other people or change the calendar |
| `ActionTools.java` | Reads notifications, and prepares SMS, replies and events. It never acts itself |
| `Secrets.java` | Recognises one-time codes and bank messages, and apps that may never be read |
| `NoticeListener.java` | Android's notification access. Asks for the list when needed, stores nothing |
| `Reminders.java`, `ReminderAlarm.java` | The one saved list of reminders and tasks, and the alarm that texts due reminders, starts due tasks and books the next one |
| `Every.java` | Rules for repeating, such as `12345 07:00` or `M15 09:30` |
| `Tasks.java`, `TaskJob.java` | The tools that start tasks, their limits, prompts and confirmations, what is running now, and the job that runs one task |
| `Story.java` | Deep research: plan, collect, prove, connect, tell, check. See `docs/RESEARCH.md` |
| `Report.java` | Finished researches: chapters for SMS, text to share, page with the whole work |
| `ResearchActivity.java`, `ReportActivity.java` | The Research page: the list with live state, and one research in full |
| `Handover.java` | What a caller may pass on: a text to the owner, or a request that is handled like an SMS |
| `ReadPage.java`, `Links.java` | Opens a page and returns its text. Only links from the owner or from search results of the same question |
| `Weather.java` | Open-Meteo, no key. Remembers up to 10 places |
| `Http.java`, `Net.java` | The internet, as an interface and for real. GET is https only and refuses home-network addresses |
| `Prefs.java` | Settings, keys, conversation, log, cap of 90 SMS a day |
| `VoiceService.java` | One voice call: decides whether it may be answered, and joins `Live` with the helper |
| `Live.java`, `WebSocket.java` | The talk with Gemini Live, and the small web socket client under it |
| `Speech.java`, `Sound.java` | The phone's own voice, for when Gemini cannot be reached |
| `VoiceReady.java` | The helper reports that it started or stopped |
| `voice/CallHelper.java`, `voice/Guard.java` | The helper, run as the shell user, and its microphone safeguard. Not part of the app |
| `MainActivity.java` | The one screen: number, keys, switch, one switch per phone tool, switch for voice calls, "Ask here" test box, key test, log |
| `test/` | `BrainTest`, `AgentTest`, `ToolsTest`, `PhoneToolsTest`, `TasksTest`, `StoryTest`, `ActionsTest`, `NoticesTest`, `LiveTest`, `GuardTest`, `AnywhereTest`, with the fake internet and phone in `Fake.java` |

Everything except Net, Prefs, AndroidPhone, NoticeListener, ReminderAlarm, TaskJob, VoiceService, VoiceReady, Speech, CallHelper and the other Android classes has no Android imports, so it runs in plain JVM tests.

## Building
- SDK (platform android-36, build-tools 36.0.0, adb) and JDK 17. `build.sh` looks in the usual places on macOS and Linux, or uses `ANDROID_HOME` and `JAVA_HOME`.
- Steps: `aapt2 link` the manifest, `javac` (source/target 8, bootclasspath android.jar + core-lambda-stubs.jar), `d8 --min-api 26`, zip, `zipalign`, `apksigner`.
- Sign with `signing-key.p12`, alias `smsai`. The password is in `signing-password.txt`. Git ignores both files. A different key cannot update the installed app, and uninstalling erases the owner's keys and settings.
- `./build.sh` builds, `./build.sh test` runs the tests, `./build.sh install` updates the USB phone, `./build.sh voice` and `voice-stop` start and stop the helper for voice calls. Raise versionCode for each release.
- The app's screen shows the owner's number. When reading it through adb, output only the log and the test answer.

## For everyone, not for one person
- **Never put a default or an example into the code that belongs to one person or one country:** no name, number, town, currency, time zone or path. Numbers in tests and hints are the reserved ones, such as +44 7700 900123.
- The app starts empty. Without a town, the prompts say so and the model asks for it. `weather` refuses instead of guessing.
- The number is saved with its country code (`AndroidPhone.international`, country from the SIM). `Brain.sameNumber` compares: two numbers with a country code must be equal, otherwise one may only be longer by a country code. Do not loosen this, it decides whose SMS and calls are answered.
- The package name `com.murari.smsai` has to stay. Another name is another app to Android, and everyone would lose their keys and settings.
- `AnywhereTest` checks all of this in a time zone far from the author's.

## Current behaviour (1.9)
- The model asks for tools itself (function calling, `store: false`, history resent). There is no separate "should I search?" call.
- If the AI fails after a tool worked, the raw result is sent. A reply always goes out.
- Texts: `M` more, `N` new conversation, `+` stronger model, `++` Claude (needs a paid key), `TASKS`, `STOP 2`. `TASKS` and `STOP` work without the AI.
- Replies: 300 characters (2 SMS), or 130 if any character is outside the basic SMS alphabet (`NOT_BASIC`). `toSmsText` swaps characters such as the rupee sign and curly quotes that would force the 70-character encoding.
- The log shows every tool with its time and source, then the total, the steps and the model. It never shows what a phone tool returned.

## Phone tools
- All switches are off at first. A tool is offered to the model only while its switch is on and Android's permission is there. The prompt names what is off.
- Only one alarm is booked, for the next reminder. `ReminderAlarm.check` runs on the alarm, after a restart or update, on a clock change and when the app opens. After a restart it needs the phone to be unlocked once, because the saved list is encrypted until then.
- A reminder is taken off the list before it is sent, so it can never go out twice. Over 10 minutes late it says so, over a day late it is dropped. Reminders count towards the 90 SMS a day. At most 50 entries in the list, 10 of them tasks, and 200 notes.
- A repeating reminder is moved to its next time before it is sent. After days switched off, only one late SMS goes out.
- Calendar: only visible calendars, no declined or cancelled events, never the description. All-day events are stored in UTC.
- Contacts need at least two letters, so nobody can ask for the whole address book.

## Tasks
- Way: tool -> `Reminders` list -> alarm -> `TaskJob` -> `Brain.work(id)` -> SMS. Kinds: RESEARCH, STORY (deep research), LOOKUP, WATCH.
- **A task works while nobody watches, so it may only look things up.** It gets the web tools and those marked `looks()`. RESEARCH gets only the web tools. Never mark a tool `looks()` that sends, saves, changes or deletes something.
- Tools marked `plans()` refuse to run after text from outside was read in the same question, so a page cannot plant a task that lasts. `start_research` is not marked, because it ends after one run and has no private tools.
- Limits: 5 researches a day, 3 watches, 10 tasks, 4 checks a day. `Agent.Limits` holds rounds, calls and time for each kind.
- Quick models stop after one search if you let them (seen live). `Limits.least` sends them back up to three times until they made 8 look-ups and opened a page.
- The second look (`Brain.investigate`) is made for RESEARCH, and for a WATCH that says yes. If it fails for a WATCH, nothing is sent and it checks again later. **It never uses `gemini-4-hydrogen`:** a free key gets 20 requests a day for it (429 seen 24 Dec 2026), and they belong to the owner's `+`. Only a deep research may use it, three times.
- Failures: up to 3 tries, 6 for a WATCH, then the owner is told. More than 6 hours late, a repeating task says that it was missed.
- Every task has to be visible on the screen and have a Stop button. `Tasks.RUNNING` holds what runs now. While something runs, only the text on the screen changes. Drawing the buttons again every second made taps on Stop get lost.
- Stop has to end the work, not only hide it: `Brain.whileListed` refuses the internet to a task that is no longer in the list. Before that, a stopped research went on for 42 seconds. The screen shows "is stopping" until it has ended.
- Numbers go from 1 to 99 and are not used again at once, so `STOP 2` cannot hit a newer task.
- Only texts the owner typed may contain links to open (`typed`). Results of tasks and requests from calls do not count.

## Deep research
- `Story.next(s)` does one step on a JSON state, which is saved under `story` + number after every step. A run works for about 4 minutes, then makes room for other tasks and goes on. An app update in the middle was survived on the phone.
- **The models get no tools.** The app searches, opens pages and checks. Never give them one: they read pages by strangers.
- **`Story.proven` is the core promise:** the quote is on the page word for word, and every number of the claim is in the quote. A year may come from elsewhere on the page only if the quote has none, and a name has to be on the page. Do not loosen it to get more facts.
- `Story.lost` compares limiting words (senior, up to, projected, average, a country) of a source with the text that uses its number. A headline once promised beginners the pay of senior people. It only knows English, and stays quiet for other languages.
- A deep research gets only the country (`Story.home`), never the whole city setting.
- `Story.proves` decides whether the reader is told "a source says so". Models like to connect things that have nothing to do with each other.
- **Strong and quick models start at the same time.** Waiting for the strong ones was tried on 25 Dec 2026: ten failures in 23 minutes, some hanging for 170 s, then a quick model needed 17 s.
- Up to three questions are worked on side by side. Each has its own `Found`, and the results are added one after the other. `org.json` is not safe for writing from several threads.
- The second query of a question is searched only on the website of an institution that the model names (`site`). Before that, the sources were mostly small blogs.
- Reddit pages are never opened: Reddit does not allow it. Its posts come from the search as "what someone says", and never prove a link.
- Finished researches are files in the app's own storage (`Phone.saveFile`), not in the settings, because those are written anew with every line of the log.
- The page is shown in a WebView without scripts, network and file access. Everything goes through `Report.safe`.

## The name
- The app is called Dotline since 1.9, before that SMS AI. The package `com.murari.smsai`, the settings file `smsai`, the key alias and the helper's file names keep the old name, because changing them would lose everyone's data.

## Where the time goes
It is the Gemini calls (about 90% of the time), not the search or the network. Gemini calls took 1 to 10 s and sometimes hung.

## Gemini API facts, checked 23 Dec 2026. Re-check in the docs before relying on them
- Endpoint: `POST https://generativelanguage.googleapis.com/v1beta/interactions`, header `x-goog-api-key`.
- Function tool: `{"type":"function","name","description","parameters":{JSON Schema}}`.
- A call comes back in `steps` as `{"type":"function_call","id","name","arguments","signature"}`. Send all steps back exactly as received.
- Return `{"type":"function_result","name","call_id","is_error","result":[{"type":"text","text"}]}`. Confirmed on live calls.
- `generation_config.tool_choice: "none"` forces a text answer (accepted live). Steps from one model are not sent to another; it gets the results as plain text.
- Final text: `steps` items of type `model_output`, then `content` items of type `text`.
- Docs: ai.google.dev/gemini-api/docs/function-calling, /google-search, /maps-grounding, /thinking, /pricing, /rate-limits
- Reported free limits: about 500 requests a day on `gemini-3.5-flash-lite`, about 20 on `gemini-4-hydrogen`. Limits are per project.

## Google Search, as of 23 Dec 2026
- The Custom Search JSON API is closed to new users and shuts down on 1 Jan 2027. Do not use it.
- Google Search is Gemini's built-in `google_search` tool. **A free key from December 2026 cannot use it** (tested 23 Dec 2026): `gemini-2.5-flash-lite` gives 404 "no longer available to new users", the 3.x models give 429. "Test my Gemini key" in the app checks again.
- With billing on: Gemini 3 and newer, 5,000 free searches a month, then $14 per 1,000. All tokens are then charged too.
- Google's terms want its search suggestions shown with the answer, which an SMS cannot do. Decide on this before turning it on.
- Tavily (already in the app): 1,000 free basic searches a month.

## Actions that need a YES
- `send_sms`, `reply_to_notification` and `add_calendar_event` only call `Actions.prepare`. That ends the question: the app writes the exact action and a random code to the owner, and the model's own words are dropped.
- `Actions.answer` runs before anything else on every incoming text. Only `YES 1234` acts, on what was stored. Near misses get a hint. A text that holds the code never reaches the model.
- One action at a time, 10 minutes, one use. 3 wrong codes cancel it, 6 in a day lock all actions until the next day. The code is hidden in the log.
- SMS go only to saved contacts with a full number (`Brain.fullNumber`, 8 digits), never to short numbers. Texts that look like a one-time code are refused.
- **Keep targetSdk below 37.** From 37 on, Android 17 holds back SMS that look like codes for three hours, which would include "YES 1234". With target 34 it arrives (tested with a real SMS on 23 Dec 2026).

## Notifications
- Only from apps the owner picked. Bank, payment, authenticator and SMS apps cannot be picked. Android itself also hides codes from apps like this one.
- `Secrets` hides a whole chat when any message in it looks like a code or a bank message, and the owner is told how many were left out. It knows codes, banks and currencies of many countries, and hides too much on purpose. Add new wordings to `NoticesTest` first.
- Tools marked `outside()` return text by other people. After one was used, tools marked `removes()` refuse to run in the same question.
- Answers made with `personal()` tools are logged only as "(private answer, N characters)", and so are follow-ups.

## Google Maps, as of 23 Dec 2026
- Gemini's built-in `google_maps` tool. **A free key from December 2026 cannot use it** (same errors as Google Search), so places then come from the web search.
- English only. Its terms want each source shown with its name, the words "Google Maps" and a link, right after the text. An SMS answer does not do that yet. Decide on this before turning billing on.

## Voice calls, tested 24 Dec 2026 on the Nothing A059P (Qualcomm SM7635, Android 17)
- Apps cannot hear or speak in a call. `CallHelper` can, because the shell user holds CALL_AUDIO_INTERCEPTION, CAPTURE_AUDIO_OUTPUT and ANSWER_PHONE_CALLS. It is started with `app_process`, detached with `setsid nohup`, and survives unplugging the cable. A restart ends it. Turning off USB debugging probably does too (not tested).
- The helper holds no key and makes no decision. On ringing it starts `VoiceService` and names the caller. The app answers yes or no (`Live.refusal`: switch, saved number, key, an hour a day). `VoiceService` and `VoiceReady` are protected by CALL_AUDIO_INTERCEPTION, so only the shell and the system can start them. The local socket needs a random token.
- **Speaking:** `AudioTrack`, USAGE_MEDIA, 48 kHz **stereo**, preferred device TYPE_TELEPHONY. Mono goes elsewhere. `getCallUplinkInjectionAudioTrack` is silent on this phone.
- **Noticing calls:** keep the `PhoneStateListener` in a static field. Android holds it only by a weak reference. Without the field it was cleaned up in the middle of a call after 17 minutes: the helper never saw the call end, kept the microphone muted for hours and let every later call ring. For decisions, ask the phone (`state()`), not the listener. `Guard.Watch` replaces a helper that hangs within about 20 seconds.
- To test this, force a clean-up of memory in the helper with `adb shell kill -10 PID`, then make two calls in a row.
- **Hearing:** one `AudioRecord`, source VOICE_CALL, 16 kHz stereo. Left is what leaves this phone, right is the caller. **Never open a second call recording:** only the first gets sound, the other is silent without an error. That once made the safeguard useless while its code looked right.
- **Microphone:** `AudioSystem.setParameters("device_mute=true;direction=tx")` mutes the microphone alone. Android's own mute would silence the AI as well (reported for Qualcomm phones, not tried here). It is repeated every second, and undone only after the call is over.
- **Safeguard:** `Guard` listens to the left channel while the AI is silent. Half a second of sound there ends the call. **Automatic answering must never work without the mute and this check:** a faked number could otherwise listen to the room. After a change here, repeat the real test: break the mute on purpose, talk in the room, and see the call end.
- Voice gets `web_search`, weather, places and the two tools of `Handover`. **A caller may pass something on, but never hears anything private:** a number can be faked, and there is no code to confirm with (key presses do not arrive as sound). `Handover` returns only "passed on".
- A request from a call goes through `Brain.replyToCall`: never a command, never a YES, no deleting (`Agent.calledIn`), no links. At most 3 a call and 10 a day.
- The voice starts with the English of the phone's country (`Live.accent`), then follows the caller's language.
- Gemini Live: `gemini-live-1`, then `gemini-4-live`, `gemini-3.8-live`. WebSocket `BidiGenerateContent`, key in the `x-goog-api-key` header, 16 kHz in, 24 kHz out, sessions of at most 15 minutes. Free on the free plan. Paid: about $0.005 a minute in and $0.018 out. Checked 24 Dec 2026.
- Test without a call: `adb shell "CLASSPATH=/data/local/tmp/smsai-voice.jar app_process / CallHelper test FILE.wav"` (16 kHz mono), or `CallHelper fail` for the error message. The helper's log is `/data/local/tmp/smsai-voice.log`. It never contains what was said in a real call.

## Threats to design for
- The sender of an SMS can be faked, and so can the number of a caller. Replies go only to the saved number, so a faked question leaks nothing, but a faked command could act.
- Web pages, notifications, contacts and calendar entries can contain text aimed at the model.
- Tool results only ever enter the conversation as tool results. `Links` stops a page from making the app open an address that carries data away.
- So the app's code, not the prompt, must enforce confirmation and limits.
