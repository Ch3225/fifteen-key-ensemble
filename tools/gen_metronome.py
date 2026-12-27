"""生成合奏节拍器的贴图（16×16 像素画，逐像素绘制，不做抗锯齿，不用随机数）和模型。

造型：一座木制的金字塔形机械节拍器：深色底座（上沿一道黄铜），往上收窄的三层塔身 + 顶帽，正面是一条浅色刻度板，
前面挂着钢制摆杆和黄铜摆锤（摆杆的转轴在下方）。运行中：摆杆偏向一侧（模型元素旋转 22.5°），刻度板顶上的指示灯亮红。
改造型/配色只改这个脚本，然后重新运行：
    python tools/gen_metronome.py
输出到 common/src/main/resources/assets/fifteen_key_ensemble/textures/block/（metronome_*.png），
同时写方块模型 models/block/metronome{,_running}.json、方块状态 blockstates/metronome.json、物品模型 models/item/metronome.json。
"""
import json
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "common", "src", "main", "resources", "assets", "fifteen_key_ensemble", "textures", "block")
ASSETS = os.path.dirname(os.path.dirname(OUT))

# 木头（与合奏音乐盒同一套胡桃木色）
EDGE = (58, 36, 22, 255)
WOOD = (122, 78, 46, 255)
WOOD_LIGHT = (140, 92, 56, 255)
WOOD_DARK = (100, 63, 37, 255)
BASE = (84, 52, 31, 255)
BASE_DARK = (66, 41, 24, 255)
# 刻度板
PANEL = (232, 214, 168, 255)
PANEL_SHADE = (205, 184, 136, 255)
MARK = (60, 40, 30, 255)
LAMP_OFF = (96, 40, 34, 255)
LAMP_ON = (255, 60, 40, 255)
LAMP_HI = (255, 170, 140, 255)
# 金属
BRASS = (214, 170, 72, 255)
BRASS_LIGHT = (246, 214, 120, 255)
BRASS_DARK = (150, 110, 40, 255)
STEEL = (190, 196, 204, 255)
STEEL_LIGHT = (230, 234, 240, 255)
STEEL_DARK = (118, 124, 134, 255)


def new():
    return Image.new("RGBA", (16, 16), (0, 0, 0, 0))


def wood(px):
    """竖向木纹（塔身是竖着的木板）。"""
    for y in range(16):
        for x in range(16):
            k = (y + 7 * x) % 13
            c = WOOD
            if x % 4 == 1 and k < 4:
                c = WOOD_DARK
            elif x % 4 == 3 and 5 <= k < 8:
                c = WOOD_LIGHT
            px[x, y] = c


def side():
    img = new()
    wood(img.load())
    return img


def front(running):
    """正面：木板中间一条浅色刻度板（u 6..9），左边一排刻度线；顶上一个指示灯，运行中亮红。

    塔身各层的北面用自动 UV（按元素位置取贴图），所以这张图上 x 对应模型的 x、y 对应 16 − 高度：
    刻度板从底座上沿（高 2）一直到顶帽（高 15），各层接得上。
    """
    img = side()
    px = img.load()
    for y in range(1, 14):
        for x in range(6, 10):
            px[x, y] = PANEL
        px[9, y] = PANEL_SHADE
    for y in range(4, 14, 2):  # 刻度线：长短交替
        px[6, y] = MARK
        if y % 4 == 0:
            px[7, y] = MARK
    # 指示灯（在顶帽的正面，高 13..15 → y 1..3）
    lamp = LAMP_ON if running else LAMP_OFF
    px[7, 2] = lamp
    px[8, 2] = lamp
    if running:
        px[7, 2] = LAMP_HI
    return img


def base():
    """底座：深色木头，上沿一道黄铜包边，下沿深色。"""
    img = new()
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = BASE if (x + 3 * y) % 7 else BASE_DARK
    for x in range(16):
        px[x, 0] = BRASS_LIGHT
        px[x, 1] = BRASS
        px[x, 15] = EDGE
    return img


def metal():
    """摆杆和摆锤共用：上半钢（摆杆，取 u 7..8），下半黄铜（摆锤）。"""
    img = new()
    px = img.load()
    for y in range(8):
        for x in range(16):
            px[x, y] = STEEL_LIGHT if x % 4 == 0 else (STEEL if x % 4 != 3 else STEEL_DARK)
    for y in range(8, 16):
        for x in range(16):
            c = BRASS
            if y == 8:
                c = BRASS_LIGHT
            elif y == 15 or x % 5 == 4:
                c = BRASS_DARK
            px[x, y] = c
    return img


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(obj, ensure_ascii=False, indent=2) + "\n")
    print("wrote", path)


def box(frm, to, tex, faces=("north", "south", "east", "west", "up", "down"), north=None, rotation=None, uvs=None):
    """一个元素；北面（正面）可以换贴图；不写 uv 时按元素位置自动取。"""
    f = {}
    for face in faces:
        d = {"texture": north if (face == "north" and north) else tex}
        if uvs and face in uvs:
            d["uv"] = uvs[face]
        f[face] = d
    e = {"from": frm, "to": to, "faces": f}
    if rotation:
        e["rotation"] = rotation
    return e


def model(running):
    """模型正面在北面（facing=south 时 y=0，与合奏音乐盒相同，方块状态按 facing 旋转）。"""
    front_tex = "#front"
    body = [
        box([2, 0, 3], [14, 2, 13], "#base"),
        box([3, 2, 4], [13, 6, 12], "#wood", north=front_tex),
        box([4, 6, 4.5], [12, 10, 11.5], "#wood", north=front_tex),
        box([5, 10, 5], [11, 13, 11], "#wood", north=front_tex),
        box([6, 13, 5.5], [10, 15, 10.5], "#wood", north=front_tex),
    ]
    rot = {"origin": [8, 3, 3.6], "axis": "z", "angle": 22.5 if running else 0}
    rod_uv = {"north": [7, 0, 8, 7], "south": [7, 0, 8, 7], "east": [7, 0, 8, 7], "west": [7, 0, 8, 7],
              "up": [7, 0, 8, 1], "down": [7, 0, 8, 1]}
    weight_uv = {"north": [2, 9, 6, 12], "south": [2, 9, 6, 12], "east": [2, 9, 3, 12], "west": [2, 9, 3, 12],
                 "up": [2, 9, 6, 10], "down": [2, 9, 6, 10]}
    pendulum = [
        box([7.5, 3, 3.4], [8.5, 14, 3.8], "#metal", rotation=dict(rot), uvs=rod_uv),
        box([7, 9, 3.1], [9, 10.5, 3.9], "#metal", rotation=dict(rot), uvs=weight_uv),
    ]
    return {
        "parent": "minecraft:block/block",
        "textures": {
            "particle": "fifteen_key_ensemble:block/metronome_side",
            "wood": "fifteen_key_ensemble:block/metronome_side",
            "front": "fifteen_key_ensemble:block/metronome_front" + ("_running" if running else ""),
            "base": "fifteen_key_ensemble:block/metronome_base",
            "metal": "fifteen_key_ensemble:block/metronome_metal",
        },
        "elements": body + pendulum,
    }


def main():
    os.makedirs(OUT, exist_ok=True)
    out = {
        "metronome_side": side(),
        "metronome_front": front(False),
        "metronome_front_running": front(True),
        "metronome_base": base(),
        "metronome_metal": metal(),
    }
    for name, img in out.items():
        path = os.path.join(OUT, name + ".png")
        img.save(path)
        print("wrote", path)
    write_json(os.path.join(ASSETS, "models", "block", "metronome.json"), model(False))
    write_json(os.path.join(ASSETS, "models", "block", "metronome_running.json"), model(True))
    rotations = {"south": 0, "west": 90, "north": 180, "east": 270}
    variants = {}
    for facing, y in rotations.items():
        for running in ("false", "true"):
            v = {"model": "fifteen_key_ensemble:block/metronome" + ("_running" if running == "true" else "")}
            if y:
                v["y"] = y
            variants[f"facing={facing},running={running}"] = v
    write_json(os.path.join(ASSETS, "blockstates", "metronome.json"), {"variants": variants})
    write_json(os.path.join(ASSETS, "models", "item", "metronome.json"), {"parent": "fifteen_key_ensemble:block/metronome"})


if __name__ == "__main__":
    main()
