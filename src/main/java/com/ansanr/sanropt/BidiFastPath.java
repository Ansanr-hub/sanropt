package com.ansanr.sanropt;

import com.ibm.icu.lang.UCharacter;
import com.ibm.icu.text.ArabicShaping;
import com.ibm.icu.text.Bidi;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.SubStringSource;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/**
 * 纯 LTR 文本跳过 ICU {@link Bidi} 构造与逐 run 重排。
 *
 * <p>{@code Bidi.requiresBidi} 为 false 且语言默认方向为 LTR 时，
 * 视觉顺序就是逻辑顺序：原版 Bidi 也只会产出一个从 0 到 length 的 run，
 * 结果和 {@code source.substring(0, len, false)} 完全一致。
 * 这里仍然用与 {@code FormattedBidiReorder} 相同的 shape/mirror 参数构建
 * SubStringSource，所以样式分段、代理对、组合字符全部保留。
 *
 * <p>返回 null 表示「不适用」，mixin 直接让原版逻辑继续跑。
 */
public final class BidiFastPath {
    private BidiFastPath() {
    }

    public static @Nullable FormattedCharSequence tryReorder(
            FormattedText text, boolean defaultRightToLeft) {
        if (defaultRightToLeft) {
            return null;
        }
        SubStringSource source = SubStringSource.create(
                text, UCharacter::getMirror, BidiFastPath::shape);
        String plain = source.getPlainText();
        char[] chars = plain.toCharArray();
        if (Bidi.requiresBidi(chars, 0, chars.length)) {
            return null;
        }
        return FormattedCharSequence.composite(
                source.substring(0, plain.length(), false));
    }

    /** 与 {@code FormattedBidiReorder.shape} 逐字一致。 */
    private static String shape(String text) {
        try {
            return new ArabicShaping(8).shape(text);
        } catch (Exception e) {
            return text;
        }
    }
}
