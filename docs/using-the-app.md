# Using the app

The Android and iOS apps look and behave the same. Where they differ, this guide says so.

## The session screen

The camera fills the screen. Over it:

- **Status capsule** (top): the connection and what is happening now (Ready, Listening, Thinking,
  Speaking), the server it reached, and the camera source. While the app waits to reconnect,
  **Retry now** tries at once.
- **Caption:** the words being heard while you speak, then Claude's reply while it is read aloud.
- **Mode wheel:** swipe to choose a [mode](#modes). The active mode tells Claude what kind of help
  you want.
- **Round button (the shutter):**
  - **Tap** to start talking. Stop speaking and, after the pause set in Settings → Voice, your
    words go to Claude with the latest picture.
  - **Hold** to talk for as long as you like. Your words go when you let go.
  - While Claude speaks, tap it to cut the reply short and talk again.
  - While waiting for a reply, tap it to stop waiting.
- **Type:** write a message instead of speaking.
- **Source:** switch between the phone camera and the glasses camera.
- **Conversation:** open it to read the whole exchange: what you sent (and whether a camera frame
  went with it), Claude's replies and the tools Claude used. Reset starts a new conversation;
  Claude forgets the old one.

Banners at the top tell you when something needs you: a rejected token, a missing permission, no
reply within two minutes, a rate limit. Most have a button that fixes it.
[Troubleshooting](troubleshooting.md) lists them all.

## What goes to Claude

Each message carries:

1. what you said or typed,
2. the active mode's instructions,
3. the newest camera picture (the phone camera's or the glasses'), when there is one,
4. where the phone is, if [location sharing](#location-and-directions) is on.

The camera keeps one picture per **frame interval** (1 s by default) and sends only the latest one,
as a JPEG at the chosen **quality** (85 % by default). Pictures over 100 KB travel by HTTP upload,
smaller ones inside the WebSocket message.

## Voice

- **Speech recognition** runs on the phone: Android's speech service, or Apple's on-device
  recognizer on iOS. Pick the language in Settings → Voice → Speech language (English, French and
  Arabic). The phone shows whether each language works offline and can download it.
- **Reading replies aloud**, in this order:
  1. Audio from the channel server, when the server has its own ElevenLabs key.
  2. ElevenLabs from the phone, when you saved a key in Settings → Voice (10 voices; the
     `eleven_flash_v2_5` model, for speed).
  3. The phone's own voice, offline. On Android, Kokoro, a neural voice that runs on the phone
     (4 British male voices: George, Daniel, Fable, Lewis). On iOS, Apple's British male voices.
     Install an Enhanced or Premium voice in iOS Settings → Accessibility → Spoken Content →
     Voices to make it sound better.
- **Glasses:** with the glasses as the source, the app listens through the glasses' microphone and
  speaks through their speakers.
- Three short chimes tell you when the app starts listening, when it heard you, and when the
  conversation is over.

### "Hey Meta, start Noxi Vision"

With your glasses registered, say **"Hey Meta, start Noxi Vision"** to them. Meta AI on the
glasses hears it and calls the app; a chime answers, and you can ask your question. It works with
the phone in your pocket and the screen off, as long as the session is running (open the app once
after the phone restarts).

Until you call, nothing listens on the phone and no camera runs. The camera starts with the call
and stops about 15 seconds after the conversation goes quiet. During the conversation the app
hears you through the glasses' microphone. This is on by default (Settings → Voice). It needs the
app set up for voice invocations in Meta's Wearables Developer Center, and Meta allows it only in
development and beta builds (see [Meta glasses](glasses.md#hey-meta-start-noxi-vision)).

Between conversations the screen says "Say 'Hey Meta, start Noxi Vision'", or "Tap the mic to
talk" when the glasses can't call (they are away or off). A tap on the mic always works.

Meta doesn't allow this in every country: if Meta AI answers that the feature isn't available in
your region, open the app by name instead (below).

### Opening the app (Android)

Opening Noxi Vision starts a conversation: a chime, and it listens, through the glasses'
microphone when they are the camera. That works with the icon, and with the phone's assistant:
say **"Hi Bixby, open Noxi Vision"** or **"Hey Google, open Noxi Vision"**. Coming back to the app
from Recent apps or from its notification doesn't count. It is on by default: Settings → Voice →
**Listen when opened**.

After each reply the microphone opens again, so you can go on talking. When you stop (about ten
seconds of silence), the conversation is over: with your glasses registered, the app closes and the
session stops, so nothing runs until you open it again the same way. Touch the screen during the
conversation to keep the app open.

### "Hey Claude"

Settings → Voice → **"Hey Claude"** lets you start talking without the glasses. Say "Hey Claude"
(or "Hi Claude"); a chime answers, and you can talk. Say "Claude" the English way, like "klawd".
On iOS you can also say your question in one breath: "Hey Claude, what is this?"

It is off by default: the phone's microphone has to listen all the time for the phrase, which
keeps the phone awake and uses much more battery. As with "Hey Meta", the camera runs only during
a conversation, and with the glasses the phone's microphone is used.

- **Android:** a small keyword spotter runs on the phone, with no account and no network. It keeps
  listening with the screen off and even after you swipe the app away. Stop it from the
  notification.
- **iOS:** Apple's on-device speech recognizer listens while the app is open or in the background
  during a session. iOS stops it when the app is closed. It never uses Apple's servers for this;
  if the phone has no on-device English model, the setting says it can't listen.

## Modes

A mode is a set of instructions that goes with each message. Nine are built in:

| Mode | For |
| --- | --- |
| General | Anything: describe, read, identify |
| Mechanic | Vehicles and engines |
| HVAC | Heating, ventilation and air conditioning |
| Plumber | Pipes, fixtures, leaks |
| Electrician | Wiring, panels, safety |
| QR Scanner | Reads QR codes and barcodes and sends them to Claude as soon as they are seen |
| Inventory | Counting and listing items |
| Safety | Hazards and protective equipment |
| Documents | Reading and summarizing text |

In Settings → Modes you can hide built-in modes, and **add your own**: a name, an icon, a color and
the instructions. Edit or delete your modes there too; Undo brings a deleted mode back.

### Codes

The phone camera reads QR codes and barcodes (EAN-13, EAN-8, UPC-E, Code 128, Code 39, PDF417,
Aztec, Data Matrix) in every mode. In QR Scanner mode each new code goes to Claude at once. In
other modes a banner offers to **copy** it or **send** it.

## Location and directions

With Settings → Location → **Share my location with Claude** on (the default), each message tells
Claude the street address, the coordinates and their precision, and your speed and heading while
you move. Ask "Where am I?" or "Is there a pharmacy near here?" and Claude knows where you are.

Ask Claude to take you somewhere, as in "Take me to the nearest petrol station". Claude answers,
and when the reply has been read, turn-by-turn navigation starts:

- **Android:** Google Maps, which speaks every turn. In the background, Maps starts at once if
  "Appear on top" is allowed for Noxi Vision (Settings → Location → Start Maps from the
  background); otherwise a notification starts it when you tap it.
- **iOS:** Google Maps when it is installed, Apple Maps otherwise. In the background, a
  notification starts it when you tap it.

Walking and cycling directions work too: "Walk me to the station".

The location goes only to your server and Claude. The street address comes from the phone's
geocoder (Google's on Android, Apple's on iOS).

## The assistant

Over the channel server, Claude can act for you. Ask in your own words:

- "Do I have any new emails from Sara?", "Reply that I'll be there at eight."
- "What's on my calendar tomorrow?", "Put lunch with Omar on Friday at one."
- "Call my brother Amine.", "Text Ali that I'm running late.", "Send Sara on WhatsApp: on my way."
- "Remind me in 20 minutes to take the bread out.", "Play Fairuz on Spotify.", "Next song."
- "Open Gmail.", "Take a picture.", "Record a video for 30 seconds.", "Stop the video."
- "Remember that I play my music in YT Music ReVanced.", "Remember that my brother is Amine.",
  "Forget about the music app.", "What do you remember about me?"
- Android: "Any new WhatsApp messages?", "Answer Sara: on my way." With **Read new messages to
  me** on, Claude tells you about new messages from the apps you chose as they arrive, in a few
  words: "LinkedIn: Sara reacted to your post." Ask "what does it say?" for the rest.
- Android, with **Screen control** on: "Search for running shoes in the Nike app and open the
  first one", "Pick the second result", "Go back", "Close it".

**Nothing reaches anyone without your yes.** Before an email, an invite, a call, a text or a reply
goes out, the phone shows exactly what would go out and reads it to you: "A text to Ali: I'm
running late. Shall I send it, sir?" Say **yes** or **no**, or tap **Send** or **Cancel**.
People are named, never read out by number. For someone on WhatsApp (Android), the phone asks
"Shall I call Amine, sir? On your phone, or on WhatsApp?": say **phone** (or yes) or
**WhatsApp**, or tap **Phone call** or **WhatsApp**. A no
anywhere in what you say counts as no; if the phone didn't catch it, it asks once more, then
waits for a tap. No answer in 2 minutes is no. With the app away, the question comes as a
notification; its Allow needs the phone unlocked.

Once something takes you into another app (music starts, an app opens, a call starts, a WhatsApp
message is written), the phone says nothing more and stops listening: Claude's last sentence is
only shown. If it failed, you hear why (Android).

For a tool that only reads, such as searching your email, **Always allow** (or saying "always")
stops it asking. Settings → Assistant lists those and asks again for any you remove.

- **Email and calendar** come from the Claude account the server runs with: connect Gmail and
  Google Calendar at [claude.ai/settings/connectors](https://claude.ai/settings/connectors).
- **Contacts, calls, texts** are asked for the first time Claude needs them, with the app on
  screen. On iPhone, iOS asks once more before a call, and you send each text from Messages; the
  app must be open for both.
- **Music:** "Play …" finds it in your music app and plays it (Android: Spotify, YouTube Music,
  Deezer, Anghami and others; iPhone: your Apple Music library). Tell Claude once which app you use
  ("remember that I play my music in …") and it uses that one from then on. On Android, with
  **Read new messages to me** allowed (notification access), the phone sees what plays and Claude
  says the song; an app that only opens instead of playing (YouTube Music) gets its own search and
  the top result pressed, with screen control on. Play, pause and skip control whatever is playing
  on Android, the Music app on iPhone.
- **Photos and videos** are taken with the glasses, as their own capture button does, and saved in
  the gallery: Pictures/Noxi Vision and Movies/Noxi Vision. The glasses become the camera source
  for it. Videos are Android only, and have no sound yet. Without the glasses, a photo comes from
  the phone's camera when the app is on screen.
- **Apps:** "Open …" opens an app by its name (iPhone: some well-known apps). Claude is given the
  list of your phone's apps, by the names under their icons and the names people say ("WA Business"
  is WhatsApp Business), so it opens the right one at once; every word you say must be in the app's
  name, and if two apps fit, Claude asks which. Android opens apps with the app in the background
  only with "Appear on top" or screen control allowed.
- **Memory:** Claude keeps what you ask it to remember (your music app, who your brother is, how to
  call someone) as notes on your phone, and has them in every session. Settings → Assistant →
  Memory lists them; remove one there, or say "forget that…".
- **Screen control** (Android): Settings → Assistant → Screen control turns on Android's
  accessibility service for Noxi Vision. Claude then reads the screen when it needs to, and taps,
  types and scrolls for you; a WhatsApp message is read to you first, and on your yes it is written
  in the chat where you see it, then sent. Anything that sends, pays or deletes asks you first; password fields are never read.
  The phone must be unlocked.
- **Banking apps and screen control:** some apps, banks above all, refuse to open while any app's
  screen control is on: malware uses the same Android feature, and they can't tell Noxi Vision
  apart. Turn it off first and on again after:
  - Quick Settings: add the **Screen control** tile (edit the Quick Settings panel), and tap it.
  - Or say "turn off screen control", and later "turn on screen control" (you confirm turning it on).
  - Turning it back on from the tile or by voice needs a permission Android gives only over USB,
    once (see [Android](android.md#screen-control-on-and-off)). Without it the tile opens Android's
    accessibility settings, where you turn it on.
- **Other apps' messages** (WhatsApp, Instagram, Messenger, Telegram, Signal, SMS…) are Android
  only: Settings → Assistant → Notification access, then choose the apps. Only those apps'
  messages are read, kept in memory only, and replies go through the notification's own reply.

## Settings

| Page | What you set |
| --- | --- |
| **Server** | Address, port, HTTPS, channel token, server type (Auto, Channel, Gateway), Gateway key. Test connection checks all of it. Connect / Disconnect |
| **Modes** | The active mode, built-in modes to show, your own modes |
| **Camera** | Source (phone or glasses; kept until you change it), frame interval (0.5–5 s), JPEG quality (10–100 %) |
| **Glasses** | Paired glasses and their stream, Connect glasses via Meta AI, Remove from Meta AI, setup instructions |
| **Voice** | "Hey Meta, start Noxi Vision", Listen when opened (Android), "Hey Claude", speech language, pause before sending (0.5–3 s), the phone's voice, ElevenLabs key and voice |
| **Location** | Share my location, location access, directions (and, on Android, starting Maps from the background) |
| **Assistant** | Contacts, calls, texts and reminders access; on Android, screen control, notification access, "Read new messages to me" and which apps; the tools allowed for good; the email and calendar connectors; this phone's key |
| **Background** (Android) | Battery optimization and notifications, which decide whether long sessions survive with the screen off |
| **About** | Version and the credit to VisionClaude |

Secrets (the channel token, the Gateway key, the ElevenLabs key) are stored encrypted: in the
Android Keystore, or in the iOS Keychain.

### Server type

- **Auto** (recommended) asks the server what it is on every Connect, and uses the channel or the
  Gateway protocol accordingly.
- **Channel** talks only to the channel server inside Claude Code.
- **Gateway** talks only to the [Gateway server](gateway-server.md). Replies are read by the
  phone.

## Privacy

- Pictures, your words and your location go only to the server you connect to, and from there to
  Claude.
- Speech recognition and the phone's voice run on the phone. ElevenLabs gets the reply text only
  when you add a key.
- The assistant sends the server only what a request needs: the contacts Claude looks up, never
  the whole list; on Android, messages from the apps you chose, and nothing from other
  notifications; with screen control on, the screen only when Claude asks to read it, never
  password fields. It does tell Claude your phone's model and the names of its apps (not what is
  in them), and your Memory notes, so Claude can open apps and follow your preferences.
- Nothing is collected by Noxi Vision itself: no analytics, no accounts. Meta's glasses SDK has
  its analytics turned off.
