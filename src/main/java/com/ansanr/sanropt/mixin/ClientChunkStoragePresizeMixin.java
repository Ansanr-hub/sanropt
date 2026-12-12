package com.ansanr.sanropt.mixin;

import com.ansanr.sanropt.SanrOptConfig;
import com.ansanr.sanropt.SanrOptRuntime;
import com.ansanr.sanropt.ScratchBuffers;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 区块跟踪集合按视距预扩容，避免初次加载/视距变更时反复 rehash。 */
@Mixin(targets = "net.minecraft.client.multiplayer.ClientChunkCache$Storage")
public abstract class ClientChunkStoragePresizeMixin {

    @Shadow @Final private int viewRange;
    @Shadow @Final private LongOpenHashSet[] addedEmptySections;
    @Shadow @Final private LongOpenHashSet[] removedEmptySections;
    @Shadow @Final private LongOpenHashSet[] addedLoadedChunks;
    @Shadow @Final private LongOpenHashSet[] removedLoadedChunks;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void sanropt$presizeChunkSets(CallbackInfo ci) {
        SanrOptConfig c = SanrOptRuntime.config();
        if (c == null || !c.enabled || !c.chunkTrackingPresize) {
            return;
        }
        ScratchBuffers.presizeChunkSets(
                this.viewRange,
                this.addedEmptySections,
                this.removedEmptySections,
                this.addedLoadedChunks,
                this.removedLoadedChunks);
    }
}
