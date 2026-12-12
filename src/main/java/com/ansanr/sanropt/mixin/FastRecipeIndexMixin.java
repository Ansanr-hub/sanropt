package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.RecipeIndex;
import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 用倒排索引加速 {@code RecipeMap.getRecipesFor}（FastSuite 同款思路）。
 * <p>
 * 原版实现是把该类型的全部配方流式过滤一遍。这里改为「按输入物品取候选 → 按原顺序排序 →
 * 逐条 matches」，候选数量通常是个位数，而原版要过几百上千条。
 * <p>
 * 只对白名单配方类型建索引（合成台 / 熔炉 / 高炉 / 烟熏炉），避免为长尾类型白建表占内存；
 * 索引随 {@code RecipeMap} 实例存在，配方重载换新实例后自然重建。
 */
@Mixin(RecipeMap.class)
public abstract class FastRecipeIndexMixin {

    @Unique
    private Map<RecipeType<?>, RecipeIndex<?, ?>> sanropt$indexes;

    @Inject(method = "getRecipesFor", at = @At("HEAD"), cancellable = true, require = 0)
    private <I extends RecipeInput, T extends Recipe<I>> void sanropt$indexedLookup(
            RecipeType<T> type, I input, Level level,
            CallbackInfoReturnable<Stream<RecipeHolder<T>>> cir) {
        if (!sanropt$enabled() || input.isEmpty() || !sanropt$indexable(type)) {
            return;
        }
        RecipeIndex<I, T> index;
        synchronized (this) {
            if (this.sanropt$indexes == null) {
                this.sanropt$indexes = new HashMap<>();
            }
            @SuppressWarnings("unchecked")
            RecipeIndex<I, T> existing = (RecipeIndex<I, T>) this.sanropt$indexes.get(type);
            if (existing == null) {
                existing = RecipeIndex.build(this.byType(type));
                this.sanropt$indexes.put(type, existing);
            }
            index = existing;
        }
        cir.setReturnValue(index.getRecipesFor(input, level));
    }

    @Shadow
    public abstract <I extends RecipeInput, T extends Recipe<I>> Collection<RecipeHolder<T>> byType(RecipeType<T> type);

    /** 与 FastSuite 的默认白名单一致：只索引这四类。 */
    private static boolean sanropt$indexable(RecipeType<?> type) {
        Identifier key = BuiltInRegistries.RECIPE_TYPE.getKey(type);
        if (key == null || !"minecraft".equals(key.getNamespace())) {
            return false;
        }
        return switch (key.getPath()) {
            case "crafting", "smelting", "blasting", "smoking" -> true;
            default -> false;
        };
    }

    private static boolean sanropt$enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.fastRecipeIndex;
    }
}
