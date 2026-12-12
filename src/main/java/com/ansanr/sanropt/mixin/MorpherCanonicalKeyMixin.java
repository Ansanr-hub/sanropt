package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import com.micaftic.morpher.core.model.catalog.LocalModelCatalog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Morpher canonicalKey 每次都 Pattern.compile("/+")；改成单遍构造，结果一致。 */
@Mixin(LocalModelCatalog.class)
public abstract class MorpherCanonicalKeyMixin {

    @Inject(method = "canonicalKey", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$canonicalKeyFast(
            String modelId, CallbackInfoReturnable<String> cir) {
        if (!enabled()) {
            return;
        }
        cir.setReturnValue(ThirdPartySupport.canonicalKey(modelId));
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.morpherKey;
    }
}
