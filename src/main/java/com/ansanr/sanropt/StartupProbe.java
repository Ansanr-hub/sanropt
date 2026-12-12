package com.ansanr.sanropt;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** 最早的可用入口：Mixin 应用之前，用来打第一个时间点。 */
public final class StartupProbe implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        StartupTimer.markPreLaunch();
    }
}
