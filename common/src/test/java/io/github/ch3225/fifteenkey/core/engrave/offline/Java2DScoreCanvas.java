package io.github.ch3225.fifteenkey.core.engrave.offline;

import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 离线实现：把 ScoreCanvas 画进 BufferedImage，用于不启动 Minecraft 就预览/调试排版。
 * guiScale = 每个 GUI 像素对应的图像像素数（Graphics2D 整体按它缩放，所以所有坐标都是 GUI 坐标）。
 */
public class Java2DScoreCanvas implements ScoreCanvas {
    /**
     * 候选字体（英文名与本地化名都列：{@code getAvailableFontFamilyNames()} 按系统语言返回本地化名，
     * 只按英文名比对会在中文/日文环境下漏掉已装的字体）。只用能真正显示 {@link #CJK_PROBE} 的。
     */
    private static final String[] CJK_FONTS = {
            "Microsoft YaHei", "微软雅黑", "Microsoft YaHei UI", "SimSun", "宋体", "NSimSun", "新宋体",
            "SimHei", "黑体", "DengXian", "等线", "Noto Sans SC", "Noto Sans CJK SC", "Source Han Sans SC", "思源黑体",
            "PingFang SC", "WenQuanYi Micro Hei", "文泉驿微米黑", "Yu Gothic", "游ゴシック", "Meiryo", "メイリオ",
            "Noto Sans CJK JP"};
    /** 简体中文探测串（含日文字体里没有的简体字）。 */
    private static final String CJK_PROBE = "简体中文声部乐谱调号拍号速度";
    /** 主字体缺字（♯ ♭ ♮ 等）时优先试的后备字体，相当于游戏里的 unifont 后备字形。 */
    private static final String[] FALLBACK_FONTS = {"Segoe UI Symbol", "Segoe UI", "Arial Unicode MS", "DejaVu Sans",
            "Noto Sans Symbols"};
    private static final java.util.Set<String> LOGICAL_FONTS = java.util.Set.of(
            Font.DIALOG, Font.DIALOG_INPUT, Font.SERIF, Font.SANS_SERIF, Font.MONOSPACED);
    private static Font baseFont;
    private static final Map<Integer, Font> FALLBACK_BY_CP = new java.util.concurrent.ConcurrentHashMap<>();
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private final BufferedImage image;
    private final Graphics2D g;
    private final int guiScale;
    private final Path assetsRoot;
    private final BufferedImage atlas;
    private final Map<Integer, BufferedImage> tintedAtlas = new HashMap<>();
    private final Map<String, BufferedImage> textures = new HashMap<>();
    private final Map<String, String> lang = new HashMap<>();
    private final Deque<Shape> clipStack = new ArrayDeque<>();
    private final Font font;
    private float textStretch = 1f;

    /**
     * @param guiWidth  GUI 宽（GUI 像素）
     * @param guiHeight GUI 高
     * @param guiScale  GUI 缩放（例如 3）
     * @param atlasPng  字形图集 PNG 的路径
     * @param assetsRoot texture(...) 的资源根目录（相当于 assets/fifteen_key_ensemble/），可为 null
     */
    public Java2DScoreCanvas(int guiWidth, int guiHeight, int guiScale, Path atlasPng, Path assetsRoot) {
        this.guiScale = guiScale;
        this.assetsRoot = assetsRoot;
        try {
            this.atlas = ImageIO.read(atlasPng.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("读取字形图集失败: " + atlasPng, e);
        }
        if (atlas == null || atlas.getWidth() != GlyphAtlas.ATLAS_WIDTH || atlas.getHeight() != GlyphAtlas.ATLAS_HEIGHT) {
            throw new IllegalArgumentException("字形图集尺寸与 GlyphAtlas 不一致，请用同一次生成的 png 与 java");
        }
        this.image = new BufferedImage(guiWidth * guiScale, guiHeight * guiScale, BufferedImage.TYPE_INT_ARGB);
        this.g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.scale(guiScale, guiScale);
        this.font = pickFont();
    }

    /** 第一个已安装、能显示简体中文探测串的字体：先按候选名（英文/本地化名），再扫描全部已装字体；都不行用 Dialog。 */
    private static synchronized Font pickFont() {
        if (baseFont != null) return baseFont;
        Font found = null;
        for (String name : CJK_FONTS) {
            Font f = installed(name);
            if (f != null && f.canDisplayUpTo(CJK_PROBE) == -1) {
                found = f;
                break;
            }
        }
        if (found == null) {
            for (String name : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
                Font f = installed(name);
                if (f != null && f.canDisplayUpTo(CJK_PROBE) == -1) {
                    found = f;
                    break;
                }
            }
        }
        baseFont = found != null ? found : new Font(Font.DIALOG, Font.PLAIN, 8);
        return baseFont;
    }

    /** 名为 name 的已装（物理）字体；没装时 Java 会退成逻辑字体 Dialog，此时返回 null。 */
    private static Font installed(String name) {
        if (LOGICAL_FONTS.contains(name)) return null;
        Font f = new Font(name, Font.PLAIN, 8);
        return LOGICAL_FONTS.contains(f.getFamily(java.util.Locale.ROOT)) ? null : f;
    }

    /** 画/量一个字符用的字体：主字体能显示就用主字体，否则找一个能显示的后备字体（找不到仍用主字体）。 */
    private Font fontFor(int cp) {
        if (font.canDisplay(cp)) return font;
        return FALLBACK_BY_CP.computeIfAbsent(cp, k -> {
            for (String name : FALLBACK_FONTS) {
                Font f = installed(name);
                if (f != null && f.canDisplay(k)) return f;
            }
            for (String name : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
                Font f = installed(name);
                if (f != null && f.canDisplay(k)) return f;
            }
            return font;
        });
    }

    /**
     * 文字横向拉伸系数（默认 1）：大于 1 时文字真的画宽、{@link #textWidth} 也按同样倍数返回，
     * 用来验证界面布局只依赖 textWidth。
     */
    public void setTextStretch(float stretch) {
        this.textStretch = stretch > 0 ? stretch : 1f;
    }

    /** 可选：读取简单的 lang JSON（扁平的 "key": "value"）供 translate 使用。 */
    public void loadLang(Path langJson) throws IOException {
        String s = new String(Files.readAllBytes(langJson), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(s);
        while (m.find()) {
            lang.put(unescape(m.group(1)), unescape(m.group(2)));
        }
    }

    private static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\");
    }

    public BufferedImage image() {
        return image;
    }

    public void save(Path png) throws IOException {
        if (png.getParent() != null) {
            Files.createDirectories(png.getParent());
        }
        ImageIO.write(image, "png", png.toFile());
    }

    /** 按 ARGB 给白色图集着色；颜色相同则复用缓存。 */
    private BufferedImage tinted(int argb) {
        return tintedAtlas.computeIfAbsent(argb, c -> {
            BufferedImage out = new BufferedImage(atlas.getWidth(), atlas.getHeight(), BufferedImage.TYPE_INT_ARGB);
            int ca = c >>> 24, rgb = c & 0xFFFFFF;
            for (int y = 0; y < atlas.getHeight(); y++) {
                for (int x = 0; x < atlas.getWidth(); x++) {
                    int a = atlas.getRGB(x, y) >>> 24;
                    out.setRGB(x, y, ((a * ca + 127) / 255) << 24 | rgb);
                }
            }
            return out;
        });
    }

    private static Color color(int argb) {
        return new Color(argb, true);
    }

    @Override
    public void glyph(Glyph glyph, float x, float y, float staffSpace, int argb) {
        float k = staffSpace / GlyphAtlas.PIXELS_PER_STAFF_SPACE;
        BufferedImage sub = tinted(argb).getSubimage(glyph.atlasX(), glyph.atlasY(), glyph.atlasW(), glyph.atlasH());
        // 子图左上角在屏幕上的位置 = 原点 - 原点在子图中的偏移（x 向右，y 向下需翻转）
        float left = x - glyph.originX() * k;
        float top = y - (glyph.atlasH() - glyph.originY()) * k;
        AffineTransform t = new AffineTransform();
        t.translate(left, top);
        t.scale(k, k);
        g.drawImage(sub, t, null);
    }

    @Override
    public void rect(float x, float y, float w, float h, int argb) {
        g.setColor(color(argb));
        g.fill(new Rectangle2D.Float(x, y, w, h));
    }

    @Override
    public void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb) {
        Path2D.Float p = new Path2D.Float();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        p.lineTo(x3, y3);
        p.lineTo(x4, y4);
        p.closePath();
        g.setColor(color(argb));
        g.fill(p);
    }

    @Override
    public void textScaled(String text, float x, float y, float scale, int argb) {
        g.setFont(font);
        g.setColor(color(argb));
        AffineTransform old = g.getTransform();
        g.translate(x, y);
        g.scale(scale * textStretch, scale);
        int ascent = g.getFontMetrics().getAscent();
        // 按字体分段画：主字体缺的字符用后备字体（全部能显示时就是一次 drawString）
        float cx = 0;
        int i = 0;
        while (i < text.length()) {
            Font f = fontFor(text.codePointAt(i));
            int j = i;
            while (j < text.length() && fontFor(text.codePointAt(j)) == f) j += Character.charCount(text.codePointAt(j));
            String run = text.substring(i, j);
            g.setFont(f);
            g.drawString(run, cx, ascent);
            cx += (float) f.getStringBounds(run, FRC).getWidth();
            i = j;
        }
        g.setFont(font);
        g.setTransform(old);
    }

    /** 每个 GUI 像素对应的图像像素数，即构造时的 guiScale。 */
    @Override
    public float pixelScale() {
        return guiScale;
    }

    @Override
    public void pushClip(int x, int y, int w, int h) {
        Shape cur = g.getClip();
        clipStack.push(cur == null ? new Rectangle(-100000, -100000, 200000, 200000) : cur);
        g.clipRect(x, y, w, h);
    }

    @Override
    public void popClip() {
        g.setClip(clipStack.pop());
    }

    @Override
    public void texture(String path, int x, int y, int w, int h, float alpha) {
        BufferedImage img = textures.computeIfAbsent(path, p -> {
            try {
                Path f = assetsRoot == null ? null : assetsRoot.resolve(p);
                return f != null && Files.isRegularFile(f) ? ImageIO.read(f.toFile()) : null;
            } catch (IOException e) {
                return null;
            }
        });
        Composite old = g.getComposite();
        if (img == null) {
            // 缺失贴图：品红色方框
            g.setComposite(AlphaComposite.SrcOver);
            g.setColor(new Color(0xFF00FF));
            g.fill(new Rectangle(x, y, w, h));
            g.setColor(Color.BLACK);
            g.fill(new Rectangle(x, y, w / 2, h / 2));
            g.fill(new Rectangle(x + w / 2, y + h / 2, w - w / 2, h - h / 2));
        } else {
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, alpha))));
            g.drawImage(img, x, y, w, h, null);
        }
        g.setComposite(old);
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {
        g.setColor(color(argb));
        g.fill(new Rectangle(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1)));
    }

    @Override
    public void text(String text, int x, int y, int argb) {
        textScaled(text, x, y, 1f, argb);
    }

    @Override
    public int textWidth(String text) {
        // 字体大小 8，以 GUI 像素为单位直接度量（不含 guiScale）；分段规则与 textScaled 相同
        double w = 0;
        int i = 0;
        while (i < text.length()) {
            Font f = fontFor(text.codePointAt(i));
            int j = i;
            while (j < text.length() && fontFor(text.codePointAt(j)) == f) j += Character.charCount(text.codePointAt(j));
            w += f.getStringBounds(text.substring(i, j), FRC).getWidth();
            i = j;
        }
        return (int) Math.ceil(w * textStretch);
    }

    @Override
    public String translate(String key) {
        return lang.getOrDefault(key, key);
    }
}
