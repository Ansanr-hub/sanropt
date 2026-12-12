package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix3x2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Blit / Colored / Tiled 三种 GUI 状态的 getBounds 都是：
 * {@code new ScreenRectangle(...).transformMaxBounds(pose)}。
 * 改成四个整数直接算，省掉中间 ScreenRectangle，同时复用 Vector2f。
 */
@Mixin(targets = {
        "net.minecraft.client.renderer.state.gui.BlitRenderState",
        "net.minecraft.client.renderer.state.gui.TiledBlitRenderState"
})
public abstract class GuiBoundsScratchMixin {

    @Inject(method = "getBounds", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$getBoundsDirect(
            int x0, int y0, int x1, int y1,
            Matrix3x2f pose,
            ScreenRectangle scissorArea,
            CallbackInfoReturnable<ScreenRectangle> cir) {
        if (!enabled()) {
            return;
        }
        ScreenRectangle bounds = ScratchBuffers.transformMaxBounds(x0, y0, x1, y1, pose);
        ScreenRectangle result = scissorArea != null ? scissorArea.intersection(bounds) : bounds;
        cir.setReturnValue(result);
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.guiBoundsScratch;
    }
}
