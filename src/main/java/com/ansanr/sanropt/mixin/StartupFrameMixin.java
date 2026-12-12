package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.StartupTimer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 第一帧渲染时打点，作为「真正可用」的兜底时间。 */
@Mixin(GameRenderer.class)
public abstract class StartupFrameMixin {

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void sanropt$markFirstFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        StartupTimer.markFirstFrame();
    }
}
