import sys

from PIL import Image, ImageDraw

# 画 SaveBlock 的像素图标，32×32 格，每个像素手工排好：
# 深靛蓝底，背后一个浅一点的圆，一块带厚度、深色轮廓和左上亮边的方块，
# 方块正面是深靛蓝的回转箭头（缺口在左边，箭头尖朝下）和时钟指针。
# 方块的颜色分三种：org 橙色是组织的标志，u 浅蓝是 SaveBlock U，nx 红色是 SaveBlock NX。
# 两个应用的图标右下角放一台像素画的主机小图（Wii U 手柄或 Switch），外面一圈深色描边。
# 用法：
#   python3 make_logo.py <org|u|nx> <输出.png> <放大倍数>，比如放大 32 倍得到 1024×1024 的图
#   python3 make_logo.py compare <输出.png>   三个并排，下面一排是 48 像素的手机图标大小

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

# 每个应用的主机小图，组织标志没有。深色屏幕上写 5 像素高的白字：
#   两台都是 14×8 格，字 4 像素高、不比宽度矮，小图矮一些，少压住方块
#   Wii U 手柄：白色宽机身，屏幕四周一圈深色边框，屏幕左右各两个摇杆和按键的点，屏幕上写"U"
#   Switch：左蓝右红两个手柄夹着黑色屏幕，屏幕上写"NX"，字的四周都留 1 格黑屏幕
# w 白色机身，s Wii U 屏幕，n Switch 屏幕，k 摇杆和按键，f 屏幕边框，b 蓝手柄，r 红手柄，t 是字
LETTERS = {
    "U": ["X..X", "X..X", "X..X", ".XX."],
    "N": ["X..X", "XX.X", "X.XX", "X..X"],
    "X": ["X.X", ".X.", ".X.", "X.X"],
}


def screen_text(text, ink, paper):
    # 一行一行拼出屏幕上的字，字母之间隔 1 格
    return [paper.join(LETTERS[ch][i] for ch in text).replace("X", ink).replace(".", paper) for i in range(4)]


def wii_u_gamepad():
    # 屏幕四周都有深色边框，白字才不会和白色机身连在一起
    rows = [".wwwwwwwwwwww.", "wwwffffffffwww"]
    for i, text in enumerate(screen_text("U", "t", "s")):
        side = "wkw" if i in (0, 2) else "www"
        rows.append(side + "fs" + text + "sf" + side[::-1])
    rows += ["wwwffffffffwww", ".wwwwwwwwwwww."]
    return rows


def switch():
    rows = [".bnnnnnnnnnnr.", "bbnnnnnnnnnnrr"]
    for text in screen_text("NX", "t", "n"):
        rows.append("bbn" + text + "nrr")
    rows += ["bbnnnnnnnnnnrr", ".bnnnnnnnnnnr."]
    return rows


CONSOLES = {"u": wii_u_gamepad(), "nx": switch()}
CONSOLE_COLORS = {"w": "#F4F4F4", "s": "#1B2A3A", "n": "#1E1E24", "k": "#3A3A40", "f": "#2E2E33",
                  "b": "#18B4E8", "r": "#FF4554", "t": "#FFFFFF"}


def hex_color(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def grid(name, with_console=True):
    # 返回 32×32 的颜色表和每格属于哪一层："disc" 背后的圆，"block" 方块（含轮廓和图案），
    # "console" 主机小图（含描边）；不在表里的格子是底色。with_console 为 False 时不画主机小图
    depth, front, inner, shine = BLOCK_COLORS[name]
    console = CONSOLES.get(name) if with_console else None
    px = [[BG] * N for _ in range(N)]
    layer = {}
    current = ["disc"]

    def put(x, y, c):
        if 0 <= x < N and 0 <= y < N:
            px[y][x] = c
            layer[(x, y)] = current[0]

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
    current[0] = "block"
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

    if console:
        # 右下角的主机小图，离边 1 格。先把它周围一圈（含斜角）涂成描边色，再画小图
        current[0] = "console"
        x0, y0 = N - 1 - len(console[0]), N - 1 - len(console)
        cells = {(x0 + dx, y0 + dy): CONSOLE_COLORS[ch]
                 for dy, row in enumerate(console) for dx, ch in enumerate(row) if ch != "."}
        for cx, cy in cells:
            for nx in (cx - 1, cx, cx + 1):
                for ny in (cy - 1, cy, cy + 1):
                    if (nx, ny) not in cells:
                        put(nx, ny, EDGE)
        for (cx, cy), c in cells.items():
            put(cx, cy, c)
    return px, layer


def draw(name):
    px, _ = grid(name)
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
