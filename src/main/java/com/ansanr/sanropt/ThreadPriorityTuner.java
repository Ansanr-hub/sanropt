package com.ansanr.sanropt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 线程优先级调度 —— 这一项不是缓存，是 CPU 调度层面的调优。
 *
 * 重要前提（javap 核对 26.2 字节码得到的事实）：
 *   Minecraft 构造函数里就写了
 *     if (Runtime.getRuntime().availableProcessors() > 4) gameThread.setPriority(10);
 *   也就是说 8 逻辑核以上的机器，原版渲染线程**本来就是 10（最高）**。
 *   MinecraftServer 同样在 >4 核时把服务端线程设为 8。
 *
 * 所以这里的规则是「**只升不降**」：
 *   目标值 <= 当前值 → 不动。绝不把原版已经拉满的线程降下来。
 *   在 4 核及以下的机器上原版不会提优先级，这时才由本 mod 补上。
 *
 * 为什么不是缓存：没有任何计算结果被保存或复用，渲染输出、tick 顺序、
 * 数据内容全部不变，只改操作系统层面的调度顺序。
 *
 * 硬性约束：不碰任何视频设置，不写 options.txt，不改动画面内容。
 */
public final class ThreadPriorityTuner {
    /** 每秒核对一次，够快能纠回被别人改掉的优先级，又不至于每 tick 取优先级。 */
    private static final long CHECK_INTERVAL_NS = 1_000_000_000L;

    /** 记录被我们改动过的线程及其原值，关闭时精确还原（而不是一律设成 5）。 */
    private static final Map<Thread, Integer> ORIGINALS = Collections.synchronizedMap(new WeakHashMap<>());

    private static long lastCheckNs = 0L;
    private static volatile String state = "未生效";

    private ThreadPriorityTuner() {
    }

    public static void onClientTick(Minecraft mc) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (mc == null || c == null) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastCheckNs < CHECK_INTERVAL_NS) {
            return;
        }
        lastCheckNs = now;

        if (!c.enabled || !c.threadPriority) {
            restore();
            state = "未启用";
            return;
        }

        Thread render = Thread.currentThread();
        boolean renderChanged = apply(render, c.renderThreadPriority);

        Thread serverThread = null;
        boolean serverChanged = false;
        try {
            IntegratedServer server = mc.getSingleplayerServer();
            if (server != null) {
                serverThread = server.getRunningThread();
            }
        } catch (Throwable ignored) {
            // 多人游戏 / 服务器尚未启动时拿不到，属正常情况
        }
        if (serverThread != null && serverThread != render) {
            serverChanged = apply(serverThread, c.serverThreadPriority);
        }

        state = describe(render, renderChanged)
                + (serverThread == null ? " / 服务端 —" : " / 服务端 " + describe(serverThread, serverChanged));
    }

    public static String state() {
        return state;
    }

    /**
     * 只在「目标值更高」时才提优先级，绝不下调。
     *
     * @return 是否真的发生了修改
     */
    private static boolean apply(Thread thread, int target) {
        if (thread == null || target <= 0) {
            return false;
        }
        try {
            int current = thread.getPriority();
            if (current >= target) {
                // 原版已经给到更高（例如渲染线程 10），保持原样
                return false;
            }
            ORIGINALS.putIfAbsent(thread, current);
            thread.setPriority(target);
            SanrOpt.log("线程优先级: " + thread.getName() + " " + current + " -> " + thread.getPriority());
            return true;
        } catch (Throwable t) {
            SanrOpt.debug("线程优先级设置失败: %s", t.toString());
            return false;
        }
    }

    /** 只还原我们真正改过的线程，没改过的一个都不碰。 */
    private static void restore() {
        synchronized (ORIGINALS) {
            if (ORIGINALS.isEmpty()) {
                return;
            }
            for (Map.Entry<Thread, Integer> e : ORIGINALS.entrySet()) {
                Thread t = e.getKey();
                Integer original = e.getValue();
                if (t == null || original == null) {
                    continue;
                }
                try {
                    if (t.getPriority() != original) {
                        t.setPriority(original);
                        SanrOpt.log("线程优先级: " + t.getName() + " 已还原为 " + original);
                    }
                } catch (Throwable ignored) {
                }
            }
            ORIGINALS.clear();
        }
    }

    private static String describe(Thread thread, boolean changed) {
        int p = -1;
        try {
            p = thread.getPriority();
        } catch (Throwable ignored) {
        }
        return p + (changed ? "(已提升)" : "(未改)");
    }
}
