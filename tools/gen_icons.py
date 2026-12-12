"""Generate Nexus launcher icons (legacy square + PWA sizes)."""
import math
import os
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app")
os.makedirs(OUT, exist_ok=True)

BASE = 1024
S = 4  # supersample


def rounded_mask(size, radius):
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    return mask


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def make_icon(size, with_background=True):
    w = size * S
    img = Image.new("RGBA", (w, w), (0, 0, 0, 0))

    # vertical blue gradient
    top = (86, 168, 255)
    bottom = (0, 82, 212)
    grad = Image.new("RGBA", (1, w))
    gd = ImageDraw.Draw(grad)
    for y in range(w):
        gd.point((0, y), lerp(top, bottom, y / max(1, w - 1)))
    grad = grad.resize((w, w))

    # radial highlight
    glow = Image.new("L", (w, w), 0)
    gdraw = ImageDraw.Draw(glow)
    gdraw.ellipse([-w * 0.25, -w * 0.5, w * 1.05, w * 0.55], fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(w * 0.09))
    white = Image.new("RGBA", (w, w), (255, 255, 255, 255))

    img.paste(grad, (0, 0))
    img.paste(white, (0, 0), glow)

    draw = ImageDraw.Draw(img)

    # clock face
    cx = cy = w / 2
    r = w * 0.285
    ring = w * 0.036
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(255, 255, 255, 235), width=int(ring))

    # hands: 10:10 style
    def hand(angle_deg, length, width):
        a = math.radians(angle_deg)
        x = cx + math.sin(a) * length
        y = cy - math.cos(a) * length
        draw.line([cx, cy, x, y], fill=(255, 255, 255, 245), width=int(width), joint="curve")

    hand(300, r * 0.52, w * 0.028)
    hand(60, r * 0.74, w * 0.034)

    # center dot
    dr = w * 0.021
    draw.ellipse([cx - dr, cy - dr, cx + dr, cy + dr], fill=(255, 255, 255, 250))

    # small accent dot bottom-right (signal of "start")
    ar = w * 0.018
    ax, ay = cx + r * 0.72, cy - r * 0.72
    draw.ellipse([ax - ar, ay - ar, ax + ar, ay + ar], fill=(255, 255, 255, 210))

    if with_background:
        mask = rounded_mask(w, int(w * 0.235))
        img.putalpha(mask)

    return img.resize((size, size), Image.LANCZOS)


for size in (48, 72, 96, 144, 192, 512):
    icon = make_icon(size)
    icon.save(os.path.join(OUT, "icon-%d.png" % size))

# transparent foreground for Android adaptive icons (108dp canvas)
for size in (108, 162, 216, 324, 432):
    adaptive = make_icon(size, with_background=False)
    adaptive.save(os.path.join(OUT, "icon-adaptive-%d.png" % size))

print("icons written to", OUT)
for name in sorted(os.listdir(OUT)):
    print(name)