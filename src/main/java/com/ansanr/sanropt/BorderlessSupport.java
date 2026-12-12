package com.ansanr.sanropt;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/** 从 Chloride 移植的最小无边框实现，只保留窗口模式逻辑，不带任何实体渲染钩子。 */
public final class BorderlessSupport {
    public enum Mode {
        WINDOWED,
        BORDERLESS,
        FULLSCREEN,
        EXCLUSIVE_FULLSCREEN;

        public static Mode parse(String name, Mode fallback) {
            if (name != null) {
                for (Mode mode : values()) {
                    if (mode.name().equalsIgnoreCase(name)) {
                        return mode;
                    }
                }
            }
            return fallback;
        }

        public static Mode nextOf(Mode current) {
            return switch (current) {
                case WINDOWED -> BORDERLESS;
                case BORDERLESS -> FULLSCREEN;
                case FULLSCREEN -> EXCLUSIVE_FULLSCREEN;
                case EXCLUSIVE_FULLSCREEN -> WINDOWED;
            };
        }

        public static Mode nextBorderless(Mode current) {
            return current == WINDOWED ? BORDERLESS : WINDOWED;
        }

        public static Mode nextFullscreen(Mode current) {
            return current == WINDOWED ? FULLSCREEN : WINDOWED;
        }

        public boolean isBorderless() {
            return this == BORDERLESS;
        }
    }

    private static Mode configured() {
        SanrOptConfig config = SanrOptRuntime.config();
        return Mode.parse(config == null ? null : config.borderlessMode, Mode.BORDERLESS);
    }

    private static boolean heightFix() {
        SanrOptConfig config = SanrOptRuntime.config();
        return config == null || config.borderlessHeightFix;
    }

    public static volatile Mode previousMode = Mode.WINDOWED;

    public static void reload() {
        if (!enabled()) {
            return;
        }
        setFullScreenMode(configured());
    }

    public static void toggleF11() {
        SanrOptConfig config = SanrOptRuntime.config();
        String attach = config == null ? "ATTACH" : config.borderlessF11Mode;
        Mode mode = configured();
        Mode next = switch (attach == null ? "ATTACH" : attach.toUpperCase()) {
            case "REPLACE" -> Mode.nextBorderless(mode);
            case "OFF" -> Mode.nextFullscreen(mode);
            default -> Mode.nextOf(mode);
        };
        setFullScreenMode(next);
    }

    public static void setFullScreenMode(Mode value) {
        Minecraft client = Minecraft.getInstance();
        Options options = client.options;
        Window window = client.getWindow();
        previousMode = configured();
        options.fullscreen().set(value != Mode.WINDOWED);
        options.exclusiveFullscreen().set(value == Mode.EXCLUSIVE_FULLSCREEN);
        if (window.isFullscreen() != options.fullscreen().get()) {
            window.toggleFullScreen();
            options.fullscreen().set(window.isFullscreen());
        } else if (options.fullscreen().get()) {
            window.changeFullscreenVideoMode();
        }
        previousMode = value;
    }

    public static boolean enabled() {
        SanrOptConfig config = SanrOptRuntime.config();
        return config != null && config.enabled && config.borderless;
    }

    public static boolean configuredBorderless() {
        return enabled() && configured().isBorderless();
    }

    private BorderlessSupport() {
    }
}
