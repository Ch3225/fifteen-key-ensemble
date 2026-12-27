"""生成合奏音乐盒界面里控制按钮的图标（逐像素绘制，不做抗锯齿，不用随机数）。

一张 128×16 的图集，每个图标 16×16，从左到右：播放（▶）、暂停（⏸）、停止（■）、循环关、循环开、同步关、同步开、填充乐器。
图标浅灰白色、右下带 1 像素深色阴影，与原版按钮上的文字风格一致；开关类（循环、同步）开着时用绿色，一眼能和“关”区分。
改图标只改这个脚本，然后重新运行：
    python tools/gen_music_box_controls.py
输出到 common/src/main/resources/assets/fifteen_key_ensemble/textures/gui/music_box_controls.png
"""
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "common", "src", "main", "resources", "assets", "fifteen_key_ensemble", "textures", "gui")

FILL = (240, 240, 240, 255)
SHADOW = (56, 56, 56, 255)
ON_FILL = (96, 232, 112, 255)
ON_SHADOW = (24, 84, 36, 255)


def shape_play():
    pts = set()
    for y in range(3, 13):
        half = abs(y - 7.5)
        width = int(round(8 * (1 - half / 5.0)))
        for x in range(5, 5 + width):
            pts.add((x, y))
    return pts


def shape_pause():
    pts = set()
    for y in range(3, 13):
        for x in (4, 5, 6, 9, 10, 11):
            pts.add((x, y))
    return pts


def shape_stop():
    return {(x, y) for x in range(4, 12) for y in range(4, 12)}


def shape_loop():
    """循环图标：一个顺时针的方框环，右上和左下各有一个箭头（对 (7.5, 7.5) 点对称）。"""
    half = set()
    for x in range(4, 12):  # 上边
        half.add((x, 4))
    for y in range(4, 8):  # 右边
        half.add((12, y))
    for x in range(10, 15):  # 箭头（朝下，尖在 (12, 10)）
        half.add((x, 8))
    for x in range(11, 14):
        half.add((x, 9))
    half.add((12, 10))
    pts = set(half)
    pts.update((15 - x, 15 - y) for (x, y) in half)
    return pts

def shape_sync():
    """同步图标：链接符号——两个开口相对的半环，中间一根横杠把它们连起来（左右、上下对称）。"""
    rows = {4: [(2, 6)], 5: [(1, 6)], 6: [(1, 2)], 7: [(1, 2), (5, 7)]}
    quarter = {(x, y) for y, spans in rows.items() for x0, x1 in spans for x in range(x0, x1 + 1)}
    half = quarter | {(15 - x, y) for (x, y) in quarter}
    return half | {(x, 15 - y) for (x, y) in half}


def shape_fill():
    """填充乐器：一个向下的箭头落进底下的三个格子。"""
    pts = {(x, y) for x in range(6, 10) for y in range(2, 5)}  # 箭杆
    for y, x0 in ((5, 4), (6, 5), (7, 6)):  # 箭头
        pts.update((x, y) for x in range(x0, 16 - x0))
    for x in range(0, 15):
        pts.update({(x, 9), (x, 13)})
    for x in (0, 5, 9, 14):
        pts.update((x, y) for y in range(9, 14))
    return pts


def render(pts, fill, shadow):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for (x, y) in pts:
        if 0 <= x + 1 < 16 and 0 <= y + 1 < 16 and (x + 1, y + 1) not in pts:
            px[x + 1, y + 1] = shadow
    for (x, y) in pts:
        if 0 <= x < 16 and 0 <= y < 16:
            px[x, y] = fill
    return img


def main():
    os.makedirs(OUT, exist_ok=True)
    sheet = Image.new("RGBA", (128, 16), (0, 0, 0, 0))
    icons = [
        render(shape_play(), FILL, SHADOW),
        render(shape_pause(), FILL, SHADOW),
        render(shape_stop(), FILL, SHADOW),
        render(shape_loop(), FILL, SHADOW),
        render(shape_loop(), ON_FILL, ON_SHADOW),
        render(shape_sync(), FILL, SHADOW),
        render(shape_sync(), ON_FILL, ON_SHADOW),
        render(shape_fill(), FILL, SHADOW),
    ]
    for i, im in enumerate(icons):
        sheet.paste(im, (i * 16, 0))
    sheet.save(os.path.join(OUT, "music_box_controls.png"))
    # 预览（放大 8 倍，垫一块按钮灰底）：只给人看，不进 mod
    prev_dir = os.environ.get("FIFTEEN_KEY_PREVIEW_DIR")
    if prev_dir:
        os.makedirs(prev_dir, exist_ok=True)
        bg = Image.new("RGBA", sheet.size, (112, 112, 112, 255))
        bg.alpha_composite(sheet)
        bg.resize((sheet.width * 8, 128), Image.NEAREST).save(os.path.join(prev_dir, "controls_preview.png"))


if __name__ == "__main__":
    main()
