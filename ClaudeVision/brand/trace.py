"""Trace the noxi logo into vector outlines.

The source is MetaNoxi-AI's `android/app/src/main/res/logo.png` (white shapes on black, 1336×1234),
the logo the owner chose for Noxi Vision on 2026-12-06. Every shape in it is traced along its pixel
edges, smoothed, simplified, and written out as:

  noxi-logo.svg      the lockup: the ∞ above the "noxi ✦" wordmark
  noxi-mark.svg      the ∞ alone (favicon, notification icon)
  noxi-wordmark.svg  "noxi ✦" alone
  noxi-icon.svg      the lockup on the app icon's Graphite tile (the READMEs)
  favicon.svg        the ∞ on a small Graphite tile (the channel's status page)

With an Android project root as a third argument it also writes the app's drawables from the same
outlines: the launcher foreground (and themed icon), the notification icon, and the lockup and ∞
used on screen.

Run it from anywhere with `python3 -I -B trace.py <logo.png> <out dir> [<android root>]`; it needs
only Pillow.
"""
import math
import sys
from pathlib import Path

from PIL import Image

THRESHOLD = 128  # brightness that counts as ink; the logo's blue glow stays below it
MIN_AREA = 400.0  # px²: smaller loops are specks of glow, not shapes
SMOOTH_PASSES = 3
EPSILON = 0.55  # px: the most a simplified outline may stray from the smoothed one


def mask(path):
    image = Image.open(path).convert("RGBA")
    w, h = image.size
    px = image.load()
    ink = [[False] * w for _ in range(h)]
    for y in range(h):
        row = ink[y]
        for x in range(w):
            r, g, b, a = px[x, y]
            row[x] = min(r, g, b) * a // 255 >= THRESHOLD
    return ink, w, h


def loops(ink, w, h):
    """Closed outlines along pixel edges, ink on the right, holes included."""
    def on(x, y):
        return 0 <= x < w and 0 <= y < h and ink[y][x]

    edges = {}
    for y in range(h):
        for x in range(w):
            if not ink[y][x]:
                continue
            if not on(x, y - 1):
                edges.setdefault((x, y), []).append((x + 1, y))
            if not on(x + 1, y):
                edges.setdefault((x + 1, y), []).append((x + 1, y + 1))
            if not on(x, y + 1):
                edges.setdefault((x + 1, y + 1), []).append((x, y + 1))
            if not on(x - 1, y):
                edges.setdefault((x, y + 1), []).append((x, y))
    out = []
    while edges:
        start = next(iter(edges))
        loop = [start]
        prev = None
        cur = start
        while True:
            nexts = edges[cur]
            if len(nexts) == 1 or prev is None:
                nxt = nexts.pop(0)
            else:
                # Two pixels touching at a corner: turn right, which keeps them apart.
                dx, dy = cur[0] - prev[0], cur[1] - prev[1]
                right = (cur[0] - dy, cur[1] + dx)
                nxt = right if right in nexts else nexts[0]
                nexts.remove(nxt)
            if not nexts:
                del edges[cur]
            prev, cur = cur, nxt
            if cur == start:
                break
            loop.append(cur)
        out.append(loop)
    return out


def area(points):
    return 0.5 * sum(
        points[i][0] * points[(i + 1) % len(points)][1] - points[(i + 1) % len(points)][0] * points[i][1]
        for i in range(len(points))
    )


def smooth(points):
    # Midpoints of the pixel edges remove the staircase; neighbour averaging rounds what is left.
    pts = [((a[0] + b[0]) / 2, (a[1] + b[1]) / 2) for a, b in zip(points, points[1:] + points[:1])]
    for _ in range(SMOOTH_PASSES):
        n = len(pts)
        pts = [
            ((pts[i - 1][0] + 2 * pts[i][0] + pts[(i + 1) % n][0]) / 4,
             (pts[i - 1][1] + 2 * pts[i][1] + pts[(i + 1) % n][1]) / 4)
            for i in range(n)
        ]
    return pts


def simplify(points, epsilon):
    def rdp(pts):
        a, b = pts[0], pts[-1]
        dx, dy = b[0] - a[0], b[1] - a[1]
        length = math.hypot(dx, dy) or 1e-9
        worst, index = 0.0, 0
        for i in range(1, len(pts) - 1):
            d = abs(dy * (pts[i][0] - a[0]) - dx * (pts[i][1] - a[1])) / length
            if d > worst:
                worst, index = d, i
        if worst <= epsilon:
            return [a, b]
        return rdp(pts[: index + 1])[:-1] + rdp(pts[index:])

    # Split the closed loop at its two most distant points so both halves are open polylines.
    far = max(range(len(points)), key=lambda i: math.dist(points[0], points[i]))
    first = rdp(points[: far + 1])
    second = rdp(points[far:] + points[:1])
    return first[:-1] + second[:-1]


def to_path(shapes, ox, oy, scale, digits):
    parts = []
    for pts in shapes:
        coords = [f"{(x - ox) * scale:.{digits}f},{(y - oy) * scale:.{digits}f}" for x, y in pts]
        parts.append("M" + coords[0] + "L" + " ".join(coords[1:]) + "Z")
    return "".join(parts)


def bbox(shapes):
    xs = [x for s in shapes for x, _ in s]
    ys = [y for s in shapes for _, y in s]
    return min(xs), min(ys), max(xs), max(ys)


def svg(shapes, title):
    x0, y0, x1, y1 = bbox(shapes)
    w, h = x1 - x0, y1 - y0
    d = to_path(shapes, x0, y0, 1.0, 1)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:.1f} {h:.1f}" role="img" aria-label="{title}">'
        f'<title>{title}</title><path fill="currentColor" fill-rule="evenodd" d="{d}"/></svg>\n'
    )


VECTOR = """<?xml version="1.0" encoding="utf-8"?>
<!-- {comment} Generated by ClaudeVision/brand/trace.py; don't edit by hand. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:width="{width}dp"
    android:height="{height}dp"
    android:viewportWidth="{vw}"
    android:viewportHeight="{vh}">
    <path
        android:fillColor="{color}"
        android:fillType="evenOdd"
        android:pathData="{d}"
        tools:ignore="VectorPath" />
</vector>
"""


def vector(group, comment, color, box=None, fit=None, size=None):
    """A drawable of [group]: native coordinates, or scaled to [fit] wide and centred in a [box]."""
    x0, y0, x1, y1 = bbox(group)
    w, h = x1 - x0, y1 - y0
    if box is None:
        width, height = size, size * h / w
        return VECTOR.format(comment=comment, width=f"{width:.0f}", height=f"{height:.0f}", vw=f"{w:.1f}",
                             vh=f"{h:.1f}", color=color, d=to_path(group, x0, y0, 1.0, 1))
    scale = fit / w
    ox = x0 - (box - fit) / 2 / scale
    oy = y0 - (box - h * scale) / 2 / scale
    return VECTOR.format(comment=comment, width=box, height=box, vw=box, vh=box, color=color,
                         d=to_path(group, ox, oy, scale, 2))


def android(root, shapes, mark):
    root = Path(root)
    ui = root / "core/ui/src/main/res/drawable"
    (root / "app/src/main/res/drawable/ic_launcher_foreground.xml").write_text(vector(
        shapes, "The noxi lockup, 48dp wide in the 108dp adaptive canvas: inside its 66dp safe circle.",
        "#FFE9E9EB", box=108, fit=48))
    (ui / "noxi_ic_notification.xml").write_text(vector(
        mark, "The ∞ for the status bar: white on clear, 22dp wide in 24dp.", "#FFFFFFFF", box=24, fit=22))
    (ui / "noxi_logo.xml").write_text(vector(shapes, "The noxi lockup: the ∞ above \"noxi ✦\".", "#FFFFFFFF",
                                             size=96))
    (ui / "noxi_mark.xml").write_text(vector(mark, "The ∞ alone.", "#FFFFFFFF", size=24))


def tile(shapes, size, fit, radius, title=None):
    """[shapes] [fit] wide, centred on a rounded Graphite square, in the app's ink."""
    x0, y0, x1, y1 = bbox(shapes)
    w, h = x1 - x0, y1 - y0
    d = to_path(shapes, x0, y0, 1.0, 1)
    scale = fit / w
    label = f' role="img" aria-label="{title}"' if title else ""
    name = f"<title>{title}</title>" if title else ""
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {size} {size}"{label}>{name}'
        f'<rect width="{size}" height="{size}" rx="{radius}" fill="#1F2123"/>'
        f'<g transform="translate({(size - fit) / 2:.2f} {(size - h * scale) / 2:.2f}) scale({scale:.5f})">'
        f'<path fill="#E9E9EB" fill-rule="evenodd" d="{d}"/></g></svg>\n'
    )


def main(src, out_dir, android_root=None):
    ink, w, h = mask(src)
    shapes = []
    for loop in loops(ink, w, h):
        if abs(area(loop)) < MIN_AREA:
            continue
        shapes.append(simplify(smooth(loop), EPSILON))
    # The ∞ is the largest outline and the holes inside it; the wordmark is everything else.
    biggest = max(shapes, key=lambda s: abs(area(s)))
    bx0, by0, bx1, by1 = bbox([biggest])

    def inside(s):
        x0, y0, x1, y1 = bbox([s])
        return bx0 <= x0 and by0 <= y0 and x1 <= bx1 and y1 <= by1

    mark = [s for s in shapes if inside(s)]
    word = [s for s in shapes if not inside(s)]
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    (out / "noxi-logo.svg").write_text(svg(shapes, "Noxi Vision"))
    (out / "noxi-mark.svg").write_text(svg(mark, "Noxi Vision"))
    (out / "noxi-wordmark.svg").write_text(svg(word, "noxi"))
    (out / "noxi-icon.svg").write_text(tile(shapes, 512, 512 * 48 / 108, 112, "Noxi Vision"))
    (out / "favicon.svg").write_text(tile(mark, 64, 50, 14))
    for name, group in (("logo", shapes), ("mark", mark), ("wordmark", word)):
        x0, y0, x1, y1 = bbox(group)
        print(f"{name}: {len(group)} shapes, {sum(len(s) for s in group)} points, {x1 - x0:.0f}×{y1 - y0:.0f}")
    if android_root:
        android(android_root, shapes, mark)


if __name__ == "__main__":
    main(*sys.argv[1:4])
