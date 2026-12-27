package io.github.ch3225.fifteenkey.musicbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.stage.StageCanvas;
import io.github.ch3225.fifteenkey.core.stage.StageModel;
import io.github.ch3225.fifteenkey.core.stage.StageNotes;
import io.github.ch3225.fifteenkey.core.stage.StageView;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlock;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 琴台会动的部分（仅客户端）：音条随主声部的音弹起、谱子按小节翻页、右侧的小齿轮和灯跟着拍子走（播完时灯快闪），
 * 放进去的乐器以物品的样子浮在上方，正在响的乐器头上冒小音符。几何都在 {@link StageModel}，这里只负责朝向、光照和物品。
 */
public final class MusicBoxRenderer implements BlockEntityRenderer<MusicBoxBlockEntity> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "textures/entity/music_box_stage.png");
    private static final float PX = 1 / 16f;

    private final ItemRenderer items;
    /** 每个音乐盒自己的画面状态；方块实体没了就跟着回收。 */
    private final Map<MusicBoxBlockEntity, StageView> views = new WeakHashMap<>();

    public MusicBoxRenderer(BlockEntityRendererProvider.Context context) {
        items = context.getItemRenderer();
    }

    @Override
    public void render(MusicBoxBlockEntity box, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = box.getLevel();
        BlockState state = box.getBlockState();
        if (level == null || !(state.getBlock() instanceof MusicBoxBlock)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        PlaybackClient.Stage stage = PlaybackClient.stageAt(level, box.getBlockPos());
        StageNotes notes = stage == null ? null : stage.notes();
        StageView view = views.computeIfAbsent(box, k -> new StageView());
        view.update(now, stage != null && !mc.isPaused(), stage == null ? -1 : stage.measure(),
                notes == null ? -1 : notes.beat(), notes == null ? 0 : notes.beatsPerSecond(),
                state.getValue(MusicBoxBlock.POWERING));

        float turn = -state.getValue(MusicBoxBlock.FACING).getOpposite().toYRot();
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(turn));
        pose.translate(-0.5, 0, -0.5);

        pose.pushPose();
        pose.scale(PX, PX, PX);
        StageModel.drawStage(canvas(pose, buffers, light), view, notes, box.showsScore(), now);
        pose.popPose();

        BlockPos above = box.getBlockPos().above();
        if (!box.shown().isEmpty() && !level.getBlockState(above).isSolidRender(level, above)) {
            // 物品和小音符朝着镜头（只转水平方向）；外层已经转过 turn，这里减掉
            float face = 180 - mc.gameRenderer.getMainCamera().getYRot() - turn;
            drawInstruments(box.shown(), level, view, notes, now, face, pose, buffers, light);
        }
        pose.popPose();
    }

    private void drawInstruments(List<MusicBoxBlockEntity.Shown> shown, Level level, StageView view, StageNotes notes,
                                 long now, float face, PoseStack pose, MultiBufferSource buffers, int light) {
        int n = shown.size();
        float size = StageModel.itemSize(n);
        float[] at = new float[3];
        // 物品和小音符用不同的渲染类型，分两遍画：同一时间只能往一种里写
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                MusicBoxBlockEntity.Shown s = shown.get(i);
                double sinceOn = notes == null ? 1e9 : notes.sinceOn(s.part(), now);
                float e = notes == null ? 0 : notes.part(s.part(), now);
                if (pass == 1 && e <= 0) {
                    continue;
                }
                StageModel.itemCenter(view, i, n, sinceOn, at);
                pose.pushPose();
                pose.translate(at[0] * PX, at[1] * PX, at[2] * PX);
                pose.mulPose(Axis.YP.rotationDegrees(face));
                if (pass == 0) {
                    pose.scale(size * PX, size * PX, size * PX);
                    items.renderStatic(s.stack(), ItemDisplayContext.GUI, light, OverlayTexture.NO_OVERLAY, pose, buffers,
                            level, 0);
                } else {
                    pose.scale(PX, PX, PX);
                    StageModel.drawNote(canvas(pose, buffers, light), s.part(), size, e, sinceOn);
                }
                pose.popPose();
            }
        }
    }

    private static StageCanvas canvas(PoseStack pose, MultiBufferSource buffers, int light) {
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose p = pose.last();
        int block = LightTexture.block(light);
        int sky = LightTexture.sky(light);
        return (q, u0, v0, u1, v1, nx, ny, nz, rgb, glow) -> {
            int l = LightTexture.pack(Math.max(block, Math.round(15 * glow)), sky);
            vertex(out, p, q, 0, u0, v1, nx, ny, nz, rgb, l);
            vertex(out, p, q, 3, u1, v1, nx, ny, nz, rgb, l);
            vertex(out, p, q, 6, u1, v0, nx, ny, nz, rgb, l);
            vertex(out, p, q, 9, u0, v0, nx, ny, nz, rgb, l);
        };
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose p, float[] q, int i, float u, float v,
                               float nx, float ny, float nz, int rgb, int light) {
        out.addVertex(p.pose(), q[i], q[i + 1], q[i + 2]).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 255).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, nx, ny, nz);
    }

    /** 上方的乐器和音符超出方块，视锥剔除要用大一些的盒子（NeoForge 会来问；其他加载器用不到）。 */
    public AABB getRenderBoundingBox(MusicBoxBlockEntity box) {
        return new AABB(box.getBlockPos()).inflate(1);
    }
}
