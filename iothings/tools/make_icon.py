# Draws the ioThings icon: an open box, a tag tied to it, on deep blue, without a wordmark (like the other ioThing
# app icons). A square, opaque 1024 px tile: iOS rounds the corners itself.
#   python3 tools/make_icon.py iOS/Assets.xcassets/AppIcon.appiconset/icon-1024.png
import sys
from PIL import Image, ImageDraw, ImageFilter

S = 2048  # drawn at 2x, then downsampled
k = S / 1024
UP = 70   # the box a little higher than drawn: it sits in the middle

GOLD = (246, 207, 114, 255)          # the same gold as ioPix and ioNote
GOLD_DARK = (214, 168, 70, 255)
BLUE_DARK = (14, 52, 78, 255)
BLUE_LIGHT = (52, 132, 178, 255)     # around ioThings' own colour, #2a6f97
CREAM = (253, 250, 242, 255)
SHADE = (222, 212, 186, 255)
INSIDE = (196, 184, 152, 255)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def gradient(c1, c2):
    g = Image.new("RGBA", (256, 256))
    px = g.load()
    for y in range(256):
        for x in range(256):
            px[x, y] = lerp(c1, c2, (x * 0.45 + (255 - y) * 0.55) / 255)
    return g.resize((S, S), Image.BICUBIC)


def p(*pts):
    return [(x * k, (y - UP) * k) for x, y in pts]


def b(x0, y0, x1, y1):
    return [x0 * k, (y0 - UP) * k, x1 * k, (y1 - UP) * k]


tile = gradient(BLUE_DARK, BLUE_LIGHT)
glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ImageDraw.Draw(glow).ellipse([200 * k, 260 * k, 840 * k, 900 * k], fill=(170, 220, 255, 60))
tile.alpha_composite(glow.filter(ImageFilter.GaussianBlur(90 * k)))

shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
sd = ImageDraw.Draw(shadow)
art = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(art)

# the box seen from a little above: its inside, its two flaps open, its front and side
sd.polygon(p((210, 470), (520, 560), (830, 470), (830, 790), (520, 890), (210, 790)), fill=(0, 0, 0, 100))
d.polygon(p((200, 440), (510, 350), (820, 440), (510, 530)), fill=INSIDE)                 # the opening
d.polygon(p((200, 440), (510, 530), (510, 860), (200, 770)), fill=CREAM)                  # front left
d.polygon(p((510, 530), (820, 440), (820, 770), (510, 860)), fill=SHADE)                  # front right
d.polygon(p((200, 440), (510, 530), (420, 640), (110, 550)), fill=(240, 234, 216, 255))   # left flap, folded out
d.polygon(p((820, 440), (510, 530), (600, 640), (910, 550)), fill=(232, 224, 200, 255))   # right flap, folded out
# a strip of tape down the front
d.polygon(p((340, 480), (380, 492), (380, 812), (340, 800)), fill=(236, 226, 198, 255))

# the tag, hanging on its string from the right flap
d.line(p((790, 560), (760, 640)), fill=CREAM, width=int(8 * k))
tag = Image.new("RGBA", (S, S), (0, 0, 0, 0))
td = ImageDraw.Draw(tag)
td.polygon(p((700, 640), (820, 640), (820, 800), (760, 840), (700, 800)), fill=GOLD)
td.ellipse(b(748, 662, 772, 686), fill=GOLD_DARK)
td.rounded_rectangle(b(722, 716, 798, 730), radius=7 * k, fill=GOLD_DARK)
td.rounded_rectangle(b(722, 748, 782, 762), radius=7 * k, fill=GOLD_DARK)
tag = tag.rotate(-12, resample=Image.BICUBIC, center=(760 * k, (660 - UP) * k))
ts = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ts.paste((0, 0, 0, 100), mask=tag.split()[3])

tile.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(18 * k)))
tile.alpha_composite(art)
tile.alpha_composite(ts.filter(ImageFilter.GaussianBlur(10 * k)))
tile.alpha_composite(tag)
tile.convert("RGB").resize((1024, 1024), Image.LANCZOS).save(sys.argv[1])
