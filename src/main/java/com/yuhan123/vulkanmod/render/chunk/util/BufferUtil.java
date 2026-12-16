package com.yuhan123.vulkanmod.render.chunk.util;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class BufferUtil {

    public static ByteBuffer clone(ByteBuffer src) {
        int length = src.remaining();

        ByteBuffer ret = MemoryUtil.memAlloc(length);

        // Do not rely on memCopy()'s position semantics (they differ between LWJGL
        // builds): bulk-get copies exactly `length` bytes, advances src, then we
        // restore src and flip the copy so consumers see position=0/limit=length.
        int srcPosition = src.position();
        ret.put(src);
        src.position(srcPosition);

        ret.flip();

        return ret;
    }

    public static ByteBuffer bufferSlice(ByteBuffer buffer, int start, int end) {
        return MemoryUtil.memSlice(buffer, start, end - start);
    }
}
