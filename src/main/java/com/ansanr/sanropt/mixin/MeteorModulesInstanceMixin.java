package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code Modules.get()} 的实例缓存。
 * <p>
 * JFR 基线：它本身占 2.46%，且 {@code Systems.get(Class)} 的 55 个样本、
 * 以及 55 个 ThreadLocal 样本全部由它触发——因为 Meteor 在逐文字 / 逐实体路径上
 * 反复获取 Modules 单例，而每次都要走 {@code Systems.get(Modules.class)}。
 * <p>
 * Modules 是客户端单例（由 {@code Systems.add} 在启动时注册一次）。这里缓存实例，
 * 注册表变动时版本号自增、缓存自动失效，随后原方法会重新执行并再次发布。
 * 返回值始终是同一个实例，不改变任何行为。
 */
@Mixin(Modules.class)
public abstract class MeteorModulesInstanceMixin {

    @Inject(method = "get()Lmeteordevelopment/meteorclient/systems/modules/Modules;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$fastGet(CallbackInfoReturnable<Modules> cir) {
        if (!sanropt$instanceEnabled()) {
            return;
        }
        Object cached = ThirdPartySupport.cachedModules();
        if (cached != null) {
            cir.setReturnValue((Modules) cached);
        }
    }

    @Inject(method = "get()Lmeteordevelopment/meteorclient/systems/modules/Modules;",
            at = @At("RETURN"), require = 0)
    private static void sanropt$publish(CallbackInfoReturnable<Modules> cir) {
        if (!sanropt$instanceEnabled()) {
            return;
        }
        ThirdPartySupport.publishModules(cir.getReturnValue());
    }

    private static boolean sanropt$instanceEnabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.meteorSystemsCache;
    }
}
