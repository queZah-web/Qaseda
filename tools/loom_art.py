"""Flag elytra textures and Wing Loom block textures for build_wings.py."""
import math, random
from PIL import Image, ImageDraw, ImageFont

D, SS = 8, 4                # texels per model unit; supersampling while drawing
W, H = 20 * D, 21 * D       # flag canvas spanning both resting wings
FLAGS = [  # id, name, Arabic, the two dyes the loom asks for
    ("germany", "Germany", "ألمانيا", ("black", "yellow")),
    ("turkey", "Turkey", "تركيا", ("red", "white")),
    ("iraq", "Iraq", "العراق", ("black", "green")),
    ("egypt", "Egypt", "مصر", ("white", "yellow")),
    ("japan", "Japan", "اليابان", ("white", "red")),
    ("spain", "Spain", "إسبانيا", ("red", "yellow")),
    ("china", "China", "الصين", ("red", "yellow")),
]


def star(d, cx, cy, r, col, angle=-90):
    d.polygon([(cx + math.cos(math.radians(angle + i * 36)) * r * (1 if i % 2 == 0 else .382),
                cy + math.sin(math.radians(angle + i * 36)) * r * (1 if i % 2 == 0 else .382)) for i in range(10)], fill=col)


def stripes(d, *rows):
    y, total = 0, sum(n for _, n in rows)
    for col, n in rows:
        d.rectangle((0, y, W * SS, y + H * SS * n / total), fill=col); y += H * SS * n / total


def flag(name):
    """One flag covering both wings; the pair is narrower at the shoulders, so emblems stay near the middle."""
    s = SS; im = Image.new("RGB", (W * s, H * s)); d = ImageDraw.Draw(im)
    cx, cy = W * s / 2, H * s / 2; e = s * 1.4
    if name == "germany": stripes(d, ("#000000", 1), ("#dd0000", 1), ("#ffce00", 1))
    elif name == "japan":
        stripes(d, ("#ffffff", 1)); r = 38 * s; d.ellipse((cx - r, cy - r, cx + r, cy + r), fill="#bc002d")
    elif name == "turkey":
        stripes(d, ("#e30a17", 1)); g = 136 * s; x = cx - g * .1
        for off, r, c in ((0, .25, "#ffffff"), (.0625, .2, "#e30a17")):
            d.ellipse((x + g * (off - r), cy - g * r, x + g * (off + r), cy + g * r), fill=c)
        star(d, x + g * (.0625 - .2 + 1 / 3 + .125), cy, g * .125, "#ffffff", 180)
    elif name == "china":
        stripes(d, ("#ee1c25", 1)); u = 6.6 * s; x0, y0 = cx - 56 * s, 14 * s
        star(d, x0 + 5 * u, y0 + 5 * u, 3 * u, "#ffff00")
        for a, b in ((10, 2), (12, 4), (12, 7), (10, 9)):
            star(d, x0 + a * u, y0 + b * u, u, "#ffff00", math.degrees(math.atan2(5 - b, 5 - a)))
    elif name == "iraq":
        stripes(d, ("#ce1126", 1), ("#ffffff", 1), ("#000000", 1))
        size = 10 * s
        while ImageFont.truetype("DejaVuSans-Bold.ttf", size + 1).getlength("الله أكبر", direction="rtl", language="ar") < 100 * s: size += 1
        d.text((cx, cy), "الله أكبر", "#007a3d", ImageFont.truetype("DejaVuSans-Bold.ttf", size), "mm", direction="rtl", language="ar")
    elif name == "egypt":
        stripes(d, ("#ce1126", 1), ("#ffffff", 1), ("#000000", 1)); gold, dark, e = "#c09300", "#7d5f00", s * 1.15
        P = lambda pts: [(cx + x * e, cy + y * e) for x, y in pts]
        for m in (-1, 1):                                  # wings, legs
            d.polygon(P([(m * 3, -13), (m * 9, -18), (m * 15, -17), (m * 18, -10), (m * 18, 9), (m * 15.5, 4), (m * 15, 12), (m * 12.5, 6), (m * 11.5, 13), (m * 9, 6), (m * 5, 8)]), fill=gold, outline=dark, width=s // 2)
            for x in (9, 12.2, 15.2): d.line(P([(m * x, -11), (m * x, 4)]), fill=dark, width=s // 2)
            d.polygon(P([(m * 2, 8), (m * 7, 13), (m * 5, 16), (m * 1, 13)]), fill=gold)
        d.polygon(P([(-5, -13), (5, -13), (6, 4), (3, 12), (-3, 12), (-6, 4)]), fill=gold, outline=dark, width=s // 2)
        d.polygon(P([(-3, 11), (3, 11), (5, 19), (-5, 19)]), fill=gold, outline=dark, width=s // 2)
        d.ellipse((cx - 4 * e, cy - 22 * e, cx + 4 * e, cy - 12 * e), fill=gold)
        d.polygon(P([(-3, -20), (-7.5, -17), (-3, -15.5)]), fill=dark)
        for i, c in enumerate(("#ce1126", "#ffffff", "#000000")): d.rectangle((cx + (-3.5 + i * 2.34) * e, cy - 7 * e, cx + (-3.5 + (i + 1) * 2.34) * e, cy + 4 * e), fill=c)
        d.rectangle((cx - 12 * e, cy + 16 * e, cx + 12 * e, cy + 21 * e), fill=gold, outline=dark, width=s // 2)
    elif name == "spain":
        stripes(d, ("#aa151b", 1), ("#f1bf00", 2), ("#aa151b", 1)); red, gold = "#aa151b", "#d9a400"
        R = lambda x0, y0, x1, y1, c: d.rectangle((cx + x0 * e, cy + y0 * e, cx + x1 * e, cy + y1 * e), fill=c)
        for m in (-1, 1):                                  # pillars of Hercules
            a, b = sorted((m * 16, m * 20)); R(a, -11, b, 15, "#e8e8e8"); R(a - 1, 15, b + 1, 18, "#1d5fae"); R(a - 1, -14, b + 1, -11, gold)
            R(a - 1, -2, b + 1, 1, red)
        d.pieslice((cx - 12 * e, cy - 6 * e, cx + 12 * e, cy + 18 * e), 0, 180, fill="#8f1016")
        R(-12, -13, 12, 6, "#8f1016")
        R(-11, -12, 0, -1, red); R(0, -12, 11, -1, "#f4f4f4"); R(-11, -1, 0, 7, "#ffcf3a"); R(0, -1, 11, 7, red)
        R(-8, -9, -3, -3, "#ffcf3a"); R(-7, -11, -6, -9, "#ffcf3a"); R(-5, -11, -4, -9, "#ffcf3a")   # castle
        d.ellipse((cx + 3 * e, cy - 10 * e, cx + 8 * e, cy - 3 * e), fill="#a0307c")                   # lion
        for x in (-9, -5, -1.5): R(x, -1, x + 1.7, 7, red)                                             # Aragon bars
        for y in (1, 4): R(2, y, 9, y + 1, "#ffcf3a")                                                  # Navarre chains
        d.ellipse((cx - 3 * e, cy - 4 * e, cx + 3 * e, cy + 3 * e), fill="#1d5fae")
        d.polygon([(cx + x * e, cy + y * e) for x, y in ((-10, -14), (-12, -21), (-6, -18), (0, -24), (6, -18), (12, -21), (10, -14))], fill=gold, outline=red, width=s // 2)
    return im.resize((W, H), Image.LANCZOS)


def wing(name, left, inside):
    """One 10x20 wing face, cloth-shaded and cut to an elytra-like outline.

    Every texel samples the flag at the spot it occupies in the vanilla resting
    pose (animation.elytra.default: x +-4.5, y +4, roll 13 degrees), so the two
    wings line up into a single flag. The inside face reads correctly from the front.
    """
    src = flag(name); im = Image.new("RGBA", (10 * D, 20 * D)); a = math.radians(13)
    for y in range(20 * D):
        row = y // D; visible = min(10, 6 + (row + 2) // 4) * D
        for x in range(10 * D):
            dist = x if left != inside else 10 * D - 1 - x   # from the outer edge
            if dist >= visible or (row == 19 and dist < 2 * D) or (row == 18 and dist < D): continue
            lx, ly = (dist + .5) / D, -4 - (y + .5) / D       # relative to the pivot at the neck
            out = 4.5 - math.cos(a) * lx - math.sin(a) * ly   # distance from the spine, outward
            down = 24 - (28 + math.cos(a) * ly - math.sin(a) * lx)
            u = 10 - out if left != inside else 10 + out
            r, g, b = src.getpixel((max(0, min(W - 1, int(u * D))), max(0, min(H - 1, int((down + .7) * D)))))
            k = .97 + .05 * math.sin(dist / 80 * math.pi * 5) - (.16 if dist < 3 else 0)
            im.putpixel((x, y), tuple(min(255, int(c * k)) for c in (r, g, b)) + (255,))
    return im


def elytra_texture(name):
    """Both wings outside at full size, inside at half size, and an opaque strip for the thin outer sides."""
    im = Image.new("RGBA", (256, 256))
    for i, left in enumerate((True, False)):
        im.paste(wing(name, left, False), (i * 80, 0)); im.paste(wing(name, left, True).resize((40, 80), Image.NEAREST), (160 + i * 40, 0))
    im.paste(im.crop((0, 0, 8, 144)), (240, 0)); return im


def elytra_geometry():
    """Same bones, pivots and boxes as the vanilla elytra, so the vanilla animations fit."""
    def cube(x, i, outer):
        return {"origin": [x, 0, 0], "size": [10, 20, 2], "uv": {"south": {"uv": [i * 80, 0], "uv_size": [80, 160]},
                "north": {"uv": [160 + i * 40, 0], "uv_size": [40, 80]}, outer: {"uv": [240, 0], "uv_size": [8, 144]}}}
    return {"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": "geometry.qaseda.flag_elytra", "texture_width": 256, "texture_height": 256,
            "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]}, "bones": [
        {"name": "body", "pivot": [0, 24, 0]},
        {"name": "left_wing", "parent": "body", "pivot": [0, 24, 0], "cubes": [cube(-10, 0, "east")]},
        {"name": "right_wing", "parent": "body", "pivot": [0, 24, 0], "cubes": [cube(0, 1, "west")]}]}]}


def plain_cloth():
    im = Image.new("RGB", (W, H)); d = ImageDraw.Draw(im)
    for x in range(W):
        k = 1 + .14 * math.sin(abs(x - W / 2) / W * math.pi * 7); d.line((x, 0, x, H), fill=tuple(int(c * k) for c in (124, 124, 150)))
    d.line((W // 2, 0, W // 2, H), fill="#4a4a60", width=6); return im


def selected(icon):
    """Pattern cell while chosen: light tile with a white frame."""
    im = Image.new("RGBA", (64, 64), "#7f9fb0"); ImageDraw.Draw(im).rectangle((0, 0, 63, 63), outline="#ffffff", width=4)
    small = icon.convert("RGBA").resize((52, 52), Image.NEAREST if icon.width < 64 else Image.BOX); im.paste(small, (6, 6), small); return im


def flag_icon(name):
    """Menu picture: the flag cut to the outline of two resting wings."""
    im = (flag(name) if name else plain_cloth()).convert("RGBA"); mask = Image.new("L", im.size); c = W / 2
    ImageDraw.Draw(mask).polygon([(c - 46, 2), (c - 3, 8), (c + 3, 8), (c + 46, 2), (W - 2, H - 22), (c + 8, H - 2), (c, H - 14), (c - 8, H - 2), (2, H - 22)], fill=255)
    im.putalpha(mask); out = Image.new("RGBA", (H, H)); out.paste(im, ((H - W) // 2, 0)); return out.resize((64, 64), Image.BOX)


def loom_textures():
    rng = random.Random(3)
    def wood(c, planks=True):
        im = Image.new("RGB", (16, 16))
        for y in range(16):
            for x in range(16):
                k = 1 + rng.uniform(-.07, .07) - (.22 if planks and y % 4 == 3 else 0); im.putpixel((x, y), tuple(int(v * k) for v in c))
        return im
    def stamp(im, rows, pal, ox=0, oy=0):
        for y, r in enumerate(rows):
            for x, ch in enumerate(r):
                if ch in pal: im.putpixel((x + ox, y + oy), pal[ch])
        return im
    pal = {"g": (233, 178, 60), "G": (255, 226, 140), "p": (91, 42, 134), "P": (138, 79, 192), "c": (54, 201, 180), "w": (243, 234, 210), "k": (52, 32, 20), "b": (92, 58, 34)}
    oak, dark = (176, 138, 84), (104, 68, 40)
    side = stamp(wood(oak), ["k" + "b" * 14 + "k"] + ["b" + "." * 14 + "b"] * 14 + ["k" + "b" * 14 + "k"], pal)
    front = stamp(side.copy(), ["gggggggggggg", "gppppppppppg", "gpGppppppGpg", "gpGGpccpGGpg", "gpGGGccGGGpg", "gpPGGccGGPpg", "gppPGccGPppg", "gpppPccPpppg", "gwpwpwwpwpwg", "gggggggggggg", "w.w.w..w.w.w"], pal, 2, 2)
    top = stamp(wood(dark), ["bbbbbbbbbbbbbbbb", "bggggggggggggggb"] + ["bgwPwpwcwcwpwPgb", "bgwpwPwcwcwPwpgb"] * 6 + ["bggggggggggggggb", "bbbbbbbbbbbbbbbb"], pal)
    return {"front": front, "side": side, "top": top, "bottom": wood(dark)}
