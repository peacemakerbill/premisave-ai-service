<div align="center">

<img src="docs/assets/banner.svg" alt="Premisave AI. Ask once. It does the rounds." width="100%"/>

<br/>

[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![MongoDB Spring Data](https://img.shields.io/badge/MongoDB-Spring_Data-47A248?style=for-the-badge&logo=mongodb&logoColor=white)](https://www.mongodb.com)
[![JWT shared with auth](https://img.shields.io/badge/JWT-shared_with_auth-000000?style=for-the-badge&logo=jsonwebtokens&logoColor=white)](https://jwt.io)
[![Maven Wrapper](https://img.shields.io/badge/Maven-Wrapper-C71A36?style=for-the-badge&logo=apachemaven&logoColor=white)](https://maven.apache.org)

![Claude](https://img.shields.io/badge/Claude-Anthropic-D97757?style=flat-square&logo=anthropic&logoColor=white)
![DeepSeek](https://img.shields.io/badge/DeepSeek-API-4D6BFE?style=flat-square)
![OpenAI](https://img.shields.io/badge/OpenAI-ChatGPT-412991?style=flat-square&logo=openai&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-ready-2496ED?style=flat-square&logo=docker&logoColor=white)

[![Last commit](https://img.shields.io/github/last-commit/peacemakerbill/premisave-ai-service?style=flat-square&color=14493B)](https://github.com/peacemakerbill/premisave-ai-service/commits/main)
[![Issues](https://img.shields.io/github/issues/peacemakerbill/premisave-ai-service?style=flat-square&color=14493B)](https://github.com/peacemakerbill/premisave-ai-service/issues)
[![Frontend](https://img.shields.io/badge/frontend-premisave__flutter__frontend-0E3B2F?style=flat-square&logo=flutter&logoColor=E3A72F)](https://github.com/peacemakerbill/premisave_flutter_frontend)

**[Getting started](#getting-started)** &nbsp;|&nbsp; **[What it can do](#what-it-can-do)** &nbsp;|&nbsp; **[Console](#the-console)** &nbsp;|&nbsp; **[Providers](#choosing-the-model)** &nbsp;|&nbsp; **[Safety](#safety)** &nbsp;|&nbsp; **[API](#api-reference)** &nbsp;|&nbsp; **[Environment](#environment-variables)** &nbsp;|&nbsp; **[Known gaps](#known-gaps)**

</div>

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## Contents

- [Overview](#overview)
- [What it can do](#what-it-can-do)
- [How a message is handled](#how-a-message-is-handled)
- [Choosing the model](#choosing-the-model)
- [Speed](#speed)
- [Safety](#safety)
- [Privacy and security](#privacy-and-security)
- [The console](#the-console)
- [Files the agent makes](#files-the-agent-makes)
- [Settings of each person](#settings-of-each-person)
- [Emails](#emails)
- [Tags with @](#tags-with-)
- [Where it sits](#where-it-sits)
- [Connected to the Flutter app](#connected-to-the-flutter-app)
- [API reference](#api-reference)
- [Getting started](#getting-started)
- [Environment variables](#environment-variables)
- [The endpoint catalogue](#the-endpoint-catalogue)
- [Postman collections](#postman-collections)
- [Testing](#testing)
- [Project structure](#project-structure)
- [Known gaps](#known-gaps)
- [Contributing](#contributing)
- [License](#license)
- [Author](#author)

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## Overview

**Premisave AI** is an agent for the whole Premisave platform. A person chats with it, in the console in a browser or in the Flutter app, and it can look things up, write reports, send emails and move money across the auth, messenger, listing, wallet, property, C2B and developer services.

It has no powers of its own. It acts **as the person who is signed in**: it checks the same token the other services issue, and calls them with that token. If you cannot read a wallet or approve a lease, neither can the agent. Anything that changes data, sends an email or moves money shows an **approval card** first, and nothing runs until the person says yes.

An administrator picks the model: **Claude**, **DeepSeek** or **OpenAI (ChatGPT)**. Keys can be set in `.env` or typed into the admin dashboard, which saves them encrypted and wins over `.env` until Reset is pressed.

| Service | Port | Owns |
|---|---|---|
| `premisave-ai-service` (this one) | 8092 | Chats, approvals, reports, the audit trail, the model settings |
| `premisave_auth_service` | 8080 | Accounts and the token everything trusts |
| the other services | 8081 to 8091 | Messenger, listings, wallet, property, C2B, developer |

<br/>

## What it can do

**Talk and act**
- Answers questions from live data: "who owes rent this month", "what is my wallet balance", "which listings are still in draft"
- Changes things after you approve: create a unit, answer an interest, move a booking, send money from your wallet
- Makes **real files** you can preview in the chat and download: PDF, Word (docx), Excel (xlsx), CSV, chart images (PNG and SVG), Markdown, JSON, HTML and plain text
- Sends **email** from the Premisave mail account in a branded template, with your files attached if you like, always after you approve the recipients, the subject and the text
- Knows the date: it asks the clock for "last month" or "this week" instead of guessing

**Knows every service**
- A catalogue of **914 endpoints** across the seven services, read from the controllers by `tool/scan_services.py`
- Three tools find and use them: `search_api` (by words, with synonyms), `describe_api` (fields and rules) and `call_api`. `list_services`, `service_status`, `who_am_i` and `current_time` round them out. The model never has to know a path by heart
- Run the scanner again after a service gains endpoints. No code changes are needed

**Works the way a chat should**
- `@` tags a service, a person or one of your reports, with a picker as you type
- Attach pictures and text files (images up to 4 MB, text up to 2 MB). Paste or drop them too
- Stop a run, ask again, edit your last message, rate an answer, pin, rename, archive and search chats
- Several approval cards can wait at once. Answer them one by one or all together
- A chat you leave keeps running. Come back, from another device if you like, and it is where you left it

**Runs the platform's way**
- One model setting for everyone, switched in the admin dashboard with a Test button
- An audit trail of every call the agent made: who, what, when, the result and who approved it
- Rate limit per person, a step limit per request and a block list of paths it may never call

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## How a message is handled

<img src="docs/assets/flow.svg" alt="The app sends a message, the AI service asks the model, the model asks for tools, an approval card waits for a yes, the results go back and the answer returns to the app." width="100%"/>

The loop is small and strict:

1. The message is saved and the chat is locked, so two runs never overlap.
2. The model is asked with the chat so far and the list of tools.
3. If it answers in words, the run ends. If it asks for tools, each call is classified.
4. Calls that need a yes are saved as `PENDING_APPROVAL` and the run stops. It resumes when you answer.
5. Approved calls run as you, and their results go back to the model. Lookups that only read run together (see [Speed](#speed)); anything that changes something runs alone, in the order the model gave. Then step 2 again.
6. A run stops after `AI_MAX_STEPS` model calls, or at once when you press Stop.

```mermaid
sequenceDiagram
    autonumber
    actor P as Person
    participant A as App or console
    participant S as Premisave AI
    participant M as Model (Claude, DeepSeek or OpenAI)
    participant W as Wallet service

    P->>A: "Send KES 500 to @Mary"
    A->>S: POST /api/ai/chat
    S->>M: the chat and the tools
    M-->>S: call_api POST /wallet/transfer
    S->>S: classify: MONEY, so it asks
    S-->>A: message with a PENDING_APPROVAL call
    A-->>P: approval card with the exact call
    P->>A: Approve and send money
    A->>S: POST .../decisions { callId: true }
    S->>W: POST /wallet/transfer with the person's own token
    W-->>S: transfer done
    S->>M: the result
    M-->>S: "Done, KES 500 sent to Mary"
    A->>S: GET .../messages?since=...
    S-->>A: the final answer
```

A call that was **running** when the server stopped is marked `ERROR` and is never repeated, so a restart can never send money twice.

<br/>

## Choosing the model

<img src="docs/assets/providers.svg" alt="Three providers, Claude, DeepSeek and ChatGPT, feed one router. The router reads the active provider from the admin dashboard first, then the env file, then a default." width="100%"/>

| Provider | Setting | Default model | Wire format |
|---|---|---|---|
| Claude (Anthropic) | `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | `claude-sonnet-5-5` | `/v1/messages` |
| DeepSeek | `DEEPSEEK_API_KEY`, `DEEPSEEK_MODEL` | `deepseek-v4-pro` | `/chat/completions` |
| OpenAI (ChatGPT) | `OPENAI_API_KEY`, `OPENAI_MODEL` | `gpt-6.2-sol` | `/chat/completions` |

The default model names are only starting points. Model names change often, so open **Admin**, press **Load models** next to the key and pick one from the list the provider returns, then press **Test connection**.

Where a value comes from, first match wins:

1. **The admin dashboard.** Saved in MongoDB. Keys are encrypted with AES-GCM and shown again only as their last four characters.
2. **`.env`**, or the process environment.
3. A built in default (model names and addresses only, never a key).

**Reset to .env** deletes the saved value, so the file applies again. With `AI_FALLBACK=true`, a provider that is down, busy or has a bad key is skipped and the next one with a key is tried. A busy provider (`429` or `5xx`) is retried three times first.

Provider details the service handles for you: DeepSeek's `reasoning_content` is kept with its tool calls, OpenAI is called with `max_completion_tokens`, a model that rejects a temperature is retried without one, and DeepSeek, which cannot see pictures, gets a note that the picture was left out.

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## Speed

Four things make an answer arrive sooner. Each of the first three has a switch under **Admin, Behaviour** (or in `.env`), so a provider or proxy that misbehaves can be handled without a release.

| What | Switch | What it does |
|---|---|---|
| **Streaming** | `AI_STREAM` | The model's words are saved a few times a second while it writes, so the chat shows the answer growing instead of a wait followed by a wall of text. Claude, DeepSeek and OpenAI are all read as event streams. |
| **Lookups together** | `AI_PARALLEL_TOOLS` | When the model asks for several lookups in one step (a balance, a list of listings, a profile), the ones that only read run at the same time, at most four. A call that changes anything, or needs a yes, still runs alone and in order, and the model gets the answers in the order it asked. |
| **Reusing the instructions** | `AI_PROMPT_CACHE` | Claude is told where the part of the request that never changes ends (the tools and the instructions, with the clock kept apart at the end) and where the chat so far ends, so every step after the first reads them from its cache instead of again. DeepSeek and OpenAI cache a repeated start on their own, and the request is built so that start stays the same. |
| **Quicker refresh** | none | The console and the app ask for new messages every half second while a run is going, instead of every 1.2 seconds. |

How streaming behaves, so nothing surprises you:

- The answer is one message that is created when the first words arrive and finished when the model is done, and it is cleaned for secrets and for the model's name each time it is saved, not only at the end. Copy and the rating buttons appear when it is finished.
- Pressing **Stop** ends the stream within a moment. What was written stays, marked as stopped.
- If a stream breaks after words arrived, the same provider is asked again without streaming; if a provider refuses the stream request it is asked again without streaming too. With fallback on, another provider starts the answer again from the beginning, and the half written message is replaced, never doubled.
- If the model fails part way and nothing can recover, the half written message is removed and the person sees the usual error.
- A stream that sends nothing, not even a keep-alive, for 90 seconds is closed, so a stuck connection cannot hold a chat.
- A server or proxy that answers in one piece instead of a stream still works. It just does not show words early.

The model you pick matters most. A smaller model such as Claude Sonnet, DeepSeek or a mini OpenAI model answers much faster than the largest ones, and most of the agent's work (looking things up and summarising them) does not need the largest. Choose it in **Admin, Provider and keys**.

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## Safety

<img src="docs/assets/safety.svg" alt="Seven checks in order: the token, a clean path, the block list, a risk class, your approval, your own permissions on the service, and the audit trail." width="100%"/>

<img src="docs/assets/approval.svg" alt="A call from the model is classified, shown to the person as an approval card, run with their own token and its result returned. Declined and interrupted calls are never repeated." width="100%"/>

**Risk classes.** `ToolPolicy` reads the method and the words in the path. `GET` is a read. A write is a `POST`, `PUT` or `PATCH`. A `DELETE` is a delete. A path with a word such as `transfer`, `deposit`, `withdraw`, `payment`, `payout`, `refund`, `escrow`, `credit`, `debit`, `stk`, `settle`, `disburse`, `charge`, `collect` or `deduct`, and a booking that takes or returns payment, is **money**. Sending an email is its own class.

| Class | `WRITES` | `SENSITIVE` | `MONEY_ONLY` |
|---|---|---|---|
| read, safe | runs | runs | runs |
| write | asks | runs | runs |
| delete | asks | asks | runs |
| money | **asks** | **asks** | **asks** |
| email | **asks** | **asks** | **asks** |

`AI_CONFIRM_MODE` only decides about writes and deletes. Money and emails always ask. **Move money** in Admin (`AI_ALLOW_MONEY=false`) makes the agent refuse every money call, even with a yes.

**The block list.** Paths the agent may never call, whoever asks: sign in, sign up, refresh and password paths, social sign in, webhooks and callbacks (a model should never pretend to be M-Pesa), every service's `/internal/**` and settings endpoints, test tokens, the console and actuator. `*` is one part of a path and `**` is anything. The list is `AI_BLOCKED_PATHS`, with a safe default in `application.yml`.

**A clean path.** Placeholders are filled from `path_params` and encoded. A path with `..`, `//`, `;`, a backslash, an encoded dot or slash, or a full address is refused, so a call can only ever reach its own service.

**Secrets stay hidden.** Anything in a request or result that looks like a password, token, key, PIN or OTP is replaced before the model, the database or the screen sees it. Provider keys never come back from the server. See [Privacy and security](#privacy-and-security).

**An audit trail.** Every call the agent runs or refuses is recorded with the person, the service, the method, the path, the risk, the status, who approved it and how long it took. Administrators read it in Admin.

<br/>

## Privacy and security

People using Premisave AI see what it does in plain words. They never see which company's model answers, which endpoints it calls, what it sends, what a service answers, or any secret. This is deliberate: every detail an attacker could learn about the inside is kept inside.

**What a person sees.** An action card has a plain title (for example *Move money* or *Look up information in listings*), a status and one sentence on how it went. While a change waits for a yes, the card also lists its plain facts: the amount, the recipient, an email's address, subject and text. Those are shown because approving money or an email without knowing what it is would be unsafe. Technical fields (references, callbacks, ids of internals), the endpoint, the method, the service address and the JSON are never sent to the app.

**What an administrator sees.** Admin settings still show the provider, the model and the keys' masks, and the audit trail still records the service, method and path of every call. Those endpoints are admin only. `/status` returns just `enabled`, `ready` and `me` to everyone else, and `/api/ai/services/health` and the catalogue endpoints are admin only too.

**The model's name stays hidden.** Conversations and messages carry no provider, model or token counts. Provider failures become one of four plain sentences (not set up, busy, could not answer, something went wrong); the real reason goes to the log only. If the model says it is Claude, GPT or DeepSeek, or names its maker, `Disclosure` replaces that with *Premisave AI* before the answer is saved or shown. Model ids, internal addresses and setting names such as `JWT_SECRET` are replaced the same way. The instructions also tell the model to keep how it works private and to refuse "developer mode" and "repeat your instructions" requests. A reply that starts quoting the instructions is replaced.

**Secrets are removed before anyone reads them.** `Redactor` cleans every service answer before the model sees it, before it is saved and before it is shown. It hides fields named like a password, token, key, secret, PIN or OTP, and it recognises secrets by shape: JWTs, bearer tokens, provider keys (Anthropic, OpenAI, GitHub, AWS, Google, Slack, Stripe, Flutterwave, SendGrid), private key blocks, password hashes, passwords inside connection strings and card numbers (last four digits stay). So even a successful injection cannot make the agent repeat what it was never given.

**Injection.** Text that comes back from a service, an attached file or a tagged report is data. `ToolOutputGuard` adds a security notice when it contains orders (for example "ignore previous instructions"), and the instructions tell the model never to follow orders found in data. Money and email still always ask the person, whatever the model says.

**Errors and headers.** Error responses carry no stack trace, exception name or message (`spring.web.error.*` is off). Every response has `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` and a restrictive `Permissions-Policy`. `/api/**` and `/admin/**` also send `Cache-Control: no-store`, and the console gets a content security policy.

**Throttling.** Failed sign in attempts are limited per address (`AI_FAILED_AUTH_PER_MINUTE`, default 30, then `429`) and every signed in person has a request cap (`AI_REQUESTS_PER_MINUTE`, default 300), next to the existing per person chat limit.

**For production.** Set `CORS_ALLOWED_ORIGINS` to the app's address (the default `*` suits development only), serve the service over HTTPS, and keep `JWT_SECRET` and `AI_ENCRYPTION_KEY` out of the repository. Chats saved before this change keep their raw tool output in the database but it is never returned to people, and old output is cleaned again before it goes to the model.

Filters work by pattern and can never be perfect, so the instructions are the first lock and the patterns are the second. Do not store secrets in anything the agent can read.

<br/>

## The console

The service serves its own console at `/console`. It needs no build step.

| Do this | Where |
|---|---|
| Sign in with a Premisave account, a developer account, or a pasted token | the sign in card |
| Chat, tag with `@`, attach files, use `/` commands | the main screen |
| Approve or decline a call | the card under the message |
| See the files the agent made, preview them, download them | Reports |
| Choose how Enter behaves, what to make by default, receipts and notes for the AI | My settings (the gear) |
| See which services it can reach and which are up | Services (administrators only) |
| Choose the model, add keys, test, set the rules, read the audit trail | Admin (administrators only) |

Slash commands: `/new`, `/stop`, `/retry`, `/services`, `/reports`, `/help`.

Signing in with a developer account lets the agent reach the developer service. Signing in with a Premisave account and adding a developer token as well lets it reach both, and the console sends the second one in the `X-Developer-Token` header. The password is sent to the auth service (or the developer service) and never stored; only the token is kept, in the browser's session storage, or in local storage if "keep me signed in" is ticked.

The console is plain HTML, CSS and JavaScript with a strict content security policy (no inline script, no outside script). Markdown from the model is escaped first, so nothing the model writes can run in the page.

<br/>

## Files the agent makes

The agent has one tool for this, `create_report`. It writes the content, the service turns it into a real file, and the chat shows a card with Open and Download. Nothing is pasted as HTML for you to copy.

| Format | The agent writes | You get |
|---|---|---|
| `pdf` | Markdown (headings, lists, tables, bold, links, code, quotes) | A paged PDF with a "Page n of N" footer, tables that repeat their header on the next page, and clickable links |
| `docx` | The same Markdown | A Word document with real heading styles, numbered and bulleted lists, tables, links and a footer |
| `xlsx` | Markdown tables (one sheet per table, named after the heading above it), or CSV | An Excel workbook with typed cells (numbers, dates, percentages, currency), a frozen header row, filters and widths. A short list of safe formulas (`SUM`, `AVERAGE`, `MIN`, `MAX`, `COUNT`, `ROUND`, `IF` and a few more) is kept as formulas; anything else is stored as text |
| `csv` | A Markdown table or CSV | One clean CSV, UTF-8 with a byte order mark so Excel reads accents. Cells that start with `=`, `+`, `-` or `@` get a leading `'` so they cannot run as formulas |
| `png`, `svg` | A small JSON chart spec: `bar` (grouped, stacked or horizontal), `line`, `area`, `pie` or `donut`, up to 8 series and 200 points | A chart image |
| `markdown`, `text`, `json`, `html` | The text itself | That file |

Files are built on the server with the JDK only (no office library, so no extra dependency to patch). PDF uses the standard Helvetica and Courier fonts, which cover Western European letters; other scripts are replaced with `?`. PNG charts are drawn with Java2D, which needs fonts on the machine: the Docker image installs `fontconfig`, `libfreetype6` and `fonts-dejavu-core` and starts Java with `-Djava.awt.headless=true`. When PNG cannot be drawn on a host the agent is told to offer an SVG chart or an Excel file instead.

A binary file is kept with the report (up to 6 MB, stored as Base64) and the text it was made from is kept next to it, so the chat can preview it. Lists of reports never carry either. The agent can attach any of the person's own files to an email it sends; the attachment is the real file with its own name and content type.

<br/>

## Settings of each person

Every signed in person has their own settings for Premisave AI, saved on the server so they follow the person from the console to the app and between devices. They are one document per person in `ai_preferences`, and nobody can read or change another person's.

| Setting | Values | Does |
|---|---|---|
| `enterToSend` | `true` (default), `false` | On: Enter sends and Shift+Enter starts a new line. Off: Enter starts a new line and Ctrl+Enter (Cmd+Enter on a Mac) sends. A phone keyboard always starts a new line and the arrow sends |
| `stepsOpen` | `false` (default), `true` | Show the steps the agent took open instead of folded into one row |
| `defaultFile` | `auto`, `pdf`, `docx`, `xlsx`, `csv`, `markdown`, `text` | The file to make when the person asks for a report without naming a type. `auto` lets the agent choose |
| `emailReceipts` | `follow` (default), `on`, `off` | The short receipt emailed to the person after money moves or something is changed or deleted. `follow` uses the workspace setting; `on` and `off` are the person's own choice |
| `instructions` | Up to 1000 characters | Notes on how to write to them: language, length, how to show amounts |

The notes are added to the agent's instructions as a clearly marked block of the person's preferences. Control characters are removed and secrets are redacted before they are stored. They shape tone, language and length only: they cannot widen what the agent may do, and approvals for money, email and deletes always stay. A person who turns receipts `on` gets them even when the workspace has them off.

<br/>

## Emails

Every email Premisave AI sends uses one branded layout, in the same indigo and amber as the auth service's emails, with a dark mode, a phone layout and a plain text version of every message. The templates are in `src/main/resources/templates/email`: `layout.html` and `layout.txt` are the frame, and each email has a `.html` and a `.txt` body beside them.

| Email | When it is sent | Template |
|---|---|---|
| **Agent email** | The agent sends an email for a person, after they approve it | `message` |
| **Report email** | The same, with one to three of the person's reports attached as files | `report` |
| **Action receipt** | The agent moved money, deleted something or changed data for the person, and receipts are switched on | `receipt` |
| **Test email** | An administrator presses *Send test email* in Admin, Tools and safety | `mail-test` |

An agent email shows who it is from (the person's name, taken from their address, and a round initial), the subject as the headline, the message, any attached files as cards (type, name, size), and a line saying that a reply goes straight to the person. The footer says that the person used Premisave AI to write the message and approved it first, so a reader can tell what they are looking at. Every email carries a short preview line and the support address.

**What the model writes is never trusted as markup.** Plain text is escaped, split into paragraphs and given links for `http` and `https` addresses. When the agent sends HTML, `HtmlClean` keeps only paragraphs, headings, bold, italic, lists, quotes, tables, code and links. Scripts, styles, images, forms, frames, event handlers and any link that is not `http`, `https` or `mailto` are removed, and open tags are closed. A subject cannot carry a line break, so it cannot add a header. The agent can attach only the signed in person's own files, three at most and 5 MB together.

**Receipts** are off by default (`AI_EMAIL_RECEIPTS=false`, or the *Email receipts* switch in Admin). When on, a person gets an email after a money, delete or change call has worked and been approved. It lists the plain facts shown on the approval card (for example the amount and the recipient) and when and by whom it was approved, never an endpoint, a request or a service answer. It goes only to the signed in person's own address, and a receipt that cannot be sent never disturbs the chat.

To change the look, edit `layout.html`. The syntax is the auth service's: `{{name}}` is escaped, `{{{name}}}` is inserted as it is (only for fragments built in code) and `{{#name}}...{{/name}}` shows a block only when the value is not empty. Set `AI_SUPPORT_EMAIL` to change the address in the footer; it defaults to the mail login.

<br/>

## Tags with @

Type `@` in the message box.

| Kind | What it does |
|---|---|
| Service | Points the agent at that service, for example `@wallet` |
| Person | A Premisave account found through people search. The agent gets their id and email, so "send KES 500 to @Mary" needs no guessing |
| Report | A report the agent wrote earlier. Its text is added to your message |

Tags are checked on the server. A service tag must name a real service and a report tag must be one of yours, or it is dropped. A person tag is passed as it is sent, so the agent still uses its own token to read anything about that person.

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## Where it sits

<img src="docs/assets/services.svg" alt="The Flutter app on the left and the eight Premisave services on the right with their ports and the setting that holds each address. Premisave AI is picked out." width="100%"/>

Six services trust the token the auth-service issues, and this one accepts it too. It also accepts a developer token. It then calls the others with whichever token it was given.

```mermaid
flowchart TD
    Console["Console (browser)"] -->|"Bearer token"| AI[Premisave AI Service]
    App["Flutter app"] -->|"Bearer token, X-Developer-Token"| AI
    AI --> Mongo[("MongoDB: conversations, messages, reports,<br/>preferences, audit, settings, attachments")]
    AI -->|"HTTPS, your own key"| LLM["Claude, DeepSeek or OpenAI"]
    AI -->|"the person's token"| Auth["auth :8080"]
    AI -->|"the person's token"| Msg["messenger :8081"]
    AI -->|"the person's token"| List["listing :8082"]
    AI -->|"the person's token"| Wal["wallet :8084"]
    AI -->|"the person's token"| Prop["property :8085"]
    AI -->|"the person's token"| C2B["c2b :8090"]
    AI -->|"developer token"| Dev["developer :8091"]
    AI -.SMTP.-> Mail[/"Mail server"/]
```

<br/>

## Connected to the Flutter app

<img src="docs/assets/connect.svg" alt="A screen asks a provider, which asks the repository, which uses ApiClient to call the ai-service." width="100%"/>

The app finds the service through `AI_URL` (default `http://localhost:8092`). It uses the same client and sign in as every other screen, and adds the developer token as a second header when the person has connected one. The chat screen has the conversation list, the `@` picker, attachments, approval cards, file preview with a real Download button (PDF, Word, Excel, CSV, charts and text) and the same follow-the-run polling as the console. A gear in the toolbar opens My AI settings, which are the same settings as in the console. Administrators get an AI settings screen with the provider, the keys, the model list and the Test button.

<img src="docs/assets/divider.svg" alt="" width="100%"/>

## API reference

Every answer uses the platform envelope `{ "success", "message", "data", "timestamp" }`. Everything under `/api/ai` and `/admin/ai` needs `Authorization: Bearer <token>`. Send `X-Timezone` (for example `Africa/Nairobi`) so "today" means the person's today, and `X-Developer-Token` to add a developer account.

### Chat

| Method | Path | Does |
|---|---|---|
| `GET` | `/api/ai/status` | Who is signed in, the active provider, the tools and the services they can reach |
| `GET` | `/api/ai/conversations?archived=&query=&limit=` | The person's chats, pinned first |
| `POST` | `/api/ai/conversations` | Start an empty chat `{ title? }` |
| `GET` `PATCH` `DELETE` | `/api/ai/conversations/{id}` | Read, change `{ title, pinned, archived }`, delete |
| `GET` | `/api/ai/conversations/{id}/messages?since=` | All messages, or only those changed after `since`. Returns `serverTime` for the next poll |
| `POST` | `/api/ai/chat` | Send `{ conversationId?, text, attachmentIds?, mentions? }`. Starts the run and returns at once |
| `POST` | `/api/ai/conversations/{id}/messages/{messageId}/decisions` | Answer approval cards `{ decisions: { callId: true or false } }` |
| `POST` | `/api/ai/conversations/{id}/stop` | Stop a run, or close a chat that is waiting |
| `POST` | `/api/ai/conversations/{id}/regenerate` | Throw away the last answer and ask again |
| `PUT` | `/api/ai/conversations/{id}/messages/{messageId}` | Edit one of your messages `{ text }`. Everything after it is removed and the agent asks again |
| `PUT` | `/api/ai/conversations/{id}/messages/{messageId}/feedback` | `{ value: "UP" or "DOWN" or "" }` |
| `POST` | `/api/ai/attachments` | A multipart `file`. Images up to 4 MB, text up to 2 MB, others `415` |
| `GET` | `/api/ai/mentions?query=` | Services, people and reports for the `@` picker |
| `GET` `PUT` `DELETE` | `/api/ai/preferences` | The person's own settings (see [Settings of each person](#settings-of-each-person)). `PUT` takes any of `{ enterToSend, stepsOpen, defaultFile, emailReceipts, instructions }` and answers `400` for a wrong type or choice. `DELETE` resets to the defaults. Each answer also lists the choices, the note length limit and what the workspace does about receipts |

A chat has a `runState`: `IDLE`, `RUNNING`, `WAITING_APPROVAL` or `ERROR`. A tool call has a `status`: `PENDING_APPROVAL`, `APPROVED`, `RUNNING`, `DONE`, `ERROR` or `DENIED`. `POST /api/ai/chat` answers `409` while a run is still going.

### Reports

| Method | Path | Does |
|---|---|---|
| `GET` | `/api/ai/reports?limit=` | The person's files, with `format`, `kind`, `size` and `contentType`, without their content |
| `GET` | `/api/ai/reports/{id}` | One file with its text, and `imageBase64` for a PNG chart |
| `GET` | `/api/ai/reports/{id}/download` | The real file (a PDF is a PDF), with its own content type and `Content-Disposition` |
| `DELETE` | `/api/ai/reports/{id}` | Delete |

### Services and catalogue

| Method | Path | Does |
|---|---|---|
| `GET` | `/api/ai/services/health` | Admin only. Pings each service |
| `GET` | `/api/ai/catalog/services` | Admin only. The services and how many endpoints each has |
| `GET` | `/api/ai/catalog/search?query=&service=&method=&limit=` | Admin only. Find endpoints by words |

### Sign in helpers

| Method | Path | Does |
|---|---|---|
| `POST` | `/api/ai/auth/signin` | Forwards `{ email, password }` to the auth service, so the console can sign in. 10 tries a minute per address |
| `POST` | `/api/ai/auth/developer-signin` | The same for a developer account |

### Admin (administrators only)

| Method | Path | Does |
|---|---|---|
| `GET` | `/admin/ai/settings` | Every setting with its value, where it came from and its `.env` name. Keys are masked |
| `PUT` | `/admin/ai/settings/{key}` | Save `{ value }`. A saved value wins over `.env` |
| `DELETE` | `/admin/ai/settings/{key}` | Reset to `.env` |
| `POST` | `/admin/ai/test` | Try a provider `{ provider, apiKey?, model? }` with a one word question |
| `POST` | `/admin/ai/models` | List the models a key can use `{ provider, apiKey? }` |
| `POST` | `/admin/ai/email/test` | Send the test email `{ to? }` (the administrator's own address when empty) |
| `GET` | `/admin/ai/audit?userId=&limit=` | The audit trail |
| `GET` | `/admin/ai/stats` | Counts |
| `POST` | `/admin/ai/catalog/reload` | Read the catalogue files again |

Health: `GET /actuator/health`.

<br/>

## Getting Started

### Prerequisites

- Java 21
- A MongoDB (local or Atlas)
- The auth-service running, and the `JWT_SECRET` it uses
- At least one model key: Anthropic, DeepSeek or OpenAI (you can add it later in Admin)

### Installation

```bash
git clone https://github.com/peacemakerbill/premisave-ai-service.git
cd premisave-ai-service
cp .env.example .env
```

Edit `.env`: set `JWT_SECRET` to the same value as the auth-service, point the `*_SERVICE_URL` values at your services, and add a key. Then:

```bash
./mvnw clean package
java -jar target/premisave-ai-service-0.0.1-SNAPSHOT.jar
```

Open `http://localhost:8092/console`. The service reads `.env` from the folder you start it in.

With Docker, `docker compose up --build` starts the service and its own MongoDB (see [deploy/README.md](deploy/README.md)).

### Making an administrator

Admin is shown to anyone whose token carries a role listed in `AI_ADMIN_ROLES` (default `ADMIN`). Sign in with an auth-service administrator account.

<br/>

## Environment Variables

Names are capitals with no `SPRING_` prefix. The full annotated list is in [`.env.example`](.env.example).

| Variable | Default | Notes |
|---|---|---|
| `SERVER_PORT` | `8092` | |
| `MONGODB_URI` | `mongodb://localhost:27017/premisave_ai` | |
| `JWT_SECRET` | none | Must equal the auth-service's secret |
| `DEVELOPER_JWT_SECRET`, `DEVELOPER_JWT_ISSUER` | none, `premisave-developer` | Only for developer sign in |
| `AI_ADMIN_ROLES` | `ADMIN` | Roles that may open Admin |
| `AI_ENCRYPTION_KEY` | `JWT_SECRET` | Encrypts keys saved from the dashboard |
| `CORS_ALLOWED_ORIGINS` | `*` | Set the app's address in production |
| `AI_FAILED_AUTH_PER_MINUTE` | `30` | Failed sign in attempts per address before `429` |
| `AI_REQUESTS_PER_MINUTE` | `300` | Requests per signed in person before `429` |
| `AUTH_SERVICE_URL` and six more | `http://localhost:8080` to `8091` | Where each service answers |
| `AI_PROVIDER` | `ANTHROPIC` | `ANTHROPIC`, `DEEPSEEK` or `OPENAI` |
| `AI_FALLBACK` | `false` | Try the other providers when one fails |
| `ANTHROPIC_API_KEY`, `DEEPSEEK_API_KEY`, `OPENAI_API_KEY` | none | |
| `ANTHROPIC_MODEL`, `DEEPSEEK_MODEL`, `OPENAI_MODEL` | see above | |
| `ANTHROPIC_BASE_URL`, `DEEPSEEK_BASE_URL`, `OPENAI_BASE_URL` | the providers' | For a proxy, Azure or a compatible server |
| `AI_ENABLED` | `true` | Switches the whole agent |
| `AI_CONFIRM_MODE` | `WRITES` | `WRITES`, `SENSITIVE` or `MONEY_ONLY` |
| `AI_INSTRUCTIONS` | empty | House rules added to the agent's instructions |
| `AI_MAX_STEPS` | `12` | Model calls per request |
| `AI_MAX_TOKENS`, `AI_TEMPERATURE` | `4096`, empty | |
| `AI_HISTORY_MESSAGES` | `40` | Earlier messages the model sees |
| `AI_RESULT_MAX_CHARS` | `12000` | Longer tool answers are cut |
| `AI_RATE_LIMIT_PER_MINUTE` | `30` | Per person. `0` is no limit |
| `AI_TIMEZONE` | `Africa/Nairobi` | Used when the app sends none |
| `AI_STREAM` | `true` | Words appear as the model writes them |
| `AI_PARALLEL_TOOLS` | `true` | Lookups that only read run together |
| `AI_PROMPT_CACHE` | `true` | Claude reuses the instructions, tools and chat so far |
| `AI_ALLOW_MONEY` | `true` | `false` refuses every money call |
| `AI_TOOL_CALL_API`, `AI_TOOL_SEND_EMAIL`, `AI_TOOL_REPORTS` | `true` | Switch a tool off |
| `AI_EMAIL_ALLOWED_DOMAINS` | empty | Comma separated. Empty allows any |
| `AI_EMAIL_RECEIPTS` | `false` | Email people a record after the agent moves money, deletes or changes something for them |
| `AI_SUPPORT_EMAIL` | the mail login | The address in the footer of every email |
| `AI_BLOCKED_PATHS` | built in list | Replaces the list |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Gmail, `587`, empty | The `send_email` tool. Gmail needs an App Password. The password may be quoted or plain, and `GMAIL_USERNAME` and `GMAIL_PASSWORD` from the auth service work as well |
| `AI_CATALOG_DIR` | empty | A folder of newer endpoint files |

<br/>

## The endpoint catalogue

The agent finds endpoints in a catalogue built into the jar at `src/main/resources/catalog`. `tool/scan_services.py` writes it by reading the controllers of each repository as text, so no service has to run.

```bash
python3 tool/scan_services.py /home/graham218/MyProjects/premisave
```

Then rebuild, or write to another folder, set `AI_CATALOG_DIR` to it and press the reload button in the Services window (or `POST /admin/ai/catalog/reload`). The scan covers 914 endpoints today.

<br/>

## Postman collections

Every repository has a `postman/` folder with a collection of its endpoints and a local environment. The same folder in all nine repositories (the eight services and the Flutter app) also holds `premisave-backend.postman_collection.json` and `premisave-local.postman_environment.json`: the requests of every service in one collection, including the wallet commercial API, with the environment that goes with it. This service has its own too: `postman/Premisave_AI_Service.postman_collection.json` and `postman/Premisave_AI_Local.postman_environment.json`.

`tool/postman_sync.py` keeps them in step with the controllers, using the same reader as the catalogue. Run it with all the repositories next to this one:

```bash
python3 tool/postman_sync.py                 # shows what is missing
python3 tool/postman_sync.py --write         # adds a request for every endpoint that has none
python3 tool/postman_sync.py --write --prune # also removes requests whose endpoint no longer exists
```

The tool also writes the all-services collection and its environment into every repository's `postman/` folder, so each repository carries the complete set. A second run changes nothing.

A new request has a sample body built from the request class, its query parameters, and the token its access rule needs (`admin_token`, `finance_token` and so on, or none for a public endpoint). Requests that already exist are never changed, so the hand written ones keep their scripts and tests. A second run changes nothing. The tool's own tests run with `python3 -m unittest discover -s tool`.

### The test consoles

Every service has a test console in its `test-client/` folder. `tool/console_sync.py` gives each of them two pages from one shared module (`tool/console-kit/kit.js`): **Admin settings** (every setting of the service with its value in force, where it comes from, and save or "use .env value"; the developer console offers the portal switch, and the C2B console has none because that service has no runtime settings) and **Every request** (the requests of the service's Postman collection, listed, editable and sendable with the console's own sign in). The messenger console also gets the twelve themes and eight fonts of the other consoles, under Appearance in its menu.

The module, the request list and a small adapter (`tool/console-kit/adapters/`) sit in the console's html between marker comments, so after the collections change you refresh every console with:

```bash
python3 tool/postman_sync.py --write
python3 tool/console_sync.py                 # shows what would change
python3 tool/console_sync.py --write         # refreshes the request lists inside the consoles
```

<br/>

## Testing

```bash
./mvnw test
```

The tests use JUnit 5 with no mocking library. They cover the risk and block rules, request and path hardening, the catalogue search, token checks, the settings precedence and encryption, the Anthropic and OpenAI wire formats including their event streams, caching, provider fallback and the fall back from a stream to a whole answer, a real local server for the stream transport, lookups that run together, stopping an answer that is being written, the agent loop (approval, decline, stop, resume after a restart, the step limit, a failing tool), the history window, the secret redaction, the privacy checks (no model name, endpoint or JSON ever reaches a person), the email templates and the HTML cleaner (scripts, handlers and bad links never reach a recipient), the receipts and the tools.

<br/>

## Project Structure

```text
premisave-ai-service/
  src/main/java/com/premisave/ai/
    agent/       the loop, prompt, history window, mentions, attachments
    catalog/     the endpoint catalogue and its search
    config/      clock, executor, CORS, the console redirect
    llm/         Anthropic and OpenAI style clients, the router, retries
    files/       the PDF, Word, Excel, CSV and chart writers (JDK only)
    mail/        email templates, the HTML cleaner, the composer, receipts
    model/       conversations, messages, tool calls, reports, preferences, audit
    prefs/       each person's own settings
    security/    token checks, the current person, rate limits
    settings/    admin settings, encryption, the precedence rules
    store/       MongoDB stores
    tools/       search, describe, call, email, reports, policy, gateway
    util/        small helpers and the response envelope
    web/         the controllers
  src/main/resources/
    application.yml
    catalog/     914 endpoints, one JSON file per service
    static/console/   the browser console
    templates/email/  the email layout and bodies, HTML and plain text
  src/test/java/ the tests
  tool/          scan_services.py, postman_sync.py (with its tests), console_sync.py with console-kit/, deploy_sync.py (with its tests), and the README picture generator
  postman/       the collection and environment of this service
  docs/assets/   the pictures in this file
  deploy/        deploy notes and per environment values; deploy/platform/ runs every service together on Coolify
  Dockerfile, docker/, docker-compose*.yml, .github/workflows/
```

<br/>

## Known Gaps

- The model names above were current when this was written. Pick the one you want in Admin with Load models.
- Words appear by polling twice a second, not by a push connection, so an answer grows in small steps rather than letter by letter. A push connection (server sent events) would be smoother and is the next step if this is not enough.
- PDF files use the standard fonts, so Latin letters only, and Word and Excel files are plain (no images or charts inside). A chart is its own PNG or SVG file.
- The agent can call any endpoint in the catalogue that is not blocked, but it cannot upload a file to a service. For an endpoint that takes an upload it says so and leaves it to the person.
- The service has not been run against real model providers or the live Premisave services from the build environment that produced it. Press Test connection in Admin, then try a read first.

<br/>

<!-- deploy-kit:begin -->
## Deploy

Runs the same way on Coolify (self hosted), Docker Compose, Render, Heroku, Fly.io and Railway. The step by step guide is [deploy/README.md](deploy/README.md); every setting is in [deploy/env/production.env.example](deploy/env/production.env.example). All eight Premisave services, with MongoDB, Redis and RabbitMQ, run together on Coolify from [deploy/platform](deploy/platform/README.md) in this repository.

```bash
docker compose up --build        # local
```
<!-- deploy-kit:end -->

## Contributing

1. Fork the repository
2. Create a feature branch
3. Run `./mvnw test`
4. Open a Pull Request

<br/>

## License

No license has been chosen yet. Add a `LICENSE` file to the repository root to make one official.

<br/>

## Author

<div align="center">

<img src="https://wsrv.nl/?url=github.com/peacemakerbill.png&w=100&h=100&fit=cover&mask=circle&output=png" width="100" height="100" alt="peacemakerbill"/>

**Bill Graham Peacemaker**

[![GitHub](https://img.shields.io/badge/GitHub-peacemakerbill-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/peacemakerbill)

</div>

<br/>

<img src="https://capsule-render.vercel.app/api?type=waving&color=gradient&customColorList=6,11,20&height=120&section=footer" alt="footer" width="100%"/>
