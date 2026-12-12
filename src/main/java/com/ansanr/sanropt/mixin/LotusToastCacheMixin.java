package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import com.xiaohe66.mc.meteor.lotus.StatusToast;
import java.util.Collection;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lotus StatusToast 每帧对模块名/标题 toLowerCase；按 Module 实例缓存。 */
@Mixin(StatusToast.class)
public abstract class LotusToastCacheMixin {

    @Inject(method = "activeFreecamModule", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$cachedFreecamCheck(CallbackInfoReturnable<Boolean> cir) {
        if (!ThirdPartySupport.meteorPresent() || !enabled()) {
            return;
        }
        try {
            Collection<Module> active = Modules.get().getActive();
            if (active == null) {
                cir.setReturnValue(false);
                return;
            }
            for (Module module : active) {
                if (module == null) {
                    continue;
                }
                String[] lower = ThirdPartySupport.lowerNames(module, module.name, module.title);
                if (lower[0].contains("freecam")
                        || lower[1].contains("freecam")
                        || lower[0].contains("free cam")
                        || lower[0].contains("自由相机")
                        || lower[0].contains("自由视角")
                        || lower[0].contains("freecamera")) {
                    cir.setReturnValue(true);
                    return;
                }
            }
            cir.setReturnValue(false);
        } catch (Throwable ignored) {
            // 原版这里也是 catch 后 false
            cir.setReturnValue(false);
        }
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.lotusToastCache;
    }
}
