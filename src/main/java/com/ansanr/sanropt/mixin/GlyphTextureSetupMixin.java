package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 每个字形都 singleTextureWithLightmap 会新建 record；按纹理引用复用。 */
@Mixin(GlyphRenderState.class)
public abstract class GlyphTextureSetupMixin {

    @Inject(method = "textureSetup", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$textureSetupCached(CallbackInfoReturnable<TextureSetup> cir) {
        if (!textureEnabled()) {
            return;
        }
        GlyphRenderState self = (GlyphRenderState) (Object) this;
        GpuTextureView texture = self.renderable().textureView();
        GpuTextureView lightmap = Minecraft.getInstance().gameRenderer.lightmap();
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        cir.setReturnValue(ScratchBuffers.glyphTextureSetup(texture, lightmap, nearest, linear));
    }

    private static boolean textureEnabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.glyphTextureScratch;
    }
}
