package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlFramebuffer;
import com.yuhan123.vulkanmod.gl.VkGlRenderbuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * GL 3.0 entry points that 1.12 mods reach for (XAero's maps, JourneyMap,
 * Distant Horizons) but which have no Vulkan counterpart, plus the handful
 * that do map onto real state (FBO/RBO name checks, indexed colour mask,
 * multisampled storage, buffer binding).
 *
 * <p>Same reasoning as {@link GL11LegacyMixin}: an unhandled call falls through
 * to native LWJGL and aborts the JVM instead of failing quietly, so every one
 * of them has to be intercepted even when the body is empty.
 */
@Mixin(GL30.class)
public class GL30LegacyMixin {

    // --- the ones that do map onto real state ---

    @Overwrite(remap = false)
    public static boolean glIsFramebuffer(@NativeType("GLuint") int a0) {
        return VkGlFramebuffer.getFramebuffer(a0) != null;
    }

    @Overwrite(remap = false)
    public static boolean glIsRenderbuffer(@NativeType("GLuint") int a0) {
        return VkGlRenderbuffer.getRenderbuffer(a0) != null;
    }

    // glColorMaski / glEnablei / glDisablei / glIsEnabledi take an indexed
    // draw-buffer argument. Only index 0 exists here (a single colour
    // attachment outside the deferred pass), so index 0 forwards and the rest
    // are dropped.
    @Overwrite(remap = false)
    public static void glColorMaski(@NativeType("GLuint") int a0, @NativeType("GLboolean") boolean a1, @NativeType("GLboolean") boolean a2, @NativeType("GLboolean") boolean a3, @NativeType("GLboolean") boolean a4) {
        if (a0 == 0) {
            GL11.glColorMask(a1, a2, a3, a4);
        }
    }

    @Overwrite(remap = false)
    public static void glEnablei(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1) {
        if (a1 == 0) {
            GL11.glEnable(a0);
        }
    }

    @Overwrite(remap = false)
    public static void glDisablei(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1) {
        if (a1 == 0) {
            GL11.glDisable(a0);
        }
    }

    @Overwrite(remap = false)
    public static boolean glIsEnabledi(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1) {
        return a1 == 0 && GL11.glIsEnabled(a0);
    }

    @Overwrite(remap = false)
    public static void glRenderbufferStorageMultisample(@NativeType("GLenum") int a0, @NativeType("GLsizei") int a1, @NativeType("GLenum") int a2, @NativeType("GLsizei") int a3, @NativeType("GLsizei") int a4) {
        // No multisampled renderbuffers: fall back to the single-sample path.
        VkGlRenderbuffer.renderbufferStorage(a0, a2, a3, a4);
    }

    @Overwrite(remap = false)
    public static String glGetStringi(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1) {
        // No indexed extension list is advertised; null is the GL answer for an
        // out-of-range index.
        return null;
    }

    @Overwrite(remap = false)
    public static void glFlushMappedBufferRange(@NativeType("GLenum") int a0, @NativeType("GLintptr") long a1, @NativeType("GLsizeiptr") long a2) {
        // Mapping is already whole-buffer (see VkGlBuffer.glMapBuffer).
    }

    @Overwrite(remap = false)
    public static void glBindBufferBase(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1, @NativeType("GLuint") int a2) {
        GL15.glBindBuffer(a0, a2);
    }

    @Overwrite(remap = false)
    public static void glBindBufferRange(@NativeType("GLenum") int a0, @NativeType("GLuint") int a1, @NativeType("GLuint") int a2, @NativeType("GLintptr") long a3, @NativeType("GLsizeiptr") long a4) {
        GL15.glBindBuffer(a0, a2);
    }

    // --- multi-render-target / clear-buffer ---

    @Overwrite(remap = false)
    public static void glClearBuffer(int a0, int a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glClearBuffer(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glClearBufferfi(int a0, int a1, float a2, int a3) { }

    @Overwrite(remap = false)
    public static void glClearBufferu(int a0, int a1, IntBuffer a2) { }

    // --- FBO attachment variants / queries ---

    @Overwrite(remap = false)
    public static void glFramebufferTexture1D(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glFramebufferTexture3D(int a0, int a1, int a2, int a3, int a4, int a5) { }

    @Overwrite(remap = false)
    public static void glFramebufferTextureLayer(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glGetFramebufferAttachmentParameter(int a0, int a1, int a2, IntBuffer a3) { }

    @Overwrite(remap = false)
    public static int glGetFramebufferAttachmentParameteri(int a0, int a1, int a2) {
        return 0;
    }

    @Overwrite(remap = false)
    public static void glGetRenderbufferParameter(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static int glGetRenderbufferParameteri(int a0, int a1) {
        return 0;
    }

    // --- conditional render / transform feedback ---

    @Overwrite(remap = false)
    public static void glBeginConditionalRender(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glEndConditionalRender() { }

    @Overwrite(remap = false)
    public static void glBeginTransformFeedback(int a0) { }

    @Overwrite(remap = false)
    public static void glEndTransformFeedback() { }

    @Overwrite(remap = false)
    public static void glTransformFeedbackVaryings(int a0, CharSequence[] a1, int a2) { }

    @Overwrite(remap = false)
    public static String glGetTransformFeedbackVarying(int a0, int a1, int a2, IntBuffer a3, IntBuffer a4) {
        return null;
    }

    @Overwrite(remap = false)
    public static void glGetTransformFeedbackVarying(int a0, int a1, IntBuffer a2, IntBuffer a3, IntBuffer a4, ByteBuffer a5) { }

    // --- integer vertex attributes (GL3.0) ---

    @Overwrite(remap = false)
    public static void glVertexAttribI1(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI1i(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI1u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI1ui(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI2(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI2i(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI2u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI2ui(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI3(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI3i(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI3u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI3ui(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4(int a0, ByteBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4(int a0, ShortBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4i(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4u(int a0, ByteBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4u(int a0, ShortBuffer a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttribI4ui(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribIPointer(int a0, int a1, int a2, int a3, long a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribIPointer(int a0, int a1, int a2, int a3, ByteBuffer a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribIPointer(int a0, int a1, int a2, int a3, IntBuffer a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribIPointer(int a0, int a1, int a2, int a3, ShortBuffer a4) { }

    @Overwrite(remap = false)
    public static void glGetVertexAttribI(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetVertexAttribIu(int a0, int a1, IntBuffer a2) { }

    // --- integer / unsigned uniforms (GL3.0) ---

    @Overwrite(remap = false)
    public static void glUniform1u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform1ui(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glUniform2u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform2ui(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glUniform3u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform3ui(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glUniform4u(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform4ui(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glGetUniformu(int a0, int a1, IntBuffer a2) { }

    // --- integer texture parameters (GL3.0) ---

    @Overwrite(remap = false)
    public static void glTexParameterI(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glTexParameterIi(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glTexParameterIu(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glTexParameterIui(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glGetTexParameterI(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static int glGetTexParameterIi(int a0, int a1) {
        return 0;
    }

    @Overwrite(remap = false)
    public static void glGetTexParameterIu(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static int glGetTexParameterIui(int a0, int a1) {
        return 0;
    }

    // --- misc queries / clamp ---

    @Overwrite(remap = false)
    public static void glClampColor(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glGetBoolean(int a0, int a1, ByteBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetInteger(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static int glGetFragDataLocation(int a0, CharSequence a1) {
        return 0;
    }

    @Overwrite(remap = false)
    public static int glGetFragDataLocation(int a0, ByteBuffer a1) {
        return 0;
    }

    @Overwrite(remap = false)
    public static void glBindFragDataLocation(int a0, int a1, CharSequence a2) { }

    @Overwrite(remap = false)
    public static void glBindFragDataLocation(int a0, int a1, ByteBuffer a2) { }
}
