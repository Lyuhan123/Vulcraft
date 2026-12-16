package com.yuhan123.vulkanmod.mixin.gl;

import org.lwjgl.opengl.GL20;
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
 * GL 2.0 shader / program entry points. There is no GLSL compiler behind them
 * (the shader set is static and compiled at build time), so this is a stub
 * layer whose job is narrow and deliberate:
 *
 * <ul>
 *   <li>hand out live object names, so a mod does not conclude "no shader
 *       support" and bail out of its whole render path;</li>
 *   <li>answer -1 for every uniform/attribute location, so uniform uploads are
 *       skipped instead of being written to nothing;</li>
 *   <li>answer 0 for compile/link status, which is the honest result and makes
 *       mods take their non-shader fallback;</li>
 *   <li>swallow everything else.</li>
 * </ul>
 *
 * <p>Without the interception these calls reach native LWJGL and abort the JVM
 * ("No context is current"). The corpus scan shows the real users: Xaero's
 * world map, JourneyMap, Litematica, malilib, Distant Horizons.
 */
@Mixin(GL20.class)
public class GL20Mixin {

    // --- object names ---
    //
    // These are the only GL20 entry points with real state behind them. A mod
    // that gets 0 back from glCreateProgram treats it as "shader support is
    // broken" and usually abandons its whole render path, so hand out real
    // names and report the objects as live. Compilation itself is a no-op
    // (the pipelines are static), which means glGetShaderi/glGetProgrami
    // report 0 for GL_COMPILE_STATUS / GL_LINK_STATUS - the honest answer, and
    // the one that makes a mod fall back to its non-shader path instead of
    // drawing with uniforms nothing consumes.

    @Unique
    private static int nextObject = 1;
    @Unique
    private static int boundProgram = 0;

    @Overwrite(remap = false)
    public static int glCreateProgram() {
        return nextObject++;
    }

    @Overwrite(remap = false)
    public static int glCreateShader(@NativeType("GLenum") int a0) {
        return nextObject++;
    }

    @Overwrite(remap = false)
    public static void glUseProgram(@NativeType("GLuint") int a0) {
        boundProgram = a0;
    }

    @Overwrite(remap = false)
    public static boolean glIsProgram(@NativeType("GLuint") int a0) {
        return a0 > 0 && a0 < nextObject;
    }

    @Overwrite(remap = false)
    public static boolean glIsShader(@NativeType("GLuint") int a0) {
        return a0 > 0 && a0 < nextObject;
    }

    /** Current program, for anything that needs to restore it. */
    @Unique
    public static int getBoundProgram() {
        return boundProgram;
    }

    // -1 is GL's "not found" for both of these; the static pipelines have no
    // nameable uniforms or attributes to hand out.
    @Overwrite(remap = false)
    public static int glGetUniformLocation(@NativeType("GLuint") int a0, @NativeType("GLchar const *") CharSequence a1) {
        return -1;
    }

    @Overwrite(remap = false)
    public static int glGetUniformLocation(@NativeType("GLuint") int a0, @NativeType("GLchar const *") ByteBuffer a1) {
        return -1;
    }

    @Overwrite(remap = false)
    public static int glGetAttribLocation(@NativeType("GLuint") int a0, @NativeType("GLchar const *") CharSequence a1) {
        return -1;
    }

    @Overwrite(remap = false)
    public static int glGetAttribLocation(@NativeType("GLuint") int a0, @NativeType("GLchar const *") ByteBuffer a1) {
        return -1;
    }

    // Nothing was compiled or linked, so both status queries answer 0
    // (GL_FALSE) for every pname.
    @Overwrite(remap = false)
    public static int glGetShaderi(@NativeType("GLuint") int a0, @NativeType("GLenum") int a1) {
        return 0;
    }

    @Overwrite(remap = false)
    public static int glGetProgrami(@NativeType("GLuint") int a0, @NativeType("GLenum") int a1) {
        return 0;
    }

    // --- shader + program lifecycle (compiled by nobody: the pipelines are static) ---

    @Overwrite(remap = false)
    public static void glAttachShader(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glDetachShader(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glCompileShader(int a0) { }

    @Overwrite(remap = false)
    public static void glLinkProgram(int a0) { }

    @Overwrite(remap = false)
    public static void glValidateProgram(int a0) { }

    @Overwrite(remap = false)
    public static void glShaderSource(int a0, CharSequence a1) { }

    @Overwrite(remap = false)
    public static void glShaderSource(int a0, ByteBuffer a1) { }

    @Overwrite(remap = false)
    public static void glShaderSource(int a0, CharSequence[] a1) { }

    @Overwrite(remap = false)
    public static void glDeleteShader(int a0) { }

    @Overwrite(remap = false)
    public static void glDeleteProgram(int a0) { }

    @Overwrite(remap = false)
    public static void glBindAttribLocation(int a0, int a1, CharSequence a2) { }

    @Overwrite(remap = false)
    public static void glBindAttribLocation(int a0, int a1, ByteBuffer a2) { }

    // --- uniform setters - values are dropped, the static pipelines own their own uniforms ---

    @Overwrite(remap = false)
    public static void glUniform1(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform1(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform1f(int a0, float a1) { }

    @Overwrite(remap = false)
    public static void glUniform1i(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glUniform2(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform2(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform2f(int a0, float a1, float a2) { }

    @Overwrite(remap = false)
    public static void glUniform2i(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glUniform3(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform3(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform3f(int a0, float a1, float a2, float a3) { }

    @Overwrite(remap = false)
    public static void glUniform3i(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glUniform4(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform4(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glUniform4f(int a0, float a1, float a2, float a3, float a4) { }

    @Overwrite(remap = false)
    public static void glUniform4i(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix2(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix3(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix4(int a0, boolean a1, FloatBuffer a2) { }

    // --- vertex attribute arrays - the vertex format is rebuilt from gl*Pointer instead ---

    @Overwrite(remap = false)
    public static void glEnableVertexAttribArray(int a0) { }

    @Overwrite(remap = false)
    public static void glDisableVertexAttribArray(int a0) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, int a2, boolean a3, int a4, long a5) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, int a2, boolean a3, int a4, ByteBuffer a5) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, boolean a2, int a3, DoubleBuffer a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, boolean a2, int a3, FloatBuffer a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, boolean a2, boolean a3, int a4, ByteBuffer a5) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, boolean a2, boolean a3, int a4, IntBuffer a5) { }

    @Overwrite(remap = false)
    public static void glVertexAttribPointer(int a0, int a1, boolean a2, boolean a3, int a4, ShortBuffer a5) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib1d(int a0, double a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib1f(int a0, float a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib1s(int a0, short a1) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib2d(int a0, double a1, double a2) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib2f(int a0, float a1, float a2) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib2s(int a0, short a1, short a2) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib3d(int a0, double a1, double a2, double a3) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib3f(int a0, float a1, float a2, float a3) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib3s(int a0, short a1, short a2, short a3) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib4d(int a0, double a1, double a2, double a3, double a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib4f(int a0, float a1, float a2, float a3, float a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib4s(int a0, short a1, short a2, short a3, short a4) { }

    @Overwrite(remap = false)
    public static void glVertexAttrib4Nub(int a0, byte a1, byte a2, byte a3, byte a4) { }

    // --- introspection ---

    @Overwrite(remap = false)
    public static void glGetActiveAttrib(int a0, int a1, IntBuffer a2, IntBuffer a3, IntBuffer a4, ByteBuffer a5) { }

    @Overwrite(remap = false)
    public static String glGetActiveUniform(int a0, int a1, int a2) {
        return null;
    }

    @Overwrite(remap = false)
    public static void glGetActiveUniform(int a0, int a1, IntBuffer a2, IntBuffer a3, IntBuffer a4, ByteBuffer a5) { }

    @Overwrite(remap = false)
    public static void glGetAttachedShaders(int a0, IntBuffer a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetProgram(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static String glGetProgramInfoLog(int a0, int a1) {
        return null;
    }

    @Overwrite(remap = false)
    public static void glGetProgramInfoLog(int a0, IntBuffer a1, ByteBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetShader(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static String glGetShaderInfoLog(int a0, int a1) {
        return null;
    }

    @Overwrite(remap = false)
    public static void glGetShaderInfoLog(int a0, IntBuffer a1, ByteBuffer a2) { }

    @Overwrite(remap = false)
    public static String glGetShaderSource(int a0, int a1) {
        return null;
    }

    @Overwrite(remap = false)
    public static void glGetShaderSource(int a0, IntBuffer a1, ByteBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetUniform(int a0, int a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetUniform(int a0, int a1, IntBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetVertexAttrib(int a0, int a1, DoubleBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetVertexAttrib(int a0, int a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glGetVertexAttrib(int a0, int a1, IntBuffer a2) { }

    // --- separate stencil (stencil test is not enabled by any pipeline) ---

    @Overwrite(remap = false)
    public static void glStencilFuncSeparate(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glStencilMaskSeparate(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glStencilOpSeparate(int a0, int a1, int a2, int a3) { }

    // --- blend equation / draw buffers ---

    @Overwrite(remap = false)
    public static void glBlendEquationSeparate(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glDrawBuffers(int a0) { }

    @Overwrite(remap = false)
    public static void glDrawBuffers(IntBuffer a0) { }
}
