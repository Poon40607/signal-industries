"""Draws the signal test block textures. Usage: python tools/generate_textures.py

Only the Python standard library is needed. The PNGs are committed, so this has to be
run only when the artwork changes.
"""
from pathlib import Path
import struct
import zlib

OUT = Path(__file__).absolute().parent.parent / "src/main/resources/assets/signal_industries/textures/block"
SIZE = 16

STEEL, STEEL_LIGHT, STEEL_DARK = (0x5B, 0x64, 0x70), (0x82, 0x8D, 0x9A), (0x3A, 0x41, 0x4A)
PANEL, LED_OFF = (0x12, 0x16, 0x1A), (0x2B, 0x33, 0x3B)
GREEN, AMBER, RED = (0x3D, 0xDC, 0x6A), (0xFF, 0xB5, 0x2E), (0xFF, 0x4D, 0x3D)
COLUMN_COLORS = [GREEN, GREEN, GREEN, AMBER, RED]
ROWS = 3


def rect(pixels, x, y, width, height, color):
    for row in range(y, y + height):
        for column in range(x, x + width):
            pixels[row][column] = color


def casing():
    pixels = [[STEEL] * SIZE for _ in range(SIZE)]
    rect(pixels, 0, 0, SIZE, 1, STEEL_LIGHT)
    rect(pixels, 0, 0, 1, SIZE, STEEL_LIGHT)
    rect(pixels, 0, SIZE - 1, SIZE, 1, STEEL_DARK)
    rect(pixels, SIZE - 1, 0, 1, SIZE, STEEL_DARK)
    return pixels


def side(level):
    """Five columns of three LEDs. They fill bottom to top, then left to right."""
    pixels = casing()
    rect(pixels, 1, 2, 14, 13, PANEL)
    for index in range(len(COLUMN_COLORS) * ROWS):
        column, row = divmod(index, ROWS)
        color = COLUMN_COLORS[column] if index < level else LED_OFF
        rect(pixels, 1 + column * 3, 11 - row * 4, 2, 3, color)
    return pixels


def end():
    pixels = casing()
    for x, y in [(2, 2), (13, 2), (2, 13), (13, 13)]:
        pixels[y][x] = STEEL_DARK
    rect(pixels, 5, 5, 6, 6, STEEL_DARK)
    rect(pixels, 6, 6, 4, 4, PANEL)
    return pixels


def png(pixels):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    raw = b"".join(b"\0" + bytes(channel for pixel in row for channel in pixel) for row in pixels)
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for level in range(len(COLUMN_COLORS) * ROWS + 1):
        (OUT / f"signal_test_block_side_{level}.png").write_bytes(png(side(level)))
    (OUT / "signal_test_block_end.png").write_bytes(png(end()))


if __name__ == "__main__":
    main()
