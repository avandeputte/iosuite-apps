# Draws the ioDocs icon: a passport and a paper behind it, with a gold seal, on plum, without a wordmark (like the
# other ioThing app icons). A square, opaque 1024 px tile: iOS rounds the corners itself.
#   python3 tools/make_icon.py iOS/Assets.xcassets/AppIcon.appiconset/icon-1024.png
import sys
from PIL import Image, ImageDraw, ImageFilter

S = 2048  # drawn at 2x, then downsampled
k = S / 1024

GOLD = (246, 207, 114, 255)          # the same gold as ioPix and ioNote
GOLD_DARK = (214, 168, 70, 255)
PLUM_DARK = (86, 24, 54, 255)
PLUM_LIGHT = (176, 70, 120, 255)     # around ioDocs' own colour, #a03a6a
CREAM = (253, 250, 242, 255)
SHADE = (226, 216, 190, 255)
COVER = (60, 22, 44, 255)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def gradient(c1, c2):
    g = Image.new("RGBA", (256, 256))
    px = g.load()
    for y in range(256):
        for x in range(256):
            px[x, y] = lerp(c1, c2, (x * 0.45 + (255 - y) * 0.55) / 255)
    return g.resize((S, S), Image.BICUBIC)


def r(x0, y0, x1, y1):
    return [x0 * k, y0 * k, x1 * k, y1 * k]


tile = gradient(PLUM_DARK, PLUM_LIGHT)
glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ImageDraw.Draw(glow).ellipse(r(200, 220, 840, 860), fill=(255, 190, 220, 60))
tile.alpha_composite(glow.filter(ImageFilter.GaussianBlur(90 * k)))

shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
sd = ImageDraw.Draw(shadow)
art = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(art)

# the paper behind, a little turned
paper = Image.new("RGBA", (S, S), (0, 0, 0, 0))
pd = ImageDraw.Draw(paper)
pd.rounded_rectangle(r(330, 190, 790, 790), radius=28 * k, fill=CREAM)
for i, y in enumerate(range(270, 560, 58)):
    pd.rounded_rectangle(r(560, y, 730 if i % 2 else 700, y + 22), radius=11 * k, fill=SHADE)
paper = paper.rotate(8, resample=Image.BICUBIC, center=(560 * k, 490 * k))
ps = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ps.paste((0, 0, 0, 90), mask=paper.split()[3])
tile.alpha_composite(ps.filter(ImageFilter.GaussianBlur(18 * k)))
tile.alpha_composite(paper)

# the passport in front
sd.rounded_rectangle(r(232, 330, 592, 846), radius=34 * k, fill=(0, 0, 0, 110))
d.rounded_rectangle(r(220, 310, 580, 826), radius=34 * k, fill=COVER)
d.rounded_rectangle(r(244, 334, 556, 802), radius=22 * k, outline=GOLD_DARK, width=int(6 * k))
# its globe, in gold
cx, cy, rad = 400, 520, 92
d.ellipse(r(cx - rad, cy - rad, cx + rad, cy + rad), outline=GOLD, width=int(14 * k))
d.ellipse(r(cx - rad * 0.45, cy - rad, cx + rad * 0.45, cy + rad), outline=GOLD, width=int(10 * k))
d.line(r(cx - rad, cy, cx + rad, cy), fill=GOLD, width=int(10 * k))
d.line(r(cx, cy - rad, cx, cy + rad), fill=GOLD, width=int(10 * k))
d.rounded_rectangle(r(318, 680, 482, 700), radius=10 * k, fill=GOLD)
d.rounded_rectangle(r(344, 726, 456, 742), radius=8 * k, fill=GOLD_DARK)

# the seal, on the paper's corner
sd.ellipse(r(640, 640, 820, 820), fill=(0, 0, 0, 90))
d.ellipse(r(630, 624, 810, 804), fill=GOLD)
d.ellipse(r(660, 654, 780, 774), outline=GOLD_DARK, width=int(8 * k))
d.line([(690 * k, 716 * k), (713 * k, 742 * k), (754 * k, 690 * k)], fill=CREAM, width=int(16 * k), joint="curve")

tile.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(16 * k)))
tile.alpha_composite(art)
tile.convert("RGB").resize((1024, 1024), Image.LANCZOS).save(sys.argv[1])
