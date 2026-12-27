package io.github.ch3225.fifteenkey.mixin.client;

import io.github.ch3225.fifteenkey.follow.client.OthersNotes;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 NeoForge 的 PlaySoundEvent（十五键界面听别人弹的音）。 */
@Mixin(SoundEngine.class)
public class SoundEngineMixin {
    @Inject(method = "play", at = @At("HEAD"))
    private void fifteen_key_ensemble$play(SoundInstance sound, CallbackInfo ci) {
        OthersNotes.onPlaySound(sound);
    }
}
