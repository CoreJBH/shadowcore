#!/usr/bin/env python3
"""Builds every launcher asset from the approved tesseract artwork.

Input : downloads/shadowcore-tesseract-v2.png (1254x1254, black field)
Output: app/src/main/res/mipmap-*/ic_launcher*.png, the adaptive foreground,
        the monochrome layer and fastlane/metadata/android/en-US/images/icon.png

The artwork is a glowing orange cube inside a grey wireframe on a black field.
The adaptive foreground cannot ship the black field (the launcher puts it over
its own background), so the field is keyed out by luminance: black becomes
transparent, the grey wireframe half-transparent, the orange core opaque.
"""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT.parent / "downloads" / "shadowcore-tesseract-v2.png"
RES = ROOT / "app" / "src" / "main" / "res"
FASTLANE = ROOT / "fastlane" / "metadata" / "android" / "en-US" / "images"

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def keyed(img: Image.Image, threshold: int = 6, gain: float = 3.0) -> Image.Image:
    img = img.convert("RGBA")
    px = img.load()
    width, height = img.size
    for y in range(height):
        for x in range(width):
            r, g, b, _ = px[x, y]
            if max(r, g, b) <= threshold:
                px[x, y] = (r, g, b, 0)
            else:
                alpha = min(255, int(max(r, g, b) * gain))
                px[x, y] = (r, g, b, alpha)
    return img


def round_mask(img: Image.Image) -> Image.Image:
    size = img.size[0]
    mask = Image.new("L", (size * 4, size * 4), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)
    out = img.copy()
    out.putalpha(mask)
    return out


def main() -> None:
    source = Image.open(SOURCE).convert("RGB")

    for density, size in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        square = source.resize((size, size), Image.LANCZOS)
        square.save(folder / "ic_launcher.png", optimize=True)
        round_mask(square).save(folder / "ic_launcher_round.png", optimize=True)

    # Adaptive foreground: 108dp canvas, artwork inside the 66dp safe zone.
    # The source already leaves ~30% margin, so a 432px canvas at xxxhdpi is
    # scaled to the full canvas and the margin does the safe-zone work.
    for density, size in {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}.items():
        folder = RES / f"drawable-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        art = source.resize((size, size), Image.LANCZOS)
        keyed(art).save(folder / "ic_launcher_foreground.png", optimize=True)

    # Monochrome layer: the same alpha mask, painted white.
    mono = keyed(source).resize((432, 432), Image.LANCZOS)
    white = Image.new("RGBA", mono.size, (255, 255, 255, 255))
    white.putalpha(mono.getchannel("A"))
    mono_dir = RES / "drawable-xxxhdpi"
    white.save(mono_dir / "ic_launcher_monochrome.png", optimize=True)

    FASTLANE.mkdir(parents=True, exist_ok=True)
    source.resize((512, 512), Image.LANCZOS).save(FASTLANE / "icon.png", optimize=True)
    print("icons written")


if __name__ == "__main__":
    main()
