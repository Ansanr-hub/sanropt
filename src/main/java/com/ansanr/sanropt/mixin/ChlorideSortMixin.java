package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import me.srrapero720.chloride.ChlorideConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chloride 的实体数量限制排序器每次比较都调用两次 Minecraft.getInstance().player。
 * 这里在排序前把 player 取一次，比较逻辑（float 距离 + Double.compare）逐字照抄。
 *
 * <p>如果用户只要 Chloride 的无边框功能（{@code chlorideBorderlessOnly}），
 * 这里直接返回原版实体列表，彻底旁路实体限制/排序，给 Carbon 的 Vulkan
 * entitiesForRendering 包装让路；BorderlessMixin 完全不受影响。
 */
@Mixin(value = LevelExtractor.class, priority = 1500)
public abstract class ChlorideSortMixin {

    @Inject(method = "redirect$hcc000$chloride$redirect$entitiesForRendering",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$fastChlorideSort(
            ClientLevel instance, CallbackInfoReturnable<Iterable<Entity>> cir) {
        SanrOptConfig config = SanrOptRuntime.config();
        if (config == null || !config.enabled) {
            return;
        }
        if (config.chlorideBorderlessOnly) {
            cir.setReturnValue(instance.entitiesForRendering());
            return;
        }
        if (!config.chlorideSort) {
            return;
        }
        int limit = ChlorideConfig.culling.entityLimit;
        if (limit >= 512) {
            cir.setReturnValue(instance.entitiesForRendering());
            return;
        }
        if (limit <= 0) {
            cir.setReturnValue(Collections.emptyList());
            return;
        }

        Entity player = Minecraft.getInstance().player;
        List<Entity> copy = new ArrayList<>();
        for (Entity entity : instance.entitiesForRendering()) {
            copy.add(entity);
        }
        copy.sort((a, b) -> ThirdPartySupport.compareDistance(a, b, player));

        List<Entity> limited = new ArrayList<>(limit);
        for (Entity entity : copy) {
            limited.add(entity);
            if (limited.size() >= limit) {
                break;
            }
        }
        cir.setReturnValue(limited);
    }
}
