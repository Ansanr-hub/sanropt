package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.micaftic.morpher.client.entity.GeoEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Objects;

/**
 * Morpher 的 GeoEntity.setModelId 不比较新旧 id，无条件 refreshModel()：
 *   this.modelId = newId; refreshModel();
 * 而 refreshModel -> initAnimationControllers -> AnimatableEntity.reset()，
 * reset 会把 seekTime 归零、清空 currentModel/animationMap/manager/physicsManager。
 *
 * 假人（FakePlayerModel）每 tick 都会用同一个 modelId 调 setModelId，
 * 于是模型每 tick 被完整重置：动画永远停在第 0 帧，且每 tick 重建一批对象。
 *
 * 这里只做「同 id 且已加载则跳过」。模型真的换了（id 不同）或尚未加载时行为不变，
 * 因此不改变最终画面，只去掉无意义的重复刷新。
 */
@Mixin(GeoEntity.class)
public abstract class MorpherModelIdDedupMixin {

    @Shadow
    private String modelId;

    @Shadow
    protected boolean loaded;

    @Inject(method = "setModelId", at = @At("HEAD"), cancellable = true, require = 0)
    private void sanropt$skipSameModelId(String id, CallbackInfo ci) {
        if (!sanropt$dedupOn()) {
            return;
        }
        // 已加载且 id 未变：重复刷新没有任何收益，只会把动画重置回起点
        if (loaded && Objects.equals(id, modelId)) {
            ci.cancel();
        }
    }

    private static boolean sanropt$dedupOn() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.morpherModelDedup;
    }
}
