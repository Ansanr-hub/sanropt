package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.BidiFastPath;
import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import net.minecraft.client.resources.language.FormattedBidiReorder;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 纯 LTR 文本跳过 ICU Bidi 构造；RTL/控制符仍走原版。 */
@Mixin(FormattedBidiReorder.class)
public abstract class BidiFastPathMixin {

    @Inject(method = "reorder", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void sanropt$bidiFastPath(
            FormattedText text,
            boolean defaultRightToLeft,
            CallbackInfoReturnable<FormattedCharSequence> cir) {
        if (!enabled()) {
            return;
        }
        FormattedCharSequence fast = BidiFastPath.tryReorder(text, defaultRightToLeft);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.bidiFastPath;
    }
}
