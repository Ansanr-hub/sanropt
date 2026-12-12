package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptRuntime;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 帧时间采样（只读）。
 *
 * 历史：这里原本还缓存过 Minecraft.getFps() 和 Options.getEffectiveRenderDistance()。
 * JFR 分配采样 + 字节码核对证明那是**负优化**：
 *   Minecraft.getFps()                   = return fps;              （一次静态字段读）
 *   Options.getEffectiveRenderDistance() = 几次字段读 + Math.min   （本来就很便宜）
 *   OptionInstance.get()                 = return value;           （一次字段读）
 * 给它们加 @Inject 后，每次调用都要多一次注入分派，缓存命中路径也比原方法更贵。
 * 所以缓存已全部删除，本 mixin 只保留每帧一次的只读采样。
 *
 * 所有注入 require = 0：即使 26.x 后续版本改了方法名，也只是静默失效，不会启动崩溃。
 * 坑 14：mixin 类里绝不声明 public static 字段，状态全部放在 SanrOptRuntime。
 */
@Mixin(Minecraft.class)
public abstract class FrameSampleMixin {

    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void sanropt$sampleFrame(CallbackInfo ci) {
        SanrOptRuntime.onFrame(Minecraft.getInstance());
    }
}
