import sys

from PIL import Image

# 画 SaveBlock 的像素图标，32×32 格，每个像素手工排好：
# 深靛蓝底，背后一个浅一点的圆，一块带厚度、深色轮廓和左上亮边的橙色方块，
# 方块正面是深靛蓝的回转箭头（缺口在左边，箭头尖朝下）和时钟指针。
# 用法：python3 make_logo.py <输出.png> <放大倍数>，比如放大 32 倍得到 1024×1024 的图。

N = 32
BG = "#24215A"
DISC = "#2E2A70"
DEPTH = "#C2410C"
FRONT = "#F97316"
INNER = "#FDBA4D"
SHINE = "#FFD98A"
EDGE = "#16123A"
GLYPH = "#24215A"

GLYPH_ROWS = [
    ".....gggg....",
    "...gggggggg..",
    "..ggg....ggg.",
    "..gg..gg..gg.",
    "ggggg.gg...gg",
    ".ggg..gg...gg",
    "..g...ggg..gg",
    "........gg.gg",
    "..gg......gg.",
    "..ggg....ggg.",
    "...gggggggg..",
    ".....gggg....",
]


def hex_color(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


px = [[BG] * N for _ in range(N)]


def put(x, y, c):
    if 0 <= x < N and 0 <= y < N:
        px[y][x] = c


def rect(x0, y0, x1, y1, c, cut=False):
    # cut 时去掉四个角上的像素，方块的角就是圆的
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if cut and x in (x0, x1) and y in (y0, y1):
                continue
            put(x, y, c)


def outline(inside, c):
    # 给颜色属于 inside 的一片区域描一圈 1 像素的轮廓
    marks = []
    for y in range(N):
        for x in range(N):
            if px[y][x] in inside:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < N and 0 <= ny < N and px[ny][nx] in inside:
                    marks.append((x, y))
                    break
    for x, y in marks:
        put(x, y, c)


for y in range(N):
    for x in range(N):
        if (x + 0.5 - 16) ** 2 + (y + 0.5 - 16) ** 2 <= 14.6 ** 2:
            put(x, y, DISC)
rect(8, 7, 27, 26, DEPTH, cut=True)
rect(6, 5, 25, 24, FRONT, cut=True)
rect(8, 7, 23, 22, INNER)
rect(8, 6, 23, 6, SHINE)
rect(7, 7, 7, 22, SHINE)
outline({DEPTH, FRONT, INNER, SHINE}, EDGE)
for dy, row in enumerate(GLYPH_ROWS):
    assert len(row) == len(GLYPH_ROWS[0]), row
    for dx, ch in enumerate(row):
        if ch == "g":
            put(9 + dx, 9 + dy, GLYPH)

img = Image.new("RGB", (N, N))
for y in range(N):
    for x in range(N):
        img.putpixel((x, y), hex_color(px[y][x]))
scale = int(sys.argv[2])
img.resize((N * scale, N * scale), Image.NEAREST).save(sys.argv[1])
