#!/usr/bin/env python3
"""生成应用图标与 Android TV banner。

    python3 tools/make-icon.py

图标本身是手写的 SVG：`tools/icon/icon.svg`
（图形取自 Material Design Icons 的 `gamepad-variant`，Apache-2.0；
底色和圆角是我们自己定的，配色沿用 everforest）。

输出：

    res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi}/ic_launcher.png   48 / 72 / 96 / 144

不做 TV banner：这台盒子上的启动器读方形图标，banner 用不上（用户明确不要）。

配色直接取 App 自己 UI 的主色（Theme.PRESETS[0]「琥珀橙」）：
#1B1F26 底（Theme.BG2）+ #F5A623 图形（primary）—— 反色版，深色卡片上更稳。
换色只改 tools/icon/icon.svg 里两个 fill；主题换成别的预设时要跟着换。

依赖：rsvg-convert。
"""
import os
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SVG = os.path.join(ROOT, "tools", "icon", "icon.svg")

ICON_SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144}


def render(svg, px, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), svg, "-o", out],
                   check=True)
    return out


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


if __name__ == "__main__":
    main()
