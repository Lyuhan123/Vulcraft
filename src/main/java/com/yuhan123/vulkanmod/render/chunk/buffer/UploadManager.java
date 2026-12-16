package com.yuhan123.vulkanmod.render.chunk.buffer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.yuhan123.vulkanmod.vulkan.Synchronization;
import com.yuhan123.vulkanmod.vulkan.Vulkan;
import com.yuhan123.vulkanmod.vulkan.device.DeviceManager;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.Buffer;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.StagingBuffer;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import com.yuhan123.vulkanmod.vulkan.queue.CommandPool;
import com.yuhan123.vulkanmod.vulkan.queue.Queue;
import com.yuhan123.vulkanmod.vulkan.queue.TransferQueue;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkMemoryBarrier;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.*;

public class UploadManager {
    public static UploadManager INSTANCE;

    public static void createInstance() {
        INSTANCE = new UploadManager();
    }

    Queue queue = DeviceManager.getTransferQueue();
    CommandPool.CommandBuffer commandBuffer;

    LongOpenHashSet dstBuffers = new LongOpenHashSet();

    /** STAGEDIAG: catch terrain uploads whose source bytes are not terrain vertices. */
    private static final boolean STAGE_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("STAGEDIAG", false);
    private static int STAGE_DIAG_COUNT;

    private static void diagTerrainSource(Buffer dst, long dstOffset, ByteBuffer src, int size, long srcOffset) {
        if (!STAGE_DIAG || STAGE_DIAG_COUNT >= 80
                || !(dst instanceof VertexBuffer) || size < 16) {
            return;
        }

        // Scan the whole upload, not just the first few vertices: the foreign
        // bytes are usually interleaved with valid chunk geometry, so a prefix
        // sample misses them. UV > 1 and a non-opaque alpha cannot come from
        // the chunk builder (CompressedVertexBuilder always writes alpha=ff).
        final int base = src.position();
        final int n = size / 16;
        int bad = 0;
        StringBuilder first = new StringBuilder();
        for (int i = 0; i < n; i++) {
            final int o = base + i * 16;
            final int u = src.getShort(o + 8) & 0xFFFF;
            final int v = src.getShort(o + 10) & 0xFFFF;
            final int a = src.get(o + 15) & 0xFF;
            if (u > 32768 || v > 32768 || a != 0xFF) {
                bad++;
                if (first.length() < 160) {
                    first.append(String.format(java.util.Locale.ROOT,
                            " i=%d uv=(%d,%d) a=%02x h=%02x%02x%02x%02x", i, u, v, a,
                            src.get(o) & 0xFF, src.get(o + 1) & 0xFF,
                            src.get(o + 2) & 0xFF, src.get(o + 3) & 0xFF));
                }
            }
        }
        if (bad > 0) {
            STAGE_DIAG_COUNT++;
        }
    }

    public void submitUploads() {
        if (this.commandBuffer == null)
            return;

        this.queue.submitCommands(this.commandBuffer);

        Synchronization.INSTANCE.addCommandBuffer(this.commandBuffer);
        Synchronization.INSTANCE.addUploadFence(this.commandBuffer.getFence());

        this.commandBuffer = null;
        this.dstBuffers.clear();
    }

    public void recordUpload(Buffer buffer, long dstOffset, long bufferSize, ByteBuffer src) {
        StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();
        stagingBuffer.copyBuffer((int) bufferSize, src);
        diagTerrainSource(buffer, dstOffset, src, (int) bufferSize, stagingBuffer.getOffset());

        beginCommands();
        VkCommandBuffer commandBuffer = this.commandBuffer.getHandle();

        if (!this.dstBuffers.add(buffer.getId())) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                barrier.sType$Default();
                barrier.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
                barrier.dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);

                vkCmdPipelineBarrier(commandBuffer,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                        0,
                        barrier,
                        null,
                        null);
            }

            this.dstBuffers.clear();
        }

        TransferQueue.uploadBufferCmd(commandBuffer, stagingBuffer.getId(), stagingBuffer.getOffset(), buffer.getId(), dstOffset, bufferSize);
    }

    public void copyBuffer(Buffer src, Buffer dst) {
        copyBuffer(src, 0, dst, 0, src.getBufferSize());
    }

    public void copyBuffer(Buffer src, long srcOffset, Buffer dst, long dstOffset, long size) {
        beginCommands();

        VkCommandBuffer commandBuffer = this.commandBuffer.getHandle();

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
            barrier.sType$Default();

            VkBufferMemoryBarrier.Buffer bufferMemoryBarriers = VkBufferMemoryBarrier.calloc(1, stack);
            VkBufferMemoryBarrier bufferMemoryBarrier = bufferMemoryBarriers.get(0);
            bufferMemoryBarrier.sType$Default();
            bufferMemoryBarrier.buffer(src.getId());
            bufferMemoryBarrier.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
            bufferMemoryBarrier.dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT);
            bufferMemoryBarrier.size(VK_WHOLE_SIZE);

            vkCmdPipelineBarrier(commandBuffer,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                    0,
                    barrier,
                    bufferMemoryBarriers,
                    null);
        }

        this.dstBuffers.add(dst.getId());

        TransferQueue.uploadBufferCmd(commandBuffer, src.getId(), srcOffset, dst.getId(), dstOffset, size);
    }

    public void syncUploads() {
        submitUploads();

        Synchronization.INSTANCE.waitFences();
    }

    private void beginCommands() {
        if (this.commandBuffer == null)
            this.commandBuffer = queue.beginCommands();
    }

}
