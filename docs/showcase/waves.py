"""Generate a looping indexed texture directly in page coordinates."""

from math import sin, cos, tau
from functools import lru_cache

FRAMES = 72
COLORS = [
    (2, 5, 15),
    (6, 18, 59),
    (16, 53, 157),
    (45, 102, 248),
    (114, 173, 255),
    (220, 238, 255),
]


@lru_cache
def palette():
    result = bytearray()
    for i in range(32):
        level = i * (len(COLORS) - 1) / 31
        j = min(int(level), len(COLORS) - 2)
        for a, b in zip(COLORS[j], COLORS[j + 1]):
            result.append(round(a + (b - a) * (level - j)))
    return bytes(result)


def field(left, top, cols, rows, viewport):
    """Move two crossing wave fronts in a circle through a warped grid.

    Each SVG has its own playback clock. Ease displacement to zero on cuts
    so neighboring images meet even if one is paused or loads late.
    """
    cells = []
    for y in range(rows):
        v = (top + y) / 12
        for x in range(cols):
            u = (left + x - viewport / 12) / 12
            edge = min(y, rows - y - 1)
            if left > 0:
                edge = min(edge, x)
            if (left + cols) * 6 < viewport:
                edge = min(edge, cols - x - 1)
            t = min(1, edge / max(2, min(10, rows // 2, cols // 2)))
            motion = t * t * (3 - 2 * t)
            bend = v + 0.55 * sin(1.05 * u + 0.37 * v)
            phase = (
                1.43 * bend
                - 0.76 * u
                + 1.18 * sin(0.76 * v + 0.54 * u)
                + 0.44 * cos(1.7 * u - 0.8 * v)
            )
            angle = 0.62 * u + 0.35 * v + 0.7 * sin(v)
            glow = 0.82 + 0.27 * sin(0.65 * u - 0.95 * v)
            cells.append((phase, motion * cos(angle), motion * sin(angle), glow))

    # A soft shoulder around each ridge, plus a thin second band of light.
    ramp = []
    for i in range(512):
        a = tau * i / 512
        light = (0.5 + 0.5 * cos(a)) ** 3 + 0.27 * (0.5 + 0.5 * cos(a * 2 - 2.1)) ** 7
        ramp.append(29 * light)
    for frame in range(FRAMES):
        angle = tau * frame / FRAMES
        dx, dy = cos(angle) * 1.35, sin(angle) * 1.35
        yield bytes(
            min(31, int(g * ramp[int((p + dx * a + dy * b) * 512 / tau) & 511]))
            for p, a, b, g in cells
        )
