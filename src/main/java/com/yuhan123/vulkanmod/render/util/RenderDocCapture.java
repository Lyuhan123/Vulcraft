package com.yuhan123.vulkanmod.render.util;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.Vulkan;
import org.lwjgl.glfw.GLFWNativeWin32;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * Thin wrapper over RenderDoc's in-application API, used to grab a frame while
 * the GUI is on screen.
 *
 * <p>Two hard-won details:
 *
 * <ul>
 *   <li>The end of the capture has to be issued at a <b>frame boundary</b>, not
 *   from a game tick. Ending a few ticks later landed in the middle of the GUI
 *   pass, and RenderDoc then saved that truncated frame - exporting it showed
 *   the world with the overlay cut off, which silently wasted an analysis
 *   round.</li>
 *   <li>{@code TriggerCapture} resolves and is callable but never starts a
 *   capture on this app, so {@code StartFrameCapture/EndFrameCapture} is the
 *   path actually used.</li>
 * </ul>
 */
public final class RenderDocCapture {

    private static boolean resolved;
    private static MethodHandle start, end, isCapturing;
    private static long window;
    private static int framesUntilEnd = -1;

    private RenderDocCapture() {
    }

    /** Requests a capture of the frame that is about to be recorded. */
    public static void trigger(String where) {
        try {
            if (!resolved) {
                resolve();
            }
            if (start == null) {
                return;
            }

            window = GLFWNativeWin32.glfwGetWin32Window(Vulkan.window);
            final MemorySegment windowSeg = window == 0L
                    ? MemorySegment.NULL : MemorySegment.ofAddress(window);

            // Match on the window: the process also owns a hidden GL context, so
            // RenderDoc has a GL and a Vulkan capturer and (NULL, NULL) is
            // ambiguous - it picks the GL one and writes an empty 1.3 KB capture.
            start.invoke(MemorySegment.NULL, windowSeg);
            // Span a few whole frames: the capture has to contain at least one
            // complete frame, and ending on a boundary keeps it intact.
            framesUntilEnd = 3;
            VulkanMod.LOGGER.info("[RDC] capture started at {} (capturing={})", where,
                    isCapturing == null ? -1 : (int) isCapturing.invoke());
        } catch (Throwable t) {
            VulkanMod.LOGGER.warn("[RDC] capture start failed", t);
        }
    }

    /**
     * Closes a pending capture. Called at the top of a frame, i.e. right after the
     * previous frame was presented, so the saved frame is complete.
     */
    public static void endIfPending() {
        if (framesUntilEnd < 0) {
            return;
        }
        if (--framesUntilEnd > 0) {
            return;
        }
        framesUntilEnd = -1;
        try {
            final int capturing = isCapturing == null ? -1 : (int) isCapturing.invoke();
            end.invoke(MemorySegment.NULL,
                    window == 0L ? MemorySegment.NULL : MemorySegment.ofAddress(window));
            VulkanMod.LOGGER.info("[RDC] capture ended at frame boundary (wasCapturing={})", capturing);
        } catch (Throwable t) {
            VulkanMod.LOGGER.warn("[RDC] capture end failed", t);
        }
    }

    private static void resolve() {
        resolved = true;
        try {
            final Linker linker = Linker.nativeLinker();
            final SymbolLookup lib = SymbolLookup.libraryLookup("renderdoc.dll", Arena.global());
            final MemorySegment getApiFn = lib.find("RENDERDOC_GetAPI").orElse(null);
            if (getApiFn == null) {
                VulkanMod.LOGGER.warn("[RDC] renderdoc.dll not loaded (start the game with "
                        + "renderdoccmd capture / inject)");
                return;
            }

            final MethodHandle getApi = linker.downcallHandle(getApiFn,
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,
                            ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            final MemorySegment out = Arena.global().allocate(ValueLayout.ADDRESS);
            final int ok = (int) getApi.invoke(10500 /* eRENDERDOC_API_Version_1_5_0 */, out);
            final MemorySegment api = out.get(ValueLayout.ADDRESS, 0L);
            if (ok != 1 || api.address() == 0L) {
                VulkanMod.LOGGER.warn("[RDC] RENDERDOC_GetAPI(1.5.0) refused (ok={})", ok);
                return;
            }

            final MemorySegment table = api.reinterpret(23 * 8L);
            final MethodHandle setPath = entry(table, 11,
                    FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
            start = entry(table, 19, FunctionDescriptor.ofVoid(
                    ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            isCapturing = entry(table, 20, FunctionDescriptor.of(ValueLayout.JAVA_INT));
            end = entry(table, 21, FunctionDescriptor.ofVoid(
                    ValueLayout.ADDRESS, ValueLayout.ADDRESS));

            if (setPath != null) {
                setPath.invoke(Arena.global()
                        .allocateFrom("C:/Users/XOS/github/run/client/rdc/github_vc"));
            }
            VulkanMod.LOGGER.info("[RDC] API ready (start={} end={})", start != null, end != null);
        } catch (Throwable t) {
            VulkanMod.LOGGER.warn("[RDC] API lookup failed", t);
        }
    }

    private static MethodHandle entry(MemorySegment table, int index, FunctionDescriptor desc) {
        final MemorySegment fn = table.get(ValueLayout.ADDRESS, index * 8L);
        return fn.address() == 0L ? null : Linker.nativeLinker().downcallHandle(fn, desc);
    }
}
