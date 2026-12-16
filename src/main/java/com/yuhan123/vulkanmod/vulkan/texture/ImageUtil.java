package com.yuhan123.vulkanmod.vulkan.texture;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.gl.VkGlTexture;
import com.yuhan123.vulkanmod.render.texture.ImageUploadHelper;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.device.DeviceManager;
import com.yuhan123.vulkanmod.vulkan.framebuffer.Framebuffer;
import com.yuhan123.vulkanmod.vulkan.framebuffer.RenderPass;
import com.yuhan123.vulkanmod.vulkan.framebuffer.SwapChain;
import com.yuhan123.vulkanmod.vulkan.memory.MemoryManager;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.Buffer;
import com.yuhan123.vulkanmod.vulkan.queue.CommandPool;
import com.yuhan123.vulkanmod.vulkan.util.VUtil;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.LongBuffer;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

public abstract class ImageUtil {

    /**
     * Regions packed into one {@code vkCmdCopyBufferToImage}. The merged atlas
     * batch can carry thousands during the initial load, and an unbounded region
     * count means an equally large native struct array per call; capping keeps
     * both the allocation and the driver's call size bounded.
     */
    private static final int MAX_REGIONS_PER_COPY = 512;

    public static void copyBufferToImageCmd(MemoryStack stack, VkCommandBuffer commandBuffer, long buffer, long image,
                                            int mipLevel, int width, int height, int xOffset, int yOffset,
                                            int bufferOffset, int bufferRowLenght, int bufferImageHeight) {
        // Split (pass 11): `cpMs` read ~6.9 us per call for a 315-byte upload,
        // which is far too much for the copy. These two halves have opposite
        // fixes - struct churn is fixable by reusing the struct, a slow driver
        // entry point is not - so they are separated before anything is rewritten.
        final long __setup = com.yuhan123.vulkanmod.render.util.FrameProfiler.texStart();

        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.bufferOffset(bufferOffset);
        region.bufferRowLength(bufferRowLenght);
        region.bufferImageHeight(bufferImageHeight);
        region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
        region.imageSubresource().mipLevel(mipLevel);
        region.imageSubresource().baseArrayLayer(0);
        region.imageSubresource().layerCount(1);
        region.imageOffset().set(xOffset, yOffset, 0);
        region.imageExtent(VkExtent3D.calloc(stack).set(width, height, 1));

        com.yuhan123.vulkanmod.render.util.FrameProfiler.addTexStage(
                __setup, com.yuhan123.vulkanmod.render.util.FrameProfiler.TEX_CP_SETUP);

        final long __cmd = com.yuhan123.vulkanmod.render.util.FrameProfiler.texStart();
        vkCmdCopyBufferToImage(commandBuffer, buffer, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
        com.yuhan123.vulkanmod.render.util.FrameProfiler.onCopyCmd();
        com.yuhan123.vulkanmod.render.util.FrameProfiler.addTexStage(
                __cmd, com.yuhan123.vulkanmod.render.util.FrameProfiler.TEX_CP_CMD);
    }

    /**
     * Multi-region merge of the atlas sub-uploads: TRIED AND REVERTED, do not
     * re-enable without solving the staging lifetime first.
     *
     * <p>Deferring the copies to the end of the upload batch is not safe here:
     * the staging buffer's regions were sized for a batch that recorded each
     * copy immediately, so queueing them made the staging buffer grow mid-batch
     * and invalidate the offsets the earlier regions referenced. Measured with
     * it on: texUp went 0.392 -> 4.960 ms/frame, cpSetup 0.020 -> 8.354 ms
     * (a heap struct allocation per call), plus a 487 ms single-upload stall.
     * Left here only as a record; {@code ImageUploadHelper} no longer queues.
     */
    public static void copyBufferToImageCmdMulti(MemoryStack stack, VkCommandBuffer commandBuffer,
                                                 long buffer, long image, int[] regions, int regionCount) {
        final long __setup = com.yuhan123.vulkanmod.render.util.FrameProfiler.texStart();

        int done = 0;
        while (done < regionCount) {
            final int chunk = Math.min(regionCount - done, MAX_REGIONS_PER_COPY);

            try (VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(chunk);
                 VkExtent3D extent = VkExtent3D.calloc()) {
                for (int i = 0; i < chunk; ++i) {
                    final int b = (done + i) * 9;
                    VkBufferImageCopy r = region.get(i);
                    r.bufferOffset(regions[b + 1]);
                    r.bufferRowLength(regions[b + 2]);
                    r.bufferImageHeight(regions[b + 3]);
                    r.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
                    r.imageSubresource().mipLevel(regions[b]);
                    r.imageSubresource().baseArrayLayer(0);
                    r.imageSubresource().layerCount(1);
                    r.imageOffset().set(regions[b + 4], regions[b + 5], 0);
                    extent.set(regions[b + 6], regions[b + 7], 1);
                    r.imageExtent(extent);
                }

                final long __cmd = com.yuhan123.vulkanmod.render.util.FrameProfiler.texStart();
                vkCmdCopyBufferToImage(commandBuffer, buffer, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
                com.yuhan123.vulkanmod.render.util.FrameProfiler.addTexStage(
                        __cmd, com.yuhan123.vulkanmod.render.util.FrameProfiler.TEX_CP_CMD);
            }

            done += chunk;
        }

        com.yuhan123.vulkanmod.render.util.FrameProfiler.addTexStage(
                __setup, com.yuhan123.vulkanmod.render.util.FrameProfiler.TEX_CP_SETUP);
    }

    public static void downloadTexture(VulkanImage image, long ptr) {
        // Texture uploads are batched; make sure any pending copy for this
        // image has been submitted before reading it back.
        ImageUploadHelper.INSTANCE.flushUploads();

        try (MemoryStack stack = stackPush()) {
            int prevLayout = image.getCurrentLayout();
            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
            image.transitionImageLayout(stack, commandBuffer.getHandle(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            long imageSize = (long) image.width * image.height * image.formatSize;

            LongBuffer pStagingBuffer = stack.mallocLong(1);
            PointerBuffer pStagingAllocation = stack.pointers(0L);
            MemoryManager.getInstance().createBuffer(imageSize, VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                                                     VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                                                     pStagingBuffer, pStagingAllocation);

            copyImageToBufferCmd(stack, commandBuffer.getHandle(), pStagingBuffer.get(0), image.getId(), 0, image.width,
                              image.height, 0, 0, 0, 0, 0);
            image.transitionImageLayout(stack, commandBuffer.getHandle(), prevLayout);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);

            MemoryManager.MapAndCopy(pStagingAllocation.get(0),
                                     (data) -> VUtil.memcpy(data.getByteBuffer(0, (int) imageSize), ptr));

            MemoryManager.freeBuffer(pStagingBuffer.get(0), pStagingAllocation.get(0));
        }
    }

    public static void copyImageToBuffer(VulkanImage image, Buffer buffer, int mipLevel,
                                         int width, int height, int xOffset, int yOffset,
                                         int bufferOffset, int bufferRowLength, int bufferImageHeight) {
        // Texture uploads are batched; make sure any pending copy for this
        // image has been submitted before reading it back.
        ImageUploadHelper.INSTANCE.flushUploads();

        try (MemoryStack stack = stackPush()) {
            int prevLayout = image.getCurrentLayout();
            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
            image.transitionImageLayout(stack, commandBuffer.getHandle(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            copyImageToBufferCmd(stack, commandBuffer.getHandle(), buffer.getId(), image.getId(), mipLevel, width,
                                 height, xOffset, yOffset, bufferOffset, bufferRowLength, bufferImageHeight);
            image.transitionImageLayout(stack, commandBuffer.getHandle(), prevLayout);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);
        }
    }

    public static void copyImageToBufferCmd(MemoryStack stack, VkCommandBuffer commandBuffer, long buffer, long image,
                                            int mipLevel, int width, int height, int xOffset, int yOffset, int bufferOffset,
                                            int bufferRowLength, int bufferImageHeight) {
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.bufferOffset(bufferOffset);
        region.bufferRowLength(bufferRowLength);
        region.bufferImageHeight(bufferImageHeight);
        region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
        region.imageSubresource().mipLevel(mipLevel);
        region.imageSubresource().baseArrayLayer(0);
        region.imageSubresource().layerCount(1);
        region.imageOffset().set(xOffset, yOffset, 0);
        region.imageExtent().set(width, height, 1);

        vkCmdCopyImageToBuffer(commandBuffer, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, region);
    }

    public static void blitFramebuffer(VulkanImage dstImage, int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1) {
        try (MemoryStack stack = stackPush()) {

            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

            Renderer.getInstance().endRenderPass(commandBuffer);

            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            // TODO: hardcoded srcImage
            VulkanImage srcImage = Renderer.getInstance().getSwapChain().getColorAttachment();

            srcImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.srcOffsets(1, VkOffset3D.calloc(stack).set(srcImage.width, srcImage.height, 1));
            blit.srcSubresource()
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                .mipLevel(0)
                .baseArrayLayer(0)
                .layerCount(1);

            blit.dstOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.dstOffsets(1, VkOffset3D.calloc(stack).set(dstImage.width, dstImage.height, 1));
            blit.dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0)
                .layerCount(1);

            vkCmdBlitImage(commandBuffer, srcImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dstImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_LINEAR);

            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            Renderer.getInstance().getMainPass().rebindMainTarget();

        }
    }

    /** TEMP DIAGNOSTIC (remove). */
    private static int BG_DUMPED = 0;

    /** TEMP DIAGNOSTIC (remove): dump the swapchain image of the current frame. */
    public static void dumpMainTargetPng(String name) {
        try {
            SwapChain sc = Renderer.getInstance().getSwapChain();
            if (sc == null) {
                VulkanMod.LOGGER.warn("[VKPROF] main target dump skipped, no swapchain");
                return;
            }
            dumpTexturePng(sc.getColorAttachment(), name);
        } catch (Throwable t) {
            VulkanMod.LOGGER.warn("[VKPROF] main target dump failed", t);
        }
    }

    /** TEMP DIAGNOSTIC (remove): read an image back to host memory and save it as a PNG. */
    private static void dumpTexturePng(VulkanImage image, String name) {
        try {
            java.nio.ByteBuffer tmp = org.lwjgl.system.MemoryUtil.memAlloc(image.width * image.height * 4);
            downloadTexture(image, org.lwjgl.system.MemoryUtil.memAddress0(tmp));
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                    image.width, image.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < image.height; y++) {
                for (int x = 0; x < image.width; x++) {
                    int i = (y * image.width + x) * 4;
                    int r = tmp.get(i) & 0xFF, g = tmp.get(i + 1) & 0xFF, b = tmp.get(i + 2) & 0xFF;
                    img.setRGB(x, y, (r << 16) | (g << 8) | b);
                }
            }
            org.lwjgl.system.MemoryUtil.memFree(tmp);
            javax.imageio.ImageIO.write(img, "PNG", new java.io.File(name));
            VulkanMod.LOGGER.info("[VKPROF] dumped {} ({}x{}) -> {}", name, image.width, image.height,
                    new java.io.File(name).getAbsolutePath());
        } catch (Throwable t) {
            VulkanMod.LOGGER.warn("[VKPROF] texture dump failed", t);
        }
    }

    /**
     * GL {@code glCopyTexSubImage2D} for the 1.12.2 main-menu panorama skybox.
     *
     * <p>{@code GuiMainMenu.renderSkybox} unbinds the MC framebuffer, draws the
     * rotating panorama into the 256x256 viewport, then calls
     * {@code rotateAndBlurSkybox()} seven times. Each of those binds
     * {@code backgroundTexture}, pulls the 256x256 backbuffer region into it with
     * this call, and re-draws it three times to accumulate the blur. If the copy
     * never lands, {@code backgroundTexture} keeps whatever the driver last left
     * in that allocation, so the final full-screen quad shows unrelated atlas /
     * GUI content - the "unwanted materials covering the main-menu background"
     * report.
     *
     * <p>Source is the swapchain: {@code renderSkybox} calls
     * {@code unbindFramebuffer()} before drawing, so the backbuffer is the
     * swapchain image. Destination is the currently bound 2D texture.
     */
    public static void copyTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                         int x, int y, int width, int height) {
        if (target != GL11.GL_TEXTURE_2D || level != 0)
            return;
        if (!Renderer.isRecording())
            return;

        VkGlTexture dstTex = VkGlTexture.getBoundTexture();
        if (dstTex == null)
            return;
        VulkanImage dstImage = dstTex.getVulkanImage();
        if (dstImage == null)
            return;

        VulkanImage srcImage = null;
        Framebuffer boundFramebuffer = Renderer.getInstance().getBoundFramebuffer();
        if (boundFramebuffer != null)
            srcImage = boundFramebuffer.getColorAttachment();
        if (srcImage == null) {
            SwapChain swapChain = Renderer.getInstance().getSwapChain();
            if (swapChain != null) {
                if (!swapChain.hasTransferSrc())
                    return;
                srcImage = swapChain.getColorAttachment();
            }
        }
        if (srcImage == null)
            return;

        // Clamp to both images' bounds: a region larger than either attachment
        // would make the blit invalid, and the driver answer to that is a lost
        // device (a black frame), not a visible error.
        int sw = Math.min(width, srcImage.width - x);
        int sh = Math.min(height, srcImage.height - y);
        int dw = Math.min(width, dstImage.width - xoffset);
        int dh = Math.min(height, dstImage.height - yoffset);
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0)
            return;

        // GL addresses the framebuffer bottom-up, Vulkan top-down: a GL rect at y
        // of height h covers image rows [H-h-y, H-y). Same convention as
        // VkGlFramebuffer.readPixels, which is the authority for this mapping.
        int srcY = srcImage.height - sh - y;
        copyFramebufferRegionToTexture(srcImage, dstImage, x, srcY, sw, sh, xoffset, yoffset, dw, dh);
    }

    /**
     * Lower-level region blit from one image's colour attachment to another, used
     * by {@link #copyTexSubImage2D}. No flip: the panorama is drawn and the
     * texture is later sampled by a quad using the same (positive, GL-bottom-up)
     * viewport convention, so a 1:1 copy reproduces the on-screen pixels.
     */
    public static void copyFramebufferRegionToTexture(VulkanImage srcImage, VulkanImage dstImage,
                                                      int srcX, int srcY, int srcW, int srcH,
                                                      int dstX, int dstY, int dstW, int dstH) {
        MemoryStack stack = stackPush();
        boolean hadPass = false;
        try {
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

            // vkCmdBlitImage is not allowed inside a render pass, so the bound
            // pass has to be closed first. Go through Renderer.endRenderPass()
            // (it clears boundRenderPass AND boundFramebuffer plus the pending
            // pipeline bind, keeping the two in sync); the direct RenderPass call
            // is only a fallback for the case its guard refuses, because leaving
            // boundFramebuffer set while boundRenderPass is null makes the next
            // rebindMainTarget() NPE.
            Renderer renderer = Renderer.getInstance();
            if (renderer.getBoundRenderPass() != null) {
                renderer.endRenderPass(commandBuffer);
                RenderPass stillBound = renderer.getBoundRenderPass();
                if (stillBound != null) {
                    stillBound.endRenderPass(commandBuffer);
                    renderer.setBoundFramebuffer(null);
                }
                hadPass = true;
            }

            srcImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcOffsets(0, VkOffset3D.calloc(stack).set(srcX, srcY, 0));
            blit.srcOffsets(1, VkOffset3D.calloc(stack).set(srcX + srcW, srcY + srcH, 1));
            blit.srcSubresource()
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                .mipLevel(0)
                .baseArrayLayer(0)
                .layerCount(1);
            blit.dstOffsets(0, VkOffset3D.calloc(stack).set(dstX, dstY, 0));
            blit.dstOffsets(1, VkOffset3D.calloc(stack).set(dstX + dstW, dstY + dstH, 1));
            blit.dstSubresource()
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                .mipLevel(0)
                .baseArrayLayer(0)
                .layerCount(1);

            vkCmdBlitImage(commandBuffer, srcImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dstImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_NEAREST);

            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            // TEMP DIAGNOSTIC (remove): dump what the blit actually wrote, plus
            // the whole source framebuffer, at a steady-state copy.
            if (BG_DUMPED >= 0 && BG_DUMPED < 100) {
                BG_DUMPED++;
                if (BG_DUMPED == 100) {
                    dumpTexturePng(dstImage, "menu_bg_dump.png");
                    dumpTexturePng(srcImage, "menu_swap_dump.png");
                }
            }
        } finally {
            // Resume the swapchain pass so the rest of drawScreen has somewhere
            // to draw even if the blit above threw.
            if (hadPass) {
                try {
                    Renderer.getInstance().getMainPass().rebindMainTarget();
                } catch (Throwable t) {
                    VulkanMod.LOGGER.warn("[VKPROF] copyTexSubImage2D rebind failed", t);
                }
            }
            stack.close();
        }
    }

    /**
     * Builds the mip chain by successive {@code vkCmdBlitImage} halvings.
     *
     * <p><b>LAYOUT CORRECTNESS - driver-fatal on NVIDIA.</b> Each blit reads its
     * source level as {@code TRANSFER_SRC_OPTIMAL}; the final level stays
     * {@code TRANSFER_DST_OPTIMAL}. The whole-chain final transition MUST use the
     * matching per-group oldLayout, otherwise the barrier's oldLayout disagrees
     * with the level's real layout and {@code VUID-VkImageMemoryBarrier-oldLayout-01197}
     * fires. On an RTX 3080 this escalates to a driver access violation
     * (EXCEPTION_ACCESS_VIOLATION inside nvoglv64.dll) that kills the JVM at the
     * title screen. Intel Iris Xe tolerated the mismatch, which is why this was
     * previously mis-scoped as "visual-only" and the correct version was
     * reverted. Keep this correct: the NVIDIA crash depends on it.
     */
    public static void generateMipmaps(VulkanImage image) {
        // Base level must be uploaded before blitting mip levels.
        ImageUploadHelper.INSTANCE.flushUploads();

        try (MemoryStack stack = stackPush()) {

            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();

            // The chain is rebuilt on a texture that has already been uploaded,
            // so by now it has been handed back to the sampler and sits in
            // SHADER_READ_ONLY. Move it to TRANSFER_DST first - the per-level
            // barriers below all assume that as their source layout.
            image.transitionImageLayout(stack, commandBuffer.getHandle(),
                                        VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            for (int level = 1; level < image.mipLevels; level++) {

                VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack);
                barrier.sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER);
                barrier.oldLayout(VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                barrier.newLayout(VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                barrier.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
                barrier.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
                barrier.image(image.getId());
                barrier.subresourceRange().baseMipLevel(level - 1);
                barrier.subresourceRange().levelCount(1);
                barrier.subresourceRange().baseArrayLayer(0);
                barrier.subresourceRange().layerCount(VK_REMAINING_ARRAY_LAYERS);
                barrier.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
                barrier.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
                barrier.dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT);

                vkCmdPipelineBarrier(commandBuffer.getHandle(),
                                     VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                                     0, null, null, barrier);

                VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
                blit.srcOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
                blit.srcOffsets(1, VkOffset3D.calloc(stack).set(
                        image.width >> (level - 1), image.height >> (level - 1), 1));
                blit.srcSubresource()
                    .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                    .mipLevel(level - 1)
                    .baseArrayLayer(0)
                    .layerCount(1);

                blit.dstOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
                blit.dstOffsets(1, VkOffset3D.calloc(stack).set(
                        image.width >> level, image.height >> level, 1));
                blit.dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).baseArrayLayer(0)
                    .layerCount(1);

                vkCmdBlitImage(commandBuffer.getHandle(), image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               image.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_LINEAR);
            }

            // Final transition to SHADER_READ_ONLY. The blitted source levels
            // (0 .. mipLevels-2) are TRANSFER_SRC_OPTIMAL; the last level
            // (mipLevels-1) is TRANSFER_DST_OPTIMAL. Use one barrier per group
            // with the CORRECT oldLayout - a single whole-chain barrier with
            // oldLayout=TRANSFER_DST_OPTIMAL is a layout mismatch
            // (VUID-VkImageMemoryBarrier-oldLayout-01197) that crashes NVIDIA.
            if (image.mipLevels > 1) {
                VkImageMemoryBarrier.Buffer toReadSrc = VkImageMemoryBarrier.calloc(1, stack);
                toReadSrc.sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER);
                toReadSrc.oldLayout(VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                toReadSrc.newLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
                toReadSrc.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
                toReadSrc.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
                toReadSrc.image(image.getId());
                toReadSrc.subresourceRange().baseMipLevel(0);
                toReadSrc.subresourceRange().levelCount(image.mipLevels - 1);
                toReadSrc.subresourceRange().baseArrayLayer(0);
                toReadSrc.subresourceRange().layerCount(VK_REMAINING_ARRAY_LAYERS);
                toReadSrc.subresourceRange().aspectMask(image.aspect);
                toReadSrc.srcAccessMask(VK_ACCESS_TRANSFER_READ_BIT);
                toReadSrc.dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
                vkCmdPipelineBarrier(commandBuffer.getHandle(),
                                     VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                     0, null, null, toReadSrc);
            }

            // Last level: TRANSFER_DST_OPTIMAL -> SHADER_READ_ONLY_OPTIMAL.
            VkImageMemoryBarrier.Buffer toReadDst = VkImageMemoryBarrier.calloc(1, stack);
            toReadDst.sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER);
            toReadDst.oldLayout(VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            toReadDst.newLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            toReadDst.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
            toReadDst.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
            toReadDst.image(image.getId());
            toReadDst.subresourceRange().baseMipLevel(image.mipLevels - 1);
            toReadDst.subresourceRange().levelCount(1);
            toReadDst.subresourceRange().baseArrayLayer(0);
            toReadDst.subresourceRange().layerCount(VK_REMAINING_ARRAY_LAYERS);
            toReadDst.subresourceRange().aspectMask(image.aspect);
            toReadDst.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
            toReadDst.dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
            vkCmdPipelineBarrier(commandBuffer.getHandle(),
                                 VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                 0, null, null, toReadDst);

            // Update the whole-image layout tracker directly - do NOT call
            // readOnlyLayout() here: it emits a whole-chain barrier with the
            // stale TRANSFER_DST oldLayout (the very mismatch we just fixed)
            // on the renderer's command buffer.
            image.setCurrentLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);

            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);
        }
    }

    public static void copyImage(VulkanImage src, int srcLevel, int srcX, int srcY,
                                 VulkanImage dst, int dstLevel, int dstX, int dstY,
                                 int width, int height) {
        ImageUploadHelper.INSTANCE.flushUploads();

        try (MemoryStack stack = stackPush()) {

            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();

            src.transitionImageLayout(stack, commandBuffer.getHandle(),
                                       VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            dst.transitionImageLayout(stack, commandBuffer.getHandle(),
                                       VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource()
                  .aspectMask(src.aspect)
                  .mipLevel(srcLevel)
                  .baseArrayLayer(0)
                  .layerCount(1);
            region.srcOffset().set(srcX, srcY, 0);
            region.dstSubresource()
                  .aspectMask(dst.aspect)
                  .mipLevel(dstLevel)
                  .baseArrayLayer(0)
                  .layerCount(1);
            region.dstOffset().set(dstX, dstY, 0);
            region.extent().set(width, height, 1);

            vkCmdCopyImage(commandBuffer.getHandle(), src.getId(),
                           VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst.getId(),
                           VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);

            // Both images are sampled again after the copy; restore the layout
            // the sampler expects (transitionImageLayout updates the tracker).
            src.transitionImageLayout(stack, commandBuffer.getHandle(),
                                       VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            dst.transitionImageLayout(stack, commandBuffer.getHandle(),
                                       VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);

            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);
        }
    }
}
