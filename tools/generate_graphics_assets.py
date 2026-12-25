#!/usr/bin/env python3
"""
Generate CARE Milestone M maximum-graphics texture assets.

All artwork is original and procedural: weapon albedo/roughness maps,
normal/metalness/AO maps, a material atlas, an environment reflection map and
an effects atlas. No commercial-game texture, model or UI asset is used.

The generated PNGs are 2048 px WebP (Milestone P size optimization; MAX GPU sampling was already 2048). They are not
kept in the small source ZIP; the GitHub workflow and local APK packaging run
this script so the final APK contains the high-resolution graphics assets.
"""
from __future__ import annotations

import argparse
import math
import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont


WEAPONS = {
    "rifle": {"base": (43, 55, 68), "dark": (13, 19, 27), "accent": (34, 230, 255), "warm": (255, 138, 42), "seed": 1103},
    "sniper": {"base": (48, 43, 66), "dark": (16, 14, 28), "accent": (155, 107, 255), "warm": (34, 230, 255), "seed": 2207},
    "pistol": {"base": (58, 52, 48), "dark": (20, 18, 17), "accent": (255, 138, 42), "warm": (255, 213, 92), "seed": 3313},
    "shotgun": {"base": (74, 54, 38), "dark": (24, 18, 14), "accent": (255, 122, 36), "warm": (255, 205, 92), "seed": 4421},
}


def noise(size: int, seed: int, cells: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    small = rng.random((cells, cells), dtype=np.float32)
    img = Image.fromarray((small * 255).astype(np.uint8), "L").resize((size, size), Image.BICUBIC)
    return np.asarray(img, dtype=np.float32) / 255.0


def fbm(size: int, seed: int) -> np.ndarray:
    out = np.zeros((size, size), dtype=np.float32)
    amp = 0.52
    cells = 4
    for octave in range(7):
        out += noise(size, seed + octave * 101, cells) * amp
        cells *= 2
        amp *= 0.52
    out -= out.min()
    out /= max(float(out.max()), 1e-6)
    return out


def tileable_fbm(size: int, seed: int) -> np.ndarray:
    """Blend edges so triplanar/repeat sampling does not show a hard seam."""
    a = fbm(size, seed)
    x = np.linspace(0, 1, size, dtype=np.float32)
    wx = np.minimum(x, 1 - x) * 4
    wx = np.clip(wx, 0, 1)
    wy = wx[:, None]
    wx = wx[None, :]
    w = np.minimum(wx, wy)
    rolled = np.roll(np.roll(a, size // 2, axis=0), size // 2, axis=1)
    return a * w + rolled * (1 - w)


def normal_from_height(height: np.ndarray, strength: float = 2.4) -> np.ndarray:
    gy, gx = np.gradient(height.astype(np.float32))
    nx = -gx * strength
    ny = gy * strength
    nz = np.ones_like(height, dtype=np.float32)
    length = np.sqrt(nx * nx + ny * ny + nz * nz)
    rgb = np.empty(height.shape + (3,), dtype=np.uint8)
    rgb[..., 0] = np.clip((nx / length * 0.5 + 0.5) * 255, 0, 255)
    rgb[..., 1] = np.clip((ny / length * 0.5 + 0.5) * 255, 0, 255)
    rgb[..., 2] = np.clip((nz / length * 0.5 + 0.5) * 255, 0, 255)
    return rgb


def font(size: int) -> ImageFont.ImageFont:
    for path in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ):
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def draw_weapon_markings(img: Image.Image, weapon: str, accent: tuple[int, int, int], seed: int) -> None:
    """Original fictional markings/panel graphics drawn into the albedo map."""
    size = img.width
    d = ImageDraw.Draw(img, "RGBA")
    rng = np.random.default_rng(seed + 900)
    scale = size / 4096.0

    # Large armoured panel shapes.
    for i in range(34):
        x = int(rng.random() * size)
        y = int(rng.random() * size)
        w = int((180 + rng.random() * 720) * scale)
        h = int((70 + rng.random() * 260) * scale)
        shade = int(18 + rng.random() * 42)
        d.rounded_rectangle((x, y, x + w, y + h), radius=max(2, int(18 * scale)),
                            fill=(shade, shade + 8, shade + 16, 72),
                            outline=(210, 235, 255, 34), width=max(1, int(3 * scale)))
    # Vent slots and fasteners.
    for row in range(12):
        y = int((260 + row * 300) * scale)
        for col in range(18):
            x = int((180 + col * 205) * scale)
            d.rounded_rectangle((x, y, x + int(118 * scale), y + int(28 * scale)),
                                radius=max(2, int(12 * scale)), fill=(5, 8, 12, 150))
            d.ellipse((x + int(132 * scale), y, x + int(160 * scale), y + int(28 * scale)),
                      fill=(196, 151, 63, 210), outline=(20, 16, 10, 180), width=max(1, int(2 * scale)))
    # Accent energy channels.
    for i in range(9):
        y = int((420 + i * 410) * scale)
        d.line((0, y, size, y + int((i % 3 - 1) * 90 * scale)), fill=accent + (150,),
               width=max(2, int(10 * scale)))
        d.line((0, y + int(18 * scale), size, y + int(18 * scale) + int((i % 3 - 1) * 90 * scale)),
               fill=(255, 255, 255, 54), width=max(1, int(3 * scale)))
    # Scratches / edge wear.
    for _ in range(2600):
        x = rng.random() * size
        y = rng.random() * size
        length = (12 + rng.random() * 190) * scale
        angle = rng.random() * math.pi
        x2 = x + math.cos(angle) * length
        y2 = y + math.sin(angle) * length
        alpha = int(28 + rng.random() * 120)
        d.line((x, y, x2, y2), fill=(225, 238, 245, alpha), width=max(1, int((1 + rng.random() * 3) * scale)))
    # Fictional CARE markings. These are original labels, not copied game art.
    labels = {
        "rifle": "CARE AR-9  //  5.56 TRAINING",
        "sniper": "CARE LR-12  //  PRECISION",
        "pistol": "CARE P-9  //  SIDEARM",
        "shotgun": "CARE SG-7  //  BREACH",
    }
    f = font(max(18, int(92 * scale)))
    small = font(max(12, int(48 * scale)))
    for i, y in enumerate((760, 2050, 3340)):
        yy = int(y * scale)
        d.text((int(210 * scale), yy), labels[weapon], font=f, fill=(232, 244, 250, 205))
        d.text((int(215 * scale), yy + int(118 * scale)), "MAXIMUM GRAPHICS  •  ORIGINAL CARE ASSET",
               font=small, fill=accent + (190,))
        d.rectangle((int(190 * scale), yy - int(28 * scale), int(1880 * scale), yy - int(14 * scale)),
                    fill=accent + (170,))


def make_weapon_maps(out: Path, weapon: str, cfg: dict, size: int, skin: str = "standard", write_normal: bool = True) -> None:
    seed = int(cfg["seed"]) + {"standard":0,"carbon":10007,"desert":20011,"arctic":30011,"neon":40009,"gilded":50021}.get(skin,0)
    if skin == "carbon":
        cfg = dict(cfg, base=(18, 22, 28), dark=(5, 7, 10), accent=(34, 230, 255), warm=(255, 90, 40))
    elif skin == "desert":
        cfg = dict(cfg, base=(132, 104, 70), dark=(62, 48, 34), accent=(255, 150, 48), warm=(255, 220, 130))
    elif skin == "arctic":
        cfg = dict(cfg, base=(196, 214, 226), dark=(84, 104, 122), accent=(80, 220, 255), warm=(255, 255, 255))
    elif skin == "neon":
        cfg = dict(cfg, base=(24, 18, 44), dark=(8, 6, 20), accent=(255, 45, 190), warm=(40, 255, 220))
    elif skin == "gilded":
        cfg = dict(cfg, base=(150, 112, 42), dark=(58, 42, 18), accent=(255, 211, 92), warm=(255, 240, 180))
    base = np.array(cfg["base"], dtype=np.float32)
    dark = np.array(cfg["dark"], dtype=np.float32)
    accent = np.array(cfg["accent"], dtype=np.float32)
    warm = np.array(cfg["warm"], dtype=np.float32)

    large = tileable_fbm(size, seed)
    medium = tileable_fbm(size, seed + 17)
    fine = tileable_fbm(size, seed + 31)
    micro = noise(size, seed + 47, size // 2)

    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    carbon = ((np.sin(xx * 0.72) * np.sin(yy * 0.72)) * 0.5 + 0.5).astype(np.float32)
    brushed = ((np.sin(yy * 2.4 + medium * 18.0)) * 0.5 + 0.5).astype(np.float32)
    panel = ((np.sin(xx / size * math.pi * 18) > 0.965) | (np.sin(yy / size * math.pi * 12) > 0.972)).astype(np.float32)

    albedo = np.empty((size, size, 4), dtype=np.uint8)
    mixv = np.clip(0.22 + large * 0.62 + medium * 0.28, 0, 1)[..., None]
    rgb = dark[None, None, :] * (1 - mixv) + base[None, None, :] * mixv
    rgb *= (0.72 + fine[..., None] * 0.42 + micro[..., None] * 0.16)
    rgb *= (0.88 + carbon[..., None] * 0.16 + brushed[..., None] * 0.10)
    # Painted camo/energy tint patches.
    camo = np.clip((large - 0.58) * 2.4, 0, 1)[..., None]
    rgb = rgb * (1 - camo * 0.28) + accent[None, None, :] * camo * 0.28
    warm_patch = np.clip((medium - 0.66) * 2.8, 0, 1)[..., None]
    rgb = rgb * (1 - warm_patch * 0.18) + warm[None, None, :] * warm_patch * 0.18
    rgb[panel > 0] *= 0.42
    albedo[..., :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    roughness = np.clip(0.34 + medium * 0.42 + fine * 0.24 - brushed * 0.16 + panel * 0.18, 0.08, 0.96)
    albedo[..., 3] = (roughness * 255).astype(np.uint8)

    img = Image.fromarray(albedo, "RGBA")
    draw_weapon_markings(img, weapon, tuple(int(v) for v in cfg["accent"]), seed)
    suffix = "" if skin == "standard" else f"_{skin}"
    img.save(out / f"{weapon}_albedo_rough{suffix}.webp", quality=84, method=4)

    if not write_normal:
        return
    height = (large * 0.34 + medium * 0.30 + fine * 0.24 + carbon * 0.18 + brushed * 0.10 - panel * 0.55)
    normal_rgb = normal_from_height(height, strength=3.2)
    packed = np.empty((size, size, 4), dtype=np.uint8)
    packed[..., 0] = normal_rgb[..., 0]
    packed[..., 1] = normal_rgb[..., 1]
    metal = np.clip(0.38 + brushed * 0.42 + medium * 0.28 - large * 0.18, 0.05, 0.98)
    ao = np.clip(0.58 + large * 0.34 + fine * 0.18 - panel * 0.38, 0.12, 1.0)
    packed[..., 2] = (metal * 255).astype(np.uint8)
    packed[..., 3] = (ao * 255).astype(np.uint8)
    Image.fromarray(packed, "RGBA").save(out / f"{weapon}_normal_metal_ao.webp", quality=84, method=4)


def material_quadrant(size: int, kind: str, seed: int) -> tuple[np.ndarray, np.ndarray]:
    large = tileable_fbm(size, seed)
    fine = tileable_fbm(size, seed + 13)
    micro = noise(size, seed + 29, size // 2)
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    if kind == "polymer":
        pattern = ((np.sin(xx * 0.85) * np.sin(yy * 0.85)) * 0.5 + 0.5)
        shade = 0.34 + large * 0.20 + fine * 0.16 + pattern * 0.14
        rough = 0.42 + fine * 0.34
        metal = 0.22 + pattern * 0.22
        height = pattern * 0.55 + fine * 0.35
    elif kind == "metal":
        pattern = ((np.sin(yy * 3.1 + fine * 22.0)) * 0.5 + 0.5)
        shade = 0.30 + large * 0.18 + pattern * 0.24 + micro * 0.08
        rough = 0.16 + fine * 0.30 + (1 - pattern) * 0.16
        metal = 0.82 + pattern * 0.16
        height = pattern * 0.34 + fine * 0.28
    elif kind == "rubber":
        diamond = ((np.sin((xx + yy) * 0.16) * np.sin((xx - yy) * 0.16)) * 0.5 + 0.5)
        shade = 0.20 + large * 0.14 + diamond * 0.26 + micro * 0.06
        rough = 0.82 + fine * 0.16
        metal = np.full_like(shade, 0.02)
        height = diamond * 0.85 + fine * 0.25
    else:  # glove / sleeve fabric
        weave = ((np.sin(xx * 1.15) * np.sin(yy * 0.72)) * 0.5 + 0.5)
        stitch = ((np.sin(yy / size * math.pi * 42) > 0.985)).astype(np.float32)
        shade = 0.26 + large * 0.18 + weave * 0.20 + micro * 0.08 - stitch * 0.16
        rough = 0.88 + fine * 0.10
        metal = np.full_like(shade, 0.0)
        height = weave * 0.62 + fine * 0.30 - stitch * 0.45
    albedo = np.empty((size, size, 4), dtype=np.uint8)
    gray = np.clip(shade * 255, 0, 255).astype(np.uint8)
    albedo[..., 0] = gray
    albedo[..., 1] = gray
    albedo[..., 2] = gray
    albedo[..., 3] = (np.clip(rough, 0.03, 1.0) * 255).astype(np.uint8)
    normal_rgb = normal_from_height(height.astype(np.float32), strength=3.8)
    packed = np.empty((size, size, 4), dtype=np.uint8)
    packed[..., 0] = normal_rgb[..., 0]
    packed[..., 1] = normal_rgb[..., 1]
    packed[..., 2] = (np.clip(metal, 0, 1) * 255).astype(np.uint8)
    packed[..., 3] = (np.clip(0.62 + large * 0.30 + fine * 0.16, 0.2, 1.0) * 255).astype(np.uint8)
    return albedo, packed


def make_material_atlas(out: Path, size: int) -> None:
    half = size // 2
    albedo = np.empty((size, size, 4), dtype=np.uint8)
    packed = np.empty((size, size, 4), dtype=np.uint8)
    # PIL image rows: top-left polymer, top-right metal, bottom-left rubber,
    # bottom-right fabric. Renderer accounts for OpenGL V orientation.
    quads = [("polymer", 0, 0, 6101), ("metal", half, 0, 6203),
             ("rubber", 0, half, 6301), ("fabric", half, half, 6407)]
    for kind, x, y, seed in quads:
        a, p = material_quadrant(half, kind, seed)
        albedo[y:y + half, x:x + half] = a
        packed[y:y + half, x:x + half] = p
    Image.fromarray(albedo, "RGBA").save(out / "material_albedo_rough.webp", quality=84, method=4)
    Image.fromarray(packed, "RGBA").save(out / "material_normal_metal_ao.webp", quality=84, method=4)


def make_environment(out: Path, size: int) -> None:
    w, h = size, size // 2
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    v = yy / h
    horizon = np.exp(-((v - 0.52) ** 2) / 0.018)
    sky = np.empty((h, w, 3), dtype=np.float32)
    sky[..., 0] = 18 + (1 - v) * 38 + horizon * 95
    sky[..., 1] = 28 + (1 - v) * 72 + horizon * 130
    sky[..., 2] = 48 + (1 - v) * 112 + horizon * 150
    ground = np.clip((v - 0.52) * 2.2, 0, 1)[..., None]
    sky = sky * (1 - ground * 0.72) + np.array([18, 22, 28], dtype=np.float32) * ground * 0.72
    img = Image.fromarray(np.clip(sky, 0, 255).astype(np.uint8), "RGB")
    d = ImageDraw.Draw(img, "RGBA")
    # Bright studio strips/windows for metal and lens reflections.
    for i, x in enumerate(range(180, w, 620)):
        intensity = 190 if i % 2 == 0 else 120
        d.rounded_rectangle((x, int(h * 0.10), x + int(w * 0.045), int(h * 0.48)),
                            radius=30, fill=(235, 248, 255, intensity))
    for x in range(80, w, 420):
        d.ellipse((x, int(h * 0.58), x + 90, int(h * 0.58) + 90), fill=(255, 170, 80, 95))
    img = img.filter(ImageFilter.GaussianBlur(radius=max(2, size // 512)))
    img.save(out / "environment.webp", quality=84, method=4)


def radial_sprite(size: int, kind: str, seed: int) -> Image.Image:
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    cx = cy = size / 2
    dx = (xx - cx) / (size / 2)
    dy = (yy - cy) / (size / 2)
    r = np.sqrt(dx * dx + dy * dy)
    angle = np.arctan2(dy, dx)
    if kind == "flash":
        spikes = 0.55 + 0.45 * np.abs(np.cos(angle * 4)) ** 5
        alpha = np.clip((1 - r / spikes) * 1.8, 0, 1) ** 1.35
        rgb = np.empty((size, size, 3), dtype=np.float32)
        rgb[..., 0] = 255
        rgb[..., 1] = 105 + (1 - np.clip(r, 0, 1)) * 145
        rgb[..., 2] = 25 + (1 - np.clip(r, 0, 1)) ** 2 * 205
    elif kind == "smoke":
        n = tileable_fbm(size, seed)
        alpha = np.clip((1 - r) * 1.25, 0, 1) * (0.22 + n * 0.78)
        gray = 150 + n * 85
        rgb = np.dstack([gray, gray + 5, gray + 12])
    elif kind == "glow":
        alpha = np.exp(-r * r * 5.5)
        rgb = np.dstack([np.full_like(r, 255), np.full_like(r, 255), np.full_like(r, 255)])
    else:  # sparks / dust streaks
        streak = np.abs(np.sin(angle * 18 + r * 9)) ** 18
        alpha = np.clip((1 - r) * streak * 1.7, 0, 1)
        rgb = np.dstack([np.full_like(r, 255), 150 + (1 - r) * 90, np.full_like(r, 45)])
    rgba = np.empty((size, size, 4), dtype=np.uint8)
    rgba[..., :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    rgba[..., 3] = (np.clip(alpha, 0, 1) * 255).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


def make_effects_atlas(out: Path, size: int) -> None:
    half = size // 2
    atlas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    atlas.paste(radial_sprite(half, "flash", 7101), (0, 0))
    atlas.paste(radial_sprite(half, "smoke", 7207), (half, 0))
    atlas.paste(radial_sprite(half, "glow", 7307), (0, half))
    atlas.paste(radial_sprite(half, "sparks", 7409), (half, half))
    atlas.save(out / "effects.webp", quality=84, method=4)



def make_menu_background(out: Path, size: int) -> None:
    """Original menu backdrop: dark AR arena grid, horizon glow and energy arcs."""
    w, h = size, size
    base = tileable_fbm(size, 9101)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    v = yy / h
    horizon = np.exp(-((v - 0.58) ** 2) / 0.012)
    rgb = np.empty((h, w, 3), dtype=np.float32)
    rgb[..., 0] = 5 + base * 18 + horizon * 18
    rgb[..., 1] = 12 + base * 34 + horizon * 82
    rgb[..., 2] = 24 + base * 58 + horizon * 118
    img = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8), "RGB")
    d = ImageDraw.Draw(img, "RGBA")
    scale = size / 4096.0
    # Perspective floor grid.
    horizon_y = int(h * 0.58)
    for i in range(-24, 25):
        x_bottom = int(w / 2 + i * w * 0.075)
        d.line((int(w / 2 + i * 28 * scale), horizon_y, x_bottom, h), fill=(34, 230, 255, 72), width=max(1, int(3 * scale)))
    for i in range(18):
        y = horizon_y + int((i / 17) ** 2 * h * 0.42)
        d.line((0, y, w, y), fill=(34, 230, 255, 58), width=max(1, int(3 * scale)))
    # Target brackets and energy arcs.
    for cx, cy, r in ((0.22, 0.30, 0.11), (0.78, 0.26, 0.14), (0.62, 0.46, 0.08)):
        x, y, rr = int(cx * w), int(cy * h), int(r * w)
        arm = int(rr * 0.42)
        for sx, sy in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
            d.line((x + sx * rr, y + sy * rr, x + sx * (rr - arm), y + sy * rr), fill=(34, 230, 255, 150), width=max(2, int(8 * scale)))
            d.line((x + sx * rr, y + sy * rr, x + sx * rr, y + sy * (rr - arm)), fill=(34, 230, 255, 150), width=max(2, int(8 * scale)))
    for i in range(7):
        y = int((0.16 + i * 0.075) * h)
        d.arc((-int(w * 0.18), y, int(w * 1.18), y + int(h * 0.34)), start=8, end=172,
              fill=(255, 138, 42, 42), width=max(2, int(7 * scale)))
    img = img.filter(ImageFilter.GaussianBlur(radius=max(1, size // 2048)))
    img.save(out / "menu_background.webp", quality=84, method=4)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default="app/src/main/assets/graphics")
    parser.add_argument("--size", type=int, default=2048)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    if args.size < 512 or args.size & (args.size - 1):
        raise SystemExit("--size must be a power of two >= 512")
    out = Path(args.output)
    out.mkdir(parents=True, exist_ok=True)
    expected = []
    for weapon in WEAPONS:
        expected += [f"{weapon}_albedo_rough.webp", f"{weapon}_albedo_rough_carbon.webp",
                     f"{weapon}_albedo_rough_desert.webp", f"{weapon}_albedo_rough_arctic.webp", f"{weapon}_albedo_rough_neon.webp", f"{weapon}_albedo_rough_gilded.webp", f"{weapon}_normal_metal_ao.webp"]
    expected += ["material_albedo_rough.webp", "material_normal_metal_ao.webp", "environment.webp", "effects.webp", "menu_background.webp"]
    if not args.force and all((out / name).exists() and (out / name).stat().st_size > 100_000 for name in expected):
        print(f"Graphics assets already present in {out}; use --force to regenerate.")
        return
    for weapon, cfg in WEAPONS.items():
        print(f"Generating {weapon} {args.size}px standard/carbon/desert/arctic/neon/gilded maps...")
        make_weapon_maps(out, weapon, cfg, args.size, skin="standard", write_normal=True)
        make_weapon_maps(out, weapon, cfg, args.size, skin="carbon", write_normal=False)
        make_weapon_maps(out, weapon, cfg, args.size, skin="desert", write_normal=False)
        make_weapon_maps(out, weapon, cfg, args.size, skin="arctic", write_normal=False)
        make_weapon_maps(out, weapon, cfg, args.size, skin="neon", write_normal=False)
        make_weapon_maps(out, weapon, cfg, args.size, skin="gilded", write_normal=False)
    print(f"Generating material atlas {args.size}px...")
    make_material_atlas(out, args.size)
    print("Generating environment reflection map...")
    make_environment(out, args.size)
    print("Generating effects atlas...")
    make_effects_atlas(out, args.size)
    print("Generating menu background...")
    make_menu_background(out, args.size)
    total = sum((out / name).stat().st_size for name in expected)
    print(f"Graphics assets complete: {len(expected)} files, {total / 1_000_000:.1f} MB in {out}")


if __name__ == "__main__":
    main()
