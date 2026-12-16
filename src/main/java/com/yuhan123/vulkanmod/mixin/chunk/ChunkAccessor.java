package com.yuhan123.vulkanmod.mixin.chunk;

import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Chunk.class)
public interface ChunkAccessor {
    @Accessor("hasEntities")
    boolean getHasEntities();
}
