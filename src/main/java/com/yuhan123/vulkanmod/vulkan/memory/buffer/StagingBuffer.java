package com.yuhan123.vulkanmod.vulkan.memory.buffer;

import com.yuhan123.vulkanmod.render.chunk.buffer.UploadManager;
//import com.yuhan123.vulkanmod.render.chunk.util.Util;
import com.yuhan123.vulkanmod.render.texture.ImageUploadHelper;
import com.yuhan123.vulkanmod.vulkan.Synchronization;
import com.yuhan123.vulkanmod.vulkan.memory.MemoryTypes;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.system.libc.LibCString.nmemcpy;
import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT;

public class StagingBuffer extends Buffer {
    private static final long DEFAULT_SIZE = 64 * 1024 * 1024;

    /** STAGEDIAG: trace staging writes/resets to catch reuse before GPU copies finish. */
    private static final boolean STAGE_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("STAGEDIAG", false);
    private static int STAGE_DIAG_COUNT;

    private void diagCopy(long offset, int size) {
        if (!STAGE_DIAG || STAGE_DIAG_COUNT >= 200) {
            return;
        }
        final StackTraceElement[] st = new Throwable().getStackTrace();
        String caller = st.length > 2 ? st[2].getClassName() + "." + st[2].getMethodName() : "?";
        if (caller.contains("VulkanImage")) {
            return;
        }
        STAGE_DIAG_COUNT++;
    }

    @Override
    public void reset() {
        if (STAGE_DIAG) {
        }
        super.reset();
    }

    public StagingBuffer() {
        this(DEFAULT_SIZE);
    }

    public StagingBuffer(long size) {
        super(VK_BUFFER_USAGE_TRANSFER_SRC_BIT, MemoryTypes.HOST_MEM);
        this.createBuffer(size);
    }

    public void copyBuffer(int size, ByteBuffer byteBuffer) {
        this.copyBuffer(size, MemoryUtil.memAddress(byteBuffer));
    }

    public void copyBuffer(int size, long scrPtr) {
        if (size > this.bufferSize) {
            throw new IllegalArgumentException("Upload size is greater than staging buffer size.");
        }

        if (size > this.bufferSize - this.usedBytes) {
            submitUploads();
        }

        nmemcpy(this.dataPtr + this.usedBytes, scrPtr, size);

        this.offset = this.usedBytes;
        this.usedBytes += size;
        diagCopy(this.offset, size);
    }

    public void align(int alignment) {
        // Uploads are batched: accumulate in the staging buffer and flush only
        // when the aligned offset would overflow it. The actual submit + wait
        // happens once per frame in Renderer.waitFences().
        long alignedOffset = (this.usedBytes + alignment - 1) / alignment * alignment;

        if (alignedOffset > this.bufferSize) {
            submitUploads();
            alignedOffset = 0;
        }

        this.usedBytes = alignedOffset;
    }

    private void submitUploads() {
        if (STAGE_DIAG) {
        }
        // Submit and wait all recorded uploads before resetting the buffer.
        // Skipping the UploadManager submit used to overwrite staging bytes
        // while its vkCmdCopyBuffer still pointed at them, so a chunk whose
        // upload straddled a staging flush got torn/duplicated geometry.
        if (UploadManager.INSTANCE != null)
            UploadManager.INSTANCE.submitUploads();
        ImageUploadHelper.INSTANCE.submitCommands();
        Synchronization.INSTANCE.waitFences();

        this.reset();
    }
}
