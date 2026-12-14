"""Generate an original TrueType A/B font and two independent PNG icons for owned QA.

These assets are not a game mod. They contain no game or third-party material.
Requires fontTools for TTF. The PNGs use a fixed palette and no dependencies.
"""
import argparse
import struct
import zlib
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

PIXELS = (
    ("00100", "01110", "11111", "01110", "00100"),
    ("10001", "01010", "00100", "01010", "10001"),
)
PALETTES = (((23, 41, 60), (60, 220, 176)), ((34, 20, 7), (255, 170, 50)))


def glyph(rows):
    pen = TTGlyphPen(None)
    for y, row in enumerate(rows):
        for x, on in enumerate(row):
            if on == "1":
                x0 = 60 + 130 * x
                y0 = 90 + 130 * (4 - y)
                pen.moveTo((x0, y0))
                pen.lineTo((x0, y0 + 113))
                pen.lineTo((x0 + 113, y0 + 113))
                pen.lineTo((x0 + 113, y0))
                pen.closePath()
    return pen.glyph()


def make_font(path, variant):
    font = FontBuilder(1000, isTTF=True)
    names = [".notdef", "space", "privateMark"]
    font.setupGlyphOrder(names)
    font.setupCharacterMap({32: "space", 0xE031: "privateMark"})
    font.setupGlyf({".notdef": glyph(()), "space": glyph(()), "privateMark": glyph(PIXELS[variant])})
    font.setupHorizontalMetrics({".notdef": (760, 0), "space": (280, 0), "privateMark": (760, 60)})
    font.setupHorizontalHeader(ascent=800, descent=-200)
    family = f"BYBUSQA{variant}"
    font.setupNameTable({"familyName": family, "styleName": "Regular", "uniqueFontIdentifier": family + " 1.0",
                         "fullName": family + " Regular", "psName": family + "-Regular"})
    font.setupOS2(sTypoAscender=800, sTypoDescender=-200, usWinAscent=800, usWinDescent=200)
    font.setupPost()
    font.font["head"].created = font.font["head"].modified = 3786912000
    font.font.recalcTimestamp = False
    font.save(path)


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def make_icon(path, variant):
    size = 80
    palette = PALETTES[variant]
    scan = b"".join(b"\0" + b"".join(
        bytes(palette[int(PIXELS[1 - variant][y // 16][x // 16])]) for x in range(size)
    ) for y in range(size))
    header = struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(scan, 9)) + chunk(b"IEND", b""))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    target = parser.parse_args().output
    target.mkdir(parents=True, exist_ok=True)
    for variant in (0, 1):
        make_font(target / f"qa-{variant}.ttf", variant)
        make_icon(target / f"qa-{variant}.png", variant)


if __name__ == "__main__":
    main()
