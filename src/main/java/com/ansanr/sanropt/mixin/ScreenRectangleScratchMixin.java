package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix3x2fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版 transformMaxBounds 每次 new 4 个 Vector2f 再 new 一个结果。
 * 改成复用一个线程内 Vector2f，按同样的顺序做四次变换与 min/max。
 *
 * <p>ScreenRectangle 没有被任何 mod 直接注入（91 处只是调用），
 * 且返回值仍是新的 ScreenRectangle，不改变 GUI 分层/裁剪结果。
 */
@Mixin(ScreenRectangle.class)
public abstract class ScreenRectangleScratchMixin {

    @Inject(method = "transformMaxBounds", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$transformMaxBoundsWithScratch(Matrix3x2fc matrix,
                                                       CallbackInfoReturnable<ScreenRectangle> cir) {
        if (!enabled()) {
            return;
        }
        ScreenRectangle self = (ScreenRectangle) (Object) this;
        cir.setReturnValue(ScratchBuffers.transformMaxBounds(self, matrix));
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.guiBoundsScratch;
    }
}
