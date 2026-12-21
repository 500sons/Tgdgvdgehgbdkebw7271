#!/usr/bin/env python3
"""Extracts Danik sprite frames (idle, talk, dance) from the user's source sheets
into crisp transparent PNGs aligned on a shared canvas so animations stay steady."""
import os
import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage as ndi

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_DIR = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
PREVIEW_DIR = os.path.join(ROOT, "tools/previews")
os.makedirs(OUT_DIR, exist_ok=True)
os.makedirs(PREVIEW_DIR, exist_ok=True)

BG = np.array([229.0, 239.0, 241.0])
CANVAS_W, CANVAS_H = 280, 440
BASELINE_Y = CANVAS_H - 12

SHEETS = [
    ("source_idle.jpg", "danik_idle"),
    ("source_talk.jpg", "danik_talk"),
    ("source_dance.jpg", "danik_dance"),
]


def extract_sheet(filename, prefix):
    im = np.array(Image.open(os.path.join(ROOT, "tools", filename)).convert("RGB")).astype(np.uint8)
    dist = np.linalg.norm(im.astype(np.float32) - BG, axis=2)
    fg = dist > 38
    fg = ndi.binary_closing(fg, structure=np.ones((3, 3)))
    lbl, _ = ndi.label(fg)
    sizes = np.bincount(lbl.ravel())
    sizes[0] = 0
    top_ids = np.argsort(sizes)[::-1][:4]
    objs = ndi.find_objects(lbl)

    items = []
    for cid in top_ids:
        sl = objs[cid - 1]
        comp = lbl[sl] == cid
        items.append((sl[1].start, sl, comp))
    items.sort(key=lambda t: t[0])

    sprites = []
    for idx, (_, sl, comp) in enumerate(items, start=1):
        # Keep interior holes (eyes, teeth, shoes) solid and exclude floating notes/text.
        filled = ndi.binary_fill_holes(comp)
        alpha_local = (filled.astype(np.uint8) * 255)
        sub_rgb = im[sl]
        rgba = np.dstack([sub_rgb, alpha_local]).astype(np.uint8)

        h_local, w_local = filled.shape
        ys, xs = np.nonzero(filled)
        max_y = int(ys.max())
        min_y = int(ys.min())
        h = max_y - min_y + 1
        # Anchor horizontally by chest/torso center so raised legs/arms don't shift the sprite.
        y_lo = int(min_y + 0.42 * h)
        y_hi = int(min_y + 0.62 * h)
        torso_mask = (ys >= y_lo) & (ys <= y_hi)
        anchor_x = float(np.median(xs[torso_mask])) if np.any(torso_mask) else float(xs.mean())

        canvas = np.zeros((CANVAS_H, CANVAS_W, 4), dtype=np.uint8)
        dst_x0 = int(round(CANVAS_W / 2.0 - anchor_x))
        dst_y0 = int(round(BASELINE_Y - max_y))
        sx0 = max(0, -dst_x0)
        sy0 = max(0, -dst_y0)
        sx1 = min(w_local, CANVAS_W - dst_x0)
        sy1 = min(h_local, CANVAS_H - dst_y0)
        canvas[dst_y0 + sy0:dst_y0 + sy1, dst_x0 + sx0:dst_x0 + sx1] = rgba[sy0:sy1, sx0:sx1]

        out = Image.fromarray(canvas, "RGBA")
        out.save(os.path.join(OUT_DIR, f"{prefix}_{idx}.png"), optimize=True)
        sprites.append(out)
    return sprites


all_sets = [(prefix, extract_sheet(fname, prefix)) for fname, prefix in SHEETS]

sheet = Image.new("RGBA", (CANVAS_W * 4 + 100, (CANVAS_H + 40) * 3 + 20), (30, 27, 75, 255))
draw = ImageDraw.Draw(sheet)
for row, (prefix, sprites) in enumerate(all_sets):
    for col, sp in enumerate(sprites):
        x0 = 20 + col * (CANVAS_W + 20)
        y0 = 20 + row * (CANVAS_H + 40)
        draw.rectangle([x0, y0 + BASELINE_Y, x0 + CANVAS_W, y0 + CANVAS_H], fill=(45, 212, 191, 255))
        sheet.alpha_composite(sp, (x0, y0))
        draw.line([x0 + CANVAS_W // 2, y0, x0 + CANVAS_W // 2, y0 + CANVAS_H], fill=(255, 0, 128, 100), width=1)
        draw.text((x0 + 8, y0 + CANVAS_H + 8), f"{prefix}_{col+1}", fill=(255, 255, 255, 255))
sheet.convert("RGB").save(os.path.join(PREVIEW_DIR, "sprites_check.png"))

# ---- App icons & notification icon from the extracted Danik ----
def rounded_mask(size, radius):
    m = Image.new("L", (size * 4, size * 4), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle([0, 0, size * 4 - 1, size * 4 - 1], radius=radius * 4, fill=255)
    return m.resize((size, size), Image.LANCZOS)

idle1 = Image.open(os.path.join(OUT_DIR, "danik_idle_1.png")).convert("RGBA")
# Bust crop: head + shirt (nice recognizable icon)
bust = idle1.crop((36, 10, 244, 290))  # 208x280

icon_specs = [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]
for dpi, s in icon_specs:
    ddir = os.path.join(ROOT, f"app/src/main/res/mipmap-{dpi}")
    os.makedirs(ddir, exist_ok=True)
    # Square & round legacy icon on blue gradient
    bg = Image.new("RGBA", (s, s), (30, 107, 255, 255))
    # subtle radial-ish vertical gradient
    arr = np.zeros((s, s, 4), dtype=np.uint8)
    for yy in range(s):
        t = yy / max(1, s - 1)
        r = int(26 * (1 - t) + 13 * t)
        g = int(132 * (1 - t) + 71 * t)
        b = int(255 * (1 - t) + 209 * t)
        arr[yy, :, :] = [r, g, b, 255]
    bg = Image.fromarray(arr, "RGBA")
    pad = int(s * 0.04)
    inner_w, inner_h = s - 2 * pad, s - 2 * pad
    b = bust.copy()
    scale = min(inner_w / b.width, (inner_h * 1.12) / b.height)
    nw, nh = int(b.width * scale), int(b.height * scale)
    b = b.resize((nw, nh), Image.NEAREST)
    bg.alpha_composite(b, ((s - nw) // 2, s - nh - int(s * 0.02)))
    bg.save(os.path.join(ddir, "ic_launcher.png"))
    # Round
    circle = Image.new("L", (s * 4, s * 4), 0)
    ImageDraw.Draw(circle).ellipse([0, 0, s * 4 - 1, s * 4 - 1], fill=255)
    circle = circle.resize((s, s), Image.LANCZOS)
    rnd = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    rnd.paste(bg, (0, 0), circle)
    rnd.save(os.path.join(ddir, "ic_launcher_round.png"))
    # Adaptive foreground (transparent, safe zone in center ~66% diameter)
    fg_canvas = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    fg_safe = int(s * 0.66)
    b2 = bust.copy()
    scale2 = min(fg_safe / b2.width, fg_safe / (b2.height * 0.86))
    nw2, nh2 = int(b2.width * scale2), int(b2.height * scale2)
    b2 = b2.resize((nw2, nh2), Image.NEAREST)
    fg_canvas.alpha_composite(b2, ((s - nw2) // 2, (s - nh2) // 2 + int(s * 0.04)))
    fg_canvas.save(os.path.join(ddir, "ic_launcher_foreground.png"))

# Adaptive icon xml background color file + xmls
os.makedirs(os.path.join(ROOT, "app/src/main/res/mipmap-anydpi-v26"), exist_ok=True)
for name in ["ic_launcher", "ic_launcher_round"]:
    with open(os.path.join(ROOT, f"app/src/main/res/mipmap-anydpi-v26/{name}.xml"), "w") as f:
        f.write(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@color/ic_launcher_background"/>\n'
            '    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>\n'
            '</adaptive-icon>\n'
        )

# Monochrome notification status-bar icon (Danik head silhouette in white)
head_only = idle1.crop((38, 8, 242, 208))
alpha_h = head_only.getchannel("A")
notif_specs = [("mdpi", 24), ("hdpi", 36), ("xhdpi", 48), ("xxhdpi", 72), ("xxxhdpi", 96)]
for dpi, s in notif_specs:
    ddir = os.path.join(ROOT, f"app/src/main/res/drawable-{dpi}")
    os.makedirs(ddir, exist_ok=True)
    # Fit head silhouette inside 76% of icon box
    inner = int(s * 0.78)
    a = alpha_h.resize((inner, inner), Image.LANCZOS)
    # Binarize softly so ears/chin outline reads clearly in status bar
    a = a.point(lambda v: 255 if v > 110 else 0)
    # Smooth tiny corner jaggies
    out_a = Image.new("L", (s, s), 0)
    out_a.paste(a, ((s - inner) // 2, (s - inner) // 2))
    rgba = Image.new("RGBA", (s, s), (255, 255, 255, 0))
    white = Image.new("RGBA", (s, s), (255, 255, 255, 255))
    rgba.paste(white, (0, 0), out_a)
    rgba.save(os.path.join(ddir, "ic_stat_danik.png"))

print("Icons generated successfully.")
