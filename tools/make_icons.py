#!/usr/bin/env python3
"""Builds every launcher asset from the approved tesseract artwork.

Input : downloads/shadowcore-tesseract-v2.png (1254x1254, black field)
        The 432 px adaptive foreground is used as a fallback, so the script also
        runs in a checkout that does not carry the original artwork.
Output: app/src/main/res/mipmap-*/ic_launcher*.png, the adaptive foreground,
        the monochrome layer and fastlane/metadata/android/en-US/images/icon.png

Size rule (v1.0.1): the tesseract's content is 49.5 % of the canvas height in
every layer, centred, which is exactly the proportion PocketCore's icon uses.
v1.0.0 shipped the artwork edge to edge (75.5 %), so Android/Obtainium cut the
outer cube off inside the round launcher mask. The ratio is measured from the
artwork itself here, not hard-coded per file: the content box comes from the
pixels, and the canvas is padded around it.

The adaptive foreground cannot ship the black field (the launcher puts it over
its own background), so the field is keyed out by luminance: black becomes
transparent, the grey wireframe half-transparent, the orange core opaque.
"""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE_CANDIDATES = [
    ROOT.parent / "downloads" / "shadowcore-tesseract-v2.png",
    Path("/workspace/downloads/shadowcore-tesseract-v2.png"),
]
FALLBACK = ROOT / "app" / "src" / "main" / "res" / "drawable-xxxhdpi" / "ic_launcher_foreground.png"
RES = ROOT / "app" / "src" / "main" / "res"
FASTLANE = ROOT / "fastlane" / "metadata" / "android" / "en-US" / "images"

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
FOREGROUND_DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}

# PocketCore's launcher content height, measured on its ic_launcher_foreground.
CONTENT_RATIO = 0.495


def content_box(img: Image.Image, threshold: int = 10) -> tuple[int, int, int, int]:
    """The artwork's own bounding box: pixels that are not the black field."""
    rgb = img.convert("RGB")
    mask = rgb.convert("L").point(lambda value: 255 if value > threshold else 0)
    box = mask.getbbox()
    if box is None:
        raise SystemExit("the source artwork is blank")
    return box


def keyed(img: Image.Image, threshold: int = 6, gain: float = 3.0) -> Image.Image:
    """Black field -> transparent, everything else alpha by luminance."""
    out = img.convert("RGBA")
    px = out.load()
    width, height = out.size
    for y in range(height):
        for x in range(width):
            r, g, b, _ = px[x, y]
            if max(r, g, b) <= threshold:
                px[x, y] = (r, g, b, 0)
            else:
                px[x, y] = (r, g, b, min(255, int(max(r, g, b) * gain)))
    return out


def fitted(img: Image.Image, canvas: int, box: tuple[int, int, int, int]) -> Image.Image:
    """The whole artwork, scaled so its content box is CONTENT_RATIO of `canvas`."""
    content_height = box[3] - box[1]
    scale = (CONTENT_RATIO * canvas) / content_height
    size = max(1, round(img.size[0] * scale))
    return img.resize((size, size), Image.LANCZOS)


def centred(art: Image.Image, canvas: int, background: tuple[int, int, int, int]) -> Image.Image:
    out = Image.new("RGBA", (canvas, canvas), background)
    position = ((canvas - art.size[0]) // 2, (canvas - art.size[1]) // 2)
    if art.mode == "RGBA":
        out.paste(art, position, art)
    else:
        out.paste(art, position)
    return out


def round_mask(img: Image.Image) -> Image.Image:
    size = img.size[0]
    mask = Image.new("L", (size * 4, size * 4), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)
    out = img.copy()
    out.putalpha(mask)
    return out


def content_ratio(path: Path, transparent: bool) -> float:
    """Read the written file back: content height as a share of the canvas."""
    image = Image.open(path).convert("RGBA")
    pixels = image.load()
    corner = pixels[0, 0]
    top = bottom = -1
    for y in range(image.height):
        hit = False
        for x in range(image.width):
            r, g, b, a = pixels[x, y]
            if a <= 8:
                continue
            if not transparent and abs(r - corner[0]) + abs(g - corner[1]) + abs(b - corner[2]) <= 24:
                continue
            hit = True
            break
        if hit:
            if top < 0:
                top = y
            bottom = y
    if top < 0:
        raise SystemExit(f"{path}: no artwork found")
    return (bottom - top + 1) / image.height


def source() -> tuple[Image.Image, tuple[int, int, int, int], bool]:
    for path in SOURCE_CANDIDATES:
        if path.is_file():
            image = Image.open(path).convert("RGB")
            return image, content_box(image), True
    if not FALLBACK.is_file():
        raise SystemExit(f"no artwork: put the approved PNG at {SOURCE_CANDIDATES[0]}")
    image = Image.open(FALLBACK).convert("RGBA")
    alpha = image.getchannel("A").point(lambda value: 255 if value > 8 else 0)
    return image, alpha.getbbox(), False


def main() -> None:
    image, box, is_field = source()
    field = image.getpixel((0, 0)) + (255,) if is_field else (5, 7, 11, 255)

    keyed_art = keyed(image)

    for density, size in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        square = centred(fitted(image, size, box), size, field).convert("RGB")
        square.save(folder / "ic_launcher.png", optimize=True)
        round_mask(square.convert("RGBA")).save(folder / "ic_launcher_round.png", optimize=True)

    # Adaptive foreground: 108 dp canvas, the content inside the 66 dp safe zone.
    for density, size in FOREGROUND_DENSITIES.items():
        folder = RES / f"drawable-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        centred(fitted(keyed_art, size, box), size, (0, 0, 0, 0)).save(
            folder / "ic_launcher_foreground.png", optimize=True
        )

    # Monochrome layer: the same alpha mask, painted white.
    mono = centred(fitted(keyed_art, 432, box), 432, (0, 0, 0, 0))
    white = Image.new("RGBA", mono.size, (255, 255, 255, 255))
    white.putalpha(mono.getchannel("A"))
    white.save(RES / "drawable-nodpi" / "ic_launcher_monochrome.png", optimize=True)

    # The store listing icon stays full bleed: Play draws its own mask and wants
    # the artwork, not a padded thumbnail.
    FASTLANE.mkdir(parents=True, exist_ok=True)
    image.resize((512, 512), Image.LANCZOS).save(FASTLANE / "icon.png", optimize=True)

    print(f"content height: {box[3] - box[1]} px of {image.size[1]} "
          f"({100 * (box[3] - box[1]) / image.size[1]:.1f} % of the source)")
    print(f"target ratio  : {CONTENT_RATIO * 100:.1f} % of every canvas")

    # Read every written file back and fail the run if one drifted: the round
    # launcher mask clips anything above ~66 %, and PocketCore sits at 49.5 %.
    checked = [(RES / "drawable-xxxhdpi" / "ic_launcher_foreground.png", True),
               (RES / "drawable-nodpi" / "ic_launcher_monochrome.png", True)]
    checked += [(RES / f"mipmap-{d}" / name, False)
                for d in DENSITIES
                for name in ("ic_launcher.png", "ic_launcher_round.png")]
    for path, transparent in checked:
        ratio = content_ratio(path, transparent)
        # A legacy icon is 48-192 px, so one pixel of antialiasing is 0.5-2 % of
        # the measurement; the adaptive layers get the tighter bound.
        tolerance = 0.01 if transparent else 0.02
        print(f"  {path.relative_to(ROOT)}: {ratio * 100:.1f} %")
        if abs(ratio - CONTENT_RATIO) > tolerance:
            raise SystemExit(f"{path} is at {ratio * 100:.1f} %, expected {CONTENT_RATIO * 100:.1f} %")

    print("icons written and verified")


if __name__ == "__main__":
    main()
