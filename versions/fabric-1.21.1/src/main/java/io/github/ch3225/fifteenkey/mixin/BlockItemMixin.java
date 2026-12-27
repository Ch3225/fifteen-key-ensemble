package io.github.ch3225.fifteenkey.mixin;

import io.github.ch3225.fifteenkey.musicbox.MusicBoxTakeover;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 对应 NeoForge 的 BlockEvent.EntityPlaceEvent（只覆盖方块物品放置）。 */
@Mixin(BlockItem.class)
public class BlockItemMixin {
    @Inject(method = "place", at = @At("RETURN"))
    private void fifteen_key_ensemble$placed(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue().consumesAction() && context.getLevel() instanceof ServerLevel level) {
            MusicBoxTakeover.onPlace(level, context.getClickedPos(), level.getBlockState(context.getClickedPos()));
        }
    }
}
