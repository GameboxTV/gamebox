#!/usr/bin/env python3
"""生成应用图标与 Android TV banner。

    python3 tools/make-icon.py

图标本身是手写的 SVG：`tools/icon/icon.svg`
（图形取自 Material Design Icons 的 `gamepad-variant`，Apache-2.0；
底色和圆角是我们自己定的，配色沿用 everforest）。

输出（尺寸按 Android TV 官方规范，不是手机 App 那套）：

    res/mipmap-<density>/ic_launcher.png   方形图标  80 / 120 / 160 / 240 / 320
    res/mipmap-<density>/banner.png        16:9 banner 160×90 … 640×360

TV 要两个都有：banner 是桌面与 Games 行的主要呈现，方形图标用在「你的应用」行、
设置、正在播放卡片。
官方规范要求 banner 里带应用名，这里**故意不放文字** —— 图标就是图标，
名字由启动器自己显示。

配色取 App 自己 UI 的主色（Theme.PRESETS[0]「琥珀橙」）：
#1B1F26 底（Theme.BG2）+ #F5A623 图形（primary）—— 反色版，深色卡片上更稳。
换色只改 tools/icon/icon.svg 里两个 fill；主题换预设时要跟着换。

依赖：rsvg-convert、Pillow。
"""
import os
import re
import subprocess
import sys

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SVG = os.path.join(ROOT, "tools", "icon", "icon.svg")

# Android TV：方形图标 xhdpi 至少 160×160；banner 16:9，xhdpi 320×180
ICON_SIZES = {"mdpi": 80, "hdpi": 120, "xhdpi": 160, "xxhdpi": 240, "xxxhdpi": 320}
BANNER_SIZES = {"mdpi": (160, 90), "hdpi": (240, 135), "xhdpi": (320, 180),
                "xxhdpi": (480, 270), "xxxhdpi": (640, 360)}


def render(svg, px, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), svg, "-o", out],
                   check=True)
    return out


BG = (0xf5, 0xa6, 0x23)       # Theme.PRESETS[0].primary（琥珀橙），和图标底板同色
FG = (0xe8, 0xe6, 0xe3)       # Theme.TEXT
ACCENT = (0xf5, 0xa6, 0x23)   # Theme.PRESETS[0].primary（琥珀橙）


def write_banner_master():
    """16:9 banner：琥珀橙底 + 白色图形，居中，四周留安全区。不放任何文字。

    和图标同一套：纯色板 + 白 logo（见 icon.svg 的注释），
    启动器把图标重绘成「板色渐变 + 白 logo」时，banner 和图标看起来是一回事。
    """
    W, H = BANNER_SIZES["xxxhdpi"]
    img = Image.new("RGB", (W, H), BG)
    # 只取图形本身（去掉底色的圆角方块）—— banner 底色和图标底色同一个色，
    # 方块那块贴上去看不见，不如直接把图形放大
    glyph_svg = os.path.join(ROOT, "build", "icon-glyph.svg")
    os.makedirs(os.path.dirname(glyph_svg), exist_ok=True)
    src = open(SVG, encoding="utf-8").read()
    open(glyph_svg, "w").write(re.sub(r"<rect\b[^>]*/>", "", src, count=1))

    side = int(H * 0.72)
    png = os.path.join(ROOT, "build", "icon-glyph.png")
    subprocess.run(["rsvg-convert", "-w", str(side), "-h", str(side), glyph_svg, "-o", png], check=True)
    mark = Image.open(png).convert("RGBA")
    img.paste(mark, ((W - side) // 2, (H - side) // 2), mark)
    return img


def write_banners(master):
    for density, (w, h) in BANNER_SIZES.items():
        out = os.path.join(ROOT, "res", "mipmap-" + density, "banner.png")
        os.makedirs(os.path.dirname(out), exist_ok=True)
        master.resize((w, h), Image.LANCZOS).save(out)
        print("  ", os.path.relpath(out, ROOT), (w, h))


def write_icons():
    for density, px in ICON_SIZES.items():
        out = os.path.join(ROOT, "res", "mipmap-" + density, "ic_launcher.png")
        render(SVG, px, out)
        print("  ", os.path.relpath(out, ROOT), (px, px))


def main():
    if not os.path.exists(SVG):
        sys.exit("缺 tools/icon/icon.svg")
    print("图标：")
    write_icons()
    print("banner：")
    write_banners(write_banner_master())


if __name__ == "__main__":
    main()
