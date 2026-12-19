"""Builds Vibe Lab publishing assets from real on-device captures (PICO Space Pro).

Only crop / resize / format conversion, plus a small title on the poster; capture
content itself is not altered. Usage: python make_assets.py <captures_dir> <out_dir>
"""
import hashlib
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 2560, 1440
FONT = "/System/Library/Fonts/PingFang.ttc"

# output name -> (source frame, optional crop box (l, t, r, b) to drop system overlays)
DETAILS = {
    "detail-1.jpg": ("raw/burst/b006.png", None),
    "detail-2.jpg": ("raw/burst2/c003.png", None),
    "detail-3.jpg": ("raw/burst/b014.png", (80, 0, 2480, 1350)),  # trims system dock at bottom
    "detail-4.jpg": ("raw/burst/b002.png", None),
    "detail-5.jpg": ("raw/burst2/c005.png", None),
}
POSTER_SRC = "raw/burst2/c007.png"


def load(src: Path, crop=None) -> Image.Image:
    im = Image.open(src).convert("RGB")
    if crop:
        im = im.crop(crop)
    if im.size != (W, H):
        im = im.resize((W, H), Image.LANCZOS)
    return im


def font(size: int, index: int = 0):
    return ImageFont.truetype(FONT, size, index=index)


def poster(src: Path) -> Image.Image:
    im = load(src).convert("RGBA")
    # soft dark band on the right for legible title text
    band = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(band)
    for x in range(1300, W):
        a = int(150 * min(1.0, (x - 1300) / 500))
        d.line([(x, 0), (x, H)], fill=(10, 18, 40, a))
    im = Image.alpha_composite(im, band)
    d = ImageDraw.Draw(im)
    x0 = 1560
    title_font = font(150, 1)  # PingFang SC Medium/Semibold face inside the collection
    d.text((x0 + 4, 474), "圣诞奇境树", font=title_font, fill=(0, 0, 0, 120))
    d.text((x0, 470), "圣诞奇境树", font=title_font, fill=(255, 236, 170, 255))
    sub = font(62)
    d.text((x0, 680), "在客厅种一棵会互动的圣诞树", font=sub, fill=(255, 255, 255, 240))
    d.text((x0, 770), "挂彩球 · 点亮彩灯 · 下一场雪 · 拆礼物", font=font(48), fill=(225, 235, 255, 230))
    return im.convert("RGB")


def main():
    base = Path(sys.argv[1])
    out = Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    report = []
    for name, (src, crop) in DETAILS.items():
        img = load(base / src, crop)
        img.save(out / name, quality=92, optimize=True)
        report.append((name, src, crop))
    poster(base / POSTER_SRC).save(out / "landscape.jpg", quality=92, optimize=True)
    report.append(("landscape.jpg", POSTER_SRC, "title text overlay"))
    for name, src, how in report:
        p = out / name
        with Image.open(p) as im:
            size = im.size
        sha = hashlib.sha256(p.read_bytes()).hexdigest()[:12]
        print(f"{name}\t{size[0]}x{size[1]}\t{p.stat().st_size // 1024}KB\tfrom {src}\t{how or 'resize/convert only'}\tsha256:{sha}")


if __name__ == "__main__":
    main()
