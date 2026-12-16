package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlFramebuffer;
import com.yuhan123.vulkanmod.gl.VkGlRenderbuffer;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.IntBuffer;

/**
 * EXT_framebuffer_object entry points - the EXT-suffixed spelling of the same
 * FBO family ARBFramebufferObjectMixin covers. Xaero's world map uses both
 * spellings (GL30 for some paths, ARB/EXT for others), so all three classes
 * need the wiring. Note EXT has no glBlitFramebufferEXT and no read/draw
 * framebuffer split - it predates both.
 */
@Mixin(EXTFramebufferObject.class)
public class EXTFramebufferObjectMixin {

    @Overwrite(remap = false)
    public static int glGenFramebuffersEXT() {
        return VkGlFramebuffer.genFramebufferId();
    }

    @Overwrite(remap = false)
    public static void glGenFramebuffersEXT(@Nullable IntBuffer framebuffers) {
        if (framebuffers == null)
            return;

        for (int i = framebuffers.position(); i < framebuffers.limit(); i++) {
            framebuffers.put(i, VkGlFramebuffer.genFramebufferId());
        }
    }

    @Overwrite(remap = false)
    public static void glBindFramebufferEXT(@NativeType("GLenum") int target, @NativeType("GLuint") int framebuffer) {
        VkGlFramebuffer.bindFramebuffer(target, framebuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteFramebuffersEXT(@NativeType("GLuint") int framebuffer) {
        VkGlFramebuffer.deleteFramebuffer(framebuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteFramebuffersEXT(@Nullable IntBuffer framebuffers) {
        VkGlFramebuffer.deleteFramebuffers(framebuffers);
    }

    @Overwrite(remap = false)
    public static int glGenRenderbuffersEXT() {
        return VkGlRenderbuffer.genId();
    }

    @Overwrite(remap = false)
    public static void glGenRenderbuffersEXT(@Nullable IntBuffer renderbuffers) {
        if (renderbuffers == null)
            return;

        for (int i = renderbuffers.position(); i < renderbuffers.limit(); i++) {
            renderbuffers.put(i, VkGlRenderbuffer.genId());
        }
    }

    @Overwrite(remap = false)
    public static void glBindRenderbufferEXT(@NativeType("GLenum") int target, @NativeType("GLuint") int renderbuffer) {
        VkGlRenderbuffer.bindRenderbuffer(target, renderbuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteRenderbuffersEXT(@NativeType("GLuint") int renderbuffer) {
        VkGlRenderbuffer.deleteRenderbuffer(renderbuffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteRenderbuffersEXT(@Nullable IntBuffer renderbuffers) {
        VkGlRenderbuffer.deleteRenderbuffers(renderbuffers);
    }

    @Overwrite(remap = false)
    public static void glRenderbufferStorageEXT(@NativeType("GLenum") int target, @NativeType("GLenum") int internalformat, @NativeType("GLsizei") int width, @NativeType("GLsizei") int height) {
        VkGlRenderbuffer.renderbufferStorage(target, internalformat, width, height);
    }

    @Overwrite(remap = false)
    public static void glFramebufferTexture2DEXT(@NativeType("GLenum") int target, @NativeType("GLenum") int attachment, @NativeType("GLenum") int textarget, @NativeType("GLuint") int texture, @NativeType("GLint") int level) {
        VkGlFramebuffer.framebufferTexture2D(target, attachment, textarget, texture, level);
    }

    @Overwrite(remap = false)
    public static void glFramebufferRenderbufferEXT(@NativeType("GLenum") int target, @NativeType("GLenum") int attachment, @NativeType("GLenum") int renderbuffertarget, @NativeType("GLuint") int renderbuffer) {
        VkGlFramebuffer.framebufferRenderbuffer(target, attachment, renderbuffertarget, renderbuffer);
    }

    @Overwrite(remap = false)
    public static int glCheckFramebufferStatusEXT(@NativeType("GLenum") int target) {
        return VkGlFramebuffer.glCheckFramebufferStatus(target);
    }

    @Overwrite(remap = false)
    public static void glGenerateMipmapEXT(@NativeType("GLenum") int target) {
        VkGlTexture.generateMipmap(target);
    }
}
