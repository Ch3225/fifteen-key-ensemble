package io.github.ch3225.fifteenkey.editor.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link ScoreCanvas} 的游戏内实现（仅客户端，forge 1.20.1），每帧用当前的 {@link GuiGraphics} 新建一个。
 * 画出来的东西应与离线参考实现 {@code Java2DScoreCanvas} 对同样的调用画出的一致。
 *
 * <p><b>绘制顺序</b>：1.20.1 的 GuiGraphics 在非 {@code drawManaged} 状态下每次 fill / drawString 后都立即 flush，
 * blit 则直接用 Tesselator 立即画。本类的字形、矩形、四边形也用 Tesselator 立即画，且每次画之前先 {@code g.flush()}
 * （即使外面套了 drawManaged，之前排队的文字 / 填充也会先画出来），所以各种绘制严格按调用顺序叠放。
 * 顶点都经过 {@code g.pose()} 的当前矩阵。字形、四边形的浮点坐标原样传给 GPU（不取整）；
 * 矩形（rect）在 pose 没有缩放时吸附到物理像素网格，见 {@link #rect}。</p>
 *
 * <p><b>字形贴图</b>：图集注册为 {@link GlyphAtlasTexture}（自建 mipmap，三线性缩小、线性放大、CLAMP_TO_EDGE）。</p>
 *
 * <p><b>字形着色</b>：图集是透明底上的白色字形。用 POSITION_TEX 顶点格式 + position_tex 着色器，
 * 颜色通过 {@code RenderSystem.setShaderColor}（着色器的 ColorModulator）乘上去：结果 = 贴图 × ARGB，
 * 与参考实现一样（白色 × 颜色 = 颜色，alpha = 贴图 alpha × 颜色 alpha）。
 * 没用 POSITION_TEX_COLOR / POSITION_COLOR_TEX：原版这两个着色器会丢弃 alpha &lt; 0.1 的像素，
 * 会吃掉抗锯齿边缘、让半透明字形变细甚至消失；position_tex 只丢弃 alpha == 0 的像素。</p>
 *
 * <p><b>裁剪</b>：用 GuiGraphics 自带的裁剪栈（enableScissor / disableScissor），它与上一层求交、可嵌套。
 * 裁剪矩形是 GUI 坐标，<b>不受</b> pose 矩阵影响（与参考实现在未变换的画布上 clipRect 相同）。
 * 多余的 popClip 被忽略；{@link #finish()} 弹出界面忘了弹的裁剪。</p>
 */
public final class GuiScoreCanvas implements ScoreCanvas {
    /** 字形图集贴图。 */
    public static final ResourceLocation ATLAS = new ResourceLocation(KeyboardTheme.MOD_ID, GlyphAtlas.TEXTURE_PATH);
    private static final Map<String, ResourceLocation> IDS = new HashMap<>();

    private final GuiGraphics g;
    private final Font font;
    /** 本画布压入且还没弹出的裁剪层数。 */
    private int clipDepth;
    /** 本帧是否已经检查过图集贴图的注册。 */
    private boolean atlasChecked;
    /** 每个 GUI 像素对应的物理像素数（窗口的 GUI 缩放）。 */
    private final float pixelScale;

    public GuiScoreCanvas(GuiGraphics g, Font font) {
        this.g = g;
        this.font = font;
        this.pixelScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
    }

    /** 一帧画完后调用：弹出界面没弹的裁剪，免得影响之后的绘制。返回弹出的层数。 */
    public int finish() {
        int n = clipDepth;
        while (clipDepth > 0) {
            popClip();
        }
        return n;
    }

    // ======================= ScoreCanvas =======================

    @Override
    public void glyph(Glyph glyph, float x, float y, float staffSpace, int argb) {
        if ((argb >>> 24) == 0 || !(staffSpace > 0)) {
            return;
        }
        float k = staffSpace / GlyphAtlas.PIXELS_PER_STAFF_SPACE;
        // 矩形左上角 = 原点 − 原点在矩形里的偏移；originY 从矩形底边向上量，所以距顶边 = atlasH − originY
        float left = x - glyph.originX() * k;
        float top = y - (glyph.atlasH() - glyph.originY()) * k;
        float right = left + glyph.atlasW() * k;
        float bottom = top + glyph.atlasH() * k;
        float u0 = glyph.atlasX() / (float) GlyphAtlas.ATLAS_WIDTH;
        float u1 = (glyph.atlasX() + glyph.atlasW()) / (float) GlyphAtlas.ATLAS_WIDTH;
        float v0 = glyph.atlasY() / (float) GlyphAtlas.ATLAS_HEIGHT;
        float v1 = (glyph.atlasY() + glyph.atlasH()) / (float) GlyphAtlas.ATLAS_HEIGHT;

        g.flush();
        ensureAtlas();
        RenderSystem.setShaderTexture(0, ATLAS);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        // 顶点顺序与原版 blit 相同（左上、左下、右下、右上），不会被背面剔除
        b.vertex(m, left, top, 0f).uv(u0, v0).endVertex();
        b.vertex(m, left, bottom, 0f).uv(u0, v1).endVertex();
        b.vertex(m, right, bottom, 0f).uv(u1, v1).endVertex();
        b.vertex(m, right, top, 0f).uv(u1, v0).endVertex();
        BufferUploader.drawWithShader(b.end());
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    /**
     * 确保图集在 TextureManager 里注册的是 {@link GlyphAtlasTexture}（带 mipmap、三线性过滤），每帧最多查一次。
     * 第一次画字形时注册；资源重载由 TextureManager 自己重新 load，不用再管。
     * 加载失败时 TextureManager 放的是缺失贴图（并已记日志），此时不重试，直到下次资源重载把它清掉。
     */
    private void ensureAtlas() {
        if (atlasChecked) {
            return;
        }
        atlasChecked = true;
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        AbstractTexture cur = tm.getTexture(ATLAS, null);
        if (!(cur instanceof GlyphAtlasTexture) && cur != MissingTextureAtlasSprite.getTexture()) {
            tm.register(ATLAS, new GlyphAtlasTexture(ATLAS));
        }
    }

    @Override
    public float pixelScale() {
        return pixelScale;
    }

    /**
     * 填充矩形。当前 pose 没有缩放 / 旋转时吸附到物理像素（{@link #snapSpan}：细线按粗细吸附、宽块按两端吸附），
     * 宽、高都至少一个物理像素。所以粗细相同的线画出来一样粗，位置相差整数个物理像素的线画出来完全一样；
     * 要五条谱线等距等粗，调用方须让谱线间距是整数个物理像素（见 {@link #pixelScale()}）。
     * pose 带缩放时不吸附（按浮点坐标画）。
     */
    @Override
    public void rect(float x, float y, float w, float h, int argb) {
        if (!(w > 0) || !(h > 0) || (argb >>> 24) == 0) {
            return; // 与参考实现一致：宽或高 ≤ 0 的矩形什么都不画
        }
        Matrix4f m = g.pose().last().pose();
        if (m.m00() == 1f && m.m11() == 1f && m.m01() == 0f && m.m10() == 0f) {
            // 只有平移：在屏幕 GUI 坐标里吸附，再减回平移量
            double tx = m.m30(), ty = m.m31();
            double ps = pixelScale;
            long[] sx = snapSpan((x + tx) * ps, w * ps), sy = snapSpan((y + ty) * ps, h * ps);
            x = (float) (sx[0] / ps - tx);
            y = (float) (sy[0] / ps - ty);
            float x2 = (float) (sx[1] / ps - tx), y2 = (float) (sy[1] / ps - ty);
            drawQuad(x, y, x, y2, x2, y2, x2, y, argb);
            return;
        }
        drawQuad(x, y, x, y + h, x + w, y + h, x + w, y, argb);
    }

    /** 细线判定：不足这么多个物理像素的一边按“粗细”吸附（见 {@link #snapSpan}）。 */
    private static final double THIN_PX = 3.0;

    /**
     * 一个方向上的区间 [start, start + size)（物理像素，浮点）→ 整物理像素的 [a, b)。
     * <ul>
     *   <li>细的一边（谱线、小节线、符干、加线，size &lt; {@link #THIN_PX}）：粗细 = max(1, round(size))，以中心对齐。
     *       粗细只取决于 size，所以同一种线无论落在哪个亚像素位置都一样粗（原来两边各自取整，0.8 GUI 像素的小节线在
     *       GUI 2 下会随位置变成 1 或 2 个物理像素）。</li>
     *   <li>宽的一边（填充块）：两端各自取整，相邻的块不会留缝或重叠。</li>
     * </ul>
     */
    static long[] snapSpan(double start, double size) {
        if (size < THIN_PX) {
            long n = Math.max(1, Math.round(size));
            long a = Math.round(start + size / 2.0 - n / 2.0);
            return new long[]{a, a + n};
        }
        long a = Math.round(start), b = Math.round(start + size);
        return new long[]{a, Math.max(a + 1, b)};
    }

    @Override
    public void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb) {
        if ((argb >>> 24) == 0) {
            return;
        }
        // 两倍有向面积（GUI 坐标，y 向下）。原版 blit / fill 的顶点顺序（左上→左下→右下→右上）在这里为负；
        // 给出的顺序相反时倒过来发，保证不会被背面剔除掉。面积为 0 的退化四边形不画。
        float area2 = (x1 * y2 - x2 * y1) + (x2 * y3 - x3 * y2) + (x3 * y4 - x4 * y3) + (x4 * y1 - x1 * y4);
        if (area2 < 0) {
            drawQuad(x1, y1, x2, y2, x3, y3, x4, y4, argb);
        } else if (area2 > 0) {
            drawQuad(x1, y1, x4, y4, x3, y3, x2, y2, argb);
        }
    }

    /** 立即画一个纯色四边形（顶点须已是原版的环绕方向）。 */
    private void drawQuad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, bl = argb & 0xFF;
        g.flush();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        b.vertex(m, x1, y1, 0f).color(r, gr, bl, a).endVertex();
        b.vertex(m, x2, y2, 0f).color(r, gr, bl, a).endVertex();
        b.vertex(m, x3, y3, 0f).color(r, gr, bl, a).endVertex();
        b.vertex(m, x4, y4, 0f).color(r, gr, bl, a).endVertex();
        BufferUploader.drawWithShader(b.end());
        RenderSystem.disableBlend();
    }

    @Override
    public void textScaled(String text, float x, float y, float scale, int argb) {
        // Font 会把 alpha < 4 的颜色当成不透明；参考实现里这种颜色几乎看不见，所以直接不画
        if (text.isEmpty() || !(scale > 0) || (argb >>> 24) < 4) {
            return;
        }
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 0f);
        ps.scale(scale, scale, 1f);
        g.drawString(font, text, 0, 0, argb, false);
        ps.popPose();
    }

    @Override
    public void pushClip(int x, int y, int w, int h) {
        g.enableScissor(x, y, x + Math.max(0, w), y + Math.max(0, h));
        clipDepth++;
    }

    @Override
    public void popClip() {
        if (clipDepth == 0) {
            return;
        }
        clipDepth--;
        g.disableScissor();
    }

    // ======================= UiCanvas =======================

    private static ResourceLocation id(String path) {
        return IDS.computeIfAbsent(path, p -> new ResourceLocation(KeyboardTheme.MOD_ID, p));
    }

    @Override
    public void texture(String path, int x, int y, int w, int h, float alpha) {
        // 与 io.github.ch3225.fifteenkey.Canvas 相同：整张贴图拉伸到 w×h
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        g.blit(id(path), x, y, w, h, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {
        g.fill(x1, y1, x2, y2, argb);
    }

    /** 不带阴影（与参考实现一致；旧的 Canvas 带阴影）。 */
    @Override
    public void text(String text, int x, int y, int argb) {
        if (text.isEmpty() || (argb >>> 24) < 4) {
            return;
        }
        g.drawString(font, text, x, y, argb, false);
    }

    @Override
    public int textWidth(String text) {
        return font.width(text);
    }

    /**
     * 语言文件里的原文（不做格式化；找不到时返回键本身），与参考实现 {@code Java2DScoreCanvas.translate} 相同，
     * 调用方自己用 String.format 填参数。不用 {@code I18n.get(key)}：它会先用空参数格式化一遍，
     * 带 %1$s 之类占位符的文本会变成 "Format error: …"（自检截图里声部列表就是这样）。
     */
    @Override
    public String translate(String key) {
        return Language.getInstance().getOrDefault(key);
    }
}
