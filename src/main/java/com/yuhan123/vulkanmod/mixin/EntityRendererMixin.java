package com.yuhan123.vulkanmod.mixin;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.gl.MatrixState;
import com.yuhan123.vulkanmod.vulkan.VRenderSystem;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cloud-pass support.
 *
 * <p>Two independent things live here.
 *
 * <p><b>The cloud projection.</b> {@code renderCloudsCheck} builds its own
 * frustum with {@code Project.gluPerspective(fov, aspect, 0.05, farPlane * 4)}
 * and then restores the world frustum with a second call. Both are redirected to
 * {@link MatrixState#perspective} so the pass gets a real projection matrix on
 * the stack regardless of how {@code gluPerspective} itself is wired up. (This
 * is correct and necessary, but it is NOT what makes the clouds world-fixed -
 * see the texture-matrix note in {@link MatrixState#resetTextureMatrix()}.)
 *
 * <p><b>The lightmap guard.</b> Now that the GL_TEXTURE matrix is published to
 * the shaders for the cloud layer, the transform {@code enableLightmap} leaves
 * on the shared texture stack has to be cleared once the lightmap is done, or it
 * corrupts the next unit-0 draw's UVs.
 */
@Mixin(EntityRenderer.class)
public class EntityRendererMixin {

    /**
     * NOCLOUD=1 - skip the cloud pass entirely.
     *
     * <p>Debug switch for the "GUI opens corrupted after a world frame" bug. The
     * cloud layer is the only thing in 1.12.2 that is baked into an OpenGL
     * display list and it also sets its own projection and texture matrix, so it
     * is the prime suspect for leaving state that later GUI draws inherit.
     * Bisecting it out is cheaper than another capture.
     */
    @org.spongepowered.asm.mixin.Unique
    private static final boolean NOCLOUD =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("NOCLOUD", false);

    @Inject(method = "renderCloudsCheck", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$skipClouds(CallbackInfo ci) {
        if (NOCLOUD) {
            ci.cancel();
        }
    }

    /**
     * The cloud pass's own projection. {@code farPlaneDistance * 4} keeps the
     * cloud plane (drawn at a fixed height relative to the camera) inside the
     * frustum regardless of the render distance.
     */
    @Redirect(method = "renderCloudsCheck",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V", ordinal = 0, remap = false))
    private static void vulkanmod$cloudPerspective(float fovy, float aspect, float zNear, float zFar) {
        MatrixState.perspective(fovy, aspect, zNear, zFar);
        // Everything submitted from here until the second gluPerspective is cloud
        // geometry, and vanilla fogs it. See VRenderSystem.fogEnabled.
        VRenderSystem.fogEnabled = true;
    }

    /**
     * The projection vanilla restores right after the cloud pass
     * ({@code farPlaneDistance * SQRT_2}). Redirecting only the first call would
     * leave the world drawing under the cloud frustum.
     */
    @Redirect(method = "renderCloudsCheck",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V", ordinal = 1, remap = false))
    private static void vulkanmod$restoreWorldPerspective(float fovy, float aspect, float zNear, float zFar) {
        MatrixState.perspective(fovy, aspect, zNear, zFar);
        // Cloud pass is over. Clear the flag, or the HUD - which shares these
        // pipelines - would be fogged as well.
        VRenderSystem.fogEnabled = false;
    }

    /**
     * Clears the shared TEXTURE matrix once the lightmap is done with it.
     *
     * <p>{@code enableLightmap} pushes {@code scale(1/256) + translate(8)} into
     * the texture matrix (in GL that is unit 1's private copy; here there is a
     * single shared stack). Now that the matrix is published to the shaders for
     * the cloud layer, leaving the lightmap transform in place would corrupt the
     * next unit-0 draw's UVs. Our shaders compute lightmap coordinates
     * arithmetically, never through this matrix, so an identity reset is safe.
     */
    @Inject(method = "disableLightmap", at = @At("HEAD"))
    private void vulkanmod$resetTextureAfterLightmap(CallbackInfo ci) {
        MatrixState.resetTextureMatrix();
        // Vanilla's lightmap unit is now OFF: everything drawn from here on is
        // unlit in vanilla, so the shaders must stop consuming the world
        // coordinate. See VRenderSystem.lightmapEnabled.
        VRenderSystem.lightmapEnabled = false;
    }

    /**
     * Clears the shared TEXTURE matrix the instant the lightmap transform is
     * installed, so it never leaks into the unit-0 draws that happen WHILE the
     * lightmap is still enabled.
     *
     * <p>This is what the ender-crystal healing beam needs. {@code
     * RenderDragon.renderCrystalBeams} runs from {@code doRender} -> {@code
     * super.doRender} while the lightmap is enabled, and it draws with {@code
     * position_tex_color}, which multiplies its UVs by this matrix. With the
     * lightmap transform present, {@code UV' = (u/256 + 8, V/256 + 8) ~ (8, 8)}
     * collapses the entire beam onto the texture's opaque corner pixel, so the
     * beam renders as a solid white line that {@code enableBlend} cannot fix
     * (the sampled alpha is 255). Resetting to identity here - before any entity
     * draw - restores the beam's true UVs.
     *
     * <p>Our shaders derive lightmap coordinates arithmetically and never
     * consume this matrix, so resetting it right after {@code enableLightmap}
     * applies the GL-equivalent transform is safe. Forge's cloud renderer
     * installs its own texture matrix during the cloud pass (which runs after
     * {@code disableLightmap}), so this does not affect cloud rendering.
     */
    @Inject(method = "enableLightmap", at = @At("RETURN"))
    private void vulkanmod$resetTextureBeforeLightmap(CallbackInfo ci) {
        MatrixState.resetTextureMatrix();
        VRenderSystem.lightmapEnabled = true;
    }

    /**
     * Clears the shared TEXTURE matrix before the HUD/GUI overlay is drawn.
     *
     * <p>Forge's cloud pass translates the TEXTURE matrix every frame to make
     * the layer world-fixed, and it runs <em>after</em> {@code disableLightmap},
     * so nothing clears it again before the overlay. The GUI shares the
     * {@code position_tex}/{@code position_tex_color} pipelines, which sample
     * with UV' = TextureMat * UV, so a leftover cloud translation shifts every
     * GUI UV out of its sprite: panels sample the transparent border of their
     * texture (they look see-through) and item slots sample a stretched column of
     * the block atlas (vertical stripes). The main menu never hits this because
     * no cloud pass precedes it, which is why the first screen opens fine and any
     * screen opened after the world does not.
     */
    @Inject(method = "setupOverlayRendering", at = @At("HEAD"))
    private void vulkanmod$resetTextureBeforeOverlay(CallbackInfo ci) {
        MatrixState.resetTextureMatrix();
        VRenderSystem.fogEnabled = false;

        // The overlay shares position_tex / item with the world, and both
        // fragment shaders multiply the sampled texel by the lightmap at
        // (LightmapCoord + 8) / 256. The coordinate left behind by the last
        // entity of the world pass is a real world coordinate - it can be dark
        // (night, rain, a cave) - so GUI panels, slot backgrounds and the
        // darkening backdrop all come out tinted by whatever the player was
        // standing in. Force the full-bright corner: the overlay is unlit by
        // definition and must not depend on the world's lighting.
        VRenderSystem.setLightmapCoord(240.0f, 240.0f);


    }

    /**
     * The world pass is always the lit case.
     *
     * <p>Explicit, because vanilla never calls {@code enableLightmap()} before the
     * entity pass - the unit is simply still on from the previous frame. Without
     * this the flag would still be {@code false} from the GUI at the end of the
     * last frame and every entity, arrow and dropped item would render full-bright.
     */
    @Inject(method = "renderWorldPass", at = @At("HEAD"))
    private void vulkanmod$worldPassLightsOn(CallbackInfo ci) {
        VRenderSystem.lightmapEnabled = true;
    }


    /**
     * Everything after the world pass is GUI/HUD, which vanilla draws unlit.
     *
     * <p>Guaranteed here rather than relying on the last {@code
     * disableLightmap()} inside the pass, so a version/config that skips the
     * particle, hand or rain sections cannot leak a lit state into the HUD.
     */
    @Inject(method = "renderWorldPass", at = @At("RETURN"))
    private void vulkanmod$worldPassLightsOff(CallbackInfo ci) {
        VRenderSystem.lightmapEnabled = false;
    }

    // ---- residual-time probes (PHASEPROF=1 only) ----------------------------

    @org.spongepowered.asm.mixin.Unique private static long vulcraft$cloudT0;
    @org.spongepowered.asm.mixin.Unique private static long vulcraft$rainT0;

    /**
     * The cloud pass. Forge 1.12.2 bakes the cloud mesh into an OpenGL display
     * list, so under this renderer it is a display-list replay with its own
     * projection and texture matrix - neither TERRAIN nor ENTITIES sees it.
     */
    @Inject(method = "renderCloudsCheck", at = @At("HEAD"))
    private void vulcraft$cloudStart(CallbackInfo ci) {
        vulcraft$cloudT0 = com.yuhan123.vulkanmod.render.util.PhaseProfiler.start(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.CLOUDS);
    }

    @Inject(method = "renderCloudsCheck", at = @At("RETURN"))
    private void vulcraft$cloudEnd(CallbackInfo ci) {
        com.yuhan123.vulkanmod.render.util.PhaseProfiler.stop(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.CLOUDS, vulcraft$cloudT0);
    }

    /** Rain/snow: one tessellated quad per visible column, every frame. */
    @Inject(method = "renderRainSnow", at = @At("HEAD"))
    private void vulcraft$rainStart(CallbackInfo ci) {
        vulcraft$rainT0 = com.yuhan123.vulkanmod.render.util.PhaseProfiler.start(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.WEATHER);
    }

    @Inject(method = "renderRainSnow", at = @At("RETURN"))
    private void vulcraft$rainEnd(CallbackInfo ci) {
        com.yuhan123.vulkanmod.render.util.PhaseProfiler.stop(
                com.yuhan123.vulkanmod.render.util.PhaseProfiler.WEATHER, vulcraft$rainT0);
    }
}
