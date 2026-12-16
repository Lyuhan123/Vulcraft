package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlTexture;
import org.lwjgl.opengl.ARBCopyImage;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/**
 * ARB_copy_image entry point. The only caller in the audited mod set is
 * FoamFix, which copies texture-to-texture on the GPU instead of round-
 * tripping through the CPU. Un-intercepted it would fall through to native
 * LWJGL with no GL context and abort the JVM.
 *
 * <p>All validation (targets, formats, levels, bounds) lives in
 * {@link VkGlTexture#copyImageSubData}; the Vulkan work is
 * {@code ImageUtil.copyImage}.
 */
@Mixin(ARBCopyImage.class)
public class ARBCopyImageMixin {

    @Overwrite(remap = false)
    public static void glCopyImageSubData(@NativeType("GLuint") int srcName, @NativeType("GLenum") int srcTarget,
                                          @NativeType("GLint") int srcLevel, @NativeType("GLint") int srcX,
                                          @NativeType("GLint") int srcY, @NativeType("GLint") int srcZ,
                                          @NativeType("GLuint") int dstName, @NativeType("GLenum") int dstTarget,
                                          @NativeType("GLint") int dstLevel, @NativeType("GLint") int dstX,
                                          @NativeType("GLint") int dstY, @NativeType("GLint") int dstZ,
                                          @NativeType("GLsizei") int srcWidth, @NativeType("GLsizei") int srcHeight,
                                          @NativeType("GLsizei") int srcDepth) {
        VkGlTexture.copyImageSubData(srcName, srcTarget, srcLevel, srcX, srcY, srcZ,
                                     dstName, dstTarget, dstLevel, dstX, dstY, dstZ,
                                     srcWidth, srcHeight, srcDepth);
    }
}
