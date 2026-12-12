package com.ansanr.sanropt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 常量与日志。这个 mod 的硬性约束见 README：绝不修改任何视频设置。 */
public final class SanrOpt {
    public static final String MOD_ID = "sanropt";
    public static final String MOD_NAME = "SanrOpt";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_NAME);

    private SanrOpt() {
    }

    public static void log(String message) {
        LOGGER.info("[SanrOpt] {}", message);
    }

    public static void debug(String format, Object... args) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c != null && c.verbose) {
            LOGGER.info("[SanrOpt] {}", String.format(format, args));
        }
    }
}
