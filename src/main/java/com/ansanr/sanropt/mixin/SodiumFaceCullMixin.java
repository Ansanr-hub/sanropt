package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import java.util.function.Supplier;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.ShapeComparisonCache;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.caffeinemc.mods.sodium.client.services.PlatformBlockAccess;
import net.caffeinemc.mods.sodium.client.util.DirectionUtil;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * JFR 最大单点：Meteor 在 Sodium 的 shouldDrawSide 上挂了
 * 一个可取消的 HEAD 注入 + ModifyReturnValue，每个方块面都 new
 * 一个 CallbackInfoReturnable，20 秒 1030 MB（占区块线程分配的一半）。
 *
 * <p>Xray 没开时 Meteor 的两个注入都是纯透传。这里在更高优先级提前算出原版结果并
 * cancel，完全跳过那两个注入；Xray 开着时什么都不做，原样走 Meteor。
 *
 * <p>方法体逐字照抄 Sodium 26.2 的 {@code shouldDrawSide}：所有中间调用
 * （{@code skipRendering} / {@code PlatformBlockAccess.shouldSkipRender} /
 * {@code ShapeComparisonCache.lookup}）都保留，因此 MoreCulling 等 mod 在这些调用上的注入
 * 依然生效。
 */
@Mixin(value = AbstractBlockRenderContext.class, priority = 1500, remap = false)
public abstract class SodiumFaceCullMixin {
    @Shadow private BlockAndTintGetter level;
    @Shadow private BlockState state;
    @Shadow private BlockPos pos;
    @Shadow private Supplier<ShapeComparisonCache> occlusionCache;
    @Shadow private MutableBlockPos cachedPositionObject;

    @Inject(method = "shouldDrawSide", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$fastFaceCull(Direction facing, CallbackInfoReturnable<Boolean> cir) {
        if (!enabled() || xrayActive()) {
            return;
        }
        MutableBlockPos neighborPos = this.cachedPositionObject;
        neighborPos.setWithOffset(this.pos, facing);
        BlockState neighborState = this.level.getBlockState(neighborPos);
        VoxelShape neighborShape = neighborState.getFaceOcclusionShape(DirectionUtil.getOpposite(facing));

        boolean result;
        if (ShapeComparisonCache.isFullShape(neighborShape)) {
            result = false;
        } else if (this.state.skipRendering(neighborState, facing)) {
            result = false;
        } else if (PlatformBlockAccess.getInstance().shouldSkipRender(
                this.level, this.state, neighborState, this.pos, neighborPos, facing)) {
            result = false;
        } else if (!ShapeComparisonCache.isEmptyShape(neighborShape) && neighborState.canOcclude()) {
            VoxelShape selfShape = this.state.getFaceOcclusionShape(facing);
            result = ShapeComparisonCache.isEmptyShape(selfShape)
                    || this.occlusionCache.get().lookup(selfShape, neighborShape);
        } else {
            result = true;
        }
        cir.setReturnValue(result);
    }

    private static boolean xrayActive() {
        // Meteor 不存在时直接 false，且不会触碰任何 Meteor 类型
        return ThirdPartySupport.xrayActive();
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.sodiumFaceCull;
    }
}
