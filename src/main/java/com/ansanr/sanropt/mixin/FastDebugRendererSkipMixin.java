package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.DebugRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 没有开启任何 F3 调试渲染器时，跳过整个 {@code emitGizmos}。
 * <p>
 * 26.2 的 {@code emitGizmos} 在遍历列表之前就先调
 * {@code connection.createDebugValueAccess()}，而它内部是
 * {@code new ClientDebugSubscriber$1(...)}——<b>每帧一个新对象</b>，
 * 即使 F3 关着、没有任何调试渲染器。
 * <p>
 * 这里只在「列表为空」且「调试项版本号未变」时跳过：
 * 用户开启某个 F3 调试项时版本号会变，此时放行给原版，由它刷新渲染器列表。
 * 因此 F3 调试渲染器照常工作，只是空闲帧不再分配对象。
 */
@Mixin(DebugRenderer.class)
public abstract class FastDebugRendererSkipMixin {

    @Shadow
    @Final
    private List<DebugRenderer.SimpleDebugRenderer> renderers;

    @Shadow
    private long lastDebugEntriesVersion;

    @Inject(method = "emitGizmos", at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$skipWhenIdle(Frustum frustum, double camX, double camY, double camZ,
                                      float partialTick, CallbackInfo ci) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.enabled || !c.fastDebugRendererSkip) {
            return;
        }
        if (!this.renderers.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.debugEntries == null
                || mc.debugEntries.getCurrentlyEnabledVersion() != this.lastDebugEntriesVersion) {
            return; // 版本变化时必须放行，让原版刷新列表
        }
        ci.cancel();
    }
}
