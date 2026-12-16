package com.yuhan123.vulkanmod.render.vertex;

import com.yuhan123.vulkanmod.VulkanMod;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Terrain vertex sink. Writes through {@link VertexBuilder} so the same call site can emit
 * either the 16-byte compressed layout or the 32-byte fallback layout.
 *
 * <p>This used to extend 1.12.2 {@code BufferBuilder} and implement blaze3d's
 * {@code VertexConsumer}; both were artefacts of the FRAPI import and are gone now. The
 * terrain path never needs the vanilla immediate-mode API.
 */
public class TerrainBufferBuilder {
    private static final Logger LOGGER = VulkanMod.LOGGER;
    private static final MemoryUtil.MemoryAllocator ALLOCATOR = MemoryUtil.getAllocator(false);

    private int capacity;
    private final int vertexSize;

    protected long bufferPtr;

    protected int nextElementByte;
    int vertices;

    private final VertexBuilder vertexBuilder;

    public TerrainBufferBuilder(int size, int vertexSize, VertexBuilder vertexBuilder) {
        this.bufferPtr = ALLOCATOR.malloc(size);
        this.capacity = size;
        this.vertexSize = vertexSize;
        this.vertexBuilder = vertexBuilder;
    }

    public void ensureCapacity() {
        this.ensureCapacity(this.vertexSize * 4);
    }

    private void ensureCapacity(int size) {
        if (this.nextElementByte + size > this.capacity) {
            int newSize = (this.capacity + size) * 2;
            this.resize(newSize);
        }
    }

    private void resize(int i) {
        this.bufferPtr = ALLOCATOR.realloc(this.bufferPtr, i);
        LOGGER.debug("Needed to grow terrain buffer: Old size {} bytes, new size {} bytes.", this.capacity, i);
        if (this.bufferPtr == 0L) {
            throw new OutOfMemoryError("Failed to resize buffer from " + this.capacity + " bytes to " + i + " bytes");
        }
        this.capacity = i;
    }

    public void endVertex() {
        this.nextElementByte += this.vertexSize;
        ++this.vertices;
    }

    public void vertex(float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
        final long ptr = this.bufferPtr + this.nextElementByte;
        this.vertexBuilder.vertex(ptr, x, y, z, color, u, v, light, packedNormal);
        this.endVertex();
    }

    public void end() {
    }

    public void clear() {
        this.nextElementByte = 0;
        this.vertices = 0;
    }

    public ByteBuffer getBuffer() {
        int size = this.vertices * this.vertexSize;
        ByteBuffer buffer = MemoryUtil.memByteBuffer(this.bufferPtr, size);
        // Be explicit: consumers read via remaining().
        buffer.position(0).limit(size);
        return buffer;
    }

    public long getPtr() {
        return this.bufferPtr;
    }

    public int getVertices() {
        return this.vertices;
    }

    public int getNextElementByte() {
        return this.nextElementByte;
    }

    public int getVertexSize() {
        return this.vertexSize;
    }

    public void free() {
        if (this.bufferPtr != 0L) {
            ALLOCATOR.free(this.bufferPtr);
            this.bufferPtr = 0L;
        }
    }
}
