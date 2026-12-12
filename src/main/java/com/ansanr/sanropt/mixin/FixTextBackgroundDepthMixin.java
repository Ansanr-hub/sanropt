package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import java.util.Optional;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * MC-259812：{@code pipeline/text_background} 这条管道会写深度，
 * 于是文本框（文本展示实体背后的底板）之后的实体会被判为被遮挡而不可见。
 * <p>
 * 修法与 Noxesium 一致：只在这一条管道 build 之前把深度状态改成
 * "比较通过但不写深度"，其它管道完全不动。关掉开关即恢复原版。
 */
@Mixin(RenderPipelines.class)
public abstract class FixTextBackgroundDepthMixin {

    @WrapOperation(
            method = "<clinit>",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline$Builder;build()Lcom/mojang/blaze3d/pipeline/RenderPipeline;"),
            require = 0)
    private static RenderPipeline sanropt$disableDepthWriteForTextBackground(
            RenderPipeline.Builder builder, Operation<RenderPipeline> original) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c != null && c.fixTextBackgroundDepth) {
            Optional<Identifier> location = ((RenderPipelineBuilderAccessor) builder).sanropt$location();
            if (location.isPresent() && "text_background".equals(location.get().getPath())) {
                builder.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
            }
        }
        return original.call(builder);
    }
}
