package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 合成台结果格更新：复用上一次匹配的配方，跳过配方表全量扫描。
 * <p>
 * 原版每次合成格变化都会调用 {@code RecipeManager.getRecipeFor} 遍历全部合成配方
 * （整合包里动辄上千条），而绝大多数情况下"上一次匹配的那条配方"仍然匹配当前输入
 * （最典型的就是连续合成）。
 * <p>
 * 这里在扫描之前先验证缓存配方是否仍然匹配；匹配则完全按原版的收尾逻辑处理：
 * 同样的 {@code setRecipeUsed(player, holder)} 权限校验（特殊配方 / 有限合成规则 / 是否解锁）、
 * 同样的 {@code isItemEnabled} 检查、同样的 {@code setRemoteSlot} 与发包。
 * 只有缓存配方失效时才退回原版流程做真正的查找。
 * <p>
 * 该做法与 FastWorkbench 的核心逻辑一致（MIT）。开关关闭时完全走原版。
 */
@Mixin(CraftingMenu.class)
public abstract class FastCraftingResultMixin {

    @Inject(method = "slotChangedCraftingGrid", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$reuseLastRecipe(AbstractContainerMenu menu, ServerLevel level, Player player,
                                                CraftingContainer container, ResultContainer resultSlots,
                                                RecipeHolder<CraftingRecipe> recipeHint, CallbackInfo ci) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.enabled || !c.fastCraftingResult) {
            return;
        }
        // 调用方已经给出提示配方时，原版查找本来就便宜，直接交给原版。
        if (recipeHint != null || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        RecipeHolder<?> cached = resultSlots.getRecipeUsed();
        if (!(cached instanceof RecipeHolder<?> holder) || !(holder.value() instanceof CraftingRecipe recipe)) {
            return;
        }
        CraftingInput input = container.asCraftInput();
        if (!recipe.matches(input, level)) {
            return; // 缓存失效：走原版重新查找
        }
        // 与原版收尾逐字一致
        ItemStack result = ItemStack.EMPTY;
        if (resultSlots.setRecipeUsed(serverPlayer, holder)) {
            result = recipe.assemble(input);
            if (!result.isItemEnabled(level.enabledFeatures())) {
                result = ItemStack.EMPTY;
            }
        }
        resultSlots.setItem(0, result);
        menu.setRemoteSlot(0, result);
        serverPlayer.connection.send(new ClientboundContainerSetSlotPacket(
                menu.containerId, menu.incrementStateId(), 0, result));
        ci.cancel();
    }
}
