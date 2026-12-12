package com.ansanr.sanropt;

import net.minecraft.client.Minecraft;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 采样与诊断的核心状态。
 *
 * 硬性约束：这个类里没有任何 OptionInstance.set() / 视频设置写入。
 * 所有优化都保证「渲染输出像素完全一致」，只消除重复计算、只读采样。
 */
public final class SanrOptRuntime {
    private static volatile SanrOptConfig config;

    // 注：这里曾经有 getFps / getEffectiveRenderDistance 的帧内缓存。
    // JFR 分配采样 + 字节码核对证明原版这两个方法本身就是字段读取
    // （getFps 就是 return fps;），加缓存和 @Inject 反而更贵，已全部删除。

    // ---- 帧时间采样 ----
    private static volatile long[] frameTimesNs = new long[240];
    /** P95 专用排序缓冲，与 frameTimesNs 同尺寸，只分配一次（原来每 tick copyOf 一个新数组）。 */
    private static long[] p95Scratch = new long[240];
    private static volatile int frameIndex = 0;
    private static volatile int frameCount = 0;
    private static volatile double emaFrameMs = 16.7;
    private static volatile long lastSampleNs = 0;
    private static volatile int spikeCount = 0;

    // ---- 只读粒子探针 ----
    private static volatile long particleRequests = 0;
    private static volatile long particleWindowStartNs = System.nanoTime();
    private static volatile long particleWindowRequests = 0;
    private static volatile double particleRatePerSec = 0.0;

    // ---- GC / 内存 ----
    private static final List<GarbageCollectorMXBean> GC_BEANS = ManagementFactory.getGarbageCollectorMXBeans();
    private static volatile long gcCountTotal = 0;
    private static volatile long gcDeltaPerSec = 0;
    private static long gcWindowStartNs = System.nanoTime();
    private static long gcWindowBaseCount = 0;
    private static volatile long usedHeapMb = 0;

    // ---- 慢指标 ----
    private static volatile int entityCount = 0;

    // ---- 卡顿事件 ----
    private static final List<String> RECENT_SPIKES = Collections.synchronizedList(new ArrayList<>());
    private static volatile long lastSpikeRecordNs = 0;

    private SanrOptRuntime() {
    }

    public static void init(SanrOptConfig c) {
        config = c;
        ensureWindow(c.windowSize);
    }

    public static SanrOptConfig config() {
        return config;
    }

    public static void reload() {
        SanrOptConfig c = SanrOptConfig.load();
        config = c;
        ensureWindow(c.windowSize);
        TextLayoutCache.clear(); // 开关/参数变了就重新建立缓存与统计
        SanrOpt.log("配置已重载");
    }

    private static void ensureWindow(int size) {
        if (frameTimesNs.length != size) {
            frameTimesNs = new long[size];
            p95Scratch = new long[size];
            frameIndex = 0;
            frameCount = 0;
        }
    }

    // ==================== 只读探针 ====================

    /** 粒子生成请求计数。只累加，绝不 cancel，绝不改变粒子行为。 */
    public static void onParticleRequest() {
        SanrOptConfig c = config;
        if (c == null || !c.enabled || !c.particleProbe) {
            return;
        }
        particleRequests++;
        particleWindowRequests++;
    }

    // ==================== 每帧采样 ====================

    public static void onFrame(Minecraft mc) {
        SanrOptConfig c = config;
        if (mc == null || c == null || !c.enabled || !c.diagnostics) {
            return;
        }
        long now = System.nanoTime();
        // 同一帧内可能有多个采样入口（runTick 注入、低频兜底），
        // 这里做 1ms 去重，保证每帧最多一个样本。
        if (now - lastSampleNs < 1_000_000L) {
            return;
        }
        lastSampleNs = now;

        long ns = mc.getFrameTimeNs();
        if (ns <= 0 || ns > 500_000_000L) {
            return; // 切后台 / 暂停 / 异常值，不进统计
        }
        double ms = ns / 1_000_000.0;
        long[] buf = frameTimesNs;
        int idx = frameIndex % buf.length;
        buf[idx] = ns;
        frameIndex = idx + 1;
        frameCount++;
        emaFrameMs = emaFrameMs * (1.0 - c.frameEmaAlpha) + ms * c.frameEmaAlpha;

        if (ms >= c.spikeFrameTimeMs && now - lastSpikeRecordNs > 1_000_000_000L) {
            lastSpikeRecordNs = now;
            spikeCount++;
            recordSpike(now, ms);
        }
    }

    private static void recordSpike(long now, double ms) {
        String line = String.format(
                "帧 %.1f ms | GC/s %d | 堆 %d MB | 实体 %d | 粒子/s %.0f",
                ms, gcDeltaPerSec, usedHeapMb, entityCount, particleRatePerSec);
        synchronized (RECENT_SPIKES) {
            RECENT_SPIKES.add(line);
            while (RECENT_SPIKES.size() > 8) {
                RECENT_SPIKES.remove(0);
            }
        }
        SanrOpt.debug("卡顿尖峰: %s", line);
    }

    // ==================== 每 tick 慢指标 ====================

    public static void onClientTick(Minecraft mc) {
        SanrOptConfig c = config;
        if (c == null || !c.enabled || !c.diagnostics) {
            return;
        }
        long now = System.nanoTime();

        // 帧采样只由 FrameSampleMixin 的 runTick HEAD 注入承担。
        // 若该注入因版本差异静默失效（require=0），这里用低频采样兜底，
        // 保证 /sanropt 不至于全 0；一旦正常注入生效，frameCount > 0，兜底不再触发。
        if (frameCount == 0) {
            onFrame(mc);
        }

        Runtime rt = Runtime.getRuntime();
        usedHeapMb = (rt.totalMemory() - rt.freeMemory()) >> 20;
        gcCountTotal = totalGcCount();
        if (now - gcWindowStartNs >= 1_000_000_000L) {
            gcDeltaPerSec = Math.max(0L, gcCountTotal - gcWindowBaseCount);
            gcWindowBaseCount = gcCountTotal;
            gcWindowStartNs = now;
        }

        if (now - particleWindowStartNs >= 1_000_000_000L) {
            double seconds = (now - particleWindowStartNs) / 1_000_000_000.0;
            particleRatePerSec = particleWindowRequests / seconds;
            particleWindowRequests = 0;
            particleWindowStartNs = now;
        }

        entityCount = mc.level == null ? 0 : mc.level.getEntityCount();
        // P95 不再每 tick 算：它是给 /sanropt 查询用的诊断值，
        // 原实现每 tick copyOf + sort 一个新数组，约 38 KB/s、138 MB/小时的纯垃圾。
        // 现在只在 statusLines() 里按需用共享 scratch 算一次，零分配。
    }

    /** P95 只在查询命令里算：用预分配的 scratch，零分配，且不占每 tick 的 CPU。 */
    private static double computeP95() {
        long[] buf = frameTimesNs;
        int n = Math.min(frameCount, buf.length);
        if (n < 8) {
            return 0.0;
        }
        long[] scratch = p95Scratch;
        System.arraycopy(buf, 0, scratch, 0, n);
        Arrays.sort(scratch, 0, n);
        int p = (int) Math.min(n - 1L, Math.round(n * 0.95));
        return scratch[p] / 1_000_000.0;
    }

    /** 用索引遍历 List，避免 foreach 每次 new 一个 Iterator。 */
    private static long totalGcCount() {
        long total = 0;
        for (int i = 0; i < GC_BEANS.size(); i++) {
            long v = GC_BEANS.get(i).getCollectionCount();
            if (v > 0) {
                total += v;
            }
        }
        return total;
    }

    // ==================== 展示 ====================

    /** 传入已经算好的 P95，避免重复排序。 */
    public static String guessCause(double p95) {
        if (gcDeltaPerSec >= 3) {
            return "GC 频繁（分配压力大）";
        }
        if (particleRatePerSec >= 3000) {
            return "粒子提交密集";
        }
        if (entityCount >= 800) {
            return "实体数量偏高";
        }
        if (p95 > emaFrameMs * 2.0) {
            return "偶发尖峰（区块加载/资源重载）";
        }
        return "帧时间平稳";
    }

    public static String[] statusLines(Minecraft mc) {
        // 只在用户主动查询时算一次 P95（复用 scratch，零分配）
        double p95 = computeP95();
        List<String> out = new ArrayList<>();
        out.add("SanrOpt / 零画质损失优化 · 作者 Ansanr");
        out.add("总开关: " + (config().enabled ? "开" : "关")
                + " | 帧采样: " + config().diagnostics
                + " | 文本缓存: " + config().textLayoutCache);
        out.add("GPU 临时对象复用: 字形矩阵 " + (config().glyphMatrixScratch ? "开" : "关")
                + " | GUI 包围盒 " + (config().guiBoundsScratch ? "开" : "关")
                + " | 字形纹理 " + (config().glyphTextureScratch ? "开" : "关"));
        out.add("微优化: 展示框偏移 " + (config().itemFrameOffsetCache ? "开" : "关")
                + " | 物品 quad 拷贝 " + (config().quadListCopy ? "开" : "关")
                + " | 区块集合预扩容 " + (config().chunkTrackingPresize ? "开" : "关")
                + " | LTR 快路径 " + (config().bidiFastPath ? "开" : "关"));
        out.add("第三方补丁: MoreCulling 快速过滤 " + (config().moreCullingFilterPatch ? "开" : "关")
                + " | Morpher key " + (config().morpherKey ? "开" : "关")
                + " | Meteor Systems " + (config().meteorSystemsCache ? "开" : "关")
                + " | Lotus toast " + (config().lotusToastCache ? "开" : "关")
                + " | Chloride sort " + (config().chlorideSort ? "开" : "关")
                + " | Chloride borderless-only " + (config().chlorideBorderlessOnly ? "开" : "关")
                + " | Sodium cull " + (config().sodiumFaceCull ? "开" : "关")
                + " | Cell cache " + (config().halfmasaCellCache ? "开" : "关")
                + " | Xaero dims " + (config().xaeroDims ? "开" : "关")
                + " | TimeFmt " + (config().malilibTimeFmt ? "开" : "关")
                + " | Borderless " + (config().borderless ? "开" : "关")
                + " | CarbonIRIS " + (config().carbonIrisStubFix ? "开" : "关"));
        out.add(String.format("FPS %d | 帧 %.1f ms | P95 %.1f ms | 尖峰 %d 次 | 帧样本 %d",
                mc.getFps(), emaFrameMs, p95, spikeCount, frameCount));
        out.add(String.format("堆 %d MB | GC 累计 %d | GC/s %d | 实体 %d",
                usedHeapMb, gcCountTotal, gcDeltaPerSec, entityCount));
        out.add(String.format("粒子请求累计 %d | 每秒 %.0f", particleRequests, particleRatePerSec));
        out.add(String.format("文本宽度缓存: 命中 %d / 未命中 %d | 命中率 %.1f%% | 字体实例 %d",
                TextLayoutCache.hits(), TextLayoutCache.misses(),
                TextLayoutCache.hitRate() * 100, TextLayoutCache.cacheCount()));
        out.add("线程优先级: " + (config().threadPriority
                ? ThreadPriorityTuner.state() + "（只升不降，目标 " + config().renderThreadPriority + "）"
                : "关"));
        out.add("归因: " + guessCause(p95));
        out.add("渲染距离: " + mc.options.renderDistance().get()
                + " (本 mod 从不修改此项)");
        return out.toArray(new String[0]);
    }

    public static List<String> spikeLines() {
        synchronized (RECENT_SPIKES) {
            return new ArrayList<>(RECENT_SPIKES);
        }
    }
}
