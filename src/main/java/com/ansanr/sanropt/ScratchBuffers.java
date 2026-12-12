package com.ansanr.sanropt;

import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fc;
import org.joml.Matrix4f;
import org.joml.Vector2f;

/**
 * 零画质损失热路径的复用对象与小工具。
 *
 * <p>全部是「数值/顺序不变，只少分配一次」：矩阵、包围盒向量、字形纹理设置、
 * 展示框方向偏移、物品四边形拷贝、区块跟踪集合预扩容。
 * 线程内状态一律用 ThreadLocal，跨线程不会互相踩。
 */
public final class ScratchBuffers {
    private static final ThreadLocal<Matrix4f> GLYPH_MATRIX =
            ThreadLocal.withInitial(Matrix4f::new);
    private static final ThreadLocal<Vector2f> BOUNDS_VECTOR =
            ThreadLocal.withInitial(Vector2f::new);
    private static final ThreadLocal<GlyphTextureCache> GLYPH_TEXTURE =
            ThreadLocal.withInitial(GlyphTextureCache::new);
    private static final Vec3[] ITEM_FRAME_OFFSETS = new Vec3[Direction.values().length];

    static {
        for (Direction direction : Direction.values()) {
            ITEM_FRAME_OFFSETS[direction.ordinal()] = new Vec3(
                    direction.getStepX() * 0.3F,
                    -0.25,
                    direction.getStepZ() * 0.3F);
        }
    }

    private ScratchBuffers() {
    }

    /** 等价于 {@code new Matrix4f().mul(pose)}，但复用当前线程的矩阵。 */
    public static Matrix4f glyphMatrix(Matrix3x2fc pose) {
        return GLYPH_MATRIX.get().identity().mul(pose);
    }

    /**
     * 等价于 {@code TextureSetup.singleTextureWithLightmap(texture, nearest)}，
     * 但同一组纹理/采样器引用不变时复用同一个 record。
     */
    public static TextureSetup glyphTextureSetup(
            GpuTextureView texture,
            GpuTextureView lightmap,
            GpuSampler nearest,
            GpuSampler linear) {
        GlyphTextureCache cache = GLYPH_TEXTURE.get();
        if (cache.setup == null
                || cache.texture != texture
                || cache.lightmap != lightmap
                || cache.nearest != nearest
                || cache.linear != linear) {
            cache.texture = texture;
            cache.lightmap = lightmap;
            cache.nearest = nearest;
            cache.linear = linear;
            // 原版 singleTextureWithLightmap 的字段顺序：
            // (texure0, texure1, texure2, sampler0, sampler1, sampler2)
            cache.setup = new TextureSetup(texture, null, lightmap, nearest, null, linear);
        }
        return cache.setup;
    }

    /** 等价于 {@link ScreenRectangle#transformMaxBounds(Matrix3x2fc)}。 */
    public static ScreenRectangle transformMaxBounds(ScreenRectangle rect, Matrix3x2fc matrix) {
        return transformMaxBounds(rect.left(), rect.top(), rect.right(), rect.bottom(), matrix);
    }

    /**
     * 直接从四个整数坐标算变换后的最大包围盒，省掉原版
     * {@code new ScreenRectangle(x0, y0, w, h)} 这个中间对象。
     */
    public static ScreenRectangle transformMaxBounds(
            int x0, int y0, int x1, int y1, Matrix3x2fc matrix) {
        Vector2f v = BOUNDS_VECTOR.get();

        matrix.transformPosition(x0, y0, v);
        float minX = v.x;
        float maxX = v.x;
        float minY = v.y;
        float maxY = v.y;

        matrix.transformPosition(x1, y0, v);
        minX = Math.min(minX, v.x);
        maxX = Math.max(maxX, v.x);
        minY = Math.min(minY, v.y);
        maxY = Math.max(maxY, v.y);

        matrix.transformPosition(x0, y1, v);
        minX = Math.min(minX, v.x);
        maxX = Math.max(maxX, v.x);
        minY = Math.min(minY, v.y);
        maxY = Math.max(maxY, v.y);

        matrix.transformPosition(x1, y1, v);
        minX = Math.min(minX, v.x);
        maxX = Math.max(maxX, v.x);
        minY = Math.min(minY, v.y);
        maxY = Math.max(maxY, v.y);

        return new ScreenRectangle(
                Mth.floor(minX),
                Mth.floor(minY),
                Mth.ceil(maxX - minX),
                Mth.ceil(maxY - minY));
    }

    /** 展示框渲染偏移只取决于方向；Vec3 不可变，按方向共享。 */
    public static Vec3 itemFrameOffset(Direction direction) {
        return ITEM_FRAME_OFFSETS[direction.ordinal()];
    }

    /** 与 {@code camera.distanceTo(new Vec3(fx, fy, fz))} 逐位一致，但不分配 Vec3。 */
    public static double distanceTo(Vec3 camera, double fx, double fy, double fz) {
        double xd = fx - camera.x;
        double yd = fy - camera.y;
        double zd = fz - camera.z;
        return Math.sqrt(xd * xd + yd * yd + zd * zd);
    }

    /**
     * MoreCulling 的 quads × directions 双层过滤，改成方向 bitmask + 单遍扫描。
     * 元素顺序与原版完全一致。
     */
    public static List<BakedQuad> filterQuads(List<BakedQuad> quads, Direction[] directions) {
        int mask = 0;
        for (Direction direction : directions) {
            mask |= 1 << direction.ordinal();
        }
        List<BakedQuad> filtered = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) {
            if ((mask & (1 << quad.direction().ordinal())) != 0) {
                filtered.add(quad);
            }
        }
        return filtered;
    }

    /**
     * 等价于 {@code dst.addAll(src)}，但避免
     * {@code ArrayList.addAll(Collection)} 内部先 {@code src.toArray()} 的一次数组分配。
     */
    public static <T> boolean addAllNoCopy(List<T> dst, Collection<? extends T> src) {
        if (src.isEmpty()) {
            return false;
        }
        if (dst instanceof ArrayList<?>) {
            @SuppressWarnings("unchecked")
            ArrayList<T> arrayList = (ArrayList<T>) dst;
            arrayList.ensureCapacity(arrayList.size() + src.size());
        }
        for (T element : src) {
            dst.add(element);
        }
        return true;
    }

    /**
     * 客户端区块跟踪集合在首次加载时会反复 rehash；按视距一次性预扩容。
     * 只改容量，不改任何集合内容或可见性判断。
     */
    public static void presizeChunkSets(
            int viewRange,
            LongOpenHashSet[] addedEmptySections,
            LongOpenHashSet[] removedEmptySections,
            LongOpenHashSet[] addedLoadedChunks,
            LongOpenHashSet[] removedLoadedChunks) {
        int chunks = Math.max(16, viewRange * viewRange);
        int sections = Math.max(16, Math.min(1 << 20, chunks * 8));
        for (int i = 0; i < 2; i++) {
            ensureCapacity(addedEmptySections[i], sections);
            ensureCapacity(removedEmptySections[i], sections);
            ensureCapacity(addedLoadedChunks[i], chunks);
            ensureCapacity(removedLoadedChunks[i], chunks);
        }
    }

    private static void ensureCapacity(LongOpenHashSet set, int expected) {
        if (set != null) {
            set.ensureCapacity(expected);
        }
    }

    private static final class GlyphTextureCache {
        private GpuTextureView texture;
        private GpuTextureView lightmap;
        private GpuSampler nearest;
        private GpuSampler linear;
        private TextureSetup setup;
    }
}
