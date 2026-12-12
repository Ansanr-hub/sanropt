package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.BorderlessSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** SanrOpt 内置无边框：启动时应用模式，F11 按配置循环。 */
@Mixin(Minecraft.class)
public abstract class BorderlessMinecraftMixin {

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void sanropt$borderlessInit(GameConfig config, CallbackInfo ci) {
        BorderlessSupport.reload();
    }

    @Inject(method = "toggleFullscreen", at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$borderlessF11(CallbackInfo ci) {
        if (!BorderlessSupport.enabled()) {
            return;
        }
        BorderlessSupport.toggleF11();
        ci.cancel();
    }
}
