package com.yuhan123.vulkanmod.mixin.gl;

import org.lwjgl.opengl.Drawable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * CustomLoadingScreen's splash loop has its own {@code setGL}/{@code clearGL}
 * pair (mirroring Forge's {@code SplashProgress$2}), and calls them whenever
 * FML pauses the splash. Under Vulkan the splash thread must never make a GL
 * context current - the only context is the hidden one, main-thread only, and
 * {@code makeCurrent()} would run {@code GL.createCapabilities()} on a thread
 * without a context, throwing "There is no OpenGL context current in the
 * current thread" and killing the splash thread. The splash renders through
 * Vulkan anyway (its GL11 calls are routed to the Drawer), so it never needs
 * one. Same redirects as {@code SplashProgressMixin}, different target class.
 *
 * <p>Applies only when CustomLoadingScreen is installed: the target class does
 * not exist otherwise and the mixin is simply never applied.
 */
@Mixin(targets = "alexiil.mc.mod.load.render.MainSplashRenderer")
public class MainSplashRendererMixin {

    @Redirect(
            method = "setGL",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/opengl/Drawable;makeCurrent()V"),
            remap = false)
    private static void vulcraft$skipSetGLMakeCurrent(Drawable drawable) {
    }

    /** Same reason as {@link #vulcraft$skipSetGLMakeCurrent}: nothing to release. */
    @Redirect(
            method = "clearGL",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/opengl/Drawable;releaseContext()V"),
            remap = false)
    private static void vulcraft$skipClearGLRelease(Drawable drawable) {
    }

    /**
     * Skip CLS's Mojang-logo intro frame - under Vulkan it is a flashing white
     * square.
     *
     * <p>{@code MainSplashRenderer.run()} keeps calling
     * {@code renderMojangFrame()} on <b>every</b> loop iteration while
     * {@code (now - start) < 2500 || !reachedConstruct} - i.e. for the whole
     * first phase of loading, which lasts until mod construction finishes, not
     * just 2.5 s. That method draws a 512x512 quad
     * ({@code glVertex2f(-256,-256) .. (256,256)}) with
     * {@code glColor4f(1,1,1,1)} and {@code GL_TEXTURE_2D} enabled, but the
     * texture it binds is {@code mojangLogoTex}, a
     * {@code MainSplashRenderer$DummyTexture} whose {@code bind()} and
     * {@code texCoord()} are <b>empty methods</b> - nothing is ever bound.
     *
     * <p>Under GL an enabled texture unit with no complete texture bound
     * samples as black, so the quad is invisible and nobody noticed. Under
     * Vulkan the draw still carries a sampler with no (or a default) image, and
     * it comes out as a solid <b>white</b> 512x512 block, redrawn every frame
     * for the entire first phase - the "white image flashing during loading"
     * report.
     *
     * <p>There is no logo to preserve here (the bind is a no-op by design), so
     * cancelling the frame reproduces GL's effective appearance - nothing
     * drawn - and removes the flash. The {@code run()} loop is unaffected: the
     * call simply returns and the next iteration draws the real progress frame.
     */
    @Inject(method = "renderMojangFrame", at = @At("HEAD"), cancellable = true, remap = false)
    private static void vulcraft$skipMojangFrame(CallbackInfo ci) {
        ci.cancel();
    }
}
