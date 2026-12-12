package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import java.util.Collection;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Xaero 地图限制器反复把 synchronized 的维度集合 addAll 到临时列表，每次都 toArray。 */
@Mixin(targets = "xaero.map.world.MapWorld", remap = false)
public abstract class XaeroDimensionListMixin {

    @Redirect(method = "getDimensions",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/List;addAll(Ljava/util/Collection;)Z"),
            require = 0)
    private boolean sanropt$addAllWithoutCopy(List dst, Collection src) {
        if (!enabled()) {
            return dst.addAll(src);
        }
        return ScratchBuffers.addAllNoCopy(dst, src);
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.xaeroDims;
    }
}
