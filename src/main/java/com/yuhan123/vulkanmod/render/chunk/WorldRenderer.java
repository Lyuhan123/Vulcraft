package com.yuhan123.vulkanmod.render.chunk;

import com.google.common.collect.Sets;
import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.mixin.chunk.ChunkAccessor;
import com.yuhan123.vulkanmod.mixin.chunk.ChunkProviderClientAccessor;
import com.yuhan123.vulkanmod.render.profiling.BuildTimeProfiler;
import com.yuhan123.vulkanmod.render.profiling.Profiler;
import com.yuhan123.vulkanmod.vulkan.texture.SamplerManager;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.ClassInheritanceMultiMap;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.PipelineManager;
import com.yuhan123.vulkanmod.render.chunk.buffer.DrawBuffers;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegionBuilder;
import com.yuhan123.vulkanmod.render.chunk.build.task.TaskDispatcher;
import com.yuhan123.vulkanmod.render.chunk.build.task.ChunkTask;
import com.yuhan123.vulkanmod.render.chunk.build.task.BuildTask;
import com.yuhan123.vulkanmod.render.chunk.graph.SectionGraph;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.VRenderSystem;
import com.yuhan123.vulkanmod.vulkan.texture.VulkanImage;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.Buffer;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import com.yuhan123.vulkanmod.vulkan.memory.MemoryTypes;
import com.yuhan123.vulkanmod.vulkan.shader.GraphicsPipeline;
import com.yuhan123.vulkanmod.vulkan.texture.VTextureSelector;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.*;
import java.util.function.Consumer;

import static com.yuhan123.vulkanmod.config.VulkanModConfig.builderThreads;
import static com.yuhan123.vulkanmod.config.VulkanModConfig.uniqueOpaqueLayer;
import static com.yuhan123.vulkanmod.render.chunk.util.Util.posToSectionCoord;

public class WorldRenderer {
    private static final boolean GEOM_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("GEOMDIAG", false);
    private static WorldRenderer INSTANCE;

    private final Minecraft minecraft;
    private WorldClient level;
    private int renderDistance;

    private Vec3d cameraPos;
    private int lastCameraSectionX;
    private int lastCameraSectionY;
    private int lastCameraSectionZ;
    private float lastCameraX;
    private float lastCameraY;
    private float lastCameraZ;
    private float lastCamRotX;
    private float lastCamRotY;

    private SectionGrid sectionGrid;

    private SectionGraph sectionGraph;
    private boolean graphNeedsUpdate;

    private final Set<TileEntity> globalBlockEntities = Sets.newHashSet();

    private final Consumer<Entity> addEntity;

    private final TaskDispatcher taskDispatcher;

    private double xTransparentOld;
    private double yTransparentOld;
    private double zTransparentOld;

    IndirectBuffer[] indirectBuffers;

    public RenderRegionBuilder renderRegionCache;

    private long lastChunkDebugLog;


    private final List<Runnable> onAllChangedCallbacks = new ObjectArrayList<>();

    private WorldRenderer() {
        this.minecraft = Minecraft.getMinecraft();

        this.renderRegionCache = new RenderRegionBuilder();
        this.taskDispatcher = new TaskDispatcher();
        ChunkTask.setTaskDispatcher(this.taskDispatcher);
        allocateIndirectBuffers();
        TerrainRenderType.updateMapping();

        for (int i = 0; i < 2; i++) {
            multipassEntities[i] = new ObjectArrayList<>();
        }

        this.addEntity = entity -> {
            for (int i = 0; i < 2; i++) {
                if (entity.shouldRenderInPass(i)) {
                    multipassEntities[i].add(entity);
                }
            }
        };

        Renderer.getInstance().addOnResizeCallback(() -> {
            if (this.indirectBuffers.length != Renderer.getFramesNum())
                allocateIndirectBuffers();
        });
    }

    private void allocateIndirectBuffers() {
        if (this.indirectBuffers != null)
            Arrays.stream(this.indirectBuffers).forEach(Buffer::scheduleFree);

        this.indirectBuffers = new IndirectBuffer[Renderer.getFramesNum()];

        for (int i = 0; i < this.indirectBuffers.length; ++i) {
            this.indirectBuffers[i] = new IndirectBuffer(1000000, MemoryTypes.HOST_MEM);
        }
    }

    public static WorldRenderer init() {
        if (INSTANCE != null)
            return INSTANCE;
        else
            return INSTANCE = new WorldRenderer();
    }

    public static WorldRenderer getInstance() {
        return INSTANCE;
    }

    public static WorldClient getLevel() {
        return INSTANCE.level;
    }

    public static Vec3d getCameraPos() {
        return INSTANCE.cameraPos;
    }

    private void benchCallback() {
        BuildTimeProfiler.runBench(this.graphNeedsUpdate || !this.taskDispatcher.isIdle());
    }

    public void setupRenderer(Entity viewEntity, double partialTicks, ICamera frustum, boolean isCapturedFrustum, boolean spectator) {
        Profiler profiler = Profiler.getMainProfiler();
        profiler.push("Setup_Renderer");

        // Keep the previous frame's totals readable from the BENCH line;
        // reading frame* directly here always saw a freshly zeroed counter.
        DrawBuffers.lastFrameDraws = DrawBuffers.frameDraws;
        DrawBuffers.lastFrameIndices = DrawBuffers.frameIndices;
        DrawBuffers.lastFrameVertices = DrawBuffers.frameVertices;
        if (GEOM_DIAG && DrawBuffers.lastFrameDraws > 0) {
            com.yuhan123.vulkanmod.VulkanMod.LOGGER.info(
                    "[GEOMDIAG] draws={} indices={} vertices={}",
                    DrawBuffers.lastFrameDraws, DrawBuffers.lastFrameIndices,
                    DrawBuffers.lastFrameVertices);
        }
        DrawBuffers.frameDraws = 0;
        DrawBuffers.frameIndices = 0;
        DrawBuffers.frameVertices = 0;

        benchCallback();

        Vec3d eye = viewEntity.getPositionEyes((float) partialTicks);
        this.cameraPos = new Vec3d(eye.x, eye.y - viewEntity.getEyeHeight(), eye.z);
        if (this.minecraft.gameSettings.renderDistanceChunks != this.renderDistance) {
            this.allChanged();
        }

        this.level.profiler.startSection("camera");
        float cameraX = (float) cameraPos.x;
        float cameraY = (float) cameraPos.y;
        float cameraZ = (float) cameraPos.z;
        int sectionX = posToSectionCoord(cameraX);
        int sectionY = posToSectionCoord(cameraY);
        int sectionZ = posToSectionCoord(cameraZ);

        profiler.push("reposition");
        if (this.lastCameraSectionX != sectionX || this.lastCameraSectionY != sectionY || this.lastCameraSectionZ != sectionZ) {
            this.lastCameraSectionX = sectionX;
            this.lastCameraSectionY = sectionY;
            this.lastCameraSectionZ = sectionZ;
            this.sectionGrid.repositionCamera(cameraX, cameraZ);
        }
        profiler.pop();

        double entityDistanceScaling = this.minecraft.gameSettings.renderDistanceChunks;
        Entity.setRenderDistanceWeight(Math.clamp((double) this.renderDistance / 8.0D, 1.0D, 2.5D) * entityDistanceScaling);

        this.level.profiler.endStartSection("cull");
        this.minecraft.profiler.endStartSection("culling");

        this.minecraft.profiler.endStartSection("update");

        boolean cameraMoved = false;
        float d_xRot = Math.abs(viewEntity.rotationPitch - this.lastCamRotX);
        float d_yRot = Math.abs(viewEntity.rotationYaw - this.lastCamRotY);
        cameraMoved |= d_xRot > 2.0f || d_yRot > 2.0f;

        cameraMoved |= cameraX != this.lastCameraX || cameraY != this.lastCameraY || cameraZ != this.lastCameraZ;
        this.graphNeedsUpdate |= cameraMoved;

        // GRAPHREFRESH: rebuild the section graph every frame instead of only
        // when the camera moves >2 deg or crosses a block.
        //
        // The graph is what applies frustum culling: a section that fails the
        // frustum test is never added to the draw queue, and nothing re-tests it
        // until the next graph update. With a pinned camera (bench) that means
        // the queue keeps whatever the single post-teleport update produced -
        // measured as terrain submitted in all 12 azimuth sectors, i.e. no
        // frustum culling at all. This switch makes the graph behave like
        // vanilla's per-frame cull and shows how much of the geometry that costs.
        if (com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("GRAPHREFRESH", false)) {
            this.graphNeedsUpdate = true;
        }

        if (!isCapturedFrustum) {
            //Debug
//            this.graphNeedsUpdate = true;

            if (this.graphNeedsUpdate) {
                this.graphNeedsUpdate = false;
                this.lastCameraX = cameraX;
                this.lastCameraY = cameraY;
                this.lastCameraZ = cameraZ;
                this.lastCamRotX = viewEntity.rotationPitch;
                this.lastCamRotY = viewEntity.rotationYaw;

                final long __phaseGraph = com.yuhan123.vulkanmod.render.util.PhaseProfiler.start(
                        com.yuhan123.vulkanmod.render.util.PhaseProfiler.GRAPH);
                this.sectionGraph.update(frustum, spectator, viewEntity, partialTicks);
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.stop(
                        com.yuhan123.vulkanmod.render.util.PhaseProfiler.GRAPH, __phaseGraph);
            }
        }

        this.indirectBuffers[Renderer.getCurrentFrame()].reset();

        this.minecraft.profiler.endSection();
        profiler.pop();
    }

    public void uploadSections() {
        final long __phaseUpload = com.yuhan123.vulkanmod.render.util.PhaseProfiler.start(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.UPLOAD);
        this.minecraft.profiler.startSection("upload");

        Profiler profiler = Profiler.getMainProfiler();
        profiler.push("Uploads");

        try {
            if (this.taskDispatcher.updateSections())
                this.graphNeedsUpdate = true;
        } catch (Exception e) {
            VulkanMod.LOGGER.error(e.getMessage());
            allChanged();
        }

        profiler.pop();

        this.minecraft.profiler.endSection();
        com.yuhan123.vulkanmod.render.util.PhaseProfiler.stop(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.UPLOAD, __phaseUpload);
    }

    public boolean isSectionCompiled(BlockPos blockPos) {
        RenderSection renderSection = this.sectionGrid.getSectionAtBlockPos(blockPos);
        return renderSection != null && renderSection.isCompiled();
    }

    public void allChanged() {
            this.renderRegionCache.clear();
            this.taskDispatcher.createThreads(builderThreads);

            this.graphNeedsUpdate = true;

            this.renderDistance = this.minecraft.gameSettings.renderDistanceChunks;
            if (ChunkStatusMap.INSTANCE != null) {
                ChunkStatusMap.INSTANCE.updateDistance(this.renderDistance);
            }
            if (this.sectionGrid != null) {
                this.sectionGrid.freeAllBuffers();
            }

            this.taskDispatcher.clearBatchQueue();
            synchronized (this.globalBlockEntities) {
                this.globalBlockEntities.clear();
            }

            this.sectionGrid = new SectionGrid(this.level, this.renderDistance);
            this.sectionGraph = new SectionGraph(this.level, this.sectionGrid, this.taskDispatcher);

            this.onAllChangedCallbacks.forEach(Runnable::run);

            Entity entity = this.minecraft.getRenderViewEntity();
            if (entity != null) {
                this.sectionGrid.repositionCamera(entity.posX, entity.posZ);
            }
    }

    public void setLevel(@Nullable WorldClient level) {
        this.lastCameraX = Float.MIN_VALUE;
        this.lastCameraY = Float.MIN_VALUE;
        this.lastCameraZ = Float.MIN_VALUE;
        this.lastCameraSectionX = Integer.MIN_VALUE;
        this.lastCameraSectionY = Integer.MIN_VALUE;
        this.lastCameraSectionZ = Integer.MIN_VALUE;

//        this.entityRenderDispatcher.setLevel(level);
        this.level = level;
        // NOTE: this.renderDistance is still 0 here on the first join (allChanged() sets it),
        // so size the status map from the actual option instead.
        ChunkStatusMap.createInstance(this.minecraft.gameSettings.renderDistanceChunks);
        if (level != null) {
            this.allChanged();
        } else {
            if (this.sectionGrid != null) {
                this.sectionGrid.freeAllBuffers();
                this.sectionGrid = null;
            }

            this.taskDispatcher.stopThreads();

            this.graphNeedsUpdate = true;
        }

    }

    public void addOnAllChangedCallback(Runnable runnable) {        this.onAllChangedCallbacks.add(runnable);
    }

    public void clearOnAllChangedCallbacks() {
        this.onAllChangedCallbacks.clear();
    }

    public void renderSectionLayer(BlockRenderLayer renderType, double partialTicks, Entity entityIn) {
        if (renderType == BlockRenderLayer.SOLID) {
            com.yuhan123.vulkanmod.render.chunk.buffer.BandDiag.beginFrame();
        }
        final long __phaseTerrain = com.yuhan123.vulkanmod.render.util.PhaseProfiler.start(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.TERRAIN);
        TerrainRenderType terrainRenderType = TerrainRenderType.get(renderType);
//        renderType.setupRenderState();

        Vec3d camera = entityIn.getPositionEyes((float) partialTicks);

        double camX = camera.x;
        // The intercepted GL modelview already carries translate(0, -eyeHeight, 0),
        // so the ModelOffset here must use the FOOT position, not the eye. Using
        // getPositionEyes()'s y double-subtracts the eye height and shifts every
        // section up by ~1.62 blocks.
        double camY = camera.y - entityIn.getEyeHeight();
        double camZ = camera.z;
        this.sortTranslucentSections(camX, camY, camZ);

        this.minecraft.profiler.startSection("filterempty");
        this.minecraft.profiler.endStartSection("render_" + renderType);

        // NOTERRAIN=1 draws no terrain at all. If the garbage survives that, it
        // is not terrain and every hour spent in the chunk builder was spent in
        // the wrong file.
        if (com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("NOTERRAIN", false)) {
            return;
        }
        // SKIP_LAYER: 1=SOLID 2=CUTOUT 3=CUTOUT_MIPPED 4=TRANSLUCENT.
        // Layer separation for the atlas-geometry artefact, no rebuild needed.
        final int skipLayer = com.yuhan123.vulkanmod.config.VulkanModConfig.getInt("SKIP_LAYER", 0);
        if (skipLayer > 0 && terrainRenderType.ordinal() + 1 == skipLayer) {
            return;
        }

        final boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT;
        // INDIRECT=0 forces the per-draw path. The two differ only in how the
        // draws reach the GPU (a command buffer vs vkCmdDrawIndexed), so this is
        // the cleanest way to split "the command buffer is wrong" from "the
        // uploaded geometry is wrong".
        final boolean indirectDraw =
                com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("INDIRECT", false);

        VRenderSystem.setPrimitiveTopologyGL(GL11.GL_TRIANGLES);

        Renderer renderer = Renderer.getInstance();
        GraphicsPipeline pipeline = PipelineManager.getTerrainShader(terrainRenderType);
        renderer.bindGraphicsPipeline(pipeline);

        // @Overwrite renderBlockLayer skips vanilla's bindTexture(LOCATION_BLOCKS_TEXTURE),
        // so publish the atlas ourselves. Terrain owns PRIVATE slot 8: sharing slot 0
        // with the GUI meant a GUI atlas bound later in the same command buffer replaced
        // the terrain descriptor at submit time - the "flickering GUI atlas" artefact.
        VkGlTexture blockAtlas = VkGlTexture.getTexture(this.minecraft.getTextureMapBlocks().getGlTextureId());
        if (blockAtlas != null && blockAtlas.getVulkanImage() != null) {
            VTextureSelector.bindTexture(8, blockAtlas.getVulkanImage());
        }

        VTextureSelector.bindShaderTextures(pipeline);

        IndexBuffer indexBuffer = Renderer.getDrawer().getQuadsIndexBuffer().getIndexBuffer();
        Renderer.getDrawer().bindIndexBuffer(Renderer.getCommandBuffer(), indexBuffer, indexBuffer.indexType.value);

        int currentFrame = Renderer.getCurrentFrame();
        Set<TerrainRenderType> allowedRenderTypes = uniqueOpaqueLayer ? TerrainRenderType.COMPACT_RENDER_TYPES : TerrainRenderType.SEMI_COMPACT_RENDER_TYPES;
        if (allowedRenderTypes.contains(terrainRenderType)) {
            terrainRenderType.setCutoutUniform();

            for (Iterator<ChunkArea> iterator = this.sectionGraph.getChunkAreaQueue().iterator(isTranslucent); iterator.hasNext(); ) {
                ChunkArea chunkArea = iterator.next();
                var queue = chunkArea.sectionQueue;
                DrawBuffers drawBuffers = chunkArea.drawBuffers;

                renderer.uploadAndBindUBOs(pipeline);
                if (drawBuffers.getAreaBuffer(terrainRenderType) != null && queue.size() > 0) {

                    drawBuffers.bindBuffers(Renderer.getCommandBuffer(), pipeline, terrainRenderType, camX, camY, camZ);
                    renderer.uploadAndBindUBOs(pipeline);

                    if (indirectDraw)
                        drawBuffers.buildDrawBatchesIndirect(cameraPos, indirectBuffers[currentFrame], queue, terrainRenderType);
                    else
                        drawBuffers.buildDrawBatchesDirect(cameraPos, queue, terrainRenderType);
                }
            }
        }

        // Flush every layer, not just CUTOUT. uniqueOpaqueLayer remaps SOLID and
        // CUTOUT_MIPPED onto CUTOUT_MIPPED, so a CUTOUT layer is never drawn and
        // its upload never happened - leaving the GPU-side indirect buffer empty
        // and every terrain draw a silent no-op.
        indirectBuffers[currentFrame].submitUploads();
//            uniformBuffers.submitUploads();

        // 2026-12-02 HOT-PATH LOG OFF: this block runs once per terrain layer per
        // frame (4x/frame) and its argument list alone touches four atomics and
        // two config-independent getters, whether or not chunkDebug is set. The
        // gate is a runtime map lookup, so it is not free either. Uncomment to
        // restore the layer report.
        // if (VulkanModConfig.getBool("chunkDebug", false)) {
        //     long now = System.currentTimeMillis();
        //     if (now - this.lastChunkDebugLog > 1000L) {
        //         this.lastChunkDebugLog = now;
        //                 terrainRenderType,
        //                 this.sectionGraph.getChunkAreaQueue().queue().size(),
        //                 this.sectionGraph.getSectionQueue().size(),
        //                 DrawBuffers.lastDrawCount,
        //                 DrawBuffers.frameDraws,
        //                 DrawBuffers.frameIndices,
        //                 BuildTask.BUILT_SECTIONS.get(),
        //                 BuildTask.BUILT_BYTES.get() / 1024,
        //                 DrawBuffers.UPLOADED_BYTES.get() / 1024,
        //                 DrawBuffers.UPLOADED_SECTIONS.get(),
        //                 VRenderSystem.getShaderFogStart(),
        //                 VRenderSystem.getShaderFogEnd(), DrawBuffers.POS_OFFSET);
        //     }
        // }

        // Need to reset push constants in case the pipeline will still be used for rendering.
        // The terrain push carries the chunk-area origin, so leaving it set would leak a
        // section-relative offset into whatever draws next.
        VRenderSystem.setModelOffset(0, 0, 0);
        if (!indirectDraw) {
            renderer.pushConstants(pipeline);
        }

//        this.minecraft.profiler.endSection()();
//        renderType.clearRenderState();
        com.yuhan123.vulkanmod.render.util.PhaseProfiler.stop(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.TERRAIN, __phaseTerrain);
    }

//    public void renderSectionLayer(TerrainRenderType renderType, double camX, double camY, double camZ, Matrix4f modelView, Matrix4f projection) {
//        Renderer.getInstance().getMainPass().rebindMainTarget();
//
//        this.sortTranslucentSections(camX, camY, camZ);
//
//        final boolean isTranslucent = renderType == TerrainRenderType.TRANSLUCENT;
//        boolean indirectDraw = true;
//
//        if (!isTranslucent) {
//            GlStateManager.disableBlend();
//        } else {
//            GlStateManager.enableBlend();
//            VRenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
//        }
//
//        VRenderSystem.enableCull();
//        VRenderSystem.depthFunc(GL11.GL_LEQUAL);
//
//        GlStateManager.enableDepth();
//        GlStateManager.depthMask(true);
//
//        GlStateManager.colorMask(true, true, true, true);
//        GlStateManager.disablePolygonOffset();
//        VRenderSystem.setPolygonModeGL(GL11.GL_FILL);
//
//        VRenderSystem.applyMVP(modelView, projection);
//        VRenderSystem.setPrimitiveTopologyGL(GL11.GL_TRIANGLES);
//
//        Renderer renderer = Renderer.getInstance();
//        GraphicsPipeline pipeline = PipelineManager.getTerrainShader(renderType);
//        renderer.bindGraphicsPipeline(pipeline);
//
//        TextureManager textureManager = Minecraft.getMinecraft().getTextureManager();
//        AbstractTexture atlasTexture = (AbstractTexture) textureManager.getTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
//        var texView = atlasTexture.getTextureView();
//        boolean useAnisotropy = this.minecraft.options.textureFiltering().get() == TextureFilteringMethod.ANISOTROPIC;
//        int maxAnisotropy = this.minecraft.options.maxAnisotropyValue();
//        var texture = (VkGpuTexture)texView.texture();
//
//        if (this.terrainSampler == 0L) {
//            this.terrainSampler = SamplerManager.getSampler(true, true, texture.getVulkanImage().mipLevels - 1, useAnisotropy, maxAnisotropy);
//        }
//
//        texture.getVulkanImage().setSampler(this.terrainSampler);
//
//        VRenderSystem.setShaderTexture(0, texView);
//        VRenderSystem.setShaderTexture(2, Minecraft.getInstance().gameRenderer.lightTexture().getTextureView());
//
//        VTextureSelector.bindShaderTextures(pipeline);
//
//        int atlasTexWidth = texView.getWidth(0);
//        int atlasTexHeight = texView.getHeight(0);
//
//        VRenderSystem.setTextureSize(atlasTexWidth, atlasTexHeight);
//        VRenderSystem.setCurrentTime((int) System.currentTimeMillis());
//
//        long currentTimeMs = System.currentTimeMillis();
//        float fadeTime = Minecraft.getInstance().options.chunkSectionFadeInTime().get().floatValue();
//        int fadeTimeMs = (int) (fadeTime * 1000);
//        float fadeTimeInv = fadeTime > 0 ? 1 / (fadeTime * 1000) : 1;
//
//        IndexBuffer indexBuffer = Renderer.getDrawer().getQuadsIndexBuffer().getIndexBuffer();
//        Renderer.getDrawer().bindIndexBuffer(Renderer.getCommandBuffer(), indexBuffer, indexBuffer.indexType.value);
//
//        int currentFrame = Renderer.getCurrentFrame();
//        Set<TerrainRenderType> allowedRenderTypes = Initializer.CONFIG.uniqueOpaqueLayer ? TerrainRenderType.COMPACT_RENDER_TYPES : TerrainRenderType.SEMI_COMPACT_RENDER_TYPES;
//        if (allowedRenderTypes.contains(renderType)) {
//            renderType.setCutoutUniform();
//
//            for (Iterator<ChunkArea> iterator = this.sectionGraph.getChunkAreaQueue().iterator(isTranslucent); iterator.hasNext(); ) {
//                ChunkArea chunkArea = iterator.next();
//                var queue = chunkArea.sectionQueue;
//                DrawBuffers drawBuffers = chunkArea.drawBuffers;
//
//                if (drawBuffers.getAreaBuffer(renderType) != null && queue.size() > 0) {
//
//                    drawBuffers.bindBuffers(Renderer.getCommandBuffer(), pipeline, renderType,
//                            camX, camY, camZ,
//                            currentTimeMs, fadeTimeMs, fadeTimeInv);
//
//                    renderer.uploadAndBindUBOs(pipeline);
//
//                    if (indirectDraw) {
//                        drawBuffers.buildDrawBatchesIndirect(cameraPos, indirectBuffers[currentFrame], queue, renderType);
//                    }
//                    else {
//                        drawBuffers.buildDrawBatchesDirect(cameraPos, queue, renderType);
//                    }
//                }
//            }
//        }
//
//        if (renderType == TerrainRenderType.CUTOUT || renderType == TerrainRenderType.TRIPWIRE) {
//            indirectBuffers[currentFrame].submitUploads();
////            uniformBuffers.submitUploads();
//        }
//
//        // Need to reset push constants in case the pipeline will still be used for rendering
//        if (!indirectDraw) {
//            VRenderSystem.setModelOffset(0, 0, 0);
//            renderer.pushConstants(pipeline);
//        }
//
//        zone.close();
//    }

    private void sortTranslucentSections(double camX, double camY, double camZ) {
        this.minecraft.profiler.startSection("translucent_sort");
        double d0 = camX - this.xTransparentOld;
        double d1 = camY - this.yTransparentOld;
        double d2 = camZ - this.zTransparentOld;
//        if (d0 * d0 + d1 * d1 + d2 * d2 > 1.0D) {
        if (d0 * d0 + d1 * d1 + d2 * d2 > 2.0D) {
            this.xTransparentOld = camX;
            this.yTransparentOld = camY;
            this.zTransparentOld = camZ;
            int j = 0;

            Iterator<RenderSection> iterator = this.sectionGraph.getSectionQueue().iterator(false);

            while (iterator.hasNext() && j < 15) {
                RenderSection section = iterator.next();

                section.resortTransparency(this.taskDispatcher);

                ++j;
            }
        }

        this.minecraft.profiler.endSection();
    }

    /**
     * The block entity pass.
     *
     * <p>Same root cause as {@link #collectEntities}: vanilla draws tile entities
     * out of {@code renderInfos}, which only {@code setupTerrain} fills, and that
     * method is overwritten here - so chests, signs, banners and every other tile
     * entity renderer were skipped along with the entities.
     *
     * <p>The per-section lists are already built at chunk-compile time
     * ({@code BuildTask.handleBlockEntity} splits renderers into per-section and
     * "global" ones, the latter registered into {@code RenderGlobal.setTileEntities}
     * and therefore still drawn by vanilla's own third loop - that one does not
     * depend on {@code renderInfos}).
     *
     * <p>Offsets come from {@code TileEntityRendererDispatcher.staticPlayerX/Y/Z},
     * which vanilla sets at the top of {@code renderEntities} from the interpolated
     * last-tick camera position; the 3-arg {@code render(te, partialTicks, -1)} form
     * reads them. Passing explicit camera offsets (the 5-arg form) would apply the
     * offset twice and shift every chest by a frame of movement.
     *
     * <p>{@code preDrawBatch}/{@code drawBatch} bracket the loop exactly like
     * vanilla: batched tile entity renderers are flushed once per pass.
     */
    public void collectBlockEntities(ICamera camera, float partialTicks, int pass) {
        Profiler profiler = Profiler.getMainProfiler();
        profiler.push("Block-entities");

        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        dispatcher.preDrawBatch();

        for (RenderSection renderSection : this.sectionGraph.getBlockEntitiesSections()) {
            List<TileEntity> list = renderSection.getCompiledSection().getBlockEntities();
            //noinspection ForLoopReplaceableByForEach
            for (int i = 0, n = list.size(); i < n; ++i) {
                TileEntity blockEntity = list.get(i);
                if (!blockEntity.shouldRenderInPass(pass)) {
                    continue;
                }
                if (!camera.isBoundingBoxInFrustum(blockEntity.getRenderBoundingBox())) {
                    continue;
                }
                dispatcher.render(blockEntity, partialTicks, -1);
            }
        }

        dispatcher.drawBatch(pass);

        profiler.pop();
    }

    private final it.unimi.dsi.fastutil.objects.ObjectArrayList<Entity>[] multipassEntities = new ObjectArrayList[2];

    public ObjectArrayList[] getLoadedEntities() {
        return multipassEntities;
    }

    /**
     * The entity pass.
     *
     * <p>Vanilla {@code RenderGlobal.renderEntities} does not iterate the loaded
     * entity list: both of its loops walk {@code renderInfos} (the visible
     * {@code ContainerLocalRenderInformation} list) and read the entities out of
     * each section's {@code Chunk.getEntityLists()}. {@code setupTerrain} is the
     * only writer of that list, and it is {@code @Overwrite}n here to drive the
     * Vulkan section grid instead - so the list stays empty forever and the whole
     * entity (and block entity) pass degenerates to zero iterations, without any
     * culling decision ever being taken.
     *
     * <p>This is the replacement traversal: walk {@code WorldClient
     * .getLoadedEntityList()} directly - the client list is exactly the set of
     * entities vanilla would find across the sections, minus the 8192-entry chunk
     * map probe per iteration - and apply vanilla's per-entity filters in the same
     * order: render pass, range/frustum ({@code RenderManager.shouldRender} plus
     * the riding exception), first-person self, and the 0..256 column check.
     * Multipass entities (dragon/wither style overlays) are replayed after the
     * loop, matching vanilla's second list.
     *
     * <p>Translucent entity sorting is not per-section here, so entities are drawn
     * in list order; they are depth tested, only their blend order can differ.
     */
    public void collectEntities() {
        WorldClient level = this.level;
        if (level == null) {
            return;
        }

        // Clear once per collect, not after every chunk. Clearing inside the
        // chunk loop threw away every entity added by that chunk and left the
        // lists empty when the method returned.
        for (int i = 0; i < 2; i++) {
            this.multipassEntities[i].clear();
        }

        var provider = level.getChunkProvider();
        var loadedChunks = ((ChunkProviderClientAccessor) provider).getLoadedChunks();
        for (Chunk chunk : loadedChunks.values()) {
            if (!((ChunkAccessor) chunk).getHasEntities()) {
                continue;
            }
            ClassInheritanceMultiMap<Entity>[] entityMaps = chunk.getEntityLists();
            for (ClassInheritanceMultiMap<Entity> map : entityMaps) {
                map.forEach(addEntity);
            }
        }
    }

    public void scheduleGraphUpdate() {
        this.graphNeedsUpdate = true;
    }

    public boolean graphNeedsUpdate() {
        return this.graphNeedsUpdate;
    }

    public int getVisibleSectionsCount() {
        return this.sectionGraph.getSectionQueue().size();
    }

    public void setSectionDirty(int x, int y, int z, boolean flag) {
        if (this.sectionGrid == null) {
            return;
        }

        this.sectionGrid.setDirty(x, y, z, flag);

        this.renderRegionCache.remove(x, z);
    }

    public SectionGrid getSectionGrid() {
        return this.sectionGrid;
    }

    public ChunkAreaManager getChunkAreaManager() {
        return this.sectionGrid.chunkAreaManager;
    }

    public TaskDispatcher getTaskDispatcher() {
        return taskDispatcher;
    }

    public short getLastFrame() {
        return this.sectionGraph.getLastFrame();
    }

    public int getRenderDistance() {
        return this.renderDistance;
    }

    public String getChunkStatistics() {
        return this.sectionGraph.getStatistics();
    }

    public void cleanUp() {
        if (indirectBuffers != null)
            Arrays.stream(indirectBuffers).forEach(Buffer::scheduleFree);
    }

}
