"""Run with Pillow and Liberation Sans from repo root. Edit the Markdown inside README's details first."""

import base64
import io
import math
import re
import textwrap
from html import escape, unescape
from pathlib import Path
from functools import lru_cache
from PIL import Image, ImageFont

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
.copy text:not([fill="{bg}"]){{stroke:none}}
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
    return (
        y + 33,
        f'<rect x="{x / 2}" y="10" width="{w - x}" height="{y + 13}" rx="16" fill="{bg}" fill-opacity=".32"/>'
        + art,
    )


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
    return (
        y + 32,
        f'<rect x="{x / 2}" y="6" width="{w - x}" height="{y + 20}" rx="16" fill="{bg}" fill-opacity=".42"/>'
        + art,
    )


@lru_cache
def font(size, bold):
    # Liberation Sans is metrically compatible with Arial.
    return ImageFont.truetype(
        "LiberationSans-" + ("Bold" if bold else "Regular") + ".ttf", size
    )


def wrap(value, width, size, bold, mono):
    def fits(s):
        return (
            len(s) * size * 0.63 if mono else font(size, bold).getlength(s) * 1.05
        ) <= width

    line = ""
    for word in value.split():
        candidate = (line + " " + word).strip()
        if fits(candidate):
            line = candidate
            continue
        if line:
            yield line
        line = word
        while not fits(line):
            cut = len(line) - 1
            while cut > 1 and not fits(line[:cut]):
                cut -= 1
            yield line[:cut]
            line = line[cut:]
    if line:
        yield line


def blocks(body):
    """Preserve Markdown row boundaries, fenced examples and list items."""
    for block in re.split(r"\n\s*\n", body.strip()):
        if block.startswith("<"):
            continue
        rows = block.splitlines()
        if block.startswith("```"):
            yield "code", rows[0][3:], rows[1:-1]
        elif block.startswith("|"):
            yield (
                "table",
                "",
                [
                    [plain(c.strip()) for c in r.strip("|").split("|")]
                    for r in rows
                    if not r.startswith("|---")
                ],
            )
        else:
            for row in rows:
                item = row.startswith("- ")
                row = row.removeprefix("- ")
                label, _, rest = (
                    row[2:].partition("**") if row.startswith("**") else ("", "", row)
                )
                yield (
                    "item" if item else "paragraph",
                    label,
                    plain(rest.removeprefix(": ")),
                )


def section_panel(w, m, cuts=None):
    margin, pad = (12, 14) if m else (32, 24)
    start = margin + pad
    width = w - 2 * start
    size = 15 if m else 18
    gap = 14 if m else 20
    if cuts is not None:
        width -= 25  # leave space for the link arrow
    ink = "#e9ecf3"
    art = []

    def rect(x, y, width, height, fill, alpha, r=0):
        return f'<rect x="{x}" y="{y}" width="{width}" height="{height}" rx="{r}" fill="{fill}" fill-opacity="{alpha}"/>'

    def flow(x, y, value, limit, sz=size, bold=False, mono=False, color=ink):
        target = next((label for label in link_labels if label in value), None)
        pos = 0
        for line in wrap(value, limit, sz, bold, mono):
            markup = text(x, y + sz, line, sz, color, 700 if bold else 400, mono=mono)
            if target:
                pos = value.index(line, pos)
                start_at = value.index(target) - pos
                lo = max(0, start_at)
                hi = min(len(line), start_at + len(target))
                if lo < hi:
                    span = f'<tspan fill="{accent}" text-decoration="underline">{escape(line[lo:hi])}</tspan>'
                    markup = markup.replace(
                        ">" + escape(line) + "</text>",
                        ">" + escape(line[:lo]) + span + escape(line[hi:]) + "</text>",
                    )
                pos += len(line)
            art.append(markup)
            y += sz + 7
        return y

    def table(y, rows):
        # On phones pair each description with its own label and shortcut.
        three = len(rows[0]) == 3
        keys = rows[0][0] == "Keys"
        cols = [0, 208, 300] if three else [0, 232]
        if m:
            cols = [0, width - 68] if three else [0]
        head = 38 if m else 44
        art.append(rect(margin, y, w - 2 * margin, head, accent, 0.13))
        labels = rows[0] if not m else ["  /  ".join(rows[0])]
        for offset, label in zip(cols, labels):
            art.append(
                text(
                    start + offset,
                    y + head // 2 + 5,
                    label.upper(),
                    12 if m else 14,
                    accent,
                    700,
                    mono=True,
                )
            )
        y += head
        for row in rows[1:]:
            if cuts is not None:
                cuts.append(y)
            art.append(rect(start, y, width, 1, "white", 0.14))
            y += 12 if m else 16
            keysize = size - 1 if keys or three else size
            key_end = flow(
                start,
                y,
                row[0],
                cols[1] - 12 if len(cols) > 1 else width,
                keysize,
                True,
                keys or three,
                accent,
            )
            if three:
                flow(start + cols[1], y, row[1], 62, keysize, True, True, accent)
            offset = 0 if m else cols[-1]
            end = flow(start + offset, key_end + 4 if m else y, row[-1], width - offset)
            y = max(key_end, end) + (9 if m else 13)
        return y

    y = 24 if m else 36
    art.append(text(start, y + 13, kicker, 11 if m else 14, accent, 700, mono=True))
    y = flow(start, y + 24, title, width, 22 if m else 34, True, color="white") + gap
    for kind, label, data in content:
        if cuts is not None and desktop:
            cuts.append(y - gap // 2)
        if kind == "table":
            y = table(y, data) + gap
        elif kind == "code":
            top = y
            inset = 10 if m else 16
            y += inset
            code = []
            for command in data:
                cmd, sep, note = command.partition("  # ")
                if sep:
                    code.append(("# " + note, "#afb6c4"))
                code.append((cmd.rstrip(), accent))
            for line, color in code:
                y = flow(
                    start + inset,
                    y,
                    line,
                    width - 2 * inset,
                    13 if m else 16,
                    mono=True,
                    color=color,
                )
                if color == accent:
                    y += 6
            y += inset - 6
            art.insert(0, rect(start, top, width, y - top, "black", 0.46, 9))
            art.append(rect(start, top, 3, y - top, accent, 0.8, 1))
            y += gap
        else:
            inset = 16 if kind == "item" else 0
            if inset:
                art.append(
                    f'<circle cx="{start + 3}" cy="{y + size - 5}" r="3" fill="{accent}"/>'
                )
            if label:
                y = (
                    flow(
                        start + inset, y, label, width - inset, bold=True, color=accent
                    )
                    + 3
                )
            y = flow(start + inset, y, data, width - inset)
            y += gap if data else 4
    h = y + (10 if m else 16)
    shell = rect(margin, 6, w - 2 * margin, h - 12, bg, 0.58, 16)
    return h, shell + '<g class="copy">' + "".join(art) + "</g>"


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
lines = []
picture("platforms", title, panel)
base = "https://github.com/radiantfalcon/OpenTunes"
platforms = (
    [
        ("platform-windows", base + "-desktop/releases/latest", 33),
        ("terminal", "#cli-usage", 34),
        ("platform-android", base, 33),
    ]
    if desktop
    else [
        ("platform-android", base + "/releases/latest", 20),
        ("platform-termux", "cli/legacy/README.md", 20),
        ("platform-linux", "cli/README.md", 20),
        ("platform-macos", "cli/README.md", 20),
        ("platform-windows", base + "-desktop", 20),
    ]
)


def platform_tile(w, m):
    size = 38 if m else 52
    icon = Path(f"docs/icons/{symbol}-dark.svg").read_text()
    icon = icon.replace(
        "<svg ", f'<svg x="{(w - size) / 2}" y="8" width="{size}" height="{size}" ', 1
    )
    caption = text(w / 2, size + 25, label, 11 if m else 17, "white", 700, True)
    return (
        size + 46,
        f'<rect width="{w}" height="{size + 36}" fill="{bg}" fill-opacity=".46"/>'
        + icon
        + caption,
    )


labels = re.findall("<b>(.*?)</b>", source.split("<table")[1].split("</table>")[0])
for label, (symbol, link, span) in zip(labels, platforms, strict=True):
    picture("os-" + symbol.removeprefix("platform-"), label, platform_tile, span, link)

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


def install_links(body):
    # GitHub links whole images. Crop the same layout at row boundaries so
    # each link works anywhere on its row without breaking the shader grid.
    rows = [line for line in body.splitlines() if line and not line.startswith("|---")]
    layouts = {}
    for w in (390, 900):
        cuts = []
        height, art = section_panel(w, w == 390, cuts)
        bounds = [0, *cuts, height]
        if desktop:
            bounds.pop(1)  # include the heading with the Windows installer
        assert len(bounds) == len(rows) + 1
        layouts[w] = (bounds, art)

    for index, row in enumerate(rows):
        match = re.search(r"\[([^]]+)\]\(([^)]+)\)", row)
        link = match[2] if match else None

        def stripe(w, m):
            bounds, art = layouts[w]
            top, bottom = bounds[index : index + 2]
            h = bottom - top
            result = f'<g transform="translate(0 {-top})">{art}</g>'
            if link:
                x = w - (35 if m else 66)
                y = h - (h // 2 if index else (h - bounds[0]) // 4)
                result += f'<path d="M-6 6L6 -6M-5 -6H6V5" transform="translate({x} {y})" stroke="{accent}" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
            return h, result

        key = slug if index == 0 else f"{slug}-{index}"
        description = plain(row.strip("|").removeprefix("- ")).replace(" | ", " — ")
        picture(
            key, (title + " — " if index == 0 else "") + description, stripe, link=link
        )


for i, section in enumerate(sections, 3):
    title, body = section.strip().split("\n", 1)
    slug = re.sub("[^a-z0-9 -]", "", title.lower()).replace(" ", "-")
    output.append(f'<a name="{slug}"></a>')
    kicker = f"{i:02}   /   {name.upper()}"
    link_labels = (
        re.findall(r"\[([^]]+)\]\([^)]+\)", body)
        if title == "Download & install"
        else []
    )
    content = list(blocks(body))
    alt = plain(re.sub(r"<[^>]*>", "", body).strip())
    if title == "Download & install":
        install_links(body)
    else:
        picture(slug, title + " — " + " ".join(alt.split()), section_panel)
assert all(percent == 0 for percent, _ in cursor.values())
output.append("</p>")
output.append(source.split("</h3>")[1].split("</p>")[1].strip() + "</p>")
output.append("<details>\n" + marker + "\n\n" + source + "\n\n</details>\n")
readme.write_text("\n\n".join(["".join(output[:-2]), *output[-2:]]))
