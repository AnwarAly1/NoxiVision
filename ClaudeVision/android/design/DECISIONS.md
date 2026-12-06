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
