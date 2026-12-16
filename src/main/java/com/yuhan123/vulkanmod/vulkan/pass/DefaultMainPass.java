package com.yuhan123.vulkanmod.vulkan.pass;

import net.minecraft.client.Minecraft;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.framebuffer.Framebuffer;
import com.yuhan123.vulkanmod.vulkan.framebuffer.RenderPass;
import com.yuhan123.vulkanmod.vulkan.framebuffer.SwapChain;
import com.yuhan123.vulkanmod.vulkan.texture.VTextureSelector;
import com.yuhan123.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkViewport;

import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK10.*;

public class DefaultMainPass implements MainPass {

    public static DefaultMainPass create() {
        return new DefaultMainPass();
    }

//    private RenderTarget mainTarget;
    private final Framebuffer mainFramebuffer;

    private RenderPass mainRenderPass;
    private RenderPass auxRenderPass;

    private VkGlTexture[] colorAttachmentTextures;

    DefaultMainPass() {
//        this.mainTarget = Minecraft.getMinecraft().getMainRenderTarget();
        this.mainFramebuffer = Renderer.getInstance().getSwapChain();

        createRenderPasses();
        createSwapChainTextures();
    }

    private void createRenderPasses() {
        RenderPass.Builder builder = RenderPass.builder(this.mainFramebuffer);
        builder.getColorAttachmentInfo().setFinalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        builder.getColorAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_DONT_CARE, VK_ATTACHMENT_STORE_OP_STORE);
        // Depth MUST be cleared, not DONT_CARE.
        //
        // DONT_CARE means "the previous contents do not matter, do not load them",
        // which leaves the depth buffer holding whatever the driver last left in
        // that memory - for a freshly acquired swapchain image, undefined. Vanilla
        // GL relies on EntityRenderer clearing depth once per frame and the terrain
        // then writing real depth; every later pass (entities, particles, block
        // entities, the hand) depth-tests against it. With DONT_CARE those later
        // passes test against garbage, so fragments that should be hidden behind
        // terrain pass the test - entities show through solid blocks.
        //
        // CLEAR is also the cheaper of the two correct options: it folds into the
        // render pass itself (free on tiled GPUs, one fast depth clear elsewhere)
        // and uses the clearValues already supplied in beginRenderPass. Switching
        // to LOAD would instead require a separate vkCmdClearAttachments and would
        // preserve stale depth from the previous frame.
        builder.getDepthAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_STORE);

        this.mainRenderPass = builder.build();

        // Create an auxiliary RenderPass needed in case of main target rebinding
        builder = RenderPass.builder(this.mainFramebuffer);
        builder.getColorAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
        builder.getDepthAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
        builder.getColorAttachmentInfo().setFinalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);

        this.auxRenderPass = builder.build();
    }

    @Override
    public void begin(VkCommandBuffer commandBuffer, MemoryStack stack) {
        SwapChain framebuffer = Renderer.getInstance().getSwapChain();

        VulkanImage colorAttachment = framebuffer.getColorAttachment();
        colorAttachment.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);

        framebuffer.beginRenderPass(commandBuffer, this.mainRenderPass, stack);

        VkViewport.Buffer pViewport = framebuffer.viewport(stack);
        vkCmdSetViewport(commandBuffer, 0, pViewport);

        VkRect2D.Buffer pScissor = framebuffer.scissor(stack);
        vkCmdSetScissor(commandBuffer, 0, pScissor);
    }

    @Override
    public void end(VkCommandBuffer commandBuffer) {
        Renderer.getInstance().endRenderPass(commandBuffer);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            SwapChain framebuffer = Renderer.getInstance().getSwapChain();
            framebuffer.getColorAttachment().transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
        }

        int result = vkEndCommandBuffer(commandBuffer);
        if (result != VK_SUCCESS) {
            throw new RuntimeException("Failed to record command buffer:" + result);
        }
    }

    @Override
    public void cleanUp() {
        this.mainRenderPass.cleanUp();
        this.auxRenderPass.cleanUp();
    }

    @Override
    public void onResize() {
        this.createSwapChainTextures();
    }

    public void rebindMainTarget() {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        // Do not rebind if the framebuffer is already bound
        RenderPass boundRenderPass = Renderer.getInstance().getBoundRenderPass();
        if (boundRenderPass == this.mainRenderPass || boundRenderPass == this.auxRenderPass)
            return;

        Renderer.getInstance().endRenderPass(commandBuffer);

        // Experiment B: mark the boundary between the offscreen pass we just
        // closed and the main swapchain pass (aux) we are about to resume. The
        // segment that follows is main-pass GPU work.
        Renderer.getInstance().writeGpuTimestamp(commandBuffer, Renderer.GPU_TS_MAIN);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            swapChain.beginRenderPass(commandBuffer, this.auxRenderPass, stack);
        }

    }

    @Override
    public void bindAsTexture() {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        // Check if render pass is using the framebuffer
        RenderPass boundRenderPass = Renderer.getInstance().getBoundRenderPass();
        if (boundRenderPass == this.mainRenderPass || boundRenderPass == this.auxRenderPass)
            Renderer.getInstance().endRenderPass(commandBuffer);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            swapChain.getColorAttachment().transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        }

        VTextureSelector.bindTexture(swapChain.getColorAttachment());
    }

    @Override
    public VkGlTexture getColorAttachment() {
        return this.colorAttachmentTextures[Renderer.getCurrentImage()];
    }

    private void createSwapChainTextures() {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        var swapChainImages = swapChain.getImages();
        int imageCount = swapChainImages.size();
        this.colorAttachmentTextures = new VkGlTexture[imageCount];

        for (int i = 0; i < swapChainImages.size(); i++) {
            int id = VkGlTexture.genTextureId();
            VkGlTexture glTexture = VkGlTexture.getTexture(id);
            VkGlTexture.bindIdToImage(id, swapChainImages.get(i));
            this.colorAttachmentTextures[i] = glTexture;
        }
    }

}
