package com.yuhan123.vulkanmod.mixin.chunk;

import net.minecraft.world.ChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.renderer.chunk.RenderChunk")
public interface RenderChunkAccessor {
    @Accessor("worldView")
    ChunkCache getWorldView();
}
