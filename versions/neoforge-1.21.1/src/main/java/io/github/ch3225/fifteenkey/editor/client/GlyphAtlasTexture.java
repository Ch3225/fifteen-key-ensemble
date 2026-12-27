package io.github.ch3225.fifteenkey.editor.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;

/**
 * 字形图集贴图（仅客户端）：自己读 PNG、自己生成 mipmap 链并上传，过滤方式为三线性缩小（GL_LINEAR_MIPMAP_LINEAR）、
 * 线性放大、CLAMP_TO_EDGE。由 {@link GuiScoreCanvas} 以图集的 ResourceLocation 注册到原版 TextureManager：
 * 资源重载（F3+T）时 TextureManager 对每个已注册贴图调用 {@code reset → register(loc, this) → load}，
 * 所以会按新资源重新生成；退出时由 TextureManager 关闭（释放 GL 贴图）。
 *
 * <p><b>为什么自己生成 mipmap</b>：原版 MipmapGenerator 在有透明像素时按 γ=2.2 平均 alpha，并把平均后 alpha &lt; 96 的像素
 * 直接置 0（为树叶之类的镂空贴图设计），会吃掉字形的抗锯齿边缘。这里用线性盒式滤波：alpha 取 2×2 的平均，
 * RGB 按 alpha 加权平均（全透明时取普通平均）。图集全图 RGB 都是白色，所以各层 RGB 仍是白色，只有 alpha 变化。</p>
 *
 * <p><b>为什么最高只到第 1 层（{@link #MAX_LEVEL}）</b>：图集里字形矩形之间只隔 2 px，每个矩形四周还有 1 px 透明边，
 * 两个字形的墨迹之间至少隔 3~4 个透明纹素。第 L 层一次双线性采样能取到距采样点约 1.5·2^L 个基础纹素以内的内容，
 * 而且字形矩形没有按 2^L 对齐，第 2 层的纹素会跨到邻居的格子里。用实际图集模拟三线性采样（每个字形的四边形内、
 * 缩小倍数 1.6~16、四种亚像素偏移，只留其它字形）：最高层 = 1 时邻居渗入的 alpha 恰好为 0；最高层 = 2 时最多 30/255
 * （REST_16TH，缩小 ≥ 2.5 倍就出现），已经看得见。最高层 = 1 时缩小 ≤ 4 倍（谱线间距 ≥ 8 个物理像素）都是
 * “第 1 层上最多 2 倍缩小的双线性”，不会闪烁；更小的字号（例如谱线间距 4 个物理像素）仍会有锯齿，
 * 要更多层就得加大生成器的 PAD（会改 GlyphAtlas.java）。</p>
 */
public final class GlyphAtlasTexture extends AbstractTexture {
    /** mipmap 的最高层（0 = 原图）。见类注释：再高会让相邻字形渗进来。 */
    public static final int MAX_LEVEL = 1;

    private final ResourceLocation location;

    public GlyphAtlasTexture(ResourceLocation location) {
        this.location = location;
    }

    @Override
    public void load(ResourceManager resourceManager) throws IOException {
        NativeImage[] levels;
        try (InputStream in = resourceManager.open(location)) {
            levels = buildLevels(NativeImage.read(in));
        }
        if (RenderSystem.isOnRenderThreadOrInit()) {
            upload(levels);
        } else {
            RenderSystem.recordRenderCall(() -> upload(levels));
        }
    }

    /** 由原图生成第 0..MAX_LEVEL 层；出错时关掉已生成的图。 */
    private NativeImage[] buildLevels(NativeImage base) throws IOException {
        NativeImage[] levels = new NativeImage[MAX_LEVEL + 1];
        levels[0] = base;
        try {
            if (base.format() != NativeImage.Format.RGBA) {
                throw new IOException("Glyph atlas " + location + " is not an RGBA image");
            }
            int div = 1 << MAX_LEVEL;
            if (base.getWidth() % div != 0 || base.getHeight() % div != 0) {
                throw new IOException("Glyph atlas " + location + " size is not a multiple of " + div);
            }
            for (int i = 1; i <= MAX_LEVEL; i++) {
                levels[i] = half(levels[i - 1]);
            }
            return levels;
        } catch (IOException | RuntimeException e) {
            closeAll(levels);
            throw e;
        }
    }

    /** 2×2 盒式滤波缩小一半。像素是 NativeImage 的 ABGR 整数（alpha 在最高字节）。 */
    private static NativeImage half(NativeImage src) {
        int w = src.getWidth() / 2, h = src.getHeight() / 2;
        NativeImage dst = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sa = 0, wr = 0, wg = 0, wb = 0, pr = 0, pg = 0, pb = 0;
                for (int j = 0; j < 2; j++) {
                    for (int i = 0; i < 2; i++) {
                        int p = src.getPixelRGBA(2 * x + i, 2 * y + j);
                        int a = p >>> 24, r = p & 0xFF, g = (p >> 8) & 0xFF, b = (p >> 16) & 0xFF;
                        sa += a;
                        wr += r * a;
                        wg += g * a;
                        wb += b * a;
                        pr += r;
                        pg += g;
                        pb += b;
                    }
                }
                int a = (sa + 2) / 4;
                int r, g, b;
                if (sa > 0) {
                    r = (wr + sa / 2) / sa;
                    g = (wg + sa / 2) / sa;
                    b = (wb + sa / 2) / sa;
                } else {
                    r = (pr + 2) / 4;
                    g = (pg + 2) / 4;
                    b = (pb + 2) / 4;
                }
                dst.setPixelRGBA(x, y, a << 24 | b << 16 | g << 8 | r);
            }
        }
        return dst;
    }

    private void upload(NativeImage[] levels) {
        try {
            // 分配 0..MAX_LEVEL 层并设 GL_TEXTURE_MAX_LEVEL / MAX_LOD = MAX_LEVEL
            TextureUtil.prepareImage(getId(), MAX_LEVEL, levels[0].getWidth(), levels[0].getHeight());
            for (int i = 0; i <= MAX_LEVEL; i++) {
                // blur = 线性放大；mipmap = 缩小用 LINEAR_MIPMAP_LINEAR；clamp = CLAMP_TO_EDGE
                levels[i].upload(i, 0, 0, 0, 0, levels[i].getWidth(), levels[i].getHeight(),
                        true, true, MAX_LEVEL > 0, false);
            }
            blur = true;
            mipmap = MAX_LEVEL > 0;
        } finally {
            closeAll(levels);
        }
    }

    private static void closeAll(NativeImage[] levels) {
        for (NativeImage im : levels) {
            if (im != null) {
                im.close();
            }
        }
    }
}
