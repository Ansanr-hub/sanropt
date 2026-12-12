package com.ansanr.sanropt.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 只读访问 pipeline builder 的 location，用于识别具体是哪条管道。 */
@Mixin(RenderPipeline.Builder.class)
public interface RenderPipelineBuilderAccessor {

    @Accessor("location")
    Optional<Identifier> sanropt$location();
}
