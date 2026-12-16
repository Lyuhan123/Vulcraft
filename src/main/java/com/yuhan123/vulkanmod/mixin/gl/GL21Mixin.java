package com.yuhan123.vulkanmod.mixin.gl;

import org.lwjgl.opengl.GL21;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.FloatBuffer;

/**
 * GL 2.1 added only the non-square matrix uniform setters. Same stubs as
 * {@link GL20Mixin}: nothing consumes them, but leaving them unhandled makes a
 * mod call native LWJGL, which aborts the JVM.
 */
@Mixin(GL21.class)
public class GL21Mixin {

    @Overwrite(remap = false)
    public static void glUniformMatrix2x3(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix2x4(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix3x2(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix3x4(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix4x2(int a0, boolean a1, FloatBuffer a2) { }

    @Overwrite(remap = false)
    public static void glUniformMatrix4x3(int a0, boolean a1, FloatBuffer a2) { }
}
