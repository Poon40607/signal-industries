"""Draws the block textures and the icon of the mod. Usage: python tools/generate_textures.py

Only the Python standard library is needed. The PNGs are committed, so this has to be
run only when the artwork changes.
"""
from pathlib import Path
import struct
import zlib

ASSETS = Path(__file__).absolute().parent.parent / "src/main/resources/assets/signal_industries"
OUT = ASSETS / "textures/block"
SIZE = 16
# Launchers and websites show the icon larger than a block, and would blur it otherwise.
ICON_SCALE = 16

# Base, highlight and shadow of a device casing
STEEL = ((0x5B, 0x64, 0x70), (0x82, 0x8D, 0x9A), (0x3A, 0x41, 0x4A))
REDSTONE = ((0x7A, 0x3B, 0x38), (0xA3, 0x5A, 0x54), (0x4D, 0x22, 0x21))
GOLD = ((0xB0, 0x8A, 0x2E), (0xDD, 0xB8, 0x55), (0x73, 0x57, 0x18))
EARTH = ((0x6B, 0x4A, 0x30), (0x93, 0x6C, 0x4B), (0x43, 0x2D, 0x1C))
COPPER_CASING = ((0xB5, 0x62, 0x36), (0xDD, 0x8C, 0x5E), (0x76, 0x3C, 0x1E))
GRAPHITE = ((0x3E, 0x44, 0x4F), (0x62, 0x6B, 0x79), (0x25, 0x29, 0x30))
BLUE = ((0x35, 0x5F, 0x8C), (0x5D, 0x8A, 0xB8), (0x20, 0x3C, 0x5C))
PANEL, LED_OFF = (0x12, 0x16, 0x1A), (0x2B, 0x33, 0x3B)
GREEN, AMBER, RED = (0x3D, 0xDC, 0x6A), (0xFF, 0xB5, 0x2E), (0xFF, 0x4D, 0x3D)
CABLE, CABLE_DARK = (0x33, 0x38, 0x3F), (0x22, 0x26, 0x2B)
COPPER, COPPER_DARK = (0xD0, 0x80, 0x4E), (0x9C, 0x5B, 0x36)
COLUMN_COLORS = [GREEN, GREEN, GREEN, AMBER, RED]
ROWS = 3
# A selection of the channel colors: white, orange, light blue, yellow, lime, purple, blue, red
TERMINALS = [(0xF9, 0xFF, 0xFE), (0xF9, 0x80, 0x1D), (0x3A, 0xB3, 0xDA), (0xFE, 0xD8, 0x3D),
             (0x80, 0xC7, 0x1F), (0x89, 0x32, 0xB8), (0x3C, 0x44, 0xAA), (0xB0, 0x2E, 0x26)]
WATER = (0x3F, 0x8F, 0xE0)
# With opacity. All other textures are opaque.
CLEAR, GLARE = (0, 0, 0, 0), (0xFF, 0xFF, 0xFF, 0x50)


def rect(pixels, x, y, width, height, color):
    for row in range(y, y + height):
        for column in range(x, x + width):
            pixels[row][column] = color


def casing(metal):
    base, light, dark = metal
    pixels = [[base] * SIZE for _ in range(SIZE)]
    rect(pixels, 0, 0, SIZE, 1, light)
    rect(pixels, 0, 0, 1, SIZE, light)
    rect(pixels, 0, SIZE - 1, SIZE, 1, dark)
    rect(pixels, SIZE - 1, 0, 1, SIZE, dark)
    return pixels


def side(metal, level):
    """Five columns of three LEDs. They fill bottom to top, then left to right."""
    pixels = casing(metal)
    rect(pixels, 1, 2, 14, 13, PANEL)
    for index in range(len(COLUMN_COLORS) * ROWS):
        column, row = divmod(index, ROWS)
        color = COLUMN_COLORS[column] if index < level else LED_OFF
        rect(pixels, 1 + column * 3, 11 - row * 4, 2, 3, color)
    return pixels


def end(metal):
    pixels = casing(metal)
    for x, y in [(2, 2), (13, 2), (2, 13), (13, 13)]:
        pixels[y][x] = metal[2]
    rect(pixels, 5, 5, 6, 6, metal[2])
    rect(pixels, 6, 6, 4, 4, PANEL)
    return pixels


def tank_side(metal):
    """A window. The water behind it belongs to the model."""
    pixels = casing(metal)
    rect(pixels, 1, 2, 14, 13, metal[2])
    rect(pixels, 2, 3, 12, 11, CLEAR)
    for offset in range(4):
        pixels[7 - offset][3 + offset] = GLARE
        pixels[8 - offset][3 + offset] = GLARE
    return pixels


def pump_side(metal, running):
    """An arrow in the direction of the flow. It points up here, and the model turns it."""
    pixels = casing(metal)
    rect(pixels, 3, 4, 10, 10, PANEL)
    color = GREEN if running else LED_OFF
    for row in range(4):
        rect(pixels, 7 - row, 5 + row, 2 + 2 * row, 1, color)
    rect(pixels, 7, 9, 2, 4, color)
    return pixels


def pump_opening(metal, inside):
    """A flange with four bolts around the pipe."""
    pixels = casing(metal)
    rect(pixels, 3, 3, 10, 10, metal[2])
    for x, y in [(3, 3), (12, 3), (3, 12), (12, 12)]:
        pixels[y][x] = metal[1]
    rect(pixels, 5, 5, 6, 6, PANEL)
    rect(pixels, 6, 6, 4, 4, inside)
    return pixels


def controller_side(metal, lamp, code):
    """A screen with lines of a program, a lamp, and terminals in the channel colors."""
    pixels = casing(metal)
    rect(pixels, 2, 2, 12, 7, PANEL)
    for row, (indent, length) in enumerate([(0, 7), (2, 5), (0, 4)]):
        rect(pixels, 3 + indent, 3 + row * 2, length, 1, code)
    rect(pixels, 2, 11, 4, 3, metal[2])
    rect(pixels, 3, 11, 2, 3, lamp)
    for index, color in enumerate(TERMINALS):
        row, column = divmod(index, 4)
        pixels[11 + row * 2][7 + column * 2] = color
    return pixels


def terminal_front(metal, alarm):
    """A large screen with a graph and two bars, and a wide lamp below it."""
    pixels = casing(metal)
    rect(pixels, 2, 2, 12, 9, PANEL)
    for x, height in enumerate([2, 2, 3, 4, 4, 5, 4]):
        pixels[9 - height][3 + x] = AMBER if alarm else GREEN
    rect(pixels, 3, 9, 7, 1, LED_OFF)
    rect(pixels, 11, 5, 1, 5, WATER)
    rect(pixels, 12, 3, 1, 7, RED if alarm else GREEN)
    rect(pixels, 2, 12, 12, 2, metal[2])
    rect(pixels, 3, 12, 6, 2, RED if alarm else LED_OFF)
    for index, color in enumerate(TERMINALS[1:5]):
        pixels[12 + index // 2][11 + index % 2 * 2] = color
    return pixels


def terminal_side(metal):
    """Slots for the air."""
    pixels = casing(metal)
    for y in range(4, 13, 2):
        rect(pixels, 4, y, 8, 1, metal[2])
    return pixels


def cable():
    """Top left 4x4: junction and cable ends. Columns 6 to 9: sheath with a copper stripe."""
    pixels = [[CABLE] * SIZE for _ in range(SIZE)]
    rect(pixels, 0, 0, 4, 4, CABLE_DARK)
    rect(pixels, 1, 1, 2, 2, COPPER)
    rect(pixels, 6, 0, 4, SIZE, CABLE_DARK)
    rect(pixels, 7, 0, 2, SIZE, COPPER)
    for y in range(0, SIZE, 4):
        rect(pixels, 7, y, 2, 1, COPPER_DARK)
    return pixels


def channel_marker():
    """Light, because the game multiplies it with the channel color."""
    return [[(0xF4, 0xF4, 0xF4)] * SIZE for _ in range(SIZE)]


def enlarge(pixels, scale):
    return [[pixel for pixel in row for _ in range(scale)] for row in pixels for _ in range(scale)]


def png(pixels):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    has_alpha = any(len(pixel) == 4 for row in pixels for pixel in row)
    if has_alpha:
        pixels = [[pixel if len(pixel) == 4 else (*pixel, 0xFF) for pixel in row] for row in pixels]
    raw = b"".join(b"\0" + bytes(channel for pixel in row for channel in pixel) for row in pixels)
    header = struct.pack(">IIBBBBB", len(pixels[0]), len(pixels), 8, 6 if has_alpha else 2, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    textures = {
        "signal_cable": cable(),
        "channel_marker": channel_marker(),
        "fluid_tank_side": tank_side(STEEL),
        "fluid_tank_end": end(STEEL),
        "water_pump_side": pump_side(BLUE, running=False),
        "water_pump_side_running": pump_side(BLUE, running=True),
        "water_pump_front": pump_opening(BLUE, WATER),
        "water_pump_back": pump_opening(BLUE, LED_OFF),
        "programmable_controller_end": end(GRAPHITE),
        "programmable_controller_side_empty": controller_side(GRAPHITE, LED_OFF, LED_OFF),
        "programmable_controller_side_running": controller_side(GRAPHITE, GREEN, GREEN),
        "programmable_controller_side_stopped": controller_side(GRAPHITE, RED, RED),
        "programmable_controller_side_waiting": controller_side(GRAPHITE, AMBER, AMBER),
        "scada_terminal_front": terminal_front(GRAPHITE, alarm=False),
        "scada_terminal_front_alarm": terminal_front(GRAPHITE, alarm=True),
        "scada_terminal_side": terminal_side(GRAPHITE),
        "scada_terminal_end": end(GRAPHITE),
    }
    displays = {
        "signal_test_block": STEEL,
        "redstone_output": REDSTONE,
        "light_sensor": GOLD,
        "soil_moisture_sensor": EARTH,
        "temperature_sensor": COPPER_CASING,
    }
    for block, metal in displays.items():
        textures[f"{block}_end"] = end(metal)
        for level in range(len(COLUMN_COLORS) * ROWS + 1):
            textures[f"{block}_side_{level}"] = side(metal, level)
    for name, pixels in textures.items():
        (OUT / f"{name}.png").write_bytes(png(pixels))
    (ASSETS / "icon.png").write_bytes(png(enlarge(textures["scada_terminal_front"], ICON_SCALE)))


if __name__ == "__main__":
    main()
