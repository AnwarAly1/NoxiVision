# Troubleshooting

## Connecting

| What you see | Why | What to do |
| --- | --- | --- |
| "Set the computer address in Settings" | No address, or no token in channel mode | Settings → Server |
| Reconnecting, with "Connection refused" | Nothing listens on that port | Start Claude Code with the channel (`claude --dangerously-load-development-channels "server:noxivision"`) and keep it open |
| Reconnecting, with "No answer (timeout)" or "Network unreachable" | The phone can't reach the computer | Same Wi-Fi for both? The computer's firewall allows port 18790? Guest networks often block devices from seeing each other |
| "Host name not found" | A name the phone can't resolve | Use the IP address from the dashboard |
| "Token rejected" | The token doesn't match the server's | Copy it again from http://localhost:18790 on the computer. The app stops retrying until you fix it |
| "The server did not confirm the connection" | Something answers the WebSocket but isn't the channel server | Check the port, and that only one server runs on it |
| "The Gateway server runs at this address, but the mode is Channel" (or the other way round) | Server type and server don't match | Set Settings → Server → Server type to Auto |
| "Something answers at this address, but it isn't a Noxi Vision server" | Another program uses the port | Check the port; stop the other program |
| "Local network access was denied" (Android 17+) | The permission was refused | Allow it in Android Settings → Apps → Noxi Vision → Permissions |
| Works on Wi-Fi, not on mobile data | The computer is only on your LAN | See [Hosting](hosting.md) |
| "This phone isn't paired with the server" | The server takes only paired phones (`NOXIVISION_DEVICE_KEYS=required`), and this one isn't | Run `deploy/noxivision.sh pair` for the box; the phone connects by itself within the next retry. After deleting the app, the phone has a new key and pairs again |

**Test connection** in Settings → Server checks the address, the server type and the token or
key without connecting, and says what is wrong.

On the computer, `curl http://localhost:18790/health` should answer
`{"status":"ok","mode":"channel",…}`.

## Claude doesn't answer

| What you see | What to do |
| --- | --- |
| Thinking for a long time | Claude Code may be waiting for you to approve a tool. Look at its terminal, and see [permissions](channel-server.md#permissions) |
| "No reply after 2 minutes" | You can send another message. A late reply still shows up |
| The message shows "Not sent" | The connection dropped. Send it again once connected |
| "Wait before sending" (Gateway) | The Gateway's rate limit: 30 requests a minute. The app counts down |
| "The Gateway couldn't answer (HTTP 500)" | Look at the Gateway's console: a wrong API key, or a failing MCP server |
| "The Gateway rejected the gateway key" | Use the `GATEWAY_API_KEY` value from `server/.env` |

## Voice

| What you see | What to do |
| --- | --- |
| "Microphone access was denied" | Allow the microphone (and on iOS, speech recognition) in the phone's settings. Typing still works |
| "This phone has no speech recognition service" (Android) | Install or enable Google's speech services. Typing still works |
| Words not recognized well | Choose your language in Settings → Voice → Speech language, and download it for offline use |
| "The phone's voice can't speak French, so replies are read in English" | Install a voice for that language in the phone's text-to-speech settings, or add an ElevenLabs key |
| "ElevenLabs rejected the API key" | Check the key in Settings → Voice. The phone's voice reads replies meanwhile |
| The app hears its own reply | Use headphones or the glasses, or lower the volume. The mic opens only after the reply ends |
| "Hey Claude" can't listen (iOS) | The phone has no on-device English speech model. Add English (US) in iOS Settings → General → Keyboard → Dictation, or use the button |
| "Hey Meta, start Noxi Vision" opens nothing, or Meta AI says it can't | Voice invocations aren't set up for the app: see [Meta glasses](glasses.md#hey-meta-start-noxi-vision). The glasses must be registered (Settings → Glasses) and the session running; open the app once after the phone restarts |
| Meta AI says the feature isn't available in your region | Meta doesn't allow apps to be started by voice in your country yet; the app can't change that. On Android, open it by name instead: "Hi Bixby, open Noxi Vision" or "Hey Google, open Noxi Vision" starts listening (Settings → Voice → Listen when opened) |
| "Hey Meta" opens the app but nothing listens | Allow the microphone (tap the mic once). Check Settings → Voice → "Hey Meta, start Noxi Vision" is on |
| A banking app says it is locked, or that suspicious activity was found, while screen control is on | Turn screen control off first: the **Screen control** tile in Quick Settings, or say "turn off screen control"; turn it on again after. See [Using the app](using-the-app.md) |
| "Hey Claude" doesn't react (Android) | Say "Claude" the English way ("klawd"). Check that the microphone is allowed, and that battery optimization isn't stopping the app (Settings → Background) |

## Camera

| What you see | What to do |
| --- | --- |
| "Claude can't see" | Allow the camera. Messages still work without pictures |
| "Another app is using the camera" | Close the other app; the camera comes back by itself |
| The picture is too blurry for text | Raise Settings → Camera → JPEG quality, and hold the phone still for a second |
| The glasses don't stream | See [Meta glasses → Troubleshooting](glasses.md#troubleshooting) |

## The assistant

| What happens | Why | What to do |
| --- | --- | --- |
| Claude can't read your email or calendar | Gmail or Google Calendar isn't connected for the Claude account the server runs with | Connect them at claude.ai/settings/connectors, then restart Claude Code (on the box: `noxivision.sh restart`) |
| No question on the phone before an email goes out | Claude Code older than 2.1.323, or the tool is allowed in advance | Update Claude Code; check the `allow` list in its settings |
| Claude waits before every reply | The channel's `reply` tool isn't allowed, and only the terminal can answer for it | Allow it ([Channel server](channel-server.md#permissions)) |
| "Noxi Vision has no permission for contacts" | Contacts, calls or texts were needed with the app away | Open the app and ask again; it asks for the permission |
| A call or text on iPhone does nothing | iOS dials and shows the composer only with the app open | Open the app and ask again |
| Claude can't see your WhatsApp messages | Android: no notification access, or the app isn't chosen. iPhone: not possible | Android: Settings → Assistant → Notification access, then the apps |
| A reminder rang late | Android without "Alarms and reminders" | Settings → Assistant → Reminders |

## Directions

| What you see | What to do |
| --- | --- |
| "Google Maps is not on this phone" (Android) | Install Google Maps |
| Directions found in the background didn't start | Tap the notification. On Android, allow "Appear on top" (Settings → Location → Start Maps from the background) to start Maps at once |
| "Android let nothing start them" | Allow notifications for Noxi Vision |

## Background (Android)

| What you see | What to do |
| --- | --- |
| The session stops with the screen off | Settings → Background → Battery → set it to Unrestricted |
| No notification while connected | Notifications are off for Noxi Vision; the session still runs |
| "Session ended" notification | Android stopped the app. Tap Resume |

## Logs

- **Android:** `adb logcat -s NoxiVision`
- **iOS:** Xcode's console, or Console.app filtered by the process `NoxiVision`
- **Channel server:** Claude Code shows MCP server errors in `/mcp`. To see the server's own log,
  run it on its own (`cd channel && bun server.ts`) while Claude Code is closed
- **Gateway:** its console
- **Hosted box:** `deploy/noxivision.sh logs`

The apps' logs never contain the channel token or your keys. The channel server prints the token
when it starts, so don't share its log.
