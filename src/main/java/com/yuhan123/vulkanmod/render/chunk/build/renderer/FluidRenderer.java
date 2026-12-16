package com.yuhan123.vulkanmod.render.chunk.build.renderer;

import com.yuhan123.vulkanmod.render.chunk.build.light.LightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.QuadLightData;
import com.yuhan123.vulkanmod.render.chunk.build.thread.BuilderResources;
import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.render.model.quad.ModelQuad;
import com.yuhan123.vulkanmod.render.model.quad.QuadUtils;
import com.yuhan123.vulkanmod.render.vertex.TerrainBufferBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import com.yuhan123.vulkanmod.vulkan.util.ColorUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

/**
 * 1.12.2 fluid mesh builder.
 *
 * <p>Upstream VulkanMod delegates to Fabric's {@code FluidRenderHandler}; 1.12.2 has no such
 * thing, so this reproduces vanilla {@code BlockFluidRenderer}'s geometry (top / bottom / four
 * sides with per-corner fluid heights) and writes it through the same compressed terrain sink
 * as {@link BlockRenderer}.
 *
 * <p>Scope: vanilla water and lava ({@link BlockLiquid}). Forge fluid blocks that do not extend
 * {@code BlockLiquid} are skipped and need a handler registry later.
 */
public class FluidRenderer {

    private final ModelQuad modelQuad = new ModelQuad();
    private final int[] quadColors = new int[4];
    private final BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

    private final LightPipeline flatLightPipeline;
    private final LightPipeline smoothLightPipeline;
    private final BlockColors blockColors;

    private final TextureAtlasSprite[] waterSprites = new TextureAtlasSprite[2];
    private final TextureAtlasSprite[] lavaSprites = new TextureAtlasSprite[2];
    private final TextureAtlasSprite waterOverlaySprite;

    private BuilderResources resources;

    public FluidRenderer(LightPipeline flatLightPipeline, LightPipeline smoothLightPipeline) {
        this.flatLightPipeline = flatLightPipeline;
        this.smoothLightPipeline = smoothLightPipeline;
        this.blockColors = Minecraft.getMinecraft().getBlockColors();

        TextureMap textureMap = Minecraft.getMinecraft().getTextureMapBlocks();
        this.waterSprites[0] = textureMap.getAtlasSprite("minecraft:blocks/water_still");
        this.waterSprites[1] = textureMap.getAtlasSprite("minecraft:blocks/water_flow");
        this.lavaSprites[0] = textureMap.getAtlasSprite("minecraft:blocks/lava_still");
        this.lavaSprites[1] = textureMap.getAtlasSprite("minecraft:blocks/lava_flow");
        this.waterOverlaySprite = textureMap.getAtlasSprite("minecraft:blocks/water_overlay");
    }

    public void setResources(BuilderResources resources) {
        this.resources = resources;
    }

    public void renderLiquid(IBlockState state, BlockPos pos) {
        Material material = state.getMaterial();
        if (!material.isLiquid()) {
            return;
        }

        Block block = state.getBlock();
        if (!(block instanceof BlockLiquid)) {
            // Forge fluid blocks need a handler registry; vanilla water/lava extend BlockLiquid.
            return;
        }

        IBlockAccess region = this.resources.getRegion();
        boolean isLava = material == Material.LAVA;
        TextureAtlasSprite[] sprites = isLava ? this.lavaSprites : this.waterSprites;

        int tint = this.blockColors.colorMultiplier(state, region, pos, 0);

        // Fluid quads are built by hand (no baked colour), so the tint must be a
        // real biome water colour. -1 / 0 would make every water face black.
        // This MUST happen before r/g/b are unpacked - previously the fallback
        // sat below the unpack and was a no-op, which is why water stayed black.
        if (tint == -1 || (tint & 0xFFFFFF) == 0) {
            tint = isLava ? 0xFFFFFF : 0x3F76E4;
        }

        float r = ((tint >> 16) & 0xFF) / 255.0f;
        float g = ((tint >> 8) & 0xFF) / 255.0f;
        float b = (tint & 0xFF) / 255.0f;

        // Fluid quads are built manually into a ModelQuad whose flags/normal are
        // zero. SmoothLightPipeline derives AO from quad.getFlags() and corner
        // weights, so feeding it a bare ModelQuad produced br ~= 0 and water
        // rendered solid black. Vanilla 1.12.2 BlockFluidRenderer also uses one
        // flat brightness per face (no AO), so the flat pipeline is correct here.
        boolean useAo = false;
        LightPipeline lighter = useAo ? this.smoothLightPipeline : this.flatLightPipeline;

        TerrainRenderType renderType = TerrainRenderType.getRemapped(TerrainRenderType.get(block.getRenderLayer()));
        TerrainBuilder terrainBuilder = this.resources.builderPack.builder(renderType);
        TerrainBufferBuilder buffer = terrainBuilder.getBufferBuilder(QuadFacing.UNDEFINED.ordinal());

        IBlockState up = region.getBlockState(pos.up());
        IBlockState down = region.getBlockState(pos.down());
        IBlockState north = region.getBlockState(pos.north());
        IBlockState south = region.getBlockState(pos.south());
        IBlockState west = region.getBlockState(pos.west());
        IBlockState east = region.getBlockState(pos.east());

        boolean renderUp = !isSameLiquid(up, material) && !up.isOpaqueCube();
        boolean renderDown = !isSameLiquid(down, material) && !down.isOpaqueCube();
        boolean renderNorth = !isSameLiquid(north, material) && !north.isOpaqueCube();
        boolean renderSouth = !isSameLiquid(south, material) && !south.isOpaqueCube();
        boolean renderWest = !isSameLiquid(west, material) && !west.isOpaqueCube();
        boolean renderEast = !isSameLiquid(east, material) && !east.isOpaqueCube();

        if (!(renderUp || renderDown || renderNorth || renderSouth || renderWest || renderEast)) {
            return;
        }

        // Vanilla BlockFluidRenderer.getFluidHeight(): a 0..1 LOCAL fraction.
        // BlockLiquid.getLiquidHeight() returns an absolute world Y
        // (pos.getY() + fraction), so comparing it with 1.0 always took the
        // flat branch and every surface was drawn as a full-height cube.
        float hNW = fluidHeightAt(region, pos, material);
        float hSW = fluidHeightAt(region, pos.south(), material);
        float hSE = fluidHeightAt(region, pos.east().south(), material);
        float hNE = fluidHeightAt(region, pos.east(), material);

        float x0 = pos.getX() & 15;
        float y0 = pos.getY() & 15;
        float z0 = pos.getZ() & 15;
        float yBottom = renderDown ? 0.001f : 0.0f;

        // ---- top ---------------------------------------------------------
        if (renderUp) {
            // Vanilla BlockLiquid.getSlopeAngle: uses rendered-depth based getFlow
            // and returns -1000 when the water is still. The old code derived a
            // direction from liquidHeightAt(), which returns ABSOLUTE world Y for
            // same-material neighbours but -1/0 for solid/air ones, so still water
            // next to any shore got a huge fake gradient and played the flow
            // texture (static water edges looked like they were flowing).
            float angle = BlockLiquid.getSlopeAngle(region, pos, material, state);
            TextureAtlasSprite sprite;
            float u0, u1, u2, u3, v0, v1, v2, v3;

            if (angle <= -999.0f) {
                sprite = sprites[0];
                u0 = sprite.getMinU(); v0 = sprite.getMinV();
                u1 = u0;               v1 = sprite.getMaxV();
                u2 = sprite.getMaxU(); v2 = v1;
                u3 = u2;               v3 = v0;
            } else {
                sprite = sprites[1];
                float sin = (float) Math.sin(angle) * 0.25f;
                float cos = (float) Math.cos(angle) * 0.25f;

                u0 = sprite.getInterpolatedU(8.0f + (-cos - sin) * 16.0f);
                v0 = sprite.getInterpolatedV(8.0f - cos * 16.0f + sin * 16.0f);
                u1 = sprite.getInterpolatedU(8.0f - cos * 16.0f + sin * 16.0f);
                v1 = sprite.getInterpolatedV(8.0f + cos * 16.0f + sin * 16.0f);
                u2 = sprite.getInterpolatedU(8.0f + cos * 16.0f + sin * 16.0f);
                v2 = sprite.getInterpolatedV(8.0f + cos * 16.0f - sin * 16.0f);
                u3 = sprite.getInterpolatedU(8.0f + cos * 16.0f - sin * 16.0f);
                v3 = sprite.getInterpolatedV(8.0f + (-cos - sin) * 16.0f);
            }

            setVertex(0, 0.0f, hNW - 0.001f, 0.0f, u0, v0);
            setVertex(1, 0.0f, hSW - 0.001f, 1.0f, u1, v1);
            setVertex(2, 1.0f, hSE - 0.001f, 1.0f, u2, v2);
            setVertex(3, 1.0f, hNE - 0.001f, 0.0f, u3, v3);

            this.emitQuad(buffer, lighter, pos, EnumFacing.UP, x0, y0, z0, r, g, b);
        }

        // ---- bottom ------------------------------------------------------
        if (renderDown) {
            TextureAtlasSprite sprite = sprites[0];
            float u0 = sprite.getMinU(), u1 = sprite.getMaxU();
            float v0 = sprite.getMinV(), v1 = sprite.getMaxV();

            setVertex(0, 0.0f, yBottom, 1.0f, u0, v1);
            setVertex(1, 0.0f, yBottom, 0.0f, u0, v0);
            setVertex(2, 1.0f, yBottom, 0.0f, u1, v0);
            setVertex(3, 1.0f, yBottom, 1.0f, u1, v1);

            this.emitQuad(buffer, lighter, pos, EnumFacing.DOWN, x0, y0, z0, r, g, b);
        }

        // ---- sides -------------------------------------------------------
        TextureAtlasSprite sideSprite = sprites[1];

        // Vanilla swaps the side sprite for water_overlay when a water side is
        // facing glass / stained glass (BlockFluidRenderer: Blocks.GLASS ||
        // Blocks.STAINED_GLASS).
        TextureAtlasSprite northSprite = (!isLava && isGlass(north)) ? this.waterOverlaySprite : sideSprite;
        TextureAtlasSprite southSprite = (!isLava && isGlass(south)) ? this.waterOverlaySprite : sideSprite;
        TextureAtlasSprite westSprite = (!isLava && isGlass(west)) ? this.waterOverlaySprite : sideSprite;
        TextureAtlasSprite eastSprite = (!isLava && isGlass(east)) ? this.waterOverlaySprite : sideSprite;

        if (renderNorth) {
            this.emitSide(buffer, lighter, pos, EnumFacing.NORTH, northSprite,
                    0.0f, hNW, 0.0f,
                    1.0f, hNE, 0.0f,
                    1.0f, yBottom, 0.0f,
                    0.0f, yBottom, 0.0f,
                    x0, y0, z0, r, g, b);
        }
        if (renderSouth) {
            this.emitSide(buffer, lighter, pos, EnumFacing.SOUTH, southSprite,
                    1.0f, hSE, 1.0f,
                    0.0f, hSW, 1.0f,
                    0.0f, yBottom, 1.0f,
                    1.0f, yBottom, 1.0f,
                    x0, y0, z0, r, g, b);
        }
        if (renderWest) {
            this.emitSide(buffer, lighter, pos, EnumFacing.WEST, westSprite,
                    0.0f, hSW, 1.0f,
                    0.0f, hNW, 0.0f,
                    0.0f, yBottom, 0.0f,
                    0.0f, yBottom, 1.0f,
                    x0, y0, z0, r, g, b);
        }
        if (renderEast) {
            this.emitSide(buffer, lighter, pos, EnumFacing.EAST, eastSprite,
                    1.0f, hNE, 0.0f,
                    1.0f, hSE, 1.0f,
                    1.0f, yBottom, 1.0f,
                    1.0f, yBottom, 0.0f,
                    x0, y0, z0, r, g, b);
        }
    }

    private void emitSide(TerrainBufferBuilder buffer, LightPipeline lighter, BlockPos pos, EnumFacing face,
                          TextureAtlasSprite sprite,
                          float x0, float y0, float z0,
                          float x1, float y1, float z1,
                          float x2, float y2, float z2,
                          float x3, float y3, float z3,
                          float offX, float offY, float offZ,
                          float r, float g, float b) {
        // Vanilla BlockFluidRenderer side UV: only the left half of the water
        // flow sprite (u 0..8 of 16) and a vertical range scaled by the two top
        // heights, bottom at v=8. The old code stretched the whole 16x16 sprite
        // across the side face (brighter, much denser texture than vanilla).
        float u0 = sprite.getInterpolatedU(0.0);
        float u1 = sprite.getInterpolatedU(8.0);
        float vTop0 = sprite.getInterpolatedV((1.0f - y0) * 16.0f * 0.5f);
        float vTop1 = sprite.getInterpolatedV((1.0f - y1) * 16.0f * 0.5f);
        float vBottom = sprite.getInterpolatedV(8.0);

        // Vanilla insets side planes 0.001 towards the block interior to avoid
        // z-fighting against the neighbouring block face.
        float insetX = -face.getXOffset() * 0.001f;
        float insetZ = -face.getZOffset() * 0.001f;

        setVertex(0, x0 + insetX, y0, z0 + insetZ, u0, vTop0);
        setVertex(1, x1 + insetX, y1, z1 + insetZ, u1, vTop1);
        setVertex(2, x2 + insetX, y2, z2 + insetZ, u1, vBottom);
        setVertex(3, x3 + insetX, y3, z3 + insetZ, u0, vBottom);

        this.emitQuad(buffer, lighter, pos, face, offX, offY, offZ, r, g, b);

        // Vanilla BlockFluidRenderer draws every water side twice (front and
        // back) unless the overlay sprite is used. With alpha blending the two
        // layers stack, which is why vanilla water sides look opaque and hide
        // terrain behind; a single quad let leaves show through and looked
        // washed out.
        if (sprite != this.waterOverlaySprite) {
            setVertex(0, x3 + insetX, y3, z3 + insetZ, u0, vBottom);
            setVertex(1, x2 + insetX, y2, z2 + insetZ, u1, vBottom);
            setVertex(2, x1 + insetX, y1, z1 + insetZ, u1, vTop1);
            setVertex(3, x0 + insetX, y0, z0 + insetZ, u0, vTop0);
            this.emitQuad(buffer, lighter, pos, face, offX, offY, offZ, r, g, b);
        }
    }

    private static boolean isGlass(IBlockState state) {
        Block block = state.getBlock();
        return block == Blocks.GLASS || block == Blocks.STAINED_GLASS;
    }

    private void emitQuad(TerrainBufferBuilder buffer, LightPipeline lighter, BlockPos pos, EnumFacing face,
                          float offX, float offY, float offZ, float r, float g, float b) {
        QuadLightData light = this.resources.quadLightData;

        // shade=false: br[] becomes the pure AO term. Fluid quads are built by
        // hand (no FaceBakery baked colour), so we apply the face shade exactly
        // once ourselves. Passing true here used to shade twice (once inside the
        // pipeline, once below) which made water nearly black.
        lighter.calculate(this.modelQuad, pos, light, face, face, false);

        float shade = faceShade(face);
        for (int i = 0; i < 4; i++) {
            float br = light.br[i] * shade;
            this.quadColors[i] = ColorUtil.RGBA.pack(r * br, g * br, b * br, 1.0f);
        }

        // Rotate triangles if needed to fix AO anisotropy
        int idx = QuadUtils.getIterationStartIdx(light.br, light.lm);

        buffer.ensureCapacity();

        for (int i = 0; i < 4; i++) {
            buffer.vertex(offX + this.modelQuad.getX(idx),
                    offY + this.modelQuad.getY(idx),
                    offZ + this.modelQuad.getZ(idx),
                    this.quadColors[idx],
                    this.modelQuad.getU(idx), this.modelQuad.getV(idx),
                    light.lm[idx], 0);

            idx = (idx + 1) & 0b11;
        }
    }

    private void setVertex(int i, float x, float y, float z, float u, float v) {
        this.modelQuad.setX(i, x);
        this.modelQuad.setY(i, y);
        this.modelQuad.setZ(i, z);
        this.modelQuad.setU(i, u);
        this.modelQuad.setV(i, v);
    }

    private static boolean isSameLiquid(IBlockState state, Material material) {
        return state.getMaterial() == material;
    }

    /**
     * Vanilla {@code BlockFluidRenderer.getFluidHeight}: the local (0..1)
     * surface height at a block corner, averaging the four columns starting at
     * {@code pos}. A column with the same fluid directly above is full (1.0).
     */
    private float fluidHeightAt(IBlockAccess region, BlockPos pos, Material material) {
        int i = 0;
        float f = 0.0f;

        for (int j = 0; j < 4; j++) {
            BlockPos blockpos = pos.add(-(j & 1), 0, -(j >> 1 & 1));

            if (region.getBlockState(blockpos.up()).getMaterial() == material) {
                return 1.0f;
            }

            IBlockState state = region.getBlockState(blockpos);
            Material m = state.getMaterial();

            if (m == material) {
                int k = state.getValue(BlockLiquid.LEVEL);

                if (k >= 8 || k == 0) {
                    f += BlockLiquid.getLiquidHeightPercent(k) * 10.0f;
                    i += 10;
                }

                f += BlockLiquid.getLiquidHeightPercent(k);
                i++;
            } else if (!m.isSolid()) {
                f++;
                i++;
            }
        }

        return 1.0f - f / i;
    }

    private static float faceShade(EnumFacing face) {
        return switch (face) {
            case DOWN -> 0.5f;
            case UP -> 1.0f;
            case NORTH, SOUTH -> 0.8f;
            case WEST, EAST -> 0.6f;
        };
    }
}
