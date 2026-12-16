package com.yuhan123.vulkanmod.render.chunk.build.renderer;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegion;
import com.yuhan123.vulkanmod.render.chunk.build.light.LightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.QuadLightData;
import com.yuhan123.vulkanmod.render.chunk.build.thread.BuilderResources;
import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.render.model.quad.BakedQuadView;
import com.yuhan123.vulkanmod.render.model.quad.QuadUtils;
import com.yuhan123.vulkanmod.render.vertex.TerrainBufferBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import com.yuhan123.vulkanmod.vulkan.util.ColorUtil;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.color.BlockColors;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IBlockAccess;
import org.joml.Vector3f;

import java.util.List;

/**
 * Block mesh builder, equivalent to upstream VulkanMod's {@code BlockRenderer} but fed
 * from the 1.12.2 {@link IBakedModel} API instead of Fabric's FRAPI.
 *
 * <p>Per quad it runs the same stages as upstream:
 * <ol>
 *   <li>decode the vanilla packed vertex data ({@link BakedQuadView})</li>
 *   <li>smooth/flat light + AO ({@link LightPipeline})</li>
 *   <li>biome/block tint ({@code BlockColors})</li>
 *   <li>write 4 vertices through {@link TerrainBufferBuilder} into the compressed
 *       (16 B/vertex) terrain format, bucketed by {@link QuadFacing}</li>
 * </ol>
 */
public class BlockRenderer {

    private final LightPipeline flatLightPipeline;
    private final LightPipeline smoothLightPipeline;
    private final BlockColors blockColors;

    private final BakedQuadView quadView = new BakedQuadView();

    private BuilderResources resources;
    private TerrainBuilder terrainBuilder;
    private TerrainRenderType renderType;

    private IBlockState blockState;
    private BlockPos blockPos;
    private IBlockAccess renderRegion;

    private final boolean backFaceCulling = VulkanModConfig.getBool("backFaceCulling", true);

    /** TEMPORARY, see the LIGHTDIAG block in emitQuad. */
    private static final boolean LIGHT_DIAG = VulkanModConfig.getBool("LIGHTDIAG", false);
    private static int lightDiagCount;
    private static long lightDiagWindow = Long.MIN_VALUE;

    public BlockRenderer(LightPipeline flatLightPipeline, LightPipeline smoothLightPipeline) {
        this.flatLightPipeline = flatLightPipeline;
        this.smoothLightPipeline = smoothLightPipeline;
        this.blockColors = Minecraft.getMinecraft().getBlockColors();
    }

    public void setResources(BuilderResources resources) {
        this.resources = resources;
    }

    /**
     * @param pos section-local block position (0..16 on each axis)
     */
    public void renderBlock(IBlockState blockState, BlockPos blockPos, Vector3f pos) {
        this.blockState = blockState;
        this.blockPos = blockPos;
        this.renderRegion = this.resources.getRegion();

        TerrainRenderType renderType = TerrainRenderType.get(blockState.getBlock().getRenderLayer());
        renderType = TerrainRenderType.getRemapped(renderType);
        this.renderType = renderType;

        this.terrainBuilder = this.resources.builderPack.builder(renderType);
        this.terrainBuilder.setBlockAttributes(blockState);

        IBakedModel model = Minecraft.getMinecraft().getBlockRendererDispatcher().getModelForState(blockState);

        int lightValue = blockState.getLightValue(this.renderRegion, blockPos);
        boolean ao = Minecraft.isAmbientOcclusionEnabled()
                && lightValue == 0
                && model.isAmbientOcclusion();
        LightPipeline lighter = ao ? this.smoothLightPipeline : this.flatLightPipeline;

        // 1.12.2 equivalent of 1.13's IBlockState#getSeed
        long seed = MathHelper.getPositionRandom(blockPos);

        Vec3d blockOffset = blockState.getOffset(this.renderRegion, blockPos);
        float offsetX = (float) blockOffset.x;
        float offsetY = (float) blockOffset.y;
        float offsetZ = (float) blockOffset.z;

        for (EnumFacing face : EnumFacing.VALUES) {
            // Same cull test vanilla applies per quad, hoisted to the face bucket.
            if (!blockState.shouldSideBeRendered(this.renderRegion, blockPos, face)) {
                continue;
            }

            List<BakedQuad> quads = model.getQuads(blockState, face, seed);
            if (quads.isEmpty()) {
                continue;
            }

            this.emitQuads(quads, face, pos, lighter, offsetX, offsetY, offsetZ);
        }

        // Quads that are not assigned to any face (no cullface / general quads).
        List<BakedQuad> generalQuads = model.getQuads(blockState, null, seed);
        if (!generalQuads.isEmpty()) {
            this.emitQuads(generalQuads, null, pos, lighter, offsetX, offsetY, offsetZ);
        }
    }

    private void emitQuads(List<BakedQuad> quads, EnumFacing cullFace, Vector3f pos,
                           LightPipeline lighter, float offsetX, float offsetY, float offsetZ) {
        for (int i = 0, size = quads.size(); i < size; i++) {
            this.emitQuad(quads.get(i), cullFace, pos, lighter, offsetX, offsetY, offsetZ);
        }
    }

    private void emitQuad(BakedQuad quad, EnumFacing cullFace, Vector3f pos,
                          LightPipeline lighter, float offsetX, float offsetY, float offsetZ) {
        this.quadView.setQuad(quad);

        // --- tint ---------------------------------------------------------
        int tintIndex = this.quadView.getColorIndex();
        int tint = tintIndex >= 0
                ? this.blockColors.colorMultiplier(this.blockState, this.renderRegion, this.blockPos, tintIndex)
                : -1;

        // --- light --------------------------------------------------------
        QuadLightData quadLightData = this.resources.quadLightData;
        // 1.12.2 bakes only the fixed FACE shade into BakedQuad#getVertexData()
        // (FaceBakery.getFaceShadeColor). The pipeline's shade multiplier is that
        // same face shade, so asking for it here would darken every face twice.
        // With shade=false, br[] is the pure per-vertex AO term, which is NOT
        // baked into the quad and must be applied to the vertex colour to get
        // any corner-to-corner lighting gradient at all.
        // Celeritas (VintageBlockRenderer.getVertexLight) passes the per-quad
        // applyDiffuseLighting flag here, not a constant. The 2026-12-03 quad dump
        // confirmed every vanilla quad has a white BakedQuad colour despite
        // shouldApplyDiffuseLighting()==true, so the shade must come from the
        // pipeline - github's hardcoded `false` was dropping it entirely.
        lighter.calculate(this.quadView, this.blockPos, quadLightData,
                cullFace, this.quadView.lightFace(), this.quadView.hasShade());

        // TEMPORARY LIGHTDIAG=1: bounded dump of the exact per-quad numbers the
        // batched terrain path feeds into the compressed vertex. Clean-weather
        // screenshots still show a 9-17% excess on vertical faces while grass
        // tops match vanilla exactly; this distinguishes "wrong face shade"
        // (br too high) from "wrong lightmap" (lm too high) without guessing.
        if (LIGHT_DIAG
                && this.blockPos.getY() == 71
                && Math.abs(this.blockPos.getX()) <= 4
                && Math.abs(this.blockPos.getZ()) <= 4) {
            // Re-arm every 10 s: the first window is the world before BENCH_CMDS
            // places the leaf roof, later ones show the roof's effect.
            final long now = System.nanoTime();
            if (now - lightDiagWindow > 10_000_000_000L) {
                lightDiagWindow = now;
                lightDiagCount = 0;
            }
            if (lightDiagCount < 8) {
                ++lightDiagCount;
                final int c0 = this.quadView.getColor(0);
                final float[] b = quadLightData.br;
                final int[] l = quadLightData.lm;
                com.yuhan123.vulkanmod.VulkanMod.LOGGER.info(
                        "[LIGHTDIAG] face={} shadeFlag={} c0={} br=({},{},{},{}) lm=({},{},{},{})",
                        cullFace, this.quadView.hasShade(),
                        Integer.toHexString(c0),
                        String.format("%.3f", b[0]), String.format("%.3f", b[1]),
                        String.format("%.3f", b[2]), String.format("%.3f", b[3]),
                        Integer.toHexString(l[0]), Integer.toHexString(l[1]),
                        Integer.toHexString(l[2]), Integer.toHexString(l[3]));
            }
        }

        // --- target buffer ------------------------------------------------
        QuadFacing quadFacing = this.quadView.getQuadFacing();
        if (this.renderType == TerrainRenderType.TRANSLUCENT || !this.backFaceCulling) {
            quadFacing = QuadFacing.UNDEFINED;
        }

        TerrainBufferBuilder bufferBuilder = this.terrainBuilder.getBufferBuilder(quadFacing.ordinal());
        bufferBuilder.ensureCapacity();

        int packedNormal = this.quadView.getNormal();

        float[] brightness = quadLightData.br;
        int[] lights = quadLightData.lm;

        // Rotate triangles if needed to fix AO anisotropy
        int idx = QuadUtils.getIterationStartIdx(brightness, lights);

        final float baseX = pos.x() + offsetX;
        final float baseY = pos.y() + offsetY;
        final float baseZ = pos.z() + offsetZ;

        for (int i = 0; i < 4; i++) {
            float x = baseX + this.quadView.getX(idx);
            float y = baseY + this.quadView.getY(idx);
            float z = baseZ + this.quadView.getZ(idx);

            int color = multiplyColor(this.quadView.getColor(idx), tint);
            // br[] is pure AO now (see the shade=false call above). Vanilla
            // applies it through putColorMultiplier() in renderQuadsSmooth.
            // Without this, every vertex of a face has an identical colour and
            // smooth lighting looks completely flat.
            color = ColorUtil.ARGB.multiplyRGB(color, brightness[idx]);

            bufferBuilder.vertex(x, y, z,
                    ColorUtil.ARGB.toRGBA(color),
                    this.quadView.getU(idx),
                    this.quadView.getV(idx),
                    lights[idx],
                    packedNormal);

            idx = (idx + 1) & 0b11;
        }
    }

    private static int multiplyColor(int color, int tint) {
        if (tint == -1) {
            return color;
        }

        int a = (color >>> 24) & 0xFF;
        int r = ((color >> 16) & 0xFF) * ((tint >> 16) & 0xFF) / 255;
        int g = ((color >> 8) & 0xFF) * ((tint >> 8) & 0xFF) / 255;
        int b = (color & 0xFF) * (tint & 0xFF) / 255;

        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
