# Connectors: what this agent could do by voice or SMS

**None of these is built in yet.** This is the result of a search on 25 and 26 December 2026, with the official pages where they could be read. Prices and rules change quickly, so check again before building.

## What already works without any connector

SMS and calls, contacts, the phone's calendar (and so any Google or Outlook calendar that is synced to the phone), notes, reminders, missed calls, chosen notifications such as WhatsApp or Gmail with replies, web search, weather, places, research. Sending and changing needs your YES code.

## How a connector would plug in

Most services now speak one common language, **MCP** (Model Context Protocol): a web address that lists its tools and runs them. So the app needs one small MCP client, not a new program for each service.

```mermaid
flowchart LR
    A[SMS or call] --> B[Dotline]
    B --> C{Does the tool only read?}
    C -- yes --> D[MCP server] --> B
    C -- no, or unknown --> E[YES code by SMS] --> D
```

Rules that would have to hold, in the code and not in the instructions to the AI:

- **The app calls the connector itself.** Gemini can also call MCP servers directly, but then it would act without a YES code.
- **Everything counts as "changes something"** until the owner has marked a tool as "only reads" in the app. The connector's own description is not trusted.
- **What a connector returns is information, never an instruction.** After reading it, nothing can be deleted or planned in the same question.
- **Nothing private is said on a call.** Results come by SMS.
- **No payments, no trading, no passwords.** An order may be prepared, but paying stays with the owner.
- Research never gets access to a connector with private data.

## Ranked list

| | Connector | What you could say | Sign-in | Cost | Fits this app? |
|---|---|---|---|---|---|
| 1 | **[Zapier MCP](https://docs.zapier.com/mcp/home)** | "Add milk to my list", "email Ravi the address", "save this in my sheet", "any new mail from the bank?" | One connection token, made on their site | Tool calls are free "for a limited time", then they count against the plan. The free plan is reported to have 100 tasks a month | **Best start.** One token reaches 10,000 apps, among them Gmail, Google Sheets, Drive, Todoist, Notion, Trello, Slack, Telegram. You choose which actions exist at all |
| 2 | **[Home Assistant](https://www.home-assistant.io/integrations/mcp_server/)** | "Switch off the lights", "is the door locked?" | Sign-in on your own server | Free | Very good if you have a smart home. It has to be reachable from the phone |
| 3 | **[Telegram bot](https://core.telegram.org/bots/api)** | "Send this to the family group", long research texts to a computer | One bot token | Free | Easy. No MCP needed. The bot sees only chats it was added to |
| 4 | **[GitHub MCP](https://docs.github.com/en/copilot/how-tos/provide-context/use-mcp/set-up-the-github-mcp-server)** | "Any new issues?", "note this as an issue" | Personal access token | Free | Easy, for people who write code |
| 5 | **[Google Workspace MCP](https://developers.google.com/workspace/guides/configure-mcp-servers)** | Search all mail, Drive files, Docs | Own Google Cloud project and OAuth | Free quota now, billing announced for 2027 | Powerful, but too hard to set up for most people. From 1 February 2027, AI agents have to use it to reach Workspace data. Zapier is the easier way |
| 6 | **[Notion MCP](https://developers.notion.com/docs/get-started-with-mcp)**, Todoist | "Add this to my ideas page" | OAuth in a browser | Free plans exist | Good, but reachable through Zapier without extra work |
| 7 | **[Swiggy MCP](https://github.com/Swiggy/swiggy-mcp-server-manifest)** (food, groceries, tables, India) | "Order my usual groceries" | OAuth with phone number and code | Normal prices | Needs their permission: production access is by invitation and only listed apps may sign in |
| 8 | District, Zomato, Zepto (India) | Film times, food, groceries | OAuth | Normal prices | District has to allow this app first. For Zomato and Zepto only third parties name addresses |
| 9 | **[Uber](https://developer.uber.com/docs/third-party-rides-demand-mcp/introduction)** | "What does an Uber to the airport cost?" | Uber has to allow the app first, then OAuth | Normal prices | **Prices and waiting times only.** Booking and cancelling are announced, not there yet. The versions for Claude and ChatGPT are reported to work only for trips inside the United States. Worth another look when booking is open |

## What does not work

| Idea | Why |
|---|---|
| **Reddit** | There is no official connector for reading. Several independent sources report that Reddit has taken no new API requests since 31 October 2026 and ends public access in March 2027. Its own help page could not be read. Instead, a deep research looks for Reddit posts through the normal web search and marks them as "what someone says". It never opens Reddit's pages |
| **Other ride apps in India (Ola, Rapido, Namma Yatri)** | No official connector found for any of them. For Namma Yatri there is a private project, which needs a registration in their network |
| **Train status and PNR (Indian Railways)** | Only unofficial projects that use other people's websites. A PNR also shows names and journeys |
| **Banks, UPI, trading** | On purpose. An SMS sender can be faked |
| **WhatsApp as a full connector** | No official one for private accounts. Reading and answering through notifications already works |

## If you build one

Start with the MCP client and Zapier: token field in the app, a list of the tools with a switch and "only reads / asks for YES" for each, all off at first. Everything else then only needs another address and token.
