package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import java.util.Map;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Meteor {@code Modules.get(Class)} 的逐方块调用缓存。
 * <p>
 * JFR 显示它被 Meteor 自己的 BlockBehaviour / Xray / BiomeColors 注入在每个方块上调用
 * （56/4486 样本）。这里只缓存「Class → 同一个 Module 实例」的查表结果，
 * 不改变任何返回值语义；注册表 size 或版本变化时缓存整体作废。
 */
@Mixin(Modules.class)
public abstract class MeteorModulesCacheMixin {
    @Shadow private Map<Class<? extends Module>, Module> moduleInstances;

    @Inject(
            method = "get(Ljava/lang/Class;)Lmeteordevelopment/meteorclient/systems/modules/Module;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$cachedGet(Class<?> klass, CallbackInfoReturnable<Module> cir) {
        if (!enabled()) {
            return;
        }
        Object value = ThirdPartySupport.moduleGet(this, klass, moduleInstances);
        if (value != null) {
            cir.setReturnValue((Module) value);
        }
    }

    /** 运行期新增/替换模块时让缓存失效。 */
    @Inject(method = "add", at = @At("TAIL"), require = 0)
    private void sanropt$afterAdd(Module module, CallbackInfo ci) {
        ThirdPartySupport.registerMutation();
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.meteorSystemsCache;
    }
}
