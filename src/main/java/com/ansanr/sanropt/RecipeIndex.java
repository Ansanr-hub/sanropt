package com.ansanr.sanropt;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;

/**
 * 配方倒排索引（思路同 FastSuite，MIT）。
 * <p>
 * 原版 {@code RecipeMap.getRecipesFor} 每次都把该类型的所有配方过一遍 {@code matches}。
 * 这里为每条配方挑一个「枢轴原料」——原料表中可选物品最少的那一格——建
 * {@code 物品 -> 配方} 的倒排表；查询时只用输入格里的物品去取候选，
 * 再按原版顺序（配方表插入顺序）排序后逐条 {@code matches}。
 * <p>
 * 无法安全索引的配方（特殊配方、含空原料、原料列表取不到）进入 always 列表，照常参与匹配，
 * 因此不会漏掉任何配方；顺序也保持与原版一致。
 * <p>
 * 索引构建后不可变，可被多个线程同时查询。
 */
public final class RecipeIndex<I extends RecipeInput, T extends Recipe<I>> {

    private final Reference2IntOpenHashMap<RecipeHolder<T>> priority = new Reference2IntOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<Item, List<RecipeHolder<T>>> byItem = new Reference2ObjectOpenHashMap<>();
    private final List<RecipeHolder<T>> always = new ArrayList<>();

    private RecipeIndex() {
    }

    public static <I extends RecipeInput, T extends Recipe<I>> RecipeIndex<I, T> build(
            Collection<RecipeHolder<T>> recipes) {
        RecipeIndex<I, T> index = new RecipeIndex<>();
        int order = 0;
        for (RecipeHolder<T> holder : recipes) {
            index.priority.put(holder, order++);
            Ingredient pivot = pivotOf(holder.value());
            if (pivot == null) {
                index.always.add(holder);
                continue;
            }
            for (Holder<Item> item : (Iterable<Holder<Item>>) pivot.items()::iterator) {
                index.byItem.computeIfAbsent(item.value(), k -> new ArrayList<>(4)).add(holder);
            }
        }
        return index;
    }

    /** 选出可选物品最少的原料；任何一格不可分析就返回 null（该配方进 always）。 */
    private static Ingredient pivotOf(Recipe<?> recipe) {
        if (recipe.isSpecial()) {
            return null;
        }
        List<Ingredient> ingredients = recipe.placementInfo().ingredients();
        if (ingredients.isEmpty()) {
            return null;
        }
        Ingredient pivot = null;
        int fewest = Integer.MAX_VALUE;
        for (Ingredient ingredient : ingredients) {
            if (ingredient.isEmpty()) {
                return null;
            }
            int count = 0;
            for (Holder<Item> ignored : (Iterable<Holder<Item>>) ingredient.items()::iterator) {
                count++;
                if (count > fewest) {
                    break;
                }
            }
            if (count == 0) {
                return null;
            }
            if (count < fewest) {
                fewest = count;
                pivot = ingredient;
            }
        }
        return pivot;
    }

    public Stream<RecipeHolder<T>> getRecipesFor(I input, Level level) {
        ObjectOpenHashSet<RecipeHolder<T>> candidates = new ObjectOpenHashSet<>();
        int size = input.size();
        for (int i = 0; i < size; i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            List<RecipeHolder<T>> bucket = this.byItem.get(stack.getItem());
            if (bucket != null) {
                candidates.addAll(bucket);
            }
        }
        List<RecipeHolder<T>> ordered = new ArrayList<>(candidates.size() + this.always.size());
        ordered.addAll(candidates);
        ordered.addAll(this.always);
        ordered.sort((a, b) -> Integer.compare(this.priority.getInt(a), this.priority.getInt(b)));
        return ordered.stream().filter(holder -> holder.value().matches(input, level));
    }

    /** 供命令/诊断使用：是否成功建成了倒排表。 */
    public int indexedCount() {
        return this.priority.size() - this.always.size();
    }

    public int totalCount() {
        return this.priority.size();
    }
}
