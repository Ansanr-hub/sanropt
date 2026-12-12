package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 关闭 PresenceFootsteps 的更新检查。
 *
 * 它用 eu.ha3.mc.quick.update.UpdateChecker.attempt()，内部 checkNow() 走 ioPool
 * 请求作者服务器。attempt() 是唯一入口（PresenceFootsteps 初始化时调用一次），
 * 直接取消即可；checkNow() 的返回值语义不受影响，因为它本身没人单独调用。
 */
@Mixin(targets = "eu.ha3.mc.quick.update.UpdateChecker", remap = false)
public abstract class PresenceFootstepsUpdateCheckMixin {

    @Inject(method = "attempt", at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$skipAttempt(CallbackInfo ci) {
        SanrOptConfig cfg = SanrOptRuntime.config();
        if (cfg != null && cfg.enabled && cfg.disableUpdateChecks) {
            ci.cancel();
        }
    }
}
