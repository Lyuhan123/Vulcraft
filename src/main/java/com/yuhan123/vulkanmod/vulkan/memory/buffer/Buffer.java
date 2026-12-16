package com.yuhan123.vulkanmod.vulkan.memory.buffer;

import com.yuhan123.vulkanmod.vulkan.memory.MemoryManager;
import com.yuhan123.vulkanmod.render.util.FrameProfiler;
import com.yuhan123.vulkanmod.vulkan.memory.MemoryType;

import java.nio.ByteBuffer;

public class Buffer {
    public final MemoryType type;
    public final int usage;

    protected long id;
    protected long allocation;

    protected long bufferSize;
    protected long usedBytes;
    protected long offset;

    protected long dataPtr;

    public Buffer(int usage, MemoryType type) {
        this.usage = usage;
        this.type = type;
    }

    public void createBuffer(long bufferSize) {
        this.type.createBuffer(this, bufferSize);

        if (this.type.mappable()) {
            this.dataPtr = MemoryManager.getInstance().mapPointer(this.allocation);
        }
    }

    /**
     * Replaces the backing store with a larger one, KEEPING the bytes already
     * written this frame.
     *
     * <p>The old implementation just retired the current buffer and allocated a
     * fresh one. {@code usedBytes} was left untouched, so the next append landed
     * at the same offset in brand-new, uninitialised memory while everything
     * below that offset - every vertex this frame had written so far - was gone.
     * The per-frame GUI/entity/cloud vertex buffer is exactly the kind of buffer
     * that grows mid-frame (a world frame plus a couple of hundred GUI quads can
     * cross the 4 MB start size), so the visible symptom was GUI panels and the
     * cloud layer drawing as vertical stripes a few seconds after entering a
     * world, while terrain - which lives in DrawBuffers, not here - stayed fine.
     */
    /** TEMP DIAGNOSTIC (NOBUFREE=1): leak the replaced buffer instead of retiring it. */
    private static final boolean NO_BUF_FREE =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("NOBUFREE", false);

    public void resizeBuffer(long newSize) {
        final int keep = (int) Math.min(this.usedBytes, newSize);
        final long oldPtr = this.dataPtr;

        // Retire the OLD buffer while `this` still describes it: addToFreeable
        // snapshots id/allocation now, and the actual vkDestroyBuffer is deferred
        // to a frame boundary, so oldPtr stays mapped long enough to copy from.
        if (!NO_BUF_FREE) {
            MemoryManager.getInstance().addToFreeable(this);
        }

        this.createBuffer(newSize);

        if (keep > 0 && oldPtr != 0 && this.dataPtr != 0) {
            org.lwjgl.system.MemoryUtil.memCopy(oldPtr, this.dataPtr, keep);
        }
    }

    public void copyBuffer(ByteBuffer byteBuffer, int size) {
        if (size > this.bufferSize - this.usedBytes) {
            resizeBuffer((this.bufferSize + size) * 2);
        }

        this.type.copyToBuffer(this, byteBuffer, size, 0, this.usedBytes);
        FrameProfiler.onVertexCopy(size);
        this.offset = this.usedBytes;
        this.usedBytes += size;
    }

    public void copyBuffer(ByteBuffer byteBuffer, int size, int dstOffset) {
        if (size > this.bufferSize - dstOffset) {
            resizeBuffer((this.bufferSize + size) * 2);
        }

        this.type.copyToBuffer(this, byteBuffer, size, 0, dstOffset);
        FrameProfiler.onVertexCopy(size);
        this.offset = dstOffset;
        this.usedBytes = dstOffset + size;
    }

    public void scheduleFree() {
        MemoryManager.getInstance().addToFreeable(this);
    }

    public void reset() {
        usedBytes = 0;
    }

    public long getAllocation() {
        return allocation;
    }

    public long getUsedBytes() {
        return usedBytes;
    }

    public long getOffset() {
        return offset;
    }

    public long getId() {
        return id;
    }

    public long getBufferSize() {
        return bufferSize;
    }

    public long getDataPtr() {
        return dataPtr;
    }

    public void setBufferSize(long size) {
        this.bufferSize = size;
    }

    public void setId(long id) {
        this.id = id;
    }

    public void setAllocation(long allocation) {
        this.allocation = allocation;
    }

    public BufferInfo getBufferInfo() {
        return new BufferInfo(this.id, this.allocation, this.bufferSize, this.type.getType());
    }

    // Plain class instead of a record: the Cleanroom dev classloader failed to load
    // the record's nested class at runtime (ClassNotFoundException on first resize).
    public static class BufferInfo {
        public final long id;
        public final long allocation;
        public final long bufferSize;
        public final MemoryType.Type type;

        public BufferInfo(long id, long allocation, long bufferSize, MemoryType.Type type) {
            this.id = id;
            this.allocation = allocation;
            this.bufferSize = bufferSize;
            this.type = type;
        }

        public long id() { return id; }
        public long allocation() { return allocation; }
        public long bufferSize() { return bufferSize; }
        public MemoryType.Type type() { return type; }
    }
}
