package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 乘客被传送时抖动：服务端把乘客挪到新位置，但载具还没有同步乘客的立足点，
 * 于是乘客在"旧站立点 → 新位置"之间来回一帧。
 * <p>
 * 修法与 Noxesium 一致：在判断 {@code hasIndirectPassenger} 之前，
 * 如果自己有载具，先让载具重新摆放自己（{@code positionRider}）。
 * 只补这一步，返回值原样返回，不改变任何传送判定结果。
 */
@Mixin(ClientPacketListener.class)
public abstract class FixVehicleTeleportJitterMixin {

    @WrapOperation(
            method = "handleEntityPositionSync",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hasIndirectPassenger(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0)
    private boolean sanropt$positionRiderOnSync(Entity entity, Entity other, Operation<Boolean> original) {
        sanropt$refreshRider(entity);
        return original.call(entity, other);
    }

    @WrapOperation(
            method = "handleTeleportEntity",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hasIndirectPassenger(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0)
    private boolean sanropt$positionRiderOnTeleport(Entity entity, Entity other, Operation<Boolean> original) {
        sanropt$refreshRider(entity);
        return original.call(entity, other);
    }

    private static void sanropt$refreshRider(Entity entity) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.fixVehicleTeleportJitter) {
            return;
        }
        Entity vehicle = entity.getVehicle();
        if (vehicle != null) {
            vehicle.positionRider(entity);
        }
    }
}
