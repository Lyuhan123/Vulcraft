package com.yuhan123.vulkanmod.mixin.gl;

import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * The GL 1.0/1.1 fixed-function commands that Vulkan simply does not have:
 * the accumulation buffer, the evaluator/NURBS machine, feedback + selection +
 * the name stack, client-side pixel transfer and raster blits, raster
 * position, stipple, edge flags and 1-D textures.
 *
 * <p>They are all no-ops, and that is deliberate - 1.12-era mods basically do
 * not touch them, and Vulkan has no equivalent for any of them without a
 * dedicated compute pass. But they MUST still be intercepted: an unhandled
 * {@code GL11.glXxx} falls through to native LWJGL, which aborts the JVM with
 * "No context is current" on any thread that has no GL context (the visible
 * window is Vulkan-only). That failure mode is a hard crash, not a visual bug,
 * so the cost of a few dozen empty methods is worth it.
 *
 * <p>Kept in its own mixin instead of growing {@link GL11Mixin}: same target
 * class, disjoint set of methods.
 */
@Mixin(GL11.class)
public class GL11LegacyMixin {

    // --- accumulation buffer ---

    @Overwrite(remap = false)
    public static void glAccum(int a0, float a1) { }

    @Overwrite(remap = false)
    public static void glClearAccum(float a0, float a1, float a2, float a3) { }

    // --- evaluator / NURBS ---

    @Overwrite(remap = false)
    public static void glMap1d(int a0, double a1, double a2, int a3, int a4, DoubleBuffer a5) { }

    @Overwrite(remap = false)
    public static void glMap1f(int a0, float a1, float a2, int a3, int a4, FloatBuffer a5) { }

    @Overwrite(remap = false)
    public static void glMap2d(int a0, double a1, double a2, int a3, int a4, double a5, double a6, int a7, int a8, DoubleBuffer a9) { }

    @Overwrite(remap = false)
    public static void glMap2f(int a0, float a1, float a2, int a3, int a4, float a5, float a6, int a7, int a8, FloatBuffer a9) { }

    @Overwrite(remap = false)
    public static void glMapGrid1d(int a0, double a1, double a2) { }

    @Overwrite(remap = false)
    public static void glMapGrid1f(int a0, float a1, float a2) { }

    @Overwrite(remap = false)
    public static void glMapGrid2d(int a0, double a1, double a2, int a3, double a4, double a5) { }

    @Overwrite(remap = false)
    public static void glMapGrid2f(int a0, float a1, float a2, int a3, float a4, float a5) { }

    @Overwrite(remap = false)
    public static void glEvalCoord1d(double a0) { }

    @Overwrite(remap = false)
    public static void glEvalCoord1f(float a0) { }

    @Overwrite(remap = false)
    public static void glEvalCoord2d(double a0, double a1) { }

    @Overwrite(remap = false)
    public static void glEvalCoord2f(float a0, float a1) { }

    @Overwrite(remap = false)
    public static void glEvalMesh1(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glEvalMesh2(int a0, int a1, int a2, int a3, int a4) { }

    @Overwrite(remap = false)
    public static void glEvalPoint1(int a0) { }

    @Overwrite(remap = false)
    public static void glEvalPoint2(int a0, int a1) { }

    // --- feedback / selection / name stack ---

    @Overwrite(remap = false)
    public static void glFeedbackBuffer(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glSelectBuffer(IntBuffer a0) { }

    @Overwrite(remap = false)
    public static int glRenderMode(int a0) {
        return 7168;
    }

    @Overwrite(remap = false)
    public static void glInitNames() { }

    @Overwrite(remap = false)
    public static void glPushName(int a0) { }

    @Overwrite(remap = false)
    public static void glPopName() { }

    @Overwrite(remap = false)
    public static void glLoadName(int a0) { }

    @Overwrite(remap = false)
    public static void glPassThrough(float a0) { }

    // --- pixel transfer / raster blits ---

    @Overwrite(remap = false)
    public static void glBitmap(int a0, int a1, float a2, float a3, float a4, float a5, long a6) { }

    @Overwrite(remap = false)
    public static void glBitmap(int a0, int a1, float a2, float a3, float a4, float a5, ByteBuffer a6) { }

    @Overwrite(remap = false)
    public static void glDrawPixels(int a0, int a1, int a2, int a3, long a4) { }

    @Overwrite(remap = false)
    public static void glDrawPixels(int a0, int a1, int a2, int a3, ByteBuffer a4) { }

    @Overwrite(remap = false)
    public static void glDrawPixels(int a0, int a1, int a2, int a3, IntBuffer a4) { }

    @Overwrite(remap = false)
    public static void glDrawPixels(int a0, int a1, int a2, int a3, ShortBuffer a4) { }

    @Overwrite(remap = false)
    public static void glPixelTransferf(int a0, float a1) { }

    @Overwrite(remap = false)
    public static void glPixelTransferi(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glPixelZoom(float a0, float a1) { }

    @Overwrite(remap = false)
    public static void glPixelMap(int a0, FloatBuffer a1) { }

    @Overwrite(remap = false)
    public static void glPixelMapfv(int a0, int a1, long a2) { }

    @Overwrite(remap = false)
    public static void glPixelMapuiv(int a0, int a1, long a2) { }

    @Overwrite(remap = false)
    public static void glPixelMapusv(int a0, int a1, long a2) { }

    @Overwrite(remap = false)
    public static void glPixelMapu(int a0, IntBuffer a1) { }

    @Overwrite(remap = false)
    public static void glPixelMapu(int a0, ShortBuffer a1) { }

    // --- raster position / stipple / edge flag / 1-D textures ---

    @Overwrite(remap = false)
    public static void glRasterPos2d(double a0, double a1) { }

    @Overwrite(remap = false)
    public static void glRasterPos2f(float a0, float a1) { }

    @Overwrite(remap = false)
    public static void glRasterPos2i(int a0, int a1) { }

    @Overwrite(remap = false)
    public static void glRasterPos3d(double a0, double a1, double a2) { }

    @Overwrite(remap = false)
    public static void glRasterPos3f(float a0, float a1, float a2) { }

    @Overwrite(remap = false)
    public static void glRasterPos3i(int a0, int a1, int a2) { }

    @Overwrite(remap = false)
    public static void glRasterPos4d(double a0, double a1, double a2, double a3) { }

    @Overwrite(remap = false)
    public static void glRasterPos4f(float a0, float a1, float a2, float a3) { }

    @Overwrite(remap = false)
    public static void glRasterPos4i(int a0, int a1, int a2, int a3) { }

    @Overwrite(remap = false)
    public static void glLineStipple(int a0, short a1) { }

    @Overwrite(remap = false)
    public static void glPolygonStipple(long a0) { }

    @Overwrite(remap = false)
    public static void glPolygonStipple(ByteBuffer a0) { }

    @Overwrite(remap = false)
    public static void glEdgeFlag(boolean a0) { }

    @Overwrite(remap = false)
    public static void glEdgeFlagPointer(int a0, long a1) { }

    @Overwrite(remap = false)
    public static void glEdgeFlagPointer(int a0, ByteBuffer a1) { }

    @Overwrite(remap = false)
    public static void glCopyTexImage1D(int a0, int a1, int a2, int a3, int a4, int a5, int a6) { }

    @Overwrite(remap = false)
    public static void glCopyTexSubImage1D(int a0, int a1, int a2, int a3, int a4, int a5) { }
}
