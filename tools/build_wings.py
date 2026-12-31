#!/usr/bin/env python3
"""Builds the Qaseda Wings add-on: animated back pieces worn over any skin.

Usage: python3 tools/build_wings.py   (needs Pillow and numpy)

Each piece is an off-hand item (behavior pack) with an attachable (resource
pack) whose model hangs off the player's "body" bone, so it shows on the back.
Pieces are woven at the Wing Loom block, which also paints flags on vanilla
elytra; see tools/loom/main.js and tools/loom_art.py.
Bedrock axes: +x is the player's left, +z is behind the player. Pieces are
authored for the left side and mirrored.
"""
import json, math, os, random, shutil, sys, zipfile
from multiprocessing import Pool
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import build_skins as skins
import loom_art as loom
import loom_ui

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "QasedaWings"
VERSION, ENGINE = [1, 2, 0], [1, 26, 70]   # engine follows tools/loom/vanilla_player.json
rng = random.Random(7)
T = "q.life_time"


# ---------- painting ----------
def rgb(c): return skins.rgb(c) if isinstance(c, str) else c
def mix(a, b, t): return tuple(round(x + (y - x) * t) for x, y in zip(rgb(a), rgb(b)))
def shade(c, k): return tuple(max(0, min(255, round(x * k))) for x in rgb(c))


def solid(w, h, c, a=255, noise=.06):
    im = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w): im.putpixel((x, y), shade(c, 1 + rng.uniform(-noise, noise)) + (a,))
    return im


def feather(w, h, top, tip, a=255, tip_len=.35):
    im = Image.new("RGBA", (w, h))
    for y in range(h):
        t = max(0, (y / max(1, h - 1) - (1 - tip_len)) / tip_len)
        for x in range(w):
            if y == h - 1 and w > 2 and x in (0, w - 1): continue
            k = 1.1 if x == w // 2 else 1 - .1 * (x == w - 1)
            im.putpixel((x, y), shade(mix(top, tip, t), k * (1 + rng.uniform(-.04, .04))) + (a,))
    return im


def grid(rows, pal, a=255):
    w = max(map(len, rows)); im = Image.new("RGBA", (w, len(rows)))
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch in pal: im.putpixel((x, y), rgb(pal[ch]) + (a,))
    return im


def shaped(w, h, inside, colour):
    """Rasterise a silhouette: inside(x, y) -> bool, colour(x, y) -> (r, g, b[, a])."""
    im = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w):
            if inside(x + .5, y + .5):
                c = colour(x + .5, y + .5); im.putpixel((x, y), tuple(c) + ((255,) if len(c) == 3 else ()))
    return im


def neg(e): return -e if isinstance(e, (int, float)) else f"-({e})"


# ---------- model ----------
class Model:
    def __init__(self):
        still = lambda parent, y: dict(parent=parent, pivot=(0, y, 0), rot=(0, 0, 0), anim={}, cubes=[])
        self.bones = {"root": still(None, 0), "waist": still("root", 12), "body": dict(parent="waist", pivot=(0, 24, 0), rot=(0, 0, 0), anim={}, cubes=[])}
        self.arts = []

    def bone(self, name, pivot, rot=(0, 0, 0), parent="body", **anim):
        self.bones[name] = dict(parent=parent, pivot=pivot, rot=rot, anim=anim, cubes=[]); return name

    def box(self, bone, origin, size, art=None, side="#888888", rot=(0, 0, 0), pivot=None, glow=255, top=None):
        """art covers the back/front; `side` colours the thin faces. Size z of 0 makes a flat sheet."""
        w, h, d = size; W, H, D = (max(1, math.ceil(v)) for v in size)
        art = art or solid(W, H, side, glow)
        faces = {"north": (art, 0), "south": (art, 1)}
        if d:
            s = solid(D, H, shade(side, .85), glow); t = solid(W, D, top or shade(side, 1.1), glow)
            faces.update(east=(s, 0), west=(s, 1), up=(t, 0), down=(t, 0))
        self.bones[bone]["cubes"].append(dict(o=origin, s=size, faces=faces, rot=rot, pivot=pivot or origin))

    def mirror(self, *left):
        """Duplicate left-side bones '<n>_l' as '<n>_r' with x flipped."""
        flip = lambda n: n[:-2] + "_r" if n.endswith("_l") else n
        for n in left:
            b = self.bones[n]; px, py, pz = b["pivot"]; rx, ry, rz = b["rot"]
            anim = {k: ([v[0], neg(v[1]), neg(v[2])] if k == "rotation" else v) for k, v in b["anim"].items()}
            cubes = []
            for c in b["cubes"]:
                (x, y, z), (w, h, d) = c["o"], c["s"]; f = dict(c["faces"])
                for k in f: f[k] = (f[k][0], 1 - f[k][1])
                if "east" in f: f["east"], f["west"] = f["west"], f["east"]
                a, p = c["rot"], c["pivot"]
                cubes.append(dict(o=(-x - w, y, z), s=c["s"], faces=f, rot=(a[0], -a[1], -a[2]), pivot=(-p[0], p[1], p[2])))
            self.bones[flip(n)] = dict(parent=flip(b["parent"]), pivot=(-px, py, pz), rot=(rx, -ry, -rz), anim=anim, cubes=cubes)

    def pack(self):
        """Shelf-pack every distinct face image into one atlas."""
        ims = {id(f[0]): f[0] for b in self.bones.values() for c in b["cubes"] for f in c["faces"].values()}
        side = 64
        while True:
            pos, x, y, row, ok = {}, 0, 0, 0, True
            for k, im in sorted(ims.items(), key=lambda t: (-t[1].height, -t[1].width)):
                if x + im.width > side: x, y, row = 0, y + row, 0
                if y + im.height > side or im.width > side: ok = False; break
                pos[k] = (x, y); x += im.width; row = max(row, im.height)
            if ok: break
            side *= 2
        self.atlas = Image.new("RGBA", (side, side)); self.pos = pos
        for k, im in ims.items(): self.atlas.paste(im, pos[k])

    def uv(self, face):
        im, flipped = face; x, y = self.pos[id(im)]
        return ([x + im.width, y], [-im.width, im.height]) if flipped else ([x, y], [im.width, im.height])

    def geometry(self, gid):
        r = lambda v: [round(x, 3) for x in v]; bones = []
        for n, b in self.bones.items():
            o = {"name": n, "pivot": r(b["pivot"])}
            if b["parent"]: o["parent"] = b["parent"]
            if any(b["rot"]): o["rotation"] = r(b["rot"])
            cs = []
            for c in b["cubes"]:
                e = {"origin": r(c["o"]), "size": r(c["s"])}
                if any(c["rot"]): e["pivot"], e["rotation"] = r(c["pivot"]), r(c["rot"])
                e["uv"] = {k: dict(zip(("uv", "uv_size"), self.uv(f))) for k, f in c["faces"].items()}
                cs.append(e)
            if cs: o["cubes"] = cs
            bones.append(o)
        return {"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": gid,
                "texture_width": self.atlas.width, "texture_height": self.atlas.height,
                "visible_bounds_width": 6, "visible_bounds_height": 5, "visible_bounds_offset": [0, 1.5, 0]}, "bones": bones}]}

    def animation(self):
        return {"loop": True, "bones": {n: b["anim"] for n, b in self.bones.items() if b["anim"]}}


def flap(speed, amp, phase=0, air=1.2):
    """Oscillation that grows in the air (v.air) and calms down when sneaking (v.fold)."""
    return f"math.sin({T} * {speed} - {phase}) * {amp} * (1 + v.air * {air}) * (1 - v.fold * 0.7)"


def shoulder(m, pivot, speed=90, amp=11, back=24, lift=0, name="wing"):
    # negative y rotation sweeps the left wing backwards
    return m.bone(f"{name}_l", pivot, (0, -back, -lift), rotation=[0, f"{flap(speed, amp)} - v.fold * 30", f"{flap(speed, amp * .35, 50)}"])


def membrane(m, art, hinge, top, speed, amp, split, back=24, lift=0, name="wing", speed2=None):
    """Two-panel wing from one drawing whose column 0 is the hinge."""
    x, z = hinge[0], hinge[2]
    a = shoulder(m, hinge, speed, amp, back, lift, name)
    b = m.bone(f"{name}tip_l", (x + split, top, z), (0, 0, 0), a, rotation=[0, f"{flap(speed, amp * .9, 55)} - v.fold * 15", 0])
    m.box(a, (x, top - art.height, z), (split, art.height, 0), art.crop((0, 0, split, art.height)))
    m.box(b, (x + split, top - art.height, z), (art.width - split, art.height, 0), art.crop((split, 0, art.width, art.height)))
    return a, b


# ---------- pieces ----------
def feathered(m, arm, long1, long2, tip, cover, lift=10):
    a = shoulder(m, (1.5, 21, 2.8), 90, 11, 24, lift)
    b = m.bone("mid_l", (9.5, 25, 2.8), (0, 0, -6), a, rotation=[0, flap(90, 8, 50), flap(90, 4, 50)])
    c = m.bone("tip_l", (17.5, 27.5, 2.8), (0, 0, 4), b, rotation=[0, flap(90, 9, 95), flap(90, 5, 95)])
    # limb, rising outward
    m.box(a, (1.5, 20, 2.4), (9, 2, 1.4), side=arm, rot=(0, 0, -26), pivot=(1.5, 21, 2.8))
    m.box(b, (9.5, 24, 2.4), (8.5, 2, 1.4), side=arm, rot=(0, 0, -17), pivot=(9.5, 25, 2.8))
    m.box(c, (17.5, 26.7, 2.4), (6, 1.6, 1.2), side=arm, rot=(0, 0, 8), pivot=(17.5, 27.5, 2.8))
    def row(bone, x0, y0, dx, dy, n, l0, dl, ang, da, z, w, col, tp):
        for i in range(n):
            L = round(l0 + dl * i); x, y = x0 + dx * i, y0 + dy * i
            m.box(bone, (x - w / 2, y - L, z + .12 * (i % 2)), (w, L, .5), feather(w, L, col, tp), col, (0, 0, -(ang + da * i)), (x, y, z))
    row(a, 3, 21.5, 2.3, 1.1, 4, 11, 1.6, 2, 4, 2.9, 3, long1, tip)
    row(b, 11, 25, 2.3, .7, 4, 17, 1.2, 16, 5, 2.9, 3, long1, tip)
    row(c, 19, 27.6, 1.7, -.2, 4, 20, -1.6, 36, 11, 2.9, 3, long1, tip)
    row(a, 3, 21.5, 2.3, 1.1, 4, 7, .7, 2, 4, 3.5, 3, long2, cover)
    row(b, 11, 25, 2.3, .7, 4, 9, .5, 16, 5, 3.5, 3, long2, cover)
    row(c, 19, 27.6, 1.7, -.2, 3, 10, -1, 36, 11, 3.5, 3, long2, cover)
    m.mirror("wing_l", "mid_l", "tip_l")


def falcon(m): feathered(m, "#c98a1e", "#f6e7c1", "#e9b23c", "#a8322e", "#fff3cf")


def babylon(m):
    feathered(m, "#e2ae3c", "#1f4e9c", "#e2ae3c", "#5f93d8", "#fff0b8", lift=0)
    n = 27; c = n / 2
    def polar(x, y): return math.hypot(x - c, y - c), math.degrees(math.atan2(y - c, x - c)) % 45
    def sun_in(x, y):
        r, a = polar(x, y); ray = abs(a - 22.5)
        return 6.2 < r < 8.8 or (8.8 <= r < 13.4 and ray > 22.5 - (13.8 - r) * 2.6) or (8.8 <= r < 11 and ray < 5)
    def sun_col(x, y):
        r, _ = polar(x, y)
        return ((47, 127, 224) if 7 < r < 7.9 else mix("#fff0b0", "#e29a22", (r - 6) / 7.5)) + (40,)
    h = m.bone("halo", (0, 29, 4.6), rotation=[0, 0, f"{T} * 45"])
    m.box(h, (-n / 2, 29 - n / 2, 4.6), (n, n, 0), shaped(n, n, sun_in, sun_col))
    h2 = m.bone("halo_in", (0, 29, 5.2), rotation=[0, 0, f"-{T} * 90"])
    s = grid(["....w....", "....y....", "..y.y.y..", "...yyy...", "wyyywyyyw", "...yyy...", "..y.y.y..", "....y....", "....w...."], dict(y="#ffc94a", w="#ffffff"), 20)
    m.box(h2, (-4.5, 24.5, 5.2), (9, 9, 0), s)


def butterfly(m):
    def wing(w, h, pts, edge, inner, core):
        mask = Image.new("L", (w * 4, h * 4)); ImageDraw.Draw(mask).polygon([(x * 4, y * 4) for x, y in pts], fill=255)
        ins = lambda x, y: 0 <= x < w and 0 <= y < h and mask.getpixel((int(x * 4), int(y * 4))) > 0
        def col(x, y):
            rim = not all(ins(x + i, y + j) for i, j in ((1.5, 0), (-1.5, 0), (0, 1.5), (0, -1.5)) if x + i > 0)
            ang = math.degrees(math.atan2(y - h * core[1], x)) % 18
            if rim: return rgb(edge) if (int(x) + int(y)) % 4 else rgb("#ffe9a8") + (30,)
            if ang < 3.2: return rgb("#e0b04a") + (90,)
            t = math.hypot(x / w, (y - h * core[1]) / h)
            return mix(inner[0], inner[1], min(1, t * 1.1)) + (70,)
        return shaped(w, h, ins, col)
    up = wing(24, 23, [(0, 16), (4, 8), (12, 1), (20, 0), (24, 4), (23, 11), (18, 17), (10, 20), (0, 22)], "#34145a", ("#f7a8ff", "#7a35d0"), (.85, .85))
    lo = wing(16, 18, [(0, 0), (9, 0), (15, 4), (16, 9), (12, 12), (12, 17), (9, 18), (7, 13), (0, 7)], "#34145a", ("#9ff5ea", "#5b3fd0"), (.1, .1))
    a = membrane(m, up, (1, 20, 2.9), 36, 90, 15, 13, 26, name="upper")
    b = membrane(m, lo, (1, 17, 3.3), 18, 90, 12, 9, 20, name="lower")
    m.mirror(*a, *b)


def webbed(w, h, skin1, skin2, bone, vein=None):
    """Bat/dragon membrane with scalloped trailing edge and finger bones."""
    top = lambda x: 8 - 8 * math.sin(min(1, x / (w * .5)) * math.pi / 2) + max(0, x - w * .5) ** 1.7 / (w * .6)
    tips = [(0, h * .62), (w * .34, h * .93), (w * .68, h * .97), (w - .5, h * .74)]
    def bottom(x):
        for (x0, y0), (x1, y1) in zip(tips, tips[1:]):
            if x <= x1 + .01:
                t = (x - x0) / (x1 - x0); return y0 + (y1 - y0) * t - math.sin(t * math.pi) * h * .2
        return tips[-1][1]
    elbow = (w * .42, top(w * .42) + .8)
    def seg(px, py, a, b):
        dx, dy = b[0] - a[0], b[1] - a[1]; t = max(0, min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / (dx * dx + dy * dy)))
        return math.hypot(px - a[0] - dx * t, py - a[1] - dy * t)
    def col(x, y):
        if y - top(x) < 1.7: return rgb(bone)
        if min(seg(x, y, elbow, p) for p in tips[1:]) < .75: return rgb(bone)
        if vein and rng.random() < .14: return rgb(vein) + (12,)
        return shade(mix(skin1, skin2, y / h), 1 + rng.uniform(-.05, .05))
    im = shaped(w, h, lambda x, y: top(x) <= y <= bottom(x), col)
    return im


def chain(m, name, start, n, length, widths, first, bend, sway, paint, flat=None, side="#444444", glow=255, speed=90, lag=35):
    """Segments growing along +y, each bending from the previous one."""
    parent, (x, y, z), names = "body", start, []
    base, tail = (name[:-2], name[-2:]) if name.endswith("_l") else (name, "")
    for i in range(n):
        w = widths[i]; d = flat or w; b = f"{base}{i}{tail}"
        rx, rz = sway if i else (sway[0] * .5, sway[1] * .5)
        m.bone(b, (x, y, z), first if i == 0 else bend, parent, rotation=[
            f"math.sin({T} * {speed} - {i * lag}) * {rx} * (1 + v.air * 0.4)", 0,
            f"math.cos({T} * {speed} - {i * lag + 25}) * {rz} * (1 + v.air * 0.4)"])
        W, H = math.ceil(w), math.ceil(length + .4)
        m.box(b, (x - w / 2, y, z - d / 2), (w, length + .4, d), paint(W, H, i), side, glow=glow)
        parent = b; y += length; names.append(b)
    return names


def shadow(m):
    art = webbed(26, 24, "#2a2a3a", "#7d1520", "#0e0e15", "#e0303c")
    m.mirror(*membrane(m, art, (1, 21, 2.8), 30, 90, 14, 13, 26, 6))
    def cloth(w, h, i):
        im = solid(w, h, mix("#d3202c", "#6d0f18", i / 6))
        if i == 5: im.putpixel((0, 0), (0,) * 4); im.putpixel((w - 1, 0), (0,) * 4)
        return im
    names = chain(m, "scarf_l", (1.6, 23, 3.2), 6, 4, [3] * 6, (-118, 0, 14), (3, 0, 0), (11, 7), cloth, .5, "#a81824", lag=45)
    m.mirror(*names)


def ice(m):
    shards = [(6, 32, 11, 38, 3), (10, 29, 15, 56, 4), (12, 24, 16, 78, 4), (10, 19, 13, 101, 3), (7, 15.5, 10, 124, 3)]
    names = []
    for i, (x, y, L, ang, w) in enumerate(shards):       # free-floating crystals
        art = shaped(w, L, lambda px, py, w=w, L=L: abs(px - w / 2) < min(w / 2, .6 + py * .7, .6 + (L - py) * 1.1),
                     lambda px, py, w=w, L=L: mix("#ffffff" if px < w / 2 else "#a6ecff", "#2f8fe0", (1 - py / L) * .75) + (60,))
        n = m.bone(f"shard{i}_l", (x * .55, y * .5 + 11, 3.4), (0, -22, ang), position=[0, f"math.sin({T} * 90 - {i * 50}) * 1.1", 0],
                   rotation=[0, f"{flap(90, 9, i * 30)} - v.fold * 25", flap(90, 4, i * 30)])
        px, py = x * .55, y * .5 + 11
        for turn in (0, 90):                             # two crossed sheets read as a solid crystal
            m.box(n, (px - w / 2, py + 2, 3.4), (w, L, 0), art, rot=(0, turn, 0), pivot=(px, py, 3.4))
        names.append(n)
    m.mirror(*names)
    flake = grid(["......w......", "....w.c.w....", ".....wcw.....", ".w....c....w.", "..w.c.c.c.w..", ".wcc.ccc.ccw.", "wccccc.cccccw", ".wcc.ccc.ccw.", "..w.c.c.c.w..", ".w....c....w.", ".....wcw.....", "....w.c.w....", "......w......"],
                 dict(w="#ffffff", c="#56d4ff"), 12)
    h = m.bone("flake", (0, 20, 4.6), rotation=[0, 0, f"{T} * 45"])
    m.box(h, (-6.5, 13.5, 4.6), (13, 13, 0), flake)


def dragon(m):
    art = webbed(31, 29, "#5a1410", "#ff7a1c", "#2a1f22", "#ffc53a")
    a, b = membrane(m, art, (1, 21, 2.8), 34, 90, 15, 15, 24, 8)
    m.box(b, (15.2, 33.5, 2.2), (1.2, 4, 1.2), side="#e8d9b8", rot=(0, 0, -20), pivot=(16, 34, 2.8))
    m.mirror(a, b)
    def scales(w, h, i):
        im = solid(w, h, "#3a2a2c", noise=.15)
        for y in range(0, h, 2): im.putpixel((w // 2, y), rgb("#ff7a1c") + (10,))
        return im
    n = chain(m, "tail", (0, 12.5, 1.5), 7, 4, [4, 3.5, 3, 2.6, 2.2, 1.8, 1.4], (-128, 0, 0), (9, 0, 0), (4, 13), scales, side="#3a2a2c", lag=40)
    tip = shaped(7, 7, lambda x, y: abs(x - 3.5) + abs(y - 3.5) < 3.8, lambda x, y: mix("#fff0a0", "#ff5a12", abs(x - 3.5) / 3.5) + (8,))
    m.box(n[-1], (-3.5, 12.5 + 27, 1.5), (7, 7, 0), tip)
    m.box(n[-1], (-.5, 12.5 + 27, -.5), (1, 5, 4), side="#ff8a1c", glow=8)


def jetpack(m):
    m.box("body", (-3, 13.5, 2.3), (6, 9, 1.5), grid(["gggggg", "gwwwwg", "gwbbwg", "gwbbwg", "gwwwwg", "goooog", "gwwwwg", "gwrywg", "gggggg"],
          dict(g="#5b6472", w="#d5dbe3", b="#36a3ff", o="#ff8a2b", r="#e23b3b", y="#5fe07a")), "#5b6472")
    t = m.bone("tank_l", (3.5, 18, 5))
    m.box(t, (1.4, 12, 3.6), (4, 11, 4), feather(4, 11, "#ffffff", "#c3cad4", tip_len=.6).resize((4, 11)), "#e8ecf1")
    m.bones[t]["cubes"][-1]["faces"]["north"] = m.bones[t]["cubes"][-1]["faces"]["south"] = (grid(["wwww", "wwww", "oooo", "wwwg", "wwwg", "wwwg", "wwwg", "wwwg", "oooo", "wwwg", "gggg"], dict(w="#f4f6f9", o="#ff8a2b", g="#c3cad4")), 0)
    m.box(t, (1.9, 23, 4.1), (3, 1.6, 3), side="#ff8a2b"); m.box(t, (1.9, 10.4, 4.1), (3, 1.6, 3), side="#3c4350")
    m.box(t, (5.4, 14, 5), (5, 5, .8), grid(["ww...", "wwww.", "woooo", "wwww.", "ww..."], dict(w="#e8ecf1", o="#ff8a2b")), "#c3cad4")
    f = m.bone("flame_l", (3.4, 10.4, 5.6), scale=[1, f"0.8 + math.sin({T} * 720) * 0.18 + math.sin({T} * 1170) * 0.12 + v.air * 0.9", 1])
    fl = grid(["ywwy", "ywwy", "oyyo", "oyyo", "royo", ".oy.", ".ro.", "..r."], dict(w="#ffffff", y="#ffe36b", o="#ff8a1c", r="#ff4a12"), 5)
    m.box(f, (1.4, 2.4, 5.6), (4, 8, 0), fl); m.box(f, (1.4, 2.4, 5.6), (4, 8, 0), fl, rot=(0, 90, 0), pivot=(3.4, 10.4, 5.6))
    m.mirror(t, f)
    for i, (r, y, s, col, sp) in enumerate(((13, 27, 4, "#e8a04a", 90), (16, 20, 3, "#36a3ff", -90), (11, 32, 2, "#d4d8e0", 180))):
        o = m.bone(f"orbit{i}", (0, y, 0), (8, i * 120, 0), rotation=[0, f"{T} * {sp}", 0])
        p = m.bone(f"planet{i}", (r, y, 0), (0, 0, 15), o, rotation=[0, f"{T} * 90", 0])
        m.box(p, (r - s / 2, y - s / 2, -s / 2), (s, s, s), side=col, glow=90)
        if i == 0:
            ring = shaped(9, 9, lambda a, b: 3.2 < math.hypot(a - 4.5, b - 4.5) < 4.6, lambda a, b: rgb("#ffe0a0") + (40,))
            m.box(p, (r - 4.5, y - 4.5, 0), (9, 9, 0), ring, rot=(75, 0, 0), pivot=(r, y, 0))


def neon(m):
    names = []
    for i, (ang, L, col) in enumerate(((-58, 23, "#35f2ff"), (-84, 25, "#ff4fa3"), (-110, 20, "#35f2ff"), (-136, 15, "#ff4fa3"))):
        ang = -ang
        def paint(x, y, L=L, col=col):
            edge = x < 1 or x > 3 or y < 2
            return rgb(col) + (5,) if edge else shade("#1b1930", 1 + .5 * (int(y) % 5 == 0))
        art = shaped(4, L, lambda x, y: True, paint)
        piv = (1.6, 21.5 - i * 1.7, 3.1 + i * .25)
        b = m.bone(f"blade{i}_l", piv, (0, -24, ang), rotation=[0, f"{flap(90, 8, i * 25)} - v.fold * 25", f"{flap(90, 6, i * 40)} + v.fold * {30 - i * 6}"],
                   scale=[1, f"1 + math.sin({T} * 180 - {i * 60}) * 0.05", 1])
        m.box(b, (piv[0] - 2, piv[1] + 4, piv[2]), (4, L, .6), art, "#1b1930")
        m.box(b, (piv[0] - 1, piv[1], piv[2]), (2, 5, .6), side="#4a4670")
        names.append(b)
    m.mirror(*names)
    m.box("body", (-3, 15, 2.3), (6, 8, 1.6), grid(["kkkkkk", "kcccck", "kc..ck", "kcppck", "kcppck", "kc..ck", "kcccck", "kkkkkk"], {"k": "#1b1930", "c": "#35f2ff", ".": "#2f2b4c", "p": "#ff4fa3"}), "#1b1930")
    def ring(w, h, i): return grid(["c" * w] + ["k" * w] * (h - 1), dict(c="#ff4fa3" if i % 2 else "#35f2ff", k="#1b1930"), 255)
    n = chain(m, "tail", (0, 12.5, 2), 7, 3.6, [2] * 7, (-125, 0, 0), (17, 0, 0), (5, 14), ring, side="#1b1930", lag=40)
    m.box(n[-1], (-1.5, 12.5 + 7 * 3.6, .5), (3, 3, 3), side="#35f2ff", glow=5)


def fairy(m):
    def leaf(w, h, a, b):
        # leaf lying along the diagonal, stem at the hinge
        def pos(x, y):
            u = (x / w + (h - y) / h) / 2; v = (x / w - (h - y) / h); return u, v
        ins = lambda x, y: abs(pos(x, y)[1]) < .62 * math.sin(min(1, max(0, pos(x, y)[0])) * math.pi) ** .8
        def col(x, y):
            u, v = pos(x, y); lim = .62 * math.sin(u * math.pi) ** .8
            if abs(v) < .05: return rgb("#f4ffc0") + (30,)
            if lim - abs(v) < .1: return rgb("#24552c")
            if (u * 9 - abs(v) * 3) % 1.6 < .3: return rgb("#d8f59a") + (60,)
            return mix(a, b, u) + (110,)
        return shaped(w, h, ins, col)
    up = leaf(24, 22, "#3f9a4a", "#b8ec6a"); lo = leaf(17, 15, "#3f9a4a", "#ffd25e").transpose(Image.FLIP_TOP_BOTTOM)
    a = membrane(m, up, (1, 20, 2.9), 41, 180, 13, 12, 24, name="upper")
    b = membrane(m, lo, (1, 19, 3.4), 19, 180, 11, 8, 18, name="lower")
    m.mirror(*a, *b)
    for i in range(4):                                     # fireflies
        o = m.bone(f"fly{i}", (0, 15 + i * 6, 3), (0, i * 90, 0), rotation=[0, f"{T} * {90 if i % 2 else -90}", 0], position=[0, f"math.sin({T} * 90 + {i * 70}) * 2", 0])
        m.box(o, (9 + i, 15 + i * 6, 3), (1, 1, 1), side="#fff27a", glow=4)


def kraken(m):
    def skin(w, h, i):
        im = solid(w, h, mix("#8c2a5a", "#e0709a", i / 8), noise=.08)
        for y in range(0, h, 2): im.putpixel((w // 2 if w < 3 else (y // 2 % 2) * (w - 1), y), rgb("#ffd9c8") + (255,))
        return im
    names = []
    for j, (y, rz, bend, l) in enumerate(((21, 38, 9, 4.2), (18, 74, -11, 4), (15, 112, -15, 3.8))):
        names += chain(m, f"arm{'abc'[j]}_l", (1.8, y, 2.2), 8, l, [3.4, 3.2, 2.9, 2.6, 2.2, 1.8, 1.4, 1], (-34, 0, rz), (2, 0, bend), (7, 9), skin, side="#a83a6a", lag=38 + j * 6)
    m.mirror(*names)


PIECES = [  # id, English, Arabic, skin it was made for, builder, recipe ingredient
    ("falcon_wings", "Sun Falcon Wings", "أجنحة صقر الشمس", "desert_knight", falcon, "gold_ingot"),
    ("babylon_halo", "Halo of Babylon", "هالة بابل", "babylon_king", babylon, "lapis_lazuli"),
    ("butterfly_wings", "Verse Butterfly", "فراشة القصيدة", "poetess", butterfly, "amethyst_shard"),
    ("shadow_wings", "Shadow Wings", "أجنحة الظل", "shadow_ninja", shadow, "coal"),
    ("ice_crystals", "Frost Crystals", "بلورات الصقيع", "ice_mage", ice, "packed_ice"),
    ("dragon_wings", "Lava Dragon", "تنين الحمم", "lava_golem", dragon, "magma_cream"),
    ("jetpack", "Orbit Jetpack", "حقيبة المدار النفاثة", "astronaut", jetpack, "iron_ingot"),
    ("neon_blades", "Neon Blades", "شفرات النيون", "neon_gamer", neon, "redstone"),
    ("fairy_wings", "Leaf Fairy Wings", "أجنحة الجنية", "forest_archer", fairy, "emerald"),
    ("kraken_arms", "Kraken Arms", "أذرع الكراكن", "pirate", kraken, "slime_ball"),
]


# ---------- preview renderer (orthographic, z-buffered) ----------
def rot(rx, ry, rz):
    """Bedrock Euler angles as a matrix in render space, where X = -x."""
    x, y, z = (math.radians(v) for v in (-rx, -ry, rz)); c, s = math.cos, math.sin
    X = np.array([[1, 0, 0], [0, c(x), -s(x)], [0, s(x), c(x)]]); Y = np.array([[c(y), 0, s(y)], [0, 1, 0], [-s(y), 0, c(y)]])
    return np.array([[c(z), -s(z), 0], [s(z), c(z), 0], [0, 0, 1]]) @ Y @ X


def about(p, R, off=(0, 0, 0), sc=(1, 1, 1)):
    M = np.eye(4); p = np.array([-p[0], p[1], p[2]], float); M[:3, :3] = R @ np.diag(sc)
    M[:3, 3] = p + np.array(off, float) - M[:3, :3] @ p; return M


def ev(e, t, air, fold):
    if isinstance(e, (int, float)): return e
    e = e.replace("q.life_time", str(t)).replace("v.air", str(air)).replace("v.fold", str(fold)).replace("math.", "")
    return eval(e, {"sin": lambda d: math.sin(math.radians(d)), "cos": lambda d: math.cos(math.radians(d))})


def face_corners(o, s, f):
    (x, y, z), (w, h, d) = o, s   # top-left, top-right, bottom-left as seen from outside
    X, Y, Z = x + w, y + h, z + d
    return {"north": ((x, Y, z), (X, Y, z), (x, y, z)), "south": ((X, Y, Z), (x, Y, Z), (X, y, Z)),
            "east": ((X, Y, z), (X, Y, Z), (X, y, z)), "west": ((x, Y, Z), (x, Y, z), (x, y, Z)),
            "up": ((x, Y, Z), (X, Y, Z), (x, Y, z)), "down": ((x, y, z), (X, y, z), (x, y, Z))}[f]


def player_faces(skin):
    tex = np.array(skin.im); aw = skin.size("armR")[0]
    org = {"head": (-4, 24, -4), "body": (-4, 12, -2), "armR": (-4 - aw, 12, -2), "armL": (4, 12, -2), "legR": (-4, 0, -2), "legL": (0, 0, -2)}
    name = dict(r="west", f="north", l="east", b="south", t="up", m="down")
    for part, o in org.items():
        s = skin.size(part)
        for layer in (0, 1):
            g = layer * (.5 if part == "head" else .25)
            for f, n in name.items():
                u, v, w, h = skin.rect(part, layer, f)
                art = tex[v:v + h, u:u + w]
                if n == "up": art = art[::1]
                yield np.eye(4), [np.array(p) for p in face_corners([a - g for a in o], [a + 2 * g for a in s], n)], art, n


def model_faces(m, t, air, fold):
    world = {}
    for n, b in m.bones.items():
        a = b["anim"]; g = lambda k, d: [ev(e, t, air, fold) for e in a.get(k, d)]
        L = about(b["pivot"], rot(*(p + q for p, q in zip(b["rot"], g("rotation", (0, 0, 0))))), g("position", (0, 0, 0)), g("scale", (1, 1, 1)))
        world[n] = world[b["parent"]] @ L if b["parent"] else L
        for c in b["cubes"]:
            M = world[n] @ about(c["pivot"], rot(*c["rot"]))
            for f, (im, fl) in c["faces"].items():
                art = np.array(im); yield M, face_corners(c["o"], c["s"], f), art[:, ::-1] if fl else art, f


def draw(faces, W, H, scale, yaw, pitch=12, cy=18):
    col = np.zeros((H, W, 4), np.uint8); zb = np.full((H, W), -1e9)
    a, b = math.radians(yaw), math.radians(pitch)
    # camera in front of the player (looking towards +z) at yaw 0
    V = np.array([[-1, 0, 0], [0, math.cos(b), math.sin(b)], [0, math.sin(b), -math.cos(b)]]) @ np.array([[math.cos(a), 0, math.sin(a)], [0, 1, 0], [-math.sin(a), 0, math.cos(a)]])
    for M, pts, art, f in faces:
        P = []
        for p in pts:
            q = (M @ np.array([-p[0], p[1], p[2], 1.]))[:3]; q[1] -= cy; q = V @ q
            P.append((W / 2 + q[0] * scale, H / 2 - q[1] * scale, q[2]))
        p0, p1, p2 = map(np.array, P); e1, e2 = p1 - p0, p2 - p0; det = e1[0] * e2[1] - e1[1] * e2[0]
        if abs(det) < 1e-6: continue
        cs = np.array([p0, p1, p2, p1 + e2]); x0, y0 = np.floor(cs[:, :2].min(0)).astype(int); x1, y1 = np.ceil(cs[:, :2].max(0)).astype(int)
        x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, W), min(y1, H)
        if x0 >= x1 or y0 >= y1: continue
        X, Y = np.meshgrid(np.arange(x0, x1) + .5 - p0[0], np.arange(y0, y1) + .5 - p0[1])
        u = (X * e2[1] - Y * e2[0]) / det; v = (Y * e1[0] - X * e1[1]) / det
        ok = (u >= 0) & (u < 1) & (v >= 0) & (v < 1)
        h, w = art.shape[:2]; c = art[np.clip((v * h).astype(int), 0, h - 1), np.clip((u * w).astype(int), 0, w - 1)]
        z = p0[2] + u * e1[2] + v * e2[2]; ok &= (c[..., 3] > 0) & (z > zb[y0:y1, x0:x1])
        lit = {"up": 1.05, "down": .6, "east": .8, "west": .8}.get(f, .97); k = 1 - (1 - lit) * (c[..., 3:4] / 255)
        out = np.concatenate([np.clip(c[..., :3] * k, 0, 255), np.full(c.shape[:2] + (1,), 255)], -1).astype(np.uint8)
        col[y0:y1, x0:x1][ok] = out[ok]; zb[y0:y1, x0:x1][ok] = z[ok]
    return Image.fromarray(col)


FRAMES, CW, CH = 40, 330, 300


def frame(i):
    """One 4-second-loop frame; every speed is a multiple of 90 deg/s so the loop is seamless."""
    sheet = Image.new("RGB", (CW * 5, CH * 2), "#1d2233"); d = ImageDraw.Draw(sheet)
    font, small = ImageFont.truetype("DejaVuSans-Bold.ttf", 18), ImageFont.truetype("DejaVuSans.ttf", 13)
    for j, p in enumerate(PIECES):
        m = Model(); p[4](m); skin = next(fn() for sid, _, _, fn in skins.SKINS if sid == p[3])
        x, y = j % 5 * CW, j // 5 * CH
        d.rectangle((x + 4, y + 4, x + CW - 5, y + CH - 5), fill="#2a3147")
        im = draw([*player_faces(skin), *model_faces(m, 4 * i / FRAMES, 0, 0)], (CW - 10) * 2, 490, 9, 204, cy=20).resize((CW - 10, 245), Image.BOX)
        sheet.paste(im, (x + 5, y + 6), im)
        d.text((x + CW / 2, y + 262), p[2], "#ffffff", font, "mm"); d.text((x + CW / 2, y + 283), p[1], "#aab3cc", small, "mm")
    return sheet


def seeded_frame(i):
    rng.seed(7); return frame(i)


def preview():
    with Pool(max(1, (os.cpu_count() or 2) - 1)) as pool: frames = pool.map(seeded_frame, range(FRAMES))
    frames[7].save(ROOT / "wings_preview.png")
    pal = frames[7].quantize(128, dither=Image.Dither.NONE)
    q = [f.quantize(palette=pal, dither=Image.Dither.NONE) for f in frames]
    q[0].save(ROOT / "wings_preview.gif", save_all=True, append_images=q[1:], duration=4000 // FRAMES, loop=0)


# ---------- packs ----------
BACK_TAG = "qaseda:back_piece"


GHOST = "qaseda:ui_"
VANILLA_ICONS = {"slime_ball": "items/slimeball", "lapis_lazuli": "items/dye_powder_blue", "packed_ice": "blocks/ice_packed", "redstone": "items/redstone_dust",
                 "white_dye": "items/dye_powder_white_new", "black_dye": "items/dye_powder_black_new"}


def cost(item, n): return {"id": f"minecraft:{item}", "n": n}


def save_image(im, path):
    p = OUT / path; p.parent.mkdir(parents=True, exist_ok=True); im.save(p)


def write_loom(put, pieces, atlas):
    """The Wing Loom block, its script, and the elytra that shows the chosen flag. Returns lang lines."""
    # block
    faces = {"*": "side", "north": "front", "up": "top", "down": "bottom"}
    put("BP/blocks/wing_loom.json", {"format_version": "1.26.60", "minecraft:block": {
        "description": {"identifier": "qaseda:wing_loom", "menu_category": {"category": "items"},
                        "traits": {"minecraft:placement_direction": {"enabled_states": ["minecraft:cardinal_direction"], "y_rotation_offset": 180}}},
        "components": {"minecraft:block_entity": {"container": {"slot_count": loom_ui.SIZE, "title": "tile.qaseda:wing_loom.name"}}, "minecraft:geometry": "minecraft:geometry.full_block_v1", "minecraft:destructible_by_mining": {"seconds_to_destroy": 2.5},
                       "minecraft:map_color": "#b08a54", "minecraft:material_instances": {k: {"texture": f"qaseda_loom_{v}", "render_method": "opaque"} for k, v in faces.items()}},
        "permutations": [{"condition": f"q.block_state('minecraft:cardinal_direction') == '{d}'", "components": {"minecraft:transformation": {"rotation": [0, a, 0]}}}
                         for d, a in (("north", 0), ("west", 90), ("south", 180), ("east", -90))]}})
    for k, im in loom.loom_textures().items(): save_image(im, f"RP/textures/qaseda/blocks/loom_{k}.png")
    put("RP/textures/terrain_texture.json", {"resource_pack_name": "qaseda_wings", "texture_name": "atlas.terrain", "padding": 8, "num_mip_levels": 4,
        "texture_data": {f"qaseda_loom_{k}": {"textures": [f"textures/qaseda/blocks/loom_{k}"]} for k in ("front", "side", "top", "bottom")}})
    put("RP/blocks.json", {"format_version": "1.21.40", "qaseda:wing_loom": {"sound": "wood"}})
    put("BP/recipes/wing_loom.json", {"format_version": "1.20.10", "minecraft:recipe_shaped": {"description": {"identifier": "qaseda:wing_loom"}, "tags": ["crafting_table"],
        "pattern": ["FSF", "GLG", "FSF"], "key": {"F": {"item": "minecraft:feather"}, "S": {"item": "minecraft:string"}, "G": {"item": "minecraft:gold_ingot"}, "L": {"item": "minecraft:loom"}},
        "unlock": [{"item": "minecraft:loom"}], "result": {"item": "qaseda:wing_loom"}}})
    # patterns, and the ghost items that draw them inside the container
    flags = [{"id": f"elytra_{f}", "name": en, "flag": i + 1, "cost": [cost("elytra", 1), *(cost(f"{c}_dye", 1) for c in dyes)]} for i, (f, en, _, dyes) in enumerate(loom.FLAGS)]
    patterns = [*pieces, *flags, {"id": "elytra_plain", "name": "Plain", "flag": 0, "cost": [cost("elytra", 1)]}]
    assert len(patterns) == loom_ui.PATTERNS and all(len(p["cost"]) <= 3 for p in patterns)
    lines = []
    def ghost(name, label, texture, stack=1):
        put(f"BP/items/ui/{name}.json", {"format_version": "1.21.50", "minecraft:item": {"description": {"identifier": GHOST + name, "menu_category": {"category": "none"}},
            "components": {"minecraft:icon": f"qaseda_ui_{name}", "minecraft:display_name": {"value": f"item.{GHOST}{name}"}, "minecraft:max_stack_size": stack}}})
        atlas[f"qaseda_ui_{name}"] = {"textures": [texture]}; lines.append(f"item.{GHOST}{name}={label}")
    save_image(loom.flag_icon(None), "RP/textures/qaseda/items/elytra_plain.png")
    for f, *_ in loom.FLAGS: save_image(loom.flag_icon(f), f"RP/textures/qaseda/items/elytra_{f}.png")
    for p in patterns:
        label = p["name"] + (" Elytra" if "flag" in p else ""); path = f"textures/qaseda/items/{p['id']}"
        save_image(loom.selected(Image.open(OUT / f"RP/{path}.png")), f"RP/textures/qaseda/ui/{p['id']}_on.png")
        ghost(p["id"], label, path); ghost(p["id"] + "_on", label, f"textures/qaseda/ui/{p['id']}_on")
    for item in sorted({c["id"].split(":")[1] for p in patterns for c in p["cost"]}):
        icon = VANILLA_ICONS.get(item) or "items/" + (f"dye_powder_{item[:-4]}" if item.endswith("_dye") else item)
        ghost(f"need_{item}", "Needs " + item.replace("_", " ").title(), f"textures/{icon}", 64)
    put("RP/ui/data_driven_container_screen.json", loom_ui.screen())
    # script
    put("BP/scripts/main.js", (ROOT / "tools/loom/main.js").read_text(encoding="utf-8"))
    values = {"BLOCK": "qaseda:wing_loom", "GHOST": GHOST, "SLOTS": loom_ui.SLOTS, "PATTERNS": patterns}
    put("BP/scripts/config.js", "// Generated by tools/build_wings.py\n" + "".join(f"export const {k} = {json.dumps(v, indent=2)};\n" for k, v in values.items()))
    # player property telling clients which flag to draw; everything else is the vanilla player
    player = json.loads((ROOT / "tools/loom/vanilla_player.json").read_text(encoding="utf-8"))
    player["minecraft:entity"]["description"]["properties"] = {"qaseda:elytra_flag": {"type": "int", "range": [0, len(loom.FLAGS)], "default": 0, "client_sync": True}}
    put("BP/entities/player.json", player)
    # vanilla elytra attachable plus flag looks; a back piece in the off hand hides the elytra
    names = [f[0] for f in loom.FLAGS]
    put("RP/models/entity/flag_elytra.geo.json", loom.elytra_geometry())
    for f in names:
        save_image(loom.elytra_texture(f), f"RP/textures/qaseda/models/elytra_{f}.png")
    put("RP/attachables/elytra.json", {"format_version": "1.10.0", "minecraft:attachable": {"description": {"identifier": "minecraft:elytra",
        "materials": {"default": "elytra", "enchanted": "elytra_glint"},
        "textures": {"default": "textures/models/armor/elytra", "enchanted": "textures/misc/enchanted_actor_glint", **{f: f"textures/qaseda/models/elytra_{f}" for f in names}},
        "geometry": {"default": "geometry.elytra", "flag": "geometry.qaseda.flag_elytra"},
        "animations": {"default_controller": "controller.animation.elytra.default", **{k: f"animation.elytra.{k}" for k in ("default", "gliding", "sneaking", "sleeping", "swimming")}},
        "scripts": {"parent_setup": "variable.chest_layer_visible = 0.0;", "animate": ["default_controller"]},
        "render_controllers": [{"controller.render.qaseda_elytra": f"!q.equipped_item_any_tag('slot.weapon.offhand', '{BACK_TAG}')"}]}}})
    put("RP/render_controllers/qaseda_elytra.render_controllers.json", {"format_version": "1.8.0", "render_controllers": {"controller.render.qaseda_elytra": {
        "arrays": {"textures": {"Array.looks": ["Texture.default"] + [f"Texture.{f}" for f in names]}, "geometries": {"Array.shapes": ["Geometry.default"] + ["Geometry.flag"] * len(names)}},
        "geometry": "Array.shapes[q.property('qaseda:elytra_flag')]", "materials": [{"*": "variable.is_enchanted ? Material.enchanted : Material.default"}],
        "textures": ["Array.looks[q.property('qaseda:elytra_flag')]", "Texture.enchanted"]}}})
    return ["tile.qaseda:wing_loom.name=Wing Loom", *lines]


def loom_preview():
    """Still picture: the block and the seven flag elytra (pose approximates the vanilla resting pose)."""
    cw, ch = 300, 330; sheet = Image.new("RGB", (cw * 4, ch * 2), "#1d2233"); d = ImageDraw.Draw(sheet)
    font, small = ImageFont.truetype("DejaVuSans-Bold.ttf", 20), ImageFont.truetype("DejaVuSans.ttf", 14)
    geo = loom.elytra_geometry()["minecraft:geometry"][0]["bones"][1:]; skin = skins.babylon_king(); tex = {k: np.array(v.convert("RGBA")) for k, v in loom.loom_textures().items()}
    def elytra(f):
        sheet_ = np.array(loom.elytra_texture(f))
        for b, sx in zip(geo, (1, -1)):
            M = about(b["pivot"], rot(15, 0, -13 * sx), (-4.5 * sx, 4, -1)); c = b["cubes"][0]
            for face, uv in c["uv"].items():
                (u, v), (w, h) = uv["uv"], uv["uv_size"]
                yield M, face_corners(c["origin"], c["size"], face), sheet_[v:v + h, u:u + w], face
    for i, (f, en, ar) in enumerate([(None, "Wing Loom", "نول الأجنحة")] + [x[:3] for x in loom.FLAGS]):
        x, y = i % 4 * cw, i // 4 * ch; d.rectangle((x + 4, y + 4, x + cw - 5, y + ch - 5), fill="#2a3147")
        if f: im = draw([*player_faces(skin), *elytra(f)], 580, 540, 15, 196, cy=17)
        else: im = draw([(np.eye(4), face_corners((-8, 0, -8), (16, 16, 16), k), tex[v], k) for k, v in dict(north="front", east="side", west="side", south="side", up="top").items()], 580, 540, 20, 32, 28, 8)
        im = im.resize((290, 270), Image.BOX); sheet.paste(im, (x + 5, y + 5), im)
        d.text((x + cw / 2, y + 290), ar, "#ffffff", font, "mm"); d.text((x + cw / 2, y + 312), en, "#aab3cc", small, "mm")
    sheet.save(ROOT / "loom_preview.png")


def main():
    shutil.rmtree(OUT, ignore_errors=True)
    def put(path, o):
        p = OUT / path; p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(o if isinstance(o, str) else json.dumps(o, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    ids = dict(rp="2f0d6c1a-93b7-4c55-8e0e-71c4a9d3b601", rpm="8b1ce0f7-5a42-4d0f-b6c9-0e2f7d8a1602", bp="d5a7f3e9-1c68-4f3b-a2d4-6b90c8e71603", bpm="4e92b8d0-7f15-4a6e-9c31-f8a5d2c06604")
    def manifest(k, typ, desc, dep):
        return {"format_version": 2, "header": {"name": "Qaseda Wings", "description": desc, "uuid": ids[k], "version": VERSION, "min_engine_version": ENGINE},
                "modules": [{"type": typ, "uuid": ids[k + "m"], "version": VERSION}], "dependencies": [{"uuid": ids[dep], "version": VERSION}]}
    bp = manifest("bp", "data", "Animated back pieces and the Wing Loom", "rp")
    bp["modules"].append({"type": "script", "language": "javascript", "entry": "scripts/main.js", "uuid": "a3c60b7e-2d94-4e18-b5f7-91e0d4c82605", "version": VERSION})
    bp["dependencies"] += [{"module_name": "@minecraft/server", "version": "2.12.0"}]
    put("RP/manifest.json", manifest("rp", "resources", "Models and animations for the Qaseda back pieces", "bp"))
    put("BP/manifest.json", bp)
    put("RP/render_controllers/qaseda_wings.render_controllers.json", {"format_version": "1.8.0", "render_controllers": {"controller.render.qaseda_wings": {
        "geometry": "Geometry.default", "materials": [{"*": "Material.default"}], "textures": ["Texture.default"]},
        "controller.render.qaseda_icon": {"geometry": "Geometry.icon", "materials": [{"*": "Material.icon"}], "textures": ["Texture.icon"]}}})
    models, atlas, lang, anims, config = [], {}, [], {}, []
    for pid, en, _, _, fn, ing in PIECES:
        m = Model(); fn(m); m.pack(); models.append(m); full = f"qaseda:{pid}"
        put(f"RP/models/entity/{pid}.geo.json", m.geometry(f"geometry.qaseda.{pid}"))
        anims[f"animation.qaseda.{pid}"] = m.animation()
        put(f"RP/attachables/{pid}.json", {"format_version": "1.10.0", "minecraft:attachable": {"description": {
            "identifier": full, "materials": {"default": "entity_emissive_alpha", "icon": "entity_alphatest"}, "textures": {"default": f"textures/qaseda/models/{pid}", "icon": f"textures/qaseda/items/{pid}"},
            "geometry": {"default": f"geometry.qaseda.{pid}", "icon": "geometry.qaseda.held_icon"}, "animations": {
                "move": f"animation.qaseda.{pid}", "hold_first": "animation.qaseda.hold_first_person", "hold_third": "animation.qaseda.hold_third_person"},
            "scripts": {"pre_animation": [
                "v.air = (v.air ?? 0.0) + ((q.is_on_ground ? 0.0 : 1.0) - (v.air ?? 0.0)) * 0.08;",
                "v.fold = (v.fold ?? 0.0) + ((q.is_sneaking ? 1.0 : 0.0) - (v.fold ?? 0.0)) * 0.1;"], "animate": ["move", {"hold_first": "c.is_first_person"}, {"hold_third": "!c.is_first_person"}]},
            "render_controllers": [{"controller.render.qaseda_wings": "c.item_slot == 'off_hand' && !c.is_first_person"},
                                   {"controller.render.qaseda_icon": "c.item_slot == 'main_hand'"}]}}})
        tex = OUT / f"RP/textures/qaseda/models/{pid}.tga"; tex.parent.mkdir(parents=True, exist_ok=True); m.atlas.save(tex)
        big = draw(model_faces(m, 0, 0, 0), 700, 700, 10, 180, 0); big = big.crop(big.getbbox()); s = max(big.size)
        sq = Image.new("RGBA", (s, s)); sq.paste(big, ((s - big.width) // 2, (s - big.height) // 2))
        ic = sq.resize((32, 32), Image.BOX); ic.putalpha(ic.getchannel("A").point(lambda a: 255 if a > 90 else 0))
        icon = OUT / f"RP/textures/qaseda/items/{pid}.png"; icon.parent.mkdir(parents=True, exist_ok=True); ic.save(icon)
        atlas[f"qaseda_{pid}"] = {"textures": [f"textures/qaseda/items/{pid}"]}; lang.append(f"item.{full}={en}")
        put(f"BP/items/{pid}.json", {"format_version": "1.21.50", "minecraft:item": {
            "description": {"identifier": full, "menu_category": {"category": "equipment"}},
            "components": {"minecraft:icon": f"qaseda_{pid}", "minecraft:display_name": {"value": f"item.{full}"}, "minecraft:max_stack_size": 1,
                           "minecraft:allow_off_hand": {"value": True}, "minecraft:tags": {"tags": [BACK_TAG]}}}})
        config.append({"id": pid, "name": en, "give": full, "cost": [
            cost("feather", 4), cost("leather", 1), cost(ing, 2)]})
    anims["animation.qaseda.hold_first_person"] = {"loop": True, "bones": {"held_icon": {"rotation": [27, -39, -159], "position": [0, 14.5, 2.4]}}}
    anims["animation.qaseda.hold_third_person"] = {"loop": True, "bones": {"held_icon": {"rotation": [-20, -32.5, 0], "position": [0, 19, -4], "scale": 0.65}}}
    put("RP/models/entity/held_icon.geo.json", {"format_version": "1.16.0", "minecraft:geometry": [{"description": {"identifier": "geometry.qaseda.held_icon",
        "texture_width": 32, "texture_height": 32, "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]},
        "bones": [{"name": "held_icon", "binding": "q.item_slot_to_bone_name(c.item_slot)", "pivot": [0, 4, 0], "cubes": [{"origin": [-6, -2, 0], "size": [12, 12, 0],
            "uv": {"north": {"uv": [0, 0], "uv_size": [32, 32]}, "south": {"uv": [32, 0], "uv_size": [-32, 32]}}}]}]}]})
    lang += write_loom(put, config, atlas)
    put("RP/animations/qaseda_wings.animation.json", {"format_version": "1.8.0", "animations": anims})
    put("RP/textures/item_texture.json", {"resource_pack_name": "qaseda_wings", "texture_name": "atlas.items", "texture_data": atlas})
    put("RP/texts/en_US.lang", "\n".join(lang) + "\n"); put("RP/texts/languages.json", ["en_US"])
    hero = draw([*player_faces(skins.babylon_king()), *model_faces(models[1], 0, 0, 0)], 512, 512, 9, 204)
    icon = Image.new("RGB", (512, 512), "#2a3147"); icon.paste(hero, (0, 0), hero)
    for k in ("RP", "BP"): icon.resize((256, 256), Image.BOX).save(OUT / k / "pack_icon.png")
    with zipfile.ZipFile(ROOT / "QasedaWings.mcaddon", "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(OUT.rglob("*")):
            if f.is_file(): z.write(f, f"QasedaWings_{f.relative_to(OUT)}")
    loom_preview()
    if "--no-gif" not in sys.argv: preview()


if __name__ == "__main__":
    main()
