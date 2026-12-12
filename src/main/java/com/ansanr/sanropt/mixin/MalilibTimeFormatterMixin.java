package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ThirdPartySupport;
import fi.dy.masa.malilib.util.time.formatter.TimeFmtRegular;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** malilib 每次 new TimeFmtRegular 都 DateTimeFormatter.ofPattern；按 pattern+locale 缓存。 */
@Mixin(TimeFmtRegular.class)
public abstract class MalilibTimeFormatterMixin {

    @Redirect(method = "<init>",
            at = @At(value = "INVOKE",
                    target = "Ljava/time/format/DateTimeFormatter;ofPattern(Ljava/lang/String;Ljava/util/Locale;)Ljava/time/format/DateTimeFormatter;"),
            require = 0)
    private static DateTimeFormatter sanropt$cachedFormatter(String pattern, Locale locale) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.enabled || !c.malilibTimeFmt) {
            return DateTimeFormatter.ofPattern(pattern, locale);
        }
        return ThirdPartySupport.dateTimeFormatter(pattern, locale);
    }
}
