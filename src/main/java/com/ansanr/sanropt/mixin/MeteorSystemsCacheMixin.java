package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import java.util.Map;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Meteor {@code Systems.get(Class)} 在区块线程与渲染线程被高频调用
 * （JFR：97/4486 样本，且 100% 来自 {@code Modules.get()}）。
 * <p>
 * 改成 16 槽直接映射缓存：键是 Class 身份，命中时直接返回同一个 System 实例，
 * 语义与 {@code systems.get(klass)} 完全一致。map 身份、size 或注册表版本变化时
 * 缓存整体作废，因此不会拿到过期实例。
 */
@Mixin(Systems.class)
public abstract class MeteorSystemsCacheMixin {
    @Shadow private static Map systems;

    @Inject(method = "get", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$cachedGet(
            Class<?> klass, CallbackInfoReturnable<System<?>> cir) {
        if (!enabled()) {
            return;
        }
        Object value = ThirdPartySupport.systemGet(klass, systems);
        if (value != null) {
            cir.setReturnValue((System<?>) value);
        }
    }

    /** 注册表变动时让缓存失效（静态 add），避免运行期新增 System 后读到旧结果。 */
    @Inject(method = "add", at = @At("TAIL"), require = 0)
    private static void sanropt$afterAdd(
            System<?> system, CallbackInfoReturnable<System<?>> cir) {
        ThirdPartySupport.registerMutation();
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.meteorSystemsCache;
    }
}
