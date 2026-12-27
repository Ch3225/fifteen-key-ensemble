"""生成物品贴图（16×16 像素画，逐像素绘制，不做抗锯齿）。

改造型/配色只改这个脚本，然后重新运行：
    python tools/gen_item.py
输出到 common/src/main/resources/assets/fifteen_key_ensemble/textures/item/
"""
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "common", "src", "main", "resources", "assets", "fifteen_key_ensemble", "textures", "item")

OUTLINE = (92, 72, 48, 255)
PAPER = (246, 238, 214, 255)
SHADE = (222, 208, 172, 255)
FOLD = (200, 184, 146, 255)
LINE = (112, 124, 160, 255)
INK = (36, 36, 56, 255)


def score():
    """总谱：一张纸，右上角折起，上面有五线谱和一个八分音符。"""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    left, top, right, bottom = 2, 1, 13, 14
    fold = 3  # 折角大小
    for y in range(top, bottom + 1):
        for x in range(left, right + 1):
            # 右上角折角之外的部分透明
            if x - (right - fold) > y - top:
                continue
            edge = x in (left, right) or y in (top, bottom) or x - (right - fold) == y - top
            if edge:
                px[x, y] = OUTLINE
            elif x == right - 1 or y == bottom - 1:
                px[x, y] = SHADE
            else:
                px[x, y] = PAPER
    # 折角背面
    for i in range(1, fold):
        for x in range(right - fold + 1, right - fold + 1 + i):
            px[x, top + i] = FOLD
    for x in range(right - fold, right + 1):
        px[x, top + fold] = OUTLINE
    px[right - fold, top] = OUTLINE
    for y in range(top, top + fold + 1):
        px[right - fold, y] = OUTLINE
    # 五线谱（4 条线，16 像素放不下 5 条还留空隙）
    for y in (5, 7, 9, 11):
        for x in range(left + 2, right - 1):
            px[x, y] = LINE
    # 八分音符：符头 2×2 + 符干 + 符尾
    for (x, y) in ((5, 10), (6, 10), (5, 11), (6, 11)):
        px[x, y] = INK
    for y in range(5, 11):
        px[7, y] = INK
    px[8, 6] = INK
    px[9, 7] = INK
    os.makedirs(OUT, exist_ok=True)
    img.save(os.path.join(OUT, "score.png"))


if __name__ == "__main__":
    score()
