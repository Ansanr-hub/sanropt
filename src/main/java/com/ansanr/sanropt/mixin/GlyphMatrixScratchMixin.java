package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 原版每个字形在 buildVertices 里 {@code new Matrix4f().mul(pose)}。
 * 改成复用线程内矩阵：数值完全相同，顶点写入立即消费，不会逃逸。
 *
 * <p>GlyphRenderState 在本机 122 个 mod 的字节码里 0 引用，注入点安全。
 */
@Mixin(GlyphRenderState.class)
public abstract class GlyphMatrixScratchMixin {

    @Inject(method = "buildVertices", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$buildVerticesWithScratch(VertexConsumer vertexConsumer, CallbackInfo ci) {
        if (!matrixEnabled()) {
            return;
        }
        GlyphRenderState self = (GlyphRenderState) (Object) this;
        Matrix4f matrix = ScratchBuffers.glyphMatrix(self.pose());
        self.renderable().render(matrix, vertexConsumer, 15728880, true);
        ci.cancel();
    }

    private static boolean matrixEnabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.glyphMatrixScratch;
    }
}
