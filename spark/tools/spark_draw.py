"""
Python copy of Spark's drawing and animation code (MascotView.kt), used to render the
character sheet. Keep it in step with MascotView.kt: same numbers, same order.
"""
import math
import random
import cairocffi as cairo

PI = math.pi
sin, cos, hypot = math.sin, math.cos, math.hypot


def rgb(r, g, b, a=255):
    return (r / 255, g / 255, b / 255, a / 255)


ORANGE = rgb(217, 119, 87)
BODY = rgb(224, 128, 94)
INK = rgb(43, 26, 18)
WHITE = rgb(255, 255, 255)
SHINE = rgb(255, 255, 255, 55)
SHADOW = rgb(0, 0, 0, 40)
HEART = rgb(230, 57, 70)
BLUSH = rgb(255, 105, 130, 110)
TONGUE = rgb(240, 110, 120)
STAR = rgb(255, 205, 60)

TAP_EMOTES = ["HAPPY", "WINK", "LOVE", "LAUGH", "SURPRISED", "DIZZY", "SPIN", "SLEEPY", "GRUMPY"]


def emote_length(m):
    return {"HAPPY": 1.6, "WINK": 1.4, "LOVE": 2.6, "LAUGH": 2.2, "SURPRISED": 1.6, "DIZZY": 2.6,
            "SPIN": 1.1, "SLEEPY": 3.2, "GRUMPY": 2.2}.get(m, 0.0)


class Spark:
    def __init__(self, d, seed=1):
        self.d = d
        self.bodyR = 20 * d
        self.rayLen = 22 * d
        self.size = self.bodyR * 5.4
        self.rand = random.Random(seed)
        self.mood = "IDLE"; self.moodT = 0.0; self.timed = False
        self.t = 0.0
        self.winX = 0.0; self.winY = 0.0
        self.prevX = None; self.prevY = 0.0
        self.vx = self.vy = 0.0
        self.windX = 0.0; self.windY = 0.05
        self.lean = 0.0; self.rayRot = 0.0
        self.pupils = [[0, 0, 0, 0], [0, 0, 0, 0]]
        self.blinkT = -1.0; self.winkT = -1.0
        self.trick = 0; self.trickT = 0.0
        self.steps = 12; self.rays = 9
        self.auto = False  # random blinks and tricks off unless asked

    def set_mood(self, m, timed=False):
        self.mood = m; self.moodT = 0.0; self.timed = timed

    # ------------------------------------------------------------ physics (update())
    def look_target(self):
        m, t = self.mood, self.t
        if m == "THINKING": return (0.65 + 0.25 * cos(t * 2.2), -0.75 + 0.15 * sin(t * 2.2))
        if m == "TALKING": return (0.15 * sin(t * 1.3), 0.25)
        if m == "SURPRISED": return (0.0, 0.0)
        if m == "GRUMPY": return (-0.55, 0.2)
        if m == "WINK": return (0.3, -0.1)
        if self.trick == 1:
            tt = self.trickT
            return (-0.9 if tt < 1.1 else 0.9 if tt < 2.2 else 0.0, -0.1)
        return (0.25 * sin(t * 0.37), 0.15 * sin(t * 0.23))

    def settle_pupils(self):
        """Put the pupils where they come to rest (for still pictures)."""
        d = self.d
        eyeR = self.bodyR * 0.44; pupR = eyeR * 0.46; maxR = eyeR - pupR - 0.8 * d
        lx, ly = self.look_target()
        x, y = lx * maxR, ly * maxR + 45 * d / 55
        dist = hypot(x, y)
        if dist > maxR: x, y = x / dist * maxR, y / dist * maxR
        for p in self.pupils: p[:] = [x, y, 0, 0]

    def step(self, dt):
        d = self.d
        self.t += dt; self.moodT += dt
        if self.prevX is None: self.prevX, self.prevY = self.winX, self.winY
        rawVx = (self.winX - self.prevX) / dt; rawVy = (self.winY - self.prevY) / dt
        self.prevX, self.prevY = self.winX, self.winY
        oldVx, oldVy = self.vx, self.vy
        k = min(1, dt * 14)
        self.vx += (rawVx - self.vx) * k; self.vy += (rawVy - self.vy) * k
        clampf = lambda v, a, b: max(a, min(b, v))
        ax = clampf((self.vx - oldVx) / dt, -4000 * d, 4000 * d)
        ay = clampf((self.vy - oldVy) / dt, -4000 * d, 4000 * d)
        ref = 700 * d; t = self.t
        tWX = clampf(-self.vx / ref, -1.2, 1.2) + sin(t * 0.8) * 0.12
        tWY = clampf(-self.vy / ref, -1.2, 1.2) + 0.05 + cos(t * 0.6) * 0.06
        if self.mood == "SLEEPY": tWY += 0.55; tWX *= 0.4
        wk = min(1, dt * 6)
        self.windX += (tWX - self.windX) * wk; self.windY += (tWY - self.windY) * wk
        tLean = clampf(self.vx / (1500 * d), -1, 1) * 14
        self.lean += (tLean - self.lean) * min(1, dt * 8)
        spin = 2.6 if self.mood == "THINKING" else 7 if self.mood == "DIZZY" else 0.04 if self.mood == "SLEEPY" \
            else 6 if self.trick == 4 else 0.15
        self.rayRot += dt * spin
        eyeR = self.bodyR * 0.44; pupR = eyeR * 0.46; maxR = eyeR - pupR - 0.8 * d
        lx, ly = self.look_target()
        for p in self.pupils:
            fx = 55 * (lx * maxR - p[0]) - 5 * p[2] - ax * 0.03
            fy = 55 * (ly * maxR - p[1]) - 5 * p[3] - ay * 0.03 + 45 * d
            p[2] += fx * dt; p[3] += fy * dt
            p[0] += p[2] * dt; p[1] += p[3] * dt
            dist = hypot(p[0], p[1])
            if dist > maxR:
                nx, ny = p[0] / dist, p[1] / dist
                p[0], p[1] = nx * maxR, ny * maxR
                dot = p[2] * nx + p[3] * ny
                if dot > 0: p[2] -= 1.6 * dot * nx; p[3] -= 1.6 * dot * ny
        if self.blinkT >= 0:
            self.blinkT += dt
            if self.blinkT > 0.16: self.blinkT = -1
        if self.winkT >= 0:
            self.winkT += dt
            if self.winkT > 0.45: self.winkT = -1
        if self.trick:
            self.trickT += dt
            dur = {1: 2.6, 2: 0.5, 3: 0.75, 4: 1.2}.get(self.trick, 0.9)
            if self.trickT > dur or self.mood != "IDLE": self.trick = 0
        if self.timed and self.moodT > emote_length(self.mood): self.set_mood("IDLE")

    # ------------------------------------------------------------ drawing (drawSpark())
    def draw(self, c, cx, cy):
        d, bodyR, m, t, moodT = self.d, self.bodyR, self.mood, self.t, self.moodT
        cy += (2 * d + sin(t * 1.1) * 2.2 * d) if m == "SLEEPY" else sin(t * 2.1) * 1.6 * d
        if self.trick == 3: cy -= abs(sin(self.trickT * PI / 0.375)) * 7 * d
        if m == "HAPPY": cy -= abs(sin(moodT * 9)) * 5 * d * (1 - min(1, moodT / 1.6))
        if m == "TALKING": cy -= abs(sin(t * 10)) * 1.5 * d
        if m == "LAUGH": cy -= abs(sin(moodT * 14)) * 2.5 * d
        if m == "LOVE": cy -= sin(moodT * 3) * 1.5 * d
        rot = self.lean
        if self.trick == 5: rot += sin(self.trickT * 28) * 9 * (1 - self.trickT / 0.9)
        if m == "SURPRISED": rot += sin(t * 40) * 2
        if m == "LAUGH": rot += sin(t * 30) * 4
        if m == "DIZZY": rot += sin(t * 5) * 10
        if m == "GRUMPY": rot += sin(moodT * 45) * 3 * max(0, 1 - moodT / 0.5)
        if m == "SPIN":
            p = min(1, moodT / 1.0); rot += 360 * (p * p * (3 - 2 * p))

        oval(c, cx - bodyR * 0.8, cy + bodyR * 1.55, cx + bodyR * 0.8, cy + bodyR * 1.75); fill(c, SHADOW)
        c.save()
        c.translate(cx, cy); c.rotate(math.radians(rot)); c.translate(-cx, -cy)
        for i in range(self.rays): self.draw_ray(c, i, cx, cy)
        br = sin(t * 2.2) * 0.03
        oval(c, cx - bodyR * (1 + br), cy - bodyR * (1 - br), cx + bodyR * (1 + br), cy + bodyR * (1 - br)); fill(c, BODY)
        oval(c, cx - bodyR * 0.6, cy - bodyR * 0.85, cx - bodyR * 0.05, cy - bodyR * 0.45); fill(c, SHINE)
        self.draw_face(c, cx, cy)
        c.restore()
        if m == "THINKING": self.thinking_dots(c, cx, cy)
        elif m == "LOVE": self.floating_hearts(c, cx, cy)
        elif m == "SLEEPY": self.zs(c, cx, cy)
        elif m == "DIZZY": self.stars(c, cx, cy)
        elif m == "GRUMPY": self.anger(c, cx, cy)

    def draw_ray(self, c, i, cx, cy):
        d, steps = self.d, self.steps
        a = self.rayRot + i * 2 * PI / self.rays
        dx, dy = cos(a), sin(a); px, py = -dy, dx
        ln = self.rayLen * (0.82 + 0.18 * sin(i * 1.7))
        start = self.bodyR * 0.55
        flutter = 1.8 if hypot(self.vx, self.vy) > 200 * d else 1
        xs, ys = [], []
        for k in range(steps + 1):
            s = k / steps
            wave = sin(self.t * 3.4 * flutter + i * 1.3 - s * 4.5) * 3.6 * d * s
            bend = ln * 0.95 * s * s
            xs.append(cx + dx * (start + s * ln) + px * wave + self.windX * bend)
            ys.append(cy + dy * (start + s * ln) + py * wave + self.windY * bend)

        def normal(k):
            a_, b_ = max(k - 1, 0), min(k + 1, steps)
            tx, ty = xs[b_] - xs[a_], ys[b_] - ys[a_]
            l = max(hypot(tx, ty), 0.001)
            return -ty / l, tx / l

        hw = lambda k: 3.4 * d * (1 - k / steps) + 0.9 * d
        c.new_path()
        for k in range(steps + 1):
            nx, ny = normal(k); w = hw(k)
            (c.move_to if k == 0 else c.line_to)(xs[k] + nx * w, ys[k] + ny * w)
        for k in range(steps, -1, -1):
            nx, ny = normal(k); w = hw(k)
            c.line_to(xs[k] - nx * w, ys[k] - ny * w)
        c.close_path(); fill(c, ORANGE)
        c.new_path(); c.arc(xs[steps], ys[steps], hw(steps), 0, 2 * PI); fill(c, ORANGE)

    def draw_face(self, c, cx, cy):
        d, bodyR, m, t, moodT = self.d, self.bodyR, self.mood, self.t, self.moodT
        eyeR = bodyR * 0.44; pupR = eyeR * 0.46
        eyeY = cy - bodyR * 0.16; eyeDX = bodyR * 0.43
        blink = sin(PI * self.blinkT / 0.16) if self.blinkT >= 0 else 0
        wink = sin(PI * self.winkT / 0.45) if self.winkT >= 0 else 0
        ewink = min(1, moodT / 0.12) * min(1, max(0, emote_length("WINK") - moodT) / 0.15) if m == "WINK" else 0
        happy = m in ("HAPPY", "LAUGH", "SPIN")
        surprised = m == "SURPRISED"
        er = eyeR * 1.12 if surprised else eyeR
        line, brow = 1.6 * d, 2.4 * d

        if m in ("LOVE", "LAUGH", "WINK"):
            for side in (0, 1):
                bx = cx + (-1 if side == 0 else 1) * bodyR * 0.62
                oval(c, bx - 4.5 * d, cy + bodyR * 0.18, bx + 4.5 * d, cy + bodyR * 0.18 + 5 * d); fill(c, BLUSH)

        for side in (0, 1):
            ex = cx + (-eyeDX if side == 0 else eyeDX)
            if happy:
                arc_rect(c, ex - er * 0.7, eyeY - er * 0.2, ex + er * 0.7, eyeY + er * 1.0, 200, 140); stroke(c, INK, brow)
                continue
            if m == "LOVE":
                heart(c, ex, eyeY, er * 0.95); fill(c, HEART)
                circle(c, ex - er * 0.35, eyeY - er * 0.3, er * 0.18); fill(c, WHITE)
            elif m == "SLEEPY":
                arc_rect(c, ex - er * 0.7, eyeY - er * 0.9, ex + er * 0.7, eyeY + er * 0.4, 20, 140); stroke(c, INK, brow)
            elif m == "WINK" and side == 0 and ewink > 0.6:
                arc_rect(c, ex - er * 0.7, eyeY - er * 0.2, ex + er * 0.7, eyeY + er * 1.0, 200, 140); stroke(c, INK, brow)
            elif m == "DIZZY":
                circle(c, ex, eyeY, er); fill(c, WHITE)
                spiral(c, ex, eyeY, er * 0.78, t * 9 * (1 if side == 0 else -1)); stroke(c, INK, line)
                circle(c, ex, eyeY, er); stroke(c, INK, line)
            else:
                circle(c, ex, eyeY, er); fill(c, WHITE)
                p = self.pupils[side]
                pr = pupR * 0.75 if surprised else pupR
                circle(c, ex + p[0], eyeY + p[1], pr); fill(c, INK)
                circle(c, ex + p[0] - pr * 0.35, eyeY + p[1] - pr * 0.35, pr * 0.3); fill(c, WHITE)
                lid = max(blink, wink, ewink) if side == 0 else blink
                if m == "GRUMPY": lid = max(lid, 0.42)
                if lid > 0.01:
                    c.save(); circle(c, ex, eyeY, er); c.clip()
                    c.rectangle(ex - er, eyeY - er, 2 * er, 2 * er * lid); fill(c, BODY)
                    if lid < 0.99:
                        c.move_to(ex - er, eyeY - er + 2 * er * lid); c.line_to(ex + er, eyeY - er + 2 * er * lid)
                        stroke(c, INK, line)
                    c.restore()
                circle(c, ex, eyeY, er); stroke(c, INK, line)

            browY = eyeY - er - 2.6 * d
            raise_, tilt = 0, 0
            if m == "SURPRISED": raise_ = 3.5 * d
            elif m == "THINKING":
                if side == 0: raise_ = 2.5 * d
                else: raise_, tilt = -1 * d, 3 * d
            elif m == "TALKING": raise_ = abs(sin(t * 5)) * 1.5 * d
            elif m == "GRUMPY": raise_, tilt = -0.5 * d, 4 * d
            elif m == "SLEEPY": raise_ = -1.2 * d
            elif m == "LOVE": raise_ = 2 * d
            elif m == "WINK": raise_ = -1.2 * d if side == 0 else 2.6 * d
            elif m == "DIZZY": raise_ = sin(t * 8 + side * PI) * 2 * d
            elif self.trick == 1: raise_ = 1.5 * d
            inner = ex + er * 0.7 if side == 0 else ex - er * 0.7
            outer = ex - er * 0.7 if side == 0 else ex + er * 0.7
            c.move_to(outer, browY - raise_); c.line_to(inner, browY - raise_ + tilt); stroke(c, INK, brow)

        my = cy + bodyR * 0.5
        if m == "SURPRISED":
            oval(c, cx - 3 * d, my - 3.5 * d, cx + 3 * d, my + 3.5 * d); fill(c, INK)
        elif m == "TALKING":
            o = 1 + abs(sin(t * 12)) * 4
            oval(c, cx - 4 * d, my - o * 0.5 * d, cx + 4 * d, my + o * d); fill(c, INK)
        elif m == "THINKING":
            c.move_to(cx - 2 * d, my + 1 * d); c.line_to(cx + 4 * d, my - 0.5 * d); stroke(c, INK, line)
        elif m in ("HAPPY", "LOVE", "SPIN"):
            arc_rect(c, cx - 6 * d, my - 5 * d, cx + 6 * d, my + 4 * d, 10, 160); stroke(c, INK, brow)
        elif m == "LAUGH":
            o = 0.75 + 0.25 * abs(sin(moodT * 14))
            arc_rect(c, cx - 6.5 * d, my - 6 * d * o, cx + 6.5 * d, my + 6 * d * o, 0, 180, center=True); fill(c, INK)
            oval(c, cx - 3.2 * d, my + 1.8 * d * o, cx + 3.2 * d, my + 5.6 * d * o); fill(c, TONGUE)
        elif m == "WINK":
            arc_rect(c, cx - 3 * d, my - 4.5 * d, cx + 6.5 * d, my + 2.5 * d, 15, 140); stroke(c, INK, brow)
        elif m == "SLEEPY":
            o = 1 + 0.25 * sin(t * 1.1)
            oval(c, cx - 2.2 * d, my - 1.6 * d * o, cx + 2.2 * d, my + 2.4 * d * o); fill(c, INK)
        elif m == "GRUMPY":
            arc_rect(c, cx - 5 * d, my - 0.5 * d, cx + 5 * d, my + 6 * d, 200, 140); stroke(c, INK, brow)
        elif m == "DIZZY":
            for k in range(17):
                s = k / 16
                x = cx - 6 * d + s * 12 * d
                y = my + sin(s * 3 * PI * 2 + t * 6) * 1.6 * d
                (c.move_to if k == 0 else c.line_to)(x, y)
            stroke(c, INK, line)
        else:
            arc_rect(c, cx - 4.5 * d, my - 4 * d, cx + 4.5 * d, my + 2 * d, 20, 140); stroke(c, INK, line)

    def thinking_dots(self, c, cx, cy):
        d = self.d
        for k in range(3):
            ph = self.t * 3 - k * 0.5
            a = (120 + 135 * (0.5 + 0.5 * sin(ph))) / 255
            circle(c, cx + self.bodyR * 1.05 + k * 6 * d, cy - self.bodyR * 1.35 - k * 5 * d, (1.6 + k * 0.5) * d)
            fill(c, INK[:3] + (a,))

    def floating_hearts(self, c, cx, cy):
        d, bodyR = self.d, self.bodyR
        for k in range(3):
            p = (self.moodT * 0.8 + k / 3) % 1
            x = cx + (k - 1) * bodyR * 0.9 + sin(p * 6 + k) * 3 * d
            y = cy - bodyR * 1.1 - p * bodyR * 1.2
            heart(c, x, y, (2.6 + k * 0.6) * d); fill(c, HEART[:3] + (sin(p * PI),))

    def zs(self, c, cx, cy):
        d, bodyR = self.d, self.bodyR
        for k in range(3):
            p = (self.moodT * 0.45 + k / 3) % 1
            size = (7 + p * 7) * d
            c.select_font_face("DejaVu Sans", cairo.FONT_SLANT_NORMAL, cairo.FONT_WEIGHT_BOLD)
            c.set_font_size(size)
            ext = c.text_extents("z")
            x = cx + bodyR * 0.9 + p * bodyR * 0.9
            y = cy - bodyR * 0.9 - p * bodyR * 1.3
            c.move_to(x - ext[4] / 2, y)
            c.set_source_rgba(*INK[:3], sin(p * PI)); c.show_text("z"); c.new_path()

    def stars(self, c, cx, cy):
        d, bodyR = self.d, self.bodyR
        for k in range(3):
            a = self.t * 4 + k * 2 * PI / 3
            x = cx + cos(a) * bodyR * 1.0
            y = cy - bodyR * 1.3 + sin(a) * bodyR * 0.28
            r = 3.2 * d
            for j in range(10):
                aa = -PI / 2 + j * PI / 5
                rr = r if j % 2 == 0 else r * 0.45
                (c.move_to if j == 0 else c.line_to)(x + cos(aa) * rr, y + sin(aa) * rr)
            c.close_path(); fill(c, STAR)

    def anger(self, c, cx, cy):
        d, bodyR = self.d, self.bodyR
        pulse = 1 + 0.15 * sin(self.t * 10)
        x, y = cx + bodyR * 0.95, cy - bodyR * 1.05
        s, g = 3.2 * d * pulse, 1.1 * d
        for sx in (-1, 1):
            for sy in (-1, 1):
                c.move_to(x + sx * g, y + sy * s); c.line_to(x + sx * g, y + sy * g); c.line_to(x + sx * s, y + sy * g)
        stroke(c, HEART, 1.8 * d, join=cairo.LINE_JOIN_MITER)


# ---------------------------------------------------------------- cairo helpers

def fill(c, col):
    c.set_source_rgba(*col); c.fill()


def stroke(c, col, w, join=cairo.LINE_JOIN_ROUND):
    c.set_source_rgba(*col); c.set_line_width(w)
    c.set_line_cap(cairo.LINE_CAP_ROUND); c.set_line_join(join); c.stroke()


def circle(c, x, y, r):
    c.new_path(); c.arc(x, y, r, 0, 2 * PI)


def oval(c, l, t, r, b):
    c.new_path(); c.save()
    c.translate((l + r) / 2, (t + b) / 2); c.scale((r - l) / 2, (b - t) / 2)
    c.arc(0, 0, 1, 0, 2 * PI); c.restore()


def arc_rect(c, l, t, r, b, start, sweep, center=False):
    """Android drawArc: degrees clockwise from 3 o'clock inside the rect's oval."""
    c.new_path(); c.save()
    c.translate((l + r) / 2, (t + b) / 2); c.scale((r - l) / 2, (b - t) / 2)
    if center: c.move_to(0, 0)
    c.arc(0, 0, 1, math.radians(start), math.radians(start + sweep))
    if center: c.close_path()
    c.restore()


def heart(c, x, y, s):
    c.new_path()
    c.move_to(x, y + s * 0.95)
    c.curve_to(x - s * 1.25, y + s * 0.1, x - s * 1.0, y - s * 1.05, x, y - s * 0.4)
    c.curve_to(x + s * 1.0, y - s * 1.05, x + s * 1.25, y + s * 0.1, x, y + s * 0.95)
    c.close_path()


def spiral(c, x, y, r, spin):
    c.new_path()
    for k in range(41):
        s = k / 40
        a = spin + s * 2.2 * 2 * PI
        (c.move_to if k == 0 else c.line_to)(x + cos(a) * r * s, y + sin(a) * r * s)
