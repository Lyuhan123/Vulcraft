package com.yuhan123.vulkanmod.render.chunk.build.task;

import net.minecraft.util.math.Vec3d;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.WorldRenderer;
import com.yuhan123.vulkanmod.render.chunk.build.UploadBuffer;
import com.yuhan123.vulkanmod.render.chunk.build.thread.BuilderResources;
import com.yuhan123.vulkanmod.render.chunk.build.thread.ThreadBuilderPack;
import com.yuhan123.vulkanmod.render.vertex.QuadSorter;
import com.yuhan123.vulkanmod.render.vertex.TerrainBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;

public class SortTransparencyTask extends ChunkTask {

    /** IDXDIAG: sorted translucent indices must address this section's own vertices. */
    private static final boolean IDX_DIAG =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("IDXDIAG", false);
    private static final java.util.concurrent.atomic.AtomicInteger IDX_DIAG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private void checkIndices(QuadSorter.SortState state, TerrainBuilder.DrawState drawState,
                              TerrainBuilder builder) {
        if (!IDX_DIAG || IDX_DIAG_COUNT.get() >= 24) {
            return;
        }
        java.nio.ByteBuffer ib = builder.getIndexBuffer();
        if (ib == null) {
            return;
        }
        final int n = ib.remaining() / 4;
        int maxIndex = -1;
        for (int i = 0; i < n; ++i) {
            int v = ib.getInt(i * 4);
            if (v > maxIndex) maxIndex = v;
        }
        final int expectedVertices = state == null ? -1 : state.vertexCount();
        if (maxIndex < expectedVertices && n == drawState.indexCount()) {
            return;
        }
        IDX_DIAG_COUNT.incrementAndGet();
    }

    public SortTransparencyTask(RenderSection renderSection) {
        super(renderSection);
    }

    public String name() {
        return "rend_chk_sort";
    }

    public Result runTask(BuilderResources context) {
        ThreadBuilderPack builderPack = context.builderPack;

        if (this.cancelled.get()) {
            return Result.CANCELLED;
        }

        Vec3d vec3 = WorldRenderer.getCameraPos();
        float x = (float) vec3.x;
        float y = (float) vec3.y;
        float z = (float) vec3.z;

        CompiledSection compiledSection = this.section.getCompiledSection();
        QuadSorter.SortState transparencyState = compiledSection.transparencyState;

        TerrainBuilder bufferBuilder = builderPack.builder(TerrainRenderType.TRANSLUCENT);
        bufferBuilder.begin();
        bufferBuilder.restoreSortState(transparencyState);

        bufferBuilder.setupQuadSorting(x - (float) this.section.xOffset(), y - (float) this.section.yOffset(), z - (float) this.section.zOffset());
        TerrainBuilder.DrawState drawState = bufferBuilder.endDrawing();

        checkIndices(transparencyState, drawState, bufferBuilder);

        CompileResult compileResult = new CompileResult(this.section, false, this.section.dirtyGeneration, this.section.xOffset, this.section.yOffset, this.section.zOffset);
        UploadBuffer uploadBuffer = new UploadBuffer(bufferBuilder, drawState);
        compileResult.renderedLayers.put(TerrainRenderType.TRANSLUCENT, uploadBuffer);

        bufferBuilder.reset();

        if (this.cancelled.get()) {
            return Result.CANCELLED;
        }

        taskDispatcher.scheduleSectionUpdate(compileResult);
        return Result.SUCCESSFUL;
    }
}
