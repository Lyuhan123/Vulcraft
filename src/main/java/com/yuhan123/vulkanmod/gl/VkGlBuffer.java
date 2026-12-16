package com.yuhan123.vulkanmod.gl;

import com.yuhan123.vulkanmod.vulkan.memory.MemoryTypes;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL21.*;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER;

// TODO: This class is only used to emulate a CPU buffer for texture copying purposes
//  any other use is not supported
public class VkGlBuffer {
    private static int ID_COUNTER = 1;
    private static final Int2ReferenceOpenHashMap<VkGlBuffer> map = new Int2ReferenceOpenHashMap<>();
    private static int boundId = 0;
    private static VkGlBuffer boundBuffer;

    private static VkGlBuffer pixelPackBufferBound;
    private static VkGlBuffer pixelUnpackBufferBound;
    private static VkGlBuffer arrayBufferBound;
    // The last VBO that received glBufferData; used as a fallback by the draw
    // path when the bind state could not be tracked (e.g. chunk VBO rendering).
    private static VkGlBuffer lastUploadedArrayBuffer;

    public static final int GL_ARRAY_BUFFER = 34962; // GL_ARRAY_BUFFER

    public static int glGenBuffers() {
        int id = ID_COUNTER;
        map.put(id, new VkGlBuffer(id));
        ID_COUNTER++;
        return id;
    }

    private static int bindLogs = 0;

    public static void glBindBuffer(int target, int buffer) {
        if (bindLogs < 12) {

            bindLogs++;
        }

        boundId = buffer;
        VkGlBuffer glBuffer = map.get(buffer);

        if (buffer > 0 && glBuffer == null)
            throw new NullPointerException("bound texture is null");

        if (glBuffer != null) {
            glBuffer.target = target;
        }

        switch (target) {
            case GL_ARRAY_BUFFER -> arrayBufferBound = glBuffer;
            case GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound = glBuffer;
            case GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound = glBuffer;
            default -> throw new IllegalStateException("Unexpected value: " + target);
        }
    }

    public static void glBufferData(int target, ByteBuffer byteBuffer, int usage) {
        if (target == GL_ARRAY_BUFFER) {
            VkGlBuffer glBuffer = arrayBufferBound;
            if (glBuffer != null) {
                glBuffer.usage = usage;
                glBuffer.copyData(byteBuffer);
                lastUploadedArrayBuffer = glBuffer;
            }
            return;
        }

        checkTarget(target);

        // TODO

        pixelUnpackBufferBound = boundBuffer;
    }

    public static void glBufferData(int target, long size, int usage) {
        VkGlBuffer buffer = switch (target) {
            case GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound;
            case GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound;
            default -> throw new IllegalStateException("Unexpected value: " + target);
        };

        buffer.allocate((int) size);
    }

    public static ByteBuffer glMapBuffer(int target, int access) {
        VkGlBuffer buffer = switch (target) {
            case GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound;
            case GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound;
            default -> throw new IllegalStateException("Unexpected value: " + target);
        };

        ByteBuffer mappedBuffer = buffer.data;
        mappedBuffer.position(0);
        return mappedBuffer;
    }

    public static boolean glUnmapBuffer(int i) {
        return true;
    }

    public static void glDeleteBuffers(IntBuffer intBuffer) {
        for (int i = intBuffer.position(); i < intBuffer.limit(); i++) {
            glDeleteBuffers(intBuffer.get(i));
        }
    }

    public static void glDeleteBuffers(int id) {
        var buffer = map.remove(id);

        if (buffer != null) {
            buffer.freeData();
            buffer.freePersistent();
        }

        if (arrayBufferBound == buffer)
            arrayBufferBound = null;
        if (lastUploadedArrayBuffer == buffer)
            lastUploadedArrayBuffer = null;
    }

    public static VkGlBuffer getPixelUnpackBufferBound() {
        return pixelUnpackBufferBound;
    }

    public static VkGlBuffer getPixelPackBufferBound() {
        return pixelPackBufferBound;
    }

    public static VkGlBuffer getArrayBufferBound() {
        return arrayBufferBound;
    }

    public static VkGlBuffer getLastUploadedArrayBuffer() {
        return lastUploadedArrayBuffer;
    }

    private void copyData(ByteBuffer src) {
        if (this.data == null || this.data.capacity() < src.remaining()) {
            if (this.data != null)
                freeData();
            this.data = MemoryUtil.memAlloc(Math.max(16, src.remaining()));
        }
        int pos = src.position();
        src.position(0);
        this.data.position(0);
        MemoryUtil.memCopy(MemoryUtil.memAddress(src), MemoryUtil.memAddress(this.data), src.remaining());
        this.data.limit(src.remaining());
        this.data.position(0);
        src.position(pos);

        this.uploadPersistent();
    }

    private static void checkTarget(int target) {
        if (target != GL_PIXEL_UNPACK_BUFFER && target != GL_PIXEL_PACK_BUFFER)
            throw new IllegalArgumentException("target %d not supported".formatted(target));
    }

    int id;
    int target;

    ByteBuffer data;

    /**
     * Persistent host-visible mirror of `data`, bound directly by
     * glDrawArrays instead of re-copying the vertex range into the per-frame
     * vertex buffer on every draw.
     *
     * 1.12.2 draws chunk sections straight from VBOs with glDrawArrays, and the
     * VBO contents only change when the section is rebuilt. Copying every
     * section into the per-frame buffer each frame meant tens of megabytes of
     * memcpy per frame; binding the upload once removes that entirely.
     *
     * Re-uploads allocate a fresh buffer and defer the old one: frames already
     * in flight keep reading the old buffer, and MemoryManager only destroys it
     * after the fence of a later frame has been waited on (queue submission
     * order guarantees every earlier frame - and thus every reader - finished).
     */
    private VertexBuffer vertexBuffer;

    public VkGlBuffer(int id) {
        this.id = id;
    }

    public VertexBuffer getPersistentVertexBuffer() {
        return this.vertexBuffer;
    }

    /** Mirrors `data` into a persistent vertex buffer. `data` must be rewound. */
    private void uploadPersistent() {
        if (this.data == null) {
            return;
        }

        final int size = this.data.limit();
        if (size <= 0) {
            return;
        }

        VertexBuffer old = this.vertexBuffer;

        try {
            VertexBuffer buffer = new VertexBuffer(size, MemoryTypes.HOST_MEM);
            buffer.copyBuffer(this.data, size);
            this.vertexBuffer = buffer;
        } catch (Throwable t) {
            // Out of device/host memory: fall back to the per-frame copy path.
            this.vertexBuffer = null;
            return;
        }

        if (old != null) {
            old.scheduleFree();
        }
    }

    private void allocate(int size) {
        if (this.data != null)
            this.freeData();

        this.data = MemoryUtil.memAlloc(size);
    }

    public ByteBuffer getData() {
        return this.data;
    }

    private void freeData() {
        MemoryUtil.memFree(data);
    }

    private void freePersistent() {
        if (this.vertexBuffer != null) {
            this.vertexBuffer.scheduleFree();
            this.vertexBuffer = null;
        }
    }



    /** GL per-target buffer bindings tracked by glBindBuffer. */
    public static VkGlBuffer getBoundBuffer(int target) {
        return switch (target) {
            case GL_ARRAY_BUFFER -> arrayBufferBound;
            case GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound;
            case GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound;
            default -> boundBuffer;
        };
    }

    /** glGetBufferParameteri answered from the CPU mirror's state. */
    public static int glGetBufferParameteri(int target, int pname) {
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null)
            return 0;
        // GL_BUFFER_SIZE=0x8764, GL_BUFFER_USAGE=0x8765, GL_BUFFER_ACCESS=0x88BB,
        // GL_BUFFER_MAPPED=0x88BC, GL_BUFFER_ACCESS_FLAGS=0x911F, GL_BUFFER_MAP_OFFSET=0x911D, GL_BUFFER_MAP_LENGTH=0x9110
        return switch (pname) {
            case 0x8764 -> buffer.data == null ? 0 : buffer.data.capacity();
            case 0x8765 -> buffer.usage;
            case 0x88BB -> 0x88BA; // GL_READ_WRITE
            case 0x88BC -> 0;      // GL_BUFFER_MAPPED: github backend never maps
            default -> 0;
        };
    }

    /** glGetBufferSubData: copy out of the CPU mirror. */
    public static void glGetBufferSubData(int target, long offset, ByteBuffer dst) {
        if (dst == null)
            return;
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null || buffer.data == null)
            return;
        ByteBuffer src = buffer.data.duplicate();
        int off = (int) offset;
        if (off < 0 || off >= src.limit())
            return;
        src.position(off);
        src.limit(Math.min(src.limit(), off + dst.remaining()));
        dst.put(src);
        dst.flip();
    }

    int usage;
}
