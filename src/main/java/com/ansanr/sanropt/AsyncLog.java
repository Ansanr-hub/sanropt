package com.ansanr.sanropt;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AsyncAppender;
import org.apache.logging.log4j.core.config.AppenderRef;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 异步日志：把 root logger 上现有的 appender（控制台 / latest.log 文件等）
 * 各包一层 log4j2 的 {@link AsyncAppender}。
 *
 * 原理和 Async Logger（decce6）一致，但不需要 LMAX Disruptor：
 * AsyncAppender 用的是 ArrayBlockingQueue，log4j-core 自带。
 *
 * 为什么有效：原版写日志是同步的，谁写谁等磁盘 I/O。某个 mod 在 tick 里刷日志时，
 * 阻塞直接落在渲染/服务端线程上。包成异步后，调用方只往队列里丢一条就返回，
 * 真正的 I/O 交给 log4j 的后台线程。
 *
 * 取舍（必须知道）：硬崩溃时队列里还没落盘的那几行会丢。
 * 所以默认关闭，排障期建议不要开。
 */
public final class AsyncLog {

    /** 队列容量。2048 条足够扛住一次日志暴涨，又不会占太多内存。 */
    private static final int BUFFER_SIZE = 2048;

    private record Wrapped(String originalName, Appender original, AsyncAppender async) {
    }

    private static final List<Wrapped> WRAPPED = new ArrayList<>();
    private static boolean installed = false;

    private AsyncLog() {
    }

    public static synchronized boolean isInstalled() {
        return installed;
    }

    /** 启动时按配置决定是否安装。任何异常都只记录，不影响游戏启动。 */
    public static void applyIfEnabled() {
        SanrOptConfig cfg = SanrOptRuntime.config();
        if (cfg == null || !cfg.enabled) {
            return;
        }
        if (cfg.asyncLogging) {
            install();
        }
    }

    /**
     * 把过滤器补挂到被包装的原始 appender 上。
     * 用于「异步日志已开启、之后才打开日志过滤」的场景：
     * 此时 root 上挂的是 AsyncAppender，attachToRoot 会跳过它们。
     */
    public static synchronized void attachFiltersToOriginals() {
        for (Wrapped w : WRAPPED) {
            LogFilter.attach(w.original());
        }
    }

    /** 运行时切换。返回是否处于目标状态。 */
    public static synchronized boolean setEnabled(boolean enabled) {
        if (enabled) {
            install();
            return installed;
        }
        uninstall();
        return true;
    }

    private static synchronized void install() {
        if (installed) {
            return;
        }

        try {
            LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
            Configuration configuration = ctx.getConfiguration();
            LoggerConfig root = configuration.getRootLogger();

            Map<String, Appender> current = new LinkedHashMap<>(root.getAppenders());
            if (current.isEmpty()) {
                SanrOpt.LOGGER.warn("[SanrOpt] 异步日志：root 上没有 appender，跳过");
                return;
            }

            for (Appender original : current.values()) {
                if (original instanceof AsyncAppender) {
                    continue;
                }

                String name = original.getName();
                AsyncAppender async = AsyncAppender.newBuilder()
                        .setName("sanropt-async-" + name)
                        .setConfiguration(configuration)
                        .setAppenderRefs(new AppenderRef[]{AppenderRef.createAppenderRef(name, null, null)})
                        .setBufferSize(BUFFER_SIZE)
                        // blocking=true：队列满时等，而不是丢日志。宁可慢一点也不要丢。
                        .setBlocking(true)
                        .setIgnoreExceptions(true)
                        .build();
                async.start();

                // 过滤器挂在「原始 appender」上：它由 log4j 的后台线程调用，
                // 所以过滤也在后台线程执行，调用方零开销（与 Async Logger 一致）。
                // 只有过滤开关打开时才挂。
                if (SanrOptRuntime.config() != null && SanrOptRuntime.config().logFilter) {
                    LogFilter.attach(original);
                }

                root.removeAppender(name);
                root.addAppender(async, null, null);
                WRAPPED.add(new Wrapped(name, original, async));
            }

            ctx.updateLoggers();
            installed = !WRAPPED.isEmpty();
            if (installed) {
                SanrOpt.LOGGER.info("[SanrOpt] 异步日志已启用（{} 个 appender）", WRAPPED.size());
            }
        } catch (Throwable t) {
            WRAPPED.clear();
            installed = false;
            SanrOpt.LOGGER.warn("[SanrOpt] 异步日志启用失败，保持原版同步日志: {}", t.toString());
        }
    }

    private static synchronized void uninstall() {
        if (!installed) {
            return;
        }

        try {
            LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
            Configuration configuration = ctx.getConfiguration();
            LoggerConfig root = configuration.getRootLogger();

            List<Wrapped> remaining = new ArrayList<>();
            for (Wrapped w : WRAPPED) {
                try {
                    root.removeAppender(w.async().getName());
                    root.addAppender(w.original(), null, null);
                    w.async().stop();
                } catch (Throwable ignored) {
                    // 还原失败的保留下来：下一次 uninstall 还能再试，而不是变成孤儿异步 appender
                    remaining.add(w);
                }
            }

            ctx.updateLoggers();

            WRAPPED.clear();
            WRAPPED.addAll(remaining);
            installed = !WRAPPED.isEmpty();
        } catch (Throwable t) {
            SanrOpt.LOGGER.warn("[SanrOpt] 异步日志关闭失败: {}", t.toString());
            installed = !WRAPPED.isEmpty();
        }
    }
}
