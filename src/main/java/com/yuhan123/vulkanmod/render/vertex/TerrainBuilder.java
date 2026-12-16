package com.yuhan123.vulkanmod.render.vertex;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.render.PipelineManager;
import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class TerrainBuilder {
    private static final Logger LOGGER = VulkanMod.LOGGER;
    private static final MemoryUtil.MemoryAllocator ALLOCATOR = MemoryUtil.getAllocator(false);

    protected long indexBufferPtr;

    private int indexBufferCapacity;

    private final VertexFormat format;

    private boolean building;

    private final QuadSorter quadSorter = new QuadSorter();

    private boolean needsSorting;
    private boolean indexOnly;

    protected VertexBuilder vertexBuilder;

    private final TerrainBufferBuilder[] bufferBuilders;

    private IndexBuffer.IndexType lastIndexType = IndexBuffer.IndexType.UINT16;

    public TerrainBuilder(int size) {
        this.indexBufferPtr = ALLOCATOR.malloc(size);
        this.indexBufferCapacity = size;

        this.format = PipelineManager.terrainVertexFormat;
        this.vertexBuilder = this.format == CustomVertexFormat.COMPRESSED_TERRAIN
                ? new VertexBuilder.CompressedVertexBuilder()
                : new VertexBuilder.DefaultVertexBuilder();

        final int stride = this.vertexBuilder.getStride();

        var bufferBuilders = new TerrainBufferBuilder[QuadFacing.COUNT];
        for (int i = 0; i < QuadFacing.COUNT; i++) {
            bufferBuilders[i] = new TerrainBufferBuilder(size, stride, this.vertexBuilder);
        }

        this.bufferBuilders = bufferBuilders;
    }

    public TerrainBufferBuilder getBufferBuilder(int i) {
        return this.bufferBuilders[i];
    }

    private void ensureIndexCapacity(int size) {
        if (size > this.indexBufferCapacity) {
            int newSize = (this.indexBufferCapacity + size) * 2;
            this.resizeIndexBuffer(newSize);
        }
    }

    private void resizeIndexBuffer(int i) {
        this.indexBufferPtr = ALLOCATOR.realloc(this.indexBufferPtr, i);
        LOGGER.debug("Needed to grow index buffer: Old size {} bytes, new size {} bytes.", this.indexBufferCapacity, i);
        if (this.indexBufferPtr == 0L) {
            throw new OutOfMemoryError("Failed to resize index buffer from " + this.indexBufferCapacity + " bytes to " + i + " bytes");
        }
        this.indexBufferCapacity = i;
    }

    public void setupQuadSorting(float x, float y, float z) {
        this.quadSorter.setQuadSortOrigin(x, y, z);
        this.needsSorting = true;
    }

    public QuadSorter.SortState getSortState() {
        return this.quadSorter.getSortState();
    }

    public void restoreSortState(QuadSorter.SortState sortState) {
        this.quadSorter.restoreSortState(sortState);
        this.indexOnly = true;
    }

    public void setIndexOnly() {
        this.indexOnly = true;
    }

    public void begin() {
        if (this.building) {
            throw new IllegalStateException("Already building!");
        }
        this.building = true;
    }

    public void setupQuadSortingPoints() {
        TerrainBufferBuilder bufferBuilder = this.bufferBuilders[QuadFacing.UNDEFINED.ordinal()];
        this.quadSorter.setupQuadSortingPoints(bufferBuilder.getPtr(), bufferBuilder.getVertices(), this.format);
    }

    public DrawState endDrawing() {
        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.end();
        }

        int vertexCount = this.quadSorter.getVertexCount();
        if (vertexCount == 0) {
            // Opaque buckets are drawn from their own vertex counts; the index buffer is
            // only needed for the sorted (UNDEFINED / translucent) bucket.
            vertexCount = this.bufferBuilders[QuadFacing.UNDEFINED.ordinal()].getVertices();
        }

        int indexCount = vertexCount / 4 * 6;

        // DrawBuffers uploads the sorted index bytes into one shared AreaBuffer
        // and binds it with a single, global index type for every translucent
        // draw in the batch. A per-section UINT16/UINT32 choice therefore cannot
        // be honoured: UINT32 bytes read as UINT16 produce wild vertex indices
        // (the torn-triangle storms). Keep the shared buffer uniformly UINT32.
        IndexBuffer.IndexType indexType = IndexBuffer.IndexType.UINT32;
        this.lastIndexType = indexType;

        boolean sequentialIndexing;

        if (this.needsSorting) {
            int indexBufferSize = indexCount * indexType.size;
            this.ensureIndexCapacity(indexBufferSize);

            this.quadSorter.putSortedQuadIndices(this, indexType);

            sequentialIndexing = false;
        } else {
            sequentialIndexing = true;
        }

        return new DrawState(this.vertexBuilder.getStride(), indexCount, indexType, this.indexOnly, sequentialIndexing);
    }

    public ByteBuffer getIndexBuffer() {
        int indexCount = this.quadSorter.getVertexCount() * 6 / 4;
        return MemoryUtil.memByteBuffer(this.indexBufferPtr, indexCount * this.lastIndexType.size);
    }

    public void reset() {
        this.building = false;
        this.indexOnly = false;
        this.needsSorting = false;
        this.quadSorter.reset();
    }

    public void clear() {
        this.reset();

        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.clear();
        }
    }

    public void setBlockAttributes(IBlockState blockState) {
    }

    public record DrawState(int vertexSize, int indexCount, IndexBuffer.IndexType indexType,
                            boolean indexOnly, boolean sequentialIndex) {

        public int indexCount() {
            return this.indexCount;
        }

        public IndexBuffer.IndexType indexType() {
            return this.indexType;
        }

        public boolean indexOnly() {
            return this.indexOnly;
        }

        public boolean sequentialIndex() {
            return this.sequentialIndex;
        }
    }
}
