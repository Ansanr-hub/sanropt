package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.StartupTimer;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 主菜单出现时打点。
 * <p>
 * 挂在构造器而不是 {@code setScreenAndShow}：PCL 的「直接进服」会跳过主菜单，
 * 但只要主菜单被创建过就能记录；三个构造器都会被匹配。
 */
@Mixin(TitleScreen.class)
public abstract class StartupTitleMixin {

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void sanropt$markTitleScreen(CallbackInfo ci) {
        StartupTimer.markTitleScreen();
    }
}
