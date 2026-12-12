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

/** ColoredRectangleRenderState 的 getBounds 用 Matrix3x2fc，单独拆出来匹配签名。 */
@Mixin(net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState.class)
public abstract class GuiBoundsColoredMixin {

    @Inject(method = "getBounds", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$getBoundsDirect(
            int x0, int y0, int x1, int y1,
            Matrix3x2fc pose,
            ScreenRectangle scissorArea,
            CallbackInfoReturnable<ScreenRectangle> cir) {
        SanrOptConfig config = SanrOptRuntime.config();
        if (config == null || !config.enabled || !config.guiBoundsScratch) {
            return;
        }
        ScreenRectangle bounds = ScratchBuffers.transformMaxBounds(x0, y0, x1, y1, pose);
        cir.setReturnValue(scissorArea != null ? scissorArea.intersection(bounds) : bounds);
    }
}
