package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Carbon ① 的 IrisCompatibility 在「有 Iris API 类、但没有真正的 Iris mod」时，
 * 反射调用失败会把 active=true 永久锁死，导致 canInstance/canSubmit 全 false。
 * 这里在没装 iris 的情况下每帧把 active 强制清零，不影响真正装了 Iris 的场合。
 */
@Mixin(targets = "first.carbon.compat.IrisCompatibility", remap = false)
public abstract class CarbonIrisStubFixMixin {

    @Shadow
    private boolean active;

    @Inject(method = "beginFrame", at = @At("RETURN"), require = 0)
    private void sanropt$clearIrisStub(CallbackInfo ci) {
        SanrOptConfig config = SanrOptRuntime.config();
        if (config == null || !config.enabled || !config.carbonIrisStubFix) {
            return;
        }
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            this.active = false;
        }
    }
}
