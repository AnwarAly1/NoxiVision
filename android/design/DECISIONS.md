# Design decisions

Each decision with its date and who made it. The process is NoxForge's (`design/OWNER_DECISIONS.md`):
three variants for a key screen, scored by the rules below, the winner built, the others kept here.

## 2026-12-06 · Follow NoxForge's design standards

**Owner:** "I want to fully enhance its UI … use the project NoxForge as reference … follow the same
standards NoxForge app follows, like the Apple principal design."

- `DESIGN.md` written from NoxForge's `design/DESIGN.md`, its redesign foundations and its unslop
  audit, for a camera app. The tokens do not change: Graphite, IBM Plex Sans, the radius and spacing
  scales were already NoxForge's (2026-12-06 rebrand). What changes is how the screens are built.

## 2026-12-06 · Session screen: variant A, Viewfinder

Three variants in `proposals/session/`. Scored with NoxForge's Gate 3 rules
(`OWNER_DECISIONS.md`), out of 10:

| criterion | weight | A · Viewfinder | B · Conversation | C · Assistant card |
|---|---|---|---|---|
| taps for the screen's job | 30 % | 9 | 10 | 8 |
| what is visible at 390 dp, uncrowded | 25 % | 9 | 7 | 8 |
| follows `DESIGN.md`, no banned pattern | 20 % | 9 | 9 | 9 |
| one focal point | 15 % | 9 | 6 | 8 |
| reuses what exists | 10 % | 7 | 9 | 6 |
| **total** | | **8.80** | **8.35** | **8.00** |

Taps, connected, from the session screen:

| job | A | B | C |
|---|---|---|---|
| ask about what you see, by voice | 1 | 1 | 1 |
| change mode | 1 | 1 | 2 |
| type a question | 2 | 1 | 2 |
| read the whole conversation | 1 | 0 | 1 |
| switch phone and glasses | 1 | 1 | 1 |
| start a new conversation | 2 | 1 | 1 |

Why A: asking by voice is one tap in all three, so the camera decides it. B shrinks the picture to a
card a third of the screen tall, and a vision app's main information is the picture; it also splits
the eye between the camera and the chat. C puts a mode change behind a sheet. A keeps the whole picture,
puts every control in the thumb zone, and has one focal point, the shutter.

What A takes from the others: B's bubbles, in A's conversation sheet.

What changes from the iOS app (PARITY Δ, recorded there):

- The connection pill and the turn-state pill become one status capsule.
- The mode pills become a wheel of words; the mode's own colour leaves the session screen (§2.5).
- Quick actions stay chips, shown when the conversation is empty and for 4 s after a mode change.
- The message field moves behind a keyboard button; the transcript moves into a sheet, with the last
  answer as a caption.
- Reset moves into the conversation sheet and is renamed New conversation, so it is never one stray tap
  away.

## 2026-12-06 · Settings: an index of subjects

A small screen in NoxForge's terms, so one version from established patterns
(`proposals/settings/index.html`), not three. NoxForge's owner made the same call for NoxForge's
Settings on 2026-10-21 ("a long list with everything in one linear list … I want it organized").

- The index: the connection with Connect or Disconnect, then Server, Modes, Camera, Glasses, Voice and
  Background, each showing what it is set to, then the version.
- Each subject is its own page of grouped rows. Server's fields are form rows.
- Speech language and the ElevenLabs voice are sheets, not dialogs.
- The ElevenLabs section joins Voice as "Replies".

## 2026-12-06 · Small things, applied everywhere

- Permission rationale: a sheet, not a dialog.
- Deleting a custom mode from its editor: an Undo toast on the Modes page, not a confirm (§11).
- Toasts: NoxForge's toast (glyph, message, action, close, countdown hairline).

## 2026-12-06 · The deck is opaque

Built first on `Bar` (the ground at 88 %), as NoxForge's floating bars. Over the camera, with no blur
behind it, the picture's shapes showed through the shutter and the wheel, and a white mug read as a
second button. The deck now sits on the ground, opaque, as a camera app's own band; the status capsule
and the caption stay on `Bar`, since they float over the picture rather than end it (`DESIGN.md` §8, §9).

## 2026-12-06 · New logo, app icon and launch splash

**Owner:** "I want to integrate a new logo … for the app icon, and also I want to create a splash
screen for the app. I made you one." The logo is kept as
`brand/noxivision-logo.png`, the splash design as `brand/splash-design.html`.

- **The logo** replaces the noxi lockup on the welcome card and at the foot of Settings, in its own
  colours. Its wordmark names the app there, so the footer no longer writes "Noxi Vision" under it.
- **The app icon** is the logo's mark, the ∞ and the mascot, without the wordmark: words do not read at
  launcher size, and the launcher writes the name under the icon. It sits in the adaptive icon's
  66 dp safe circle on the splash's ground, `#0B0C11`. The themed icon (Android 13+) is the mark's
  light parts in one ink, so the loops and the mascot's eyes stay open.
- **The splash** is the owner's design, ported to Compose with the same timeline, curves, colours and
  type (DM Mono, bundled): the brackets and the glow, the traced ∞ with its comet, the scan line, the
  ∞ resolving, the mascot's drop, "Noxi" then "Vision", the sheen, and the status walking through
  "Waking up", "Pairing glasses", "Linking Claude Code" and "Ready". It is exempt from `DESIGN.md` §12
  (gradients, capitals, a second colour); nothing else borrows from it.
- **What the port adds.** The design runs once and stops; the app needs an end. "Ready" holds for
  0.4 s, then the splash fades into the session (5 s in all), which has started underneath, so the
  connection is under way when it appears. A tap skips it. It plays once per process, from the
  launcher only: not when Meta AI or a notification brings the app back, not over a session that
  "Hey Claude" kept running, and not with animations turned off. "Linking Claude" replaces "Linking
  Claude Code" when the app talks to the Gateway (the design's `service` setting). Android 12+ shows
  its own launch screen first; it is the splash's ground with no icon, so the two meet seamlessly.
- **The status lines are the design's script**, timed, not a report: "Pairing glasses" shows even when
  the phone's camera is the source (the app always starts on it).

## 2026-12-06 · The assistant speaks as a British man

**Owner:** "I want to change the voice assistant to a male with a British accent, something like that,
like Jarvis." Asked where the voice should come from, the owner chose both: ElevenLabs when the app
has a key, the phone's own voice otherwise and whenever ElevenLabs fails.

- **ElevenLabs:** the default voice is **Eldrin**, "Crisp British Baritone" (`6WwXjDDEMyNmFG95zycZ`),
  first in the picker, ahead of iOS's ten. It is a stock voice; no actor's voice is copied. Eldrin is
  one of ElevenLabs' Infinity voices, which they keep; their default voices expire on 2026-12-31
  (help centre, "What are Default voices?"), George and Daniel, the British men, among them, so
  neither was chosen. A settings file with no key saved moves from Rachel to Eldrin (settings
  version 2): the picker needs a saved key, so nobody without one chose Rachel. A voice picked with a
  key stays.
- **The phone's voice:** English replies speak in Google's British male voice when the phone has
  Google's speech engine. Google does not label its voices, so each read the same line on the S26
  and its pitch was measured: `gbd` 109 Hz, `rjs` 128 Hz and `gbb` 137 Hz are men; `gba`, `gbc` and
  `gbg` (200 to 237 Hz) are women. The deepest the phone has is used, `gbd` first. Asking Google's
  engine for a voice it has not downloaded makes it download it (on the S26 the UK voices arrived
  within a minute); until then it speaks in one it has. Without Google's engine, and for French and
  Arabic, the default engine speaks as before.
- **Unchanged:** a reply that comes with the server's audio keeps the server's voice (PARITY F9), and
  the iOS app.
- **The manner, too.** Owner: "yes, make it talk like Jarvis too", addressed as "sir". Every message
  carries the manner after the mode's prompt (`Manner.BUTLER`, PARITY B2): a composed, impeccably
  polite British AI butler, precise and unhurried, with a dry, understated wit used sparingly; "sir"
  ("monsieur" in French); the mode's task and accuracy first, replies as brief as before. It
  describes a manner and names no character, so Claude does not play a film role. It lives in the
  app, not in the servers' instructions: neither server reads the message text, so both stay as they
  are and the iOS app is unaffected.

## 2026-12-06 · The phone's own voice: Kokoro

**Owner:** "It's kinda robotic. It's not like a human being. I hear it with the kind of British accent,
but it's still … recognizable as AI robot voice." Offered a voice model on the phone, the owner chose
Kokoro, the full model in the app, and George, with the other British men in a picker.

- **Kokoro v1.0** (82 M parameters, Apache-2.0) speaks English replies on the phone, offline, through
  sherpa-onnx, the library "Hey Claude" already uses (ARCHITECTURE.md §6.4). ElevenLabs still comes
  first when the app has a key; Google's British voice is the fallback.
- **Full precision, in the APK.** The int8 model was slower than speech on the S26 (0.9 to 1.3 times
  real time); the full model makes speech 2.3 times faster than it plays. It adds about 354 MB to
  the APK; a download on first use was offered and not chosen.
- **Voices:** George (the default; median pitch 144 Hz on the S26), Daniel (128 Hz), Fable (126 Hz,
  wide range) and Lewis (94 Hz, the deepest), in Settings → Voice → Phone voice. They are Kokoro's
  stock voices; no person's voice is copied.
- **The app reads the words.** The library drops every word missing from Kokoro's lexicon, and the
  lexicon lacks about one plural in eight, every possessive and many names. The app writes out
  numbers, money and times as a British speaker says them, builds missing words from ones the
  lexicon has, adds 129 names (brands, Moroccan names and places, Noxi), and hands Kokoro sounds
  instead of text.
- **Loads while the user speaks:** 2.5 s on the S26, started when the mic opens; let go after 3
  minutes without a reply (about 330 MB while loaded).
- **Unchanged:** French and Arabic replies keep the phone's engine; a reply that comes with the
  server's audio keeps the server's voice; the servers, the protocol and the iOS app.

## 2026-12-06 · Location and directions

**Owner:** "I want the app in my phone to be able to act like a location app, so that if I'm wearing
my glasses while driving, I'll ask Claude to set a place, and he can tell me where I should go, like
right, left." Offered the choices, the owner picked Google Maps for the turns and the location with
every question.

- **Google Maps speaks the turns.** Claude picks the place and ends its reply with
  `[navigate: <place>]`; the app takes the tag out and starts Maps' own navigation once the reply has
  been read. Turn-by-turn from Claude was not offered: it has no live route, traffic or position.
- **The location with every message,** while the setting is on (the default): the address, the
  coordinates, how precise they are, and the speed and heading when moving. One fix per message,
  found while the user speaks; nothing is tracked.
- **No server or protocol change.** Both go in the message text, as the mode's prompt and the manner
  do; the servers pass it to Claude without reading it.
- **In the background, a notification.** Android blocks an app in the background from opening Maps,
  and a foreground service does not lift that. "Appear on top" does: offered in Settings → Location,
  never asked for by the app.
- **Asked once, at a Connect tap,** before the session service starts, so the location goes on with
  the screen off. After that only Settings asks.

## 2026-12-06 · HTTPS to the server

**Owner:** "Can we use HTTPS instead or something like that?" (the box's port did not get through
the WireGuard gateway), then: "Go with the tunnel, [the owner's hostname], and fix /token".

- **One switch, HTTPS, under the port.** On: the app speaks `https` and `wss`; off: plain `http` and
  `ws` on the Wi-Fi, as before. Pasting an `https://` address (such as `https://noxivision.example.com`) turns it on and fills
  port 443; pasting an `http://` address turns it off. Saved with the server, like the address;
  an older settings file reads as off.
- **No other change:** the same token, the same paths, the same server. TLS ends at Cloudflare's
  edge, and the tunnel carries the requests to the channel on the box.


## 2026-12-07 · The assistant: one confirmation, spoken and tapped

**Owner:** "I want both, like how to confirm like both voice and tap on the phone as well … follow
the same UI principles if you added anything. Do not create something out of looks."

- **The confirmation is the rationale sheet.** Same layout as a permission's rationale (§9 of
  DESIGN.md): the kind's glyph on a 56 tile, the app in caption-strong over the question as the
  title, then a card of exactly what goes out, field by field (To, Subject, Message…), the verb as
  the primary pill (Call, Send or Allow), "Always allow" tinted when the tool only reads, Cancel as
  the ghost pill. No new component, no new colour.
- **Spoken and tapped at once.** While a session runs the sheet is also read aloud and the mic
  waits for a yes or no; the sheet's footer says "Say yes or no, or tap." Whichever comes first
  answers, and the other closes.
- **Away from the app, a notification** with the same verb and Cancel; the verb needs the phone
  unlocked. The lock screen shows only that Noxi Vision is asking.
- **Settings → Assistant** is one more subject on the index, a page of grouped sections like the
  others: the phone's accesses (status in success or label-3, a chevron when something can be
  done), messages, the tools allowed for good (each with the round close button), the Claude
  account's connectors (opens claude.ai), and the phone's key.
- **The same on iOS,** with the iPhone's limits said on the page rather than hidden: iOS asks again
  before a call, the user sends a text from Messages, media is the Music app's, and other apps'
  messages cannot be read.


## 2026-12-07 · Phone or WhatsApp, and screen control

**Owner:** "He need to tell me, do you want to call this person on your phone or on WhatsApp …
there is no human being that would remember every single number."

- **Names, never numbers, aloud.** A number is read only by its last four digits when nobody in
  the contacts has it.
- **The other way is a second pill on the same sheet.** For someone on WhatsApp the verb reads
  "Phone call" (or "Send as a text") as the primary pill, "WhatsApp" is the tinted pill under it,
  Cancel stays the ghost pill; the footer says "Say “phone” or “WhatsApp”, or no, or tap." The
  notification gets the same third action. No new component, no new colour.
- **A press on the screen** (screen control) is confirmed on the same sheet: the phone glyph, the
  app over "Press “Send”?", the button's label in the card, "Press" as the verb.
- **Screen control in Settings → Assistant** is its own section, a row like notification access:
  status in success or label-3, the open-in-new chevron, and the rationale sheet before Android's
  accessibility settings.

## 2026-12-07 · Claude knows the phone's apps, and remembers

**Owner:** "The first thing the assistant should have is a list of everything installed in my
phone … I want something that can live with me, follow my preferences, and be helpful as an
assistant that remembers my choices."

- **The app list goes to Claude, not to the screen.** No new UI for it: the phone sends its apps
  in `hello` and Claude names them as they are. A wrong guess ("WhatsApp" for "WhatsApp Business")
  is worse than a question, so two apps as good go back to Claude, who asks.
- **Memory is a list in Settings → Assistant**, after "Always allowed" and built the same way: a
  card of rows, each note as the title (it wraps), the close glyph as the trailing button
  ("Forget “…”" for TalkBack), "Nothing yet" in label 3 when empty, the footer saying how to add
  one by voice. No add button: notes come from what the user tells Claude.
- **The notes live on the phone.** They follow the phone to any server, and the user sees and
  removes every one; the server keeps none.

## 2026-12-07 · "Hey Meta" calls the app; "Hey Claude" is off by default

**Owner:** "It should not keep using the mic at all. It should have only the trigger when you say,
hey, the name … Exactly like my Meta glasses already work." Of the two ways offered, the owner
chose "Hey Meta" through the glasses over a lighter "Hey Claude".

- **Measured first** on the owner's phone: with "Hey Claude" on, the app held the mic for whole stretches of
  the day (one unbroken run of five minutes in the log), and an open recording keeps the CPU awake.
  Meta AI hears "Hey Meta" on the glasses, so the phone needs no mic for it.
- **Settings → Voice:** one card with two switches. "Hey Meta, start Noxi Vision" comes first and
  is on. "Hey Claude" comes second and is off, its subtitle saying it uses more battery. One footer
  explains both.
- **Turned off once:** settings saved before (version 2) have "Hey Claude" turned off when the
  update first reads them. The owner had it on, and it was the drain.
- **Between conversations** the caption card that said "Say 'Hey Claude'" says "Say 'Hey Meta,
  start Noxi Vision'" with the glasses glyph, or "Tap the mic to talk" with the mic glyph while the
  glasses can't call. Same card, same type, accent glyph; the notification says the same.
- **Resting needs glasses:** without registered glasses nothing can call, so the camera runs as
  before and nothing changes for a phone-only user.
- **The glasses' mic only during a call's conversation:** their hands-free link opens with it and
  closes when it is over, so the glasses aren't held in a call-like mode either.

## 2026-12-07 · Screen control off for the bank, in one tap

**Owner:** "I want to have this feature activated but keep using my bank app as well." Their bank
locked itself while screen control was on. Of the honest fixes offered, the owner chose a quick
on/off over limiting screen control to chosen apps.

- **Not offered: hiding from the bank's check.** Making screen control look like something else,
  or invisible to the bank, would defeat the bank's protection against screen-reading malware, and
  could get the account blocked. The bank sees it truly off.
- **A Quick Settings tile, "Screen control"**, on or off, its subtitle saying which. It uses the
  app's phone glyph and Android's own tile look; nothing new in the app's screens. Turning it on
  needs the phone unlocked.
- **By voice:** "turn off screen control" works at once; turning it on is read out and confirmed,
  as a press that sends is, because it lets Claude read other apps.
- **Turning on by itself needs a permission granted over USB** (`WRITE_SECURE_SETTINGS`). Without
  it the tile opens Android's accessibility settings: one more tap there. Settings → Assistant →
  Screen control's footer says how it works.
