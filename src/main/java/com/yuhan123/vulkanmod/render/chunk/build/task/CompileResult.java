package com.yuhan123.vulkanmod.render.chunk.build.task;

import com.yuhan123.vulkanmod.interfaces.VisibilitySetExtended;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import net.minecraft.client.renderer.chunk.SetVisibility;
import net.minecraft.tileentity.TileEntity;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.build.UploadBuffer;
import com.yuhan123.vulkanmod.render.vertex.QuadSorter;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

public class CompileResult {
    public final RenderSection renderSection;
    public final boolean fullUpdate;
    /** section dirtyGeneration when the task was queued; mismatch => data changed while building. */
    public final int queuedGeneration;

    /**
     * Section origin when the task was queued.
     *
     * <p>A section can be MOVED (the section grid recycles RenderSection objects
     * when the player crosses a chunk border). Moving does not bump
     * dirtyGeneration - setOrigin() calls reset() directly - so a build that was
     * already in flight keeps its result and would be installed at the section's
     * NEW slot. The geometry, however, was built from the OLD block data, while
     * the draw parameter (baseInstance) now encodes the NEW position: the quads
     * are drawn at the wrong place in the world and sample whatever atlas cells
     * those old blocks pointed at. Reported as "item textures on the ground" and
     * "water/lava in the wrong place", in BOTH the opaque and translucent layers.
     */
    public final int queuedX, queuedY, queuedZ;

    /**
     * False when the build had no region to read (chunk not loaded yet).
     *
     * <p>Such a result carries zero layers, and installing it resets every draw
     * parameter for the section - which erases geometry that was correct, turns
     * the section into a see-through hole, and never retries because the section
     * is no longer dirty. Kept out of the draw buffers; the section is re-dirtied
     * instead so the build happens again once the chunk is there.
     */
    public boolean hasRegionData = true;

    final List<TileEntity> globalBlockEntities = new ArrayList<>();
    final List<TileEntity> blockEntities = new ArrayList<>();
    public final EnumMap<TerrainRenderType, UploadBuffer> renderedLayers = new EnumMap<>(TerrainRenderType.class);

    SetVisibility visibilitySet;
    QuadSorter.SortState transparencyState;
    CompiledSection compiledSection;

    CompileResult(RenderSection renderSection, boolean fullUpdate, int queuedGeneration,
                  int queuedX, int queuedY, int queuedZ) {
        this.renderSection = renderSection;
        this.fullUpdate = fullUpdate;
        this.queuedGeneration = queuedGeneration;
        this.queuedX = queuedX;
        this.queuedY = queuedY;
        this.queuedZ = queuedZ;
    }

    public void updateSection() {
        this.renderSection.updateGlobalBlockEntities(globalBlockEntities);
        this.renderSection.setCompiledSection(compiledSection);
        // Use the bitmask the build actually computed. Writing -1L here marked
        // every face visible, so SectionGraph walked every neighbour in the
        // frustum and queued hidden underground lava/water as well.
        this.renderSection.setVisibility(visibilitySet != null
                ? ((VisibilitySetExtended) visibilitySet).getVisibility()
                : 0L);
        this.renderSection.setCompletelyEmpty(compiledSection.isCompletelyEmpty);
        this.renderSection.setContainsBlockEntities(!blockEntities.isEmpty());
    }
}
