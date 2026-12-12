package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 熔炉配方缓存（思路同 FastFurnace，MIT）。
 * <p>
 * 26.2 原版每个熔炉只有一个 {@code CachedCheck}：它只记住"上次命中的配方 id"，
 * 拿去当提示再查一次表。<b>查不到配方时它什么都不记</b>——于是"放进不可冶炼物品"的熔炉
 * 会每 tick 重新扫描整张冶炼配方表（整合包里几百上千条），这是熔炉区块的主要开销之一。
 * <p>
 * 这里补两层：
 * <ol>
 *   <li>负缓存：同一个输入物品查不到配方后，记住该物品，之后直接返回"无配方"；</li>
 *   <li>正缓存：上次命中的配方如果仍 {@code matches} 当前输入，直接用，不再走查表。</li>
 * </ol>
 * 两条路径的返回值与原版一致（无配方时 {@code getTotalCookTime} 仍返回 200）。
 * 配方表被 {@code /reload} 替换时（RecipeManager 实例变化）缓存自动作废。
 */
@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class FastFurnaceRecipeMixin {

    @Shadow
    private RecipeManager.CachedCheck quickCheck;

    @Shadow
    protected abstract NonNullList<ItemStack> getItems();

    @Unique
    private RecipeHolder<AbstractCookingRecipe> sanropt$cachedRecipe;

    /** 查不到配方的输入物品；与原版一致地按「物品 + 组件」比较，忽略数量。 */
    @Unique
    private ItemStack sanropt$failedMatch = ItemStack.EMPTY;

    /** 缓存所属的配方表；被 /reload 换成新实例时整体作废。 */
    @Unique
    private Object sanropt$recipeManager;

    @Unique
    @SuppressWarnings("unchecked")
    private RecipeHolder<AbstractCookingRecipe> sanropt$findRecipe(ServerLevel level) {
        RecipeManager manager = level.getServer().getRecipeManager();
        if (manager != this.sanropt$recipeManager) {
            this.sanropt$recipeManager = manager;
            this.sanropt$cachedRecipe = null;
            this.sanropt$failedMatch = ItemStack.EMPTY;
        }
        ItemStack input = this.getItems().get(0);
        if (input.isEmpty() || ItemStack.isSameItemSameComponents(this.sanropt$failedMatch, input)) {
            return null;
        }
        SingleRecipeInput recipeInput = new SingleRecipeInput(input);
        RecipeHolder<AbstractCookingRecipe> cached = this.sanropt$cachedRecipe;
        if (cached != null && cached.value().matches(recipeInput, level)) {
            return cached;
        }
        RecipeHolder<AbstractCookingRecipe> found =
                (RecipeHolder<AbstractCookingRecipe>) this.quickCheck.getRecipeFor(recipeInput, level).orElse(null);
        this.sanropt$failedMatch = found == null ? input.copy() : ItemStack.EMPTY;
        this.sanropt$cachedRecipe = found;
        return found;
    }

    @Inject(method = "getTotalCookTime", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$cookTime(ServerLevel level, AbstractFurnaceBlockEntity blockEntity,
                                         CallbackInfoReturnable<Integer> cir) {
        if (!sanropt$enabled()) {
            return;
        }
        RecipeHolder<AbstractCookingRecipe> recipe =
                ((FastFurnaceRecipeMixin) (Object) blockEntity).sanropt$findRecipe(level);
        cir.setReturnValue(recipe == null ? 200 : recipe.value().cookingTime());
    }

    @Redirect(
            method = "serverTick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/crafting/RecipeManager$CachedCheck;getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/server/level/ServerLevel;)Ljava/util/Optional;"),
            require = 0)
    @SuppressWarnings("unchecked")
    private static Optional<RecipeHolder<?>> sanropt$tickRecipe(
            RecipeManager.CachedCheck check, RecipeInput input, ServerLevel level,
            ServerLevel tickLevel, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity blockEntity) {
        if (!sanropt$enabled()) {
            return check.getRecipeFor(input, level);
        }
        return Optional.ofNullable(
                ((FastFurnaceRecipeMixin) (Object) blockEntity).sanropt$findRecipe(level));
    }

    private static boolean sanropt$enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.fastFurnaceRecipe;
    }
}
