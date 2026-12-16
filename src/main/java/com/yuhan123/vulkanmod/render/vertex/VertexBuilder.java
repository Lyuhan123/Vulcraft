package com.yuhan123.vulkanmod.render.vertex;

import com.yuhan123.vulkanmod.VulkanMod;
import org.lwjgl.system.MemoryUtil;

import java.util.concurrent.atomic.AtomicInteger;

public interface VertexBuilder {
    void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal);

    void position(long ptr, float x, float y, float z);

    void color(long ptr, int color);

    void uv(long ptr, float u, float v);

    void light(long ptr, int light);

    void normal(long ptr, int normal);

    int getStride();

    class DefaultVertexBuilder implements VertexBuilder {
        private static final int VERTEX_SIZE = 32;

        public void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
            MemoryUtil.memPutFloat(ptr + 0, x);
            MemoryUtil.memPutFloat(ptr + 4, y);
            MemoryUtil.memPutFloat(ptr + 8, z);

            MemoryUtil.memPutInt(ptr + 12, color);

            MemoryUtil.memPutFloat(ptr + 16, u);
            MemoryUtil.memPutFloat(ptr + 20, v);

            MemoryUtil.memPutShort(ptr + 24, (short) (light & '\uffff'));
            MemoryUtil.memPutShort(ptr + 26, (short) (light >> 16 & '\uffff'));

            MemoryUtil.memPutInt(ptr + 28, packedNormal);
        }

        // TODO
        @Override
        public void position(long ptr, float x, float y, float z) {

        }

        @Override
        public void color(long ptr, int color) {

        }

        @Override
        public void uv(long ptr, float u, float v) {

        }

        @Override
        public void light(long ptr, int light) {

        }

        @Override
        public void normal(long ptr, int normal) {

        }

        @Override
        public int getStride() {
            return VERTEX_SIZE;
        }
    }

    class CompressedVertexBuilder implements VertexBuilder {
        private static final int VERTEX_SIZE = 16;

        /**
         * UVDIAG: report a UV outside the atlas' normalized range at the moment
         * it is encoded.
         *
         * <p>{@code u}/{@code v} are normalized atlas coordinates, so anything
         * outside [0,1] cannot address a texel on purpose. A value like 1.996 is
         * a UV the producer already got wrong; the sampler then wraps it into a
         * different atlas cell - water on a stone quad, an item texture on the
         * ground.
         *
         * <p>The stack trace is the point of this probe: it names the bake path
         * that produced the bad coordinate, which a frame capture cannot show.
         */
        static final boolean UV_DIAG = com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("UVDIAG", false);
        static final java.util.concurrent.atomic.AtomicInteger UV_DIAG_COUNT =
                new java.util.concurrent.atomic.AtomicInteger();

        public static final float POS_CONV_MUL = 2048.0f;
        public static final float POS_OFFSET = -4.0f;
        public static final float POS_OFFSET_CONV = POS_OFFSET * POS_CONV_MUL;

        public static final float UV_CONV_MUL = 32768.0f;

        public void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
            // Any value outside [0,1] matters, however small: UV0 is declared
            // uvec2 (unsigned) in the shaders, so -0.004 encodes to the same bit
            // pattern as 65405 and decodes as 1.996. A tolerance window wide
            // enough to ignore rounding is also wide enough to hide exactly the
            // values that wrap catastrophically.
            if (UV_DIAG && (u < 0.0f || u > 1.0f || v < 0.0f || v > 1.0f)) {
                uvDiag(u, v, x, y, z);
            }

            final short sX = (short) (x * POS_CONV_MUL + POS_OFFSET_CONV);
            final short sY = (short) (y * POS_CONV_MUL + POS_OFFSET_CONV);
            final short sZ = (short) (z * POS_CONV_MUL + POS_OFFSET_CONV);

            MemoryUtil.memPutShort(ptr + 0, sX);
            MemoryUtil.memPutShort(ptr + 2, sY);
            MemoryUtil.memPutShort(ptr + 4, sZ);

            final short l = (short) (((light >>> 8) & 0xFF00) | (light & 0xFF));
            MemoryUtil.memPutShort(ptr + 6, l);

            MemoryUtil.memPutShort(ptr + 8, (short) (u * UV_CONV_MUL));
            MemoryUtil.memPutShort(ptr + 10, (short) (v * UV_CONV_MUL));

            MemoryUtil.memPutInt(ptr + 12, color);
        }

        /**
         * UVDIAG: log the first out-of-range UVs together with the bake path.
         *
         * <p>Bounded to UV_DIAG_COUNT so a broken section cannot flood the log;
         * the stack is trimmed to the frames that identify the caller, because
         * the full trace runs through the chunk builder and is mostly noise.
         */
        private static void uvDiag(float u, float v, float x, float y, float z) {
            final int n = UV_DIAG_COUNT.incrementAndGet();
            if (n > 20) {
                return;
            }
            final StringBuilder sb = new StringBuilder();
            sb.append("[UVDIAG] #").append(n)
              .append(" uv=(").append(u).append(',').append(v).append(')')
              .append(" enc=(").append((short) (u * UV_CONV_MUL)).append(',')
              .append((short) (v * UV_CONV_MUL)).append(')')
              .append(" pos=(").append(x).append(',').append(y).append(',').append(z).append(")\n");
            final StackTraceElement[] st = Thread.currentThread().getStackTrace();
            int shown = 0;
            for (StackTraceElement e : st) {
                final String c = e.getClassName();
                if (c.equals(Thread.class.getName()) || c.endsWith("VertexBuilder$CompressedVertexBuilder")
                        || c.endsWith("VertexBuilder")) {
                    continue;
                }
                sb.append("    at ").append(c).append('.').append(e.getMethodName())
                  .append(':').append(e.getLineNumber()).append('\n');
                if (++shown >= 10) {
                    break;
                }
            }
        }

        @Override
        public void position(long ptr, float x, float y, float z) {
            final short sX = (short) (x * POS_CONV_MUL + POS_OFFSET_CONV);
            final short sY = (short) (y * POS_CONV_MUL + POS_OFFSET_CONV);
            final short sZ = (short) (z * POS_CONV_MUL + POS_OFFSET_CONV);

            MemoryUtil.memPutShort(ptr + 0, sX);
            MemoryUtil.memPutShort(ptr + 2, sY);
            MemoryUtil.memPutShort(ptr + 4, sZ);
        }

        @Override
        public void color(long ptr, int color) {
            MemoryUtil.memPutInt(ptr + 12, color);
        }

        @Override
        public void uv(long ptr, float u, float v) {
            MemoryUtil.memPutShort(ptr + 8, (short) (u * UV_CONV_MUL));
            MemoryUtil.memPutShort(ptr + 10, (short) (v * UV_CONV_MUL));
        }

        @Override
        public void light(long ptr, int light) {
            final short l = (short) (((light >>> 8) & 0xFF00) | (light & 0xFF));
            MemoryUtil.memPutShort(ptr + 6, l);
        }

        @Override
        public void normal(long ptr, int normal) {

        }

        @Override
        public int getStride() {
            return VERTEX_SIZE;
        }
    }

}