package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * MC-256850：移动中的活塞被判定为"完整碰撞方块"，
 * 于是相邻方块的接触面被剔除；活塞一移动，邻面在剔除/显示之间反复切换，形成闪烁。
 * <p>
 * 修法与 Noxesium 一致：只把 {@link MovingPistonBlock} 的该判断改为 false，
 * 其余方块保持原版结果。关掉开关即完全恢复原版行为。
 */
@Mixin(BlockStateBase.class)
public abstract class FixMovingPistonFlickerMixin {

    @Shadow
    public abstract Block getBlock();

    @ModifyReturnValue(method = "isCollisionShapeFullBlock", at = @At("RETURN"), require = 0)
    private boolean sanropt$movingPistonIsNotFull(boolean original) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.fixMovingPistonFlicker) {
            return original;
        }
        return this.getBlock() instanceof MovingPistonBlock ? false : original;
    }
}
