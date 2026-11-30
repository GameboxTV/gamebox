#!/usr/bin/env python3
"""生成应用图标与 Android TV banner。

    python3 tools/make-icon.py

输入只有一张图：tools/icon/mark.png —— 像素风的掌机图标（生图模型出图后
裁掉水印、留白、缩到 512）。输出：

    res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi}/ic_launcher.png   48 / 72 / 96 / 144
    res/drawable-xhdpi/banner.png                          320×180（TV 启动器用）

为什么 banner 单独做：Android TV 的启动器不显示方形图标，只看 `android:banner`，
而且规范要求 banner 里带上应用名 —— 所以文字是这里画上去的，不是模型生成的。
文字用「小字号渲染再按整数倍 NEAREST 放大」的方式，跟像素风的图标是一路的。

配色沿用 everforest（Theme.java 里那一套）：
    bg    #31373f   标记的背景（和图标同一色，摆在一起看不出接缝）
    fg    #d3c6aa   主文字
    green #a7c080   强调色

需要 Pillow 和 Sarasa Mono SC（`fc-match 'Sarasa Mono SC'` 能查到就行）。
"""
import os
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MARK = os.path.join(ROOT, "tools", "icon", "mark.png")

BG = (0x31, 0x37, 0x3f)
FG = (0xd3, 0xc6, 0xaa)
GREEN = (0xa7, 0xc0, 0x80)

# 启动器图标的四档尺寸（mdpi 基准 48dp）
ICON_SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144}
BANNER = (320, 180)


def font_file(pattern):
    """问 fontconfig 要一个字体文件（ttc 会带 :index）。"""
    out = subprocess.check_output(["fc-match", "-f", "%{file}:%{index}", pattern])
    path, _, index = out.decode().partition(":")
    return path, int(index or 0)


def pixel_text(text, size, color, scale=1):
    """小字号渲染 + 整数倍 NEAREST 放大：字边是硬的，和像素画一致。"""
    path, index = font_file("Sarasa Mono SC:bold")
    f = ImageFont.truetype(path, size, index=index)
    box = f.getbbox(text)
    w, h = box[2] - box[0], box[3] - box[1]
    small = Image.new("RGB", (max(1, w), max(1, h)), BG)
    ImageDraw.Draw(small).text((-box[0], -box[1]), text, font=f, fill=color)
    big = small.resize((small.width * scale, small.height * scale), Image.NEAREST)
    return big


def load_mark():
    """把模型出图的背景拍平成纯色，否则贴到 banner 上会看到一块方形接缝。"""
    mark = Image.open(MARK).convert("RGB")
    px = mark.load()
    corner = px[2, 2]
    for y in range(mark.height):
        for x in range(mark.width):
            r, g, b = px[x, y]
            if abs(r - corner[0]) + abs(g - corner[1]) + abs(b - corner[2]) <= 26:
                px[x, y] = BG
    return mark


def write_icons():
    mark = load_mark()
    for density, px in ICON_SIZES.items():
        # 先按面积平均缩到 4 倍，再降到目标：像素块的边界不会被插值糊掉
        mid = mark.resize((px * 4, px * 4), Image.BOX)
        icon = mid.resize((px, px), Image.BOX)
        out = os.path.join(ROOT, "res", "mipmap-" + density, "ic_launcher.png")
        os.makedirs(os.path.dirname(out), exist_ok=True)
        icon.save(out)
        print("  ", os.path.relpath(out, ROOT), icon.size)


def write_banner():
    mark = load_mark()
    img = Image.new("RGB", BANNER, BG)
    draw = ImageDraw.Draw(img)

    # 左边：图标本身
    side = 132
    icon = mark.resize((side, side), Image.LANCZOS)
    img.paste(icon, (22, (BANNER[1] - side) // 2))

    # 汉字笔画密，基准字号太小会糊成一团：18px 渲染 ×2 比 12px ×3 好认
    title = pixel_text("游戏盒", 18, FG, scale=2)           # 36px 高
    sub = pixel_text("GAME BOX", 8, GREEN, scale=2)          # 16px 高
    gap = 9
    block = title.height + gap + sub.height + 9 + 2
    x = 22 + side + 18
    y = (BANNER[1] - block) // 2

    img.paste(title, (x, y))
    img.paste(sub, (x + 1, y + title.height + gap))
    line_y = y + title.height + gap + sub.height + 9
    draw.rectangle([x, line_y, x + 116, line_y + 2], fill=GREEN)

    out = os.path.join(ROOT, "res", "drawable-xhdpi", "banner.png")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    img.save(out)
    print("  ", os.path.relpath(out, ROOT), img.size)


def main():
    if not os.path.exists(MARK):
        sys.exit("缺 tools/icon/mark.png")
    print("图标：")
    write_icons()
    print("banner：")
    write_banner()


if __name__ == "__main__":
    main()
