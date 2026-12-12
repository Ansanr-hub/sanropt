package com.ansanr.sanropt;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public final class SanrOptClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        StartupTimer.markClientInit();
        SanrOptRuntime.init(SanrOptConfig.load());

        // 日志本身也要尽早处理：放在所有事件注册之前。
        try {
            LogFilter.load();
            AsyncLog.applyIfEnabled();
            // 没开异步日志时，过滤直接挂在 root 的 appender 上（并且要过滤开关是开的）。
            SanrOptConfig cfg = SanrOptRuntime.config();
            if (cfg != null && cfg.logFilter && !AsyncLog.isInstalled()) {
                LogFilter.attachToRoot();
            }
        } catch (Throwable t) {
            SanrOpt.LOGGER.warn("[SanrOpt] 日志处理初始化异常，已跳过: {}", t.toString());
        }

        ClientTickEvents.END_CLIENT_TICK.register(SanrOptRuntime::onClientTick);
        // 与诊断解耦：诊断关掉时线程优先级调度仍然生效。
        ClientTickEvents.END_CLIENT_TICK.register(ThreadPriorityTuner::onClientTick);

        // 不在屏幕上显示任何东西：诊断只能通过 /sanropt 主动查询。
        // 命令属于可选功能：即使 Fabric API 某模块版本对不上，也只退化成「不能用命令」，
        // 绝不能让本 mod 把游戏启动拖崩。
        try {
            ClientCommandRegistrationCallback.EVENT.register(SanrOptCommand::register);
        } catch (Throwable t) {
            SanrOpt.LOGGER.warn("[SanrOpt] 命令注册失败，已跳过: {}", t.toString());
        }

        SanrOpt.log("已加载 · 零画质损失模式（从不修改视频设置 / options.txt）");
    }
}
