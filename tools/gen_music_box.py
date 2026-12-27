"""生成合奏音乐盒（琴台）的贴图、方块模型和物品模型（像素画，逐像素绘制，不做抗锯齿，不用随机数）。

造型：三级台阶，每级五根黄铜音条（对应十五键），后面一条台子上立着谱架；右侧有一个小齿轮，中间是一盏灯
（红石从这一侧输出）。不会动的部分（底座、台阶、毛毡）是方块模型；会动的部分（音条、谱架和谱子、齿轮和灯、
乐器、小音符）由 common 的 core/stage/StageModel.java 每帧画，尺寸要和这里的 STEPS / BAR / STAND / GEAR 一致。
物品模型两部分都包含。
改造型 / 配色后重新运行：
    python tools/gen_music_box.py
输出：textures/block/music_box_*.png、textures/entity/music_box_stage.png、models/block/music_box.json、
models/item/music_box.json、blockstates/music_box.json。
"""
import json
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "common", "src", "main", "resources", "assets", "fifteen_key_ensemble")

WALNUT = (112, 72, 44)
DARK = (68, 43, 26)
OAK = (168, 118, 64)
BRASS = (221, 165, 58)
BRASS_LIT = (255, 226, 122)
FELT = (47, 90, 80)
PAPER = (242, 231, 203)
STAFF = (212, 197, 162)
INK = (66, 52, 42)
# 轮毂、灭着的灯（亮起来的颜色在 StageModel 里）
HUB_COLOR = (44, 30, 22)
LAMP_OFF = (96, 28, 24)


def mix(c, k):
    return tuple(max(0, min(255, round(v * k))) for v in c) + (255,)


def grain(x, y, seed):
    """固定的明暗纹理（0..1），不用随机数。"""
    n = (x * 374761393 + y * 668265263 + seed * 1274126177) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFF) / 255


def wood(color, seed):
    """横向木板：每 4 行一条板缝，木纹成段。"""
    def f(x, y):
        k = 0.93 + 0.14 * grain(x // 3, y, seed)
        if y % 4 == 3:
            k *= 0.76
        return mix(color, k)
    return f


def metal(color, seed):
    """黄铜：细微的明暗。"""
    return lambda x, y: mix(color, 0.94 + 0.12 * grain(x, y, seed))


def speckle(color, seed, depth=0.12):
    return lambda x, y: mix(color, 1 - depth / 2 + depth * grain(x, y, seed))


def paint(img, x0, y0, w, h, f):
    px = img.load()
    for y in range(h):
        for x in range(w):
            c = f(x, y)
            if c is not None:
                px[x0 + x, y0 + y] = c


def tile(f):
    img = Image.new("RGBA", (16, 16))
    paint(img, 0, 0, 16, 16, f)
    return img


def lamp(x, y):
    """物品模型里的轮毂和灯：左上角 2×2 是灭着的灯，其余是轮毂的颜色。"""
    return (LAMP_OFF if x < 2 and y < 2 else HUB_COLOR) + (255,)


# 一页谱 10×10：两行谱，每行两条线（五线放不下），音符是小墨点。每种一组 (x, y)
PAGES = [
    [(1, 2), (3, 1), (5, 2), (7, 3), (2, 7), (4, 6), (7, 7)],
    [(1, 3), (2, 2), (4, 1), (7, 2), (1, 6), (4, 7), (6, 8), (8, 7)],
    [(2, 1), (4, 2), (6, 1), (8, 3), (1, 8), (3, 7), (6, 6)],
    [(1, 1), (3, 3), (6, 2), (8, 1), (2, 6), (5, 7), (8, 6)],
    [(2, 3), (4, 3), (5, 1), (8, 2), (1, 7), (3, 8), (5, 6), (7, 8)],
    [(1, 2), (4, 3), (6, 3), (7, 1), (2, 8), (5, 8), (8, 7)],
]


def page(kind):
    notes = set(PAGES[kind])

    def f(x, y):
        if (x, y) in notes:
            return INK + (255,)
        if 1 <= x <= 8 and y in (1, 3, 6, 8):
            return STAFF + (255,)
        return mix(PAPER, 0.98 + 0.03 * grain(x, y, 20 + kind))
    return f


NOTE = ["...#..",
        "...##.",
        "...#.#",
        "...#..",
        ".###..",
        "####..",
        ".##..."]


def stage_sheet():
    """会动的部分用的贴图（64×32），分区与 StageModel 的 TEX_* 一致。"""
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    paint(img, 0, 0, 16, 16, metal(BRASS, 4))
    paint(img, 16, 0, 16, 16, metal(BRASS_LIT, 5))
    paint(img, 32, 0, 16, 16, wood(OAK, 3))
    paint(img, 48, 0, 8, 16, speckle(PAPER, 7, 0.06))
    paint(img, 57, 1, 6, 7, lambda x, y: (255, 255, 255, 255) if NOTE[y][x] == "#" else None)
    paint(img, 58, 10, 4, 4, lambda x, y: (255, 255, 255, 255))  # 纯白：灯和轮毂按颜色画（TEX_PLAIN）
    for k in range(len(PAGES)):
        paint(img, k * 10, 16, 10, 10, page(k))
    return img


# ======================= 模型 =======================
# 坐标与 StageModel 相同：x 向右、z 朝着放置的人。写进 JSON 时绕中心转 180°（y=0 对应 facing=south，正面在北）。

STEPS = [(3.0, 11.6, 15.4), (5.5, 7.8, 11.6), (8.0, 4.0, 7.8)]  # 台面高、z 起、z 止（从前到后）
BAR_Z = [12.0, 8.2, 4.4]
BAR_X, BAR_PITCH, BAR_W, BAR_D, PAD, BAR_H = 1.85, 2.6, 1.9, 3.1, 0.25, 0.95
STAND_Y, STAND_Z, BOARD_W, BOARD_H = 9.8, 2.2, 5.4, 6.0
# 齿轮：贴在右侧板上，轴朝右。半径、轮盘半边长、齿宽的一半、轮毂和灯的半边长
GEAR_X, GEAR_Y, GEAR_Z = 15.02, 4.5, 5.2
GEAR_R, GEAR_BODY, TOOTH_W, GEAR_HUB, GEAR_LAMP = 2.35, 1.3, 0.45, 0.8, 0.5

OPPOSITE = {"north": "south", "south": "north", "east": "west", "west": "east", "up": "up", "down": "down"}


def r2(v):
    return round(v, 3)


def element(a, b, tex, faces=None, uv=None, cull=None, rotation=None):
    """长方体：a、b 是上面坐标系里的两个角。faces 可以给单独某面（south = 朝着人）换贴图。"""
    x0, x1 = r2(16 - b[0]), r2(16 - a[0])
    z0, z1 = r2(16 - b[2]), r2(16 - a[2])
    e = {"from": [x0, r2(a[1]), z0], "to": [x1, r2(b[1]), z1], "faces": {}}
    if rotation:
        e["rotation"] = rotation
    for side in ("south", "north", "east", "west", "up", "down"):
        f = {"texture": "#" + (faces or {}).get(side, tex)}
        if uv and side in uv:
            f["uv"] = uv[side]
        if cull and side in cull:
            f["cullface"] = OPPOSITE[side]
        e["faces"][OPPOSITE[side]] = f
    return e


def fixed_parts():
    out = [element((0, 0, 0), (16, 1.5, 16), "dark", cull=("down", "north", "south", "east", "west"))]
    for (h, z0, z1), bz in zip(STEPS, BAR_Z):
        out.append(element((1, 1.5, z0), (15, h - 0.5, z1), "wood"))
        out.append(element((0.5, h - 0.5, z0), (15.5, h, z1 + 0.25), "dark"))
        out.append(element((1.5, h, bz + 0.5), (14.5, h + PAD, bz + 2.6), "felt"))
    # 放谱子的台子：比谱架宽、比最上面一级高
    out.append(element((1, 1.5, 0.4), (15, STAND_Y - 0.5, 4.0), "wood"))
    out.append(element((0.5, STAND_Y - 0.5, 0.15), (15.5, STAND_Y, 4.25), "dark"))
    return out


def moving_parts():
    """物品模型里音条、谱架、谱子、齿轮的静止样子（转过的角度只能取 22.5° 的倍数）。"""
    out = []
    for (h, _, _), bz in zip(STEPS, BAR_Z):
        for i in range(5):
            x = BAR_X + BAR_PITCH * i
            out.append(element((x, h + PAD, bz), (x + BAR_W, h + PAD + BAR_H, bz + BAR_D), "brass"))
    rot = {"origin": [8, STAND_Y, r2(16 - STAND_Z)], "axis": "x", "angle": 22.5}
    y, z = STAND_Y, STAND_Z
    out.append(element((8 - BOARD_W, y, z - 0.5), (8 + BOARD_W, y + BOARD_H, z), "oak", rotation=rot))
    out.append(element((8 - BOARD_W, y, z), (8 + BOARD_W, y + 0.65, z + 1.1), "brass", rotation=rot))
    plain = {s: [0, 0, 1, 1] for s in ("north", "east", "west", "up", "down")}
    for x0, x1, tex in ((3.0, 7.95, "page_l"), (8.05, 13.0, "page_r")):
        out.append(element((x0, y + 0.7, z), (x1, y + 5.65, z + 0.3), tex, rotation=rot,
                           uv={**plain, "south": [0, 0, 10, 10]}))
    # 齿轮：四根穿过轴心的条 = 八个齿，两个错开 45° 的方块 = 轮盘，中间是轮毂和灭着的灯
    y, z = GEAR_Y, GEAR_Z
    turn = {"origin": [8, y, r2(16 - z)], "axis": "x", "angle": 45}
    for rot in (None, turn):
        out.append(element((GEAR_X, y - TOOTH_W, z - GEAR_R), (GEAR_X + 0.56, y + TOOTH_W, z + GEAR_R), "brass",
                           rotation=rot))
        out.append(element((GEAR_X, y - GEAR_R, z - TOOTH_W), (GEAR_X + 0.56, y + GEAR_R, z + TOOTH_W), "brass",
                           rotation=rot))
    body = (GEAR_X, y - GEAR_BODY, z - GEAR_BODY)
    out.append(element(body, (GEAR_X + 0.6, y + GEAR_BODY, z + GEAR_BODY), "brass"))
    out.append(element(body, (GEAR_X + 0.58, y + GEAR_BODY, z + GEAR_BODY), "brass", rotation=turn))
    hub = {s: [4, 4, 6, 6] for s in ("south", "north", "east", "west", "up", "down")}
    out.append(element((GEAR_X + 0.5, y - GEAR_HUB, z - GEAR_HUB), (GEAR_X + 0.8, y + GEAR_HUB, z + GEAR_HUB), "lamp",
                       uv=hub))
    out.append(element((GEAR_X + 0.7, y - GEAR_LAMP, z - GEAR_LAMP), (GEAR_X + 0.92, y + GEAR_LAMP, z + GEAR_LAMP),
                       "lamp", uv={**hub, "east": [0, 0, 1, 1]}))
    return out


def textures():
    b = "fifteen_key_ensemble:block/music_box_"
    return {"particle": b + "wood", "wood": b + "wood", "dark": b + "dark", "felt": b + "felt"}


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(obj, ensure_ascii=False, indent=2) + "\n")
    print("wrote", path)


def write_models():
    write_json(os.path.join(ASSETS, "models", "block", "music_box.json"),
               {"parent": "minecraft:block/block", "textures": textures(), "elements": fixed_parts()})
    b = "fifteen_key_ensemble:block/music_box_"
    write_json(os.path.join(ASSETS, "models", "item", "music_box.json"),
               {"parent": "minecraft:block/block",
                "textures": {**textures(), "brass": b + "brass", "oak": b + "oak", "page_l": b + "page_l",
                             "page_r": b + "page_r", "lamp": b + "lamp"},
                "elements": fixed_parts() + moving_parts()})
    # powering、playing 都不影响方块模型（齿轮、灯、音条和谱子每帧画），不写进键里 = 各种值都匹配
    variants = {}
    for facing, y in {"south": 0, "west": 90, "north": 180, "east": 270}.items():
        v = {"model": "fifteen_key_ensemble:block/music_box"}
        if y:
            v["y"] = y
        variants[f"facing={facing}"] = v
    write_json(os.path.join(ASSETS, "blockstates", "music_box.json"), {"variants": variants})


def main():
    block = {
        "wood": wood(WALNUT, 1), "dark": wood(DARK, 2), "oak": wood(OAK, 3), "brass": metal(BRASS, 4),
        "felt": speckle(FELT, 9), "lamp": lamp,
        "page_l": page(0), "page_r": page(1),
    }
    # 一页只有 10×10，贴图其余部分留纸色
    for k in ("page_l", "page_r"):
        f = block[k]
        block[k] = lambda x, y, f=f: f(x, y) if x < 10 and y < 10 else PAPER + (255,)
    for name, f in block.items():
        path = os.path.join(ASSETS, "textures", "block", "music_box_" + name + ".png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        tile(f).save(path)
        print("wrote", path)
    path = os.path.join(ASSETS, "textures", "entity", "music_box_stage.png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    stage_sheet().save(path)
    print("wrote", path)
    write_models()


if __name__ == "__main__":
    main()
