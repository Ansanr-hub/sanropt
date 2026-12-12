package com.ansanr.sanropt.mixin;

import ca.fxco.moreculling.MoreCulling;
import ca.fxco.moreculling.states.ItemRendererStates;
import ca.fxco.moreculling.utils.CullingUtils;
import ca.fxco.moreculling.utils.DirectionUtils;
import ca.fxco.moreculling.utils.TransformationUtils;
import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import com.ansanr.sanropt.ScratchBuffers;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState.LayerRenderState;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * MoreCulling 的 onlySomeFaces 每次都：
 *   1) new Vec3(frame.x, frame.y, frame.z) 算距离
 *   2) 新建 ArrayList，然后对 quads × directions 双层循环过滤
 *
 * 这里不改变它的剔除决策，只把两步实现换掉：
 *   - 距离直接按 Vec3.distanceTo 的公式算，不 new Vec3
 *   - 方向数组转成 bitmask，quads 只扫一遍，ArrayList 预分配
 *
 * priority 1500 > MoreCulling 的 1100，保证注入发生在它之后。
 * 任何异常都吞掉并让原版 handler 接着跑，避免崩游戏。
 */
@Mixin(targets = "net.minecraft.client.renderer.item.ItemStackRenderState$LayerRenderState", priority = 1500)
public abstract class MoreCullingFilterMixin {
    @Shadow private ItemTransform itemTransform;
    @Shadow private boolean usesBlockLight;

    @Inject(
            method = "moreculling$onlySomeFaces$Vanilla(Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Ljava/util/List;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void sanropt$fastMoreCullingFilter(
            LayerRenderState instance,
            Operation<List<BakedQuad>> operation,
            CallbackInfoReturnable<List<BakedQuad>> cir) {
        if (!ThirdPartySupport.moreCullingPresent() || !enabled()) {
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            List<BakedQuad> quads = (List<BakedQuad>) operation.call(new Object[]{instance});

            ItemFrameRenderState frame = ItemRendererStates.ITEM_FRAME;
            if (frame == null) {
                ItemRendererStates.DIRECTIONS = null;
            } else {
                Camera camera = ItemRendererStates.CAMERA;
                double frameX = frame.x;
                double frameY = frame.y;
                double frameZ = frame.z;
                boolean isBlockItem = this.usesBlockLight;
                ItemTransform transformation = this.itemTransform;
                boolean canCull = (!isBlockItem && !frame.isInvisible || CullingUtils.shouldCullBack(frame))
                        && TransformationUtils.canCullTransformation(transformation);

                double dist = ScratchBuffers.distanceTo(camera.position(), frameX, frameY, frameZ);

                if (isBlockItem && dist <= 3.0) {
                    ItemRendererStates.DIRECTIONS = null;
                } else if (MoreCulling.CONFIG.useItemFrameLOD && !isBlockItem
                        && dist > MoreCulling.CONFIG.itemFrameLODRange) {
                    if (!canCull) {
                        ItemRendererStates.DIRECTIONS = DirectionUtils.SOUTH_NORTH_ARRAY;
                    } else if (transformation.scale().x() < 0.0F) {
                        ItemRendererStates.DIRECTIONS = DirectionUtils.NORTH_ARRAY;
                    } else {
                        ItemRendererStates.DIRECTIONS = DirectionUtils.SOUTH_ARRAY;
                    }
                } else if (MoreCulling.CONFIG.useItemFrame3FaceCulling
                        && dist > MoreCulling.CONFIG.itemFrame3FaceCullingRange
                        && frame.rotation % 2 == 0
                        && transformation.rotation().y() == 0.0F
                        && transformation.rotation().x() == 0.0F
                        && transformation.rotation().z() == 0.0F) {
                    int rotation = frame.rotation * 45;
                    Direction facing = frame.direction;
                    Direction dirX = DirectionUtils.shiftDirection(
                            facing,
                            camera.position().x > frameX ? Direction.EAST : Direction.WEST,
                            rotation);
                    Direction dirY = DirectionUtils.shiftDirection(
                            facing,
                            camera.position().y > frameY ? Direction.UP : Direction.DOWN,
                            rotation);
                    Direction dirZ = DirectionUtils.shiftDirection(
                            facing,
                            camera.position().z > frameZ ? Direction.SOUTH : Direction.NORTH,
                            rotation);
                    ItemRendererStates.DIRECTIONS = new Direction[]{dirX, dirY, dirZ};
                } else if (canCull) {
                    if (transformation.scale().x() < 0.0F) {
                        ItemRendererStates.DIRECTIONS = DirectionUtils.getAllDirectionsExcluding(
                                DirectionUtils.changeDirectionUsingTransformation(Direction.SOUTH, transformation));
                    } else {
                        ItemRendererStates.DIRECTIONS = DirectionUtils.getAllDirectionsExcluding(
                                DirectionUtils.changeDirectionUsingTransformation(Direction.NORTH, transformation));
                    }
                } else {
                    ItemRendererStates.DIRECTIONS = null;
                }
            }

            Direction[] directions = ItemRendererStates.DIRECTIONS;
            if (directions == null) {
                cir.setReturnValue(quads);
                return;
            }
            cir.setReturnValue(ScratchBuffers.filterQuads(quads, directions));
        } catch (Throwable ignored) {
            // 不 cancel：让 MoreCulling 原版 handler 完整跑一遍
        }
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.moreCullingFilterPatch;
    }
}
