import sys

from PIL import Image, ImageDraw

# 画 SaveBlock 的像素图标，32×32 格，每个像素手工排好：
# 深靛蓝底，背后一个浅一点的圆，一块带厚度、深色轮廓和左上亮边的方块，
# 方块正面是深靛蓝的回转箭头（缺口在左边，箭头尖朝下）和时钟指针。
# 方块的颜色分三种：org 橙色是组织的标志，u 浅蓝是 SaveBlock U，nx 红色是 SaveBlock NX。
# 两个应用的图标右下角写像素字"U"或"NX"：方块的浅色，外面一圈深色描边。
# 用法：
#   python3 make_logo.py <org|u|nx> <输出.png> <放大倍数>，比如放大 32 倍得到 1024×1024 的图
#   python3 make_logo.py compare <输出.png>   三种并排，下面一排是 48 像素的手机图标大小

N = 32
BG = "#24215A"
DISC = "#2E2A70"
EDGE = "#16123A"
GLYPH = "#24215A"

# 每种颜色：厚度（最暗）、正面、内圈、亮边
BLOCK_COLORS = {
    "org": ("#C2410C", "#F97316", "#FDBA4D", "#FFD98A"),
    "u": ("#0E6F8C", "#1FA6C9", "#7FD9EC", "#C2F0F8"),
    "nx": ("#9B1030", "#E0243F", "#FF8A8A", "#FFC2BE"),
}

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

# 像素字母，5 像素高
LETTERS = {
    "U": ["X..X", "X..X", "X..X", "X..X", ".XX."],
    "N": ["X..X", "XX.X", "X.XX", "X..X", "X..X"],
    "X": ["X...X", ".X.X.", "..X..", ".X.X.", "X...X"],
}
# 每个应用的字；组织标志不写字
LABELS = {"u": "U", "nx": "NX"}


def hex_color(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def draw(name):
    depth, front, inner, shine = BLOCK_COLORS[name]
    label = LABELS.get(name, "")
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
    rect(8, 7, 27, 26, depth, cut=True)
    rect(6, 5, 25, 24, front, cut=True)
    rect(8, 7, 23, 22, inner)
    rect(8, 6, 23, 6, shine)
    rect(7, 7, 7, 22, shine)
    outline({depth, front, inner, shine}, EDGE)
    for dy, row in enumerate(GLYPH_ROWS):
        assert len(row) == len(GLYPH_ROWS[0]), row
        for dx, bit in enumerate(row):
            if bit == "g":
                put(9 + dx, 9 + dy, GLYPH)

    if label:
        # 右下角的字：先把字母周围一圈（含斜角）涂成描边色，再写字
        width = sum(len(LETTERS[ch][0]) for ch in label) + len(label) - 1
        cells = set()
        x = N - 2 - width
        for ch in label:
            for dy, row in enumerate(LETTERS[ch]):
                for dx, bit in enumerate(row):
                    if bit == "X":
                        cells.add((x + dx, N - 7 + dy))
            x += len(LETTERS[ch][0]) + 1
        for cx, cy in cells:
            for nx in (cx - 1, cx, cx + 1):
                for ny in (cy - 1, cy, cy + 1):
                    if (nx, ny) not in cells:
                        put(nx, ny, EDGE)
        for cx, cy in cells:
            put(cx, cy, inner)

    img = Image.new("RGB", (N, N))
    for y in range(N):
        for x in range(N):
            img.putpixel((x, y), hex_color(px[y][x]))
    return img


def compare(path):
    names = list(BLOCK_COLORS)
    big, small, gap = 256, 48, 16
    sheet = Image.new("RGB", (len(names) * (big + gap) - gap, big + small + 20), (255, 255, 255))
    text = ImageDraw.Draw(sheet)
    for i, name in enumerate(names):
        img = draw(name)
        x = i * (big + gap)
        sheet.paste(img.resize((big, big), Image.NEAREST), (x, 0))
        sheet.paste(img.resize((small, small), Image.LANCZOS), (x, big + 10))
        text.text((x + small + 10, big + 28), name, fill=(0, 0, 0))
    sheet.save(path)


if __name__ == "__main__":
    if sys.argv[1] == "compare":
        compare(sys.argv[2])
    else:
        scale = int(sys.argv[3])
        draw(sys.argv[1]).resize((N * scale, N * scale), Image.NEAREST).save(sys.argv[2])
