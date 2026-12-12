package com.ansanr.sanropt;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.reflect.Constructor;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * 第三方 mod 热路径补丁的公共小工具。
 * 全部只做「实现替换」，不改任何行为/画面判断。
 */
public final class ThirdPartySupport {
    /** 16 槽直接映射缓存：Meteor 的 Systems/Modules 查询在区块线程上是逐方块的。 */
    private static final int SLOT_COUNT = 16;
    private static final ThreadLocal<SlotCache> SYSTEM_SLOTS = ThreadLocal.withInitial(() -> new SlotCache(SLOT_COUNT));
    private static final ThreadLocal<SlotCache> MODULE_SLOTS = ThreadLocal.withInitial(() -> new SlotCache(SLOT_COUNT));
    /** 注册表变动计数：Systems/Modules 的 add 会自增，让所有线程的缓存失效。 */
    private static volatile int registryVersion;
    private static final WeakHashMap<Object, String[]> LOWER_CACHE = new WeakHashMap<>();
    private static final Map<String, DateTimeFormatter> FORMATTER_CACHE = new ConcurrentHashMap<>();

    private static final Map<String, Boolean> CLASS_PRESENCE = new ConcurrentHashMap<>();

    /**
     * 探测某个类是否真的存在于运行时（initialize=false，不触发静态初始化）。
     * <p>
     * 用于保护「注入目标是原版类、但方法体引用第三方类」的补丁：
     * 对方没装那个 mod 时，绝不能因为缺类把游戏打崩。结果按类名缓存。
     */
    public static boolean classPresent(String className) {
        return CLASS_PRESENCE.computeIfAbsent(className, name -> {
            try {
                Class.forName(name, false, ThirdPartySupport.class.getClassLoader());
                return true;
            } catch (Throwable t) {
                return false;
            }
        });
    }

    public static boolean meteorPresent() {
        return classPresent("meteordevelopment.meteorclient.systems.modules.Modules");
    }

    public static boolean moreCullingPresent() {
        return classPresent("ca.fxco.moreculling.MoreCulling");
    }

    /** Meteor 的 Xray 是否激活；Meteor 不存在时恒为 false，且不会加载 Meteor 的类。 */
    public static boolean xrayActive() {
        if (!meteorPresent()) {
            return false;
        }
        return MeteorXray.isActive();
    }

    public static DateTimeFormatter dateTimeFormatter(String pattern, Locale locale) {
        return FORMATTER_CACHE.computeIfAbsent(
                pattern + "|" + locale, key -> DateTimeFormatter.ofPattern(pattern, locale));
    }

    private ThirdPartySupport() {
    }

    /** 与 Chloride 比较器逐字一致：float 距离 + Double.compare。 */
    public static int compareDistance(Entity a, Entity b, Entity player) {
        if (player == null) {
            return 0;
        }
        float xd1 = (float) (a.getX() - player.getX());
        float yd1 = (float) (a.getY() - player.getY());
        float zd1 = (float) (a.getZ() - player.getZ());
        float dist1 = Mth.sqrt(xd1 * xd1 + yd1 * yd1 + zd1 * zd1);
        float xd2 = (float) (b.getX() - player.getX());
        float yd2 = (float) (b.getY() - player.getY());
        float zd2 = (float) (b.getZ() - player.getZ());
        float dist2 = Mth.sqrt(xd2 * xd2 + yd2 * yd2 + zd2 * zd2);
        return Double.compare(dist1, dist2);
    }

    private static final Long2ObjectOpenHashMap<Object> CELL_CACHE = new Long2ObjectOpenHashMap<>(8192);
    private static Constructor<?> cellConstructor;

    /**
     * halfmasa 的 Cell.offset 每个候选实体 new 27 个三元 record（JFR 456 MB/20s）。
     * 按坐标共享同一个不可变实例，行为完全一样（record 按字段 equals）。
     */
    public static synchronized Object cachedCell(Object self, int x, int y, int z,
                                                 int dx, int dy, int dz) {
        int nx = x + dx;
        int ny = y + dy;
        int nz = z + dz;
        long key = ((long) (nx & 0x3FFFFF) << 42)
                | ((long) (ny & 0x3FFFFF) << 21)
                | (long) (nz & 0x3FFFFF);
        Object cached = CELL_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            if (cellConstructor == null) {
                cellConstructor = self.getClass().getDeclaredConstructor(int.class, int.class, int.class);
                cellConstructor.setAccessible(true);
            }
            Object cell = cellConstructor.newInstance(nx, ny, nz);
            if (CELL_CACHE.size() >= 8192) {
                CELL_CACHE.clear();
            }
            CELL_CACHE.put(key, cell);
            return cell;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot construct halfmasa Cell", e);
        }
    }

    /**
     * 等价于 Morpher 的：
     * {@code modelId.trim().replace('\\','/').replaceAll("/+","/").toLowerCase(Locale.ROOT)}
     * 但不用正则，单遍构造。
     */
    public static String canonicalKey(String modelId) {
        if (modelId == null) {
            return null;
        }
        String trimmed = modelId.trim();
        StringBuilder sb = new StringBuilder(trimmed.length());
        boolean previousSlash = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '\\') {
                c = '/';
            }
            if (c == '/') {
                if (previousSlash) {
                    continue;
                }
                previousSlash = true;
            } else {
                previousSlash = false;
            }
            sb.append(c);
        }
        String key = sb.toString().toLowerCase(Locale.ROOT);
        return key.isEmpty() ? null : key;
    }

    /**
     * Meteor Systems.get(Class) 的 1 项线程内缓存。
     * map 引用或大小变化即失效，避免早期初始化期间缓存到旧值。
     */
    /** 小容量直接映射缓存：owner 变了或 size/version 变了就整体作废。 */
    private static final class SlotCache {
        final Class<?>[] keys;
        final Object[] values;
        Object owner;
        int size = -1;
        int version = -1;

        SlotCache(int n) {
            keys = new Class<?>[n];
            values = new Object[n];
        }

        void reset(Object owner, int size, int version) {
            this.owner = owner;
            this.size = size;
            this.version = version;
            java.util.Arrays.fill(keys, null);
            java.util.Arrays.fill(values, null);
        }
    }

    /** Systems.add / Modules.add 之后调用：让所有线程的下一次查询重新取。 */
    public static void registerMutation() {
        registryVersion++;
    }

    private static volatile Object modulesSingleton;
    private static volatile int modulesSingletonVersion = -1;

    /**
     * Meteor {@code Modules.get()} 的缓存：Meteor 在逐文字/逐实体路径上反复调它，
     * 而它每次都走 {@code Systems.get(Modules.class)}。
     * Modules 是客户端单例，注册表变动（add）时版本号变化会自动失效。
     */
    public static Object cachedModules() {
        return modulesSingletonVersion == registryVersion ? modulesSingleton : null;
    }

    public static void publishModules(Object modules) {
        if (modules != null) {
            modulesSingleton = modules;
            modulesSingletonVersion = registryVersion;
        }
    }

    /**
     * Systems.get(Class) 的缓存版本。
     * 返回值与直接 {@code systems.get(klass)} 完全一致（含 null），只省掉重复查表。
     */
    public static Object systemGet(Class<?> klass, Map<?, ?> systems) {
        if (systems == null) {
            return null;
        }
        int version = registryVersion;
        int size = systems.size();
        SlotCache cache = SYSTEM_SLOTS.get();
        if (cache.owner != systems || cache.size != size || cache.version != version) {
            cache.reset(systems, size, version);
        }
        int slot = System.identityHashCode(klass) & (SLOT_COUNT - 1);
        if (cache.keys[slot] == klass) {
            return cache.values[slot];
        }
        Object value = systems.get(klass);
        cache.keys[slot] = klass;
        cache.values[slot] = value;
        return value;
    }

    /** Modules.get(Class) 的缓存版本，语义同 {@link #systemGet}。 */
    public static Object moduleGet(Object modules, Class<?> klass, Map<?, ?> instances) {
        if (instances == null) {
            return null;
        }
        int version = registryVersion;
        int size = instances.size();
        SlotCache cache = MODULE_SLOTS.get();
        if (cache.owner != modules || cache.size != size || cache.version != version) {
            cache.reset(modules, size, version);
        }
        int slot = System.identityHashCode(klass) & (SLOT_COUNT - 1);
        if (cache.keys[slot] == klass) {
            return cache.values[slot];
        }
        Object value = instances.get(klass);
        cache.keys[slot] = klass;
        cache.values[slot] = value;
        return value;
    }

    /**
     * Lotus StatusToast 每帧对模块名做 toLowerCase；按 Module 实例缓存。
     * 返回数组 [0]=name lower, [1]=title lower，null 输入按原版当作空串。
     */
    public static String[] lowerNames(Object module, String name, String title) {
        synchronized (LOWER_CACHE) {
            String[] cached = LOWER_CACHE.get(module);
            if (cached == null) {
                cached = new String[2];
                LOWER_CACHE.put(module, cached);
            }
            if (cached[0] == null) {
                cached[0] = name == null ? "" : name.toLowerCase(Locale.ROOT);
            }
            if (cached[1] == null) {
                cached[1] = title == null ? "" : title.toLowerCase(Locale.ROOT);
            }
            return cached;
        }
    }
}
