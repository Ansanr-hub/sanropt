package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 物品模型每层调用 {@code layer.prepareQuadList().addAll(quads.getAll())}。
 * ArrayList.addAll(Collection) 会先 {@code src.toArray()} 建一份中间数组；
 * 改成预扩容后逐个 add，顺序和内容完全相同。
 */
@Mixin(CuboidItemModelWrapper.class)
public abstract class QuadListCopyMixin {

    @Redirect(method = "update",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/List;addAll(Ljava/util/Collection;)Z"),
            require = 0)
    private static boolean sanropt$addAllNoCopy(
            List<BakedQuad> dst, Collection<? extends BakedQuad> src) {
        if (!enabled()) {
            return dst.addAll(src);
        }
        return ScratchBuffers.addAllNoCopy(dst, src);
    }

    private static boolean enabled() {
        SanrOptConfig c = SanrOptRuntime.config();
        return c != null && c.enabled && c.quadListCopy;
    }
}
