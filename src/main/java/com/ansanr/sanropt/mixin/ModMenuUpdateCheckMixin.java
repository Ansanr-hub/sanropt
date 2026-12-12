package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 关闭 ModMenu 的模组更新检查。
 *
 * ModMenu 在初始化后会把「每个已装 mod」的更新检查丢进 nonCriticalIoPool，
 * 再为每个 mod 起一个线程请求 Modrinth（你装了 100+ 个 mod，就是上百个请求）。
 * 这些都在后台线程，不影响启动耗时，但会占用网络与线程、刷日志。
 *
 * 关闭后：Mod 列表里不再显示「有更新」的标记；其余功能不受影响。
 * 用 targets 字符串引用，避免编译期依赖 ModMenu；require = 0 保证没装时静默跳过。
 */
@Mixin(targets = "com.terraformersmc.modmenu.util.UpdateCheckerUtil", remap = false)
public abstract class ModMenuUpdateCheckMixin {

    @Inject(method = "checkForUpdates", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$skipUpdateCheck(CallbackInfo ci) {
        SanrOptConfig cfg = SanrOptRuntime.config();
        if (cfg != null && cfg.enabled && cfg.disableUpdateChecks) {
            ci.cancel();
        }
    }
}
