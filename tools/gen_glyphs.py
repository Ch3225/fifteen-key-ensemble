#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 SMuFL 字体 (Bravura) 里指定的字形栅格化成一张纹理图集 + 生成 Java 度量文件。

只依赖 Pillow；所有度量（包围盒、锚点、advance）都来自 Bravura.json 元数据。
用法:
  python gen_glyphs.py --font Bravura.otf --metadata Bravura.json \
      --out-png glyphs.png --out-java GlyphAtlas.java [--staff-space 32]
"""
import argparse
import json
import math
import sys

from PIL import Image, ImageDraw, ImageFont

# (SMuFL 名, 码点)；顺序即枚举顺序，保证输出确定
GLYPHS = [
    ("gClef", 0xE050), ("fClef", 0xE062), ("brace", 0xE000),
    *[("timeSig%d" % i, 0xE080 + i) for i in range(10)],
    ("noteheadWhole", 0xE0A2), ("noteheadHalf", 0xE0A3), ("noteheadBlack", 0xE0A4),
    ("flag8thUp", 0xE240), ("flag8thDown", 0xE241),
    ("flag16thUp", 0xE242), ("flag16thDown", 0xE243),
    ("flag32ndUp", 0xE244), ("flag32ndDown", 0xE245),
    ("flag64thUp", 0xE246), ("flag64thDown", 0xE247),
    ("restWhole", 0xE4E3), ("restHalf", 0xE4E4), ("restQuarter", 0xE4E5),
    ("rest8th", 0xE4E6), ("rest16th", 0xE4E7), ("rest32nd", 0xE4E8), ("rest64th", 0xE4E9),
    ("accidentalFlat", 0xE260), ("accidentalNatural", 0xE261), ("accidentalSharp", 0xE262),
    ("accidentalDoubleSharp", 0xE263), ("accidentalDoubleFlat", 0xE264),
    ("augmentationDot", 0xE1E7),
    *[("tuplet%d" % i, 0xE880 + i) for i in range(10)],
    ("noteWhole", 0xE1D2), ("noteHalfUp", 0xE1D3), ("noteQuarterUp", 0xE1D5),
    ("note8thUp", 0xE1D7), ("note16thUp", 0xE1D9), ("note32ndUp", 0xE1DB),
]

PAD = 2      # 图集中相邻字形矩形之间的间距（像素）
MARGIN = 1   # 紧贴墨迹裁剪后外多留的像素（给抗锯齿/双线性采样边缘）
SLACK = 6    # 先按元数据包围盒外扩的像素，保证元数据偏小时也不被截断


def enum_name(smufl):
    """camelCase -> UPPER_SNAKE，数字与字母之间也断开：timeSig0 -> TIME_SIG_0。"""
    out = []
    for i, ch in enumerate(smufl):
        if i > 0:
            prev = smufl[i - 1]
            if (ch.isupper() and not prev.isupper()) or (ch.isdigit() and not prev.isdigit()):
                out.append("_")
        out.append(ch.upper())
    return "".join(out)


def anchors_for(name, meta):
    """返回 (stemUpSE, stemDownNW, 附着点)。附着点：旗帜用 stemUpNW / stemDownSW。"""
    a = meta["glyphsWithAnchors"].get(name, {})
    up = a.get("stemUpSE", [0.0, 0.0])
    down = a.get("stemDownNW", [0.0, 0.0])
    att = a.get("stemUpNW") or a.get("stemDownSW") or [0.0, 0.0]
    return up, down, att


def render(font, cp, px_per_sp, bb):
    """渲染单个字形：返回 (RGBA 图, 原点在图中距左边的像素, 原点距图底边的像素)。"""
    (l, b), (r, t) = bb["bBoxSW"], bb["bBoxNE"]
    x0 = math.floor(l * px_per_sp) - SLACK
    x1 = math.ceil(r * px_per_sp) + SLACK
    y0 = math.floor(b * px_per_sp) - SLACK   # 底（y 向上）
    y1 = math.ceil(t * px_per_sp) + SLACK    # 顶
    w, h = x1 - x0, y1 - y0
    mask = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(mask)
    ox, oy_top = -x0, y1  # 原点在图中的位置（y 向下，距顶）
    d.text((ox, oy_top), chr(cp), font=font, fill=255, anchor="ls")
    ink = mask.getbbox()
    if ink is None:
        return None, 0, 0
    # 紧贴墨迹裁剪，四周只留 MARGIN 像素
    cx0, cy0 = max(ink[0] - MARGIN, 0), max(ink[1] - MARGIN, 0)
    cx1, cy1 = min(ink[2] + MARGIN, w), min(ink[3] + MARGIN, h)
    mask = mask.crop((cx0, cy0, cx1, cy1))
    img = Image.new("RGBA", mask.size, (255, 255, 255, 0))
    img.putalpha(mask)
    return img, ox - cx0, (cy1 - cy0) - (oy_top - cy0)  # 原点距底边


def pack(sizes):
    """货架式装箱（四周及相邻间距均为 PAD），选 max(W,H) 最小、其次面积最小的 2 的幂图集。"""
    order = sorted(range(len(sizes)), key=lambda i: (-sizes[i][1], -sizes[i][0], i))
    best = None
    for W in (128, 256, 512, 1024, 2048, 4096):
        pos = [None] * len(sizes)
        x = y = PAD
        shelf = 0
        ok = True
        for i in order:
            w, h = sizes[i]
            if w + 2 * PAD > W:
                ok = False
                break
            if x + w + PAD > W:
                x, y, shelf = PAD, y + shelf + PAD, 0
            pos[i] = (x, y)
            x += w + PAD
            shelf = max(shelf, h)
        if not ok:
            continue
        need = y + shelf + PAD
        H = 1
        while H < need:
            H *= 2
        key = (max(W, H), W * H)
        if best is None or key < best[0]:
            best = (key, W, H, pos)
    if best is None:
        sys.exit("装箱失败：字形太大")
    return best[1], best[2], best[3]


def f(v):
    return repr(round(float(v), 4)) + "f"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--font", required=True)
    ap.add_argument("--metadata", required=True)
    ap.add_argument("--out-png", required=True)
    ap.add_argument("--out-java", required=True)
    ap.add_argument("--staff-space", type=int, default=32)
    ap.add_argument("--texture-path", default="textures/gui/score/glyphs.png")
    ap.add_argument("--package", default="io.github.ch3225.fifteenkey.core.engrave")
    args = ap.parse_args()
    sp = args.staff_space

    with open(args.metadata, encoding="utf-8") as fh:
        meta = json.load(fh)
    font = ImageFont.truetype(args.font, size=4 * sp, layout_engine=ImageFont.Layout.BASIC)

    items = []
    for name, cp in GLYPHS:
        bb = meta["glyphBBoxes"].get(name)
        if bb is None:
            sys.exit("元数据里没有字形 %s" % name)
        img, ox, oy = render(font, cp, sp, bb)
        if img is None:
            sys.exit("字体里缺少码点 U+%04X (%s)：渲染为空" % (cp, name))
        ink = img.getchannel("A").point(lambda v: 255 if v > 40 else 0).getbbox()
        # 校验：墨迹范围应与元数据包围盒基本一致（容差 2.5px）
        l, t = ink[0] - ox, (img.height - oy) - ink[1]
        r, btm = ink[2] - ox, (img.height - oy) - ink[3]
        want = (bb["bBoxSW"][0] * sp, bb["bBoxNE"][1] * sp, bb["bBoxNE"][0] * sp, bb["bBoxSW"][1] * sp)
        if max(abs(l - want[0]), abs(t - want[1]), abs(r - want[2]), abs(btm - want[3])) > 2.5:
            print("警告: %s 墨迹与元数据包围盒偏差较大 %s vs %s" % (name, (l, t, r, btm), want), file=sys.stderr)
        items.append((name, cp, bb, img, ox, oy))

    W, H, pos = pack([(it[3].width, it[3].height) for it in items])
    atlas = Image.new("RGBA", (W, H), (255, 255, 255, 0))
    for it, (px, py) in zip(items, pos):
        atlas.paste(it[3], (px, py))
    atlas.save(args.out_png, optimize=True)

    lines = []
    for idx, (it, (px, py)) in enumerate(zip(items, pos)):
        name, cp, bb, img, ox, oy = it
        up, down, att = anchors_for(name, meta)
        adv = meta["glyphAdvanceWidths"].get(name, bb["bBoxNE"][0])
        end = ";" if idx == len(items) - 1 else ","
        lines.append(
            "        %s(\"%s\", 0x%04X, %d, %d, %d, %d, %d, %d,\n"
            "                %s, %s, %s, %s, %s,\n"
            "                %s, %s, %s, %s, %s, %s)%s"
            % (enum_name(name), name, cp, px, py, img.width, img.height, ox, oy,
               f(bb["bBoxSW"][0]), f(bb["bBoxSW"][1]), f(bb["bBoxNE"][0]), f(bb["bBoxNE"][1]), f(adv),
               f(up[0]), f(up[1]), f(down[0]), f(down[1]), f(att[0]), f(att[1]), end))

    java = JAVA_TEMPLATE.replace("@PACKAGE@", args.package).replace("@W@", str(W)).replace("@H@", str(H)) \
        .replace("@SP@", str(sp)).replace("@PATH@", args.texture_path).replace("@ENTRIES@", "\n".join(lines))
    with open(args.out_java, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(java)
    print("atlas %dx%d, %d glyphs" % (W, H, len(items)))


JAVA_TEMPLATE = '''// 本文件由 tools/gen_glyphs.py 自动生成，请勿手改。
// Generated by gen_glyphs.py - DO NOT EDIT.
// 字形来自 Bravura (SMuFL 参考字体)，SIL Open Font License 1.1，
// Copyright (c) Steinberg Media Technologies GmbH. https://github.com/steinbergmedia/bravura
package @PACKAGE@;

/** 乐谱字形图集的度量。坐标约定：SMuFL 坐标，x 向右、y 向上，单位 staff space（谱线间距）。 */
public final class GlyphAtlas {
    private GlyphAtlas() {}

    /** 图集宽度（像素）。 */
    public static final int ATLAS_WIDTH = @W@;
    /** 图集高度（像素）。 */
    public static final int ATLAS_HEIGHT = @H@;
    /** 图集中 1 个 staff space 占的像素数（1 em = 4 staff space）。 */
    public static final int PIXELS_PER_STAFF_SPACE = @SP@;
    /** 相对于 assets/fifteen_key_ensemble/ 的贴图路径。 */
    public static final String TEXTURE_PATH = "@PATH@";

    public enum Glyph {
@ENTRIES@

        private final String smuflName;
        private final int codepoint;
        private final int atlasX, atlasY, atlasW, atlasH;
        private final int originX, originYFromBottom;
        private final float left, bottom, right, top, advance;
        private final float stemUpSEx, stemUpSEy, stemDownNWx, stemDownNWy, attachX, attachY;

        Glyph(String smuflName, int codepoint, int atlasX, int atlasY, int atlasW, int atlasH,
              int originX, int originYFromBottom,
              float left, float bottom, float right, float top, float advance,
              float stemUpSEx, float stemUpSEy, float stemDownNWx, float stemDownNWy,
              float attachX, float attachY) {
            this.smuflName = smuflName;
            this.codepoint = codepoint;
            this.atlasX = atlasX;
            this.atlasY = atlasY;
            this.atlasW = atlasW;
            this.atlasH = atlasH;
            this.originX = originX;
            this.originYFromBottom = originYFromBottom;
            this.left = left;
            this.bottom = bottom;
            this.right = right;
            this.top = top;
            this.advance = advance;
            this.stemUpSEx = stemUpSEx;
            this.stemUpSEy = stemUpSEy;
            this.stemDownNWx = stemDownNWx;
            this.stemDownNWy = stemDownNWy;
            this.attachX = attachX;
            this.attachY = attachY;
        }

        /** SMuFL 规范名，如 "noteheadBlack"。 */
        public String smuflName() { return smuflName; }
        /** SMuFL 码点。 */
        public int codepoint() { return codepoint; }
        /** 图集矩形（像素，y 向下，原点在图集左上）。 */
        public int atlasX() { return atlasX; }
        public int atlasY() { return atlasY; }
        public int atlasW() { return atlasW; }
        public int atlasH() { return atlasH; }
        /** 字形原点在矩形内距左边的像素数。 */
        public int originX() { return originX; }
        /** 字形原点在矩形内距底边的像素数（y 向上）；距顶边 = atlasH - originY。 */
        public int originY() { return originYFromBottom; }
        /** 包围盒（staff space，相对原点，y 向上）。 */
        public float left() { return left; }
        public float bottom() { return bottom; }
        public float right() { return right; }
        public float top() { return top; }
        /** 前进宽度（staff space）。 */
        public float advance() { return advance; }
        /** 符头：向上符干的右下附着点 stemUpSE（其它字形为 0）。 */
        public float stemUpSEx() { return stemUpSEx; }
        public float stemUpSEy() { return stemUpSEy; }
        /** 符头：向下符干的左上附着点 stemDownNW（其它字形为 0）。 */
        public float stemDownNWx() { return stemDownNWx; }
        public float stemDownNWy() { return stemDownNWy; }
        /** 旗帜：与符干末端对齐的锚点（向上旗用 stemUpNW，向下旗用 stemDownSW；其它为 0）。 */
        public float attachX() { return attachX; }
        public float attachY() { return attachY; }
    }
}
'''

if __name__ == "__main__":
    main()
