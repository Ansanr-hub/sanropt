package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.micaftic.morpher.capability.PlayerCapability;
import com.micaftic.morpher.geckolib3.core.AnimatableEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * Morpher 锁顺序死锁（会让游戏画面永久停在最后一帧）：
 *
 *   Render thread : PeerMotionSync.tick           持有 PeerMotionSync.class
 *                     -> GeoEntity.processAnimationImpl
 *                     -> AnimationProcessor.execute    等 AnimationProcessor 实例锁
 *
 *   SM-BACKGROUND : AnimationProcessor.tickAnimation 持有 AnimationProcessor 实例锁
 *                     -> AnimationControllerRuntime.transitionToEntry
 *                     -> ClientMotionSources.controller
 *                     -> PeerMotionSync.controller      等 PeerMotionSync.class
 *
 * 两边交叉等待，主线程永久 BLOCKED。
 *
 * 注意：不能注入 PeerMotionSync.controller 的 HEAD。该方法是
 * {@code public static synchronized}，类锁在方法体之前就已获取，
 * HEAD 注入要等锁到手才会执行，因此那种写法永远救不了这个死锁。
 *
 * 正确做法是在调用方 ClientMotionSources（非同步）拦下：
 * 后台线程不去碰 PeerMotionSync，就不会尝试获取类锁，锁环自然断开。
 * 主线程仍会正常注册控制器，因此画面表现基本不变。
 */
@Mixin(targets = "com.micaftic.morpher.client.motion.ClientMotionSources")
public abstract class MorpherMotionSourceGuardMixin {

    /** 是否是 Morpher 自己的后台工作线程（线程名形如 SM-BACKGROUND-2）。 */
    private static boolean sanropt$isWorkerThread() {
        String name = Thread.currentThread().getName();
        return name != null && name.startsWith("SM-");
    }

    private static boolean sanropt$guardOn() {
        SanrOptConfig cfg = SanrOptRuntime.config();
        return cfg == null || (cfg.enabled && cfg.morpherMotionGuard);
    }

    @Inject(method = "controller", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$guardController(AnimatableEntity<?> entity, String name, String animation,
                                                long startMs, Map<String, Float> params, CallbackInfo ci) {
        if (sanropt$guardOn() && sanropt$isWorkerThread()) {
            ci.cancel();
        }
    }

    @Inject(method = "play", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$guardPlay(AnimatableEntity<?> entity, String name, CallbackInfo ci) {
        if (sanropt$guardOn() && sanropt$isWorkerThread()) {
            ci.cancel();
        }
    }

    @Inject(method = "stop", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$guardStop(AnimatableEntity<?> entity, CallbackInfo ci) {
        if (sanropt$guardOn() && sanropt$isWorkerThread()) {
            ci.cancel();
        }
    }

    @Inject(method = "expression", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$guardExpression(AnimatableEntity<?> entity, String expression,
                                                List<Float> values, CallbackInfo ci) {
        if (sanropt$guardOn() && sanropt$isWorkerThread()) {
            ci.cancel();
        }
    }

    @Inject(method = "roaming", at = @At("HEAD"), cancellable = true, require = 0)
    private static void sanropt$guardRoaming(PlayerCapability capability, Map<String, Float> values, CallbackInfo ci) {
        if (sanropt$guardOn() && sanropt$isWorkerThread()) {
            ci.cancel();
        }
    }
}
