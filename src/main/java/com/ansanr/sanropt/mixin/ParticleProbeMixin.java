package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptRuntime;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 只读粒子生成速率探针。
 *
 * 刻意不 cancellable、不 setReturnValue、不改任何参数：
 * 粒子数量、位置、生命周期保持和原版完全一致，画面不受影响。
 * 它只提供一个「粒子提交密集」的诊断信号，帮你判断要不要自己去装/调粒子相关 mod。
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleProbeMixin {

    @Inject(method = "createParticle", at = @At("HEAD"), require = 0)
    private void sanropt$onParticleRequest(ParticleOptions options,
                                           double x, double y, double z,
                                           double xd, double yd, double zd,
                                           CallbackInfoReturnable<Particle> cir) {
        SanrOptRuntime.onParticleRequest();
    }
}
