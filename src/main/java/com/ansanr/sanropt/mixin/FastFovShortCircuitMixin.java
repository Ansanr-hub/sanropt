package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * FOV 效果缩放为 0 时直接给出结果，跳过整段修饰符计算。
 * <p>
 * 原版 {@code getFieldOfViewModifier} 在缩放为 0 时结果恒为：
 * 瞄准（{@code isScoping()}）返回 0.1，否则返回 {@code lerp(0, 1, modifier)} = 1.0。
 * 这里逐字按这个语义短路，不改变任何情况下的返回值，只省掉飞行/移速属性等一串计算。
 * 缩放不为 0 时完全走原版。
 */
@Mixin(Camera.class)
public abstract class FastFovShortCircuitMixin {

    @WrapOperation(
            method = "tickFov",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/player/AbstractClientPlayer;getFieldOfViewModifier(ZF)F"),
            require = 0)
    private float sanropt$shortCircuitFov(AbstractClientPlayer player, boolean firstPerson,
                                          float fovEffectScale, Operation<Float> original) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c != null && c.enabled && c.fastFovShortCircuit && fovEffectScale == 0.0F) {
            return player.isScoping() ? 0.1F : 1.0F;
        }
        return original.call(player, firstPerson, fovEffectScale);
    }
}
