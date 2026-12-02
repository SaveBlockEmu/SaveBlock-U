import math
import sys
from pathlib import Path

from PIL import Image

import make_logo

# 用 make_logo.py 的像素图标生成两个应用里用到的全部图标文件：
#   python3 make_app_icons.py u <SaveBlock U 仓库目录>
#   python3 make_app_icons.py nx <SaveBlock NX 仓库目录>
#   python3 make_app_icons.py rows u      打印应用内标志（方块，不带主机小图）的像素行，写进 Kotlin 用
# 桌面图标的前景整张缩进安全区域：安卓的自适应图标是 108dp 见方，各种形状的裁切都不会碰到
# 中心直径 66dp 的圆，所以每个像素格的四个角都要落在这个圆里。

N = make_logo.N
ADAPTIVE_DP = 108
SAFE_RADIUS_DP = 33
CENTER = N / 2

# 单色剪影（通知栏图标、主题图标、没有封面的游戏占位图）里不透明的颜色：
# 方块本身和主机小图的浅色部分；轮廓、方块正面的图案和主机的深色屏幕都镂空
LIGHT_CONSOLE = {make_logo.CONSOLE_COLORS[k] for k in "wbrt"}

# TV 横幅上的字，5×5 格
FONT = {
    "S": [".XXXX", "X....", ".XXX.", "....X", "XXXX."],
    "A": [".XXX.", "X...X", "XXXXX", "X...X", "X...X"],
    "V": ["X...X", "X...X", ".X.X.", ".X.X.", "..X.."],
    "E": ["XXXXX", "X....", "XXXX.", "X....", "XXXXX"],
    "B": ["XXXX.", "X...X", "XXXX.", "X...X", "XXXX."],
    "L": ["X....", "X....", "X....", "X....", "XXXXX"],
    "O": [".XXX.", "X...X", "X...X", "X...X", ".XXX."],
    "C": [".XXXX", "X....", "X....", "X....", ".XXXX"],
    "K": ["X...X", "X..X.", "XXX..", "X..X.", "X...X"],
    "N": ["X...X", "XX..X", "X.X.X", "X..XX", "X...X"],
    "X": ["X...X", ".X.X.", "..X..", ".X.X.", "X...X"],
}


def cells(name, layers):
    # 只取指定层的格子：{(x, y): 颜色}
    px, layer = make_logo.grid(name)
    return {(x, y): px[y][x] for (x, y), l in layer.items() if l in layers}


def silhouette(name, layers):
    block = set(make_logo.BLOCK_COLORS[name])
    keep = block | LIGHT_CONSOLE
    return {xy for xy, c in cells(name, layers).items() if c in keep}


def own_center(xys):
    # 图案自己外框的中心。带背后圆的图标用 32 格的中心，去掉圆以后图案偏右下，用这个
    xs = [x for x, _ in xys]
    ys = [y for _, y in xys]
    return (min(xs) + max(xs) + 1) / 2, (min(ys) + max(ys) + 1) / 2


def reach(xys, center=(CENTER, CENTER)):
    # 所有格子的角离 center 最远有几格
    cx, cy = center
    return max(math.hypot(x + dx - cx, y + dy - cy) for x, y in xys for dx in (0, 1) for dy in (0, 1))


def hex_rgba(h, alpha=255):
    return make_logo.hex_color(h) + (alpha,)


def png(colored, size, cell, center=(CENTER, CENTER)):
    # 每格 cell 像素，center 对准画布中心
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ox = size / 2 - center[0] * cell
    oy = size / 2 - center[1] * cell
    for (x, y), c in colored.items():
        img.paste(hex_rgba(c), (round(ox + x * cell), round(oy + y * cell), round(ox + (x + 1) * cell), round(oy + (y + 1) * cell)))
    return img


def fitted_cell(xys, radius_px, center=(CENTER, CENTER)):
    # 最大的整数像素格，让所有格子都在以 center 为圆心、半径 radius_px 的圆里
    return math.floor(radius_px / reach(xys, center))


def filled_cell(xys, size_px):
    # 最大的整数像素格，让图案的外框放得进 size_px 见方的画布
    xs = [x for x, _ in xys]
    ys = [y for _, y in xys]
    return size_px // max(max(xs) - min(xs) + 1, max(ys) - min(ys) + 1)


def vector(colored, header, fit):
    # 108dp 的自适应图标图层，按 fit 这组格子缩进安全区域，每种颜色一条路径，同一行相邻的格子并成一个长方形
    cell = SAFE_RADIUS_DP / reach(fit)
    origin = ADAPTIVE_DP / 2 - CENTER * cell
    by_color = {}
    for (x, y), c in sorted(colored.items(), key=lambda item: (item[0][1], item[0][0])):
        runs = by_color.setdefault(c, [])
        if runs and runs[-1][1] == y and runs[-1][0] + runs[-1][2] == x:
            runs[-1][2] += 1
        else:
            runs.append([x, y, 1])
    lines = ['<?xml version="1.0" encoding="utf-8"?>', f"<!-- {header} -->",
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             f'    android:width="{ADAPTIVE_DP}dp"', f'    android:height="{ADAPTIVE_DP}dp"',
             f'    android:viewportWidth="{ADAPTIVE_DP}"', f'    android:viewportHeight="{ADAPTIVE_DP}">']
    for c, runs in by_color.items():
        data = "".join(f"M{origin + x * cell:.3f},{origin + y * cell:.3f}h{w * cell:.3f}v{cell:.3f}h{-w * cell:.3f}z"
                       for x, y, w in runs)
        lines += ["    <path", f'        android:fillColor="{c.upper()}"', f'        android:pathData="{data}" />']
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


def tv_banner(name):
    # 320×180 像素（xhdpi 下 160×90dp）：左边是方块和主机小图，右边两行像素字
    width, height, icon_cell, text_cell = 320, 180, 3, 3
    img = Image.new("RGBA", (width, height), hex_rgba(make_logo.BG))
    icon = cells(name, {"block", "console"})
    xs = [x for x, _ in icon]
    ys = [y for _, y in icon]
    left = 16 - min(xs) * icon_cell
    top = (height - (max(ys) - min(ys) + 1) * icon_cell) // 2 - min(ys) * icon_cell
    for (x, y), c in icon.items():
        img.paste(hex_rgba(c), (left + x * icon_cell, top + y * icon_cell, left + (x + 1) * icon_cell, top + (y + 1) * icon_cell))

    def text(word, x0, y0, color):
        for i, ch in enumerate(word):
            for dy, row in enumerate(FONT[ch]):
                for dx, bit in enumerate(row):
                    if bit == "X":
                        x = x0 + (i * 6 + dx) * text_cell
                        y = y0 + dy * text_cell
                        img.paste(hex_rgba(color), (x, y, x + text_cell, y + text_cell))

    text_left = left + (max(xs) + 1) * icon_cell + 14
    assert text_left + (9 * 6 - 1) * text_cell <= width - 8
    line = 5 * text_cell
    gap = 3 * text_cell
    first = (height - (2 * line + gap)) // 2
    text("SAVEBLOCK", text_left, first, "#FFFFFF")
    text(name.upper(), text_left, first + line + gap, make_logo.BLOCK_COLORS[name][1])
    return img.convert("RGB")


def write_u(root):
    res = root / "src/android/app/src/main/res/drawable"
    header = "SaveBlock U icon, generated by docs/saveblock/make_app_icons.py"
    full = cells("u", {"disc", "block", "console"})
    (res / "ic_launcher_foreground.xml").write_text(vector(full, header, full))
    # 主题图标只用这一层的形状，大小和位置跟彩色图标一样
    mono = {xy: "#FFFFFF" for xy in silhouette("u", {"block", "console"})}
    (res / "ic_launcher_monochrome.xml").write_text(vector(mono, header, full))


def write_nx(root):
    res = root / "src/android/app/src/main/res"
    full = cells("nx", {"disc", "block", "console"})
    mark = cells("nx", {"block", "console"})

    # 自适应图标前景，1080 像素 = 108dp，每 dp 10 像素
    png(full, 1080, fitted_cell(full, SAFE_RADIUS_DP * 10)).save(res / "drawable/ic_launcher_foreground.png")

    # 安卓 12 起的启动画面：图标画布里只有中间直径 2/3 的圆一定看得到
    center = own_center(mark)
    png(mark, 512, fitted_cell(mark, 512 / 3, center), center).save(res / "drawable/ic_yuzu_splash.png")

    # “关于”页面和文件管理器里的图标：方块和主机小图铺满画布
    png(mark, 512, filled_cell(mark, 512), center).save(res / "drawable/ic_yuzu.png")

    # 旧版安卓的方形桌面图标，各密度沿用原来的尺寸
    square = make_logo.draw("nx")
    for density in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
        path = res / f"mipmap-{density}/ic_launcher.png"
        size = Image.open(path).size[0]
        big = square.resize((N * math.ceil(size / N), N * math.ceil(size / N)), Image.NEAREST)
        big.resize((size, size), Image.LANCZOS).save(path)

    # 通知栏小图标：白色剪影，各密度沿用原来的尺寸
    mono = {xy: "#FFFFFF" for xy in silhouette("nx", {"block", "console"})}
    for density in ("hdpi", "xhdpi", "xxhdpi"):
        path = res / f"drawable-{density}/ic_stat_notification_logo.png"
        size = Image.open(path).size[0]
        big = png(mono, N * math.ceil(size / N), math.ceil(size / N), own_center(mono))
        big.resize((size, size), Image.LANCZOS).save(path)

    tv_banner("nx").save(res / "drawable-xhdpi/tv_banner.png")


def print_rows(name):
    # 应用内标志：方块（不带背后的圆和主机小图），裁到方块的外框，每格一个字母
    px, layer = make_logo.grid(name, with_console=False)
    block = {(x, y): px[y][x] for (x, y), l in layer.items() if l == "block"}
    letters = {}
    xs = [x for x, _ in block]
    ys = [y for _, y in block]
    for y in range(min(ys), max(ys) + 1):
        row = ""
        for x in range(min(xs), max(xs) + 1):
            c = block.get((x, y))
            row += "." if c is None else letters.setdefault(c, "abcdefgh"[len(letters)])
        print(f'"{row}",')
    ink = set(make_logo.BLOCK_COLORS[name])
    for c, ch in letters.items():
        print(ch, c, "ink" if c in ink else "cut")


if __name__ == "__main__":
    if sys.argv[1] == "rows":
        print_rows(sys.argv[2])
    elif sys.argv[1] == "u":
        write_u(Path(sys.argv[2]))
    else:
        write_nx(Path(sys.argv[2]))
