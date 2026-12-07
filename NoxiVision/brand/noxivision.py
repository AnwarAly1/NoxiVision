"""Make the app's logo, launcher icon and themed icon from the Noxi Vision logo.

The source is `noxivision-logo.png` here: the owner's logo of 2026-12-06 (1535×1024, on clear), the
∞ with the orange mascot above the "NoxiVision" wordmark. It writes into an Android project root:

  core/ui/.../drawable-nodpi/noxi_logo.webp   the whole logo, as drawn: the welcome card, Settings,
                                              and the splash, which cuts it into parts (Splash.kt)
  app/.../mipmap-*/ic_launcher_foreground.webp  the mark (the ∞ and the mascot, no words) inside the
                                              adaptive icon's 66dp safe circle
  app/.../mipmap-*/ic_launcher_monochrome.webp  the mark's light parts as one ink, for themed icons

Words do not read at launcher size, and the launcher writes the name under the icon anyway.

Run it with `python3 -I -B noxivision.py <android root> [<preview dir>]`; it needs only Pillow. With a
preview dir it also writes the icon on its background under a circle and a squircle mask.
"""
import math
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

SOURCE = Path(__file__).with_name("noxivision-logo.png")
# The first row of the wordmark: the ∞'s outline ends a few rows above it (rows 716-719 are clear).
WORDMARK_TOP = 718
# Alpha that counts as part of the mark when fitting it; below it is the outline's faint shadow.
SOLID = 32
CANVAS_DP = 108  # the adaptive icon's layers
SAFE_DP = 66  # the circle every launcher mask keeps
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
# The ground the icon and the splash share (Splash.kt `SplashGround`, colors.xml).
GROUND = (0x0B, 0x0C, 0x11)


def mark(logo):
    """The ∞ and the mascot: everything above the wordmark, cropped to what shows."""
    top = logo.crop((0, 0, logo.width, WORDMARK_TOP))
    return top.crop(top.getchannel("A").point(lambda a: 255 if a > 8 else 0).getbbox())


def enclosing_circle(points):
    """Smallest circle around [points] (Welzl, iterative), as (cx, cy, r)."""
    def circle2(a, b):
        cx, cy = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
        return cx, cy, math.dist(a, (cx, cy))

    def circle3(a, b, c):
        ax, ay = a
        bx, by = b
        cx, cy = c
        d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
        if abs(d) < 1e-12:
            return max((circle2(a, b), circle2(a, c), circle2(b, c)), key=lambda k: k[2])
        ux = ((ax * ax + ay * ay) * (by - cy) + (bx * bx + by * by) * (cy - ay) + (cx * cx + cy * cy) * (ay - by)) / d
        uy = ((ax * ax + ay * ay) * (cx - bx) + (bx * bx + by * by) * (ax - cx) + (cx * cx + cy * cy) * (bx - ax)) / d
        return ux, uy, math.dist(a, (ux, uy))

    def inside(c, p):
        return math.dist((c[0], c[1]), p) <= c[2] + 1e-7

    c = None
    for i, p in enumerate(points):
        if c is None or not inside(c, p):
            c = (p[0], p[1], 0.0)
            for j, q in enumerate(points[:i]):
                if not inside(c, q):
                    c = circle2(p, q)
                    for r in points[:j]:
                        if not inside(c, r):
                            c = circle3(p, q, r)
    return c


def outline_points(image):
    """The solid pixels' corners on each row's ends: enough to bound the shape."""
    a = image.getchannel("A").load()
    w, h = image.size
    pts = []
    for y in range(h):
        xs = [x for x in range(w) if a[x, y] > SOLID]
        if xs:
            for x in (xs[0], xs[-1] + 1):
                pts += [(x, y), (x, y + 1)]
    return pts


def place(image, circle, px):
    """[image] on a [px]-square canvas, its enclosing circle centred and [SAFE_DP] wide."""
    cx, cy, r = circle
    scale = (SAFE_DP / 2) / CANVAS_DP * px / r
    w, h = round(image.width * scale), round(image.height * scale)
    small = image.resize((w, h), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    canvas.alpha_composite(small, (round(px / 2 - cx * scale), round(px / 2 - cy * scale)))
    return canvas


def monochrome(image):
    """White where the mark is white or orange; clear on the dark outline and the mascot's eyes."""
    r, g, b, a = image.split()
    light = ImageChops.lighter(ImageChops.lighter(r, g), b)  # max(r, g, b)
    ramp = light.point(lambda v: max(0, min(255, round((v - 90) * 255 / 80))))
    alpha = ImageChops.multiply(a, ramp)
    white = Image.new("L", image.size, 255)
    return Image.merge("RGBA", (white, white, white, alpha))


def preview(foreground, px, out):
    for name, radius in (("circle", px // 2), ("squircle", round(px * 0.3))):
        tile = Image.new("RGBA", (px, px), GROUND + (255,))
        tile.alpha_composite(foreground)
        m = Image.new("L", (px, px), 0)
        inset = round(px * 18 / 108)  # launchers show the middle 72dp of 108dp
        ImageDraw.Draw(m).rounded_rectangle((inset, inset, px - inset - 1, px - inset - 1), radius=radius * 72 // 108, fill=255)
        shown = Image.new("RGBA", (px, px), (255, 255, 255, 0))
        shown.paste(tile, mask=m)
        shown.crop((inset, inset, px - inset, px - inset)).save(out / f"icon-{name}.png")


def main(android_root, preview_dir=None):
    root = Path(android_root)
    logo = Image.open(SOURCE).convert("RGBA")

    ui = root / "core/ui/src/main/res/drawable-nodpi"
    ui.mkdir(parents=True, exist_ok=True)
    logo.save(ui / "noxi_logo.webp", "WEBP", quality=92, alpha_quality=100, method=6)

    m = mark(logo)
    circle = enclosing_circle(outline_points(m))
    mono = monochrome(m)
    for density, factor in DENSITIES.items():
        px = round(CANVAS_DP * factor)
        out = root / f"app/src/main/res/mipmap-{density}"
        out.mkdir(parents=True, exist_ok=True)
        place(m, circle, px).save(out / "ic_launcher_foreground.webp", "WEBP", lossless=True, method=6)
        place(mono, circle, px).save(out / "ic_launcher_monochrome.webp", "WEBP", lossless=True, method=6)

    if preview_dir:
        out = Path(preview_dir)
        out.mkdir(parents=True, exist_ok=True)
        preview(place(m, circle, 432), 432, out)
        mono_tile = Image.new("RGBA", (432, 432), (60, 70, 90, 255))
        mono_tile.alpha_composite(place(mono, circle, 432))
        mono_tile.save(out / "icon-monochrome.png")


if __name__ == "__main__":
    main(*sys.argv[1:])
