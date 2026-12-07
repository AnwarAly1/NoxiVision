"""The README's pictures: a banner, phones in a frame, and an animated walk through a conversation.

The screens are the app's own, drawn on the JVM by the screenshot tests (no phone, sample data):

    cd android && ./gradlew -Pscreenshots \\
        :feature:session:testDebugUnitTest --tests '*SessionScreenshotTest*' \\
        :feature:settings:testDebugUnitTest --tests '*SettingsScreenshotTest*'
    cd .. && python3 brand/readme_images.py

Needs Pillow and ffmpeg (for the GIF). Writes docs/images/readme/.
"""

from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SESSION = ROOT / "android/feature/session/build/outputs/roborazzi"
SETTINGS = ROOT / "android/feature/settings/build/outputs/roborazzi"
FONTS = ROOT / "android/core/ui/src/main/res/font"
OUT = ROOT / "docs/images/readme"

# Graphite (android/core/ui/.../theme/Color.kt).
GROUND = (31, 33, 35)
SURFACE = (45, 46, 50)
INK = (233, 233, 235)
LABEL2 = (169, 172, 179)
ACCENT_TEXT = (194, 207, 224)
BRAND_ORANGE = (255, 122, 26)


def font(weight: str, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(FONTS / f"ibm_plex_sans_{weight}.ttf"), size)


def screen(name: str) -> Image.Image:
    folder = SETTINGS if name.startswith("settings_") else SESSION
    return Image.open(folder / f"{name}.png").convert("RGB")


def rounded_mask(size: tuple[int, int], radius: int) -> Image.Image:
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size[0] - 1, size[1] - 1), radius=radius, fill=255)
    return mask


def phone(name: str, width: int, shadow: bool = True, dim: float = 0.0) -> Image.Image:
    """The screen in a thin black phone, with a soft shadow; transparent around it."""
    shot = screen(name)
    height = round(shot.height * width / shot.width)
    shot = shot.resize((width, height), Image.LANCZOS)
    if dim:
        shot = Image.blend(shot, Image.new("RGB", shot.size, (0, 0, 0)), dim)
    bezel = max(6, round(width * 0.032))
    outer = (width + 2 * bezel, height + 2 * bezel)
    r_out = round(outer[0] * 0.115)
    body = Image.new("RGBA", outer, (0, 0, 0, 0))
    draw = ImageDraw.Draw(body)
    draw.rounded_rectangle((0, 0, outer[0] - 1, outer[1] - 1), radius=r_out, fill=(10, 11, 13, 255), outline=(70, 73, 79, 255), width=max(2, bezel // 4))
    body.paste(shot, (bezel, bezel), rounded_mask(shot.size, max(4, r_out - bezel)))
    if not shadow:
        return body
    margin = round(width * 0.14)
    canvas = Image.new("RGBA", (outer[0] + 2 * margin, outer[1] + 2 * margin), (0, 0, 0, 0))
    shade = Image.new("L", canvas.size, 0)
    ImageDraw.Draw(shade).rounded_rectangle(
        (margin, margin + round(width * 0.04), margin + outer[0], margin + outer[1] + round(width * 0.04)), radius=r_out, fill=150,
    )
    shade = shade.filter(ImageFilter.GaussianBlur(round(width * 0.05)))
    canvas.paste((0, 0, 0, 255), (0, 0), shade)
    canvas.alpha_composite(body, (margin, margin))
    return canvas


def backdrop(size: tuple[int, int], glows: list[tuple[float, float, float, tuple[int, int, int], int]]) -> Image.Image:
    """Graphite, darker at the bottom, with soft coloured glows: (x, y, radius, colour, alpha) in fractions."""
    w, h = size
    top, bottom = (36, 38, 42), (17, 18, 20)
    grad = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        grad.putpixel((0, y), tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)))
    img = grad.resize(size).convert("RGBA")
    for gx, gy, gr, colour, alpha in glows:
        layer = Image.new("L", size, 0)
        r = gr * w
        ImageDraw.Draw(layer).ellipse((gx * w - r, gy * h - r, gx * w + r, gy * h + r), fill=alpha)
        img.paste(colour + (255,), (0, 0), layer.filter(ImageFilter.GaussianBlur(r * 0.6)))
    return img


def wrap(text: str, face: ImageFont.FreeTypeFont, width: int) -> list[str]:
    lines, line = [], ""
    for word in text.split():
        trial = f"{line} {word}".strip()
        if face.getlength(trial) <= width or not line:
            line = trial
        else:
            lines.append(line)
            line = word
    if line:
        lines.append(line)
    return lines


def chip(draw: ImageDraw.ImageDraw, x: int, y: int, text: str, face: ImageFont.FreeTypeFont) -> int:
    pad_x, pad_y = 22, 10
    w = round(face.getlength(text)) + 2 * pad_x
    h = face.size + 2 * pad_y
    draw.rounded_rectangle((x, y, x + w, y + h), radius=h // 2, fill=SURFACE, outline=(66, 69, 77), width=2)
    draw.text((x + pad_x, y + pad_y - 2), text, font=face, fill=ACCENT_TEXT)
    return x + w + 14


def hero() -> None:
    size = (2000, 1000)
    img = backdrop(size, [(0.72, 0.45, 0.32, (120, 140, 175), 70), (0.16, 0.2, 0.18, BRAND_ORANGE, 38)])
    logo = Image.open(ROOT / "brand/noxivision-logo.png").convert("RGBA")
    logo = logo.resize((560, round(logo.height * 560 / logo.width)), Image.LANCZOS)
    img.alpha_composite(logo, (110, 120))
    draw = ImageDraw.Draw(img)
    y = 120 + logo.height + 40
    for line in wrap("Let Claude see the world through your eyes", font("semibold", 54), 760):
        draw.text((116, y), line, font=font("semibold", 54), fill=INK)
        y += 68
    y += 18
    body = "Your phone, or Meta glasses, become Claude's eyes and ears. Ask out loud; it answers in your ear, and acts for you once you say yes."
    for line in wrap(body, font("regular", 30), 760):
        draw.text((116, y), line, font=font("regular", 30), fill=LABEL2)
        y += 44
    x = 116
    for label in ("Android", "iOS", "Meta glasses", "Claude Code"):
        x = chip(draw, x, y + 34, label, font("medium", 26))

    back = 330
    left = phone("session_confirm_call", back, dim=0.18)
    right = phone("session_glasses_photo", back, dim=0.18)
    front = phone("session_answer", 380)
    img.alpha_composite(left, (1000, 170))
    img.alpha_composite(right, (1560, 170))
    img.alpha_composite(front, (1235, 25))
    save(img.convert("RGB"), "hero.png")


def screens() -> None:
    names = [
        "session_ready", "session_listening", "session_answer",
        "session_confirm_email", "session_confirm_call", "session_confirm_text",
        "session_glasses_photo", "session_wake", "settings_voice",
        "settings_index", "settings_assistant", "settings_modes",
    ]
    for name in names:
        framed = phone(name, 440)
        save(framed, f"{name.replace('session_', 'screen-').replace('settings_', 'settings-').replace('_', '-')}.png")


STEPS = [
    ("session_ready", "Point and ask", "Look at something with the phone or your glasses. Tap the mic, or say “Hey Meta, start Noxi Vision”."),
    ("session_listening", "Just talk", "Speech is recognized on the phone, in English, French or Arabic. Pause, and it sends."),
    ("session_thinking", "Claude looks", "The picture and your question go to your own Claude Code session, with every tool and skill it has."),
    ("session_answer", "The answer, in your ear", "Read aloud in a natural voice through the glasses or the phone, and shown on the screen."),
    ("session_confirm_call", "Nothing happens without your yes", "Calls, texts, emails and WhatsApp messages are checked with you first, out loud or with a tap."),
    ("session_glasses_photo", "Hands-free with Meta glasses", "“Take a picture of this.” Photos and videos from the glasses go straight into your gallery."),
]


def demo_frame(index: int) -> Image.Image:
    size = (1200, 760)
    img = backdrop(size, [(0.2, 0.5, 0.3, (120, 140, 175), 60), (0.85, 0.15, 0.2, BRAND_ORANGE, 26)])
    name, title, body = STEPS[index]
    framed = phone(name, 300)
    img.alpha_composite(framed, (60, (size[1] - framed.height) // 2))
    draw = ImageDraw.Draw(img)
    x = 560
    draw.text((x, 210), f"{index + 1} / {len(STEPS)}", font=font("medium", 28), fill=ACCENT_TEXT)
    y = 262
    for line in wrap(title, font("semibold", 50), 580):
        draw.text((x, y), line, font=font("semibold", 50), fill=INK)
        y += 64
    y += 16
    for line in wrap(body, font("regular", 30), 560):
        draw.text((x, y), line, font=font("regular", 30), fill=LABEL2)
        y += 44
    for i in range(len(STEPS)):
        cx = x + 6 + i * 30
        fill = INK if i == index else (78, 81, 89)
        draw.ellipse((cx - 6, 600 - 6, cx + 6, 600 + 6), fill=fill)
    return img.convert("RGB")


def demo() -> None:
    """Each step held, then faded into the next; ffmpeg makes the palette so the gradients hold."""
    if shutil.which("ffmpeg") is None:
        print("ffmpeg not found: no demo.gif", file=sys.stderr)
        return
    fps, hold, fade = 12, 30, 5
    keys = [demo_frame(i) for i in range(len(STEPS))]
    with tempfile.TemporaryDirectory() as tmp:
        n = 0
        for i, key in enumerate(keys):
            nxt = keys[(i + 1) % len(keys)]
            for _ in range(hold):
                key.save(f"{tmp}/f{n:04d}.png")
                n += 1
            for k in range(1, fade + 1):
                Image.blend(key, nxt, k / (fade + 1)).save(f"{tmp}/f{n:04d}.png")
                n += 1
        out = OUT / "demo.gif"
        scale = "scale=900:-1:flags=lanczos"
        subprocess.run(
            ["ffmpeg", "-loglevel", "error", "-y", "-framerate", str(fps), "-i", f"{tmp}/f%04d.png",
             "-vf", f"{scale},split[a][b];[a]palettegen=max_colors=200:stats_mode=full[p];[b][p]paletteuse=dither=sierra2_4a",
             "-loop", "0", str(out)],
            check=True,
        )
        print(f"{out.relative_to(ROOT)}  {out.stat().st_size // 1024} KiB")


def save(img: Image.Image, name: str) -> None:
    path = OUT / name
    img.save(path, optimize=True)
    print(f"{path.relative_to(ROOT)}  {img.width}x{img.height}  {path.stat().st_size // 1024} KiB")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    hero()
    screens()
    demo()
