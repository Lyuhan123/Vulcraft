package com.yuhan123.vulkanmod.mixin.gui;

import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.VRenderSystem;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives the GUI a clean depth buffer immediately before it is drawn.
 *
 * <p>The GUI is an ortho overlay: its quads carry a constant depth (~0.545 for the
 * usual ortho(1000, 3000) + translate(0, 0, -2000)). Vanilla can ignore that
 * because the depth buffer is guaranteed clean when the overlay runs. Here the
 * depth buffer still holds the world, so panel backgrounds are depth-rejected and
 * the world shows through - only the parts drawn with depth testing disabled
 * (item icons, tooltips, text) survive. Measured, in this order:
 *
 * <ul>
 *   <li>vertices, indices, stride, per-draw MVP, sampled image and shader output
 *       are all correct for the failing draws (read back from the mapped vertex
 *       buffer and from a RenderDoc capture);</li>
 *   <li>forcing the two overlay pipelines to skip the depth test makes the GUI
 *       render correctly, which isolates the fault to the depth buffer;</li>
 *   <li>clearing to 0 instead of 1 makes the whole GUI vanish, which proves a
 *       clear issued here takes effect (and that it is the test rejecting the
 *       fragments, not the shader discarding them).</li>
 * </ul>
 *
 * <p>The clear has to happen here rather than in
 * {@code EntityRenderer.setupOverlayRendering}: that method runs before the world
 * pass (it only publishes the overlay matrices), so clearing there wipes the depth
 * the world is about to use and both the world and the GUI disappear.
 */
@Mixin(GuiScreen.class)
public class GuiScreenMixin {

    @Inject(method = "drawScreen", at = @At("HEAD"))
    private void vulcraft$cleanDepthForOverlay(int mouseX, int mouseY, float partialTicks,
                                               CallbackInfo ci) {
        VRenderSystem.clearDepth(1.0);
        Renderer.clearAttachments(GL11.GL_DEPTH_BUFFER_BIT);
    }
}
