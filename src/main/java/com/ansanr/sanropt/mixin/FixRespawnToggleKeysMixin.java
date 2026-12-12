package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * MC-263293：原版重生时会调用 {@code KeyMapping.resetToggleKeys()}，
 * 把疾跑 / 潜行这类"切换式"按键状态清空，导致重生后要重新按一次。
 * <p>
 * 这里提供开关：开启时跳过这次重置（默认开启，与原版辅助功能选项一致），
 * 关闭时保留原版行为。只影响这一次调用，其他按键处理不变。
 */
@Mixin(LocalPlayer.class)
public abstract class FixRespawnToggleKeysMixin {

    @WrapWithCondition(
            method = "respawn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;resetToggleKeys()V"),
            require = 0)
    private boolean sanropt$keepToggleKeysOnRespawn() {
        SanrOptConfig c = SanrOptRuntime.config();
        // 返回 true = 执行原版重置；false = 跳过重置
        return c == null || !c.fixRespawnResetToggleKeys;
    }
}
