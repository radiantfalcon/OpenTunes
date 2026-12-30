"""Run with Pillow from repo root. Edit the Markdown inside README's details first."""

import base64
import io
import math
import re
import textwrap
from html import escape, unescape
from pathlib import Path
from PIL import Image

root = Path("docs/showcase")
readme = Path("README.md")
marker = "<summary>Text version · Copy commands, links and tables</summary>"
source = readme.read_text().split(marker)[-1].split("</details>")[0].strip()
desktop = "OpenTunes Desktop" in source
name = "OpenTunes-desktop" if desktop else "OpenTunes"
accent = "#e0e0e0" if desktop else "#93baff"
bg = "#090909" if desktop else "#030714"
# Frame strips from the public Cobalt Blocks (006) and Mono (008) previews.
# https://www.nesdesign.co/shaders/ascii-006
# https://www.nesdesign.co/shaders/ascii-008
sheet = Image.open(root / "frames.png")
shots = re.findall(r'<img src="(docs/cards/.*?)" alt="(.*?)"', source)
output = []
nav = re.findall(
    r'<a href="(.*?)">(?:<b>)?([^<]+)', source.split("-->")[1].split("<h2")[0]
)
sections = re.split(r"^##(?:#)? (?:<picture>.*?</picture> )?", source, flags=re.M)
first = "Features" if desktop else "Repository layout"
sections = sections[
    next(i for i, s in enumerate(sections) if s.startswith(first + "\n")) :
]


def plain(s):
    return re.sub(r"\[([^]]+)\]\([^)]+\)", r"\1", s.replace("**", "").replace("`", ""))


def text(x, y, s, size, color="white", weight=400, center=False, mono=False):
    font = "monospace" if mono else "Arial, sans-serif"
    return (
        f'<text x="{x}" y="{y}" text-anchor="{"middle" if center else "start"}" '
        f'font-family="{font}" font-weight="{weight}" font-size="{size}" fill="{color}">{escape(s)}</text>'
    )


# Each viewport has a separate page cursor. Adjacent SVGs share even the
# fractional cells at their edges, including the narrow navigation links.
row_height = {}
cursor = {900: (0, 0), 390: (0, 0)}


def reflect(n, last):
    return last - abs(n % (2 * last) - last)


def background(viewport, x, y, w, h):
    pitch = 6
    left, top = int(x // pitch), y // pitch
    cols = math.ceil((x + w) / pitch) - left
    rows = math.ceil((y + h) / pitch) - top
    # Bend the sample coordinates gradually along the page. Reflected
    # sampling extends the source without jumping back to its first row.
    samples = []
    for v in range(top, top + rows):
        drift = 23 * math.sin(v / 43) + 13 * math.sin(v / 17)
        for u in range(left, left + cols):
            sx = reflect(round(u + (133 - viewport / pitch) / 2 + drift), 132)
            sy = reflect(
                round(
                    v + 10 * math.sin(u / 17 + v / 31) + 6 * math.sin(u / 31 - v / 21)
                ),
                70,
            )
            samples.append(sy * 133 + sx)

    strip = Image.new("P", (cols, rows * 48))
    palette = sheet.getpalette()
    if desktop:
        palette = [max(0, min(255, 2 * (v - 12))) for v in palette]
    strip.putpalette(palette)
    pixels = sheet.tobytes()
    strip.putdata([pixels[i * 71 * 133 + k] for i in range(48) for k in samples])
    buf = io.BytesIO()
    strip.save(buf, "PNG")
    data = base64.b64encode(buf.getvalue()).decode()
    cell = (
        '<path d="M2 0h2v1H2zM1 1h1v3H1zM4 1h1v3H4zM2 4h2v1H2z"/>'
        if desktop
        else '<rect x="1" y="1" width="4" height="4"/>'
    )
    dx, dy = left * pitch - x, top * pitch - y
    duration = 4 if desktop else 6
    return f"""<defs>
<pattern id="grid" x="{dx}" y="{dy}" width="6" height="6" patternUnits="userSpaceOnUse"><g fill="white">{cell}</g></pattern>
<mask id="mesh"><rect width="100%" height="100%" fill="url(#grid)"/></mask>
<linearGradient id="light" gradientUnits="userSpaceOnUse" x1="{-x}" x2="{viewport - x}">
<stop stop-color="{bg}" stop-opacity=".61"/><stop offset=".54" stop-color="{bg}" stop-opacity=".68"/><stop offset="1" stop-color="{bg}" stop-opacity=".17"/></linearGradient>
</defs>
<style>text:not([fill="{bg}"]){{paint-order:stroke;stroke:{bg};stroke-width:2px;stroke-linejoin:round}}
@media(prefers-reduced-motion:no-preference){{.flow{{animation:flow {duration}s steps(47,end) infinite alternate}}@keyframes flow{{to{{transform:translateY(-{rows * pitch * 47}px)}}}}}}</style>
<g mask="url(#mesh)"><image class="flow" x="{dx}" y="{dy}" width="{cols * pitch}" height="{rows * pitch * 48}" preserveAspectRatio="none" style="image-rendering:pixelated" href="data:image/png;base64,{data}"/></g>
<rect width="100%" height="100%" fill="url(#light)"/>"""


def picture(key, alt, draw, width=100, link=None):
    paths = []
    for viewport, suffix in [(900, ""), (390, "-small")]:
        percent, y = cursor[viewport]
        x = viewport * percent / 100
        w = viewport * width / 100
        h, art = draw(w, viewport == 390)
        if percent:
            assert h == row_height[viewport], "Uneven row"
        row_height[viewport] = h
        percent += width
        assert percent <= 100
        cursor[viewport] = (0, y + h) if percent == 100 else (percent, y)
        path = root / f"{key}{suffix}.svg"
        field = background(viewport, x, y, w, h)
        path.write_text(
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}"><rect width="100%" height="100%" fill="{bg}"/>{field}{art}</svg>\n'
        )
        paths.append(path)
    tag = f'<picture><source media="(max-width: 800px)" srcset="{paths[1]}"><img align="top" width="{width}%" src="{paths[0]}" alt="{escape(alt)}"></picture>'
    output.append(f'<a href="{link}">{tag}</a>' if link else tag)


def hero(w, m):
    x = 22 if m else 48
    y = 46 if m else 64
    logo = base64.b64encode((root / "logo.png").read_bytes()).decode()
    art = f"""<g transform="translate({x} {y - 25})">
<clipPath id="icon"><rect width="50" height="50" rx="12"/></clipPath>
<rect width="50" height="50" rx="12" fill="black"/>
<image style="animation:none" width="50" height="50" clip-path="url(#icon)" href="data:image/png;base64,{logo}"/>
<rect width="50" height="50" rx="12" fill="none" stroke="white" stroke-opacity=".22"/>
</g>"""
    art += text(
        x + 65,
        y + 5,
        "WINDOWS   /   RUST" if desktop else "ANDROID   /   TERMINAL",
        13,
        accent,
        700,
        mono=True,
    )
    y += 75 if m else 110
    art += text(x, y, "OpenTunes", 55 if m else 99, weight=700)
    if desktop:
        y += 42 if m else 65
        art += text(x, y, "Desktop", 41 if m else 66, accent, 700)
    y += 20
    for s, size, color in [
        (re.search("<h3.*?>(.*?)</h3>", source)[1], 18 if m else 24, "white"),
        (
            source.split("</h3>")[1].split("</p>")[0].split(">")[-1].strip(),
            15 if m else 19,
            "#ddd",
        ),
    ]:
        for line in textwrap.wrap(
            s, (30 if m else 47) if color == "white" else (39 if m else 55)
        ):
            y += size + 7
            art += text(x, y, line, size, color, 600 if color == "white" else 400)
        y += 7
    return y + 33, art


def panel(w, m):
    x = 21 if m else 45
    y = 40 if m else 53
    art = text(x, y, kicker, 11 if m else 14, accent, 700, mono=True)
    y += 36 if m else 49
    art += text(x, y, title, 21 if m else 37, weight=700)
    for line in lines:
        bold = line.startswith("**")
        code = line.startswith("`")
        size = (15 if m else 19) + (1 if bold else 0) - (2 if code else 0)
        limit = int((w - 2 * x) / size / (0.64 if code else 0.57))
        y += 14 if bold else 6
        for part in textwrap.wrap(plain(line), limit):
            y += size + 7
            art += text(
                x,
                y,
                part,
                size,
                accent if bold or code else "#e3e5eb",
                700 if bold else 400,
                mono=code,
            )
    return y + 32, art


def button(w, m):
    h = 50 if m else 65
    color = accent if label == "Download" else bg
    art = f'<rect width="{w}" height="{h}" fill="{color}" fill-opacity="{0.86 if color == accent else 0.12}" stroke="{accent}" stroke-opacity=".25"/>'
    return (
        h,
        art
        + text(
            w / 2,
            h / 2 + 5,
            label,
            10 if m else 16,
            bg if color == accent else "white",
            700,
            True,
        ),
    )


output.append('<p align="center">')
picture("cover", name, hero)
for j, (href, label) in enumerate(nav):
    label = unescape(label)
    if href.startswith("#"):
        href = href.replace("#-", "#")
    picture(
        "nav" + str(j),
        label,
        button,
        [14, 19, 15, 8, 10, 21, 13][j] if desktop else [15, 18, 13, 19, 25, 10][j],
        href,
    )
title = "Available on"
kicker = "01   /   PLATFORMS"
lines = [
    "   ·   ".join(
        re.findall("<b>(.*?)</b>", source.split("<table")[1].split("</table>")[0])
    )
]
picture("platforms", lines[0], panel)
output.append('<a name="screenshots"></a>')
for i, (path, alt) in enumerate(shots):
    if i in (0, 6):
        title = (
            "Screenshots"
            if desktop
            else ("Screenshots  /  Android" if i == 0 else "Terminal (CLI)")
        )
        kicker = "02   /   SELECT A SCREENSHOT TO EXPAND"
        lines = []
        picture("gallery" + str(i), title, panel)

    # Keep the original screenshot intact and reveal the field in the gutters.
    def thumbnail(w, m):
        pad = 9 if m else 17
        width = (round(w * 100 / span / 3) if span in (33, 34) else w) - 2 * pad
        with Image.open(path) as shot:
            height = round(width * shot.height / shot.width)
        data = base64.b64encode(Path(path).read_bytes()).decode()
        art = f'<image x="{(w - width) / 2}" y="{pad}" width="{width}" height="{height}" href="data:image/webp;base64,{data}"/>'
        return height + 2 * pad, art

    span = 50 if desktop else (100 if i >= 6 else [33, 34, 33][i % 3])
    picture(f"shot{i + 1}", alt, thumbnail, span, f"{root}/{i + 1}.md")
    count = len(shots)
    controls = (
        f"[← Previous]({(i - 1) % count + 1}.md)　 **{i + 1:02} / {count:02}**　 "
        f"[Next →]({(i + 1) % count + 1}.md)　 [Back to screenshots](../../README.md#screenshots)"
    )
    (root / f"{i + 1}.md").write_text(
        f"{controls}\n\n[![{alt}](../../{path})](../../{path})\n\n{controls}\n"
    )
for i, section in enumerate(sections, 3):
    title, body = section.strip().split("\n", 1)
    slug = re.sub("[^a-z0-9 -]", "", title.lower()).replace(" ", "-")
    output.append(f'<a name="{slug}"></a>')
    kicker = f"{i:02}   /   {name.upper()}"
    lines = []
    code = False
    for row in body.splitlines():
        if row.startswith("```"):
            code = not code
        elif row.startswith("|"):
            if not row.startswith("|---"):
                cells = [s.strip() for s in row.strip("|").split("|")]
                lines.extend(["**" + "   ".join(cells[:-1]) + "**", cells[-1]])
        elif row.strip() and not row.strip().startswith("<"):
            lines.append("`" + row if code else row)
    picture(slug, title + " — " + " ".join(map(plain, lines)), panel)
assert all(percent == 0 for percent, _ in cursor.values())
output.append("</p>")
output.append(source.split("</h3>")[1].split("</p>")[1].strip() + "</p>")
output.append("<details>\n" + marker + "\n\n" + source + "\n\n</details>\n")
readme.write_text("\n\n".join(["".join(output[:-2]), *output[-2:]]))
