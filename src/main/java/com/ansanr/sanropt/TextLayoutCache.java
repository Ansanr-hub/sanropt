package com.ansanr.sanropt;

import net.minecraft.client.StringSplitter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 文本布局结果缓存 —— 移植 Modern UI「加速文本布局 + 减少临时对象分配」思路中
 * 唯一能在 26.2 上零画质损失实现的部分。
 *
 * 原版 Font.width(String) -> StringSplitter.stringWidth(String)，后者每次调用都会
 * new 一个 MutableFloat、创建 FormattedCharSink，再用 StringDecomposer 遍历整串字符。
 * GUI 每帧会对同一批字符串（聊天行、tooltip、物品名、按钮标签）反复做这件事。
 * 这里按 String 缓存结果，命中时直接返回同一个 float：
 *   - 输出完全相同（像素一致），不改字体、不改抗锯齿、不改任何外观
 *   - 同时消掉重复遍历和每次的临时对象分配（降 GC 压力）
 *
 * 正确性关键：StringSplitter.widthProvider 与 Font.splitter 都是 final，
 * Font 构造时会 new StringSplitter。因此缓存按 StringSplitter 实例隔离，
 * 字体/资源包重载产生新实例 -> WeakHashMap 新 key -> 旧缓存自动失效，不会布局错乱。
 */
public final class TextLayoutCache {
    /** 单个字体实例的缓存上限，防止聊天刷屏导致内存膨胀。 */
    private static final int MAX_ENTRIES = 1024;
    /** 太短的字符串直接走原版：遍历成本低于 HashMap 查找，缓存反而负优化。 */
    private static final int MIN_TEXT_LENGTH = 4;

    private static final Map<StringSplitter, Lru> CACHES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile long hits = 0;
    private static volatile long misses = 0;

    private TextLayoutCache() {
    }

    public static boolean shouldCache(String text) {
        return text != null && text.length() >= MIN_TEXT_LENGTH;
    }

    public static Float get(StringSplitter splitter, String text) {
        Lru cache = CACHES.get(splitter);
        Float value = cache == null ? null : cache.lookup(text);
        if (value == null) {
            misses++;
        } else {
            hits++;
        }
        return value;
    }

    public static void put(StringSplitter splitter, String text, float width) {
        Lru cache;
        synchronized (CACHES) {
            cache = CACHES.get(splitter);
            if (cache == null) {
                cache = new Lru();
                CACHES.put(splitter, cache);
            }
        }
        cache.store(text, width);
    }

    public static void clear() {
        synchronized (CACHES) {
            CACHES.clear();
        }
        hits = 0;
        misses = 0;
    }

    public static long hits() {
        return hits;
    }

    public static long misses() {
        return misses;
    }

    public static double hitRate() {
        long h = hits;
        long total = h + misses;
        return total == 0 ? 0.0 : (double) h / total;
    }

    public static int cacheCount() {
        synchronized (CACHES) {
            return CACHES.size();
        }
    }

    private static final class Lru extends LinkedHashMap<String, Float> {
        private static final long serialVersionUID = 1L;

        Lru() {
            super(256, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Float> eldest) {
            return size() > MAX_ENTRIES;
        }

        /** accessOrder=true 时 get 会修改链表结构，必须同步。 */
        synchronized Float lookup(String key) {
            return super.get(key);
        }

        synchronized void store(String key, float value) {
            super.put(key, value);
        }
    }
}
