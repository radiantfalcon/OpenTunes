"""Run with Pillow from repo root. Edit the Markdown inside README's details first."""

import base64
import io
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


def background(w, h, opacity):
    # Crop each sampled frame before embedding so small panels stay lightweight.
    rows = min(71, (h + 5) // 6)
    cols = min(133, (w + 5) // 6)
    strip = Image.new("P", (cols, 48 * rows))
    strip.putpalette(sheet.getpalette())
    for i in range(48):
        strip.paste(sheet.crop((0, i * 71, cols, i * 71 + rows)), (0, i * rows))
    buf = io.BytesIO()
    strip.save(buf, "PNG", bits=8)
    data = base64.b64encode(buf.getvalue()).decode()
    cell = (
        '<path d="M2 1h2v1H2zM1 2h1v2H1zM4 2h1v2H4zM2 4h2v1H2z"/>'
        if desktop
        else '<rect x="1" y="1" width="4" height="4"/>'
    )
    return f"""<defs>
<pattern id="grid" width="6" height="6" patternUnits="userSpaceOnUse"><g fill="white">{cell}</g></pattern>
<mask id="mesh"><rect width="100%" height="100%" fill="url(#grid)"/></mask>
<linearGradient id="fade"><stop stop-color="{bg}" stop-opacity=".99"/><stop offset=".48" stop-color="{bg}" stop-opacity=".86"/><stop offset="1" stop-color="{bg}" stop-opacity=".04"/></linearGradient>
<pattern id="field" width="{w}" height="{rows * 6}" patternUnits="userSpaceOnUse">
<image width="{w}" height="{rows * 6 * 48}" preserveAspectRatio="none" style="image-rendering:pixelated" href="data:image/png;base64,{data}"/>
</pattern></defs>
<style>@media(prefers-reduced-motion:no-preference){{image{{animation:flow 7s steps(47,end) infinite alternate}}@keyframes flow{{to{{transform:translateY(-{rows * 6 * 47}px)}}}}}}</style>
<rect width="100%" height="100%" mask="url(#mesh)" fill="url(#field)" opacity="{opacity}"/>
<rect width="100%" height="100%" fill="url(#fade)"/>"""


def picture(key, alt, draw, width=100, link=None):
    paths = []
    for viewport, suffix in [(900, ""), (390, "-small")]:
        w = round(viewport * width / 100)
        h, art, alpha = draw(w, viewport == 390)
        path = root / f"{key}{suffix}.svg"
        field = background(w, h, alpha) if alpha else ""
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
    return y + 33, art, 0.95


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
    return y + 32, art, 0.46 if not lines else 0.17


def button(w, m):
    h = 50 if m else 65
    color = accent if label == "Download" else bg
    art = f'<rect width="{w}" height="{h}" fill="{color}" stroke="{accent}" stroke-opacity=".25"/>'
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
        0,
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
    width = 50 if desktop else (100 if i >= 6 else [33, 34, 33][i % 3])
    output.append(
        f'<a href="{root}/{i + 1}.md"><img align="top" width="{width}%" src="{path}" alt="{alt}"></a>'
    )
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
output.append("</p>")
output.append(source.split("</h3>")[1].split("</p>")[1].strip() + "</p>")
output.append("<details>\n" + marker + "\n\n" + source + "\n\n</details>\n")
readme.write_text("\n\n".join(["".join(output[:-2]), *output[-2:]]))
