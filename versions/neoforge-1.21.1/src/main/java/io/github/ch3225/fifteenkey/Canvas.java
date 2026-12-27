package io.github.ch3225.fifteenkey;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import io.github.ch3225.fifteenkey.core.KeyboardCanvas;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

final class Canvas implements KeyboardCanvas {
    private static final Map<String, ResourceLocation> IDS = new HashMap<>();
    private final GuiGraphics g;
    private final Font font;

    Canvas(GuiGraphics g, Font font) {
        this.g = g;
        this.font = font;
    }

    private static ResourceLocation id(String path) {
        return IDS.computeIfAbsent(path, p -> ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, p));
    }

    @Override
    public void texture(String path, int x, int y, int w, int h, float alpha) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        // 纹理尺寸记为 1x1、取样区域 1x1：整张贴图拉伸到 w*h
        g.blit(id(path), x, y, w, h, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    @Override
    public void textureRotated(String path, float x, float y, float w, float h, float degrees, float alpha) {
        g.pose().pushPose();
        g.pose().translate(x + w / 2, y + h / 2, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(degrees)); // GUI 的 y 轴朝下，正角度 = 顺时针
        g.pose().scale(w / 2, h / 2, 1);
        texture(path, -1, -1, 2, 2, alpha);
        g.pose().popPose();
    }

    @Override
    public void fillSmooth(float x1, float y1, float x2, float y2, int argb) {
        g.pose().pushPose();
        g.pose().translate(x1, y1, 0);
        g.pose().scale(x2 - x1, y2 - y1, 1);
        g.fill(0, 0, 1, 1, argb);
        g.pose().popPose();
    }

    @Override
    public void triangles(float[] xy, int[] argb, int vertices, boolean additive) {
        if (vertices <= 0) {
            return; // 空网格不能 build
        }
        g.flush(); // 之前攒着的文字先画出去，保证先后顺序
        RenderSystem.enableBlend();
        if (additive) {
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        } else {
            RenderSystem.defaultBlendFunc();
        }
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < vertices; i++) {
            b.addVertex(m, xy[i * 2], xy[i * 2 + 1], 0).setColor(argb[i]);
        }
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    @Override
    public float pixel() {
        return (float) (1 / Minecraft.getInstance().getWindow().getGuiScale());
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {
        g.fill(x1, y1, x2, y2, argb);
    }

    @Override
    public void text(String text, int x, int y, int argb) {
        g.drawString(font, text, x, y, argb, true);
    }

    @Override
    public int textWidth(String text) {
        return font.width(text);
    }

    /** 不用 {@code I18n.get(key)}：它会先用空参数格式化一遍，带 % 的文字会变成 "Format error: …"。 */
    @Override
    public String translate(String key) {
        return Language.getInstance().getOrDefault(key);
    }
}
