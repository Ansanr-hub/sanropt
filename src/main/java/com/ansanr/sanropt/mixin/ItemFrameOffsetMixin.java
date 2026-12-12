package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 展示框偏移只取决于方向，按方向复用不可变 Vec3。 */
@Mixin(ItemFrameRenderer.class)
public abstract class ItemFrameOffsetMixin {

    @Inject(method = "getRenderOffset(Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$getRenderOffsetCached(
            ItemFrameRenderState state, CallbackInfoReturnable<Vec3> cir) {
        if (!enabled()) {
            return;
        }
        cir.setReturnValue(ScratchBuffers.itemFrameOffset(state.direction));
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.itemFrameOffsetCache;
    }
}
