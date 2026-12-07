# Noxi Vision: design system

**Source of truth for all UI work on the Android app.** Where this file and your taste disagree, this
file wins. To deviate, change this file first and record why in `DECISIONS.md`.

It is NoxForge's system, applied to a camera you talk to. The tokens, the scales and most rules come
from NoxForge's `design/DESIGN.md` ("Chalk & Iron"), its redesign foundations
(`design/redesign/tokens.css`, 2026-10-19) and its unslop audit (`design/UNSLOP.md`). The rules marked
*(unslop)* adapt [unslop](https://github.com/heydamir/unslop) by Damir Sokolovsky
([@heydamir](https://x.com/heydamir)), CC BY 4.0. Apple's Human Interface Guidelines supply the rest:
deference to the content, one clear hierarchy, controls in the thumb zone, sheets for choices.

The values live in code, and this file names where: `core/ui/.../theme/Color.kt`, `Type.kt`,
`Shape.kt`, `Motion.kt` and `component/Layout.kt`. The proposals in `proposals/` use the same values
(`proposals/tokens.css`).

---

## 1. Direction

In unslop's five lines:

- **Product.** A camera you talk to. Point the phone or wear the glasses, ask, and Claude answers out loud.
- **Character.** Quiet, present, exact. The app gets out of the way of what you are looking at.
- **World.** A viewfinder: the picture fills the screen, and the controls sit in one band at the bottom.
- **Moments.** The talk button changing state, Claude's answer arriving, the camera's view.
- **Signature.** The shutter: one round control that always says what a tap will do.

## 2. Colour

### 2.1 The ink ladder

One pigment at four strengths over a neutral ground. Text uses the first three; the fourth is for marks
the eye reads as shape.

| token | Graphite | use |
|---|---|---|
| `Ink` | `#E9E9EB` | the thing you came for: a title, an answer, a value you typed |
| `Label2` | ink / .70 | supporting text, values in a row, a button's quiet label |
| `Label3` | ink / .56 | captions, section names, footers, placeholders |
| `Label4` | ink / .22 | chevrons, the sheet's grabber, dots. Never text |

### 2.2 Ground and surfaces

Graphite, NoxForge's default theme, dark only (PARITY L1). Elevation is a step up this ramp, never a
shadow.

| token | value | use |
|---|---|---|
| `Ground` | `#1F2123` | the page |
| `Elevated` | `#27282B` | a sheet, a dialog |
| `Surface` | `#2D2E32` | a card, a grouped list |
| `Surface2` | `#37393F` | a control on a card: a field, a tile, a tinted button |
| `Surface3` | `#42454D` | a control pressed; your own bubble |
| `Bar` | ground / .88 | anything over the camera |
| `Line` | ink / .10 | the hairline around something floating |
| `Separator` | ink / .09 | the hairline between rows, flush with their text |

### 2.3 The accent

Pale steel, `#D2DAE5`, with `OnAccent` `#0E0F11` on it. **It means "this is the thing to do, or where
you are", and nothing else:**

- the shutter when a tap starts something (talk, connect, retry)
- the one primary button of a page (Save, Continue, Open settings)
- a switch that is on, a slider's fill
- the selected option of a segmented control or the mode wheel, as a tint (`AccentSoft`) with a
  hairline (`AccentLine`), never a fill: a selection is where you are, not an action

### 2.4 Status

`Success` `#54B780`, `Warning` `#D9A441`, `Danger` `#F2787C`: status and errors only. Never decoration,
and never alone: a status colour always comes with a word or a glyph that says the same thing.

`Danger` also marks the live microphone, because a red record light is what every recorder uses.

### 2.5 A mode's own colour

A person picks a colour for each mode. It shows in one place: the mode's glyph on its tile in Settings
and in the mode editor. The session screen does not use it, so the camera's view has no colour but its
own.

### 2.6 Forbidden

No gradients, no scrims over the camera, no tinted greys, no second accent, no colour for decoration.

## 3. Type

**IBM Plex Sans**, bundled (`res/font`), digits tabular everywhere (`tnum`).

| step | size / weight | Compose | use |
|---|---|---|---|
| hero | 34 / 600 | `displayLarge` | a number a screen exists for (none yet) |
| title | 24 / 600 | `titleLarge` | a page's title, an empty state's title |
| heading | 20 / 600 | `titleMedium` | a sheet's title, a sub-page's title, the words heard while listening |
| body | 16 / 400 | `bodyLarge` | everything you read: answers, rows, fields |
| body strong | 16 / 600 | `labelLarge`, `titleSmall` | buttons, a row that names a state |
| supporting | 14 / 400 | `bodyMedium` | status text, a toast |
| caption | 13 / 400–500 | `bodySmall`, `labelMedium` | section names, footers, subtitles, chips |
| floor | 11 / 500 | `labelSmall` | a tool badge. Nothing smaller |

Three weights: 400, 500, 600. Line height 1.45 for reading text, 1.15 from 20 up, where tracking is
−.02em; 0 below *(unslop)*.

**Sentence case everywhere.** No ALL-CAPS labels, no tracked eyebrows.

## 4. Spacing

`4 · 8 · 12 · 16 · 24 · 32 · 48`, on a 4 dp grid *(unslop)*.

| | |
|---|---|
| 4 | inside a chip; an icon and its label |
| 8 | a section's name and its card; rows of buttons |
| 12 | inside a row; a card's inner padding over the camera |
| 16 | the side gutter; between cards |
| 24 | between sections |
| 32 | the deck's side inset |
| 48 | the foot of a scrolling page |

## 5. Corners

A corner says what a thing is (`Radius` in `Shape.kt`).

| token | dp | use |
|---|---|---|
| `Xs` | 6 | chip, tag, badge |
| `Sm` | 10 | list row, settings tile |
| `Tile` | 14 | icon tile, a mode's big tile |
| `Md` | 16 | a field, a bubble |
| `Card` | 22 | a card, a grouped list, a sheet's top |
| pill | full | buttons, the status capsule, the shutter |

## 6. Depth

Three levels by surface: ground, card, control. **A shadow only on what genuinely floats:** a sheet, a
toast. Nothing else, not cards, not rows, not the deck.

Not everything is a card. A group of rows is one card; a heading, a footer and a button stand on the
ground.

## 7. Motion

Motion answers an action. It never introduces, decorates or announces (`Motion.kt`).

| moment | treatment |
|---|---|
| a press | the control sinks (0.93 / 0.97 / 0.99 by size) and steps up a surface, 140 ms |
| a sheet | rises over 330 ms on iOS's curve, `cubic-bezier(.32,.72,0,1)`; the scrim fades in 200 ms |
| the mode wheel | the thumb lands on the new mode; it does not slide |
| the shutter | its colour and glyph change at once; the live microphone has one ring that grows and fades |
| a toast | slides up 200 ms, stays 5 s or more, a hairline counts it down |

Nothing fades in on mount, nothing animates on scroll, and the system's animation scale (including off)
is respected.

## 8. Over the camera

The camera is the content. **Text never sits on the picture**: anything over it sits on `Bar`, so it
reads over a white wall and a dark room alike. Only two things float over the picture itself, the
status capsule and the caption; every control lives in the deck.

## 9. Components

| component | rule |
|---|---|
| **status capsule** | top left over the camera, one word with its dot: the connection while it is down, what Claude is doing once it is up. Tapping it opens Settings |
| **caption** | above the deck: Claude's last answer under a one-line "You · …", four lines at most, a tap opens the conversation. Listening, it is the words heard so far at 20 / 600. Thinking, a spinner and Claude's hint |
| **deck** | the band at the bottom on the ground, opaque as a camera's own band (without a blur behind it, `Bar` lets the picture's shapes through): the mode wheel, then the shutter between Type and the camera source |
| **mode wheel** | the modes as words, the active one on a tinted thumb, scrolled to the middle |
| **shutter** | 80 dp: a 3 dp ink ring around a 64 dp disc. Accent with a microphone to talk, danger while listening, `Surface3` with Stop or a spinner while Claude speaks or thinks. Tap to talk, hold to talk until you let go |
| **conversation sheet** | every message, newest at the foot, the field to type, and New conversation |
| **toast** | floating, `Surface` with a hairline and the one shadow: a glyph in a round tile, the message, one action, close. At the top of the session; at the foot of a page |
| **sheet** | `Elevated`, top corners 22, a grabber, a 20 / 600 title, then grouped rows. A choice closes it. A sheet never opens another sheet |
| **grouped section** | a name above in caption / `Label3`, one `Surface` card of rows, a footer below. 8 dp between them |
| **list row** | at least 54 dp: a glyph or tile, a title with an optional subtitle, a value in `Label2`, a control or a chevron in `Label4` |
| **form row** | the name on the left, the value typed on the right, in the same row |
| **subject row** | the Settings index: a 32 dp tile in `Surface2`, the subject, what it is set to |
| **buttons** | pills: 52 dp, or 44 dp beside text. Primary (accent), tinted (`Surface2`), ghost, danger (outlined, never filled) |
| **empty state** | the logo or a glyph, a title, one sentence, one action. Never an illustration |
| **splash** | the owner's design, once per launch from the launcher: the ∞ traced, the logo assembled, a status line. A tap skips it; it fades into the session, which starts underneath. Not shown with animations off (§12, the exception) |

Every target is at least 48 dp, by its own size or by a padding skirt; 44 dp only for an inline pill.

## 10. Copy

- Sentence case. Verbs on buttons: "Save", "Test", "Open settings".
- The same verb through a flow: "Save" → "Saved".
- Errors say what happened and how to fix it. No apologies.
- No exclamation marks *(unslop)*.
- A label, a toast or a one-sentence footer ends without a period; text of several sentences keeps them
  *(unslop)*.
- Name the thing: "New conversation", not "Reset".

## 11. Interaction

1. **Tap an item to open or change it.** Everywhere.
2. **Delete is followed by an Undo toast, never a confirm.** Swipe left is the shortcut, and the same
   action is on the item for TalkBack.
3. **A choice is a sheet.** A tap on an option picks it and closes the sheet.
4. **Settings is an index of subjects,** each with its own page, as NoxForge's is.
5. **Haptics answer state changes:** a tick for a mode, a firm tap for Stop, a confirm for Send.

## 12. Banned

From NoxForge's list, plus what a camera app adds:

- identical rounded cards with the same shadow for everything
- gradients and gradient scrims, anywhere
- ALL-CAPS tracked labels
- fade-and-slide entrance animations
- a second accent colour; colour as decoration
- text standing in for an icon (`⋯`, `✓`) in the chrome
- a confirm dialog where an Undo toast would do
- a sheet that closes itself to open another
- text laid straight on the camera picture
- a control that only says what it is, never what it will do

**One exception: the launch splash** (`core/ui/.../component/Splash.kt`), the owner's own design
(`DECISIONS.md`, 2026-12-06). Its glow, gradients, orange and tracked capitals stay in it: no other
screen borrows them. The logo's orange appears only in the logo, the launcher icon and the splash.

## 13. Not applicable yet

**Light theme.** Dark only, as the camera is (PARITY L1). **RTL.** The interface is English only; the
day it is translated into Arabic, every screen gets mirrored and checked.
