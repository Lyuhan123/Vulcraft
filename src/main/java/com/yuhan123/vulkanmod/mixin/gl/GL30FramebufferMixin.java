package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlBuffer;
import com.yuhan123.vulkanmod.gl.VkGlFramebuffer;
import com.yuhan123.vulkanmod.gl.VkGlRenderbuffer;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * GL30 entry points mods actually call (the FBO family, no suffix) plus the
 * 5-arg glMapBufferRange wrapper form.
 *
 * <p>Targets {@link GL30} - the class mods link against at runtime - and NOT
 * GL30C (what the existing GL30Mixin targets): lwjglx's GL30 is a standalone
 * class that does not extend GL30C, so a GL30C mixin never sees calls written
 * as {@code GL30.glGenFramebuffers()}. Xaero's minimap/world map and
 * JourneyMap's map screen are the scan-corpus users; JourneyMap additionally
 * uses glBlitFramebuffer.
 *
 * <p>The 5-arg {@code glMapBufferRange(..., ByteBuffer)} form closes a small
 * gap next to the existing 4-arg GL30C overwrite: LWJGL2 compiled mods use
 * whichever spelling their facade offered, and both must land in VkGlBuffer.
 */
@Mixin(GL30.class)
public class GL30FramebufferMixin {

    @Overwrite(remap = false)
    public static int glGenFramebuffers() {
        return VkGlFramebuffer.genFramebufferId();
    }

    @Overwrite(remap = false)
    public static void glGenFramebuffers(@Nullable IntBuffer framebuffers) {
        if (framebuffers == null)
            return;

        for (int i = framebuffers.position(); i < framebuffers.limit(); i++) {
            framebuffers.put(i, VkGlFramebuffer.genFramebufferId());
        }
    }

    @Overwrite(remap = false)
    public static void glBindFramebuffer(@NativeType("GLenum") int target, @NativeType("GLuint") int framebuffer) {
        VkGlFramebuffer.bindFramebuffer(target, framebuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteFramebuffers(@NativeType("GLuint") int framebuffer) {
        VkGlFramebuffer.deleteFramebuffer(framebuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteFramebuffers(@Nullable IntBuffer framebuffers) {
        VkGlFramebuffer.deleteFramebuffers(framebuffers);
    }

    @Overwrite(remap = false)
    public static int glGenRenderbuffers() {
        return VkGlRenderbuffer.genId();
    }

    @Overwrite(remap = false)
    public static void glGenRenderbuffers(@Nullable IntBuffer renderbuffers) {
        if (renderbuffers == null)
            return;

        for (int i = renderbuffers.position(); i < renderbuffers.limit(); i++) {
            renderbuffers.put(i, VkGlRenderbuffer.genId());
        }
    }

    @Overwrite(remap = false)
    public static void glBindRenderbuffer(@NativeType("GLenum") int target, @NativeType("GLuint") int renderbuffer) {
        VkGlRenderbuffer.bindRenderbuffer(target, renderbuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteRenderbuffers(@NativeType("GLuint") int renderbuffer) {
        VkGlRenderbuffer.deleteRenderbuffer(renderbuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteRenderbuffers(@Nullable IntBuffer renderbuffers) {
        VkGlRenderbuffer.deleteRenderbuffers(renderbuffers);
    }

    @Overwrite(remap = false)
    public static void glRenderbufferStorage(@NativeType("GLenum") int target, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height) {
        VkGlRenderbuffer.renderbufferStorage(target, internalformat, width, height);
    }

    @Overwrite(remap = false)
    public static void glFramebufferTexture2D(@NativeType("GLenum") int target, @NativeType("GLenum") int attachment, @NativeType("GLenum") int textarget, @NativeType("GLuint") int texture, @NativeType("GLint") int level) {
        VkGlFramebuffer.framebufferTexture2D(target, attachment, textarget, texture, level);
    }

    @Overwrite(remap = false)
    public static void glFramebufferRenderbuffer(@NativeType("GLenum") int target, @NativeType("GLenum") int attachment, @NativeType("GLenum") int renderbuffertarget, @NativeType("GLuint") int renderbuffer) {
        VkGlFramebuffer.framebufferRenderbuffer(target, attachment, renderbuffertarget, renderbuffer);
    }

    @Overwrite(remap = false)
    public static int glCheckFramebufferStatus(@NativeType("GLenum") int target) {
        return VkGlFramebuffer.glCheckFramebufferStatus(target);
    }

    @Overwrite(remap = false)
    public static void glGenerateMipmap(@NativeType("GLenum") int target) {
        VkGlTexture.generateMipmap(target);
    }

    @Overwrite(remap = false)
    public static void glBlitFramebuffer(@NativeType("GLint") int srcX0, @NativeType("GLint") int srcY0, @NativeType("GLint") int srcX1, @NativeType("GLint") int srcY1, @NativeType("GLint") int dstX0, @NativeType("GLint") int dstY0, @NativeType("GLint") int dstX1, @NativeType("GLint") int dstY1, @NativeType("ClearBufferMask") int mask, @NativeType("GLenum") int filter) {
        VkGlFramebuffer.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    @Overwrite(remap = false)
    public static ByteBuffer glMapBufferRange(@NativeType("GLenum") int target, @NativeType("GLintptr") long offset, @NativeType("GLsizeiptr") long length, @NativeType("GLenum") int access, @Nullable ByteBuffer old_buffer) {
        // offset/length are honoured only as "map from the start" - the
        // existing GL30C 4-arg overwrite carries the same TODO.
        return VkGlBuffer.glMapBuffer(target, access);
    }

    // --- Vertex array objects. There is no VAO state machine to shadow (the
    // vertex format is rebuilt per draw from the gl*Pointer offsets), so the
    // object names exist only to keep create/bind/delete coherent. They must
    // still be intercepted: Distant Horizons and Xaero's maps call
    // GL30.glGenVertexArrays, which otherwise reaches native LWJGL with no GL
    // context current. ---
    @Unique
    private static int nextVertexArray = 1;
    @Unique
    private static int boundVertexArray = 0;

    @Overwrite(remap = false)
    public static int glGenVertexArrays() {
        return nextVertexArray++;
    }

    @Overwrite(remap = false)
    public static void glGenVertexArrays(@NativeType("GLuint *") IntBuffer arrays) {
        for (int i = arrays.position(); i < arrays.limit(); i++) {
            arrays.put(i, nextVertexArray++);
        }
    }

    @Overwrite(remap = false)
    public static void glBindVertexArray(@NativeType("GLuint") int array) {
        boundVertexArray = array;
    }

    @Overwrite(remap = false)
    public static void glDeleteVertexArrays(@NativeType("GLuint") int array) {
        if (boundVertexArray == array) {
            boundVertexArray = 0;
        }
    }

    @Overwrite(remap = false)
    public static void glDeleteVertexArrays(@NativeType("GLuint const *") IntBuffer arrays) {
        for (int i = arrays.position(); i < arrays.limit(); i++) {
            glDeleteVertexArrays(arrays.get(i));
        }
    }

    @Overwrite(remap = false)
    public static boolean glIsVertexArray(@NativeType("GLuint") int array) {
        return array > 0 && array < nextVertexArray;
    }
}
