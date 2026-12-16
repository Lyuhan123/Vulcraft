package com.yuhan123.vulkanmod.mixin.gl;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * T4a - glDrawRangeElements.
 *
 * <p>The extension's only addition over glDrawElements is the [start, end]
 * index-range hint; the draw itself is identical. The port captures no
 * indexed draws from the raw GL11 API (see GL11Mixin.glDrawElements), so all
 * spellings forward there and share one policy site - if that policy ever
 * changes, this family follows automatically.
 *
 * <p>lwjglx's buffer spellings are the LWJGL2 4-argument forms
 * {@code (mode, start, end, indices)}: count and type are inferred from the
 * buffer, which is why they forward to GL11's equally type-inferred
 * 2-argument forms rather than the 4-argument (count, type) one. The long
 * spelling is the LWJGL3 shape and forwards to the matching GL11 long form.
 *
 * <p>Un-intercepted, the call reaches the native LWJGL binding with no
 * context and aborts the JVM ("No context is current"), which is what the
 * 1.12.2 scan corpus users (world-gen preview tools) would hit.
 */
@Mixin(GL12.class)
public class GL12Mixin {

    @Overwrite(remap = false)
    public static void glDrawRangeElements(@NativeType("GLenum") int mode, @NativeType("GLuint") int start, @NativeType("GLuint") int end, @NativeType("GLsizei") int count, @NativeType("GLenum") int type, long indices) {
        // Range hint only; the indexed draw itself is not captured.
        GL11.glDrawElements(mode, count, type, indices);
    }

    @Overwrite(remap = false)
    public static void glDrawRangeElements(@NativeType("GLenum") int mode, @NativeType("GLuint") int start, @NativeType("GLuint") int end, @Nullable ByteBuffer indices) {
        GL11.glDrawElements(mode, indices);
    }

    @Overwrite(remap = false)
    public static void glDrawRangeElements(@NativeType("GLenum") int mode, @NativeType("GLuint") int start, @NativeType("GLuint") int end, @Nullable IntBuffer indices) {
        GL11.glDrawElements(mode, indices);
    }

    @Overwrite(remap = false)
    public static void glDrawRangeElements(@NativeType("GLenum") int mode, @NativeType("GLuint") int start, @NativeType("GLuint") int end, @Nullable ShortBuffer indices) {
        GL11.glDrawElements(mode, indices);
    }

    // ------------------------------------------------------------------
    // T4e - the 3D texture family. Every VkGlTexture is a 2D image and
    // there is no volume-texture path anywhere in the port, so a 3D
    // upload has nowhere to go: the twelve spellings are intercepted as
    // no-ops. Un-intercepted they reach native LWJGL with no context and
    // abort the JVM ("No context is current"); with the intercept a mod
    // whose 3D texture silently fails to upload keeps running on whatever
    // it drew before. 1.12.2 scan-corpus users of this family: none in
    // the sample (3D textures arrived with GL 1.2's texture-array
    // successors that no 1.12.2 mod relies on).
    // ------------------------------------------------------------------

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @NativeType("void const *") long pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable ByteBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable DoubleBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable FloatBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable IntBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLint") int border, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable ShortBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @NativeType("void const *") long pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable ByteBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable DoubleBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable FloatBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable IntBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height, @NativeType("GLsizei") int depth, @NativeType("GLenum") int format, @NativeType("GLenum") int type, @Nullable ShortBuffer pixels) {
    }

    @Overwrite(remap = false)
    public static void glCopyTexSubImage3D(@NativeType("GLenum") int target, @NativeType("GLint") int level, @NativeType("GLint") int xOffset, @NativeType("GLint") int yOffset, @NativeType("GLint") int zOffset, @NativeType("GLint") int x, @NativeType("GLint") int y, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height) {
        // 3-D textures are not backed (see glTexImage3D above), so there is
        // nothing to blit into.
    }
}
