package com.yuhan123.vulkanmod.render.chunk.buffer;

import net.minecraft.client.renderer.Vector3d;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import com.yuhan123.vulkanmod.render.PipelineManager;
import com.yuhan123.vulkanmod.render.chunk.ChunkAreaManager;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.build.UploadBuffer;
import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.render.chunk.util.StaticQueue;
import com.yuhan123.vulkanmod.render.vertex.CustomVertexFormat;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.VRenderSystem;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import com.yuhan123.vulkanmod.vulkan.shader.Pipeline;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.util.EnumMap;

import com.yuhan123.vulkanmod.render.vertex.CustomVertexFormat;
import static com.yuhan123.vulkanmod.render.vertex.CustomVertexFormat.COMPRESSED_TERRAIN;
import static com.yuhan123.vulkanmod.render.vertex.TerrainRenderType.*;
import static org.lwjgl.vulkan.VK10.*;

public class DrawBuffers {
    public static final int VERTEX_SIZE = CustomVertexFormat.COMPRESSED_TERRAIN.getSize();
    // Must match TerrainBuilder's index type: the sorted index AreaBuffer is
    // bound once for all translucent draws, so one section writing UINT32
    // while the rest write UINT16 corrupts every index in that batch.
    public static final int INDEX_SIZE = Integer.BYTES;

    private static final int CMD_STRIDE = 32;

    private static final long cmdBufferPtr = MemoryUtil.nmemAlignedAlloc(CMD_STRIDE, (long) ChunkAreaManager.AREA_SIZE * QuadFacing.COUNT * CMD_STRIDE);

    private final int index;
    private final Vector3i origin;
    private final int minHeight;

    private boolean allocated = false;
    AreaBuffer indexBuffer;
    private final EnumMap<TerrainRenderType, AreaBuffer> vertexBuffers = new EnumMap<>(TerrainRenderType.class);

    long drawParamsPtr;
    final int[] sectionIndices = new int[512];
    final int[] masks = new int[512];
    /** BASEDIAG: baseInstance the queued section should carry, right now. */
    final int[] expectedBase = new int[512];

    /** Diagnostics: number of vkCmdDrawIndexedIndirect entries built in the last batch. */
    public static int lastDrawCount;

    public static final java.util.concurrent.atomic.AtomicLong UPLOADED_BYTES = new java.util.concurrent.atomic.AtomicLong();
    public static final java.util.concurrent.atomic.AtomicLong UPLOADED_SECTIONS = new java.util.concurrent.atomic.AtomicLong();

    /** Diagnostics: everything submitted in the current frame (all areas, all layers). */
    public static int frameDraws;
    public static long frameIndices;
    /** Submitted vertex count this frame (indexCount * 2 / 3, quad index pattern). */
    public static long frameVertices;
    /** Last completed frame's counters, saved before the next frame resets them. */
    public static int lastFrameDraws;
    public static long lastFrameIndices;
    public static long lastFrameVertices;

    //Need ugly minHeight Parameter to fix custom world heights (exceeding 384 Blocks in total)
    public DrawBuffers(int index, Vector3i origin, int minHeight) {
        this.index = index;
        this.origin = origin;
        this.minHeight = minHeight;

        this.drawParamsPtr = DrawParametersBuffer.allocateBuffer();
    }

    public void upload(RenderSection section, UploadBuffer buffer, TerrainRenderType renderType) {
        var vertexBuffers = buffer.getVertexBuffers();

        if (buffer.indexOnly) {
            long paramsPtr = DrawParametersBuffer.getParamsPtr(this.drawParamsPtr, section.inAreaIndex, renderType.ordinal(), QuadFacing.UNDEFINED.ordinal());

            int firstIndex = DrawParametersBuffer.getFirstIndex(paramsPtr);
            int indexCount = DrawParametersBuffer.getIndexCount(paramsPtr);

            if (IDXCOUNT_DIAG && IDXCOUNT_DIAG_COUNT.get() < 24) {
                java.nio.ByteBuffer ib = buffer.getIndexBuffer();
                final int actual = ib == null ? -1 : ib.remaining() / 4;
                if (actual != indexCount) {
                    IDXCOUNT_DIAG_COUNT.incrementAndGet();
                }
            }
            int oldOffset = indexCount > 0 ? firstIndex : -1;
            AreaBuffer.Segment segment = this.indexBuffer.upload(buffer.getIndexBuffer(), oldOffset, paramsPtr);
            firstIndex = segment.offset / INDEX_SIZE;

            DrawParametersBuffer.setFirstIndex(paramsPtr, firstIndex);

            buffer.release();
            return;
        }

        for (int i = 0; i < QuadFacing.COUNT; i++) {
            long paramPtr = DrawParametersBuffer.getParamsPtr(this.drawParamsPtr, section.inAreaIndex, renderType.ordinal(), i);

            int vertexOffset = DrawParametersBuffer.getVertexOffset(paramPtr);
            int firstIndex = 0;
            int indexCount = 0;

            var vertexBuffer = vertexBuffers[i];
            int vertexCount = 0;

            if (vertexBuffer != null) {
//                checkQuadUv(vertexBuffer, renderType, section.inAreaIndex);
                AreaBuffer.Segment segment = this.getAreaBufferOrAlloc(renderType)
                        .upload(vertexBuffer, vertexOffset, paramPtr, section.inAreaIndex);
                vertexOffset = segment.offset / VERTEX_SIZE;

                UPLOADED_BYTES.addAndGet(vertexBuffer.remaining());
                UPLOADED_SECTIONS.incrementAndGet();

                final int relX = section.xOffset() - this.origin.x;
                final int relY = section.yOffset() - this.origin.y;
                final int relZ = section.zOffset() - this.origin.z;

                // RELDIAG: a section handed to this area must lie inside it.
                //
                // encodeSectionOffset packs the offset into 8 bits with &127, so
                // an out-of-range value does not fail - it silently wraps into a
                // different place in the area. The geometry then appears at a
                // fixed but wrong world position, stretched between the two
                // locations, and its UVs span the whole atlas block to block.
                // That is exactly the reported shape: huge elongated quads glued
                // to the ground, textured with the entire atlas.
                if (com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("RELDIAG", false)) {
                    final int areaSpan = 8 << 4;
                    if (relX < 0 || relX >= areaSpan || relY < 0 || relY >= areaSpan
                            || relZ < 0 || relZ >= areaSpan) {
                        if (REL_DIAG_COUNT.incrementAndGet() <= 12) {
                        }
                    }
                }

                int baseInstance = encodeSectionOffset(relX, relY, relZ);
                DrawParametersBuffer.setBaseInstance(paramPtr, baseInstance);

                vertexCount = vertexBuffer.limit() / VERTEX_SIZE;
                indexCount = vertexCount * 6 / 4;

                // QUADDIAG: the index count is derived as vertexCount * 6/4,
                // which is only correct when vertexCount is a multiple of 4.
                // A builder that emits a partial quad (3 or 5 vertices) makes
                // this integer division wrong; the draw then consumes more
                // indices than the section has vertices and pulls the following
                // section's vertices into the same triangle. On screen that is a
                // quad stretched between two unrelated places in the world,
                // carrying atlas UVs from both - the "elongated block glued to
                // the ground, textured with the whole atlas" artefact.
                if (QUAD_DIAG && (vertexCount & 3) != 0 && QUAD_DIAG_COUNT.incrementAndGet() <= 12) {
                }
            }

            if (i == QuadFacing.UNDEFINED.ordinal() && !buffer.autoIndices) {
                if (this.indexBuffer == null) {
                    // Same growth cost as the vertex pools: the sorted
                    // translucent index buffer starts at a fixed 60000 elements,
                    // which a single busy area blows through, and every growth
                    // reallocates the pool and GPU-copies it. Sized from the
                    // same multiplier so one switch controls both.
                    final int indexPool = 60000
                            * com.yuhan123.vulkanmod.config.VulkanModConfig.getInt("AREABUF_SCALE", 1);
                    this.indexBuffer = new AreaBuffer(AreaBuffer.Usage.INDEX, indexPool, INDEX_SIZE);
                }

                int oldOffset = DrawParametersBuffer.getIndexCount(paramPtr) > 0 ? DrawParametersBuffer.getFirstIndex(paramPtr) : -1;
                AreaBuffer.Segment segment = this.indexBuffer.upload(buffer.getIndexBuffer(), oldOffset, paramPtr);
                firstIndex = segment.offset / INDEX_SIZE;
            } else {
                Renderer.getDrawer().getQuadsIndexBuffer().checkCapacity(vertexCount);
            }

            DrawParametersBuffer.setIndexCount(paramPtr, indexCount);
            DrawParametersBuffer.setFirstIndex(paramPtr, firstIndex);
            DrawParametersBuffer.setVertexOffset(paramPtr, vertexOffset);
        }

        buffer.release();
    }

    private AreaBuffer getAreaBufferOrAlloc(TerrainRenderType renderType) {
        this.allocated = true;

        int initialSize = switch (renderType) {
            case SOLID, CUTOUT -> 100000;
            case CUTOUT_MIPPED -> 250000;
            case TRANSLUCENT -> 60000;
        };

        // AREABUF_SCALE: multiply the initial pool size.
        //
        // Growth is not free: reallocate() allocates a second buffer and copies
        // the whole pool into it with a GPU transfer. Every section uploaded
        // before that point keeps its offset into the new buffer, so anything
        // lost or reordered by that copy corrupts all of them at once. Creating
        // the pool large enough to never grow is the cleanest test of whether
        // that path is responsible for the artefact.
        final int poolSize = initialSize
                * com.yuhan123.vulkanmod.config.VulkanModConfig.getInt("AREABUF_SCALE", 1);

        return this.vertexBuffers.computeIfAbsent(
                renderType, renderType1 -> new AreaBuffer(AreaBuffer.Usage.VERTEX, poolSize, VERTEX_SIZE));
    }

    public AreaBuffer getAreaBuffer(TerrainRenderType r) {
        return this.vertexBuffers.get(r);
    }

    private boolean hasRenderType(TerrainRenderType r) {
        return this.vertexBuffers.containsKey(r);
    }

    /**
     * TEMP GUARD (GUARDDRAW=1): verify a draw's vertex range lies inside the area
     * buffer before submitting it.
     *
     * <p>If a captured draw reads past the end of its buffer, the GPU returns
     * whatever memory follows, which builds quads out of unrelated bytes: they
     * span blocks that do not exist and sample atlas cells from other blocks.
     * Skipping such draws turns a visible corruption into a counted, bounded
     * hole, and the count names the layer responsible.
     */
    private static final boolean GUARD =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("GUARDDRAW", false);
    private static int GUARD_LOG_COUNT;

    /**
     * VISFILTER: and each section's real face-visibility row into its draw mask.
     *
     * <p>Without it {@code getMask} only asks "which facings point at the
     * camera", so a section buried under solid stone still submits every
     * camera-facing quad. With it, the six bits the build pass computed for
     * {@code isVisible(opposite(mainDir), f)} gate the mask, and faces the build
     * judged unreachable never reach the command buffer.
     *
     * <p>Fail-safe: {@code mainDir} must be 0..5 (7 = unset) and the row must be
     * non-zero; UNDEFINED is never filtered. Set {@code VISFILTER=0} to compare.
     */
    private static final boolean VIS_FILTER =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("VISFILTER", true);

    /**
     * SLOTDIAG: detect two sections claiming the same draw slot in one area.
     *
     * <p>{@code inAreaIndex} addresses the section's parameters inside the area's
     * draw-parameter block. If two sections of the same area resolve to the same
     * index, they share one parameter set: the second upload overwrites the
     * first, and both draws come out identical - one section is drawn with the
     * other's vertices (displaced quads carrying foreign textures) while its own
     * geometry is never drawn at all, leaving a hole exactly where the water
     * surface should be.
     */
    private static final boolean SLOT_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("SLOTDIAG", false);
    private static int SLOT_DIAG_COUNT;

    private static void slotDiag(int[] indices, int count, TerrainRenderType type, int queueSize) {
        if (SLOT_DIAG_COUNT > 12) {
            return;
        }
        outer:
        for (int i = 0; i < count; i++) {
            for (int j = i + 1; j < count; j++) {
                if (indices[i] == indices[j]) {
                    SLOT_DIAG_COUNT++;
                    break outer;
                }
            }
        }
    }

    /**
     * OWNERDIAG: verify the vertex range a draw is about to use still belongs to
     * the section that queued it.
     *
     * <p>Every other check so far tested the parameters in isolation. This one
     * tests the thing that actually matters: the bytes at {@code vertexOffset}
     * must be THIS section's geometry. A mismatch means the range was recycled
     * to a different section, so this draw renders someone else's vertices -
     * stretched across the world, sampling whatever atlas cells those blocks
     * used. That is the reported artefact in one sentence.
     */
    /** IDXCOUNTDIAG: a sort result whose index count differs from the slot's count
     *  makes the draw read into the following section's index range. */
    private static final boolean IDXCOUNT_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("IDXCOUNTDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger IDXCOUNT_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final boolean OWNER_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("OWNERDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger OWNER_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private void checkOwner(TerrainRenderType type, int sectionIndex, int vertexOffset) {
        if (!OWNER_DIAG || OWNER_DIAG_COUNT.get() > 16) {
            return;
        }
        AreaBuffer areaBuffer = getAreaBuffer(type);
        if (areaBuffer == null || vertexOffset < 0) {
            return;
        }
        final int owner = areaBuffer.ownerOf(vertexOffset);
        // owner == -1 used to be skipped. That is precisely the dangerous case:
        // the segment was freed (returned to the pool) while this draw still
        // points at its bytes. The next upload can hand those bytes to another
        // section, so this draw renders foreign vertices with foreign atlas UVs.
        if (owner != sectionIndex) {
            OWNER_DIAG_COUNT.incrementAndGet();
        }
    }

    private boolean vertexRangeInBounds(TerrainRenderType type, int vertexOffset, int indexCount) {
        AreaBuffer areaBuffer = getAreaBuffer(type);
        if (areaBuffer == null || vertexOffset < 0) {
            return true;
        }
        final long bufferSize = areaBuffer.getBuffer().getBufferSize();
        // Upload sets indexCount = vertexCount * 6 / 4, so the vertex count is
        // indexCount * 4 / 6. Using indexCount itself as the vertex count (as
        // this guard first did) over-estimates by 50% and flags the legitimate
        // last draw of every full area.
        final long vertexCount = (long) indexCount * 4 / 6;
        final long end = ((long) vertexOffset + vertexCount) * VERTEX_SIZE;
        if (end > bufferSize && GUARD_LOG_COUNT < 8) {
            GUARD_LOG_COUNT++;
        }
        return end <= bufferSize;
    }

    private int encodeSectionOffset(int xOffset, int yOffset, int zOffset) {
        // Offsets are relative to the chunk-area origin and packed into 8 bits each:
        // terrain.vsh reconstructs them with bitfieldExtract(..., 0, 8) and adds them
        // to the area origin carried in the ModelOffset push constant.
        final int xOffset1 = (xOffset & 127);
        final int zOffset1 = (zOffset & 127);
        final int yOffset1 = (yOffset & 127);
        return yOffset1 << 16 | zOffset1 << 8 | xOffset1;
    }

    // TODO: refactor
    public static final float POS_OFFSET = PipelineManager.terrainVertexFormat == COMPRESSED_TERRAIN ? 4.0f : 0.0f;

    private void updateChunkAreaOrigin(VkCommandBuffer commandBuffer, Pipeline pipeline, double camX, double camY, double camZ, MemoryStack stack) {
        // The modelview this mod publishes carries no camera translation (its MVP
        // y-translate is ~-2, not -eyeY), so terrain vertices must be handed over
        // already eye-relative. That also makes fog_distance(pos) the true
        // distance to the camera.
        float xOffset = (float) ((this.origin.x) + POS_OFFSET - camX);
        float yOffset = (float) ((this.origin.y) + POS_OFFSET - camY);
        float zOffset = (float) ((this.origin.z) + POS_OFFSET - camZ);

        // Do NOT vkCmdPushConstants here. renderSectionLayer calls
        // uploadAndBindUBOs() right after bindBuffers(), and that call re-pushes
        // every push constant from VRenderSystem (ModelOffset included). Pushing
        // directly would be silently overwritten by (0,0,0) before the draw, which
        // pinned every chunk area to the world origin. Publishing through
        // VRenderSystem lets the following push carry the right value.
        // OFFSETDIAG: log the camera-relative offset published for each area.
        // Terrain vertices are handed over eye-relative, so this vector must
        // equal (areaOrigin + POS_OFFSET - camera). An area whose offset comes
        // out near zero while the camera is far from its origin would pin that
        // area's geometry to the camera - which reads on screen as a chunk
        // following the player.
        if (com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("OFFSETDIAG", false)) {
            // One line per area per frame, capped per frame so a long session
            // does not bury the interesting frames. Fields: which area, its
            // world origin, the camera, and the eye-relative offset that the
            // shader adds to every vertex. Geometry appears next to the player
            // when the offset is ~0 while the origin is far from the camera, or
            // when two areas publish the same offset.
            if (OFFSET_DIAG_FRAME_COUNT < 3 && OFFSET_DIAG_COUNT < 200) {
                if (OFFSET_DIAG_COUNT == 0) {
                    OFFSET_DIAG_FRAME_COUNT++;
                }
                OFFSET_DIAG_COUNT++;
            }
        }

        VRenderSystem.setModelOffset(xOffset, yOffset, zOffset);
    }

    private static final boolean QUAD_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("QUADDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger QUAD_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private static int OFFSET_DIAG_COUNT;
    private static final java.util.concurrent.atomic.AtomicInteger REL_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();
    private static int OFFSET_DIAG_FRAME_COUNT;

    /** BASEDIAG: terrain.vsh reconstructs the section offset from gl_InstanceIndex.
     *  A stale baseInstance sends the geometry to a different place in the area
     *  (or wraps to another one) while every CPU-side range/owner check still
     *  passes - the last parameter not verified at draw time. */
    /** QUADUVDIAG: a quad's four UVs must lie in (roughly) one atlas cell.
     *  UVDIAG only checks each UV in [0,1] - a quad whose corners come from
     *  different blocks still passes that, yet its triangle spans the whole
     *  atlas on screen. Check the SPREAD inside each 4-vertex group. */
    private static final boolean QUADUV_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("QUADUVDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger QUADUV_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private void checkQuadUv(java.nio.ByteBuffer buf, TerrainRenderType type, int section) {
        if (!QUADUV_DIAG || QUADUV_DIAG_COUNT.get() >= 16) {
            return;
        }
        final int stride = VERTEX_SIZE;
        final int uvOff = 8; // COMPRESSED_TERRAIN: 6 pos + 2 light, then 2 UV shorts
        final int n = buf.remaining() / stride;
        final int base = buf.position();
        for (int q = 0; q + 3 < n; q += 4) {
            float uMin = Float.MAX_VALUE, uMax = -Float.MAX_VALUE;
            float vMin = Float.MAX_VALUE, vMax = -Float.MAX_VALUE;
            for (int k = 0; k < 4; ++k) {
                int u = buf.getShort(base + (q + k) * stride + uvOff) & 0xFFFF;
                int v = buf.getShort(base + (q + k) * stride + uvOff + 2) & 0xFFFF;
                float fu = u / 32768.0f, fv = v / 32768.0f;
                uMin = Math.min(uMin, fu); uMax = Math.max(uMax, fu);
                vMin = Math.min(vMin, fv); vMax = Math.max(vMax, fv);
            }
            float span = Math.max(uMax - uMin, vMax - vMin);
            // One block face occupies ~1/16 of the atlas in either axis.
            if (span > 0.125f) {
                QUADUV_DIAG_COUNT.incrementAndGet();
                if (QUADUV_DIAG_COUNT.get() >= 16) break;
            }
        }
    }

    private static final boolean BASE_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("BASEDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger BASE_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private void checkBase(int sectionIdx, int expected, int actual,
                           TerrainRenderType type, int facing) {
        if (!BASE_DIAG || BASE_DIAG_COUNT.get() >= 24 || actual == expected) {
            return;
        }
        BASE_DIAG_COUNT.incrementAndGet();
        final int ax = actual & 127;
        final int ay = (actual >> 16) & 127;
        final int az = (actual >> 8) & 127;
        final int ex = expected & 127;
        final int ey = (expected >> 16) & 127;
        final int ez = (expected >> 8) & 127;
    }

    /** Called once per frame so the per-area dump above restarts each frame. */
    public static void resetOffsetDiag() {
        OFFSET_DIAG_COUNT = 0;
    }

    public void buildDrawBatchesIndirect(Vec3d cameraPos, IndirectBuffer indirectBuffer, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        long bufferPtr = cmdBufferPtr;

        boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT;
        boolean backFaceCulling = !isTranslucent;
        // backFaceCulling

        int drawCount = 0;

        long drawParamsBasePtr = this.drawParamsPtr + (terrainRenderType.ordinal() * DrawParametersBuffer.SECTIONS * DrawParametersBuffer.FACINGS) * DrawParametersBuffer.STRIDE;
        final long facingsStride = DrawParametersBuffer.FACINGS * DrawParametersBuffer.STRIDE;

        int count = 0;
        if (backFaceCulling) {
            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();

                sectionIndices[count] = section.inAreaIndex;
                masks[count] = getMask(cameraPos, section);
                expectedBase[count] = encodeSectionOffset(
                        section.xOffset() - this.origin.x,
                        section.yOffset() - this.origin.y,
                        section.zOffset() - this.origin.z);
                count++;
            }

            if (SLOT_DIAG) {
                slotDiag(sectionIndices, count, terrainRenderType, queue.size());
            }

            long ptr = bufferPtr;

            // 0.6.8-style run coalescing, adapted to this buffer layout.
            //
            // The opaque layers share ONE quad index pattern (AutoIndexBuffer.
            // genQuadIndices writes 0,1,2 / 2,3,0 repeated) and each facing only
            // supplies its own vertexOffset into the area buffer. Index k of a
            // draw therefore resolves to vertexOffset + pattern[k]. Consecutive
            // facings can be fused into a single command ONLY when their vertex
            // ranges are physically adjacent: the merged command starts at the
            // first facing's offset and its index run then walks straight through
            // every following facing's vertices.
            //
            // If the allocator left a gap, fusing would make that walk read
            // whatever bytes sit between the two ranges - which is exactly the
            // "garbage quads / atlas UVs on the ground" artefact this tree has
            // been fighting. So a run is flushed on any gap, on a face mask hole,
            // and when baseInstance differs.
            for (int j = 0; j < count; ++j) {
                final int sectionIdx = sectionIndices[j];

                int mask = masks[j];

                long drawParamsBasePtr2 = drawParamsBasePtr + (sectionIdx * facingsStride);

                int runIndexCount = 0;
                int runFirstIndex = 0;
                int runVertexOffset = 0;
                int runBaseInstance = 0;
                int runVertexEnd = 0;

                for (int i = 0; i < QuadFacing.COUNT; i++) {

                    if ((mask & 1 << i) == 0) {
                        drawParamsBasePtr2 += DrawParametersBuffer.STRIDE;
                        if (runIndexCount > 0) {
                            MemoryUtil.memPutInt(ptr, runIndexCount);
                            MemoryUtil.memPutInt(ptr + 4, 1);
                            MemoryUtil.memPutInt(ptr + 8, runFirstIndex);
                            MemoryUtil.memPutInt(ptr + 12, runVertexOffset);
                            MemoryUtil.memPutInt(ptr + 16, runBaseInstance);
                            ptr += CMD_STRIDE;
                            drawCount++;
                            runIndexCount = 0;
                        }
                        continue;
                    }

                    long drawParamsPtr = drawParamsBasePtr2;

                    final int indexCount = DrawParametersBuffer.getIndexCount(drawParamsPtr);
                    final int firstIndex = DrawParametersBuffer.getFirstIndex(drawParamsPtr);
                    final int vertexOffset = DrawParametersBuffer.getVertexOffset(drawParamsPtr);
                    final int baseInstance = DrawParametersBuffer.getBaseInstance(drawParamsPtr);

                    drawParamsBasePtr2 += DrawParametersBuffer.STRIDE;

                    if (indexCount <= 0) {
                        continue;
                    }

                    if (GUARD && !vertexRangeInBounds(terrainRenderType, vertexOffset, indexCount)) {
                        com.yuhan123.vulkanmod.render.chunk.build.task.ChunkDiag.OUT_OF_RANGE.incrementAndGet();
                        continue;
                    }

                    frameIndices += indexCount;
                frameVertices += (long) indexCount * 2 / 3;
                    frameVertices += (long) indexCount * 2 / 3;

                    BandDiag.add(terrainRenderType,
                            this.origin.x + (baseInstance & 0x7F),
                            this.origin.y + ((baseInstance >> 16) & 0x7F),
                            this.origin.z + ((baseInstance >> 8) & 0x7F),
                            baseInstance, this.index, indexCount, cameraPos.x, cameraPos.z);


                    // indexCount = vertexCount * 3 / 2, so vertexCount = indexCount * 2 / 3.
                    final int vertexCount = indexCount * 2 / 3;

                    if (runIndexCount == 0) {
                        runIndexCount = indexCount;
                        runFirstIndex = firstIndex;
                        runVertexOffset = vertexOffset;
                        runBaseInstance = baseInstance;
                        runVertexEnd = vertexOffset + vertexCount;
                    } else if (vertexOffset == runVertexEnd && baseInstance == runBaseInstance) {
                        runIndexCount += indexCount;
                        runVertexEnd += vertexCount;
                    } else {
                        MemoryUtil.memPutInt(ptr, runIndexCount);
                        MemoryUtil.memPutInt(ptr + 4, 1);
                        MemoryUtil.memPutInt(ptr + 8, runFirstIndex);
                        MemoryUtil.memPutInt(ptr + 12, runVertexOffset);
                        MemoryUtil.memPutInt(ptr + 16, runBaseInstance);
                        ptr += CMD_STRIDE;
                        drawCount++;

                        runIndexCount = indexCount;
                        runFirstIndex = firstIndex;
                        runVertexOffset = vertexOffset;
                        runBaseInstance = baseInstance;
                        runVertexEnd = vertexOffset + vertexCount;
                    }
                }

                if (runIndexCount > 0) {
                    MemoryUtil.memPutInt(ptr, runIndexCount);
                    MemoryUtil.memPutInt(ptr + 4, 1);
                    MemoryUtil.memPutInt(ptr + 8, runFirstIndex);
                    MemoryUtil.memPutInt(ptr + 12, runVertexOffset);
                    MemoryUtil.memPutInt(ptr + 16, runBaseInstance);
                    ptr += CMD_STRIDE;
                    drawCount++;
                }
            }

        }
        else {
            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();

                sectionIndices[count] = section.inAreaIndex;
                expectedBase[count] = encodeSectionOffset(
                        section.xOffset() - this.origin.x,
                        section.yOffset() - this.origin.y,
                        section.zOffset() - this.origin.z);
                count++;
            }

            if (SLOT_DIAG) {
                slotDiag(sectionIndices, count, terrainRenderType, queue.size());
            }

            final int facing = 6;
            final long facingOffset = facing * DrawParametersBuffer.STRIDE;
            drawParamsBasePtr += facingOffset;

            long ptr = bufferPtr;
            for (int i = 0; i < count; ++i) {
                int sectionIdx = sectionIndices[i];

                long drawParamsPtr = drawParamsBasePtr + (sectionIdx * facingsStride);

                final int indexCount = DrawParametersBuffer.getIndexCount(drawParamsPtr);
                final int firstIndex = DrawParametersBuffer.getFirstIndex(drawParamsPtr);
                final int vertexOffset = DrawParametersBuffer.getVertexOffset(drawParamsPtr);
                final int baseInstance = DrawParametersBuffer.getBaseInstance(drawParamsPtr);

                if (indexCount <= 0) {
                    continue;
                }

                if (GUARD && !vertexRangeInBounds(terrainRenderType, vertexOffset, indexCount)) {
                    com.yuhan123.vulkanmod.render.chunk.build.task.ChunkDiag.OUT_OF_RANGE.incrementAndGet();
                    continue;
                }

                frameIndices += indexCount;
                frameVertices += (long) indexCount * 2 / 3;
                MemoryUtil.memPutInt(ptr, indexCount);
                MemoryUtil.memPutInt(ptr + 4, 1);
                MemoryUtil.memPutInt(ptr + 8, firstIndex);
                MemoryUtil.memPutInt(ptr + 12, vertexOffset);
                MemoryUtil.memPutInt(ptr + 16, baseInstance);

                ptr += CMD_STRIDE;
                drawCount++;
            }
        }

        frameDraws += drawCount;
        lastDrawCount = drawCount;

        if (drawCount == 0) {
            return;
        }

        // Only the commands actually written this batch; using the queue capacity
        // copied trailing garbage into the GPU buffer and inflated usedBytes.
        ByteBuffer byteBuffer = MemoryUtil.memByteBuffer(cmdBufferPtr, drawCount * CMD_STRIDE);
        indirectBuffer.recordCopyCmd(byteBuffer.position(0));

        // bindGraphicsPipeline() is deferred; without this flush the indirect draw
        // is recorded against whatever pipeline the previous pass left bound, so the
        // terrain commands execute but never touch the framebuffer.
        Renderer.getInstance().flushPipelineBind();
        vkCmdDrawIndexedIndirect(Renderer.getCommandBuffer(), indirectBuffer.getId(), indirectBuffer.getOffset(), drawCount, CMD_STRIDE);
    }

    public void buildDrawBatchesDirect(Vec3d cameraPos, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT;
        boolean backFaceCulling = !isTranslucent;

        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        long drawParamsBasePtr = this.drawParamsPtr + (terrainRenderType.ordinal() * DrawParametersBuffer.SECTIONS * DrawParametersBuffer.FACINGS) * DrawParametersBuffer.STRIDE;
        final long facingsStride = DrawParametersBuffer.FACINGS * DrawParametersBuffer.STRIDE;

        int count = 0;
        if (backFaceCulling) {
            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();

                sectionIndices[count] = section.inAreaIndex;
                masks[count] = getMask(cameraPos, section);
                expectedBase[count] = encodeSectionOffset(
                        section.xOffset() - this.origin.x,
                        section.yOffset() - this.origin.y,
                        section.zOffset() - this.origin.z);
                count++;
            }

            if (SLOT_DIAG) {
                slotDiag(sectionIndices, count, terrainRenderType, queue.size());
            }

            for (int j = 0; j < count; ++j) {
                final int sectionIdx = sectionIndices[j];

                int mask = masks[j];

                long drawParamsBasePtr2 = drawParamsBasePtr + (sectionIdx * facingsStride);

                // Same safety rule as buildDrawBatchesIndirect: fuse consecutive
                // facings only while their vertex ranges stay physically adjacent.
                int runIndexCount = 0;
                int runFirstIndex = 0;
                int runVertexOffset = 0;
                int runBaseInstance = 0;
                int runVertexEnd = 0;

                for (int i = 0; i < QuadFacing.COUNT; i++) {

                    if ((mask & 1 << i) == 0) {
                        drawParamsBasePtr2 += DrawParametersBuffer.STRIDE;
                        if (runIndexCount > 0) {
                            Renderer.getInstance().flushPipelineBind();
                            vkCmdDrawIndexed(commandBuffer, runIndexCount, 1, runFirstIndex, runVertexOffset, runBaseInstance);
                            frameDraws++;
                            frameIndices += runIndexCount;
                            frameVertices += (long) runIndexCount * 2 / 3;
                            runIndexCount = 0;
                        }
                        continue;
                    }

                    long drawParamsPtr = drawParamsBasePtr2;

                    final int indexCount = DrawParametersBuffer.getIndexCount(drawParamsPtr);
                    final int firstIndex = DrawParametersBuffer.getFirstIndex(drawParamsPtr);
                    final int vertexOffset = DrawParametersBuffer.getVertexOffset(drawParamsPtr);
                    final int baseInstance = DrawParametersBuffer.getBaseInstance(drawParamsPtr);

                    drawParamsBasePtr2 += DrawParametersBuffer.STRIDE;

                    if (indexCount <= 0) {
                        continue;
                    }

                    checkBase(sectionIdx, expectedBase[j], baseInstance, terrainRenderType, i);

                    BandDiag.add(terrainRenderType,
                            this.origin.x + (baseInstance & 0x7F),
                            this.origin.y + ((baseInstance >> 16) & 0x7F),
                            this.origin.z + ((baseInstance >> 8) & 0x7F),
                            baseInstance, this.index, indexCount, cameraPos.x, cameraPos.z);

                    final int vertexCount = indexCount * 2 / 3;

                    if (runIndexCount == 0) {
                        runIndexCount = indexCount;
                        runFirstIndex = firstIndex;
                        runVertexOffset = vertexOffset;
                        runBaseInstance = baseInstance;
                        runVertexEnd = vertexOffset + vertexCount;
                    } else if (vertexOffset == runVertexEnd && baseInstance == runBaseInstance) {
                        runIndexCount += indexCount;
                        runVertexEnd += vertexCount;
                    } else {
                        Renderer.getInstance().flushPipelineBind();
                        vkCmdDrawIndexed(commandBuffer, runIndexCount, 1, runFirstIndex, runVertexOffset, runBaseInstance);
                        frameDraws++;
                        frameIndices += runIndexCount;
                        frameVertices += (long) runIndexCount * 2 / 3;

                        runIndexCount = indexCount;
                        runFirstIndex = firstIndex;
                        runVertexOffset = vertexOffset;
                        runBaseInstance = baseInstance;
                        runVertexEnd = vertexOffset + vertexCount;
                    }
                }

                if (runIndexCount > 0) {
                    Renderer.getInstance().flushPipelineBind();
                    vkCmdDrawIndexed(commandBuffer, runIndexCount, 1, runFirstIndex, runVertexOffset, runBaseInstance);
                }
            }

        }
        else {
            final int facing = 6;
            final long facingOffset = facing * DrawParametersBuffer.STRIDE;
            drawParamsBasePtr += facingOffset;

            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();

                sectionIndices[count] = section.inAreaIndex;
                expectedBase[count] = encodeSectionOffset(
                        section.xOffset() - this.origin.x,
                        section.yOffset() - this.origin.y,
                        section.zOffset() - this.origin.z);
                count++;
            }

            for (int i = 0; i < count; ++i) {
                int sectionIdx = sectionIndices[i];

                long drawParamsPtr = drawParamsBasePtr + (sectionIdx * facingsStride);

                final int indexCount = DrawParametersBuffer.getIndexCount(drawParamsPtr);
                final int firstIndex = DrawParametersBuffer.getFirstIndex(drawParamsPtr);
                final int vertexOffset = DrawParametersBuffer.getVertexOffset(drawParamsPtr);
                final int baseInstance = DrawParametersBuffer.getBaseInstance(drawParamsPtr);

                if (indexCount <= 0) {
                    continue;
                }

                checkBase(sectionIdx, expectedBase[i], baseInstance, terrainRenderType, 6);

                BandDiag.add(terrainRenderType,
                        this.origin.x + (baseInstance & 0x7F),
                        this.origin.y + ((baseInstance >> 16) & 0x7F),
                        this.origin.z + ((baseInstance >> 8) & 0x7F),
                        baseInstance, this.index, indexCount, cameraPos.x, cameraPos.z);

                Renderer.getInstance().flushPipelineBind();
                        vkCmdDrawIndexed(commandBuffer, indexCount, 1, firstIndex, vertexOffset, baseInstance);
            }
        }
    }

    private int getMask(Vec3d camera, RenderSection section) {
        final int secX = section.xOffset;
        final int secY = section.yOffset;
        final int secZ = section.zOffset;

        int mask = 1 << QuadFacing.UNDEFINED.ordinal();

        mask |= camera.x - secX >= 0 ? 1 << QuadFacing.X_POS.ordinal() : 0;
        mask |= camera.y - secY >= 0 ? 1 << QuadFacing.Y_POS.ordinal() : 0;
        mask |= camera.z - secZ >= 0 ? 1 << QuadFacing.Z_POS.ordinal() : 0;
        mask |= camera.x - (secX + 16) < 0 ? 1 << QuadFacing.X_NEG.ordinal() : 0;
        mask |= camera.y - (secY + 16) < 0 ? 1 << QuadFacing.Y_NEG.ordinal() : 0;
        mask |= camera.z - (secZ + 16) < 0 ? 1 << QuadFacing.Z_NEG.ordinal() : 0;

        // Face-visibility filter.
        //
        // The mask above only says which facings point toward the camera; it
        // says nothing about whether that face is actually reachable from the
        // camera side. A section whose -X face is buried under solid stone still
        // advertises X_NEG as camera-facing and submits its geometry, which is
        // how 3.18M indices get drawn for terrain that a surface-only view shows
        // in ~1.75M.
        //
        // The build pass computed exactly this answer: SetVisibility stores
        // isVisible(from, to) with bit = (from << 3) | to, and
        // RenderSection.getVisibilityDirs() shifts out the row for
        // from = opposite(mainDir) - the camera side - so its six bits are the
        // directions reachable from where the camera is looking. AND those into
        // the candidate mask and only faces the build pass judged visible
        // survive.
        //
        // Guarded three ways so a bad or stale row cannot punch holes in the
        // world: mainDir must be a real direction (0..5, 7 means "unset"), the
        // row must be non-zero (all-zero means the build never set it, not that
        // every face is hidden), and UNDEFINED (unoriented geometry: cross
        // plants, fluids) is never filtered.
        if (VIS_FILTER) {
            final int mainDir = section.mainDir;
            if (mainDir >= 0 && mainDir < 6) {
                final int row = section.getVisibilityDirs() & 0x3F;
                if (row != 0) {
                    int visible = 1 << QuadFacing.UNDEFINED.ordinal();

                    if ((row & (1 << 0)) != 0) visible |= 1 << QuadFacing.Y_NEG.ordinal(); // DOWN
                    if ((row & (1 << 1)) != 0) visible |= 1 << QuadFacing.Y_POS.ordinal(); // UP
                    if ((row & (1 << 2)) != 0) visible |= 1 << QuadFacing.Z_NEG.ordinal(); // NORTH
                    if ((row & (1 << 3)) != 0) visible |= 1 << QuadFacing.Z_POS.ordinal(); // SOUTH
                    if ((row & (1 << 4)) != 0) visible |= 1 << QuadFacing.X_NEG.ordinal(); // WEST
                    if ((row & (1 << 5)) != 0) visible |= 1 << QuadFacing.X_POS.ordinal(); // EAST

                    mask &= visible;
                }
            }
        }

        return mask;
    }

    public void bindBuffers(VkCommandBuffer commandBuffer, Pipeline pipeline, TerrainRenderType terrainRenderType, double camX, double camY, double camZ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var vertexBuffer = getAreaBuffer(terrainRenderType);
            nvkCmdBindVertexBuffers(commandBuffer, 0, 1, stack.npointer(vertexBuffer.getId()), stack.npointer(0));
            updateChunkAreaOrigin(commandBuffer, pipeline, camX, camY, camZ, stack);
        }

        if (terrainRenderType == TerrainRenderType.TRANSLUCENT && this.indexBuffer != null) {
            vkCmdBindIndexBuffer(commandBuffer, this.indexBuffer.getId(), 0, VK_INDEX_TYPE_UINT32);
        }

        // These two binds go straight to the Vulkan command buffer instead of
        // through Drawer.bind{Buffer,IndexBuffer}, so Drawer's dedup cache still
        // believes its last GUI/quad binding is in effect. The next GUI quad
        // then skipped vkCmdBindIndexBuffer and drew with this chunk's UINT32
        // sorted index buffer [4,5,6,...] against 4 GUI vertices - which showed
        // up as panels filled with world pixels / diagonal slices. Bump the
        // binding epoch so the next draw rebinds unconditionally.
        Renderer.invalidateBindingState();
    }

    public void releaseBuffers() {
        if (!this.allocated)
            return;

        this.vertexBuffers.values().forEach(AreaBuffer::freeBuffer);
        this.vertexBuffers.clear();

        if (this.indexBuffer != null)
            this.indexBuffer.freeBuffer();
        this.indexBuffer = null;

        // Zero every draw parameter for this area.
        //
        // This is what produced the "garbage geometry / item textures on the
        // ground" artefact, in BOTH the opaque and translucent layers:
        // buildDrawBatchesIndirect submits a slot whenever indexCount > 0, and
        // those counts live in drawParamsPtr, which this method did NOT clear.
        // After the buffers were released the area still advertised hundreds of
        // ready draws. When it came back it allocated a fresh, much SMALLER
        // vertex buffer (a per-area pool grows on demand), and the stale
        // vertexOffset - which had been valid for the old, large buffer - was
        // applied to it. Measured in a capture: vertexOffset 206048 (x16 = 3.3 MB)
        // against a 1.2 MB buffer, i.e. reads 2.7 MB past the end. The GPU
        // happily returned whatever memory was there, so quads were built from
        // unrelated bytes: they spanned blocks that do not exist and sampled
        // atlas cells belonging to other blocks.
        //
        // Clearing the counts makes a released area draw nothing until its
        // sections are uploaded again (which sets fresh parameters).
        for (int renderType = 0; renderType < TerrainRenderType.values().length; renderType++) {
            for (int section = 0; section < DrawParametersBuffer.SECTIONS; section++) {
                for (int facing = 0; facing < DrawParametersBuffer.FACINGS; facing++) {
                    DrawParametersBuffer.resetParameters(
                            DrawParametersBuffer.getParamsPtr(this.drawParamsPtr, section, renderType, facing));
                }
            }
        }

        this.allocated = false;
    }

    public void free() {
        this.releaseBuffers();

        DrawParametersBuffer.freeBuffer(this.drawParamsPtr);
    }

    public boolean isAllocated() {
        return !this.vertexBuffers.isEmpty();
    }

    public EnumMap<TerrainRenderType, AreaBuffer> getVertexBuffers() {
        return vertexBuffers;
    }

    public AreaBuffer getIndexBuffer() {
        return indexBuffer;
    }

    public long getDrawParamsPtr() {
        return drawParamsPtr;
    }

}
