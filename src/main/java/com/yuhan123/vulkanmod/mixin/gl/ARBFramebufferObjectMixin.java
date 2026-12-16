package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlFramebuffer;
import com.yuhan123.vulkanmod.gl.VkGlRenderbuffer;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.ARBFramebufferObject;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.IntBuffer;

/**
 * ARB_framebuffer_object entry points - the FBO family, no EXT suffix.
 * Scan-corpus user: Xaero's world map and minimap (both spell the same calls
 * through ARB and EXT; Xaero's map uses both classes). Unintercepted, every
 * one of these reaches the native LWJGL binding, which has no context under
 * Vulkan and aborts the JVM ("No context is current").
 *
 * <p>The backend (VkGlFramebuffer / VkGlRenderbuffer) already existed - these
 * were pure entry-point gaps.
 */
@Mixin(ARBFramebufferObject.class)
public class ARBFramebufferObjectMixin {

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
        // glGenerateMipmap operates on the TEXTURE bound to the active unit,
        // not on a renderbuffer - Xaero regenerates its map tile mips after
        // rendering into the FBO the tile is attached to.
        VkGlTexture.generateMipmap(target);
    }

    @Overwrite(remap = false)
    public static void glBlitFramebuffer(@NativeType("GLint") int srcX0, @NativeType("GLint") int srcY0, @NativeType("GLint") int srcX1, @NativeType("GLint") int srcY1, @NativeType("GLint") int dstX0, @NativeType("GLint") int dstY0, @NativeType("GLint") int dstX1, @NativeType("GLint") int dstY1, @NativeType("ClearBufferMask") int mask, @NativeType("GLenum") int filter) {
        VkGlFramebuffer.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }
}
