"""Draws the layered launcher icon for 圣诞奇境树 (Xmas Wonder Tree).

Outputs (1024x1024, same canvas):
  icon_bg.png   opaque night-sky background with snow
  icon_fg.png   transparent foreground: tree, star, ornaments
  icon_flat.png composite preview
  icon_vibelab.jpg  1024x1024 JPEG for the Vibe Lab upload
Usage: python make_icon.py <out_dir>
"""
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

S = 2048  # supersampled canvas
OUT = 1024


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def background() -> Image.Image:
    img = Image.new("RGB", (S, S))
    top, bottom = (10, 22, 60), (34, 70, 140)
    cx, cy = S * 0.5, S * 0.42
    px = img.load()
    maxd = math.hypot(S, S) * 0.55
    for y in range(S):
        for x in range(0, S, 4):
            t = min(1.0, math.hypot(x - cx, y - cy) / maxd)
            c = lerp(bottom, top, t)
            for k in range(4):
                px[x + k, y] = c
    d = ImageDraw.Draw(img, "RGBA")
    rnd = random.Random(7)
    for _ in range(170):
        r = rnd.uniform(4, 13)
        x, y = rnd.uniform(0, S), rnd.uniform(0, S)
        a = int(rnd.uniform(110, 230))
        d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, a))
    # snowy ground arc
    d.ellipse([-S * 0.25, S * 0.80, S * 1.25, S * 1.45], fill=(236, 244, 255, 255))
    return img


def star_points(cx, cy, r_out, r_in, n=5, rot=-90):
    pts = []
    for i in range(n * 2):
        r = r_out if i % 2 == 0 else r_in
        a = math.radians(rot + i * 180 / n)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def foreground() -> Image.Image:
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx = S / 2
    # trunk
    d.rounded_rectangle([cx - 95, S * 0.74, cx + 95, S * 0.86], radius=24, fill=(120, 72, 38, 255))
    # three tiers (bottom -> top): (top y, bottom y, half width)
    tiers = [(0.42, 0.78, 0.36), (0.30, 0.60, 0.29), (0.18, 0.44, 0.21)]
    greens = [(22, 120, 60), (30, 145, 72), (40, 168, 84)]
    for (ty, by, hw), g in zip(tiers, greens):
        d.polygon([(cx, S * ty), (cx - S * hw, S * by), (cx + S * hw, S * by)], fill=g + (255,))
        # soft snow rim on each tier edge
        d.line([(cx - S * hw, S * by), (cx + S * hw, S * by)], fill=(240, 248, 255, 255), width=26)
    # garland (gold dots along gentle arcs)
    for (ty, by, hw) in tiers:
        y0 = S * (ty + (by - ty) * 0.62)
        w = S * hw * 0.62 * 0.95
        for i in range(9):
            t = i / 8
            x = cx - w + 2 * w * t
            y = y0 + math.sin(t * math.pi) * S * 0.035
            d.ellipse([x - 14, y - 14, x + 14, y + 14], fill=(255, 214, 90, 255))
    # ornaments
    orn = [
        (0.42, 0.70, (228, 40, 52)), (0.60, 0.67, (50, 110, 240)), (0.33, 0.52, (255, 190, 40)),
        (0.66, 0.50, (228, 40, 52)), (0.47, 0.36, (180, 70, 230)), (0.56, 0.27, (255, 190, 40)),
        (0.53, 0.56, (240, 120, 170)),
    ]
    for ox, oy, col in orn:
        x, y, r = S * ox, S * oy, 46
        d.ellipse([x - r, y - r, x + r, y + r], fill=col + (255,))
        d.ellipse([x - r * 0.45, y - r * 0.6, x - r * 0.05, y - r * 0.2], fill=(255, 255, 255, 170))
    # star with glow
    glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse([cx - 210, S * 0.155 - 210, cx + 210, S * 0.155 + 210], fill=(255, 220, 110, 120))
    glow = glow.filter(ImageFilter.GaussianBlur(60))
    img = Image.alpha_composite(glow, img)
    d = ImageDraw.Draw(img)
    d.polygon(star_points(cx, S * 0.155, 150, 62), fill=(255, 205, 60, 255))
    d.polygon(star_points(cx, S * 0.155, 92, 38), fill=(255, 236, 150, 255))
    return img


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    bg = background().resize((OUT, OUT), Image.LANCZOS)
    # Shrink the tree for generous padding (round app-library crop), keep it centred.
    k = 0.84
    inner = foreground().resize((int(OUT * k), int(OUT * k)), Image.LANCZOS)
    fg = Image.new("RGBA", (OUT, OUT), (0, 0, 0, 0))
    fg.alpha_composite(inner, ((OUT - inner.width) // 2, int((OUT - inner.height) * 0.42)))
    bg.save(out / "icon_bg.png")
    fg.save(out / "icon_fg.png")
    flat = Image.alpha_composite(bg.convert("RGBA"), fg).convert("RGB")
    flat.save(out / "icon_flat.png")
    flat.save(out / "icon_vibelab.jpg", quality=95)


if __name__ == "__main__":
    main()
