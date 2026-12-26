# How a deep research works

This is the method and the design behind "deep research" in Dotline. The code is in [`Story.java`](../src/com/murari/smsai/Story.java) and [`Report.java`](../src/com/murari/smsai/Report.java).

## The problem with ordinary AI research

Ask an AI to research something and it usually searches a few times, reads what comes first, and writes a summary. Four things go wrong:

1. **It answers the words, not the question.** "What must I learn to get an AI job?" is not a question about a list of courses. It is a question about who hires, why, and what they are afraid of.
2. **It lists facts side by side.** The reader has to find out alone how they belong together.
3. **It mixes facts with guesses.** Nobody can see which number was really on a page.
4. **It depends on one strong model.** On a free plan that model is busy half of the time.

## What good researchers do

This comes from three places: the five steps that Think School has made public, Stanford's STORM, and Anthropic's description of its research system. They agree on more than you would expect.

| They do this | Here it is |
|---|---|
| Look around broadly first, then plan (Anthropic) | Two searches before anything is planned |
| Ask from different points of view (STORM) | Nine sides, listed below |
| Pick an idea underneath, not just a topic (Think School) | The puzzle: two facts that do not seem to fit together |
| Search again for what is missing | An editor looks for gaps, one more round follows |
| Weave facts into one story (Think School) | A chain of causes first, the text afterwards |
| Let an expert and a beginner read it before it is published (Think School) | Two critical readers, then one repair |
| Check sources in a step of its own (Anthropic) | The app checks every quote and every number |

STORM's authors name the main danger: **an AI likes to invent a connection between facts that have nothing to do with each other.** So every connection has to name its facts, and the reader sees whether a source says it or whether it is a conclusion.

What Think School has not published is how it researches in detail. The way of telling is modelled on how such videos feel to a viewer, not on an inside document.

## The nine sides of any topic

| Side | Question behind it | For "how do I get an AI job?" |
|---|---|---|
| Basics | What is it exactly, what gets mixed up? | Which roles exist, how do they differ |
| Change | What happened, and why now? | What companies need today that they did not need before |
| Players | Who decides, what do they want or fear? | Employers, AI labs, consultancies |
| Money | Who pays, what drives it? | Investment, pay, interest rates |
| Demand | What is really asked for? | Requirements in real job ads |
| Practice | How is it really done, with which result? | How banks, hospitals or shops use it |
| Voices | What do people report who did it? | Posts by people who changed jobs |
| Other side | What speaks against it, who fails? | Hype, failed projects, crowded entry level |
| Path | What should this person do? | Steps, order, time |

Basics, change, voices, other side and path are always included. If the AI forgets one of the last three, the app adds it.

## The steps

```mermaid
flowchart TD
    Q[Question by SMS, call or screen] --> F[1. Frame: goal, puzzle, 8 questions]
    F --> C[2. Collect: 3 questions side by side]
    C --> P{App: are the words on the page?}
    P -- no --> X[thrown out]
    P -- yes --> K[(Proven facts with source)]
    K --> G[3. Gaps: what is missing or contradicts?]
    G -- once, up to 3 new questions --> C
    G --> D[4. Connect: chain of because, but, so]
    D --> T[5. Tell: 6 to 8 chapters]
    T --> R[6. Check: app, expert, beginner, then repair]
    R --> S[SMS chapters, full story on the screen]
```

| Step | Who works | What the app makes sure of |
|---|---|---|
| Frame | Strong and quick model at once | At least 5 usable questions, the other side included |
| Collect | Quick models, 3 questions at a time | The second search goes to the website of an institution that knows it first hand, such as weforum.org. The quote is on the page word for word. A number in the claim is in the quote, and so is its year if the quote has one. A name is on the page. Never two pages from one site |
| Gaps | Strong and quick model at once | At most 3 more questions, one round |
| Connect | Best, strong and quick model at once | Every link names facts that exist. "A source says so" only if a proven fact gives the reason and speaks about the same thing, and never because of a forum post. At least 5 links are asked for |
| Tell | Best, strong and quick model at once | At least 5 full chapters |
| Check | App, strong and quick model | Every number stands in the fact that the sentence names. It keeps its limit too: "senior engineers earn up to 90" must not become "learn this and earn 90". What is still not proven after the repair is cut out, also from the short answer and the SMS |

**Why steps instead of one agent that decides everything?** Small steps are easy enough for the free quick models. Each result is saved, so a restart loses nothing. And code can check a list of facts, but not a finished essay.

**Why side by side only while collecting?** Questions do not need each other's answers. Connecting, telling and checking do. In those steps the models run side by side instead: in the first real run the strong ones failed ten times in 23 minutes, and then a quick one needed 17 seconds.

## Limits

| What | Limit | Why |
|---|---|---|
| Deep researches | 2 a day, 15 a month | One uses about 25 of the 1,000 free Tavily searches |
| Requests to `gemini-4-hydrogen` | 3 for each | A free key gets 20 a day, and the owner's `+` needs them too |
| Waiting for a strong model | 110 seconds | Its answer wins if it comes in time. Otherwise the quick answer is there already |
| Reports kept on the phone | 30 | |

## What the first real runs taught

| Seen on the phone, 25 and 26 December 2026 | Changed |
|---|---|
| Strong models failed ten times and cost 23 minutes | Strong and quick models start together |
| Sources were mostly small blogs that copy each other | Each question names an institution, and the app searches its website |
| Only 3 links in the chain, so it read like a list | 5 to 8 links, from a change in the world to the person who asked |
| Every link claimed that "a source says so" | The proving fact must give a reason and be about the same thing |
| One sentence had nothing to do with the story | The readers look for that, and for parts of the question that nobody answered |
| The short answer put the pay of senior people next to the few months a beginner learns | The app compares limiting words such as senior, up to, expected and average with the source. This works for English only |
| "In 2026 trust fell", while the quote said "2025 survey". The page only had been updated in 2026 | A year in the quote beats every other year on the page |
| Pay in the United States was told without the country | A country in the quote has to be named with the number |
| Some pay figures came from one private GitHub page | Pages without an editor are marked "private page", for the storyteller and on the screen |
| The plan was made for one part of a town, because the whole "city and country" setting went into it | The research gets only the country |

The same question was asked three times on the phone:

| Run | Facts | Links | Time | What was still wrong |
|---|---|---|---|---|
| 1 | 64 | 3 | 32 minutes | Little on the economy and on industries, mostly small blogs, one passage off the topic |
| 2 | 67 | 6 | about 7 minutes | The headline promised beginners the pay of senior people |
| 3 | 69 | 6 | about 5 minutes | One wrong year, one missing country, still many small websites. The world economy stays thin |

The last checks (year, country, name, private page) came after run 3. They were tried on the 134 facts of runs 2 and 3: they stopped exactly the two wrong ones. A fourth run with them has not been made.

## What it cannot do

- It sees only what the search finds. Paywalls, videos and most of Reddit stay closed.
- "The words are on the page" does not mean "the page is right". Look at the sources.
- A quick model writes a weaker story than a strong one. The log shows which model wrote it.
- It is no advice on health, law or money.

## Sources of the method

- [How we built our multi-agent research system](https://www.anthropic.com/engineering/multi-agent-research-system), Anthropic, 2025
- [Assisting in Writing Wikipedia-like Articles From Scratch with Large Language Models](https://arxiv.org/abs/2402.14207) (STORM), Stanford, 2024
- [The Rise of Think School and the Future of Education](https://www.educationnext.in/posts/the-rise-of-think-school-and-the-future-of-education), Education Next, 2024
