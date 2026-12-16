package com.yuhan123.vulkanmod.render.chunk.build.biome;

import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Biomes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegion;

public class BiomeData {
    private static final int CHUNK_WIDTH = 16;
    private static final int BIOMES_PER_SECTION = 16 * 16;
    private static final int SIZE = 9 * BIOMES_PER_SECTION;

    Biome[] biomes = new Biome[SIZE];

    int secX, secY, secZ;

    public BiomeData(int secX, int secY, int secZ) {
        this.secX = secX;
        this.secY = secY;
        this.secZ = secZ;
    }

    public void getBiomeData(WorldClient level, Chunk chunk, int secX, int secZ) {
        Biome defaultValue = Biomes.PLAINS;

        int baseIdx = getRelativeSectionIdx(secX, secZ);

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                    int relIdx = getRelativeIdx(x, z);
                    int idx = baseIdx + relIdx;

                    if (chunk != null) {
                        biomes[idx] = chunk.getBiome(new BlockPos(x, 0, z), level.provider.getBiomeProvider());
                    }
                    else {
                        biomes[idx] = defaultValue;
                    }

            }
        }

    }

    public Biome getBiome(int blockX, int blockY, int blockZ) {
        int sx = (blockX >> 4) - secX;
        int sz = (blockZ >> 4) - secZ;
        // BiomeColorHelper.getColorAtPos samples a 3x3 block neighbourhood, so at
        // a region border sx/sz can be -1 or WIDTH. Clamp instead of indexing
        // outside biomes[] - an AIOOBE here used to abort the whole section build
        // (and made every tinted block fall back to black).
        sx = Math.max(0, Math.min(RenderRegion.WIDTH - 1, sx));
        sz = Math.max(0, Math.min(RenderRegion.WIDTH - 1, sz));

        int relX = blockX & 15;
        int relZ = blockZ & 15;
        int idx = getRelativeSectionIdx(sx, sz) + getRelativeIdx(relX, relZ);

        Biome biome = this.biomes[idx];
        return biome != null ? biome : Biomes.PLAINS;
    }

    private static int getRelativeSectionIdx(int x, int z) {
        return ((x * RenderRegion.WIDTH) + z) * BIOMES_PER_SECTION;
    }

    private static int getRelativeIdx(int x, int z) {
        return (x * CHUNK_WIDTH) + z;
    }

}
