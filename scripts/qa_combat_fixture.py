#!/usr/bin/env python3
"""Generate an original, standalone visual QA preview; no Unity or game inputs.

Standard library only. Run with --out <new-directory> or with --self-test.
No fixture is imported by BYBUS; its authored assets are private test data.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import struct
import zlib
from pathlib import Path

W, H, FRAMES = 352, 208, 8
LANES = ("Texture", "Animation", "VFX")
TRACKS = (
    ((110, 111), (128, 101), (147, 102), (158, 119),
     (144, 134), (122, 136), (103, 130), (98, 118)),
    ((110, 91), (132, 80), (160, 76), (166, 94),
     (159, 130), (148, 147), (122, 150), (102, 132)),
)


def rect(image, bounds, color):
    x0, y0, x1, y1 = bounds
    x0, y0, x1, y1 = max(0, x0), max(0, y0), min(W, x1), min(H, y1)
    if x1 <= x0 or y1 <= y0:
        return
    line = bytes(color) * (x1 - x0)
    for y in range(y0, y1):
        start = (y * W + x0) * 4
        image[start:start + len(line)] = line


def paint(image, x, y, color):
    if x < 0 or x >= W or y < 0 or y >= H:
        return
    off = (y * W + x) * 4
    rgb, a = color[:3], color[3]
    for i in range(3):
        image[off + i] = (rgb[i] * a + image[off + i] * (255 - a) + 127) // 255


def disc(image, x, y, radius, color):
    for j in range(-radius, radius + 1):
        for i in range(-radius, radius + 1):
            if i * i + j * j <= radius * radius:
                paint(image, x + i, y + j, color)


def line(image, a, b, color, width=1):
    dx, dy = b[0] - a[0], b[1] - a[1]
    n = max(abs(dx), abs(dy), 1)
    for i in range(n + 1):
        disc(image, a[0] + dx * i // n, a[1] + dy * i // n, width, color)


def background():
    bg = bytearray(W * H * 4)
    for y in range(H):
        rect(bg, (0, y, W, y + 1), (15 + y // 17, 23 + y // 13, 39 + y // 8, 255))
    for x in (22, 171, 323):
        rect(bg, (x, 27, x + 1, 174), (42, 56, 79, 255))
    for x, y, r in ((59, 54, 11), (310, 36, 6), (288, 65, 2), (181, 42, 1)):
        disc(bg, x, y, r, (120, 153, 189, 116))
    rect(bg, (0, 174, W, 176), (136, 161, 181, 255))
    for i in range(0, W, 32):
        line(bg, (176, 176), (i, H - 1), (69, 91, 120, 170))
    return bytes(bg)


BASE = background()


def render(mask, frame):
    if not 0 <= mask < 8 or not 0 <= frame < FRAMES:
        raise ValueError("selection out of range")
    out = bytearray(BASE)
    texture, motion, vfx = (bool(mask & (1 << i)) for i in range(3))
    dark, bright, trim = ((25, 118, 120, 255), (102, 241, 215, 255), (224, 255, 240, 255)) if texture else (
        (160, 71, 41, 255), (255, 171, 86, 255), (255, 231, 166, 255))
    # Fixed silhouette. Only authored colors on the armor cells change.
    disc(out, 74, 165, 12, (5, 10, 19, 170))
    rect(out, (59, 101, 89, 146), dark)
    rect(out, (65, 104, 84, 135), bright)
    rect(out, (59, 141, 89, 148), trim)
    rect(out, (64, 145, 73, 170), (38, 49, 73, 255))
    rect(out, (78, 145, 87, 170), (38, 49, 73, 255))
    rect(out, (58, 163, 73, 170), trim)
    rect(out, (78, 163, 93, 170), trim)
    disc(out, 74, 83, 18, dark)
    rect(out, (58, 80, 89, 90), bright)
    rect(out, (69, 82, 90, 85), trim)
    for y in (111, 122, 133):
        rect(out, (70, y, 79, y + 3), trim)
    # Independently authored motion track; hand origin stays fixed.
    origin = (98, 114)
    grip = TRACKS[motion][frame]
    end = (grip[0] + (grip[0] - origin[0]) // 5 + 5,
           grip[1] + (grip[1] - origin[1]) // 5)
    line(out, origin, grip, (128, 154, 190, 255), 4)
    line(out, grip, end, (226, 233, 248, 255), 2)
    disc(out, *grip, 4, (211, 219, 246, 255))

    # Separate, manually scrubbable translucent particle system.
    col = (204, 129, 255) if vfx else (116, 191, 244)
    width, n = (6, 13) if vfx else (3, 8)
    disc(out, 248, 157, 18, (*col, 75))
    for i in range(n):
        x = 247 + (i % 5 - 2) * ((frame + 2) * (2 if vfx else 1))
        y = 148 - ((i * 13 + frame * (10 if vfx else 7)) % 76)
        disc(out, x, y, width + i % 3, (*col, 110 + 8 * (i % 5)))
        if vfx:
            line(out, (x - 5, y), (x + 5, y - 4), (244, 221, 255, 150))
    return bytes(out)


def png(rgba):
    def chunk(tag, payload):
        word = tag + payload
        return struct.pack(">I", len(payload)) + word + struct.pack(">I", zlib.crc32(word))
    raw = b"".join(b"\0" + rgba[y * W * 4:(y + 1) * W * 4] for y in range(H))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)) + chunk(
        b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def self_test(rendered):
    # Exact changed pixels must lie in each channel's non-overlapping window.
    spans = ((42, 94), (94, 194), (201, 295))
    evidence = {}
    for bit, name in enumerate(LANES):
        lo, hi = spans[bit]
        counts = []
        for frame in range(FRAMES):
            a, b = rendered[0, frame], rendered[1 << bit, frame]
            changed = [i for i in range(0, len(a), 4) if a[i:i + 4] != b[i:i + 4]]
            assert len(changed) >= 40, (name, frame, len(changed))
            assert all(lo <= i // 4 % W < hi for i in changed), (name, frame)
            # Independently toggle the lane in all four other-lane states.
            for mask in range(8):
                if mask & (1 << bit):
                    continue
                c, d = rendered[mask, frame], rendered[mask | (1 << bit), frame]
                assert [(i, d[i:i + 4]) for i in changed] == [(i, b[i:i + 4]) for i in changed]
                assert all(c[i:i + 4] == d[i:i + 4] for i in range(0, len(c), 4)
                           if not lo <= i // 4 % W < hi)
            counts.append(len(changed))
        a, b, a2 = render(0, 3), render(1 << bit, 3), render(0, 3)
        assert a == a2 and a != b and digest(a) == digest(a2)
        evidence[name] = {"changedPixelsByFrame": counts, "stock": digest(a),
                          "variant": digest(b), "restored": digest(a2)}
    assert len({digest(rendered[0, i]) for i in range(FRAMES)}) == FRAMES
    assert len({digest(rendered[7, i]) for i in range(FRAMES)}) == FRAMES
    return evidence


HTML = """<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Original combat visual fixture</title>
<style>
body{margin:auto;max-width:900px;padding:20px;color:#edf3fa;background:#101827;font:16px system-ui}
p{color:#c8d6e2} img{width:100%;max-width:704px;display:block;image-rendering:pixelated;border:1px solid #638099;margin:16px 0}
button,label{display:inline-block;margin:4px;padding:8px}button{cursor:pointer}code{overflow-wrap:anywhere}
</style><h1>Original combat visual fixture</h1>
<p>Standalone offline reference, not game or Unity acceptance. All art is procedural and original.</p>
<label><input type=checkbox id=a> Texture palette</label>
<label><input type=checkbox id=b> Weapon animation</label>
<label><input type=checkbox id=c> Ghost particles</label><br>
<button id=stock>Restore stock</button><button id=play>Play</button>
<label>Frame <input id=frame type=range min=0 max=7 value=3><output id=value>3</output></label>
<img id=viewport alt="Original armored silhouette, weapon motion and translucent particles">
<p>RGBA SHA-256: <code id=hash></code></p>
<script>
const f=__DATA__;
const controls=['a','b','c'].map(id=>document.getElementById(id));
const frame=document.getElementById('frame'), view=document.getElementById('viewport');
function apply(){const mask=controls.reduce((m,c,i)=>m+(c.checked?1<<i:0),0);const row=f[mask][+frame.value];view.src='data:image/png;base64,'+row[0];document.getElementById('hash').textContent=row[1];document.getElementById('value').value=frame.value}
controls.forEach(c=>c.onchange=apply);frame.oninput=apply;
document.getElementById('stock').onclick=()=>{controls.forEach(c=>{c.checked=false});apply()};
let timer;document.getElementById('play').onclick=e=>{
if(timer){clearInterval(timer);timer=null;e.target.textContent='Play';return}
timer=setInterval(()=>{frame.value=(+frame.value+1)%8;apply()},180);e.target.textContent='Pause'};
apply();
</script></html>"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if not args.out and not args.self_test:
        parser.error("Supply --out or --self-test")
    if not __debug__:
        parser.error("Verified fixture generation requires assertions")
    rendered = {(mask, i): render(mask, i) for mask in range(8) for i in range(FRAMES)}
    result = self_test(rendered)
    print(json.dumps(result, indent=2))
    if args.out:
        args.out.mkdir(parents=False)
        data = [[(base64.b64encode(png(rendered[mask, i])).decode("ascii"),
                  digest(rendered[mask, i])) for i in range(FRAMES)] for mask in range(8)]
        (args.out / "preview.html").write_text(HTML.replace("__DATA__", json.dumps(data)), "utf-8")
        (args.out / "verification.json").write_text(json.dumps(result, indent=2) + "\n", "utf-8")


if __name__ == "__main__":
    main()
