"""
Renders Spark's character sheet (all expressions + animation frames) and one
transparent PNG per expression. Usage: python3 render_sheet.py OUT_DIR
"""
import os
import sys
import math
import cairocffi as cairo
from spark_draw import Spark, TAP_EMOTES

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(os.path.join(OUT, "expressions"), exist_ok=True)
FPS = 120
FONT = "Inter"

BG = (0.984, 0.965, 0.945)
CARD = (1, 1, 1)
EDGE = (0.90, 0.86, 0.82)
TEXT = (0.17, 0.10, 0.07)
MUTED = (0.50, 0.42, 0.38)
ACCENT = (0.85, 0.47, 0.34)


def run(s, seconds):
    n = int(round(seconds * FPS))
    for _ in range(n):
        s.step(1 / FPS)


def fresh(d, t0=0.6):
    s = Spark(d)
    s.t = t0
    run(s, 1.5)          # let wind and googly eyes settle
    return s


# ---------------------------------------------------------------- stills

def still(name, d):
    s = fresh(d)
    if name == "Idle":
        pass
    elif name == "Blink":
        s.blinkT = 0.08
    elif name == "Look left":
        s.trick = 1; s.trickT = 0; run(s, 0.8)
    elif name == "Look right":
        s.trick = 1; s.trickT = 0; run(s, 1.9)
    elif name == "Flying":
        for _ in range(int(0.45 * FPS)):
            s.winX -= 900 * d / FPS; s.step(1 / FPS)
    else:
        m, at = {
            "Happy": ("HAPPY", 0.17), "Talking": ("TALKING", 0.14), "Thinking": ("THINKING", 1.0),
            "Surprised": ("SURPRISED", 0.5), "Wink": ("WINK", 0.7), "Love": ("LOVE", 0.55),
            "Laugh": ("LAUGH", 0.11), "Sleepy": ("SLEEPY", 1.2), "Grumpy": ("GRUMPY", 0.9),
            "Dizzy": ("DIZZY", 0.8), "Spin": ("SPIN", 0.3),
        }[name]
        s.set_mood(m); run(s, at)
    return s


STILLS = ["Idle", "Blink", "Look left", "Look right", "Flying",
          "Happy", "Wink", "Love", "Laugh", "Surprised",
          "Dizzy", "Spin", "Sleepy", "Grumpy", "Talking", "Thinking"]
TAP_NO = {"Happy": 1, "Wink": 2, "Love": 3, "Laugh": 4, "Surprised": 5, "Dizzy": 6, "Spin": 7, "Sleepy": 8, "Grumpy": 9}
WHEN = {
    "Idle": "floating, breathing", "Blink": "every few seconds", "Look left": "idle trick", "Look right": "idle trick",
    "Flying": "dragged or flicked", "Talking": "answering you", "Thinking": "looking at your screen",
    "Surprised": "while dragged  ·  tap 5", "Happy": "after a drag  ·  tap 1",
}

# ---------------------------------------------------------------- animations

def anim(name, d, frames=8):
    s = fresh(d)
    if name == "Idle float":
        dur, setup = 2.9, None
    elif name == "Blink":
        out = []
        for k in range(frames):
            s.blinkT = 0.16 * k / (frames - 1) if 0 < k < frames - 1 else -1
            out.append(snapshot(s))
        return out
    elif name == "Look around":
        s.trick = 1; s.trickT = 0; dur = 2.6
    elif name == "Flying":
        dur = 1.75
        out = []
        times = [i * dur / (frames - 1) for i in range(frames)]
        tt = 0; i = 0
        while i < frames:
            if tt >= times[i] - 1e-9:
                out.append(snapshot(s)); i += 1
            vx = -1100 * d if tt < 0.9 else 0
            s.winX += vx / FPS; s.step(1 / FPS); tt += 1 / FPS
        return out
    elif name == "Hop":
        s.trick = 3; s.trickT = 0; dur = 0.75
    elif name == "Wiggle":
        s.trick = 5; s.trickT = 0; dur = 0.9
    elif name == "Ray twirl":
        s.trick = 4; s.trickT = 0; dur = 1.2
    else:
        m = name.upper()
        dur = {"TALKING": 0.5, "THINKING": 1.1, "HAPPY": 1.6, "WINK": 1.4, "LOVE": 2.4, "LAUGH": 0.45,
               "SURPRISED": 0.16, "DIZZY": 1.2, "SPIN": 1.1, "SLEEPY": 3.0, "GRUMPY": 1.6}[m]
        s.set_mood(m)
    out = []
    for i in range(frames):
        if i: run(s, dur / (frames - 1))
        out.append(snapshot(s))
    return out


def snapshot(s):
    import copy
    return copy.deepcopy(s)


ANIMS = [
    ("Idle float", "Always: gentle bob, breathing, rays waving"),
    ("Blink", "Every 2.5 to 6.5 seconds"),
    ("Look around", "Idle trick: glances left, then right"),
    ("Hop", "Idle trick"),
    ("Wiggle", "Idle trick"),
    ("Ray twirl", "Idle trick: rays spin round"),
    ("Flying", "Dragged or flicked: rays stream in the wind, she leans in, eyes wobble"),
    ("Surprised", "Picked up / dragged (also tap 5)"),
    ("Happy", "Put down after a drag (also tap 1)"),
    ("Thinking", "Looking at your screen after a double tap"),
    ("Talking", "Answering in her speech bubble"),
    ("Wink", "Tap 2"), ("Love", "Tap 3"), ("Laugh", "Tap 4"), ("Dizzy", "Tap 6"),
    ("Spin", "Tap 7"), ("Sleepy", "Tap 8"), ("Grumpy", "Tap 9"),
]

# ---------------------------------------------------------------- layout helpers

def text(c, s, x, y, size, col=TEXT, weight=cairo.FONT_WEIGHT_NORMAL, align="left"):
    c.select_font_face(FONT, cairo.FONT_SLANT_NORMAL, weight)
    c.set_font_size(size)
    e = c.text_extents(s)
    if align == "center": x -= e[4] / 2
    elif align == "right": x -= e[4]
    c.move_to(x, y); c.set_source_rgb(*col); c.show_text(s); c.new_path()


def card(c, x, y, w, h, r=18, col=CARD):
    c.new_path()
    c.arc(x + w - r, y + r, r, -math.pi / 2, 0); c.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    c.arc(x + r, y + h - r, r, math.pi / 2, math.pi); c.arc(x + r, y + r, r, math.pi, 1.5 * math.pi)
    c.close_path()
    c.set_source_rgb(*col); c.fill_preserve()
    c.set_source_rgb(*EDGE); c.set_line_width(2); c.stroke()


# ---------------------------------------------------------------- sheet

M = 60                       # margin
COLS = 8
D_STILL, D_ANIM = 3.6, 2.15
SC = int(Spark(D_STILL).size)          # still cell
AC = int(Spark(D_ANIM).size)           # animation cell
GAP = 14
W = M * 2 + COLS * AC + (COLS - 1) * GAP
SCOLS = 4
SGAP = (W - 2 * M - SCOLS * SC) // (SCOLS - 1)
LBL = 70
srows = math.ceil(len(STILLS) / SCOLS)
H = (M + 150) + 70 + srows * (SC + LBL + 26) + 60 + 70 + len(ANIMS) * (AC + 58) + 230 + M

surf = cairo.ImageSurface(cairo.FORMAT_RGB24, W, H)
c = cairo.Context(surf)
c.set_source_rgb(*BG); c.paint()

y = M
text(c, "Spark  ·  character sheet", M, y + 52, 58, weight=cairo.FONT_WEIGHT_BOLD)
text(c, "v1.1  ·  drawn straight from her app code  ·  single tap = next expression (numbers below)  ·  double tap = look at the screen",
     M, y + 100, 24, MUTED)
y += 150

text(c, "EXPRESSIONS", M, y + 36, 28, ACCENT, cairo.FONT_WEIGHT_BOLD)
y += 70
for i, name in enumerate(STILLS):
    col, row = i % SCOLS, i // SCOLS
    x0 = M + col * (SC + SGAP)
    y0 = y + row * (SC + LBL + 26)
    card(c, x0, y0, SC, SC + LBL)
    s = still(name, D_STILL)
    c.save(); c.rectangle(x0 + 2, y0 + 2, SC - 4, SC + LBL - 4); c.clip()
    s.draw(c, x0 + SC / 2, y0 + SC / 2 + 6)
    c.restore()
    label = name
    if name in TAP_NO:
        # tap number badge
        c.new_path(); c.arc(x0 + 34, y0 + 34, 20, 0, 2 * math.pi); c.set_source_rgb(*ACCENT); c.fill()
        text(c, str(TAP_NO[name]), x0 + 34, y0 + 43, 24, (1, 1, 1), cairo.FONT_WEIGHT_BOLD, "center")
    text(c, label, x0 + SC / 2, y0 + SC + 26, 27, TEXT, cairo.FONT_WEIGHT_BOLD, "center")
    sub = WHEN.get(name, f"tap {TAP_NO[name]}" if name in TAP_NO else "")
    text(c, sub, x0 + SC / 2, y0 + SC + 56, 20, MUTED, align="center")
y += srows * (SC + LBL + 26) + 60

text(c, "ANIMATIONS  (frames left to right)", M, y + 36, 28, ACCENT, cairo.FONT_WEIGHT_BOLD)
y += 70
for name, note in ANIMS:
    text(c, name, M, y + 28, 26, TEXT, cairo.FONT_WEIGHT_BOLD)
    c.select_font_face(FONT, cairo.FONT_SLANT_NORMAL, cairo.FONT_WEIGHT_BOLD); c.set_font_size(26)
    w = c.text_extents(name)[4]
    text(c, "  –  " + note, M + w, y + 28, 21, MUTED)
    fy = y + 44
    for k, s in enumerate(anim(name, D_ANIM, COLS)):
        x0 = M + k * (AC + GAP)
        card(c, x0, fy, AC, AC, 14)
        c.save(); c.rectangle(x0 + 2, fy + 2, AC - 4, AC - 4); c.clip()
        s.draw(c, x0 + AC / 2, fy + AC / 2 + 4)
        c.restore()
        text(c, str(k + 1), x0 + AC - 14, fy + 30, 18, EDGE, align="right")
    y += AC + 58

# palette
y += 10
text(c, "COLOURS", M, y + 30, 28, ACCENT, cairo.FONT_WEIGHT_BOLD)
y += 54
pal = [("Rays", "#D97757"), ("Body", "#E0805E"), ("Lines & pupils", "#2B1A12"), ("Hearts & anger", "#E63946"),
       ("Cheeks", "#FF6982 at 43%"), ("Tongue", "#F06E78"), ("Stars", "#FFCD3C"), ("Eye whites", "#FFFFFF")]
pw = (W - 2 * M) / len(pal)
for i, (n, hx) in enumerate(pal):
    x0 = M + i * pw
    h = hx[1:7]
    col = tuple(int(h[j:j + 2], 16) / 255 for j in (0, 2, 4))
    card(c, x0, y, 64, 64, 12, col)
    text(c, n, x0 + 78, y + 28, 21, TEXT, cairo.FONT_WEIGHT_BOLD)
    text(c, hx, x0 + 78, y + 56, 19, MUTED)
y += 110
text(c, "To change her look: edit this sheet (or draw over it) and send it back. Keep each expression in its own box so it's clear what changed.",
     M, y + 20, 21, MUTED)

surf.write_to_png(os.path.join(OUT, "Spark character sheet.png"))
print("sheet", W, H)

# ---------------------------------------------------------------- one transparent PNG per expression
D_BIG = 6.0
size = int(Spark(D_BIG).size)
for name in STILLS:
    sf = cairo.ImageSurface(cairo.FORMAT_ARGB32, size, size)
    cc = cairo.Context(sf)
    still(name, D_BIG).draw(cc, size / 2, size / 2 + 8)
    prefix = f"{TAP_NO[name]:02d} tap " if name in TAP_NO else "00 "
    sf.write_to_png(os.path.join(OUT, "expressions", f"Spark {name}.png"))
print("expressions", size)
