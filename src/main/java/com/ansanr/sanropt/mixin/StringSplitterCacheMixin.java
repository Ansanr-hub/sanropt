package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.TextLayoutCache;
import net.minecraft.client.StringSplitter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 缓存 StringSplitter.stringWidth(String) 的结果。
 *
 * 用完整描述符限定目标：这个类还有 stringWidth(FormattedText) 和
 * stringWidth(FormattedCharSequence) 两个重载，用裸方法名会误匹配。
 * 只处理 String 版，因为 FormattedText / FormattedCharSequence 可能是可变对象，
 * 拿它们当 key 不安全。
 *
 * 这个注入点在本机 127 个 mod 里没有任何一个占用（Font / GuiGraphics / Glyph /
 * ChatComponent 已被 sodium、ImmediatelyFast、Meteor 等十几个 mod 抢过）。
 *
 * 返回值是同一个 float -> 文本宽度、换行位置、tooltip 排版全部保持原版，
 * 输出像素完全一致。所有注入 require=0，26.3 改签名只会静默失效。
 */
@Mixin(StringSplitter.class)
public abstract class StringSplitterCacheMixin {

    @Inject(method = "stringWidth(Ljava/lang/String;)F", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void sanropt$cachedStringWidth(String text, CallbackInfoReturnable<Float> cir) {
        if (!enabled() || !TextLayoutCache.shouldCache(text)) {
            return;
        }
        Float cached = TextLayoutCache.get((StringSplitter) (Object) this, text);
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "stringWidth(Ljava/lang/String;)F", at = @At("RETURN"), require = 0)
    private void sanropt$recordStringWidth(String text, CallbackInfoReturnable<Float> cir) {
        if (!enabled() || !TextLayoutCache.shouldCache(text)) {
            return;
        }
        TextLayoutCache.put((StringSplitter) (Object) this, text, cir.getReturnValue());
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.textLayoutCache;
    }
}
