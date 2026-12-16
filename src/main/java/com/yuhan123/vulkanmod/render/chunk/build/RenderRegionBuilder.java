package com.yuhan123.vulkanmod.render.chunk.build;

import com.yuhan123.vulkanmod.mixin.chunk.ChunkCacheAccessor;
import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;

import net.minecraft.block.BlockContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.chunk.BlockStateContainer;
import net.minecraft.world.chunk.Chunk;

import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import com.yuhan123.vulkanmod.render.chunk.build.biome.BiomeData;
import com.yuhan123.vulkanmod.render.chunk.build.task.ChunkDiag;
import com.yuhan123.vulkanmod.render.chunk.util.SectionPos;

import java.util.Arrays;
import net.minecraft.world.EnumSkyBlock;

public class RenderRegionBuilder {
    private static final NibbleArray DEFAULT_SKY_LIGHT_DATA_LAYER = new NibbleArray();
    private static final NibbleArray DEFAULT_BLOCK_LIGHT_DATA_LAYER = new NibbleArray();

    private static final int MAX_CACHE_ENTRIES = 256;

    /**
     * Set by {@link #createRegion} when it returned {@code null} because a chunk
     * was not loaded, as opposed to the section genuinely being empty.
     *
     * <p>Only read on the main thread, immediately after the call that set it
     * ({@code RenderSection.createCompileTask}), so no synchronisation is needed.
     * The distinction matters: an empty section must clear its geometry, while a
     * missing chunk must not - doing the latter erases good geometry and leaves
     * a hole that never rebuilds, because the section stops being dirty.
     */
    public boolean lastMissWasMissingChunk;

    private final Long2ReferenceLinkedOpenHashMap<Chunk> levelChunkCache = new Long2ReferenceLinkedOpenHashMap<>(MAX_CACHE_ENTRIES);

    public RenderRegion createRegion(WorldClient level, int secX, int secY, int secZ) {
        this.lastMissWasMissingChunk = false;
        Arrays.fill(DEFAULT_SKY_LIGHT_DATA_LAYER.getData(), (byte) 15);
        Arrays.fill(DEFAULT_BLOCK_LIGHT_DATA_LAYER.getData(), (byte) 0);

        Chunk levelChunk = getLevelChunk(level, secX, secZ);
        if (levelChunk == null) {
            this.lastMissWasMissingChunk = true;
            return null;
        }

        var sections = levelChunk.getBlockStorageArray();
        ExtendedBlockStorage section = sections[secY];

        if (section == null || section.isEmpty())
            return null;

        var blockEntityMap = levelChunk.getTileEntityMap();

        int minSecX = secX - 1;
        int minSecZ = secZ - 1;
        int minSecY = secY - 1;
        int maxSecX = secX + 1;
        int maxSecZ = secZ + 1;
        int maxSecY = secY + 1;

        BlockStateContainer[] blockData = new BlockStateContainer[RenderRegion.SIZE];

        NibbleArray[][] lightData = new NibbleArray[RenderRegion.SIZE][1 /* Light types */];

        BiomeData biomeData = new BiomeData(minSecX, minSecY, minSecZ);

        final int minHeightSec = 0; // 1.12.2 has no variable build height
        for (int x = minSecX; x <= maxSecX; ++x) {
            for (int z = minSecZ; z <= maxSecZ; ++z) {
                Chunk levelChunk1 = getLevelChunk(level, x, z);
                if (levelChunk1 == null) {
                    this.lastMissWasMissingChunk = true;
                    return null;
                }

                sections = levelChunk1.getBlockStorageArray();

                final int relX = (x - minSecX), relZ = (z - minSecZ);
                for (int y = minSecY; y <= maxSecY; ++y) {
                    int sectionIdx = y - minHeightSec;
                    section = sectionIdx >= 0 && sectionIdx < sections.length ? sections[sectionIdx] : null;

                    final int relY = (y - minSecY);
                    final int idx = (relY * RenderRegion.WIDTH + relZ) * RenderRegion.WIDTH + relX;

                    BlockStateContainer values = section == null || section.isEmpty() ? null : section.getData();
                    blockData[idx] = values;

                    NibbleArray[] dataLayers = getSectionDataLayers(level, x, y, z);

                    lightData[idx] = dataLayers;
                }
                // Must use the chunk at (x, z), not the centre chunk: filling all
                // nine sections from one chunk makes every biome tint identical
                // and kills the 3x3 biome blend (grass/water colour transitions).
                biomeData.getBiomeData(level, levelChunk1, relX, relZ);
            }
        }

        return new RenderRegion(secX, secY, secZ, blockData, lightData, biomeData, blockEntityMap, level);
    }

    private NibbleArray[] getSectionDataLayers(WorldClient level, int secX, int secY, int secZ) {
        NibbleArray[] dataLayers = new NibbleArray[2];

        Chunk chunk = getLevelChunk(level, secX, secZ);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        ExtendedBlockStorage section = secY >= 0 && secY < sections.length ? sections[secY] : null;

        NibbleArray blockDataLayer = section != null ? section.getBlockLight() : null;
        if (blockDataLayer == null) {
            blockDataLayer = DEFAULT_BLOCK_LIGHT_DATA_LAYER;
        }
        dataLayers[EnumSkyBlock.BLOCK.ordinal()] = blockDataLayer;

        NibbleArray skyDataLayer = null;
        if (level.provider.hasSkyLight()) {
            skyDataLayer = section != null ? section.getSkyLight() : null;
            if (skyDataLayer == null) {
                skyDataLayer = DEFAULT_SKY_LIGHT_DATA_LAYER;
            }
        }
        dataLayers[EnumSkyBlock.SKY.ordinal()] = skyDataLayer;

        return dataLayers;
    }

    private Chunk getLevelChunk(WorldClient world, int x, int z) {
        long l = ChunkPos.asLong(x, z);
        Chunk chunk = this.levelChunkCache.getAndMoveToFirst(l);

         if (chunk != null && ChunkDiag.ENABLED) {
            // Cache key is only (x,z): a chunk unloaded and reloaded at the same
            // coordinates keeps the old Chunk object here unless setSectionDirty
            // happened to evict it. Compare against the live instance.
            if (chunk != world.getChunk(x, z)) {
                ChunkDiag.STALE_CHUNKS.incrementAndGet();
            }
         }
         if (chunk == null) {
            chunk = world.getChunk(x, z);

            while (levelChunkCache.size() >= MAX_CACHE_ENTRIES) {
                levelChunkCache.removeLast();
            }

            this.levelChunkCache.putAndMoveToFirst(l, chunk);
        }

        return chunk;
    }

    public void remove(int x, int z) {
        levelChunkCache.remove(ChunkPos.asLong(x, z));
    }

    public void clear() {
        this.levelChunkCache.clear();
    }
}
