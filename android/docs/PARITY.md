# iOS → Android feature parity

Every user-visible behavior of the iOS app (`ios/NoxiVision/`,
commit `a6e9cc3`) mapped to its Android equivalent. Protocol details live in
[PROTOCOL.md](PROTOCOL.md) and design in [ARCHITECTURE.md](ARCHITECTURE.md).

**Phase** is the build phase that delivers the row (P1–P7, see ARCHITECTURE.md §11).
**Risk:** L = known API, low uncertainty · M = needs on-device verification ·
H = may not be achievable as specified (mitigation given).
Rows marked **Δ** deliberately differ from iOS. Each Δ is explained in §N.

iOS file abbreviations: `SVM` = ViewModels/SessionViewModel.swift,
`CB` = Services/ClaudeBridge.swift, `SM` = Services/SpeechManager.swift,
`CM` = Services/CameraManager.swift, `RB` = Services/RayBanManager.swift,
`AS` = Services/AudioSessionManager.swift, `FS` = Services/FrameSource.swift,
`CV` = Views/ContentView.swift, `SV` = Views/SettingsView.swift,
`TV` = Views/TranscriptView.swift, `VM` = Models/VisionMode.swift,
`MM` = Models/ModeManager.swift, `CC` = Models/ClaudeConfig.swift,
`CHM` = Models/ChatModels.swift, `App` = NoxiVisionApp.swift.

---

## A. Connection & transport (Channel mode)

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| A1 | WebSocket to `ws://host:port/ws` with `Authorization: Bearer` + `?token=` | `CC:17`, `CB:44-61` | OkHttp `WebSocket`, `Authorization` header only **Δ** | P1 | L |
| A2 | "Connected" only after `{type:status,status:connected}` | `CB:107-115` | Same: `ConnectionState.Connected` on that frame. Between `onOpen` and that frame the state stays `Connecting`; no frame within 10 s fails the attempt and backs off | P1 | L |
| A3 | Ping every 30 s | `CB:253-262` | `OkHttpClient.pingInterval(30 s)`. A missed pong fails the socket, which triggers reconnect | P1 | L |
| A4 | Reconnect: linear `min(n·2, 10)` s, "max 5" attempts (counter is reset in `connectWebSocket`, so retries never stop); a 401 is retried forever | `CB:240-251`, `CB:46` | Exponential backoff 1→2→4→8→16→30 s cap, ±20 % jitter, unlimited while the session is active; reset on `connected`; immediate retry when the network returns (`ConnectivityManager` callback, including `onBlockedStatusChanged` when Android unblocks the network for the app) and when the app returns to the foreground (in the background Android blocks the network about 5 s after the app leaves the screen, so the backoff grows meanwhile; seen on the S26); **stop on 401** **Δ** | P1 | L |
| A5 | Health check on connect (log only) | `SVM:190-206` | `/health` on connect. Drives Auto mode detection and names the server on Settings' connection card and in the notification (PROTOCOL §3). A server that is not the selected one stops with "Wrong server" | P1 / P7 | L |
| A6 | Connection status dot (green/red) + mode icon (bolt = channel, globe = gateway) | `CV:305-361` | One status capsule, top left over the camera: a dot and a word. Not set up / Connecting / Reconnecting in N s / Token rejected / Unreachable, and once connected the session state (L2); the caption under it says why and names the server. A tap opens Settings. Which server answered (channel or gateway) is on Settings' connection card, not an icon here **Δ** | P1 | L |
| A7 | Connect from Settings toolbar or from the mic button when disconnected | `SV:62-71`, `CV:520-524` | Same. Connect is idempotent and closes any existing socket first (iOS opens a second `URLSession`) **Δ** | P1 | L |
| A8 | Auto-connect on launch after the speech permission prompt | `CV:145-152` | Auto-connect on launch if host and token are set. Permissions are requested at the moment of use, not at launch **Δ** | P1 | L |
| A9 | Wrong token: no specific handling (generic disconnect + retry loop) | `CB:89-95` | 401 → `AuthFailed`, banner "Token rejected — copy it from the dashboard", no retry | P1 | L |
| A10 | Server unreachable: silent retries | `CB:240-251` | `Unreachable` state with the reason (timeout / refused / DNS) and backoff countdown | P1 | L |
| A11 | — (iOS needs no LAN permission) | — | **Android 17 + targetSdk 37: `ACCESS_LOCAL_NETWORK` runtime permission** requested on first Connect, with a rationale. Without it, TCP to LAN addresses times out | P1 | M |

## B. Messaging & transcript

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| B1 | Text input (1–4 lines, send button when non-empty, submit on enter) | `CV:469-494` | Compose `TextField`, `maxLines = 4`, IME send action, at the foot of the conversation sheet (Type in the deck opens it ready to type) **Δ** | P2 | L |
| B2 | Mode prefix: `"[Mode: <name>] <prompt>\n\nUser: <text>"` | `SVM:340` | Same layout, with Android's manner after the prompt: `"[Mode: <name>] <prompt> <manner>\n\nUser: <text>"` **Δ** (2026-12-06, the owner: "make it talk like Jarvis"). The manner (`Manner.BUTLER`) asks for a polite British AI butler with a dry wit who calls the user "sir". Neither server reads the text, so no protocol change (unit-tested) | P2 | L |
| B3 | Text-only send over WS `{id, text, source}` | `CB:142-169` | Same; `id = android-<ms>-<n>` **Δ**. Sent only once `connected`; otherwise a "not sent" banner and the draft is kept | P2 | L |
| B4 | `reply` appended as an assistant bubble | `SVM:96-119` | Upsert by `id`: new id → append; known id → **edit in place, no re-speak** **Δ**. Any reply ends the wait, an edit included (as on iOS; on the S26, asked for a correction, Claude only called `edit_message`). User and Claude ids are kept apart: an edit aimed at a user message id becomes a new Claude bubble | P2 | L |
| B5 | `thinking` frame: callback declared, nothing listens to it | `CB:129-131` | Shown in the caption beside a spinner while the reply is awaited: the server's hint, or "Thinking" (the server never sends one today) **Δ** | P2 | L |
| B6 | `isProcessing` blocks new messages until *any* reply arrives (no timeout, can stay stuck forever) | `SVM:330-331`, `SVM:101` | Same guard (typed and, from P4, spoken messages), plus **Cancel** (tap the busy round button), a 120 s soft timeout that unlocks input with a notice, and the wait also ends when the connection drops (replies broadcast meanwhile are lost). Late replies are still shown **Δ** | P2 | L |
| B7 | Transcript: user bubbles on the right (blue, "YOU"), Claude on the left ("CLAUDE"), auto-scroll to the newest, max 35 % of screen height, hidden when empty | `TV`, `CV:74-82` | Over the camera, a caption with the last exchange: "You · question" in one line, the answer's first four lines and its tool badges; a tap opens the conversation sheet with every message (`LazyColumn`, newest at the foot) in NoxForge's style (surface steps, "You" / "Claude" in sentence case, see L1 **Δ**); a small camera icon on user bubbles sent with a frame **Δ** | P2–P3 | L |
| B8 | Tool-call badges (first 2 names + "+N") on Gateway replies | `TV:55-71` | Same | P7 | L |
| B9 | Reset: clears transcript, gateway `conversation_id`, error | `SVM:404-408` | Same, and it also ends a wait. Note: Channel-mode context lives in the Claude Code session and is not reset (same as iOS) | P2 | L |
| B10 | Error banner (red, 2 lines, dismiss ×) | `CV:439-465` | Same content, shaped as NoxForge's toast: the error glyph in danger, up to 3 lines, the action as a pill, dismiss × (L1 **Δ**) | P1 | L |
| B11 | Multiple replies in a row: each plays immediately and can cut off the previous one | `SM:85-120` | Ordered TTS queue; replies speak one after another **Δ** | P4 | L |

## C. Phone camera & frames

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| C1 | Back wide camera, 1920×1080 preset, 30 fps, continuous AF/AE | `CM:68-99` | CameraX `Preview` + `ImageAnalysis`, `ResolutionSelector` targeting 1920×1080, back camera; CameraX handles AF/AE by default | P3 | L |
| C2 | Edge-to-edge preview, aspect-fill | `CV:653-684` | `PreviewView` (`FILL_CENTER`) in `AndroidView`, under the overlay UI | P3 | L |
| C3 | JPEG every `frameInterval` (default 1.0 s, slider 0.5–5.0, step 0.5); only the latest is kept | `CM:318-337`, `SV:320-331` | Analyzer throttled to `frameInterval`; encodes on the analyzer's single background thread; keeps the latest in an atomic slot | P3 | L |
| C4 | JPEG quality default 0.85 (slider 0.1–1.0, step 0.1) | `CC:7`, `SV:333-344` | Same default: `Bitmap.compress(JPEG, 85)`. The slider runs 10–100 % in steps of 5, so the 85 default is a slider position **Δ** | P3 | L |
| C5 | Frames in sensor orientation (connection orientation is never set) | `CM:318-337` | JPEG is rotated **upright** using `ImageInfo.rotationDegrees` **Δ** | P3 | L |
| C6 | Send the latest frame with every message; >100 000 bytes → `POST /upload`, otherwise base64 over WS; upload failure falls back to WS | `SVM:342-367`, `CB:172-207` | Identical rule and fallback (unit-tested) | P3 | L |
| C7 | Camera starts after `status: connected` | `SVM:121-130` | CAMERA is asked for after the first connection, as iOS starts the camera then. Once granted, the camera runs whenever the app is in the foreground (Settings included), so the preview shows before connecting. Off screen it stops, also under the session service (L7), as iOS's does in the background; a frame is only sent with a message, and only while the camera status is Connected **Δ** | P3 | L |
| C8 | Frame-source status (Disconnected / Connecting / Connected / Error) | `FS:30-48` | Same sealed `FrameSourceStatus`. A dot on the source button in the deck while connecting or on error; the source's notice and the Camera page say it in words | P3 | L |
| C9 | Keep the screen awake while the app is open | `CV:139-144` | `FLAG_KEEP_SCREEN_ON` on the activity window, so Settings is covered too, as under the iOS settings sheet | P3 | L |
| C10 | The camera runs whenever the session does | `SVM:121-130` | Same (the phone camera only with the app on screen, C7), unless "Hey Claude" is on (E10): then during a conversation and 15 s after it (so "Hey Claude" again soon finds it running), and a message waits up to 6 s for the starting camera's first frame **Δ** | P8 | L |

## D. QR / barcode detection (phone camera only, as on iOS)

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| D1 | Detect QR, EAN-13, EAN-8, Code 128, Code 39, UPC-E, PDF417, Aztec, Data Matrix | `CM:45-55` | ML Kit Barcode Scanning 17.3.0, **bundled** model (offline), reading the same 9 formats plus UPC-A, which iOS reports as EAN-13 **Δ**. It runs on the `ImageAnalysis` frames at most every 250 ms, on the phone camera only (`BarcodeReader`, `PhoneCameraSource`) | P5 | L |
| D2 | Debounce: same value ignored for 3 s; haptic on detection | `CM:42`, `CM:196-219` | 3 s counted from the **last** sighting, so a code held in view is reported once rather than every 3 s **Δ**. A haptic tick on every code read | P5 | L |
| D3 | QR Scanner mode: auto-send `"I scanned a <type> code: <value>. What is this?"` | `SVM:153-157` | Same sentence, with the QR Scanner mode prefix (B2). `<type>` uses readable names ("QR", "EAN-13", "Code 128"…) instead of Apple UTI strings ("org.iso.QRCode") **Δ**. When the code cannot be sent at that moment (not connected, or a reply is awaited), the banner of D4 shows instead of iOS's silent drop **Δ** | P5 | L |
| D4 | Other modes: toast (type + value) with **Copy** ("Copied!" 1.5 s) and **Send**; auto-dismiss after 5 s | `SVM:158-186`, `CV:385-435` | Same banner above the message field, as a NoxForge toast: the QR glyph in green, the type in sentence case, value on up to 2 lines, Copy and Send (L1 **Δ**). After Copy the copy button shows a check and the banner closes 1.5 s later (iOS sets "Copied!" but never shows it). Send is disabled while not connected or awaiting a reply. Closes after 5 s; a newer code replaces it with its own 5 s; a tap closes it | P5 | L |

## E. Speech-to-text

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| E1 | Apple Speech, en-US, partial results, punctuation | `SM:132`, `SM:203-209` | `SpeechRecognizer` with `EXTRA_PARTIAL_RESULTS` and, on API 33+, `EXTRA_ENABLE_FORMATTING` (punctuation); `EXTRA_LANGUAGE` from the speech-language setting (E9) **Δ**. On the API 36 emulator the on-device recognizer punctuates en-US; the online one returned French and Arabic without punctuation | P4 | L |
| E2 | On-device recognition when supported | `SM:207-209` | `createOnDeviceSpeechRecognizer()` (API 31+) when the language is installed for it (API 33+ check) or that is unknown; if it refuses the language, that language moves to the default recognizer for the rest of the process. Otherwise the default recognizer, with `EXTRA_PREFER_OFFLINE` when some recognizer reported the language installed. If the service drops before anything is heard, the session retries once with a fresh connection. API 36 emulator: on-device = Android System Intelligence (en-US installed), default = Speech Services by Google (online for fr-FR and Arabic) | P4 | **M**: on the S26 Ultra this depends on which recognition service is installed and its language packs |
| E3 | Tap mic to toggle listening (not hold-to-talk) | `CV:516-524`, `SVM:278-285` | Tap to toggle (parity), **plus** long-press = hold-to-talk (push-to-talk, as the brief asks) | P4 | L |
| E4 | Auto-send after a silence of `pauseThreshold` (default 1.5 s, slider 0.5–3.0) since the last partial; also send on a final result | `SM:259-278`, `SV:454-467` | **API 33+:** the app records the mic itself (`AudioRecord`, 16 kHz mono) and feeds it to the recognizer (`EXTRA_AUDIO_SOURCE`) in one segmented session per utterance (`EXTRA_SEGMENTED_SESSION` = `EXTRA_AUDIO_SOURCE`), as iOS appends its mic buffers to one request. Segments are joined. The app's own silence timer ends the utterance: `pauseThreshold` after the last partial, restarted when speech begins again. A recognizer that ends at a pause anyway is restarted on the same recording, so nothing said is lost; one that never reads the feed records the mic itself from then on. **API 29–32:** the recognizer records and ends at short pauses, so a final result does not send: the app restarts it and joins the parts, losing what is said during the restart. A mic that hears no words closes quietly after 8 s **Δ**. Verified on the API 36 emulator: both Google recognizers read the feed and keep one segmented session across 0.3–0.5 s pauses. Without the feed, the on-device one ended at each 0.5 s pause and a restart lost about 0.8 s of speech | P4 | L |
| E5 | Live transcription banner with a waveform icon | `CV:365-381` | Same | P4 | L |
| E6 | Hands-free loop: after TTS finishes, automatically listen again | `SVM:103-117`, `SVM:391-402` | Same, 300 ms after the reply ends, while connected and on screen with the mic allowed (the hands-free loop never asks for the permission). If nothing is said, the mic closes after 8 s (E4) **Δ**. Verified on the emulator | P4 | L |
| E7 | STT unavailable / error → stop listening, show "Mic: …" error | `SVM:291-297` | `SpeechRecognizer` errors mapped to "Mic: …" messages; nothing heard closes the mic quietly, and words heard before an error are still sent. If no recognizer exists, the mic button shows mic-off with an explanation and text input still works | P4 | L |
| E8 | Speech permission requested at launch | `CV:145-152` | `RECORD_AUDIO` requested on the first mic tap, with a rationale sheet; a denial shows a banner (with "Open app settings" when permanent) **Δ**. Verified on the emulator | P4 | L |
| E9 | — (iOS is fixed to en-US) | `SM:132` | **Speech-language setting:** en-US (default), fr-FR, and Arabic, each marked on the phone (offline), downloadable (with a download button, `triggerModelDownload()`), or online. On API 33+ the Arabic entries are the locales `checkRecognitionSupport()` reports; when a recognizer cannot report (error 14), plain Arabic (`ar`) is offered with unknown status. Mode prompts and the `[Mode: …]` wrapper stay in English **Δ**. **API 36 emulator:** on-device installed = en-US; on-device downloadable = fr-FR and 29 others, no Arabic; the default recognizer cannot report, so `ar` is offered and works online ("مرحبا … ماذا ترى" recognized, Claude answered in Arabic, the system voice read it). **S26 Ultra (Android 17, 2026-12-05):** the same as the emulator. On-device, only en-US is installed, and the 30 downloadable languages (fr-FR among them) include no Arabic. The default recognizer (Google's `GoogleTTSRecognitionService`) cannot report its languages (error 14). So the picker shows en-US (on the phone), fr-FR (with Download) and `ar` with unknown status. An Arabic turn was not tried on the S26 | P4 | **M**: no on-device Arabic on the S26 either, so Arabic needs the network |
| E10 | — (no wake word on iOS) | — | **"Hey Claude"** (Settings → Voice): the phone's mic listens on the phone for the phrase (sherpa-onnx keyword spotter, ARCHITECTURE §6.6); a rising chime (as "Hey Meta"), then the question is heard from just after the phrase, a soft note when it is heard and a falling one when the mic closes without one, with what the recognizer caught of the phrase taken off. The mic is the phone's in wake mode, also with the glasses. The notification and the screen say "Say “Hey Claude”" between conversations. It keeps listening with the app swiped away; after a reboot or Stop, the app must be opened once **Δ** | P8 | **M**: a small English model. The phone's English voices are all heard (§6.6); a French or Arabic "Claude" mostly isn't; real voices in noise untested |

## F. Text-to-speech & playback

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| F1 | Channel reply with `audio_url` → download the server MP3 and play it | `SM:299-324` | Media3 ExoPlayer streams `http://host:port/files/…` (no token: `/files` is open); if it fails, the phone reads the text. Not exercised yet: the test server has no ElevenLabs key, so its replies carry no `audio_url` | P4 | L |
| F2 | No `audio_url` → ElevenLabs direct if an app key is set, otherwise system TTS | `SVM:112-117`, `SM:282-290` | Same decision | P4 | L |
| F3 | ElevenLabs **Flash v2.5** (`eleven_flash_v2_5`), `/stream` endpoint, voice settings, 15 s timeout | `SM:46-80` | Identical request (PROTOCOL §4) via OkHttp; MP3 played with ExoPlayer | P4 | L |
| F4 | 10 voices: Rachel `21m00Tcm4TlvDq8ikWAM` (default), Drew `29vD33N1CtxCmqQRPOHJ`, Clyde `2EiwWnXFnvU5JabPnv8n`, Paul `5Q0t7uMcjvnagumLfvZi`, Domi `AZnzlk1XvdvUeBnXmlld`, Dave `CYw3kZ02Hs0563khs1Fj`, Fin `D38z5RcWu1voky8WS1ja`, Sarah `EXAVITQu4vr4xnSDxMaL`, Antoni `ErXwobaYiN019PkySvjV`, Elli `MF3mGyEYCl7XYWbV9V6O` (each with description and gender) | `SM:17-28` | Same list and order, after **Eldrin** `6WwXjDDEMyNmFG95zycZ` ("Crisp British Baritone", male), the new default **Δ** (2026-12-06, the owner: a British man's voice). Eldrin is one of ElevenLabs' Infinity voices, which they keep; their default voices, Sarah among them, expire on 2026-12-31. A settings file without a key moves from Rachel to Eldrin | P4 | **M**: these are older ElevenLabs premade voices; check that each id still works |
| F5 | ElevenLabs error → fall back to system TTS | `SM:341-345` | Same | P4 | L |
| F6 | System TTS: en-US, enhanced voice if available | `SM:349-361` | `TextToSpeech` in the speech-language locale (E9), using the highest-quality installed voice for it, long replies split at sentence ends. If the engine lacks that locale, it falls back to en-US with a notice **Δ**. English speaks in Kokoro instead, on the phone, in a British man's voice picked in Settings (George by default; ARCHITECTURE.md §6.4) **Δ** (2026-12-06); if Kokoro can't run, in Google's British male voice (`en-gb-x-gbd-local`, else `rjs`, else `gbb`) when the phone has Google's engine, which downloads the voice when first asked **Δ** (2026-12-06). Replies (system voice, ElevenLabs, server audio) play at the media volume, which the volume keys set in the app; the assistant volume was 0 on the S26 and muted them. Verified on the emulator in en-US, fr-FR and Arabic, and on the S26 with the Oakleys | P4 | L |
| F7 | Tap mic while speaking → stop audio, listen again after 0.3 s | `CV:518-519`, `SVM:267-274` | Same (**tap-to-interrupt**); a long press while speaking interrupts into hold-to-talk. Verified on the emulator | P4 | L |
| F8 | TTS provider label: "Apple (Basic)" / "ElevenLabs" | `SV:469-479` | "System voice" / "ElevenLabs" | P4 | L |
| F9 | Channel-mode server audio uses the **server's** voice, not the app's | server `:45` | Same (the server decides). The Settings footer explains this | P4 | L |

## G. Audio routing & interruptions

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| G1 | play-and-record / voiceChat with Bluetooth HFP + A2DP, default to speaker | `AS:12-28` | `AudioRouter`. Phone: listening holds `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`, speaking `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (usage `ASSISTANT`, so replies follow the media volume), released 1 s after the last of either. Glasses (Phase 6): listening = `MODE_IN_COMMUNICATION` + `setCommunicationDevice` to the glasses' hands-free device; speaking = `clearCommunicationDevice()` + `MODE_NORMAL`, so TTS plays over A2DP (iOS switches to `.playback` for TTS the same way, `SM:94-96`). API 31+ only: on API 29–30 the phone mic stays **Δ** | P4 / P6 | **M** (see G5) |
| G2 | Mic priority: HFP → A2DP → BLE, then name contains "ray-ban" / "meta" | `AS:53-79` | `GlassesMicPicker`: `TYPE_BLUETOOTH_SCO` before `TYPE_BLE_HEADSET` (A2DP has no mic on Android), a name containing "ray-ban" / "rayban" / "meta" / **"oakley"** winning within each type **Δ** | P6 | M |
| G3 | Route change: new device → re-route; device lost → phone mic | `AS:105-122` | `AudioDeviceCallback`: glasses added → route to them again; the routed device removed → route cleared, phone mic | P6 | L |
| G4 | Interruption (call, Siri) → stop listening and speaking, state idle | `AS:124-145`, `SVM:313-319` | Same, on audio-focus loss (a transient loss stops speaking; while listening it counts only when the audio mode shows a call, because a recognizer that records the mic itself takes transient focus, as Google's does) and, on API 31+, on `AudioManager.OnModeChangedListener` reporting a ringtone or call mode, which needs no phone permission (instead of `TelephonyCallback`). The app's own `MODE_IN_COMMUNICATION` (and 1 s after each of its own mode changes) is not an interruption | P4 / P6 | L |
| G5 | — | — | **Risk:** `SpeechRecognizer` records in another app's process, so it may not follow our communication-device route. Implemented mitigation (API 33+, the E4 path): the app's own `AudioRecord` feeds the recognizer, and `MicRoute` sets that recording's preferred device to the glasses' input (`setPreferredDevice`), also while it runs. API 31–32: the recognizer records itself and should follow the communication device. **Not verified with real glasses yet** (the emulator has no hands-free device) | P6 | **M** |
| G6 | On switch to glasses: reconfigure audio, retry mic routing at 0.5 / 1.5 / 3.0 s, auto-listen after 2 s | `SVM:224-245` | Same: the route is set at once and retried at 0.5 / 1.5 / 3.0 s; listening starts 2 s after the switch when connected and idle. **Order (Meta doc):** the glasses' video starts only after the route had 2 s to settle. After a reply over A2DP, listening waits 1 s (0.3 s on the phone) for the hands-free mic to come back | P6 | M |

## H. Meta glasses (DAT)

DAT names below are taken from Meta's DAT **1.1.0** Android docs and plugin (see
ARCHITECTURE.md §7). They are **not** the iOS 0.5 names.

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| H1 | `Wearables.configure()` at app start | `App:6-13` | `Wearables.initialize(context)` once in `Application.onCreate` | P6 | L |
| H2 | Registration state stream (registered / registering / unregistered) | `RB:49-84` | `Wearables.registrationState` (`REGISTERED`, `REGISTERING`, `AVAILABLE`, `UNAVAILABLE`, `UNREGISTERING`) and `Wearables.registrationErrorStream`. `UNAVAILABLE` means "not registered, no glasses available to register yet" (Meta docs; MockDeviceKit also starts there): shown as Not registered, Connect still offered, as on iOS | P6 | L |
| H3 | "Connect Glasses via Meta AI" → `startRegistration()` opens Meta AI | `RB:86-100`, `SV:403-419` | `Wearables.startRegistration(activity)` from Settings, after Nearby devices. Picking the glasses does not start registration by itself; the notice offers Open Settings instead **Δ**. Registering while the glasses were failing starts them again | P6 | **H**: Meta developer verification, see ARCHITECTURE.md §10 |
| H4 | Return URL `noxivision://…?metaWearablesAction=…` handled | `App:19-36`, Info.plist | Intent filter with scheme `noxivision`; `Wearables.handleIntent(intent) { it.continueRegistration(activity) }` in `onCreate` / `onNewIntent` | P6 | M |
| H5 | Glasses camera permission check, then request via Meta AI | `RB:210-242` | `Wearables.checkPermissionStatus(Permission.CAMERA)`, then `Wearables.RequestPermissionContract()` (one request at a time). A refusal is not asked again until Try again or picking the glasses again **Δ** | P6 | L |
| H6 | Stream: raw, `.high` (720×1280), 30 fps | `RB:129-133` | `Wearables.createSession(AutoDeviceSelector())`; `state` and `errors` are collected before `start()`; on `DeviceSessionState.STARTED`, `session.addCamera(StreamConfiguration(videoQuality = VideoQuality.HIGH, frameRate = 30, compressVideo = true))` → `camera.stream.start()`. HEVC path (ARCHITECTURE.md §7.3); a session that does not start within 30 s fails with a timeout | P6 | M |
| H7 | Preview at full frame rate; JPEG throttled to `frameInterval` at the JPEG-quality setting | `RB:177-198`, `CV:686-748` | NAL units parsed (the codec-config flag is unreliable), `csd-0` = VPS + SPS + PPS, decoding starts at a keyframe. `MediaCodec` HEVC decoder (software preferred) in buffer mode, `getOutputImage` → NV21 → preview bitmap (≤ 30 fps, only while shown) and a JPEG every `frameInterval` at the quality setting. Verified with MockDeviceKit on the emulator (540×960 feed) | P6 | M |
| H8 | Active-device monitor: name "Ray-Ban Meta" / "No Device", "Paired" badge | `RB:138-149`, `SV:356-391` | `Wearables.devices` + `devicesMetadata` (connected glasses first). Shows the real name (e.g. "Oakley Meta HSTN"), or "No glasses"; "Paired" while connected | P6 | L |
| H9 | State mapping (streaming → connected; waiting / starting / paused → connecting; stopped → disconnected) | `RB:152-175` | Map `StreamState` (`STARTING`, `STARTED`, `STREAMING`, `PAUSED`, `STOPPING`, `STOPPED`, `CLOSED`) the same way | P6 | L |
| H10 | Human error messages (not found, disconnected, permission, hinges closed, thermal, timeout…) | `RB:274-286` | `StreamError` (`HINGE_CLOSED`, `THERMAL_HOT`, `BATTERY_LOW`, `PEAK_POWER_LIMIT`, `PERMISSIONS_DENIED`, `TIMEOUT`, `CRITICAL_STREAM_ERROR`; `STREAM_ERROR` is informational and ignored), `DeviceSessionError` (`NO_ELIGIBLE_DEVICE`, `DEVICE_DISCONNECTED`, `SESSION_ENDED_BY_DEVICE`, `NOT_REGISTERED`, `CAPABILITY_DENIED`, `THERMAL_*`, `BATTERY_CRITICAL`, `DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED`, `INSUFFICIENT_SDK_VERSION`…) and `PermissionError` map to the same wording | P6 | L |
| H11 | Glasses disconnected mid-stream → error status; user switches source or retries | `RB:200-208` | `DeviceSessionState.STOPPED`, a critical error, glasses unavailable for 5 s, or no video for 10 s → status error, `latestJpeg` cleared and never older than 3 s (so stale frames are never sent). Problems that can pass (disconnected, not found, closed hinges, timeout, stream or SDK failure) start a new session 3 s later; every start first waits until DAT reports the glasses connected, compatible and unfolded (showing the problem meanwhile) and until the last session is STOPPED. After 3 attempts in a row that never streamed it is manual: the notice has **Try again** (Open Settings when not registered) **Δ**. Verified with MockDeviceKit (power off/on, fold/unfold, worn/not worn), and on the S26 with Oakley Meta HSTN: folded glasses wait and stream once unfolded; with the phone's Bluetooth off for 25 s, streaming resumed 5 s after it came back | P6 | M |
| H12 | Source toggle phone ↔ glasses (bottom bar + Settings segmented picker) | `CV:561-575`, `SV:296-304` | Same, in both places; the old source stops before the new one starts. Not saved: each launch starts with the phone, as on iOS. Picking the glasses asks for Nearby devices (`BLUETOOTH_CONNECT`) first | P6 | L |
| H13 | Setup instructions sheet (pair, Developer Mode, connect, troubleshooting, links) | `SV:774-906` | Same content as a screen, adapted: Meta AI on Google Play, Meta AI's Android path (Settings → App Info → tap App version five times), Nearby devices, the 9 Dec 2026 verification note, Meta's Android forum | P6 | L |
| H14 | Analytics opt-out in Info.plist `MWDAT.Analytics.OptOut = true` | Info.plist | `<meta-data android:name="com.meta.wearable.mwdat.ANALYTICS_OPT_OUT" android:value="true"/>` | P6 | L |
| H15 | Meta App ID + client token committed in Info.plist (they belong to the original iOS developer's Meta app) | Info.plist | **Not copied.** `mwdat_application_id` / `mwdat_client_token` come from `local.properties` (default `0` = Developer Mode) | P6 | L |

## I. Vision modes

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| I1 | 9 built-in modes with exact names, icons, colors, prompts, 4 quick actions each: General `#E87B35`, Mechanic `#3B82F6`, HVAC `#EF4444`, Plumber `#06B6D4`, Electrician `#EAB308`, QR Scanner `#22C55E`, Inventory `#A855F7`, Safety `#DC2626`, Documents `#6366F1` | `VM:30-122` | `BuiltInModes.kt`: prompts and quick actions **copied verbatim**, plus a unit test that checks the strings against the Swift source | P5 | L |
| I2 | Mode pills (horizontal scroll, active one filled with its color, auto-scroll to the active pill) | `CV:194-245` | The mode wheel at the top of the deck: the modes as words in a row, as a camera app lists its modes; the active one on an accent-tinted thumb, scrolled to the middle (also on start), and any mode can scroll to the middle. A tap applies the mode at once and saves it (L1 **Δ**, L4 **Δ**) | P5 | L |
| I3 | Quick-action chips appear for 4 s after a mode change; tapping one sends it as a message | `CV:249-292` | Same fade (in 0.2 s, out 0.5 s), as NoxForge chips in a row above the caption (L1 **Δ**). Shown for 4 s after a **wheel tap**, including on the active mode, and while connected with an empty conversation; a mode changed in Settings does not show them. A chip sends its text with the mode prefix and leaves the message being typed as it was (iOS replaces it) **Δ** | P5 | L |
| I4 | Active mode is persisted; an unknown saved id falls back to General | `MM:91-98` | DataStore file `modes.json` (active id, hidden built-in ids, custom modes), same fallback; built-in modes are never stored, so prompt updates reach everyone; an unreadable file starts over from the defaults | P5 | L |
| I5 | Hide or show built-in modes (toggle per mode in Settings); hidden ones disappear from the pills | `MM:20-27`, `SV:213-232` | Same switches. The active mode's pill stays even when that mode is hidden, so the pills always show which mode is on **Δ** | P5 | L |
| I6 | Create a custom mode: name, icon (52-icon grid), color (12 presets), system prompt, comma-separated quick actions, live preview; Save disabled when name or prompt is blank; id `custom_<8 hex>` | `SV:587-770`, `MM:31-43` | Same form, texts and id format (`ModeEditorScreen`). Icons are stored as the **same SF Symbol names** and drawn with the closest Material Symbol (`ModeIcons`, 61 drawables). TalkBack names for icons and colors. The typed form survives the app being killed | P5 | L |
| I7 | Delete a custom mode (swipe); deleting the active mode switches to General | `MM:45-52`, `SV:260-265` | Swipe left on the Modes page, with an **Undo** toast that puts the mode back in its place (active again if it was); a TalkBack Delete action and Delete in the form (I8) do the same **Δ** | P5 | L |
| I8 | — (no edit on iOS) | — | Tap a custom mode on the Modes page to **edit** it in the same form (same id and place); Delete at the foot of the form, with the same Undo toast and no confirmation **Δ** | P5 | L |
| I9 | Settings shows "Active: <name>" + the first 60 chars of the prompt | `SV:191-211` | "Active: <name>" and the prompt on one line, cut with an ellipsis | P5 | L |

## J. Settings

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| J1 | Host (default `MR-DULA-SOLUTIONS.local`), port (18790), channel token (secure field) | `CC:4-11`, `SV:111-146` | Host (empty by default, hint "192.168.x.x"), port 18790, token (masked, paste button) | P1 | L |
| J2 | Test Connection → "OK (ok)" / "Failed" | `SV:566-582` | `/health` + WS auth probe → "OK · channel · TTS on", "Token rejected", "Unreachable (reason)" **Δ** | P1 | L |
| J3 | Connection status card | `SV:78-107` | Same, at the top of the Settings index, with Connect / Disconnect. Settings is an index of six subjects (Server, Modes, Camera, Glasses, Voice, Background), each a page of its own, each row with a one-line summary of its state **Δ** | P1 | L |
| J4 | Camera source picker + status, frame interval, JPEG quality | `SV:294-352` | Status, frame interval (same range and step), JPEG quality (step 5, see C4); saved when a drag ends and applied to the running camera. The source picker arrives with the glasses in P6 | P3 | L |
| J5 | Pause threshold, TTS provider | `SV:454-487` | Same (pause 0.5–3.0 s in steps of 0.5; reply voice "System voice" / "ElevenLabs"), plus the speech-language picker (E9), plus the phone voice for English: George, Daniel, Fable or Lewis (Kokoro) **Δ** (2026-12-06) | P4 | L |
| J6 | ElevenLabs key (secure) + voice picker (shown only when a key is set) | `SV:491-542` | Same: masked key with paste and show, Save and Remove; stored encrypted (J9). Not tried against the live API (no key); the request is unit-tested | P4 | L |
| J7 | Glasses section (device, registration, connect button, instructions, contextual footer) | `SV:356-450` | Same, plus **Remove from Meta AI** (unregister), the last registration problem (with a Google Play link when Meta AI is missing) and, in debug builds, a **Simulated glasses** switch (MockDeviceKit) **Δ** | P6 | L |
| J8 | Modes section | `SV:189-290` | Same, as the Modes page: the active mode, built-in modes with their switches, then your modes and Add custom mode (`ModesPage`, `ModesViewModel`) | P5 | L |
| J9 | Settings stored in UserDefaults as plain JSON (token and API key **unencrypted**) | `CC:35-50` | Typed DataStore (kotlinx.serialization). Token, ElevenLabs key and gateway key are AES-GCM encrypted with an Android Keystore key; excluded from backup **Δ** | P1 / P4 | L |
| J10 | — | — | Connection mode **Auto / Channel / Gateway**, plus gateway key (PROTOCOL §2.1, §3) **Δ** | P7 | L |
| J11 | — | — | **"Hey Claude"** switch in Voice; switching it on asks for the microphone first (rationale, then the system prompt) and stays off if refused **Δ** | P8 | L |
| J12 | — | — | **Location** page: "Share my location with Claude" (on by default; switching it on asks for the location first), Location access, Google Maps installed, "Start Maps from the background" ("Appear on top", opens its system page) (ARCHITECTURE §6.7) **Δ** (2026-12-06) | — | M |
| J13 | — | — | **HTTPS** switch under the port (a pasted `https://` address turns it on, port 443): `https` and `wss` for a server behind a tunnel (ARCHITECTURE §6.2) **Δ** (2026-12-06) | — | S |
| J14 | — | — | **Assistant** page: the phone's accesses (contacts, calls, texts, exact reminders), notification access and "Read new messages to me" with the message apps to read, the tools allowed for good (each with a close button), the Gmail and Google Calendar connectors (opens claude.ai), and the phone's key (ARCHITECTURE §6.8) **Δ** (2026-12-07) | — | M |

## K. Gateway mode

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| K1 | `POST /chat {text, images, conversation_id}` with a 60 s timeout; keeps `conversation_id` | `CB:211-230` | Same, 120 s timeout **Δ** | P7 | L |
| K2 | Gateway mode is **unreachable** on iOS: `bridge.mode` is only ever set to `.channel` (`SVM:194`), and no UI selects gateway | `SVM:190-206`, `CB:142-147` | Reachable through the connection-mode setting **Δ** | P7 | L |
| K3 | Reply → transcript + tool badges + local TTS (no server audio) | `SVM:371-388` | Same | P7 | L |
| K4 | No `X-Gateway-Key` support | `CB:211-230` | Optional key header **Δ** | P7 | L |
| K5 | 401 / 429 / 500 shown as generic errors | `CB:222-225` | Specific messages; for 429, wait `retryAfter` before allowing the next send | P7 | L |

## L. App shell, UI & lifecycle

| # | iOS behavior | iOS source | Android plan | Phase | Risk |
| --- | --- | --- | --- | --- | --- |
| L1 | Dark theme only, accent `#E87B35` | `App:18`, `CV:6-8` | Dark only, edge-to-edge, in NoxForge's design system: the Graphite theme (ground `#1F2123`, three surface steps, pale steel accent `#D2DAE5`), IBM Plex Sans, sentence case, no gradients **Δ** | P1 | L |
| L2 | Session state pill: Disconnected / Ready / Listening / Thinking / Speaking with icons and colors | `SVM:5-11`, `CV:326-345`, `CV:588-607` | Same five states, labels and colours from NoxForge's semantic set (danger, success, danger for the live mic, ink, accent), as the status capsule's dot and word (A6 **Δ**, L1 **Δ**) | P1–P4 | L |
| L3 | Mic button: color, icon and spinner per state, pulse ring while listening | `CV:515-558`, `CV:609-635` | The shutter: a 3 dp ring around a 64 dp disc. Same icons, spinner and pulse ring: the accent when it starts something (talk, connect, retry, set up), danger with the ring while listening, a surface step with a stop while speaking or a spinner while waiting, mic-off when no recognizer exists; no gradient or glow (L1 **Δ**) | P4 | L |
| L4 | Bottom bar: Reset, Mic, Source toggle (frosted) | `CV:498-584` | The deck: an opaque band on the ground at the bottom, as a camera app's own. The mode wheel (I2), then Type (opens the conversation sheet), the shutter (the mic: tap, or hold to talk; when disconnected it connects, or retries now) and the source button. Reset is **New conversation**, in the conversation sheet **Δ** | P2–P6 | L |
| L5 | Haptics on taps and detections | throughout `CV` / `SV` | `HapticFeedback` / `View.performHapticFeedback` | P2 | L |
| L6 | Portrait only | Info.plist | Portrait lock (with the Android 16+ large-screen caveat; the S26 Ultra is not affected) | P1 | L |
| L7 | Background modes: audio, bluetooth, external-accessory | Info.plist | **Foreground service** (`camera \| microphone \| connectedDevice \| mediaPlayback \| location`) with an ongoing notification + Stop action, public on the lock screen (ARCHITECTURE §8 for where it shows); the session survives screen-off: the glasses, mic and replies go on, the phone camera stops (C7). Swiping the app away ends the session, except with "Hey Claude" on (E10), which keeps listening until Stop. If Android ends the process, a Resume notification. Settings → Background shows battery optimization and notifications (ARCHITECTURE §8) **Δ** | P7 | M |
| L8 | Tap on the background dismisses the keyboard | `CV:132-134` | Same (`LocalFocusManager.clearFocus()`) | P2 | L |

## M. Not ported

| iOS item | Reason |
| --- | --- |
| `/send-sms` (dashboard iMessage) | Server and dashboard feature; macOS only; not in the iOS app |
| App Store link in the instructions | Replaced by the Play Store link |
| `fb-viewapp` URL scheme query, `UISupportedExternalAccessoryProtocols` | iOS-only. Android package-visibility needs are handled by the DAT AAR manifest; checked in P6 |

## N. Intentional differences from iOS (Δ)

| Δ | Difference | Why |
| --- | --- | --- |
| A1 | Token sent only in the `Authorization` header | Keeps the token out of URLs and logs; the server accepts either |
| A4, A9, A10 | Exponential backoff, stop on 401, immediate retry when the network returns | iOS retries forever at about 2 s, including on a wrong token (its counter reset bug) |
| A7 | Connect is idempotent | iOS can leave two sockets open |
| A8, E8 | Permissions requested at the moment of use | Your quality rules |
| B3 | Message ids `android-<ms>-<n>` | Opaque to the server; makes the source obvious in Claude's channel metadata |
| J13 | HTTPS to the server (`https`, `wss`) | The owner's server runs on a remote box behind a Cloudflare Tunnel (`docs/hosting.md`); iOS speaks only `http`/`ws` |
| B4 | Reply edits update in place and are not spoken again | Decided 2026-12-04 |
| B5 | `thinking` is displayed | Ready for when the server starts sending it |
| B6 | Cancel + 120 s soft timeout on the awaiting-reply lock | iOS can lock up forever if Claude never calls `reply` |
| B11 | TTS queue | Several replies in a row are spoken in order, not cut off |
| B7 | Camera icon on user bubbles sent with a frame | Shows whether Claude got a picture with that message |
| C4 | JPEG quality slider in steps of 5 % | With steps of 10 %, the 85 % default would not be a slider position |
| C5 | Upright JPEGs | Rotated frames make text reading worse; nothing on the server depends on orientation |
| C7 | Preview before connecting | Better UX; frames are still only sent when connected |
| D1 | UPC-A read as UPC-A | ML Kit reports it apart; iOS folds it into EAN-13 |
| D2 | The 3 s debounce counts from the last sighting | Otherwise, in QR Scanner mode, a code left in view is sent again after every reply |
| D3 | Readable barcode type names | Apple UTI strings mean nothing on Android |
| D3 | In QR Scanner mode, a code that cannot be sent now shows the banner | iOS drops it silently |
| E1, E9, F6 | Speech-language setting (en-US, fr-FR, Arabic) for STT and system TTS | Decided 2026-12-04; mode prompts stay English |
| E3 | Hold-to-talk in addition to tap-to-toggle | The brief asks for push-to-talk |
| E4, E6 | One recognizer session per utterance from the app's own mic; a final result at a pause does not send; the pause timer also restarts when speech begins; a mic that hears no words closes after 8 s | Android recognizers end at short pauses (0.4–0.65 s), which iOS's never does; an open mic with nothing said should not run forever |
| L1 | Named **Noxi Vision**, with the Noxi Vision logo (the ∞ and its mascot above the wordmark) in the app, its mark as the launcher icon, the ∞ as the notification icon, and a launch splash (android/design/DECISIONS.md); app id `com.noxideus.noxivision`, callback scheme `noxivision` | Asked for on 2026-12-06 (ARCHITECTURE §15); the iOS app took the same name on 2026-12-07 |
| L1, L2, L3, B7, B10, D4, I2, I3 | NoxForge's look (Graphite, IBM Plex Sans, its components) instead of the iOS orange-on-black. Mode colours stay as each mode's glyph colour | Asked for on 2026-12-05 ("change the UI … to match … noxforge"); behaviour and labels are unchanged. The layout changed on 2026-12-06 (next row) |
| A6, B1, B7, I2, I3, L2, L3, L4 | The session screen laid out as a camera: the status capsule top left, the caption over the picture, the deck (mode wheel, Type, shutter, source) at the bottom; the transcript and the message field in a sheet | Asked for on 2026-12-06 ("fully enhance its UI … follow the same standards NoxForge follows"): the picture gets the screen, the controls sit where a thumb reaches, one capsule says what two pills said (android/design/DESIGN.md §9) |
| L4 | New conversation in the conversation sheet, not in the bar | It wipes the conversation; beside the shutter it was one stray tap away |
| J3–J8 | Settings is an index of subjects, each its own page, with a summary under each name | NoxForge's (and iOS Settings') pattern: one long form of six sections was a long scroll to find anything; the summaries say the state without opening a page |
| G1 | API 29–30 keep the phone mic with the glasses | `setCommunicationDevice` is API 31+; `startBluetoothSco` is deprecated, and the S26 runs Android 17 |
| G2 | "oakley" added to the name match | Your glasses are Oakley Meta HSTN |
| H3 | Picking the glasses does not start registration; the notice offers Open Settings | Registration leaves the app for Meta AI, which should happen only when asked for |
| H5 | A glasses camera permission refused in Meta AI is not asked again until Try again or picking the glasses again | Opening Meta AI stops the stream and coming back restarts it, so asking every time would loop |
| H11 | Try again on the glasses notice; registering restarts failing glasses; after a drop or a fold the glasses start again by themselves once they are back (up to 3 failed attempts in a row) | On iOS the only way out is switching the source. Meta's lifecycle guide: watch availability, release on loss of it, and start a new session once the glasses are connected again; DAT does not always end a session whose glasses went away |
| J7 | Remove from Meta AI, the registration problem, simulated glasses in debug builds | Meta AI keeps one Developer Mode app at a time; the whole flow can be tested without glasses |
| I3 | Quick actions after a pill tap; the typed draft is kept | Loading the saved mode at startup would otherwise show them on every launch; a chip should not erase what was typed |
| I5 | The active mode's pill stays when hidden | Otherwise nothing on screen shows the mode in use |
| I7 | Undo after deleting a custom mode, from the list or the form | A swipe is easy to make by mistake and the prompt may be long |
| I8 | Custom-mode edit, and Delete in the form, with Undo instead of a confirmation | Completes the CRUD the brief asks for; a swipe is hard to find on Android; NoxForge never asks to confirm what it can undo |
| J2 | Test Connection also validates the token | `/health` alone does not check auth |
| J9 | Encrypted secrets | Your quality rules (iOS stores them in plain UserDefaults) |
| J10, K1–K5 | Gateway mode reachable, optional key, 120 s timeout, specific errors | On iOS, Gateway mode is dead code |
| A5 | A server that is not the selected mode stops with "Wrong server" | iOS logs the `/health` answer and goes on |
| L7 | Resume notification after Android ends the process; battery and notification status in Settings | Android can't restart a camera or mic service from the background; One UI's battery management ends long sessions |
| C10, E10, J11 | "Hey Meta, start Noxi Vision" (Meta's voice invocations, on by default with registered glasses) or "Hey Claude" (an on-device wake word, off by default) starts a conversation; between conversations no mic is open (except "Hey Claude"'s) and the camera (phone or glasses) rests | Asked for on 2026-12-05: the glasses should not stream all the time. On 2026-12-07 "Hey Claude" held the phone's mic all day and drained it, so Meta AI's own call became the default (ARCHITECTURE §6.6) |
| O5, O6, O8, O9 | On iPhone a call is confirmed again by iOS, a text is sent by the user from the composer, media is the Music app's, and other apps' messages are out of reach | iOS lets an app dial or present the composer only while on screen, offers no media keys for other players and no notification access; the iOS Settings → Assistant page says so |
| B1, J12 | Each message says where the phone is, and Claude can start turn-by-turn directions in Google Maps with a tag in its reply (ARCHITECTURE §6.7) | Asked for on 2026-12-06: "act like a location app" while driving with the glasses. iOS has neither; nothing changes in the servers or the protocol |

## O. The assistant (2026-12-07, Android and iOS together)

Built for both apps at once, so the columns are the two apps, not iOS → Android.
ARCHITECTURE §6.8 has the design, PROTOCOL §1.8–1.9 the wire.

| # | Behavior | Android | iOS | Risk |
| --- | --- | --- | --- | --- |
| O1 | Claude Code's permission prompts (Gmail, Calendar, any connector) answered on the phone | Sheet on screen, heads-up notification away (Allow needs unlock), read aloud in a session | Same: sheet, notification with Allow (`.authenticationRequired`) and Cancel, read aloud | M |
| O2 | Spoken answer | `VoiceAnswer.parse`: a no anywhere wins, then "always", then a yes; unclear asks once more | Same (NoxiCore `VoiceAnswer`) | M |
| O3 | Always allow, for tools that only read | Settings → Assistant lists and forgets them | Same | L |
| O4 | `find_contact` | ContactsContract | CNContactStore | L |
| O5 | `call` | Telecom `placeCall`, after the yes | `tel:` after the yes; iOS asks once more; only with the app on screen **Δ** | M |
| O6 | `send_text` | `SmsManager`, after the yes | The Messages composer, filled in, after the yes; the user sends; only with the app on screen **Δ** | M |
| O7 | `set_reminder` | Alarm (exact with "Alarms and reminders"), notification with sound, kept across restarts | Local notification (`UNCalendarNotificationTrigger`) | L |
| O8 | `media` | Media keys to whatever is playing | The Music app only (`MPMusicPlayerController.systemMusicPlayer`) **Δ** | L |
| O9 | `list_messages`, `reply_message`, new messages read out | Notification access, the chosen message apps only, reply through the notification's reply action after the yes | — iOS gives no app other apps' notifications **Δ** | M |
| O10 | Paired phones (`NOXIVISION_DEVICE_KEYS=required`) | EC P-256 in the Android Keystore; 403 → "Not paired" | P-256 in the Secure Enclave (software key in the Keychain without one); 403 → "Not paired" | L |
| O11 | Calls and texts by name; a number is named from the contacts, never read out (only its last 4 digits when unknown) | `PhoneLookup`; "several match" asks for the full name | `CNContactStore` by phone number, when Contacts is already allowed; same words | M |
| O12 | Phone or WhatsApp (`via`, `ConfirmAnswer.ALTERNATE`) | Offered for a contact WhatsApp synced; a call opens WhatsApp's call row, a message its chat written, then Send pressed after the yes (with screen control) | No WhatsApp calls (iOS lets no app start one); a message opens the chat written after the yes, the user sends; the alternate is never offered **Δ** | M |
| O13 | `open_app` | Any launcher app by its label (`AppNames.best`) | A table of 24 known apps by link scheme; only with the app on screen **Δ** | L |
| O14 | `play_music` | "Play from search" to the named music app, else Spotify, YouTube Music, Deezer, Anghami… first | The user's Music library only, by title, artist or album **Δ** | M |
| O15 | `take_photo` | The glasses' `stream.capturePhoto()`, held open even in wake mode; else the phone camera; into Pictures/Noxi Vision | Same, through the iOS stream's `capturePhoto(format:)`; into Photos (add-only access) | M |
| O16 | `record_video` | The glasses' HEVC stream muxed to MP4 in Movies/Noxi Vision; no sound | — Not announced **Δ** | M |
| O17 | `read_screen`, `screen_action` | Accessibility service, turned on in Settings → Assistant; a press that sends, pays or deletes waits for the yes; no passwords | — iOS lets no app see or touch other apps **Δ** | H |
| O18 | Notifications summarised | Claude says the app, who and what kind, not the words (channel instructions) | — (no notifications on iOS, O9) | L |
| O19 | Camera source kept | Saved; the glasses come back at start when Bluetooth is already allowed | Same | L |
| O20 | The phone's apps told to Claude (`hello`: the device, each app with its short names, which play music), sent again when one is installed or removed | Every launcher app (package-change receiver) | The 23 known apps whose link the iPhone can open: iOS doesn't list installed apps **Δ** | L |
| O21 | An app named by its words (`AppNames.match`): exact name, every word said, short forms (yt, wa, insta…), small slips; two as good go back to Claude, who asks | Same | Same, in NoxiCore | L |
| O22 | `remember`, `forget`: notes kept on the phone, shown in Settings → Assistant → Memory, sent with the apps | DataStore | UserDefaults | L |
| O23 | `play_music` says what plays: the app's media session checked; when play-from-search doesn't start it, the app's search opens and the top result is pressed | Notification access for sessions, accessibility for the press | The Music app's library (`MPMusicPlayerController`) only **Δ** | M |
| O24 | A long reply starts sooner: Kokoro speaks its first clause first | Yes | — No Kokoro on iOS | L |
| O25 | "Hey Meta, start Noxi Vision" (DAT voice invocations, development and beta channels only) | `DatHeyMeta`: the line open while the glasses are registered and connected, each call answered, then a chime and the glasses' mic | Same (`DatHeyMeta`, `HeyMetaCalls` in NoxiCore). iOS has no launch signal and no line state: only invocations count, and the line follows the glasses' link and its errors **Δ** | M |
| O26 | `screen_control`: screen control off for an app that refuses it (a bank), on again after; also a Quick Settings tile | `disableSelf`; on with `WRITE_SECURE_SETTINGS` granted over USB, confirmed by voice | — iOS has no screen control (O17) | L |
| O27 | Opening the app starts a conversation ("Listen when opened", on by default): by its icon, or by name through Bixby or Google; not from Recents or the app's notifications. Resting, the app closes and the session ends once that conversation is over, unless the screen was touched | `onAppOpened` on the launcher's intent, the same path as "Hey Meta"; `closeAfterOpening` | — Not yet: Siri can open the app the same way **Δ** | L |
| O28 | Handing over: play_music, open_app, media that plays, a call or a WhatsApp message waits for the voice to end, then Claude's next reply is shown, not read, and the mic stays closed; a WhatsApp message is confirmed before WhatsApp opens | `ActionStep.HANDED_OVER` from `AssistantController` | — Not yet: replies after an action are read **Δ** | M |
| O29 | Update errors kept apart (Meta's version guide): the glasses' software, Noxi Vision's part on the glasses (Meta AI's App connections) and a build too old for the glasses each say what to do; **Update in Meta AI** (session screen and Settings → Glasses) opens the right page; a failed glasses photo or video tells Claude where to update | `Wearables.openFirmwareUpdate`, `Wearables.openDATGlassesAppUpdate`; `DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED`, `INSUFFICIENT_SDK_VERSION`; `DeviceCompatibility` | — Not yet: iOS doesn't read session errors, only stream errors **Δ** | S |
