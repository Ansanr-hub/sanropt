package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * halfmasa 实体聚合在后台线程对每个候选实体调用 27 次 Cell.offset，
 * JFR 里 456 MB/20s 全是这个三元 record。按坐标缓存共享不可变实例，
 * 分桶结果完全一致（record 按 x/y/z 判等）。
 */
@Mixin(targets = "io.github.halfmasa.xaerobinding.feature.EntityRenderAggregation$Cell")
public abstract class HalfmasaCellCacheMixin {
    @Shadow private int x;
    @Shadow private int y;
    @Shadow private int z;

    @Inject(method = "offset", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$cachedOffset(int dx, int dy, int dz,
                                      CallbackInfoReturnable cir) {
        if (!enabled()) {
            return;
        }
        cir.setReturnValue(ThirdPartySupport.cachedCell(this, this.x, this.y, this.z, dx, dy, dz));
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.halfmasaCellCache;
    }
}
