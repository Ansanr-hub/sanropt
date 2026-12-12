package com.ansanr.sanropt;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 启动耗时打点。
 * <p>
 * 以「进程被操作系统创建的时刻」为 0 点，记录三个阶段：
 * preLaunch（Mixin 之前）、客户端初始化（mod 入口）、主菜单出现。
 * 三个值都是「自进程启动经过的毫秒数」，可以直接和启动器/秒表对比。
 * <p>
 * 只读时间戳，不参与任何渲染或游戏逻辑。
 */
public final class StartupTimer {

    private static final Logger LOG = LoggerFactory.getLogger("SanrOpt");
    private static final long PROCESS_START = resolveProcessStart();

    private static volatile long preLaunchMs;
    private static volatile long clientInitMs;
    private static volatile long titleMs;
    private static volatile long firstFrameMs;
    private static volatile long jvmUptimeAtPreLaunch = -1L;

    private StartupTimer() {
    }

    public static void markPreLaunch() {
        if (preLaunchMs == 0L) {
            preLaunchMs = elapsed();
            try {
                jvmUptimeAtPreLaunch = java.lang.management.ManagementFactory
                        .getRuntimeMXBean().getUptime();
            } catch (Throwable ignored) {
                jvmUptimeAtPreLaunch = -1L;
            }
        }
    }

    public static void markClientInit() {
        if (clientInitMs == 0L) {
            clientInitMs = elapsed();
        }
    }

    public static void markTitleScreen() {
        if (titleMs != 0L) {
            return;
        }
        titleMs = elapsed();
        LOG.info("[SanrOpt] 启动耗时: preLaunch {} ms · 客户端初始化 {} ms · 主菜单 {} ms（均自进程启动）",
                preLaunchMs, clientInitMs, titleMs);
    }

    /** 第一帧真正画出来时打点（不依赖是否经过主菜单，PCL 直接进服也有效）。 */
    public static void markFirstFrame() {
        if (firstFrameMs != 0L) {
            return;
        }
        firstFrameMs = elapsed();
        LOG.info("[SanrOpt] 启动耗时补充: 首帧 {} ms · preLaunch 时 JVM 已运行 {} ms · 主菜单 {}",
                firstFrameMs, jvmUptimeAtPreLaunch, titleMs <= 0L ? "未经过" : titleMs + " ms");
    }

    /** 供 /sanr startup 输出。 */
    public static String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("preLaunch ").append(fmt(preLaunchMs))
                .append(" · 客户端初始化 ").append(fmt(clientInitMs))
                .append(" · 主菜单 ").append(fmt(titleMs))
                .append(" · 首帧 ").append(fmt(firstFrameMs))
                .append(" · preLaunch时JVM ").append(fmt(jvmUptimeAtPreLaunch));
        Path pso = psoFile();
        if (Files.isRegularFile(pso)) {
            try {
                long size = Files.size(pso);
                sb.append(" · PSO 缓存 ").append(size / 1024L).append(" KB");
            } catch (Throwable ignored) {
                // 读不到大小就不显示
            }
        } else {
            sb.append(" · PSO 缓存 无");
        }
        return sb.toString();
    }

    public static long titleMs() {
        return titleMs;
    }

    private static String fmt(long ms) {
        return ms <= 0L ? "未记录" : ms + " ms";
    }

    private static long elapsed() {
        return System.currentTimeMillis() - PROCESS_START;
    }

    private static Path psoFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("sanropt-pso.bin");
    }

    private static long resolveProcessStart() {
        try {
            return ProcessHandle.current().info().startInstant()
                    .map(java.time.Instant::toEpochMilli)
                    .orElseGet(StartupTimer::fallbackStart);
        } catch (Throwable t) {
            return fallbackStart();
        }
    }

    private static long fallbackStart() {
        return System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getUptime();
    }
}
