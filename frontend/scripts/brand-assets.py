#!/usr/bin/env python3
"""Régénère les images de marque : la gemme facettée avec la balance de la justice.

Ajoute (ou remplace) la fenêtre sombre et la balance dans chaque SVG de la gemme,
puis rend les PNG, le favicon.ico et l'image Open Graph avec Chrome headless.

    python3 frontend/scripts/brand-assets.py

Dépendances : google-chrome (ou chromium) et ImageMagick (`magick`).
"""

from __future__ import annotations

import re
import shutil
import subprocess
import tempfile
from pathlib import Path

FRONT = Path(__file__).resolve().parent.parent
PUBLIC = FRONT / "public"
BRAND = PUBLIC / "brand"
INTER = FRONT / "node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2"

START, END = "<!-- justice:start -->", "<!-- justice:end -->"


def justice(prefix: str, bold: bool) -> str:
    """Fenêtre hexagonale sombre + balance, dans le repère 512 de la gemme (centre 256,249)."""
    k = 1.7 if bold else 1.0  # épaisseur des traits fins pour les petites tailles
    w = lambda v: f"{v * k:.1f}"
    pillar = 18 if bold else 12
    return f"""{START}
  <defs>
    <linearGradient id="{prefix}win" x1="256" y1="98" x2="256" y2="400" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#06040c"/><stop offset=".7" stop-color="#110c20"/><stop offset="1" stop-color="#1d1534"/>
    </linearGradient>
    <linearGradient id="{prefix}metal" x1="160" y1="126" x2="352" y2="372" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#efe9ff"/><stop offset=".45" stop-color="#bfa8ff"/><stop offset="1" stop-color="#8b5cf6"/>
    </linearGradient>
  </defs>
  <polygon points="256,98 358,184 358,308 256,400 154,308 154,184" fill="url(#{prefix}win)"/>
  <path d="M154 184L256 98L358 184" stroke="#000" stroke-opacity=".55" stroke-width="{w(4)}" stroke-linejoin="round"/>
  <path d="M358 308L256 400L154 308" stroke="#cbb8ff" stroke-opacity=".4" stroke-width="{w(2.4)}" stroke-linejoin="round"/>
  <g fill="url(#{prefix}metal)" stroke="url(#{prefix}metal)" stroke-linecap="round" stroke-linejoin="round">
    <polygon points="256,124 267,143 256,162 245,143" stroke="none"/>
    <rect x="{256 - pillar / 2}" y="160" width="{pillar}" height="192" rx="3" stroke="none"/>
    <path d="M192 186Q222 164 256 176Q290 164 320 186" fill="none" stroke-width="{w(7)}"/>
    <circle cx="256" cy="176" r="{w(8)}" stroke="none"/>
    <circle cx="192" cy="186" r="6" fill="none" stroke-width="{w(4)}"/>
    <circle cx="320" cy="186" r="6" fill="none" stroke-width="{w(4)}"/>
    <path d="M192 192L168 264M192 192L216 264M320 192L296 264M320 192L344 264" fill="none" stroke-width="{w(3.4)}"/>
    <path d="M164 264H220Q216 288 192 288Q168 288 164 264Z" stroke="none"/>
    <path d="M292 264H348Q344 288 320 288Q296 288 292 264Z" stroke="none"/>
    <polygon points="240,346 272,346 288,364 224,364" stroke="none"/>
  </g>
{END}"""


# fichier -> (préfixe d'id, version épaisse, id du dégradé de l'arête après laquelle insérer)
SVGS = {
    "brand/logo.svg": ("j", True, "gedge"),
    "brand/app-icon.svg": ("j", False, "gedge"),
    "brand/icon-maskable.svg": ("j", False, "gedge"),
    "brand/icon-tile.svg": ("j", False, "gedge"),
    "favicon.svg": ("j", True, "fedge"),
}


def patch_svgs() -> None:
    for rel, (prefix, bold, edge) in SVGS.items():
        path = PUBLIC / rel
        svg = path.read_text()
        svg = re.sub(rf"\n?{re.escape(START)}.*?{re.escape(END)}", "", svg, flags=re.S)
        anchor = re.search(rf'<polygon [^>]*stroke="url\(#{edge}\)"[^>]*/>', svg)
        if not anchor:
            raise SystemExit(f"{rel} : arête url(#{edge}) introuvable")
        svg = svg[: anchor.end()] + "\n" + justice(prefix, bold) + svg[anchor.end() :]
        path.write_text(svg)
        print("svg", rel)


def chrome() -> str:
    for name in ("google-chrome", "chromium", "chromium-browser"):
        if exe := shutil.which(name):
            return exe
    raise SystemExit("Chrome/Chromium introuvable")


def shoot(html: str, out: Path, width: int, height: int) -> None:
    with tempfile.TemporaryDirectory() as tmp:
        page = Path(tmp) / "page.html"
        page.write_text(html)
        subprocess.run(
            [chrome(), "--headless=new", "--disable-gpu", "--hide-scrollbars",
             "--force-device-scale-factor=1", "--default-background-color=00000000",
             f"--window-size={width},{height}", f"--screenshot={out}", page.as_uri()],
            check=True, capture_output=True,
        )
    print("png", out.name, f"{width}x{height}")


def render_svg(svg: Path, out: Path, size: int) -> None:
    html = (f'<!doctype html><html><body style="margin:0;background:transparent">'
            f'<img src="{svg.as_uri()}" width="{size}" height="{size}" style="display:block"></body></html>')
    shoot(html, out, size, size)


OG = """<!doctype html><html><head><meta charset="utf-8"><style>
@font-face {{ font-family: Inter; src: url("{inter}") format("woff2"); font-weight: 100 900; }}
html, body {{ margin: 0; width: 1200px; height: 630px; overflow: hidden; }}
body {{
  font-family: Inter, sans-serif; color: #f0edf8; display: flex; align-items: center; gap: 64px;
  padding: 0 96px; box-sizing: border-box;
  background:
    radial-gradient(520px 420px at 300px 315px, rgba(124,58,237,.34), transparent 70%),
    radial-gradient(700px 500px at 1100px 0, rgba(168,130,255,.10), transparent 70%),
    #0b0914;
}}
img {{ width: 380px; height: 380px; flex: none; filter: drop-shadow(0 24px 60px rgba(124,58,237,.45)); }}
.kicker {{ color: #a882ff; font-size: 26px; font-weight: 600; letter-spacing: .14em; text-transform: uppercase; }}
h1 {{ font-size: 92px; font-weight: 750; letter-spacing: -.035em; margin: 10px 0 18px; line-height: 1; }}
h1 span {{ color: #a882ff; }}
p {{ font-size: 36px; line-height: 1.3; color: #b6b1c8; margin: 0; max-width: 600px; }}
.rule {{ position: absolute; inset: 0; border: 2px solid rgba(168,130,255,.18); }}
</style></head><body>
<img src="{logo}" alt="">
<div>
  <div class="kicker">Plugin Obsidian · avocats</div>
  <h1>alex-app<span>.fr</span></h1>
  <p>L’IA au cabinet,<br>sans lever le secret.</p>
</div>
<div class="rule"></div>
</body></html>"""


def render_all() -> None:
    app = BRAND / "app-icon.svg"
    render_svg(app, BRAND / "icon-512.png", 512)
    render_svg(app, BRAND / "icon-192.png", 192)
    render_svg(app, BRAND / "apple-touch-icon.png", 180)
    render_svg(BRAND / "icon-maskable.svg", BRAND / "icon-maskable-512.png", 512)
    render_svg(PUBLIC / "favicon.svg", BRAND / "favicon.png", 64)
    with tempfile.TemporaryDirectory() as tmp:
        big = Path(tmp) / "favicon-256.png"
        render_svg(PUBLIC / "favicon.svg", big, 256)
        subprocess.run(["magick", str(big), "-define", "icon:auto-resize=48,32,16",
                        str(PUBLIC / "favicon.ico")], check=True)
        print("ico favicon.ico 16/32/48")
    # image de partage : capture PNG, puis JPEG qualité 88 (63 Ko au lieu de 300 : dégradé sans crénelage)
    png = Path(tempfile.gettempdir()) / "og-image.png"
    shoot(OG.format(inter=INTER.as_uri(), logo=(BRAND / "logo.svg").as_uri()), png, 1200, 630)
    from PIL import Image
    Image.open(png).convert("RGB").save(BRAND / "og-image.jpg", quality=88, optimize=True,
                                        progressive=True, subsampling=0)
    png.unlink()
    print("jpg og-image.jpg 1200x630")


if __name__ == "__main__":
    patch_svgs()
    render_all()
