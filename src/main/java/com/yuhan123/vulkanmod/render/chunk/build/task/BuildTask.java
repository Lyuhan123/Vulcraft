package com.yuhan123.vulkanmod.render.chunk.build.task;

import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.WorldRenderer;
import com.yuhan123.vulkanmod.render.chunk.build.renderer.BlockRenderer;
import com.yuhan123.vulkanmod.render.chunk.build.renderer.FluidRenderer;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegion;
import com.yuhan123.vulkanmod.render.chunk.build.UploadBuffer;
import com.yuhan123.vulkanmod.render.chunk.build.thread.BuilderResources;
import com.yuhan123.vulkanmod.render.chunk.build.thread.ThreadBuilderPack;
import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.render.vertex.TerrainBufferBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import net.minecraft.world.chunk.BlockStateContainer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import static com.yuhan123.vulkanmod.config.VulkanModConfig.uniqueOpaqueLayer;
import static net.minecraft.init.Blocks.TRIPWIRE;

import java.util.concurrent.atomic.AtomicLong;

public class BuildTask extends ChunkTask {
    /** Diagnostics: sections actually compiled and how much vertex data they produced. */
    public static final AtomicLong BUILT_SECTIONS = new AtomicLong();
    public static final AtomicLong BUILT_BYTES = new AtomicLong();

    @Nullable
    protected RenderRegion region;

    /** Captured on the main thread together with the RenderRegion snapshot. */
    public final int queuedGeneration;

    /** True when the region was absent because surrounding chunks were not loaded. */
    public boolean missingChunk;

    /** Section origin captured with the RenderRegion snapshot, on the main thread. */
    public final int queuedX, queuedY, queuedZ;

    public BuildTask(RenderSection renderSection, RenderRegion renderRegion, boolean highPriority) {
        super(renderSection);
        this.region = renderRegion;
        this.highPriority = highPriority;
        this.queuedGeneration = renderSection.dirtyGeneration;
        this.queuedX = renderSection.xOffset;
        this.queuedY = renderSection.yOffset;
        this.queuedZ = renderSection.zOffset;
    }

    public String name() {
        return "rend_chk_rebuild";
    }

    public Result runTask(BuilderResources builderResources) {
        long startTime = System.nanoTime();

        if (this.cancelled.get()) {
            return Result.CANCELLED;
        }

        Vec3d vec3 = WorldRenderer.getCameraPos();
        float x = (float) vec3.x;
        float y = (float) vec3.y;
        float z = (float) vec3.z;
        CompileResult compileResult = this.compile(x, y, z, builderResources);

        BUILT_SECTIONS.incrementAndGet();
        long produced = 0;
        for (UploadBuffer uploadBuffer : compileResult.renderedLayers.values()) {
            if (uploadBuffer.getVertexBuffers() != null) {
                for (java.nio.ByteBuffer vertexBuffer : uploadBuffer.getVertexBuffers()) {
                    if (vertexBuffer != null) {
                        produced += vertexBuffer.remaining();
                    }
                }
            }
        }
        BUILT_BYTES.addAndGet(produced);

        CompiledSection compiledSection = new CompiledSection();
        compiledSection.blockEntities.addAll(compileResult.blockEntities);
        compiledSection.transparencyState = compileResult.transparencyState;
        compiledSection.isCompletelyEmpty = compileResult.renderedLayers.isEmpty();
        compileResult.compiledSection = compiledSection;

        if (this.cancelled.get()) {
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            return Result.CANCELLED;
        }

        taskDispatcher.scheduleSectionUpdate(compileResult);

        float buildTime = (System.nanoTime() - startTime) * 0.000001f;
        com.yuhan123.vulkanmod.render.util.PhaseProfiler.add(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.BUILD, (long) (buildTime * 1e6f));
        if (BENCH) {
            builderResources.updateBuildStats((int) buildTime);
        }

        return Result.SUCCESSFUL;
    }

    private CompileResult compile(float camX, float camY, float camZ, BuilderResources builderResources) {
        CompileResult compileResult = new CompileResult(this.section, true, this.queuedGeneration, this.queuedX, this.queuedY, this.queuedZ);

        BlockPos startBlockPos = new BlockPos(section.xOffset(), section.yOffset(), section.zOffset());
        VisGraph visGraph = new VisGraph();

        if (this.region == null) {
            compileResult.visibilitySet = visGraph.computeVisibility();
            // Only a *missing chunk* is "no data"; a null region for an empty
            // section is real information (clear the geometry).
            compileResult.hasRegionData = !this.missingChunk;
            return compileResult;
        }

        Vector3f pos = new Vector3f();
        ThreadBuilderPack bufferBuilders = builderResources.builderPack;
        setupBufferBuilders(bufferBuilders);

        this.region.loadBlockStates();

        builderResources.update(this.region, this.section);

        BlockRenderer blockRenderer = builderResources.blockRenderer;

        FluidRenderer fluidRenderer = builderResources.fluidRenderer;

        BlockPos.MutableBlockPos blockPos = new BlockPos.MutableBlockPos();

        int nonAirBlocks = 0;

        for (int y = 0; y < 16; ++y) {
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    blockPos.setPos(section.xOffset() + x, section.yOffset() + y, section.zOffset() + z);

                    IBlockState blockState = (IBlockState) this.region.getBlockState(blockPos);
                    if (!this.region.isAirBlock(blockPos)) {
                        nonAirBlocks++;
                    }
                    if (blockState.isOpaqueCube()) {
                        visGraph.setOpaqueCube(blockPos);
                    }

                    if (blockState.getBlock().hasTileEntity(blockState)) {
                        TileEntity blockEntity = this.region.getBlockEntity(blockPos);
                        if (blockEntity != null) {
                            this.handleBlockEntity(compileResult, blockEntity);
                        }
                    }

                    if (blockState.getMaterial().isLiquid()) {
                        fluidRenderer.renderLiquid(blockState, blockPos);
                    }

                    if (blockState.getRenderType() == EnumBlockRenderType.MODEL) {
                        pos.set(blockPos.getX() & 15, blockPos.getY() & 15, blockPos.getZ() & 15);
                        blockRenderer.renderBlock(blockState, blockPos, pos);
                    }
                }
            }
        }

        if (BUILT_SECTIONS.get() < 6) {
            int totalVertices = 0;
            long totalRemaining = 0;
            StringBuilder perType = new StringBuilder();

            for (TerrainRenderType renderType : TerrainRenderType.VALUES) {
                TerrainBuilder terrainBuilder = bufferBuilders.builder(renderType);
                int vertices = 0;
                long remaining = 0;

                for (int facing = 0; facing < QuadFacing.COUNT; facing++) {
                    TerrainBufferBuilder bufferBuilder = terrainBuilder.getBufferBuilder(facing);
                    vertices += bufferBuilder.getVertices();
                    remaining += bufferBuilder.getBuffer().remaining();
                }

                totalVertices += vertices;
                totalRemaining += remaining;
                perType.append(' ').append(renderType).append('=').append(vertices);
            }

        }

        TerrainBuilder trasnlucentTerrainBuilder = bufferBuilders.builder(TerrainRenderType.TRANSLUCENT);
        if (trasnlucentTerrainBuilder.getBufferBuilder(QuadFacing.UNDEFINED.ordinal()).getVertices() > 0) {
            trasnlucentTerrainBuilder.setupQuadSortingPoints();
            trasnlucentTerrainBuilder.setupQuadSorting(camX - (float) startBlockPos.getX(), camY - (float) startBlockPos.getY(), camZ - (float) startBlockPos.getZ());
            compileResult.transparencyState = trasnlucentTerrainBuilder.getSortState();
        }

        for (TerrainRenderType renderType : TerrainRenderType.VALUES) {
            TerrainBuilder builder = bufferBuilders.builder(renderType);

            TerrainBuilder.DrawState drawState = builder.endDrawing();

            UploadBuffer uploadBuffer = new UploadBuffer(builder, drawState);
            compileResult.renderedLayers.put(renderType, uploadBuffer);

            builder.clear();
        }

        compileResult.visibilitySet = visGraph.computeVisibility();
        this.region = null;
        return compileResult;
    }

    private void setupBufferBuilders(ThreadBuilderPack builderPack) {
        for (TerrainRenderType renderType : TerrainRenderType.VALUES) {
            TerrainBuilder bufferBuilder = builderPack.builder(renderType);
            bufferBuilder.begin();
        }
    }

    private TerrainBuilder getTerrainBuilder(ThreadBuilderPack bufferBuilders, TerrainRenderType renderType) {
        renderType = compactRenderTypes(renderType);
        return bufferBuilders.builder(renderType);
    }

    private TerrainRenderType compactRenderTypes(TerrainRenderType renderType) {
        if (uniqueOpaqueLayer) {
            renderType = switch (renderType) {
                case SOLID, CUTOUT, CUTOUT_MIPPED -> TerrainRenderType.CUTOUT_MIPPED;
                case TRANSLUCENT -> TerrainRenderType.TRANSLUCENT;
            };
        } else {
            renderType = switch (renderType) {
                case SOLID, CUTOUT_MIPPED -> TerrainRenderType.CUTOUT_MIPPED;
                case CUTOUT -> TerrainRenderType.CUTOUT;
                case TRANSLUCENT -> TerrainRenderType.TRANSLUCENT;
            };
        }

        return renderType;
    }

    private <E extends TileEntity> void handleBlockEntity(CompileResult compileResult, E blockEntity) {
        TileEntitySpecialRenderer<E> blockEntityRenderer = TileEntityRendererDispatcher.instance.getRenderer(blockEntity);
        if (blockEntityRenderer != null) {

            if (blockEntityRenderer.isGlobalRenderer(blockEntity)) {
                compileResult.globalBlockEntities.add(blockEntity);
            } else {
                compileResult.blockEntities.add(blockEntity);
            }
        }

    }
}
