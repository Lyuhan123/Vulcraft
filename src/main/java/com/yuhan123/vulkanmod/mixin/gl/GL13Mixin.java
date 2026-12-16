package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.MatrixState;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import net.minecraft.client.renderer.GlStateManager;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL13;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * glCompressedTexImage2D - used by Xaero's map/minimap tile textures in the
 * 1.12.2 scan corpus. Unintercepted, the call reaches the native LWJGL
 * binding with no context and aborts the JVM. The S3TC blocks are decoded on
 * the CPU (CompressedTexture) and re-uploaded through the RGBA8 path.
 */
@Mixin(GL13.class)
public class GL13Mixin {

    @Overwrite(remap = false)
    public static void glCompressedTexImage2D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLint") int border, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
        VkGlTexture.compressedTexImage2D(target, level, internalformat, width, height, border, imageSize, data);
    }

    @Overwrite(remap = false)
    public static void glCompressedTexImage2D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLint") int border, @Nullable ByteBuffer data) {
        VkGlTexture.compressedTexImage2D(target, level, internalformat, width, height, border, data);
    }

    /**
     * glGetCompressedTexImage - the compressed readback. The port decodes S3TC
     * uploads to RGBA8 (see glCompressedTexImage2D above) and keeps no
     * compressed copy to hand back, so the buffer forms zero-fill
     * deterministically and the pointer form is a no-op (the image size is
     * unknown, so writing to a raw address would be unsafe). Un-intercepted
     * the call reaches native LWJGL with no context and aborts the JVM.
     */
    @Overwrite(remap = false)
    public static void glGetCompressedTexImage(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("void *") long pixels) {
    }

    @Overwrite(remap = false)
    public static void glGetCompressedTexImage(@NativeType("GLenum") int target, @NativeType("GLint") int level, @Nullable ByteBuffer pixels) {
        if (pixels == null) {
            return;
        }
        for (int i = pixels.position(); i < pixels.limit(); i++) {
            pixels.put(i, (byte) 0);
        }
    }

    @Overwrite(remap = false)
    public static void glGetCompressedTexImage(@NativeType("GLenum") int target, @NativeType("GLint") int level, @Nullable IntBuffer pixels) {
        if (pixels == null) {
            return;
        }
        for (int i = pixels.position(); i < pixels.limit(); i++) {
            pixels.put(i, 0);
        }
    }

    @Overwrite(remap = false)
    public static void glGetCompressedTexImage(@NativeType("GLenum") int target, @NativeType("GLint") int level, @Nullable ShortBuffer pixels) {
        if (pixels == null) {
            return;
        }
        for (int i = pixels.position(); i < pixels.limit(); i++) {
            pixels.put(i, (short) 0);
        }
    }

    /**
     * glCompressedTexSubImage2D - the sub-image spelling of the compressed
     * upload (T4e). Xaero's maps refresh individual map tiles through it.
     * The S3TC blocks are decoded to RGBA8 by VkGlTexture and the result
     * re-enters the normal 2D sub-image path, so the mod sees a real update.
     *
     * <p>Both spellings (long pointer and buffer) carry imageSize in the
     * pointer form only - the buffer form infers it from remaining(), which
     * is what the GL11/GL13 surface does on BOTH the LWJGL3 and lwjglx
     * sides.
     */
    @Overwrite(remap = false)
    public static void glCompressedTexSubImage2D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLenum") int format, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
        if (data == 0L || imageSize <= 0) {
            return;
        }
        VkGlTexture.compressedTexSubImage2D(target, level, xOffset, yOffset, width, height, format,
                org.lwjgl.system.MemoryUtil.memByteBuffer(data, imageSize));
    }

    @Overwrite(remap = false)
    public static void glCompressedTexSubImage2D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLenum") int format, @Nullable ByteBuffer data) {
        VkGlTexture.compressedTexSubImage2D(target, level, xOffset, yOffset, width, height, format, data);
    }

    // ------------------------------------------------------------------
    // T4e - the 1D/3D compressed family. The port's image model is 2D only
    // (see the glTexImage3D note in GL12Mixin), so a 1D upload would need
    // the same height-1 remap the uncompressed 1D family uses and a 3D one
    // has nowhere to go at all. Rather than remap half the family and
    // drop the other half, all six spellings are intercepted as no-ops:
    // the call cannot reach native LWJGL without a context (which aborts
    // the JVM), and a mod whose 3D/compressed-1D texture silently fails to
    // upload degrades to whatever it drew before - no crash, no garbage.
    // 1.12.2 scan-corpus users of this family: none in the sample.
    // ------------------------------------------------------------------

    @Overwrite(remap = false)
    public static void glCompressedTexImage1D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLint") int border, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexImage1D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLint") int border, @Nullable ByteBuffer data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @Nullable ByteBuffer data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexSubImage1D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLsizei") int width, @NativeType("GLenum") int format, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexSubImage1D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLsizei") int width, @NativeType("GLenum") int format, @Nullable ByteBuffer data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLsizei") int imageSize, @NativeType("void const *") long data) {
    }

    @Overwrite(remap = false)
    public static void glCompressedTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @Nullable ByteBuffer data) {
    }

    // ------------------------------------------------------------------
    // T4a - glLoadTransposeMatrix / glMultTransposeMatrix.
    //
    // GL's transpose spelling hands over the TRANSPOSE of the matrix (the
    // row-major layout of the same transform); MatrixState - like MC - is
    // row-major, so MatrixState transposes on the way in (see its
    // loadTransposeMatrix/multTransposeMatrix, which read relative to the
    // buffer position like every other entry point). The double form stages
    // into float first: the port's matrix stack is single-precision
    // throughout, and the staging buffer is freed as soon as MatrixState has
    // consumed it.
    // ------------------------------------------------------------------

    @Overwrite(remap = false)
    public static void glLoadTransposeMatrix(@Nullable FloatBuffer m) {
        if (m != null) {
            MatrixState.loadTransposeMatrix(m);
        }
    }

    @Overwrite(remap = false)
    public static void glLoadTransposeMatrix(@Nullable DoubleBuffer m) {
        if (m == null) {
            return;
        }
        final FloatBuffer f = vulkanmod$doublesToFloats(m);
        try {
            MatrixState.loadTransposeMatrix(f);
        } finally {
            MemoryUtil.memFree(f);
        }
    }

    @Overwrite(remap = false)
    public static void glMultTransposeMatrix(@Nullable FloatBuffer m) {
        if (m != null) {
            MatrixState.multTransposeMatrix(m);
        }
    }

    @Overwrite(remap = false)
    public static void glMultTransposeMatrix(@Nullable DoubleBuffer m) {
        if (m == null) {
            return;
        }
        final FloatBuffer f = vulkanmod$doublesToFloats(m);
        try {
            MatrixState.multTransposeMatrix(f);
        } finally {
            MemoryUtil.memFree(f);
        }
    }

    /** Reads 16 doubles at {@code src.position()} into a fresh native float buffer. */
    @Unique
    private static FloatBuffer vulkanmod$doublesToFloats(DoubleBuffer src) {
        final FloatBuffer out = MemoryUtil.memAllocFloat(16);
        final int pos = src.position();
        for (int i = 0; i < 16; i++) {
            out.put(i, i < src.remaining() ? (float) src.get(pos + i) : 0.0f);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // T4d - glMultiTexCoord (the ARB_multitexture immediate-mode spelling).
    //
    // The port's vertex format carries exactly one UV set (UV0); the second
    // unit's lightmap coordinates are derived arithmetically in the shaders
    // ((UV2 + 8) / 256) and are NOT fed per-vertex. So:
    //  - unit GL_TEXTURE0: forwarded to the same GlStateManager texCoord
    //    entry point glTexCoord* uses (r/d components are dropped, exactly
    //    like the plain glTexCoord3f/4f overwrites in GL11Mixin).
    //  - any other unit: dropped. A mod that actually multitextures
    //    (lightmap overrides, shader packs) degrades to the unit-0 texture,
    //    which is what the shared pipeline can express.
    //
    // 1.12.2 scan corpus: 12 static call sites across 4 mods (all unit 0
    // plus a handful of lightmap-unit writes that are safe to drop).
    // ------------------------------------------------------------------

    @Overwrite(remap = false)
    public static void glMultiTexCoord1f(@NativeType("GLenum") int texture, @NativeType("GLfloat") float s) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f(s, 0.0F);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord1d(@NativeType("GLenum") int texture, @NativeType("GLdouble") double s) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f((float) s, 0.0F);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord2f(@NativeType("GLenum") int texture, @NativeType("GLfloat") float s, @NativeType("GLfloat") float t) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f(s, t);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord2d(@NativeType("GLenum") int texture, @NativeType("GLdouble") double s, @NativeType("GLdouble") double t) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f((float) s, (float) t);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord3f(@NativeType("GLenum") int texture, @NativeType("GLfloat") float s, @NativeType("GLfloat") float t, @NativeType("GLfloat") float r) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f(s, t);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord3d(@NativeType("GLenum") int texture, @NativeType("GLdouble") double s, @NativeType("GLdouble") double t, @NativeType("GLdouble") double r) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f((float) s, (float) t);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord4f(@NativeType("GLenum") int texture, @NativeType("GLfloat") float s, @NativeType("GLfloat") float t, @NativeType("GLfloat") float r, @NativeType("GLfloat") float q) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f(s, t);
        }
    }

    @Overwrite(remap = false)
    public static void glMultiTexCoord4d(@NativeType("GLenum") int texture, @NativeType("GLdouble") double s, @NativeType("GLdouble") double t, @NativeType("GLdouble") double r, @NativeType("GLdouble") double q) {
        if (texture == GL13.GL_TEXTURE0) {
            GlStateManager.glTexCoord2f((float) s, (float) t);
        }
    }

    // --- Texture-unit selection. Mods call GL13.glActiveTexture directly
    // (Distant Horizons does, per the corpus scan); without this overwrite the
    // call reached native LWJGL, where no GL context is current. ---
    @Overwrite(remap = false)
    public static void glActiveTexture(@NativeType("GLenum") int texture) {
        com.yuhan123.vulkanmod.gl.VkGlTexture.activeTexture(texture);
    }

    @Overwrite(remap = false)
    public static void glClientActiveTexture(@NativeType("GLenum") int texture) {
        // There is no client texture-coordinate array state to switch.
    }

    @Overwrite(remap = false)
    public static void glSampleCoverage(@NativeType("GLfloat") float value, @NativeType("GLboolean") boolean invert) {
        // Sample count is baked per pipeline; per-draw coverage has no counterpart.
    }
}
