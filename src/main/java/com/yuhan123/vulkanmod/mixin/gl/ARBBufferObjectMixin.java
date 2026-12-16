package com.yuhan123.vulkanmod.mixin.gl;

import com.yuhan123.vulkanmod.gl.VkGlBuffer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.ARBBufferObject;
import org.lwjgl.system.NativeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * ARB_vertex_buffer_object entry points (the ARB spelling, no GL15 suffix).
 * 1.12.2's OpenGlHelper dispatches here when the ARB flag is set, and
 * ReplayMod uses these directly (glGenBuffersARB/glBufferDataARB/
 * glMapBufferARB/glUnmapBufferARB...). All of them previously fell through
 * to the native LWJGL binding, which has no context under Vulkan and aborts
 * the JVM - so every entry point of the family is wired, not only the ones
 * the scan corpus happened to reference.
 */
@Mixin(ARBBufferObject.class)
public class ARBBufferObjectMixin {

    @Overwrite(remap = false)
    public static int glGenBuffersARB() {
        return VkGlBuffer.glGenBuffers();
    }

    @Overwrite(remap = false)
    public static void glGenBuffersARB(@Nullable IntBuffer buffers) {
        if (buffers == null)
            return;

        for (int i = buffers.position(); i < buffers.limit(); i++) {
            buffers.put(i, VkGlBuffer.glGenBuffers());
        }
    }

    @Overwrite(remap = false)
    public static void glBindBufferARB(@NativeType("GLenum") int target, @NativeType("GLuint") int buffer) {
        VkGlBuffer.glBindBuffer(target, buffer);
    }

    @Overwrite(remap = false)
    public static void glBufferDataARB(@NativeType("GLenum") int target, @Nullable ByteBuffer data, @NativeType("GLenum") int usage) {
        VkGlBuffer.glBufferData(target, data, usage);
    }

    @Overwrite(remap = false)
    public static void glBufferDataARB(@NativeType("GLenum") int target, @NativeType("GLsizeiptr") long size, @NativeType("GLenum") int usage) {
        VkGlBuffer.glBufferData(target, size, usage);
    }

    @Overwrite(remap = false)
    public static void glDeleteBuffersARB(@NativeType("GLuint") int buffer) {
        VkGlBuffer.glDeleteBuffers(buffer);
    }

    @Overwrite(remap = false)
    public static void glDeleteBuffersARB(@Nullable IntBuffer buffers) {
        VkGlBuffer.glDeleteBuffers(buffers);
    }

    @Overwrite(remap = false)
    public static ByteBuffer glMapBufferARB(@NativeType("GLenum") int target, @NativeType("GLenum") int access, @Nullable ByteBuffer old_buffer) {
        return VkGlBuffer.glMapBuffer(target, access);
    }

    @Overwrite(remap = false)
    public static ByteBuffer glMapBufferARB(@NativeType("GLenum") int target, @NativeType("GLenum") int access, @NativeType("GLsizeiptr") long length, @Nullable ByteBuffer old_buffer) {
        return VkGlBuffer.glMapBuffer(target, access);
    }

    @Overwrite(remap = false)
    public static boolean glUnmapBufferARB(@NativeType("GLenum") int target) {
        return VkGlBuffer.glUnmapBuffer(target);
    }

    @Overwrite(remap = false)
    public static int glGetBufferParameteriARB(@NativeType("GLenum") int target, @NativeType("GLenum") int pname) {
        return VkGlBuffer.glGetBufferParameteri(target, pname);
    }

    @Overwrite(remap = false)
    public static void glGetBufferSubDataARB(@NativeType("GLenum") int target, @NativeType("GLintptr") long offset, @Nullable ByteBuffer data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }
}
