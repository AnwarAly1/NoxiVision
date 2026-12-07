# Noxi Vision for Android: architecture

Native Android client with feature parity with the iOS app
([PARITY.md](PARITY.md)), speaking the existing server protocol unchanged
([PROTOCOL.md](PROTOCOL.md)). Target device: Samsung Galaxy S26 Ultra
(One UI 9 / Android 17). Target glasses: Oakley Meta HSTN.

---

## 1. Constraints

| Constraint | Value | Source |
| --- | --- | --- |
| Language / UI | Kotlin, Jetpack Compose, Material 3, single activity (`launchMode="singleTask"`, so any launch or callback link reuses it) | Brief |
| Architecture | MVVM + unidirectional data flow (`StateFlow`) | Brief |
| minSdk | **29** (Android 10). The DAT 1.1.0 AARs declare `minSdkVersion="29"` (checked in the published `mwdat-core` / `mwdat-camera` manifests) | Brief, Maven Central |
| compileSdk / targetSdk | compileSdk **37.2** (`compileSdk = 37` + `compileSdkMinor = 2`: Compose 1.13 AARs require 37.1 or later); targetSdk **37** (Android 17, stable since 2026-06-16; on the S26 Ultra since One UI 9) | developer.android.com, AAR metadata |
| Kotlin | **2.4.21** (DAT needs ≥ 2.2). Not 2.5.0: Hilt 2.61 cannot read Kotlin 2.5 metadata yet | Meta DAT docs, Phase 1 build |
| JDK | Toolchain 21, bytecode target 17 | AGP requirement; Meta sample uses `JVM_17` |
| applicationId | **`com.noxideus.noxivision`**; DAT callback URI scheme **`noxivision`** | Decision 2026-12-04; renamed 2026-12-06 (§15) |
| Server changes | none | Brief |

Library **versions** were resolved to the latest stable releases in Phase 1
(2026-12-04) and are pinned in `gradle/libs.versions.toml`: AGP 9.5.3 (built-in
Kotlin, so no `kotlin-android` plugin), Gradle 9.9.3, KSP 2.3.15, Hilt 2.61,
Compose BOM 2026.12.00, OkHttp 5.5.1, kotlinx.serialization 1.13.0, coroutines
1.11.0, DataStore 1.3.0, Navigation 2.10.2. The one version fixed in advance is
**DAT `com.meta.wearable:mwdat-*:1.1.0`** (released 2026-11-20, on Maven Central).

## 2. Stack

| Concern | Choice | Notes |
| --- | --- | --- |
| DI | Hilt (KSP) | One `@Module` per Gradle module |
| Async | Coroutines + Flow | `SessionController` is confined to `Dispatchers.Main.immediate`, because `SpeechRecognizer` requires the main thread; JPEG work runs on `Default`, network on `IO` |
| Persistence | DataStore (typed, kotlinx.serialization JSON serializers) | `settings.json`, `modes.json` |
| Secrets | Android Keystore AES-256-GCM key; ciphertext stored in DataStore | `androidx.security:security-crypto` is deprecated, so it is not used |
| Serialization | kotlinx.serialization | Wire DTOs and stored data |
| Network | OkHttp 5: WebSocket, multipart, JSON | One shared client; per-call timeouts |
| WS tests | OkHttp MockWebServer (WebSocket upgrade) | JVM unit tests |
| Phone camera | CameraX: `Preview` + `ImageAnalysis` | Bound to a session-scoped lifecycle owner (§8) |
| Barcodes | ML Kit Barcode Scanning, **bundled** model | Offline; same 9 formats as iOS |
| Glasses | Meta Wearables DAT 1.1.0: `mwdat-core`, `mwdat-camera`; `mwdat-mockdevice` in debug only | §7 |
| STT | `android.speech.SpeechRecognizer`, on-device preferred | §6.3 |
| TTS | Media3 ExoPlayer (server MP3 and ElevenLabs MP3), Android `TextToSpeech` fallback | §6.4 |
| Audio routing | `AudioManager.setCommunicationDevice` (API 31+), `startBluetoothSco` (API 29–30) | §6.5 |
| Navigation | Navigation Compose, type-safe routes | Session · the settings graph: the index, a page per subject, the mode editor and glasses setup, sharing one SettingsViewModel and one ModesViewModel |
| Icons | Material Symbols imported as vector drawables, about 61 icons | Avoids `material-icons-extended` |
| Look | NoxForge's design system: the Graphite theme (dark), IBM Plex Sans 400 / 500 / 600 bundled as TTF (SIL OFL 1.1, licence in `core/ui/src/main/assets/licenses/`), its type, radius and spacing scales and components | §3 `core:ui`; PARITY Δ L1 |
| Build | Gradle Kotlin DSL, version catalog, convention plugins in `build-logic/` | |
| Tests | JUnit 4, kotlinx-coroutines-test, Turbine, Truth; fakes rather than mocks. Robolectric 4.18.1 + Roborazzi 1.81.0 draw the screens on the JVM, opt-in | §12 |

## 3. Module layout

```text
android/
├── build-logic/convention/   Convention plugins: android-library, android-feature (Compose + Hilt), jvm-library
├── app/                      Application (@HiltAndroidApp), MainActivity, NavHost, SessionService (foreground
│                             service), manifest, permission + rationale flows; assistant/ (phone tools,
│                             reminders, confirmation notifications, message listener), AndroidDeviceKey
├── core/model/               Pure Kotlin. VisionMode + BuiltInModes, settings and transcript types, session
│                             states, and the FrameSource / SpeechToText / SpeechOutput / AudioRouter interfaces
├── core/network/             Pure Kotlin/JVM. Wire DTOs, ChannelTransport (WS + /upload), GatewayTransport
│                             (/chat), HealthProbe, ElevenLabsClient, Backoff
├── core/data/                Android. DataStore serializers, Keystore SecretCipher, SettingsRepository,
│                             ModesRepository
├── core/ui/                  Android + Compose. NoxForge Graphite theme (Color, Type, Shape, Motion, press
│                             wash), IBM Plex Sans, Material Symbols vectors, shared components (card,
│                             grouped section, list row, form row, pill buttons, round icon button, chip,
│                             segmented control, switch, slider, field, sheet and choice sheet, permission
│                             rationale sheet, toast, banner, connection status), android/design/DESIGN.md
├── media/camera/             Android (created in Phase 3, CameraX 1.7.0). PhoneCameraSource, FrameThrottle, JpegEncoder,
│                             CameraPreview composable; BarcodeReader (ML Kit, Phase 5)
├── media/audio/              Android (created in Phase 4). AndroidSpeechToText + MicFeed (the app's mic for the
│                             recognizer), AndroidSpeechOutput (ExoPlayer / ElevenLabs / TextToSpeech queue),
│                             SystemVoice, AndroidAudioRouter (audio focus, call detection, glasses mic route),
│                             MicRoute + GlassesMicPicker (Phase 6)
├── wearables/                Android (created in Phase 6, DAT 1.1.0). GlassesSdk, GlassesActivityBridge
│                             (registration callback, Meta AI permission), DatGlassesManager, GlassesSource,
│                             Hevc + HevcDecoder, Yuv, GlassesFrameProcessor, GlassesPreview composable;
│                             debug: MockGlassesSimulator (MockDeviceKit) and its HEVC test clip
├── feature/session/          SessionController (state machine), SessionViewModel, main screen: status
│                             capsule, caption, deck (mode wheel, shutter), conversation sheet;
│                             AssistantController and the confirmation sheet (§6.8)
└── feature/settings/         Settings index and a page per subject (Server, Modes, Camera, Glasses,
                              Voice, Location, Assistant, Background), the custom-mode editor, glasses setup;
                              SettingsViewModel, ModesViewModel
```

```text
app ──► feature:session ──► media:camera ─┐
  │            │──────────► media:audio ──┤
  │            │──────────► wearables ────┤
  │            │──────────► core:data ────┼──► core:model
  │            │──────────► core:ui ──────┤
  │            └──────────► core:network ─┘
  └───► feature:settings ─► core:data, core:network, core:ui, wearables, core:model
```

#### Changes from the proposed layout, and why

- **`feature:modes` is merged into `feature:settings`.** On iOS, mode management
  lives inside Settings. The mode picker on the main screen belongs to the session
  screen. A separate module would hold two small screens and create a
  feature→feature dependency.
- **`core:model` is added** (pure Kotlin). Media, wearables and features share the
  `FrameSource` / speech / audio interfaces and domain types without depending on
  each other. `SessionController` gets implementations through Hilt (a
  `Map<FrameSourceType, FrameSource>` multibinding), so its logic tests run on
  the JVM with fakes.
- **`core:ui` is added** (Phase 1). Theme, icons and the connection-status and
  banner components are used by both feature modules. Without it, one feature
  would depend on the other or the code would be duplicated.
- **Kept as proposed:** two boundaries matter most.
  - `wearables`: DAT is stable since 1.0, but it is a fast-moving third-party
    SDK whose API changed a lot before 1.0 (iOS still uses 0.5 names), and its
    *experimental* features can change between minor releases. It stays in one
    module, pinned to 1.1.0.
  - `core:network` as a JVM module: protocol tests run in milliseconds with no
    Android runtime.
  With convention plugins, the remaining modules cost a few lines each.

## 4. Data flow

```text
 ┌──────────────────────────── Android app (one process; SessionService keeps it alive) ───────────────────────────┐
 │                                                                                                                 │
 │  PhoneCameraSource  CameraX 1080p ─► upright JPEG q85 ─┐         ML Kit barcode ─► "I scanned a … code: …"      │
 │  GlassesSource      DAT HEVC ─► MediaCodec ─► JPEG q85 ┤ latestJpeg()            │                               │
 │                                                        ▼                         ▼                               │
 │  SpeechToText ──(final text after 1.5 s pause)──► SessionController ◄──────── UI events (mic, send, mode, …)     │
 │  SpeechRecognizer ◄──(auto-listen after TTS)───── • text' = "[Mode: <name>] <prompt>\n\nUser: <text>"            │
 │        ▲                                           • source = "iphone" | "rayban"                                │
 │        │ mic: phone, or glasses via HFP/SCO        • exposes StateFlow<SessionState> ──► ViewModel ──► Compose     │
 │  AudioRouter (SCO while listening, A2DP while speaking)          │ OutgoingMessage           ▲ ServerEvent          │
 │                                                                  ▼                           │ reply / edit /       │
 │  SpeechOutput (ordered queue) ◄── reply(id, text, audio_url?) ── ClaudeTransport ────────────┘ thinking            │
 │   1. audio_url → ExoPlayer GET /files/tts-*.mp3                   ├─ Channel: WS text frame  (JPEG ≤ 100 000 B)    │
 │   2. else app ElevenLabs key → Flash v2.5 MP3                     │           POST /upload  (JPEG > 100 000 B)     │
 │   3. else Android TextToSpeech                                    └─ Gateway: POST /chat {text, images, conv_id}  │
 └───────────────────────────────────────────────────────────────────────┬─────────────────────────────────────────┘
                                 Wi-Fi LAN · ws:// + http:// · Authorization: Bearer <token>
                                                                         ▼
  Channel  server.ts (Bun :18790) ── MCP notification (text + file_path) ──► Claude Code session
           WS broadcast {type:"reply", id, text, audio_url} ◄── reply / edit_message tool (+ server ElevenLabs TTS)
  Gateway  server/ (Express :18790) ──► Claude API + MCP tools ──► {text, tool_calls, conversation_id}
```

#### One voice turn (Channel mode)

1. The user taps the mic. `AudioRouter` enters listening mode (glasses SCO if
   available), and `SpeechToText` starts. Partials appear in the live banner.
2. 1.5 s with no new partial ends the utterance (§6.3). STT stops, and the
   state becomes **Thinking**.
3. The controller reads `latestJpeg()` from the active source, builds the
   wire text, and calls `transport.send()`. A JPEG over 100 000 B goes to
   `/upload`; on failure it falls back to WS.
4. The server delivers it to Claude Code. Claude calls `reply`. The server
   generates TTS and broadcasts `{type:"reply", id, text, audio_url}`.
5. The transcript upserts by `id`. A new id is queued for speech, and the
   state becomes **Speaking**. `AudioRouter` switches to A2DP, and ExoPlayer plays
   `/files/…mp3`.
6. When the queue drains and the session is still connected, the app listens
   again (hands-free loop). Tapping the mic during step 5 stops playback and
   listens again after 300 ms.

## 5. State and unidirectional flow

```text
Compose ──UiEvent──► SessionViewModel ──Intent──► SessionController ──reduce──► StateFlow<SessionState>
   ▲                       │                                                          │
   └──── SessionUiState ◄──┴────────────── map ◄──────────────────────────────────────┘
                     one-off UiEffect (haptic, toast, permission request) via Channel
```

- **`SessionController`** is a Hilt `@Singleton` that owns the session for the
  process lifetime. The Activity can be destroyed (screen off, swiped away)
  while `SessionService` keeps the process and session alive. The ViewModel
  is a thin adapter.
- **`SessionState`** combines a connection state, a turn state, the transcript,
  the active source and its status, the active mode, the live partial
  transcript, banners, and toasts.
- The **turn state** mirrors iOS: `Disconnected · Ready · Listening · Thinking ·
  Speaking`.

| From | Event | To | Effect |
| --- | --- | --- | --- |
| Disconnected | Connect | (connecting) | LNP permission check → `/health` (Auto mode) → transport connect |
| (connecting) | `status: connected` / Gateway health OK | Ready | Start the active frame source |
| (connecting) | 401 | Disconnected | `AuthFailed` banner, no retry |
| any connected | socket lost | Disconnected (Reconnecting n, in t s) | Backoff 1→30 s ±20 %; network-regained fast path |
| Ready | mic tap | Listening | `AudioRouter.enterListening()`, STT start |
| Listening | utterance end | Thinking | Send (§4 step 3) |
| Listening | mic tap | Ready | STT stop |
| Ready | text / quick action / QR (auto mode) | Thinking | Send |
| Thinking | new reply id | Speaking | Upsert + enqueue |
| Thinking | Cancel, or 120 s | Ready | "No reply yet". Late replies still shown |
| any | reply with known id | (unchanged) | Edit text in place, not spoken |
| Speaking | queue drained | Listening (if connected) | Hands-free loop |
| Speaking | mic tap | Listening (after 300 ms) | Stop all audio (tap-to-interrupt) |
| Listening / Speaking | audio focus lost / phone call | Ready | Stop STT and TTS |

## 6. Key components

### 6.1 Frame sources (mirror of iOS `FrameSource`)

```kotlin
// core:model
enum class FrameSourceType(val wire: String) { PHONE("iphone"), GLASSES("rayban") }

sealed interface FrameSourceStatus {
    data object Disconnected : FrameSourceStatus
    data object Connecting : FrameSourceStatus
    data object Connected : FrameSourceStatus
    data class Error(val message: String) : FrameSourceStatus
}

data class FrameConfig(val frameIntervalMs: Long = 1_000, val jpegQuality: Int = 85)

interface FrameSource {
    val type: FrameSourceType
    val status: StateFlow<FrameSourceStatus>
    suspend fun start(config: FrameConfig)
    suspend fun stop()
    /** Latest JPEG; non-destructive, like iOS consumeFrame(). Null if none or stale after an error. */
    fun latestJpeg(): ByteArray?
}
```

- **`PhoneCameraSource`** (`media:camera`): `ImageAnalysis`
  (`STRATEGY_KEEP_ONLY_LATEST`, about 1920×1080) feeds one analyzer. Every
  `frameIntervalMs` it converts the frame to a Bitmap, rotates it by
  `rotationDegrees`, and compresses it to JPEG on the analyzer's single
  background thread. The same analyzer gives a frame to `BarcodeReader` at
  most every 250 ms (Phase 5): one Bitmap serves both when they fall on the
  same frame, and the code is read before the JPEG is made, since encoding
  recycles the Bitmap. `BarcodeReader` wraps ML Kit Barcode Scanning 17.3.0
  with its **bundled** model (offline, no Play Services download) and waits at
  most 2 s per frame. Codes go through `CodeDebouncer` (3 s from the last
  sighting) and out as `CodeReader.codes`; the log shows only a code's type
  and length, never its value. The bundled model adds the `libbarhopper_v3.so`
  native library per ABI (about 5 MB on arm64-v8a) and 0.9 MB of models;
  the debug APK carries all four ABIs. `Preview` and `ImageAnalysis` are bound
  to the source's own `LifecycleOwner`; the UI only attaches or detaches
  `PreviewView.surfaceProvider` (§8). `SessionController` starts it while the
  activity is started and CAMERA is granted, and stops it otherwise (until the
  Phase 7 foreground service); `stop()` drops the last frame.
- **`GlassesSource`** (`wearables`): see §7.3.

### 6.2 Transport (mirror of iOS `ClaudeBridge`)

```kotlin
interface ClaudeTransport {
    val connection: StateFlow<ConnectionState>   // Idle, Connecting, Connected, Reconnecting(attempt, delayMs, cause), AuthFailed
    val events: Flow<ServerEvent>                // Reply(id, text, audioUrl?), Thinking(text)
    fun connect(endpoint: ServerEndpoint)        // idempotent
    fun disconnect()
    fun retryNow()                               // skip the remaining backoff
    suspend fun send(message: OutgoingMessage): SendResult   // SENT | NOT_CONNECTED
    fun resetConversation()                      // Gateway: drop conversation_id; Channel: nothing
}
```

- `ChannelTransport`: OkHttp WebSocket (`pingInterval` 30 s,
  `Authorization` header). It implements the upload-vs-WS rule (100 000 B, falling
  back to WS) and the backoff. Failures are classified as `AuthFailed` (401),
  `Unreachable` (connect timeout, refused, DNS) or `Dropped`.
- `GatewayTransport`: `POST /chat` with a 120 s call timeout, the optional
  `X-Gateway-Key` (checked once per Connect with `GET /tools`), a 15 s
  `/health` poll for "connected", and 429 handling with `retryAfter`. Failed
  requests come out as `ServerEvent.RequestFailed(messageId, failure)`; the
  session turns each into a banner (PROTOCOL §2.3). It keeps
  `conversation_id` per host and port, and drops it on Reset or a new address.
- `RoutingTransport` is the one `SessionTransport` the app uses. It runs the
  Auto detection (PROTOCOL §3), picks the Channel or Gateway transport, and
  forwards its connection state and events. It also says which server is
  connected (`serverKind`), for the notification and Settings' connection card.
- Two states stop a session on a setting, with no retries: `KeyRejected` and
  `WrongServer(found)`, next to the Channel mode's `AuthFailed`.
- `Endpoint` carries `baseUrl`, token, mode and gateway key. The client is
  plain HTTP on the LAN: a `network_security_config` base-config allows
  cleartext, because the host is any user-entered LAN IP or hostname. With
  **HTTPS** on (Settings → Server, saved as `ServerSettings.secure`; a pasted
  `https://` address turns it on, with port 443), the base URL is `https` and
  OkHttp opens the socket as `wss`. That is for a server behind a TLS proxy or
  tunnel, such as the Cloudflare Tunnel in `docs/hosting.md` (2026-12-06).
  Debug logging redacts `Authorization`, `xi-api-key` and `X-Gateway-Key`.

### 6.3 Speech-to-text

- Prefer `SpeechRecognizer.createOnDeviceSpeechRecognizer()` when
  `isOnDeviceRecognitionAvailable()` (API 31+). Otherwise use the default
  recognizer with `EXTRA_PREFER_OFFLINE`. If no recognizer exists, report
  `SttAvailability.Unavailable`: the mic is disabled with an explanation, and
  text input still works.
- **Speech language** (setting, decided 2026-12-04): `en-US` (default),
  `fr-FR`, and Arabic. It sets `EXTRA_LANGUAGE`.
  - On API 33+, `SpeechRecognizer.checkRecognitionSupport()` returns a
    `RecognitionSupport` for a recognizer intent. The picker offers the Arabic
    locales that recognizer reports, each marked *on-device* (installed or
    downloadable) or *online only*. `triggerModelDownload()` offers a missing
    on-device pack. The Arabic locales are not hard-coded. The S26 Ultra's
    real list is in PARITY.md E9: Arabic is not available on-device there.
  - Mode prompts and the `[Mode: …] … User:` wrapper stay in English; only the
    user's words are in the chosen language.
- Partial results are on. The app's own silence timer (`pauseThreshold`,
  0.5–3.0 s after the last partial, restarted when speech begins again) ends
  the utterance, as on iOS.
- **Android recognizers end a session at short pauses** (about 0.4–0.65 s of
  silence for Google's on the API 36 emulator; they ignore
  `EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS`), while iOS keeps one
  request open. So, on API 33+, the app records the mic itself, as iOS does:
  - `MicFeed` records 16 kHz mono PCM with `AudioRecord`
    (`VOICE_RECOGNITION`) and writes it into a pipe whose read end goes to the
    recognizer as `EXTRA_AUDIO_SOURCE`, with
    `EXTRA_SEGMENTED_SESSION = EXTRA_AUDIO_SOURCE`. Such a session ends "when
    and only when the audio is closed" (AOSP javadoc): finished parts come as
    `onSegmentResults`, and closing the audio ends it with
    `onEndOfSegmentedSession`. The silence timer, a released hold or a stop
    closes the audio.
  - The recording outlives a recognizer session: if a recognizer ends at a
    pause anyway, the next session starts on the same recording, and the audio
    in between waits in memory (up to 10 s), so nothing said is lost.
  - Writes never block (non-blocking pipe, chunks under `PIPE_BUF`). If the
    pipe stays full for 1 s, 1.5 s after the recognizer is ready, that
    recognizer is not reading the feed: it records the mic itself from then on
    (in this process) and the feed closes.
  - Both Google recognizers on the emulator read the feed and keep one
    segmented session across pauses.
- **API 29–32**, or a recognizer that ignores the feed: the recognizer records,
  with `EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS` as a hint and a
  segmented session of that type on API 33+. A final result at a pause does
  not end the utterance: the controller starts a new session and joins the
  parts, losing what is said while the recognizer restarts (about 0.8 s on the
  emulator).
- A mic that hears no words closes quietly after 8 s; the app's own mic never
  times out by itself (Android recognizers do after about 5 s).
- Interaction: tap to toggle (parity), plus long-press hold-to-talk.

### 6.4 Speech output

An ordered queue of `SpeechItem.RemoteAudio(url)` / `SpeechItem.Text(text)`:

- `RemoteAudio` → ExoPlayer, progressive HTTP via the shared OkHttp client
  (Media3 OkHttp data source).
- `Text` → `ElevenLabsClient.synthesize()` (PROTOCOL §4) if an app key is
  set; the MP3 bytes play in ExoPlayer. On error, or with no key, the phone's
  own voice:
  - English (speech language `en-*`, and the reply reads as English) →
    Kokoro, below, in the voice picked in Settings → Voice → Phone voice
    (George by default).
  - Otherwise, or if Kokoro can't run → `TextToSpeech` in the
    speech-language locale, using the best installed voice for it; it falls
    back to en-US with a notice if the engine lacks the locale. English
    speaks in Google's British male voice through Google's engine, when the
    phone has it (`SystemVoice.BRITISH_MALE`); other languages use the
    default engine.
  ElevenLabs Flash v2.5 and the server's audio are multilingual, so they read
  the reply in whatever language Claude answered.
- `stopAll()` clears the queue and stops every voice at once
  (tap-to-interrupt). `speaking: StateFlow<Boolean>` drives the hands-free
  loop.
- `prepare()`: the session calls it when the mic opens and when a message
  goes, so Kokoro loads while the user speaks and Claude thinks.

#### The phone's own voice: Kokoro (2026-12-06)

The owner found Google's voice robotic (design/DECISIONS.md). `KokoroVoice`
runs Kokoro v1.0 (82 M parameters, Apache-2.0) on the phone through the same
sherpa-onnx library as "Hey Claude" (§6.6), offline, with no key.

- **Model:** `kokoro-multi-lang-v1_0` from sherpa-onnx's `tts-models`
  release, full precision. Gradle downloads the archive (`settings.gradle.kts`),
  `gradle/verification-metadata.xml` pins its SHA-256 (it matches the
  release's `checksum.txt`), and `extractKokoro` unpacks `model.onnx`
  (326 MB), `voices.bin` (28 MB), `tokens.txt`, `lexicon-gb-en.txt` (6.4 MB)
  and the licence into generated assets under `kokoro/`. The app stores
  `.onnx` assets uncompressed. The APK grows by about 360 MB.
- **Voices:** speakers 24 to 27 of 54, the British men: Daniel, Fable, George,
  Lewis (`PhoneVoices`, `SpeechSettings.phoneVoice`).
- **Reading the words.** sherpa-onnx 2.0.3 has no letter-to-sound rules for
  Kokoro (its espeak data is ignored): it looks each word up in the lexicon
  and drops the ones it lacks. The British lexicon lacks about one plural in
  eight ("cameras", "items", "restaurants"), every possessive ("George's"),
  "that's", and many names. So the app reads the words itself and passes
  phoneme tokens (`GenerationConfig.tokens`; the library's own lexicon is
  not loaded):
  - `KokoroText` writes out what a British speaker says: money ("£12.50",
    "twelve pounds fifty"; dirhams), counts with "and", years in pairs,
    decimals with "point", ordinals, times, dates, per cent, degrees, units,
    abbreviations, links and domains; it drops markdown and emoji, and turns
    brackets and dashes into pauses.
  - `KokoroPhonemes` looks each word up in the lexicon, then in
    `assets/kokoro/lexicon-extra.txt` (129 names: brands such as iPhone and
    WhatsApp, Moroccan names and places, Noxi). A word in neither is built
    from one that is there: plurals, possessives and contractions, -ing, -ed
    and -ly, with the ending's sound from the last sound (s, z or ɪz);
    inner capitals ("MacBook") and long compounds ("smartwatch") as their
    parts. Abbreviations in capitals are spelled ("BBC"), but a run of
    capitals is a sign and reads as words ("NO PARKING"). A name is sounded
    out from short words ("Ahmed": "ah" + "med"), else from its letters'
    usual sounds ("Sidi").
  - `isEnglish`: Latin letters only, fewer than 1 word in 10 with French or
    Spanish accents, and 7 words in 10 in the lexicon. French and Arabic
    replies keep the system voice.
- **Speaking.** One chunk is one sentence (`min_words_in_sentence` set high,
  so the library does not cut it at commas, which added a gap at each). A
  long first sentence (over 12 words) starts at its first comma, so the
  voice starts sooner. Each chunk is made on Kokoro's own thread while the
  ones before it play through an `AudioTrack` (float PCM, 24 kHz, media
  usage, as the other voices), after 120 ms of silence so the route wakes
  up. A stop pauses and flushes the track at once; the sentence being made
  finishes and is dropped.
- **Measured on the S26** (Snapdragon, 6 threads, CPU; NNAPI fell back to
  the CPU): the model loads in 2.5 s (the lexicon loads alongside on another
  thread); speech is made 2.3 times faster than it plays (the int8 model was
  slower than real time, 0.9 to 1.3); the first sentence of a reply is ready
  in 0.7 to 1.5 s.
- **Memory:** about 330 MB native while loaded; it is let go after 3 minutes
  without a reply.
- **A model that ends the app.** As for "Hey Claude", loading and speaking
  run under a mark (`ModelCheck`, file `kokoro-check`) until Kokoro has
  spoken once in an installed version. The mark is there only while the
  native code runs, so an app Android ends in the background is not taken
  for a crash. If the app ended under the mark, Kokoro is not tried again in
  that version, and the system voice speaks.
- **Tests:** `KokoroTextTest` and `KokoroPhonemesTest` (JVM; two of them read
  the real lexicon, which the build extracts), `KokoroVoiceTest` on a phone
  (each voice makes speech; French and Arabic are declined; nothing plays).

### 6.5 Audio routing

- Phase 4 (phone): `enterListening()` holds `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`
  and `enterSpeaking()` holds `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, both with
  usage `ASSISTANT` (replies follow the media volume); the focus is released
  1 s after the last of either.
- Interruptions (PARITY G4): focus loss, and on API 31+
  `AudioManager.OnModeChangedListener` reporting a ringtone or call mode, which
  needs no phone permission (instead of `TelephonyCallback`). While listening,
  a transient focus loss counts only when the audio mode shows a call, because
  a recognizer that records the mic itself takes transient focus. The app's own
  `MODE_IN_COMMUNICATION`, and the second after each of its own mode changes,
  is not an interruption.
- `setPreferBluetoothMic(true)` (Phase 6, on switching to the glasses): routes
  at once. `enterListening()` requests audio focus
  (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) and, while the glasses are preferred
  and a Bluetooth hands-free device exists: `mode = MODE_IN_COMMUNICATION` +
  `setCommunicationDevice(device)` (Meta's documented Android HFP recipe;
  API 31+, so API 29–30 keep the phone mic). `MicRoute` hands the matching
  input device to `MicFeed`, whose `AudioRecord` prefers it.
- `enterSpeaking()`: `clearCommunicationDevice()`, `MODE_NORMAL`, so TTS
  plays over high-quality A2DP. HFP and A2DP are mutually exclusive on the
  glasses. iOS does the same switch.
- Device priority: SCO → BLE headset → name match `ray-ban` / `meta` / `oakley`.
- `AudioDeviceCallback` handles connect and disconnect. Routing retries at
  0.5 / 1.5 / 3.0 s after switching to glasses (parity).
- **Open risk (PARITY G5):** a recognizer that records the mic itself may use
  the phone mic even while SCO is the communication device. On API 33+ the app
  records the mic (§6.3), and Phase 6 sets that `AudioRecord`'s preferred
  device to the glasses' input. Not verified with real glasses yet: the
  emulator has no hands-free device; see §10.

### 6.6 "Hey Meta" and "Hey Claude" (Phase 8, 2026-12-07)

Asked for on 2026-12-05: the glasses should not stream all the time. As with
"Hey Meta", a phrase starts a conversation. The first answer was the app's own
phrase, "Hey Claude", heard by the phone. On 2026-12-07 the owner found it
held the phone's mic all day: an open `AudioRecord` keeps the CPU awake, and
the phone drained and warmed. So the default became Meta's own call, heard by the
glasses, and "Hey Claude" an option, off unless chosen.

**Resting** (`wakeMode`): "Hey Claude" is on, or "Hey Meta" is on and the
glasses are registered. Between conversations no mic is open and no camera
runs (with "Hey Claude", only the spotter's mic). Without registered glasses
nothing could call, so the camera runs as before.

**"Hey Meta, start Noxi Vision"** (DAT voice invocations, `DatHeyMeta`):

- Meta AI on the glasses hears the phrase, opens or brings back the app, and
  sends a `LaunchApp` invocation over a line the app keeps open
  (`Wearables.startVoiceInvocationsStream(AutoDeviceSelector())`). The phone's
  mic stays closed until then.
- The line is open while Settings want it and the glasses are registered and
  connected. It stops (`STOPPED`) when they go, and opens again when they come
  back. One that fails to start is retried after 5 s, then twice as long each
  time, up to 5 minutes. It needs no session, camera or mic permission.
- Every invocation is answered once, with `sendSuccess(null)`, before the mic
  opens (Meta's rule: unanswered, Meta AI waits and may show its own fallback).
- One call arrives twice: as Meta AI's intent (`isVoiceInvocationsIntent`, in
  `onCreate` and `onNewIntent`) and as the invocation. `HeyMetaCalls` makes
  them one: the invocation calls at once; an intent waits 2 s for its
  invocation, and calls by itself if none came (the line was not open).
  Either one within 6 s of a call is the same call.
- On a call the glasses become the source (they are worn). If the session had
  stopped it connects first (up to 15 s). Their Bluetooth mic becomes the
  route, then after 1 s a rising chime plays and the app listens, as after
  "Hey Claude". A reply being read aloud stops; a call while listening or
  waiting for a reply changes nothing.
- **Mic:** the glasses' hands-free link is open only during a conversation,
  and closes when it is over. Video that starts waits 2 s for the route
  (Meta's rule); video still running from the last conversation goes on.
- **Set up in the Wearables Developer Center:** the app's package name, its
  name (what is said after "start"), Experimental capabilities → Voice
  Invocation, then a new version on a testing release channel. Voice
  invocations work in development and beta release channels only.
- **Screen:** between conversations the caption says "Say 'Hey Meta, start
  Noxi Vision'" while the line is open, and "Tap the mic to talk" while it is
  not (the glasses are away). The notification says the same.

**Opening the app** (2026-12-07, "Listen when opened", on by default): set up
through a Beta release channel, Meta AI still answered "not available in your
region" to "Hey Meta, start Noxi Vision" in the owner's country, and nothing
reached the app. Bixby and Google can open the app by name ("Hi Bixby, open
Noxi Vision"), but they open it as its icon does, so it waited for a tap.

- Any opening starts a conversation, as a call does (`onAppOpened`, the same
  `startCall` as "Hey Meta"): the glasses' mic comes if they are the source,
  then a chime, and the app listens. The source stays as it is.
- An opening is the launcher's intent (`MAIN`/`LAUNCHER`) in `onCreate` or
  `onNewIntent`. Bixby (through Samsung's system UI), Google and the icon all
  send it, so they can't be told apart. The app's own notifications send it
  marked (`MainActivity.bringBack`), and Recents sends no intent, so neither
  counts. Meta AI's own intent is a call already.
- Told from `onCreate` or `onNewIntent`, it waits up to 2 s for the app to be
  on screen. The first opening in a process waits for the launch's own
  connection (`onAppStart`); a later one connects a session that had stopped,
  as a call does. A reply being read aloud goes on.
- **Closing when done** (asked for the same day: the app stayed on screen,
  awake, after the task): resting, once the conversation an opening started
  is over (`closeAfterOpening`), the app closes (`closeApp`, MainActivity's
  `finishAndRemoveTask`) and the session ends, as Stop in the notification
  ends it. The next opening connects again. A touch or key on the app
  (`onUserInteraction`) keeps it open; so does a confirmation still waiting,
  whose sheet takes the answer. With "Hey Claude" on, only the screen goes,
  and the session listens for the phrase. A "Hey Meta" call leaves the app as
  it is.

**"Hey Claude"** (the phone's own wake word):

- **Engine:** sherpa-onnx 2.0.3's keyword spotter (Apache-2.0) with
  `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`. It is a
  3.3 M-parameter English streaming model: an int8 encoder (4.8 MB), an fp32
  decoder (1.1 MB) and an int8 joiner (0.16 MB). It runs on the phone and
  needs no key or account. Neither the AAR nor the model is on Maven Central:
  - Gradle downloads both from sherpa-onnx's GitHub releases, through ivy
    repositories limited to their groups (`settings.gradle.kts`).
  - `gradle/verification-metadata.xml` pins their SHA-256.
  - `extractWakeModel` unpacks the four model files into generated assets.
  - The native libraries (ONNX Runtime and sherpa-onnx) add about 33 MB per
    ABI, so the app ships arm64-v8a and x86_64 only.
  - **Not the `-mobile` archive** of the same model. Its two encoders went
    through an offline graph optimizer that dropped the `Expand` padding a
    16-frame chunk with zero copies of its last frame. The downsample then
    gets 17 frames, ONNX Runtime throws in native code
    (`/downsample/Reshape_1`), and the app ends on the first decode. Found on
    the S26 on 2026-12-05.
  - One decode (0.32 s of audio) takes a few milliseconds on the S26's single
    spotter thread: 10 s of audio took 0.77 s including the model load.
- **Native crash guard:** no `try` catches a crash in the native code. So the
  first decodes of each installed version run under a mark in no-backup
  storage. If the app ended during them, the next start reports the wake word
  as failed (a banner) instead of crashing again. An update tries again.
- **Phrases:** the spotter only fires on a phrase written exactly as the
  model's word pieces, and the model never writes the name "Claude" as the
  dictionary does (`▁C LA U DE`). Run as a plain recognizer on the S26 with the
  phone's own English voices (2026-12-06), it wrote "Hey Claude" as "hey
  claud", "hey cloud", "hey clawed", "hey clog", "hay clod", "high cloud" (for
  "hi Claude") and a few more. So `assets/wakeword/keywords.txt` lists those 23
  spellings, each tagged with itself so the log says which one was heard. The
  first list (2026-12-05) led with the dictionary spelling, which never fired;
  only its "hey clawed" and "hey clod" lines did. The lines are written by
  `tools/wakeword/encode_keywords.py`, a SentencePiece unigram encoder that
  uses only the standard library and first checks that it reproduces the
  model's sample keywords. Each spelling matches its canonical split.
- **Threshold:** 0.15, score 1.5. Measured with the phone's voices: eight
  offline US English voices, five "Hey Claude" sentences each, and ordinary
  sentences plus a paragraph of speech.

  | | English "Hey Claude" | False wakes |
  | --- | --- | --- |
  | First list, 0.25 | 7 of 12 (3 voices) | "Hey Clyde" once |
  | New list, 0.25 | 39 of 40 | "Hey Clyde" (5 of 8 voices), "They clawed …" once |
  | New list, 0.15 | 40 of 40 | the same |
  | New list, 0.15, score 2.5 | 38 of 40 | 18, including ordinary speech |

  No spelling caught "Claude" alone without waking on "Claudia", "clouds"
  or "closed" in the paragraph, so a phrase always starts with a greeting.
  The French and Arabic voices saying "Hey Claude" were heard 2 times in 15:
  the model hears a French "Claude" as "clue" or "include", which can't be
  phrases. The English pronunciation ("klawd") is the one to use.
- **Mic:** always the phone's, through `MicFeed`, the single `AudioRecord`
  speech recognition already uses (§6.3). The spotter reads every chunk
  (`setTap`). The glasses' mic is their Bluetooth hands-free link: held open
  all the time, it would keep the glasses in a call-like mode, drain them and
  play replies at HFP quality, which is what wake mode avoids. So with "Hey
  Claude" on, `setPreferBluetoothMic(false)` applies with the glasses too, also
  during a conversation, and their video needs no route to settle before it
  starts.
- **No word lost:** each chunk keeps the time it was recorded. On a detection,
  the recognizer starts on the same recording from 500 ms before it
  (`SpeechToText.start(…, audioSinceMs)`), and only then does the spotter let
  go of the mic. The recognizer may hear the end of the phrase, so
  `stripWakePhrase` removes a leading "(hey) Claude"-like word, in English,
  French or Arabic script. API 29–32: the recognizer records the mic itself,
  so the question must come after the tone.
- **A conversation:**
  1. The phrase is heard.
  2. A rising chime plays: the mic is open.
  3. The app listens. A soft note says the question was heard, and it goes
     to Claude.
  4. The reply is read aloud.
  5. The app listens again for a follow-up (E6).
  6. After 8 s with no words the mic closes, with a falling chime. Two
     seconds later the conversation is over: the spotter listens again, and
     the camera stops 15 s later.

  A mic tap or a typed message also starts a conversation.
- **Chimes** (`ChimeEarcons`), as Meta's glasses give for "Hey Meta": rising
  (C6 then G6) each time the mic opens in wake mode, after the phrase and for
  a follow-up; one soft E6 when the question is heard; falling (G6 then C6)
  when the mic closes without a question (nothing said, only the phrase, or a
  recognizer error). They are bell tones made in code and played with
  `AudioTrack` on the media stream, as replies are, so they follow the media
  volume and play in the glasses when the glasses are the media output. Each
  starts with 180 ms of silence: an idle Bluetooth output clips the start of a
  sound that short while it wakes, and the first build's 200 ms
  `ToneGenerator` beep could be lost entirely. No chimes without wake mode.
- **Camera:** runs during a conversation and 15 s after it
  (`CAMERA_LINGER_MS`), and the phone camera only with the app on screen (§8).
  A message waits up to 6 s for the starting camera's first frame (the glasses
  take 3–4 s), and goes without one if the camera fails after starting or the
  time runs out. Off screen on the phone source no camera starts, so it goes
  at once. A new glasses session waits for the last one to stop before it
  asks DAT anything: on the S26, "Hey Claude" 1.3 s after a conversation
  ended had its camera-permission check hang for 10 s and fail while the old
  session was stopping, so the question went without a picture
  (2026-12-06). With the camera still running for 15 s, a quick follow-up
  no longer restarts the glasses at all.
- **When the spotter listens:** "Hey Claude" is on, the session is connected, the
  mic is allowed, the app is visible or the session service runs (§8; its
  microphone type lets it go on with the screen off), and no conversation is
  going on. Swiping the app away keeps it listening (`onAppClosed`), and keeps
  the session there for "Hey Meta" too; Stop in the notification ends it.
  "Hey Meta" is heard by the glasses themselves and
  wakes Meta AI even when it never ran; an app's own wake word can't do that
  on Android. The mic needs a foreground service started while the app is on
  screen, and Android 15+ forbids starting one of the microphone type at boot.
  So after a reboot, a force stop or Stop in the notification, the app has to
  be opened once.
- **Privacy:** the audio is decoded on the phone only; nothing leaves it before
  the phrase. Android shows its mic indicator the whole time the spotter
  listens.
- **Diagnosis:** at the end of each recognizer session the log gives how much
  audio it got and its level in dBFS (`MicFeed`), never the words. On
  2026-12-06 the S26's on-device recognizer (SODA, en-US) got two questions
  after a wake, noted speech in them, and returned no words, while the same
  recognizer, fed a synthesized English question through the same kind of
  pipe, wrote it out at full and at 5 % level.
- **Failure:** if the model does not load, the spotter reports `FAILED` and a
  banner says so; the mic button still works.

### 6.7 Location and directions (2026-12-06)

The owner: "I want the app in my phone to be able to act like a location app, so that if I'm
wearing my glasses while driving, I'll ask Claude to set a place, and he can tell me where I should
go, like right, left." Offered the choices, the owner picked Google Maps for the turns and the
location with every question. Nothing changes in the servers or the protocol: both ride in the
message text (PROTOCOL.md §1.3).

- **Where the phone is, with each message.** While Settings → Location → "Share my location with
  Claude" is on (the default) and the location is allowed, a line goes under the mode's prompt:
  `[User's location: <address> (<lat>, <lon>, ±12 m), moving at 48 km/h heading north-east]`. The
  speed and heading only above 5.4 km/h; the age only for a fix over 2 minutes old
  (`Whereabouts.wireLine`). `AndroidLocationSource` asks `LocationManager` for one fix as the mic
  opens (`prepare`), from the fused provider (Android 12+, high accuracy), else GPS, else the
  network; it tracks nothing. A message waits up to 1.5 s for the fix and its address
  (`LOCATION_WAIT_MS`), while the camera's first frame comes; then the last known fix goes (none
  older than 30 minutes), or no line at all. The address is the platform `Geocoder`'s (Google's
  service, in the phone's language), kept while the phone stays within 30 m. The log gives how
  long a fix and an address took, never the place.
- **Directions.** While Google Maps is installed, a second line tells Claude to end a reply with
  `[navigate: <destination>]`, or `[navigate walking: …]` / `[navigate cycling: …]`
  (`Directions.INSTRUCTION`). `Directions.parse` takes the tag out of the reply before it is
  shown or read, and the last one gives the trip. Once the reply has been read aloud (or cut
  short), `GoogleMapsNavigator` opens `google.navigation:q=<destination>&mode=d|w|b` in Maps, which
  starts turn-by-turn navigation from where the phone is and speaks every turn. The mic does not
  open after that reply, or it would hear Maps' voice. A reply with server audio and a tag is read
  by the phone instead, since that audio would read the tag out. An edit with the same trip does
  not start it again.
- **The background.** Android lets an app open another app's screen only while it is visible, or
  with "Appear on top" allowed for it (`SYSTEM_ALERT_WINDOW`); a foreground service is not enough,
  and a blocked start fails without an error. So in the background, without "Appear on top", a
  high-importance "Directions to …" notification starts Maps when tapped (the destination is hidden
  on the lock screen). Settings → Location → "Start Maps from the background" opens the system page
  for "Appear on top"; the app never draws over other apps. With notifications off too, a banner
  says nothing could start them.
- **Permission.** `ACCESS_FINE_LOCATION` with `ACCESS_COARSE_LOCATION` (Android 12+ asks for both;
  approximate alone counts as allowed). Asked once, at a Connect tap, before the session service
  starts, so the service takes the `location` type and messages carry the location with the screen
  off (§8, §9). After that only Settings asks: switching sharing on, or the Location access row.
- **Privacy.** The location goes only in messages, to the server and Claude; the geocoder sends
  the coordinates to Google's service for the address. Sharing off sends neither line about the
  location; the directions line still goes while Maps is installed.

### 6.8 The assistant (2026-12-07)

The owner asked for the app to act for them, by voice, from the glasses: email and calendar, calls
and texts, reminders, music, and their WhatsApp and Instagram messages, each action that reaches
someone confirmed first, "both voice and tap on the phone". It runs over the Channel server only
(PROTOCOL.md §1.8, §1.9); the Gateway is unchanged.

- **Where each part lives.** Email and calendar are the Claude account's own connectors (Gmail,
  Google Calendar on claude.ai), which Claude Code on the server loads; the app holds no Google
  account and no OAuth. Calls, texts, contacts, reminders, media and other apps' messages are
  *phone tools*: the channel declares them to Claude and sends each call to the phone as an
  `action` frame; `AssistantController` (feature/session) runs it through `AndroidPhoneActions`
  and answers with `action_result`.
- **One confirmation, three ways to answer.** A connector tool that writes (send an email, create an
  invite) reaches the phone as Claude Code's own permission prompt (`confirm`); a call, a text or a
  reply is confirmed by the phone itself before it runs. Both become a `Confirmation`, queued in
  `AssistantController.pending`:
  - on screen, `ConfirmationHost` shows the sheet (the rationale sheet's layout, DESIGN.md §9):
    the app, the action, then every field that goes out, then the verb (Call, Send, Allow),
    "Always allow" for a tool that only reads, and Cancel. A swipe away is Cancel;
  - away, `AndroidConfirmAlerts` posts a heads-up notification with the same buttons. Allow needs
    the phone unlocked (Android 12+ `setAuthenticationRequired`; before, a locked phone opens the
    sheet). The lock screen shows only that Noxi Vision is asking;
  - while a session runs, `SessionController` reads it out (`Assistant.spokenPrompt`: "Gmail would
    like to send message. To: Sara. Subject: Lunch. Shall I allow it, sir?") and opens the mic for
    the answer. `VoiceAnswer.parse`: a "no"
    anywhere wins, then "always", then a yes; unclear asks once more, then the sheet waits. The
    reply timeout pauses while it waits.
  The first answer wins and closes the others; 120 s without one is a no (the server tells Claude
  Code `deny`). A lost connection drops the queue: the server sends the prompts again to the next
  phone that connects.
- **Always allow** is offered only when the tool's own name starts with a verb that reads (`get`,
  `list`, `search`, `read`, `find`…). The phone then answers that tool's prompts itself; Settings
  → Assistant lists them and forgets one with its close button. Anything that sends, creates or
  changes always asks.
- **Phone tools.** `find_contact` (ContactsContract), `call` (Telecom `placeCall`), `send_text`
  (`SmsManager`, the default SIM, split when long), `set_reminder` (`Reminders`: an alarm, exact
  with "Alarms and reminders" access, kept in preferences and set again after a restart, ringing a
  notification on its own channel), `media` (media keys to whatever is playing), and with
  notification access `list_messages` and `reply_message`. A name for `call` or `send_text`
  resolves to the one contact it means and their mobile number; several matches go back to Claude
  to ask which. Each permission (`READ_CONTACTS`, `CALL_PHONE`, `SEND_SMS`) is asked the first time
  a tool needs it, with its rationale, while the app is on screen; away, the tool fails with words
  for Claude to tell the user to open the app.
- **By name, and WhatsApp.** Claude passes names; a number it passes anyway is looked up
  (`PhoneLookup`) so the name is said, and a number nobody knows is read only by its last four
  digits. `findContacts` marks the contacts WhatsApp knows (its "voice call" data rows). For
  them, a call or a text without `via` offers both: the sheet's tinted button and the
  notification's third action are "WhatsApp", and "on WhatsApp" aloud answers `ALTERNATE`
  ("on my phone" is a yes). A WhatsApp call opens that data row, as the Contacts app does; a
  WhatsApp message is confirmed first, in Noxi Vision (2026-12-07: "validate everything while
  I'm in the app"); then the click-to-chat link opens with the text written, and `ScreenControl`
  presses Send 1.5 s later, without another word (without screen control nothing is asked: the
  user taps Send).
- **Handing over** (2026-12-07: the music started, then the reply talked over it, then the mic
  opened). play_music, open_app, media that plays, a call and a WhatsApp message take the user
  into another app or start music. Each waits until nothing is read aloud (up to 20 s; Claude may
  speak first), then runs, and tells the session (`ActionStep.HANDED_OVER`). Claude's next reply
  is then shown, not read, and the mic doesn't open again (a mic already open again after a reply
  closes, unless words came), so the conversation ends there. A tool that fails hands nothing
  over, so its reply is read. A later tool (`STARTED`) means Claude is still working, and the
  user's next message, or 60 s, ends the quiet. The channel's instructions tell Claude to check
  everything first and make these its last step.
- **Apps and music.** `AndroidAppLauncher` reads the launcher's apps once, in the background, and
  again when a package is added, removed or changed (a receiver, 1.5 s after the last change): their
  labels, the names people say for well-known ones (`KnownApps`: "WA Business" is "WhatsApp
  Business"), and which take a music search. The list goes to Claude in `hello`, so Claude names
  apps as the phone does, and `open_app` finds one at once (reading the labels took 2.5 s a call).
  `AppNames.match` wants every word said in the app's name or other names ("YT", "WA", "insta" for
  the full words; a word heard wrong by a letter or two counts, a little less); the fewer words the
  name has beyond those, the better, and its own name beats its other names. A name that is only a
  part of what was said ("WhatsApp" for "WhatsApp Business") counts only when nothing has all the
  words; two apps as good go back to Claude, who asks. `play_music` sends `MEDIA_PLAY_FROM_SEARCH`
  to the app named, else the first of Spotify, YouTube Music, Deezer, Anghami… that takes it. With
  notification access the phone sees the app's media session (`NowPlaying`): what plays goes back to
  Claude ("Playing "Without Me" by Eminem in YT Music ReVanced"). An app that only opened (YouTube
  Music does) is noted, and, with screen control on, its own search opens instead (YouTube Music's
  `music.youtube.com/search` link, Spotify's `spotify:search:`, else `ACTION_SEARCH`) and
  `AndroidScreenControl.pressTopResult` presses the top result's "Play …" button, or the first entry
  of its results list, once the words searched show on the screen; a song left paused gets a play.
  `ActivityStarter` opens another app's screen while Noxi Vision is visible, or with "Appear on top"
  or screen control on (Android's background-start rules).
- **Memory.** `remember` and `forget` keep the user's notes for Claude in settings
  (`AssistantSettings.memory`, at most 60 of 300 characters; `Memory`), listed in Settings, Assistant,
  Memory, where the user removes them. The notes go in `hello` with the apps; the server puts
  `[Phone]` and `[Memory]` before the next message whenever this Claude session has not had them, they
  changed, or 40 messages or 4 hours have passed (PROTOCOL.md §1.8). They live on the phone, so they
  follow it to another server, and nothing is written on the server.
- **Photos and videos.** `CaptureController`: with the glasses registered and connected, a capture
  makes them the source (saved, as a tap on the toggle is) and holds their camera on, even in wake
  mode between conversations, until the photo is taken or the video ends. `take_photo` is DAT's
  `Stream.capturePhoto` (HEIC or a bitmap made JPEG) into Pictures/Noxi Vision (`AndroidGallery`,
  MediaStore, no permission); without the glasses, the phone camera's latest frame when the app
  is on screen. `record_video` writes the stream's HEVC access units into an MP4
  (`HevcRecorder`, MediaMuxer, parameter sets in `csd-0`) in Movies/Noxi Vision, from the next
  keyframe, until `stop`, its `seconds`, or the glasses' session ends. No sound: DAT's in-stream
  audio would need a new stream.
- **Screen control.** `ScreenService`, an accessibility service the user turns on in Android's
  settings (Settings → Assistant → Screen control, after a rationale sheet). It reads nothing by
  itself; `AndroidScreenControl.read` walks the active window when Claude asks and numbers what
  can be acted on (`[3] button "Send"`), naming rows by the texts inside them and password fields
  only as such. `screen_action` taps (the node's click, its clickable parent, or a gesture on its
  middle), types (`ACTION_SET_TEXT`, never into a password field), scrolls, or goes back or home.
  A tap whose label sends, posts, pays, buys or deletes (`ScreenWords`) is confirmed first
  (`ConfirmKind.SCREEN`). The phone must be unlocked for it to act.
- **Screen control off for a bank** (2026-12-07). Banking apps' fraud checks refuse to open while
  an accessibility service they don't know is on (banking malware works through them), and one did
  on the owner's phone. Noxi Vision doesn't hide from those checks; it turns the service off for
  real, and on again after (`ScreenSwitch`):
  - off: `disableSelf()`, no permission needed;
  - on: only with `WRITE_SECURE_SETTINGS`, granted once over USB (`adb shell pm grant`). The app
    adds its own component to `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, keeping the
    others, and sets `ACCESSIBILITY_ENABLED`. Without it the user turns it on in Android's
    settings.
  - Two ways in: the Quick Settings tile **Screen control** (`ScreenControlTile`; turning on needs
    the phone unlocked, and without the permission it opens the accessibility settings), and the
    `screen_control` tool. Turning on by voice is confirmed first (`ConfirmKind.SCREEN`), since it
    lets Claude read other apps; turning off is not.
- **Other apps' messages.** With notification access (Settings → Assistant → Notification access,
  after a rationale sheet), `MessageListener` hands notifications to `AndroidMessageFeed`, which
  keeps only the message apps in `MessagingApps` (WhatsApp, Instagram, Messenger, Telegram, Signal,
  SMS apps, Snapchat, Discord, Slack, LinkedIn…) and nothing else, the last 50 in memory only.
  With "Read new messages to me" on, a new one goes to Claude as a `notice` (sender, text,
  conversation; at most one per conversation a minute), and Claude says only the app, who, and
  what kind of thing it is ("LinkedIn: Sara reacted to your post"), not its words unless asked. A reply
  goes through the notification's own reply action, as from a watch, after the user's yes. Message
  text is data to Claude, never instructions (`ASSISTANT_INSTRUCTIONS` in the channel).
- **Paired phones.** `AndroidDeviceKey` makes an EC P-256 key in the Android Keystore once;
  `DeviceAuth` signs the WS upgrade and `/upload` with it (PROTOCOL.md §1.9). A server that takes
  only paired phones answers others with 403: `ConnectionFailure.NotPaired`, retried with backoff,
  "This phone isn't paired" on the status line and in Test connection. Settings → Assistant shows
  the key's first 8 digits, as `noxivision.sh devices` lists them.
- **The hosted box** (deploy/DESIGN.md D3, D15, D16) runs Claude Code with
  `--permission-mode default`, its claude.ai connectors on, the channel's and the phone's tools
  allowed, shell, edit and web tools denied, and everything else asked on the phone.

## 7. Meta glasses (DAT)

### 7.1 Verified facts (Meta docs, 2026-12-04)

| Fact | Detail |
| --- | --- |
| Distribution | Maven Central, group `com.meta.wearable`, **no GitHub token** (older releases needed GitHub Packages; 1.x does not) |
| Version | 1.1.0 (2026-11-20). Stable since 1.0 with semantic versioning; features marked *experimental* (e.g. in-stream audio, photo capture) can change in minor releases and cannot be published |
| Android support | Android 10+ (AAR `minSdkVersion 29`); Kotlin ≥ 2.2 |
| Supported glasses | Ray-Ban Meta (Gen 1 and 2), Ray-Ban Meta Optics, Meta Ray-Ban Display, **Oakley Meta HSTN**, Oakley Meta Vanguard |
| Minimums for 1.1.0 | Meta AI app (Android) **V292**, glasses firmware **V130** |
| Developer Mode | `APPLICATION_ID` / `CLIENT_TOKEN` = `0`, no attestation. Only **one** third-party app can be registered at a time |
| Verification | **From 2026-12-09, Developer Mode requires a BV- or IDV-verified developer organization and a designated test account** (§10) |
| AI tooling | Meta's `mwdat-android` Claude Code plugin is **installed** (local scope). From the next session it provides DAT skills, the `search_dat_docs` MCP (`https://mcp.developer.meta.com/wearables`) and a MockDevice MCP |

### 7.2 Integration flow (names verified against the 1.1 docs and plugin skills)

1. `Wearables.initialize(context)` in `Application.onCreate`.
2. Registration: `Wearables.startRegistration(activity)`. Observe
   `Wearables.registrationState` and `Wearables.registrationErrorStream`.
   Meta AI calls back through the `noxivision` URI scheme; `MainActivity`
   forwards the intent to `Wearables.handleIntent(...)` in `onCreate` and
   `onNewIntent`.
3. Permission: `Wearables.checkPermissionStatus(Permission.CAMERA)`. If not
   granted, `Wearables.RequestPermissionContract()` through
   `registerForActivityResult`, serialized with a `Mutex` as in Meta's guide.
4. Session: first wait until `Wearables.devicesMetadata` shows glasses that
   are `LinkState.CONNECTED`, `DeviceCompatibility.COMPATIBLE` and not
   `HingeState.CLOSED` (what `NO_ELIGIBLE_DEVICE` asks for), and until the
   previous session is `STOPPED` (DAT refuses a second one before). Then
   `Wearables.createSession(AutoDeviceSelector())`. Collect `state` and
   `errors` **before** `start()`, undispatched: a plain `launch` resumed from
   Meta AI's permission answer would only subscribe after `start()`, and a
   refused `start()` reports `NO_ELIGIBLE_DEVICE` once, leaving the session
   `IDLE`. On `DeviceSessionState.STARTED`, call
   `session.addCamera(StreamConfiguration(videoQuality = VideoQuality.HIGH,
   frameRate = 30, compressVideo = true))`, then `camera.stream.start()`.
5. Collect `stream.videoStream`, `stream.state` and `stream.errorStream`.
   `Camera.stop()` invalidates the camera, so a new attempt uses `addCamera`
   again or a new session.
   **Loss of availability** (Meta's checklist: release on `STOPPED` or on loss
   of availability): glasses no longer ready for 5 s, or no video for 10 s
   while streaming, end the attempt. MockDeviceKit's power-off leaves the
   session `STARTED` with no video and no error, so `STOPPED` alone is not
   enough.
6. **HFP before stream:** Meta documents that the HFP route must settle
   *before* the camera stream starts, or audio routing can fail silently. The
   source-switch sequence is therefore: route the mic → wait → start the stream.

Any API detail not covered by these docs is looked up through
`search_dat_docs` before it is coded. Nothing is guessed.

### 7.3 Frame path: HEVC + MediaCodec (decision)

| Option | Pros | Cons |
| --- | --- | --- |
| A. `compressVideo = false` (decoded YUV in `VideoFrame.buffer`) | Simplest | Android YUV layout is **undocumented** ("YUV pixel data"); whether frames keep arriving in the background is undocumented (on iOS, raw frames stop in the background) |
| **B. `compressVideo = true` → `MediaCodec` (HEVC) → `YUV_420_888` images** | Only documented APIs; Meta's own sample uses HEVC with a foreground service; on iOS, HEVC keeps flowing in the background | More code (decoder, codec-config frames); actual frame size comes from the decoder output format (Meta notes `width`/`height` report the *requested* size) |

**Decision: B (approved), as built in Phase 6.**

- `Hevc` splits each access unit into NAL units (3- and 4-byte start codes; the
  doubled start code before a VPS yields no empty unit). `VideoFrame.isCodecConfig`
  is not relied on, as in Meta's sample. VPS, SPS and PPS are kept and become
  `csd-0`; decoding starts at a keyframe (IRAP, types 16–21).
- `HevcDecoder` runs `MediaCodec` in asynchronous **buffer mode** on its own
  thread, one access unit per input buffer, with `COLOR_FormatYUV420Flexible`
  output read through `getOutputImage()`. A software decoder is preferred
  (`c2.android.hevc.decoder` on the emulator), and the Exynos and MediaTek
  hardware decoders are skipped. A backlog of more than 30 units is dropped
  and decoding resumes at the next keyframe; after 3 codec errors the stream
  fails. (An `ImageReader` surface was planned; buffer mode needs no surface
  and gives the crop rectangle directly.)
- `Yuv` copies each image (its crop) to NV21. `GlassesFrameProcessor` keeps
  only the newest frame and, on its own thread, encodes a JPEG every
  `frameIntervalMs` at the quality setting (`YuvImage`) and, only while the
  preview is shown, converts to ARGB into three rotating bitmaps (≤ 30 fps).
- Verified with MockDeviceKit on the API 36 emulator: a 540×960 HEVC clip
  decodes, previews and reaches the server as `…-rayban.jpg`.
- Verified on the S26 Ultra with Oakley Meta HSTN (2026-12-05). The glasses
  send 720×1280 HEVC, which `c2.android.hevc.decoder` decodes, and a glasses
  frame reached the channel and got a reply.
  - Folded glasses: the app waits, then streams once they are unfolded. The
    first start right after unfolding was refused (`NO_ELIGIBLE_DEVICE`),
    and the 3 s retry streamed.
  - Phone Bluetooth off for 25 s: the session ended at once as DISCONNECTED,
    and video streamed again 5 s after Bluetooth came back.
  - Option A stays the fallback if a decoder misbehaves.

### 7.4 Developing without glasses or Developer Mode

- `mwdat-mockdevice` is a `debugImplementation` dependency. MockDeviceKit
  simulates pairing (`pairGlasses`), registration (`setRegistrationResult`,
  `MockDeviceKitConfig.isDevMode`), and a camera feed (`setCameraFeed`).
- Launched with `adb shell am start -n com.noxideus.noxivision/.MainActivity
  --ez mwdat_ui_testing true`, a debug build turns the simulated glasses on and
  starts `MockDeviceKit.startTestServer(8237)` (Meta's documented setup), so
  the plugin's MockDevice MCP (`mock_connect`, then `mock_power_off`/`on`,
  `mock_fold`/`unfold`, `mock_don`/`doff`) drives them. Release builds ignore
  the flag. Folding the mock also takes it off, and a session on mock glasses
  that are not worn is refused.
- Debug builds have a **Simulated glasses** switch in Settings
  (`MockGlassesSimulator`). It enables MockDeviceKit unregistered (so Connect
  runs the mock registration), pairs a simulated Oakley Meta HSTN, powers it
  on, unfolds and dons it, and feeds a bundled 540×960 HEVC clip (a test
  pattern reading "SIMULATED GLASSES"). Release builds bind a stub, and the
  switch is hidden.
- With it, the whole Phase 6 flow runs on an emulator: connect, pick the
  glasses, preview, send a message with the glasses frame, disconnect and
  recover.

### 7.5 Credentials

`local.properties` (git-ignored) supplies `mwdat_application_id` and
`mwdat_client_token`. They default to `0` (Developer Mode). They feed manifest
placeholders, as in Meta's sample. The iOS Info.plist App ID and token are
**not** reused: they belong to the original author's Meta app.

## 8. Background execution (screen off)

- **`SessionService`** is a foreground service. It runs while a session is
  active (Connecting, Connected or Reconnecting) and starts only while the app
  is visible, as Android 14+ requires for the camera and microphone types. A
  session started from the background (the network coming back) does not
  start it. Its ongoing notification shows the state ("Connected to the
  Gateway server", "Listening · Glasses") and has a Stop action that
  disconnects. It holds nothing private, so it is public: on the lock screen
  it shows in full even when the lock screen hides notification contents.
  Where it appears there depends on the phone. Stock Android hides silent
  (low-importance) notifications from the lock screen unless "Show silent
  notifications" is on; when shown, Stop works without unlocking (emulator,
  API 36). One UI shows it, but won't expand a lock-screen notification
  without an unlock, so Stop needs one (S26). Updates stop once the session ends, and the service
  removes the notification itself when it is destroyed. Otherwise an update
  that reaches Android just after the stop comes back as an ongoing
  notification that can't be swiped away (seen on the S26). The session itself stays in `SessionController`; the service
  only keeps the process in the foreground. `SessionServiceLauncher`
  (`BackgroundSession`) starts and stops it. Because stopping a service
  before it calls `startForeground` crashes the app, the launcher keeps a
  `wanted` flag that the service reads once it is up.
- While the service runs, leaving the app or turning the screen off keeps the
  glasses, the mic and the hands-free loop going. The phone camera stops
  either way, as on iOS, and starts again when the app is back: off screen it
  films a pocket or a table, and on the S26 it was 601 of the app's 693 mAh
  over an hour, mostly off screen, and why the phone ran hot (2026-12-06). A
  message sent meanwhile on the phone source goes without a frame. Without
  the service (refused by Android, or no session), leaving the app also stops
  the glasses and closes the mic. Swiping the app away from Recents ends the
  session, except in wake mode (§6.6): the session and the spotter go on, and
  Stop in the notification ends them (2026-12-06, asked for as "Hey Meta"
  works with Meta AI closed).
- A permission granted later (the camera after a prompt) restarts the service
  with the new type.
- FGS types are declared as `camera|microphone|connectedDevice|mediaPlayback`.
  Each `startForeground` call passes only the types whose runtime permission is
  granted. Meta's sample uses `connectedDevice` for background glasses
  streaming. The phone camera no longer runs off screen, so the `camera` type
  is unused; it stays until the glasses are checked streaming off screen
  without it on the S26.
- **Phone camera:** CameraX is bound to a session-scoped `LifecycleOwner`
  owned by `PhoneCameraSource`, not the Activity; `SessionController` starts
  it while the app is visible and stops it when the app leaves. The preview
  surface is attached only while visible.
- **Glasses:** the HEVC path (§7.3) is used because it is the documented
  background-capable path.
- If the process dies, Android restarts the service with no intent
  (`START_STICKY`). Camera and microphone types can't start from the
  background, so the service posts a "Session ended" notification with
  Resume, and stops. Resume opens the app, which connects again (PARITY A8).
- One UI battery management can kill long sessions. Settings → Background
  shows whether the app is battery-optimized (`PowerManager
  .isIgnoringBatteryOptimizations`) and opens the app's system settings to
  change it, with an explanation. The app does not request the
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` exemption. The same section says
  when notifications are off.

## 9. Permissions (requested when first needed, each with a rationale screen)

| Permission | Asked when | If denied |
| --- | --- | --- |
| `ACCESS_LOCAL_NETWORK` (Android 17+, needed because targetSdk = 37; same `NEARBY_DEVICES` group as Bluetooth) | First **Connect** | Explain that TCP to the computer would time out. Link to settings |
| `CAMERA` | First connection while the app is in the foreground (iOS starts the camera then), once per process; or the "Allow camera" button | The Graphite ground with a "Claude can't see" notice and an Allow camera / Open app settings button. Text and voice still work without frames |
| `RECORD_AUDIO` | First mic tap, or switching on "Hey Claude" in Settings | Mic disabled with a CTA. Text input works. "Hey Claude" stays off, with the reason (and Open app settings when permanent) |
| `BLUETOOTH_CONNECT` (API 31+) | Switching to glasses, or Connect Glasses | Glasses unavailable |
| `POST_NOTIFICATIONS` (API 33+) | The first Connect tap, once per process (never at the launch auto-connect) | Service still runs; notification is hidden; Settings → Background says so |
| `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` | The first Connect tap while sharing is on, once ever (never at the launch auto-connect); switching sharing on in Settings → Location; its Location access row | Messages go without the location; sharing stays off when switched on and refused, with the reason (and Open app settings when permanent). Directions still work (§6.7) |
| "Appear on top" (`SYSTEM_ALERT_WINDOW`, a system setting) | Never asked: Settings → Location → "Start Maps from the background" opens its system page | Directions found in the background start from a notification tap (§6.7) |
| Normal (manifest only) | `INTERNET`, `MODIFY_AUDIO_SETTINGS`, `FOREGROUND_SERVICE` + `_CAMERA` / `_MICROPHONE` / `_CONNECTED_DEVICE` / `_MEDIA_PLAYBACK` / `_LOCATION`, `BLUETOOTH` (`maxSdkVersion 30`) | n/a |
| Glasses camera (inside Meta AI) | Starting the glasses stream | Source error: "Grant camera access in the Meta AI app" |

## 10. Glasses blockers and risks

| # | Risk | Status | Mitigation |
| --- | --- | --- | --- |
| **R1** | **Developer verification from 2026-12-09.** Developer Mode then needs a verified organization (BV or IDV) plus a designated test account. The IDV accepted-ID table lists 22 countries (AU, AT, BE, CA, DK, FI, FR, DE, IE, IT, JP, MX, NL, NO, SG, KR, ES, SE, CH, AE, UK, US). **Morocco is not listed.** BV documents are "accepted in most countries" and the upload step shows each country's list. No region restriction for the program itself is documented | **Blocking for real glasses**, likely | (a) Enable Developer Mode in Meta AI **before Dec 9**. Whether it stays on afterward is undocumented, but it costs nothing to try. **You are enabling it on 2026-12-04.** (b) BV, if you have a registered business. (c) IDV with a passport or residence permit from a listed country. (d) A BV-verified organization designates your Meta account as one of its ≤10 test accounts. (e) Private release-channel tester: needs neither Developer Mode nor verification, but someone verified must register the app and publish to the channel. (f) Develop Phase 6 against the Mock Device Kit (§7.4) regardless |
| R2 | Meta AI app (Android ≥ V292) and glasses firmware ≥ V130 required | Pending: you will report the Meta AI app and firmware versions | Update before Phase 6 if below the minimums |
| R3 | SDK download needs a GitHub token | **Resolved:** 1.x is on Maven Central | — |
| R4 | SDK upgrades: DAT is stable since 1.0, but a fast-moving third-party SDK; experimental features can change in minor releases | Low | Isolated in `wearables`; pinned at 1.1.0; no experimental APIs used except as the R5 fallback |
| R5 | `SpeechRecognizer` may not capture from the glasses' SCO mic (PARITY G5) | **Medium**: since Phase 4 the API 33+ path feeds the recognizer from the app's own `AudioRecord` (§6.3), which both Google recognizers accept on the emulator; untested with glasses | Built in Phase 6 (`MicRoute` sets that recording's preferred device to the glasses' input); still to verify with real glasses. Fallback: DAT in-stream PCM audio (beta; dev/beta release channels only; not beamformed) |
| R6 | HFP ↔ A2DP switching during a live DAT stream | Medium | Settle HFP before the stream starts (Meta doc). If switching breaks the stream, stay in HFP for the whole session and play TTS over SCO (mono 16 kHz) |
| R7 | Glasses image quality: frames are compressed per frame to fit Bluetooth bandwidth, so `HIGH` can look worse than `MEDIUM` | Medium | Parity default is HIGH/30. Expose quality and frame rate in Settings after real-world testing |

**Not glasses-related, but they block Phase 1 testing:** see §13.

## 11. Phases

Phases 1–5 have **no dependency on DAT, Meta accounts or glasses**. The
`wearables` module and the source toggle arrived in Phase 6. Every phase ends with `./gradlew assembleDebug`,
`./gradlew testDebugUnitTest`, a commit on the `android-port` branch (not
`main`), and a written summary of what works and what is left.

| Phase | Scope (PARITY rows) | Done when |
| --- | --- | --- |
| **1** Scaffold + connect | Gradle and modules, theme, nav, Settings (host, port, token, encrypted, Test Connection), `ChannelTransport` connect / backoff / 401, LNP permission, status UI (A1–A11, B10, J1–J3, J9, L1, L2, L6) | On the S26, against the real channel server: Connected (green); wrong token → "Token rejected" with no retries; server stopped → "Reconnecting in N s", then reconnects |
| **2** Text chat | Send text with the mode prefix (General only), transcript, reply upsert / edit, thinking, awaiting-reply lock + cancel + timeout, Reset (B1–B9, L4, L5, L8) | A message typed on the phone reaches Claude Code; the reply shows up; `edit_message` updates the same bubble |
| **3** Phone camera | CameraX preview, upright JPEG q85 at `frameInterval`, upload-vs-WS rule, camera settings (C1–C9, J4) | Claude describes what the phone sees; the server inbox shows `…-iphone.jpg` files |
| **4** Voice | STT (on-device preferred, pause detection, tap + hold), speech-language setting (en-US / fr-FR / Arabic from `checkRecognitionSupport()`), TTS queue (server MP3, ElevenLabs with 10 voices, system fallback in the chosen locale), tap-to-interrupt, hands-free loop, audio focus (E1–E9, F1–F9, G1 phone path, G4, J5, J6, L3) | A full hands-free voice conversation with the phone mic and speaker in English, French and Arabic; interrupt works; the S26's on-device Arabic locales are recorded in PARITY E9 |
| **5** Modes + barcodes | 9 built-in modes verbatim, pills, quick actions, hide / show, custom-mode CRUD, QR / barcode toast and auto-send (I1–I9, D1–D4, J8) | Mode prefix verified on the server; custom modes survive app restarts |
| **6** Glasses | Spike first (R5 SCO mic, HEVC decode); then registration, permission, stream, preview, JPEG, BT routing, source switch, error mapping, setup screen (G2, G3, G5, G6, H1–H15, J7) | With MockDeviceKit: full flow in a debug build. With real glasses (if R1 allows): Claude describes what the glasses see, speaking through the glasses mic |
| **7** Gateway + background + polish | Gateway transport + mode selector + key, foreground service, screen-off session, battery guidance, error-state polish (A-row polish, B8, J10, K1–K5, L7) | Same conversation against `server/` (Gateway); a session continues for 10 min with the screen off |
| **8** "Hey Claude" | On-device wake word, wake mode (camera only during a conversation), Settings switch (§6.6; C10, E10, J11) | On the S26 with the glasses: "Hey Claude, what is this?" gets an answer about what the glasses see; the glasses stream only during the conversation; few false wakes |

## 12. Testing strategy

- **`core:network`** (JVM, MockWebServer):
  - Serialize and parse every wire type (PROTOCOL §5 vectors, including
    unknown and malformed frames).
  - WS: Bearer header present; `connected` → Connected; 401 → AuthFailed with
    no retry; server close → backoff sequence under virtual time.
  - Upload multipart: field names, `filename="frame.jpg"`, `image/jpeg`, auth
    header; 204 means success.
  - The 100 000 B threshold and the upload→WS fallback.
  - Gateway: request shape, `conversation_id` carry-over, 400 / 401 / 429 / 500.
  - Health parsing and mode detection; `audio_url` resolution; ElevenLabs
    request body.
- **`core:data`**: serializer round-trips, built-in mode strings checked
  against the Swift source, and secret encryption behind a fake cipher.
- **`feature:*`** (JVM, fakes for FrameSource, transport, STT, TTS and router):
  - The state-machine table in §5, row by row.
  - Mode-prefix composition; edit vs new reply; hands-free loop; interrupt.
  - QR auto-send; custom-mode CRUD (deleting the active mode → General);
    hidden-mode filtering.
- **Real channel server** (opt-in, needs Bun): `ChannelServerIntegrationTest`
  starts the unmodified `channel/server.ts` with a temporary `HOME`, a fixed
  token and no ElevenLabs key, plays Claude's side over MCP stdio (`reply`,
  `edit_message`), and checks connect, 401, events, and stop → reconnect.
  Run with `-PchannelServer=/abs/path/channel/server.ts`; skipped otherwise.
- **Wake-word model on a phone** (instrumented, `./gradlew
  :media:audio:connectedDebugAndroidTest`): loads the app's model with the
  app's settings and native libraries, then:
  - decodes 10 s of noise without a wake;
  - spots "light up" in the model archive's sample recording;
  - does not hear "Hey Claude" in that recording;
  - hears "Hey Claude" in four sentences said by up to eight of the phone's
    offline English voices (at most 1 in 10 missed), written to WAV by the
    system TTS (`WakeWordVoicesTest`, skipped without such voices);
  - does not wake on ordinary sentences and a paragraph in those voices.

  Run it whenever the model, the phrases, the threshold or sherpa-onnx
  changes. It ends with "Process crashed" on the bad `-mobile` model, and the
  voices test fails on the first phrase list (7 of 32 missed).
- **Screens on the JVM** (opt-in, `-Pscreenshots`): `SessionScreenshotTest` and
  `SettingsScreenshotTest` draw the session in each state and every Settings page
  with Robolectric and Roborazzi, into `feature/*/build/outputs/roborazzi/`, for
  looking at without a phone (android/design/README.md). They are left out of
  the usual run; the pictures are not compared or checked in.
- **Device checklist per phase** (manual on the S26 Ultra): permissions,
  routing, screen-off, Samsung battery behavior.
- **Voice on the emulator** (Phase 4, when the phone is not at hand): an API 36
  Google APIs image, started with `PULSE_SOURCE` and `PULSE_SINK` pointing at
  two PipeWire null sinks and `-allow-host-audio` (then `adb emu avd
  hostmicon`). Recorded clips are played into the first sink (`pw-play
  --target`), which the emulator hears as its mic; the second sink's monitor
  records what the emulator plays (`parec`). The emulator's clock and the
  host's may differ by a time-zone offset.

## 13. Development environment (set up before Phase 1; done 2026-12-04)

| Item | Found on this machine | Needed |
| --- | --- | --- |
| JDK | 27 only | **Done:** JDK 21 (`jdk21-openjdk`), set as `org.gradle.java.home` in `~/.gradle/gradle.properties` |
| Android SDK | `/opt/android-sdk` (root-owned) has **only platform-tools** | **Done:** user-owned SDK at `~/Android/Sdk` with cmdline-tools 24, platform-tools, build-tools 37.0.0, `android-37.0` and `android-37.2`. With cmdline-tools 24, `android sdk install` accepts the licenses itself |
| Bun | not installed (the channel's MCP server fails with "bun not found") | **Done:** `bun` 1.4.5 (Arch `extra`), to run the channel server for testing |
| Channel server on Linux | `server.ts:534` spawns macOS `open`; this machine has none | **Verified:** it crashes at startup (PROTOCOL §6 Q5). **Done:** `~/.local/bin/open` shim → `xdg-open`, no server change |
| `.mcp.json` (repo root) | Pointed at `/Users/mrdulasolutions/…` (the original author's Mac) | **Done:** untracked and git-ignored; `.mcp.json.example` committed; the local copy points at this repo. `server/.mcp.json` has the same Mac path but sits in the Gateway server folder, so it is left untouched |
| Phone | `adb devices` shows nothing; no Android udev rules installed | **Installed:** `android-udev` (creates group `adbusers`). **Still to do:** add yourself to `adbusers`, enable USB debugging on the S26 Ultra |
| Firewall | firewalld, ufw, nftables and iptables services all inactive | Nothing to open |

## 14. Decisions (approved 2026-12-04)

1. **Reply edits:** update in place; never re-spoken.
2. **Module layout:** as in §3.
3. **Glasses frames:** HEVC + MediaCodec (§7.3 option B). Fall back to option A
   only if the decoder misbehaves on the S26 Ultra.
4. **applicationId:** `com.noxideus.noxivision`; callback scheme
   `noxivision` (see §15). This is the id to register in the Wearables Developer
   Center if you ever leave Developer Mode.
5. **Speech language:** setting with en-US (default), fr-FR and Arabic (locales
   from what the S26's recognizer supports). System TTS follows it. Mode prompts
   stay in English. Delivered in Phase 4.
6. **Environment:** user-owned SDK in `~/Android/Sdk` (set up by Claude;
   licenses accepted by you). You install JDK 21 and Bun.
7. **DAT:** described as stable (1.0+), still isolated in `wearables` and
   pinned to 1.1.0.
8. **Repo hygiene:** `.claude/settings.local.json` and the root `.mcp.json`
   are untracked and git-ignored; `.mcp.json.example` is the template.
9. **Developer Mode:** you enable it before Dec 9 and report the Meta AI app
   and glasses firmware versions.

## 15. Name and brand (2026-12-06)

You renamed the product to **Noxi Vision** (it is built on VisionClaude by MR Dula Solutions) and gave it the
noxi logo from MetaNoxi-AI, your earlier glasses app: the ∞ above the
"noxi ✦" wordmark. Your choices, made on 2026-12-06:

- **Name:** "Noxi Vision". "Meta Noxi Vision" was dropped: Meta's Wearables
  Developer Terms (§10.4, Brand Attribution) forbid suggesting that Meta
  partners with, sponsors or endorses an app.
- **Logo:** the ∞ + noxi lockup, as MetaNoxi uses it. The ∞ is Meta's own
  logo. You were told that §10.4 grants no use of Meta's brand features and
  that Meta AI shows the app's icon to people, and kept it.
- **Look:** Graphite, as in the app since the restyle. It now also covers the
  channel server's status page and the Gateway's console banner.
- **Identifiers:** all renamed.
  - Android: the applicationId and Kotlin packages are
    `com.noxideus.noxivision`, and the DAT callback scheme is `noxivision`.
    The convention plugins are `noxivision.*`, components are `Noxi*`,
    resources `noxi_*`, and the log tag is `NoxiVision`.
  - A new applicationId installs as a new app. It has to be registered with
    Meta AI again, and its token and settings entered again.
  - Channel server: the MCP server is `noxivision` (`server:noxivision`,
    `mcp__noxivision__*`). Its settings are `NOXIVISION_PORT` and
    `NOXIVISION_TOKEN`, and its state lives in `~/.claude/channels/noxivision`
    (the old names and the old state folder were dropped on 2026-12-07).
- **Kept:**
  - The wire protocol.
  - On 2026-12-07 the repo's folders and the iOS app were renamed too, and the iOS
    app is being brought in line with this one (it builds only on a Mac).
  - Upstream's MIT notice in `LICENSE`.
- **Assets:** `brand/trace.py` traces MetaNoxi's `logo.png` into
  outlines. It writes:
  - `noxi-logo.svg`, `noxi-mark.svg` and `noxi-wordmark.svg`;
  - `noxi-icon.svg`, the lockup on the app icon's tile, for the READMEs;
  - `favicon.svg`, the ∞ on a small tile.

  It also writes the Android notification icon (the ∞).

  `channel/status.html` inlines the lockup's path and the favicon. Rerun the
  script instead of editing the paths by hand, then copy them into the page.
- **New logo (2026-12-06, later that day):** you gave the app a new logo,
  the ∞ with an orange mascot above the "NoxiVision" wordmark
  (`brand/noxivision-logo.png`), and designed its launch splash
  (android/design/DECISIONS.md). `brand/noxivision.py` makes
  from it:
  - `noxi_logo.webp`, the whole logo, on the welcome card, in Settings'
    footer and in the splash;
  - the launcher icon: the mark without the wordmark, in the adaptive
    icon's safe circle on the splash's ground (`#0B0C11`), and the themed
    icon from its light parts.

  The splash is `NoxiSplash` in `core:ui` (`Splash.kt`, its timeline in
  `SplashTimeline.kt`); `MainActivity` lays it over the session on a launch
  from the launcher. On Android 12+ the system's launch screen is the
  splash's ground with no icon (`values-v31/themes.xml`). The status line
  is set in DM Mono (SIL OFL 1.1, licence in
  `core/ui/src/main/assets/licenses/`). The channel server's page, the
  Gateway's banner and the READMEs still show the noxi lockup.
