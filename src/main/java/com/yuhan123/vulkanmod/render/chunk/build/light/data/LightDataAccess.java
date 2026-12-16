package com.yuhan123.vulkanmod.render.chunk.build.light.data;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.chunk.build.light.LightMode;
import com.yuhan123.vulkanmod.render.chunk.util.SimpleDirection;
import net.minecraft.util.math.BlockPos;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegion;
import net.minecraft.world.IBlockAccess;

/**
 * The light data cache is used to make accessing the light data and occlusion properties of blocks cheaper. The data
 * for each block is stored as an integer with packed fields in order to work around the lack of value types in Java.
 * <p>
 * This code is not very pretty, but it does perform significantly faster than the vanilla implementation and has
 * good cache locality.
 * <p>
 * Each integer contains the following fields:
 * - BL: World block light, encoded as a 4-bit unsigned integer
 * - SL: World sky light, encoded as a 4-bit unsigned integer
 * - AO: Ambient occlusion, floating point value in the range of 0.0..1.0 encoded as a 12-bit unsigned integer
 * - CO: Corner opacity test, 8-bit flags for each cube corner (used for sub-block AO)
 * - EM: Emissive test, true if block uses emissive lighting
 * - OP: Block opacity test, true if opaque
 * - FO: Full cube opacity test, true if opaque full cube
 * - FC: Full cube test, true if full cube
 * <p>
 * You can use the various static pack/unpack methods to extract these values in a usable format.
 */
public abstract class LightDataAccess {
    private static final int BL_OFFSET = 0;
    private static final int SL_OFFSET = 4;
    private static final int AO_OFFSET = 8;
    private static final int CO_OFFSET = 20;
    private static final int EM_OFFSET = 28;
    private static final int LU_OFFSET = 20;
    private static final int OP_OFFSET = 29;
    private static final int FO_OFFSET = 30;
    private static final int FC_OFFSET = 31;

    private static final float AO_INV = 1.0f / 2048.0f;
    final boolean subBlockLighting;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    protected RenderRegion region;

    protected LightDataAccess() {
        this.subBlockLighting = VulkanModConfig.getBool("subBlockAo", false);
    }

    /** 1.12.2 has no {@code LightTexture}; this is the vanilla full-bright lightmap coord. */
    public static final int FULL_BRIGHT = 15728880;

    public static int packBL(int blockLight) {
        return blockLight & 0xF;
    }

    public static int unpackBL(int word) {
        return word & 0xF;
    }

    public static int packSL(int skyLight) {
        return (skyLight & 0xF) << 4;
    }

    public static int unpackSL(int word) {
        return word >>> 4 & 0xF;
    }

    public static int packLU(int luminance) {
        return (luminance & 0xF) << 8;
    }

    public static int unpackLU(int word) {
        return word >>> 8 & 0xF;
    }

    public static int packAO(float ao) {
        int aoi = (int) (ao * 4096.0f);
        return (aoi & 0xFFFF) << 12;
    }

    public static float unpackAO(int word) {
        int aoi = word >>> 12 & 0xFFFF;
        return (float) aoi * 2.4414062E-4f;
    }

    /**
     * Sub-block corner-opacity flags. All 32 bits are already used by
     * BL/SL/LU/AO/EM/OP/FO/FC in this port, so sub-block AO always reports
     * "no corner occlusion" (equivalent to {@code subBlockAo=false}).
     */
    public static int unpackCO(int word) {
        return 0;
    }

    public static int packEM(boolean emissive) {
        return (emissive ? 1 : 0) << 28;
    }

    public static boolean unpackEM(int word) {
        return (word >>> 28 & 1) != 0;
    }

    public static int packOP(boolean opaque) {
        return (opaque ? 1 : 0) << 29;
    }

    public static boolean unpackOP(int word) {
        return (word >>> 29 & 1) != 0;
    }

    public static int packFO(boolean opaque) {
        return (opaque ? 1 : 0) << 30;
    }

    public static boolean unpackFO(int word) {
        return (word >>> 30 & 1) != 0;
    }

    public static int packFC(boolean fullCube) {
        return (fullCube ? 1 : 0) << 31;
    }

    public static boolean unpackFC(int word) {
        return (word >>> 31 & 1) != 0;
    }

    public static int pack(int block, int sky) {
        return block << 4 | sky << 20;
    }

    public static int unpackBlock(int packed) {
        return (packed & 0xFFFF) >> 4;
    }

    public static int unpackSky(int packed) {
        return packed >> 20 & 0xFFFF;
    }

    public static int getLightmap(int word) {
        return LightDataAccess.pack(Math.max(LightDataAccess.unpackBL(word), LightDataAccess.unpackLU(word)), LightDataAccess.unpackSL(word));
    }

    /**
     * Same as {@link #getLightmap(int)} but returns full-bright for emissive blocks.
     * (1.12.2 has no {@code LightTexture.FULL_BRIGHT}.)
     */
    public static int getEmissiveLightmap(int word) {
        if (unpackEM(word)) {
            return FULL_BRIGHT;
        }
        return getLightmap(word);
    }

    public int get(int x, int y, int z, SimpleDirection d1, SimpleDirection d2) {
        return this.get(x + d1.getStepX() + d2.getStepX(),
                y + d1.getStepY() + d2.getStepY(),
                z + d1.getStepZ() + d2.getStepZ());
    }

    public int get(int x, int y, int z, SimpleDirection dir) {
        return this.get(x + dir.getStepX(),
                y + dir.getStepY(),
                z + dir.getStepZ());
    }

    public int get(BlockPos pos, SimpleDirection dir) {
        return this.get(pos.getX(), pos.getY(), pos.getZ(), dir);
    }

    public int get(BlockPos pos) {
        return this.get(pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * Returns the light data for the block at the given position. The property fields can then be accessed using
     * the various unpack methods below.
     */
    public abstract int get(int x, int y, int z);

    protected int compute(int x, int y, int z) {
        BlockPos pos = this.pos.setPos(x, y, z);
        IBlockAccess world = this.region;

        var state = world.getBlockState(pos);

        int lu = state.getLightValue(world, pos);

        // VulkanMod tested this by asking for the block's own lightmap coords in an
        // empty world. 1.12.2 has no EmptyBlockAccess, and "emits a full 15" is the
        // same set of blocks for everything vanilla + Forge ships.
        boolean em = lu >= 15;

        boolean op = !state.isTranslucent() && state.getLightOpacity(world, pos) == 0;
        boolean fo = state.isOpaqueCube();
        boolean fc = state.isBlockNormalCube();

        // OPTIMIZE: Do not calculate light data if the block is full and opaque and does not emit light.
        int bl;
        int sl;
        if (fo && lu == 0) {
            bl = 0;
            sl = 0;
        } else {
            // call the vanilla method so mods using custom lightmap logic work correctly
            int packedCoords = state.getPackedLightmapCoords(world, pos);
            bl = LightDataAccess.unpackBlock(packedCoords);
            sl = LightDataAccess.unpackSky(packedCoords);
        }

        // FIX: Do not apply AO from blocks that emit light
        float ao;
        if (lu == 0) {
            ao = state.getAmbientOcclusionLightValue();
        } else {
            ao = 1.0f;
        }

        return packFC(fc) | packFO(fo) | packOP(op) | packEM(em) | packAO(ao) | packLU(lu) | packSL(sl) | packBL(bl);
    }

    /**
     * Computes the combined lightmap using block light, sky light, and luminance values.
     *
     * <p>This method's logic is equivalent to
     * {@link LevelRenderer#getLightColor(IBlockAccess, BlockPos)}, but without the
     * emissive check.
     */
//    public static int getLightmap(int word) {
//        return LightTexture.pack(Math.max(unpackBL(word), unpackLU(word)), unpackSL(word));
//        return LightTexture.pack(unpackBL(word), unpackSL(word));
//    }

//    public static int getEmissiveLightmap(int word) {
//        if (unpackEM(word)) {
//            return LightTexture.FULL_BRIGHT;
//        }
//        else {
//            return getLightmap(word);
//        }
//    }
    public RenderRegion getRegion() {
        return this.region;
    }
}