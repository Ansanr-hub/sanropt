package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.micaftic.morpher.client.entity.GeoEntity;
import com.micaftic.morpher.geckolib3.core.event.predicate.AnimationEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.Future;

/**
 * Morpher 的死锁点：
 *   PeerMotionSync.tick 在 synchronized(PeerMotionSync.class) 内调用
 *   PlayerCapability.advanceCloudMotion -> GeoEntity.processAnimationImpl
 *   -> awaitAsyncResult -> modelFuture.get()（无超时）。
 *
 * 异步动画任务走 BACKGROUND 池（2 线程 / 队列 256）。开局域网后每个玩家模型
 * 都会提交任务，队列一旦堆积，主线程就持着类锁无限等待，画面停在最后一帧。
 *
 * 这里把 awaitAsyncResult 改成「非阻塞轮询」：
 *   - 任务已完成：取结果并清空 modelFuture（与原逻辑一致）
 *   - 任务未完成：立即返回 null，保留 modelFuture，下一帧再看
 * 主线程不再等待 -> 类锁立即释放 -> 后台任务能正常拿到锁跑完。
 * 不设置任何时限，也不取消任务。
 */
@Mixin(GeoEntity.class)
public abstract class MorpherAwaitNonBlockingMixin {

    @Shadow
    private Future<AnimationEvent<?>> modelFuture;

    @Inject(method = "awaitAsyncResult", at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$nonBlockingAwait(CallbackInfoReturnable<AnimationEvent<?>> cir) {
        if (!sanropt$awaitOn()) {
            return;
        }

        Future<AnimationEvent<?>> future = this.modelFuture;
        if (future == null) {
            cir.setReturnValue(null);
            return;
        }

        if (!future.isDone()) {
            // 还没算完：不等待，保留 future，让调用方本帧跳过动画
            cir.setReturnValue(null);
            return;
        }

        AnimationEvent<?> result = null;
        try {
            result = future.get();
        } catch (Throwable ignored) {
        }
        this.modelFuture = null;
        cir.setReturnValue(result);
    }

    private static boolean sanropt$awaitOn() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.morpherAwaitNonBlocking;
    }
}
