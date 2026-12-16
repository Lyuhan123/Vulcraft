package com.yuhan123.vulkanmod.vulkan.memory.buffer;

import com.yuhan123.vulkanmod.vulkan.Synchronization;
import com.yuhan123.vulkanmod.vulkan.Vulkan;
import com.yuhan123.vulkanmod.vulkan.device.DeviceManager;
import com.yuhan123.vulkanmod.vulkan.memory.MemoryType;
import com.yuhan123.vulkanmod.vulkan.queue.CommandPool;
import com.yuhan123.vulkanmod.vulkan.queue.TransferQueue;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT;

public class IndirectBuffer extends Buffer {
    CommandPool.CommandBuffer commandBuffer;

    public IndirectBuffer(int size, MemoryType type) {
        super(VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT, type);
        this.createBuffer(size);
    }

    public void recordCopyCmd(ByteBuffer byteBuffer) {
        int size = byteBuffer.remaining();

        if (size > this.bufferSize - this.usedBytes) {
            // Grow to hold what is already committed PLUS this batch, and keep
            // usedBytes where it is.
            //
            // This used to resize by a fixed 1.5x and then reset usedBytes to 0.
            // Both halves were wrong. The reset is the damaging one: every
            // vkCmdDrawIndexedIndirect recorded earlier in the SAME frame points
            // at an offset in this buffer, and the GPU reads that memory when it
            // executes - not when the command was recorded. Resetting usedBytes
            // let the next area's batch overwrite those still-pending commands,
            // so an area was drawn with another area's indexCount/vertexOffset/
            // baseInstance. On screen that is a chunk section drawn with foreign
            // vertices: huge quads spanning unrelated blocks, textured with
            // whatever atlas cells those stray vertices carried - reported as
            // "water/lava in the wrong place" and "item textures on the ground",
            // in whichever layers happened to be re-ordered.
            //
            // The 1.5x factor was also insufficient on its own: it ignores how
            // much of the buffer is already in use.
            resizeBuffer(Math.max(this.bufferSize * 2L, (long) this.usedBytes + size));
        }

        if (this.type.mappable()) {
            this.type.copyToBuffer(this, byteBuffer, size, 0, this.usedBytes);
        } else {
            if (commandBuffer == null)
                commandBuffer = DeviceManager.getTransferQueue().beginCommands();

            StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();
            stagingBuffer.copyBuffer(size, byteBuffer);

            TransferQueue.uploadBufferCmd(commandBuffer.getHandle(), stagingBuffer.id, stagingBuffer.offset, this.getId(), this.getUsedBytes(), size);
        }

        offset = usedBytes;
        usedBytes += size;
    }

    public void submitUploads() {
        if (commandBuffer == null)
            return;

        DeviceManager.getTransferQueue().submitCommands(commandBuffer);
        Synchronization.INSTANCE.addCommandBuffer(commandBuffer);
        commandBuffer = null;
    }

}
