package com.yuhan123.vulkanmod.render.chunk.build;

import com.yuhan123.vulkanmod.render.chunk.WorldRenderer;
import com.yuhan123.vulkanmod.render.chunk.util.Util;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.BlockStateContainer;
import net.minecraft.world.chunk.IBlockStatePalette;
import net.minecraft.world.chunk.NibbleArray;
import com.yuhan123.vulkanmod.render.chunk.build.biome.BiomeData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.biome.BiomeColorHelper;

public class RenderRegion implements IBlockAccess {
    public static final int WIDTH = 3;
    public static final int SIZE = WIDTH * WIDTH * WIDTH;

    public static final int BOUNDARY_BLOCK_WIDTH = 2;
    public static final int REGION_BLOCK_WIDTH = 16 + BOUNDARY_BLOCK_WIDTH * 2;
    public static final int BLOCK_COUNT = REGION_BLOCK_WIDTH * REGION_BLOCK_WIDTH * REGION_BLOCK_WIDTH;

    public static final IBlockState AIR_BLOCK_STATE = Blocks.AIR.getDefaultState();
private final int minSecX, minSecY, minSecZ;
    private final int minX, minY, minZ;
    private final int maxX, maxY, maxZ;
//    private final World world;
    private final int blendRadius;

    private final BlockStateContainer[] blockDataContainers;
    private final IBlockState[] blockData;

    private final NibbleArray[][] lightData;

    private BiomeData biomeData;

    private WorldClient level;

    private final Map<BlockPos, TileEntity> blockEntityMap;

    private final Function<BlockPos, IBlockState> blockStateGetter;

    RenderRegion(int x, int y, int z, BlockStateContainer[] blockData, NibbleArray[][] lightData,
                 BiomeData biomeData, Map<BlockPos, TileEntity> blockEntityMap, WorldClient level) {
//        this.world = world;

        this.minSecX = x - 1;
        this.minSecY = y - 1;
        this.minSecZ = z - 1;
        this.minX = (minSecX << 4) + 16 - BOUNDARY_BLOCK_WIDTH;
        this.minZ = (minSecZ << 4) + 16 - BOUNDARY_BLOCK_WIDTH;
        this.minY = (minSecY << 4) + 16 - BOUNDARY_BLOCK_WIDTH;
        this.maxX = minX + REGION_BLOCK_WIDTH;
        this.maxZ = minZ + REGION_BLOCK_WIDTH;
        this.maxY = minY + REGION_BLOCK_WIDTH;

        this.blockDataContainers = blockData;
        this.lightData = lightData;
        this.biomeData = biomeData;
        this.blockEntityMap = blockEntityMap;

        this.blockData = new IBlockState[BLOCK_COUNT];

        this.blockStateGetter = this::defaultBlockState;

        // 1.12.2 has no biomeBlendRadius option; vanilla colorizers always average a 3x3 neighbourhood.
        this.blendRadius = 1;

        this.level = level;
    }

    public void loadBlockStates() {
        Arrays.fill(blockData, Blocks.AIR.getDefaultState());

        for (int x = 0; x <= 2; ++x) {
            for (int z = 0; z <= 2; ++z) {
                for (int y = 0; y <= 2; ++y) {
                    final int idx = getSectionIdx(x, y, z);

                    BlockStateContainer container = blockDataContainers[idx];

                    if (container == null)
                        continue;

                    int absBlockX = (x + minSecX) << 4;
                    int absBlockY = (y + minSecY) << 4;
                    int absBlockZ = (z + minSecZ) << 4;

                    int tMinX = Math.max(minX, absBlockX);
                    int tMinY = Math.max(minY, absBlockY);
                    int tMinZ = Math.max(minZ, absBlockZ);

                    int tMaxX = Math.min(maxX, absBlockX + 16);
                    int tMaxY = Math.min(maxY, absBlockY + 16);
                    int tMaxZ = Math.min(maxZ, absBlockZ + 16);

                    loadSectionBlockStates(container, blockData,
                                           tMinX, tMinY, tMinZ, tMaxX, tMaxY, tMaxZ);

                }
            }
        }
    }

    void loadSectionBlockStates(BlockStateContainer container, IBlockState[] blockStates,
                                int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        for (int y = minY; y < maxY; ++y) {
            for (int z = minZ; z < maxZ; ++z) {
                for (int x = minX; x < maxX; ++x) {
                    final int idx = getBlockIdx(x - this.minX, y - this.minY, z - this.minZ);

                    blockStates[idx] = container != null ?
                            container.get(x & 15, y & 15, z & 15)
                            : Blocks.AIR.getDefaultState();
                }
            }
        }
    }

    @Override
    public @org.jspecify.annotations.Nullable TileEntity getTileEntity(BlockPos pos) {
        return blockEntityMap.get(pos);
    }

    @Override
    public int getCombinedLight(BlockPos pos, int lightValue) {
        if (outsideRegion(pos.getX(), pos.getY(), pos.getZ())) {
            return 0;
        }

        int secX = Util.blockToSectionCoord(pos.getX()) - this.minSecX;
        int secY = Util.blockToSectionCoord(pos.getY()) - this.minSecY;
        int secZ = Util.blockToSectionCoord(pos.getZ()) - this.minSecZ;

        NibbleArray[] dataLayers = this.lightData[getSectionIdx(secX, secY, secZ)];
        NibbleArray skyLightLayer = dataLayers[EnumSkyBlock.SKY.ordinal()];
        NibbleArray blockLightLayer = dataLayers[EnumSkyBlock.BLOCK.ordinal()];

        int relX = pos.getX() & 15;
        int relY = pos.getY() & 15;
        int relZ = pos.getZ() & 15;

        int skyLight = skyLightLayer == null ? 0 : skyLightLayer.get(relX, relY, relZ) - lightValue;
        int blockLight = blockLightLayer == null ? 0 : blockLightLayer.get(relX, relY, relZ);

        skyLight = Math.max(0, Math.min(15, skyLight));
        blockLight = Math.max(0, Math.min(15, blockLight));

        // 1.12.2 lightmap texture coordinates: block light in bits 4..7, sky light in 20..23.
        return (blockLight << 4) | (skyLight << 20);
    }

    /**
     * 1.12.2 face shading table, identical to vanilla's {@code BlockModelRenderer}
     * (DOWN, UP, NORTH, SOUTH, WEST, EAST).
     */
    private static final float[] FACE_SHADE = {0.5f, 1.0f, 0.8f, 0.8f, 0.6f, 0.6f};

    public float getShade(EnumFacing face, boolean shade) {
        if (!shade || face == null) {
            return 1.0f;
        }
        return FACE_SHADE[face.ordinal()];
    }

    public IBlockState getBlockState(BlockPos blockPos) {
        return blockStateGetter.apply(blockPos);
    }

    @Override
    public boolean isAirBlock(BlockPos pos) {
        return getBlockState(pos).equals(AIR_BLOCK_STATE);
    }

    @Override
    public Biome getBiome(BlockPos pos) {
        return biomeData.getBiome(pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public int getStrongPower(BlockPos pos, EnumFacing direction) {
        return getBlockState(pos).getStrongPower(this, pos, direction);
    }

    @Override
    public WorldType getWorldType() {
        return level.getWorldType();
    }

    @Override
    public boolean isSideSolid(BlockPos blockPos, EnumFacing enumFacing, boolean bl) {
        return getBlockState(blockPos).isSideSolid(this, blockPos, enumFacing);
    }


//    public FluidState getFluidState(BlockPos blockPos) {
//        return this.getBlockState(blockPos).getFluidState();
//    }
//
//    public float getShade(Direction direction, boolean bl) {
//        return this.level.getShade(direction, bl);
//    }
//
//    public LevelLightEngine getLightEngine() {
//        return this.level.getLightEngine();
//    }

    public int getBrightness(EnumSkyBlock skyBlock, BlockPos blockPos) {
        if (outsideRegion(blockPos.getX(), blockPos.getY(), blockPos.getZ())) {
            return 0;
        }

        int secX = Util.blockToSectionCoord(blockPos.getX()) - this.minSecX;
        int secY = Util.blockToSectionCoord(blockPos.getY()) - this.minSecY;
        int secZ = Util.blockToSectionCoord(blockPos.getZ()) - this.minSecZ;

        NibbleArray dataLayer = this.lightData[getSectionIdx(secX, secY, secZ)][skyBlock.ordinal()];
        return dataLayer == null ? 0 : dataLayer.get(blockPos.getX() & 15, blockPos.getY() & 15, blockPos.getZ() & 15);
    }

    public int getRawBrightness(BlockPos blockPos, int i) {
        if (outsideRegion(blockPos.getX(), blockPos.getY(), blockPos.getZ())) {
            return 0;
        }

        int secX = Util.blockToSectionCoord(blockPos.getX()) - this.minSecX;
        int secY = Util.blockToSectionCoord(blockPos.getY()) - this.minSecY;
        int secZ = Util.blockToSectionCoord(blockPos.getZ()) - this.minSecZ;

        NibbleArray[] dataLayers = this.lightData[getSectionIdx(secX, secY, secZ)];
        NibbleArray skyLightLayer = dataLayers[EnumSkyBlock.SKY.ordinal()];
        NibbleArray blockLightLayer = dataLayers[EnumSkyBlock.BLOCK.ordinal()];

        int relX = blockPos.getX() & 15;
        int relY = blockPos.getY() & 15;
        int relZ = blockPos.getZ() & 15;

        int skyLight = skyLightLayer == null ? 0 : skyLightLayer.get(relX, relY, relZ) - i;
        int blockLight = blockLightLayer == null ? 0 : blockLightLayer.get(relX, relY, relZ);
        return Math.max(skyLight, blockLight);
    }

    @Nullable
    public TileEntity getBlockEntity(@NotNull BlockPos blockPos) {
        return this.blockEntityMap.get(blockPos);
    }

    public int getMinBuildHeight() {
        return 0;
    }

    public int getHeight() {
        return Minecraft.getMinecraft().world.getHeight();
    }

    public int getSectionIdx(int secX, int secY, int secZ) {
        return WIDTH * ((WIDTH * secY) + secZ) + secX;
    }

    public int getBlockIdx(int x, int y, int z) {
        return REGION_BLOCK_WIDTH * ((REGION_BLOCK_WIDTH * y) + z) + x;
    }

    public boolean outsideRegion(int x, int y, int z) {
        return x < minX || x >= maxX || y < minY || y >= maxY || z < minZ || z >= maxZ;
    }

    public IBlockState defaultBlockState(BlockPos blockPos) {
        int x = blockPos.getX();
        int y = blockPos.getY();
        int z = blockPos.getZ();

        if (outsideRegion(x, y, z)) {
            return AIR_BLOCK_STATE;
        }

        x -= minX;
        y -= minY;
        z -= minZ;

        return blockData[getBlockIdx(x, y, z)];
    }

//    public IBlockState debugBlockState(BlockPos blockPos) {
//        int x = blockPos.getX();
//        int y = blockPos.getY();
//        int z = blockPos.getZ();
//
//        IBlockState blockState = null;
//        if (y == 60) {
//            blockState = Blocks.BARRIER.getDefaultState();
//        }
//        else if (y == 70) {
//            blockState = DebugLevelSource.getBlockStateFor(x, z);
//        }
//
//        return blockState == null ? Blocks.AIR.getDefaultState() : blockState;
//    }
}
