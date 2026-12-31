#!/usr/bin/env python3
"""Builds the Qaseda Bedrock skin pack: textures, manifest, .mcpack and preview.

Usage: python3 tools/build_skins.py   (needs Pillow)
"""
import json, math, random, zipfile
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "QasedaSkins"
VERSION = [1, 0, 0]
FACES = "rflbtm"  # right, front, left, back, top, bottom (m)
UV = {"head": ((0, 0), (32, 0)), "body": ((16, 16), (16, 32)),
      "armR": ((40, 16), (40, 32)), "armL": ((32, 48), (48, 48)),
      "legR": ((0, 16), (0, 32)), "legL": ((16, 48), (0, 48))}


def rgb(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5))


class Skin:
    def __init__(self, seed, slim=False):
        self.im = Image.new("RGBA", (64, 64))
        self.slim, self.rng = slim, random.Random(seed)

    def size(self, part):
        if part == "head": return 8, 8, 8
        if part == "body": return 8, 12, 4
        return (3 if self.slim and part.startswith("arm") else 4), 12, 4

    def rect(self, part, layer, face):
        (u, v), (w, h, d) = UV[part][layer], self.size(part)
        return {"r": (u, v + d, d, h), "f": (u + d, v + d, w, h),
                "l": (u + d + w, v + d, d, h), "b": (u + 2 * d + w, v + d, w, h),
                "t": (u + d, v, w, d), "m": (u + d + w, v, w, d)}[face]

    def put(self, part, layer, face, x, y, col, k=1.0):
        """Set one texel. 'arm'/'leg' draws the right limb and mirrors it to the left."""
        if part in ("arm", "leg"):
            self.put(part + "R", layer, face, x, y, col, k)
            w = self.rect(part + "R", layer, face)[2]
            self.put(part + "L", layer, {"r": "l", "l": "r"}.get(face, face), w - 1 - x, y, col, k)
            return
        u, v, w, h = self.rect(part, layer, face)
        if 0 <= x < w and 0 <= y < h:
            px = (0, 0, 0, 0) if col is None else tuple(
                max(0, min(255, round(c * k))) for c in rgb(col)) + (255,)
            self.im.putpixel((u + x, v + y), px)

    def fill(self, part, layer, col, y0=0, y1=99, faces=FACES, x0=0, x1=99, noise=.05, grad=.16):
        p = part + "R" if part in ("arm", "leg") else part
        for f in faces:
            _, _, w, h = self.rect(p, layer, f)
            a, b = (y0, y1) if f in "rflb" else (0, 99)
            for y in range(max(a, 0), min(b, h - 1) + 1):
                for x in range(max(x0, 0), min(x1, w - 1) + 1):
                    k = 1 + self.rng.uniform(-noise, noise)
                    if f in "rflb":
                        k *= 1 + grad / 2 - grad * y / (h - 1)
                        if x in (0, w - 1): k *= .94
                        if f == "b": k *= .95
                    elif f == "t": k *= 1.08
                    else: k *= .75
                    self.put(part, layer, f, x, y, col, k)

    def art(self, part, layer, face, rows, pal, ox=0, oy=0):
        """Stamp ASCII art: '.' leaves the texel, '_' clears it, others use the palette."""
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch != ".":
                    self.put(part, layer, face, x + ox, y + oy, None if ch == "_" else pal[ch])

    def band(self, part, layer, y, col, faces="rflb"):
        self.fill(part, layer, col, y, y, faces, noise=.04, grad=0)

    def fringe(self, part, layer, col, y, faces="rflb"):
        """Ragged hem: alternating texels on row y."""
        p = part + "R" if part in ("arm", "leg") else part
        for f in faces:
            for x in range(0, self.rect(p, layer, f)[2], 2):
                self.put(part, layer, f, x, y, col, .85)


def base(s, skin, top, pants, shoes, shoe_y=10, sleeve_to=8):
    s.fill("head", 0, skin, grad=.08, noise=.02)
    s.fill("body", 0, top)
    s.fill("arm", 0, skin, noise=.02)
    if sleeve_to >= 0: s.fill("arm", 0, top, 0, sleeve_to, "rflbt")
    s.fill("leg", 0, pants)
    s.fill("leg", 0, shoes, shoe_y, 11, "rflbm")


def desert_knight():
    s = Skin(1)
    base(s, "#c98f62", "#d9c39a", "#6b4a30", "#3d2819", 8, 9)
    s.art("head", 0, "f", ["........", "........", "........", ".kk..kk.", ".we..ew.", "...nn...", "bbbbbbbb", "bbbbbbbb"],
          dict(k="#2a1a10", w="#f4efe6", e="#3b6b4a", n="#b57d52", b="#2f1d12"))
    # shemagh with red check and black agal
    s.fill("head", 1, "#efe7d8", faces="rlbt")
    s.fill("head", 1, "#efe7d8", 0, 1, "f")
    for f in "rlb":
        for y in range(3, 8):
            for x in range(8):
                if (x + y) % 2 == 0: s.put("head", 1, f, x, y, "#b23a35")
    for y in range(8):
        for x in range(8):
            if (x + y) % 2 == 0: s.put("head", 1, "t", x, y, "#b23a35")
    s.art("head", 1, "f", ["", "", "r......w", "w......r", "r......w", "w......r", "rwrwrwrw", "wrwrwrwr"], dict(r="#b23a35", w="#efe7d8"))
    s.band("head", 1, 1, "#1d1a1c"); s.put("head", 1, "f", 3, 1, "#d9a93a"); s.put("head", 1, "f", 4, 1, "#d9a93a")
    s.fill("body", 1, "#8e9aa6", 0, 6)
    s.art("body", 1, "f", ["g.gggg.g", "", "...gg...", "..gttg..", "...gg...", "", "gggggggg"], dict(g="#d9a93a", t="#2fb5a5"))
    s.band("body", 0, 9, "#5a3620"); s.put("body", 0, "f", 3, 9, "#e8bd4e"); s.put("body", 0, "f", 4, 9, "#e8bd4e")
    s.fill("body", 1, "#a8322e", 0, 11, "b")            # cape
    for y in range(12): s.put("body", 1, "b", 0, y, "#d9a93a"); s.put("body", 1, "b", 7, y, "#d9a93a")
    s.fill("arm", 1, "#8e9aa6", 0, 3, "rflbt"); s.band("arm", 1, 3, "#d9a93a")
    s.fill("arm", 0, "#5a3620", 7, 9, "rflb")
    s.fill("leg", 1, "#8e9aa6", 5, 8, "rfl"); s.band("leg", 1, 5, "#d9a93a", "rfl")
    return s


def babylon_king():
    s = Skin(2)
    base(s, "#b97a4e", "#1f4e9c", "#1f4e9c", "#a87428", 11, 7)
    s.fill("head", 0, "#1c1312", faces="bt"); s.fill("head", 0, "#1c1312", 0, 5, "rl")
    s.art("head", 0, "f", ["hhhhhhhh", "hhhhhhhh", "h......h", ".kkkkkk.", ".we..ew.", "...nn...", "bbbbbbbb", "bbbmmbbb"],
          dict(h="#1c1312", k="#1c1312", w="#f4efe6", e="#4a2a14", n="#a3683f", b="#1c1312", m="#8d4a3b"))
    beard = "#2b1d1a"
    s.art("head", 1, "f", ["", "", "", "", "", "", "b.b..b.b", "bcb__bcb"], dict(b=beard, c="#43302a"))
    s.fill("head", 0, beard, 6, 7, "rl")
    s.art("body", 1, "f", ["bcbcbcbc", ".cbcbcb.", "..cbcb..", "...cb..."], dict(b=beard, c="#43302a"))
    s.fill("head", 1, "#e2ae3c", 0, 2)                   # crown
    for f in "m": s.fill("head", 1, "#e2ae3c", faces=f); [s.put("head", 1, f, x, y, None) for x in range(8) for y in range(8)]
    for f in "rflb":
        for x in (1, 4, 7): s.put("head", 1, f, x, 1, "#2f7fe0")
        for x in (2, 5): s.put("head", 1, f, x, 1, "#d6433b")
    s.fill("head", 1, "#1f4e9c", faces="t", x0=1, x1=6)
    s.art("body", 0, "f", ["", "", "", "", "g..gg..g", ".g.gg.g.", "..gwwg..", "..gwwg..", ".g.gg.g.", "gggggggg", "wgwggwgw", ""],
          dict(g="#e2ae3c", w="#f3ead2"))
    s.art("body", 0, "b", ["gggggggg", "", "...gg...", "..g..g..", ".g.ww.g.", ".g.ww.g.", "..g..g..", "...gg...", "", "gggggggg"], dict(g="#e2ae3c", w="#f3ead2"))
    s.band("body", 0, 9, "#e2ae3c", "rl")
    s.fill("arm", 1, "#1f4e9c", 0, 6, "rflbt"); s.band("arm", 1, 2, "#e2ae3c"); s.band("arm", 1, 6, "#e2ae3c")
    s.band("arm", 0, 9, "#e2ae3c")
    s.fill("leg", 1, "#1f4e9c", 0, 10, "rflb"); s.band("leg", 1, 9, "#e2ae3c"); s.fringe("leg", 1, "#f3ead2", 10); s.band("leg", 1, 4, "#5f93d8")
    return s


def poetess():
    s = Skin(3, True)
    base(s, "#e0ac82", "#5b2a86", "#472069", "#e0b04a", 11, 9)
    s.art("head", 0, "f", ["", "", "", ".kk..kk.", ".wv..vw.", ".p....p.", "...mm...", ""],
          dict(k="#2a1620", w="#ffffff", v="#6a3fa8", p="#e59a83", m="#b8434f"))
    veil = "#8a4fc0"
    s.fill("head", 1, veil, faces="rlbt"); s.fill("head", 1, veil, 0, 1, "f"); s.fill("head", 1, veil, 7, 7, "f")
    for y in range(2, 7): s.put("head", 1, "f", 0, y, veil, .9); s.put("head", 1, "f", 7, y, veil, .9)
    s.band("head", 1, 1, "#e0b04a"); s.put("head", 1, "f", 3, 1, "#36c9b4"); s.put("head", 1, "f", 4, 1, "#36c9b4")
    s.fill("body", 1, veil, 0, 2); s.fringe("body", 1, veil, 3)
    s.fill("body", 1, veil, 0, 8, "b"); s.band("body", 1, 8, "#e0b04a", "b")
    s.art("body", 0, "f", ["", "", "", "...gg...", "..g..g..", "...gg...", "gggttggg", "...gg...", "..g..g..", ".g.gg.g.", "...gg...", "...gg..."], dict(g="#e0b04a", t="#36c9b4"))
    s.band("body", 0, 6, "#e0b04a", "rlb")
    s.fill("arm", 1, "#5b2a86", 4, 9, "rflb"); s.band("arm", 1, 9, "#e0b04a"); s.band("arm", 1, 7, "#8a4fc0")
    s.fill("leg", 1, "#5b2a86", 0, 10, "rflb"); s.band("leg", 1, 10, "#e0b04a")
    for f in "rflb":
        for x, y in ((1, 3), (2, 6), (0, 8)): s.put("leg", 1, f, x, y, "#f2d58a")
    return s


def shadow_ninja():
    s = Skin(4)
    base(s, "#e3b48c", "#23232e", "#1b1b24", "#101016", 9, 11)
    s.fill("head", 0, "#1e1e28", faces="rlbtm"); s.fill("head", 0, "#1e1e28", 0, 2, "f"); s.fill("head", 0, "#1e1e28", 5, 7, "f")
    s.art("head", 0, "f", ["", "", "", "kkk..kkk", ".wr..rw."], dict(k="#6b4a35", w="#ffffff", r="#d3202c"))
    s.band("head", 1, 2, "#c4202b"); s.put("head", 1, "f", 3, 2, "#c9ccd6"); s.put("head", 1, "f", 4, 2, "#c9ccd6")
    s.art("head", 1, "b", ["", "", "", "..r.r...", "..r..r..", ".r...r..", ".r......"], dict(r="#c4202b"))
    s.art("body", 0, "f", ["g......g", "gg....gg", ".gg..gg.", "..gggg..", "...gg...", "", "", "", "rrrrrrrr", "..rr....", "..r.....", "..r....."], dict(g="#434356", r="#c4202b"))
    s.band("body", 0, 8, "#c4202b", "rlb")
    s.art("body", 1, "b", ["g......g", "wg....gw", ".sw..ws.", "..swws..", "...ss...", "..swws..", ".sw..ws.", "sw....ws"], dict(g="#c4202b", w="#d8dce6", s="#8d93a5"))
    s.fill("arm", 1, "#3a3a4c", 6, 9, "rflb"); s.band("arm", 1, 7, "#c4202b")
    s.fill("arm", 1, "#3a3a4c", 0, 2, "rflbt")
    s.fill("leg", 1, "#3a3a4c", 7, 9, "rflb"); s.band("leg", 1, 8, "#c4202b")
    return s


def ice_mage():
    s = Skin(5)
    base(s, "#b9dcee", "#2c6fb3", "#235a94", "#dff4ff", 10, 9)
    s.fill("head", 0, "#f2fbff", faces="bt"); s.fill("head", 0, "#f2fbff", 0, 4, "rl")
    s.art("head", 0, "f", ["hhhhhhhh", "hh.hh.hh", "h......h", ".hh..hh.", ".wc..cw.", "........", "hhhmmhhh", "hhhhhhhh"],
          dict(h="#f2fbff", w="#ffffff", c="#13a9e8", m="#7fa9c4"))
    hood = "#1d4f8c"
    s.fill("head", 1, hood, faces="rlbt"); s.fill("head", 1, "#e8f8ff", 0, 0, "f")
    for y in range(1, 8): s.put("head", 1, "f", 0, y, "#e8f8ff"); s.put("head", 1, "f", 7, y, "#e8f8ff")
    s.put("head", 1, "f", 3, 0, "#38d3ff"); s.put("head", 1, "f", 4, 0, "#38d3ff")
    s.art("head", 1, "b", ["", "...c....", ".c.c.c..", "..ccc...", ".c.c.c..", "...c...."], dict(c="#9be8ff"))
    s.art("body", 1, "f", ["wwwwwwww", "w.w..w.w", "..w..w..", "", "", "", "", "", "", "..w..w..", "..w..w..", "..w..w.."], dict(w="#e8f8ff"))
    s.art("body", 0, "f", ["", "", "...cc...", "..cwwc..", "..cwwc..", "...cc...", "", "", "", "", "", ""], dict(c="#38d3ff", w="#e6fbff"))
    s.band("body", 0, 7, "#cfeefb"); s.band("body", 1, 0, "#e8f8ff", "rlb")
    s.art("body", 0, "b", ["", "...c....", ".c.c.c..", "..ccc...", ".cccccc.", "..ccc...", ".c.c.c..", "", "", "", "", "wwwwwwww"], dict(c="#7fdcff", w="#e8f8ff"))
    s.fill("arm", 1, "#2c6fb3", 5, 9, "rflb"); s.band("arm", 1, 9, "#e8f8ff"); s.fringe("arm", 1, "#7fdcff", 8)
    s.fill("leg", 1, "#2c6fb3", 0, 9, "rflb"); s.band("leg", 1, 9, "#e8f8ff"); s.fringe("leg", 1, "#7fdcff", 8)
    return s


def lava_golem():
    s = Skin(6)
    for p in ("head", "body", "arm", "leg"): s.fill(p, 0, "#3a3034", noise=.18)
    hot = ["#ff5a12", "#ff8a1c", "#ffc53a"]
    for p in ("head", "body", "armR", "armL", "legR", "legL"):  # glowing cracks
        for f in "rflb":
            if p == "head" and f == "f": continue
            _, _, w, h = s.rect(p, 0, f)
            for _ in range(2 if w == 8 else 1):
                x = s.rng.randrange(w)
                for y in range(s.rng.randrange(3), h):
                    s.put(p, 0, f, x, y, s.rng.choice(hot))
                    if s.rng.random() < .55:
                        x = max(0, min(w - 1, x + s.rng.choice((-1, 1)))); s.put(p, 0, f, x, y, hot[0])
    s.art("head", 0, "f", ["", "..o.....", ".kko.kk.", ".yyk.yy.", ".oyk.yo.", "...kk...", ".oyoyoy.", "..o.oo.."],
          dict(o="#ff5a12", y="#ffd95a", k="#1c1518"))
    s.art("body", 0, "f", ["", "...oo...", "..oyyo..", ".oywwyo.", ".oywwyo.", "..oyyo..", "...oo..."], dict(o="#ff5a12", y="#ffb52e", w="#fff2b0"))
    s.fill("arm", 0, "#ff6a18", 10, 11, "rflbm", noise=.15); s.fill("leg", 0, "#ff6a18", 11, 11, "rflbm", noise=.15)
    s.fill("arm", 1, "#4c4145", 0, 3, "rflbt", noise=.18); s.fringe("arm", 1, "#4c4145", 4)
    s.fill("body", 1, "#4c4145", 0, 1, "rlb", noise=.18)
    for f in "rflb":                                       # flame crest
        for x in range(8):
            for y in range(s.rng.randrange(1, 3)): s.put("head", 1, f, x, y, hot[2 - y])
    for x in range(8):
        for y in range(8): s.put("head", 1, "t", x, y, s.rng.choice(hot))
    return s


def astronaut():
    s = Skin(7)
    base(s, "#e8b893", "#eef1f5", "#eef1f5", "#5b6472", 10, 11)
    s.fill("head", 0, "#5a3520", faces="rlbt")
    s.art("head", 0, "f", ["hhhhhhhh", "hhh..hhh", "", ".kk..kk.", ".wb..bw.", "", "..mmmm..", ""], dict(h="#5a3520", k="#5a3520", w="#ffffff", b="#2c6fd1", m="#b5625a"))
    s.fill("head", 1, "#f7f9fb", faces="rlbtm")
    s.fill("head", 1, "#f7f9fb", 0, 0, "f"); s.fill("head", 1, "#f7f9fb", 7, 7, "f")
    for y in range(1, 7): s.put("head", 1, "f", 0, y, "#ff8a2b"); s.put("head", 1, "f", 7, y, "#ff8a2b")
    s.art("head", 1, "f", ["", "", ".cc.....", ".c......"], dict(c="#c9f1ff"))
    for f in "rl": s.art("head", 1, f, ["", "", "", "..gggg..", "..goog..", "..gggg.."], dict(g="#8c97a8", o="#ff8a2b"))
    s.fill("arm", 0, "#5b6472", 9, 11, "rflbm")
    s.art("body", 1, "f", ["", "o......o", "o.gggg.o", "o.grbg.o", "..gygg..", "..gggg..", "", "oooooooo"], dict(o="#ff8a2b", g="#7b8697", r="#e23b3b", b="#36a3ff", y="#5fe07a"))
    s.fill("body", 1, "#c3cad4", 0, 9, "b")
    s.art("body", 1, "b", ["", ".gg..gg.", ".gg..gg.", ".gg..gg.", ".gg..gg.", "...oo...", ".rrwwbb.", ".rrwwbb."], dict(g="#8793a5", o="#ff8a2b", r="#e23b3b", w="#ffffff", b="#2c6fd1"))
    s.band("body", 1, 7, "#ff8a2b", "rl")
    for p, y in (("arm", 3), ("arm", 8), ("leg", 3), ("leg", 9)): s.band(p, 1, y, "#ff8a2b")
    s.fill("leg", 1, "#d5dbe3", 5, 6, "f")
    s.art("armL", 1, "l", ["", ".rb.", "", ], dict(r="#e23b3b", b="#2c6fd1"))
    return s


def neon_gamer():
    s = Skin(8, True)
    base(s, "#f0c3a0", "#2a2540", "#1c1a2c", "#f4f4fb", 10, 10)
    hair = "#ff4fa3"
    s.fill("head", 0, hair, faces="rlbt")
    s.art("head", 0, "f", ["hhhhhhhh", "hhhhchhh", "hh.hc.hh", "h......h", ".wc..cw.", ".p....p.", "...mm...", ""],
          dict(h=hair, c="#19d9e6", w="#ffffff", p="#f29a9a", m="#c24a63"))
    s.fill("head", 1, hair, 0, 7, "bt"); s.fill("head", 1, "#19d9e6", 6, 7, "b"); s.fill("head", 1, hair, 0, 0, "f")
    for f, xs in (("r", (0, 1, 2)), ("l", (5, 6, 7))):
        for x in xs:
            for y in range(8): s.put("head", 1, f, x, y, hair if y < 6 else "#19d9e6")
    for f in "rl": s.art("head", 1, f, ["...kk...", "...kk...", "..kkkk..", "..kcck..", "..kcck..", "..kkkk.."], dict(k="#15131f", c="#35f2ff"))
    for x in range(8): s.put("head", 1, "t", x, 3, "#15131f"); s.put("head", 1, "t", x, 4, "#15131f")
    s.fill("body", 1, "#2a2540", 0, 10)
    s.art("body", 1, "f", ["cc.ww.cc", "...ww...", "..w..w..", "", ".cccccc.", ".cpccgc.", ".cccccc.", ".cc..cc.", "", "", "pppppppp"], dict(c="#35f2ff", w="#f4f4fb", p="#ff4fa3", g="#ffe14d"))
    s.fill("body", 1, "#3a3358", 0, 3, "b"); s.band("body", 1, 10, "#ff4fa3", "rlb")
    s.art("body", 1, "b", ["", "", "", "", "", "..c..c..", "...cc...", "...cc...", "..c..c.."], dict(c="#35f2ff"))
    s.fill("arm", 1, "#2a2540", 0, 10, "rflbt"); s.band("arm", 1, 10, "#ff4fa3")
    for y in range(10): s.put("arm", 1, "r", 1, y, "#35f2ff")
    for y in range(9): s.put("leg", 0, "r", 1, y, "#ff4fa3")
    s.band("leg", 0, 11, "#35f2ff")
    return s


def forest_archer():
    s = Skin(9, True)
    base(s, "#e9bf98", "#3f7a3c", "#6d4a2c", "#4a2f1b", 7, 5)
    hair = "#d8a23e"
    s.fill("head", 0, hair, faces="rlbt")
    s.art("head", 0, "f", ["hhhhhhhh", "hhhhhhhh", "hh....hh", "hkk..kkh", ".wg..gw.", "...n....", "...mm...", ""],
          dict(h=hair, k="#a8762a", w="#ffffff", g="#2f9e4f", n="#d8a47c", m="#b85d56"))
    for f, xs in (("r", (4, 3, 2)), ("l", (3, 4, 5))):
        for i, x in enumerate(xs): s.put("head", 1, f, x, 4 - (i > 0), "#e9bf98"); s.put("head", 0, f, x, 4, "#e9bf98")
    hood = "#2f5f31"
    s.fill("head", 1, hood, 0, 1); s.fill("head", 1, hood, 0, 7, "b"); s.fill("head", 1, hood, 0, 0, "f")
    for x in range(8):
        for y in range(8): s.put("head", 1, "m", x, y, None)
        s.put("head", 1, "f", x, 1, "#7fc06a" if x % 2 else None)
    s.art("body", 0, "f", ["l.w..w.l", ".l.ww...", "..l.....", "...l....", "....l...", ".....l..", "......l.", "bbbyybbb", "........", "g.g.g.g.", "pgpgpgpg", "pppppppp"],
          dict(l="#5a3a20", w="#f0e3c0", b="#5a3a20", y="#e2b84a", g="#5da04f", p="#6d4a2c"))
    s.band("body", 0, 7, "#5a3a20", "rlb")
    s.fill("body", 1, hood, 0, 1, "rlb")
    s.art("body", 1, "b", ["..rwrw..", "..wrwr..", "..bbbb..", "..bybb..", "..bbbb..", "..bbyb..", "..bbbb..", "..bbbb.."], dict(r="#c94a3b", w="#f3f0e4", b="#7a4d28", y="#e2b84a"))
    s.fill("arm", 1, hood, 0, 2, "rflbt"); s.fringe("arm", 1, "#7fc06a", 3)
    s.fill("arm", 0, "#5a3a20", 7, 9, "rflb"); s.band("arm", 0, 8, "#e2b84a")
    s.fill("leg", 1, "#3f7a3c", 0, 1, "rflb"); s.fringe("leg", 1, "#5da04f", 2)
    s.band("leg", 1, 7, "#8a6038")
    return s


def pirate():
    s = Skin(10)
    base(s, "#d99f72", "#f0e9d8", "#2b2f3d", "#2a1b12", 7, 9)
    hair = "#8c3f1c"
    s.fill("head", 0, hair, faces="b"); s.fill("head", 0, hair, 0, 7, "rl", x0=0, x1=7)
    s.art("head", 0, "f", ["", "", "", ".hhkkkkk", ".wb.kkk.", "...nnk..", ".hhhhhh.", "hhhmmhhh"],
          dict(h=hair, k="#15131a", w="#ffffff", b="#2b7fb8", n="#c48459", m="#7d3a30"))
    s.fill("head", 0, "#c48c60", 3, 5, "rl", x0=3, x1=4)
    s.fill("head", 1, "#1d1b26", 0, 2); s.band("head", 1, 2, "#e0b04a")
    for x in range(8):
        for y in range(8): s.put("head", 1, "m", x, y, None)
    s.art("head", 1, "f", [".wwwwww.", "..wkkw..", "ggg..ggg"], dict(w="#f2f2f2", k="#1d1b26", g="#e0b04a"))
    coat = "#9c2430"
    s.fill("body", 1, coat, faces="rlb"); s.fill("body", 1, coat, faces="f", x0=0, x1=1); s.fill("body", 1, coat, faces="f", x0=6, x1=7)
    for y in range(12): s.put("body", 1, "f", 1, y, "#e0b04a"); s.put("body", 1, "f", 6, y, "#e0b04a")
    s.art("body", 0, "f", ["..s..s..", "..wsw...", "", "", "", "", "", "..kkkk..", "..kyyk.."], dict(s="#d99f72", w="#c9bfa8", k="#2a1b12", y="#e0b04a"))
    s.art("body", 1, "b", ["", "", "", "", "", "", "", "gggggggg", "...kk...", "...kk...", "...kk...", "...kk..."], dict(g="#e0b04a", k="#6d1620"))
    s.fill("arm", 1, coat, 0, 8, "rflbt"); s.band("arm", 1, 0, "#e0b04a"); s.fill("arm", 1, "#e0b04a", 7, 8, "rflb")
    s.fill("leg", 1, coat, 0, 4, "rb"); s.band("leg", 1, 4, "#e0b04a", "rb")
    s.fill("leg", 1, "#4a3020", 7, 7, "rflb")
    return s


SKINS = [  # id, English name (shown in game), Arabic name (preview), painter
    ("desert_knight", "Desert Knight", "فارس الصحراء", desert_knight),
    ("babylon_king", "King of Babylon", "ملك بابل", babylon_king),
    ("poetess", "The Poetess", "الشاعرة", poetess),
    ("shadow_ninja", "Shadow Ninja", "نينجا الظل", shadow_ninja),
    ("ice_mage", "Ice Mage", "ساحر الجليد", ice_mage),
    ("lava_golem", "Lava Golem", "عملاق الحمم", lava_golem),
    ("astronaut", "Astronaut", "رائد الفضاء", astronaut),
    ("neon_gamer", "Neon Gamer", "لاعبة النيون", neon_gamer),
    ("forest_archer", "Forest Archer", "رامية الغابة", forest_archer),
    ("pirate", "Pirate Captain", "قبطان القراصنة", pirate),
]


def render(s, yaw, scale=9):
    """Orthographic 3D render of the skin, both layers."""
    ss = 2; k = scale * ss
    W, H = 22 * k, 38 * k
    aw = s.size("armR")[0]
    # character's right side is -x, front is +z, y up
    org = {"head": (-4, 24, -4), "body": (-4, 12, -2), "armR": (-4 - aw, 12, -2), "armL": (4, 12, -2), "legR": (-4, 0, -2), "legL": (0, 0, -2)}
    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(14)), math.sin(math.radians(14))
    quads = []
    for part, (ox, oy, oz) in org.items():
        w, h, d = s.size(part); c = (ox + w / 2, oy + h / 2, oz + d / 2)
        for layer in (0, 1):
            g = 0 if not layer else (.5 if part == "head" else .25)
            for f in FACES:
                u, v, fw, fh = s.rect(part, layer, f)
                def P(a, b):
                    p = {"f": (ox + a, oy + h - b, oz + d), "b": (ox + w - a, oy + h - b, oz),
                         "r": (ox, oy + h - b, oz + a), "l": (ox + w, oy + h - b, oz + d - a),
                         "t": (ox + a, oy + h, oz + b), "m": (ox + a, oy, oz + b)}[f]
                    x, y, z = (c[i] + (p[i] - c[i]) * (1 + 2 * g / (w, h, d)[i]) for i in range(3))
                    y -= 16
                    x, z = x * cy + z * sy, -x * sy + z * cy
                    y, z = y * cp - z * sp, y * sp + z * cp
                    return x, y, z
                for b in range(fh):
                    for a in range(fw):
                        col = s.im.getpixel((u + a, v + b))
                        if not col[3]: continue
                        q = [P(a, b), P(a + 1, b), P(a + 1, b + 1), P(a, b + 1)]
                        lit = {"f": 1, "b": 1, "t": 1.08, "m": .6}.get(f, .8)
                        quads.append((sum(p[2] for p in q) / 4 + layer * .3, q, tuple(min(255, int(x * lit)) for x in col[:3])))
    im = Image.new("RGBA", (W, H)); dr = ImageDraw.Draw(im)
    for _, q, col in sorted(quads, key=lambda t: t[0]):
        dr.polygon([(W / 2 + x * k, H / 2 - y * k) for x, y, _ in q], fill=col + (255,))
    return im.resize((W // ss, H // ss), Image.LANCZOS)


def preview(built, path):
    cw, ch = 400, 440
    sheet = Image.new("RGB", (cw * 5, ch * 2), "#e9e4d8"); dr = ImageDraw.Draw(sheet)
    font = ImageFont.truetype("DejaVuSans-Bold.ttf", 25)
    small = ImageFont.truetype("DejaVuSans.ttf", 17)
    for i, ((_, en, ar, _), s) in enumerate(zip(SKINS, built)):
        x, y = i % 5 * cw, i // 5 * ch
        dr.rectangle((x + 8, y + 8, x + cw - 9, y + ch - 9), fill="#f7f4ec")
        for j, yaw in enumerate((-28, 152)):
            r = render(s, yaw); sheet.paste(r, (x + 3 + j * 196, y + 10), r)
        dr.text((x + cw / 2, y + 372), ar, "#2b2622", font, "mm")
        dr.text((x + cw / 2, y + 406), en, "#6d645a", small, "mm")
    sheet.save(path)


def main():
    (PACK / "texts").mkdir(parents=True, exist_ok=True)
    built, entries, lang = [], [], ["skinpack.QasedaSkins=Qaseda Skins"]
    for sid, en, _, fn in SKINS:
        s = fn(); s.im.save(PACK / f"{sid}.png"); built.append(s)
        entries.append({"localization_name": sid, "texture": f"{sid}.png", "type": "free",
                        "geometry": "geometry.humanoid.customSlim" if s.slim else "geometry.humanoid.custom"})
        lang.append(f"skin.QasedaSkins.{sid}={en}")
    dump = lambda name, o: (PACK / name).write_text(json.dumps(o, indent=2) + "\n")
    dump("skins.json", {"serialize_name": "QasedaSkins", "localization_name": "QasedaSkins", "skins": entries})
    dump("manifest.json", {"format_version": 1,
         "header": {"name": "Qaseda Skins", "uuid": "7c1e0d52-6f0a-4b7e-9a53-2d8f4b1c6e01", "version": VERSION},
         "modules": [{"type": "skin_pack", "uuid": "b94f2a37-18cd-4e60-8f1b-5a7de3029c42", "version": VERSION}]})
    dump("texts/languages.json", ["en_US"])
    (PACK / "texts/en_US.lang").write_text("\n".join(lang) + "\n")
    with zipfile.ZipFile(ROOT / "QasedaSkins.mcpack", "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(PACK.rglob("*")):
            if f.is_file(): z.write(f, f.relative_to(PACK))
    preview(built, ROOT / "preview.png")


if __name__ == "__main__":
    main()
