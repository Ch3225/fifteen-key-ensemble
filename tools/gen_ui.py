"""生成简约风格的界面贴图（几何图形，4 倍超采样抗锯齿）。

临时方案：之后会改成直接读 SVG（JSVG 运行时光栅化）。
改造型/配色只改这个脚本，然后重新运行：
    python tools/gen_ui.py
输出到 common/src/main/resources/assets/fifteen_key_ensemble/textures/gui/simple/
"""
import math
import os

from PIL import Image, ImageChops, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "common", "src", "main", "resources", "assets", "fifteen_key_ensemble", "textures", "gui", "simple")
SS = 4  # 超采样倍数

# 1~7 七个音级的颜色
NOTE_COLORS = {
    "red": (255, 107, 107),
    "orange": (255, 169, 77),
    "yellow": (255, 224, 102),
    "green": (105, 219, 124),
    "cyan": (102, 217, 232),
    "blue": (116, 143, 252),
    "purple": (177, 151, 252),
}
WHITE = (255, 255, 255)
ACCENT = (255, 212, 59)
LIMIT = (255, 92, 120)
DIAL = 192  # 表盘贴图的边长


def canvas(w, h=None):
    h = h or w
    img = Image.new("RGBA", (w * SS, h * SS), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def save(img, name, w, h=None):
    img = img.resize((w, h or w), Image.LANCZOS)
    img.save(os.path.join(OUT, name))


def smooth(name):
    """让游戏用线性过滤画这张图（默认是最近邻，旋转或缩小后会有锯齿）。"""
    with open(os.path.join(OUT, name + ".mcmeta"), "w", encoding="utf-8", newline="\n") as f:
        f.write('{\n  "texture": {\n    "blur": true,\n    "clamp": true\n  }\n}\n')


def note_ball(color, pressed, size=32):
    """标在钢琴键上的圆球：深色边（在白键上也看得清浅色）；按下时琴键会变成同色，改用白边。"""
    img, d = canvas(size)
    s = size * SS
    w = int(s * 0.10)
    d.ellipse([0, 0, s - 1, s - 1], fill=color + (255,), outline=(WHITE if pressed else (38, 38, 46)) + (255,), width=w)
    return img


def dial_face(size=DIAL):
    """表盘底和 12 个刻度。0 号刻度在正上方（C），略粗略长。"""
    img, d = canvas(size)
    s = size * SS
    cx = cy = s / 2
    w = int(s * 0.03)
    R = s / 2 - w
    d.ellipse([cx - R, cy - R, cx + R, cy + R], fill=(20, 20, 28, 120), outline=WHITE + (220,), width=w)
    for k in range(12):
        major = k == 0
        ray(d, s, k * 30, 0.70 if major else 0.78, 0.93, 0.04 if major else 0.028, WHITE + (255,))
    return img


def ray(d, s, deg, r1, r2, width, color):
    """从圆心向外的一段线；deg = 0 在正上方，顺时针；r1、r2、width 都是相对尺寸。"""
    c = s / 2
    R = s / 2 - int(s * 0.03)
    a = math.radians(deg - 90)
    d.line([c + R * r1 * math.cos(a), c + R * r1 * math.sin(a), c + R * r2 * math.cos(a), c + R * r2 * math.sin(a)],
           fill=color, width=int(s * width))


def sweep(s, start, side, span, power):
    """从 start 度开始、朝 side 方向转 span 度的渐隐遮罩：起点最浓，末端为 0。"""
    mask = Image.new("L", (s, s), 0)
    d = ImageDraw.Draw(mask)
    box = [-s * 0.02, -s * 0.02, s * 1.02, s * 1.02]
    n = int(span * 4)
    for j in range(n):
        a = start + side * j / 4
        b = start + side * (j + 1.6) / 4
        d.pieslice(box, min(a, b) - 90, max(a, b) - 90, fill=int(255 * (1 - j / n) ** power))
    return mask


def band(s, r1, r2):
    """圆环遮罩，r1、r2 相对表盘半径。"""
    c = s / 2
    R = c - int(s * 0.03)
    mask = Image.new("L", (s, s), 0)
    d = ImageDraw.Draw(mask)
    d.ellipse([c - R * r2, c - R * r2, c + R * r2, c + R * r2], fill=255)
    if r1 > 0:
        d.ellipse([c - R * r1, c - R * r1, c + R * r1, c + R * r1], fill=0)
    return mask


def tint(mask, color, alpha):
    img = Image.new("RGBA", mask.size, color + (0,))
    img.putalpha(mask.point(lambda v: int(v * alpha)))
    return img


def dial_limit(high, size=DIAL):
    """边界，按"最后一个能转到的刻度在正上方"来画，用时旋转。

    挡线在两个刻度正中间；过不去的那一侧，外圈从红色渐变回白色，内侧有一片渐隐的光。
    """
    s = size * SS
    c = s / 2
    R = c - int(s * 0.03)
    side = 1 if high else -1
    edge = side * 15
    ring = 1 - 0.03 * s / R * 1.15  # 外圈描边的内沿
    # Image.radial_gradient：中心 0，离中心 128 像素处 255 -> 这里换算成"相对半径 0.3 以内为 0，到 1 为满"
    unit = c * math.sqrt(2) / R / 255
    radial = Image.radial_gradient("L").resize((s, s)).point(lambda v: int(255 * min(1, max(0, (v * unit - 0.3) / 0.7))))
    glow = ImageChops.multiply(ImageChops.multiply(sweep(s, edge, side, 60, 1.3), band(s, 0, ring)), radial)
    img = tint(glow, LIMIT, 0.62)
    img = Image.alpha_composite(img, tint(ImageChops.multiply(sweep(s, edge, side, 120, 0.8), band(s, ring, 1.0)), LIMIT, 1))
    # 挡线：靠圆心细、靠外圈粗，两头圆
    line = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(line)
    a = math.radians(edge)
    dx, dy = math.sin(a), -math.cos(a)
    ends = [(c + R * r * dx, c + R * r * dy, s * w / 2) for r, w in ((0.44, 0.012), (0.985, 0.034))]
    (x1, y1, h1), (x2, y2, h2) = ends
    d.polygon([(x1 + dy * h1, y1 - dx * h1), (x1 - dy * h1, y1 + dx * h1),
               (x2 - dy * h2, y2 + dx * h2), (x2 + dy * h2, y2 - dx * h2)], fill=LIMIT + (255,))
    for x, y, h in ends:
        d.ellipse([x - h, y - h, x + h, y + h], fill=LIMIT + (255,))
    return Image.alpha_composite(img, line)


def dial_needle(size=DIAL):
    """指针，指向正上方，用时旋转。"""
    img, d = canvas(size)
    s = size * SS
    c = s / 2
    R = s / 2 * 0.80
    top = c - R * 0.85
    w = s * 0.05 / 2
    d.rectangle([c - w, top, c + w, c - R * 0.42], fill=ACCENT + (255,))
    r = s * 0.045
    d.ellipse([c - r, top - r, c + r, top + r], fill=ACCENT + (255,))
    return img


def main():
    os.makedirs(OUT, exist_ok=True)
    for old in os.listdir(OUT):
        os.remove(os.path.join(OUT, old))
    for name, color in NOTE_COLORS.items():
        save(note_ball(color, False), f"ball_{name}.png", 32)
        save(note_ball(color, True), f"ball_{name}_pressed.png", 32)
        smooth(f"ball_{name}.png")
        smooth(f"ball_{name}_pressed.png")
    save(dial_face(), "dial_face.png", DIAL)
    save(dial_needle(), "dial_needle.png", DIAL)
    save(dial_limit(True), "dial_limit_high.png", DIAL)
    save(dial_limit(False), "dial_limit_low.png", DIAL)
    for name in ("dial_face.png", "dial_needle.png", "dial_limit_high.png", "dial_limit_low.png"):
        smooth(name)
    print("written to", OUT)


if __name__ == "__main__":
    main()
