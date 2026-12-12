package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 关闭 Meteor 标题界面的追加包更新检查。
 *
 * TitleScreenCredits.init() 会先建好作者名单，再把「逐个 addon 请求
 * GitHub branches 接口」的循环丢进 MeteorExecutor。这里只取消那个异步循环
 * （lambda$init$1），作者名与排序照样保留，只是不再发请求、不再打
 * 「Could not fetch updates for addon ...」这类日志。
 *
 * 注意：lambda 序号由编译器生成，Meteor 更新后可能变化；
 * require = 0 时若名字对不上会静默跳过（最多是日志重新出现，不会崩）。
 */
@Mixin(targets = "meteordevelopment.meteorclient.utils.player.TitleScreenCredits", remap = false)
public abstract class MeteorTitleCreditsUpdateMixin {

    @Inject(method = "lambda$init$1", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$skipAddonUpdateLoop(CallbackInfo ci) {
        SanrOptConfig cfg = SanrOptRuntime.config();
        if (cfg != null && cfg.enabled && cfg.disableUpdateChecks) {
            ci.cancel();
        }
    }
}
