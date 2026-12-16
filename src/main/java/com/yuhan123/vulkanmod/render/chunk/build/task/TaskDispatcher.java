package com.yuhan123.vulkanmod.render.chunk.build.task;

import com.google.common.collect.Queues;
import com.yuhan123.vulkanmod.render.chunk.ChunkArea;
import com.yuhan123.vulkanmod.render.chunk.ChunkAreaManager;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.WorldRenderer;
import com.yuhan123.vulkanmod.render.chunk.buffer.DrawBuffers;
import com.yuhan123.vulkanmod.render.chunk.build.UploadBuffer;
import com.yuhan123.vulkanmod.render.chunk.build.thread.ThreadBuilderPack;
import com.yuhan123.vulkanmod.render.chunk.build.thread.BuilderResources;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;

import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;
import org.jetbrains.annotations.Nullable;

import java.util.Queue;

public class TaskDispatcher {
    /**
     * Drop a compile result whose section changed while it was being built.
     *
     * <p>Installing it is what produces the streaming artefacts on an ocean:
     * the translucent layer's draw parameters end up describing geometry from a
     * previous terrain revision, so the water surface gets holes (indices point
     * at nothing) and displaced shards (indices point at the wrong vertices).
     * Dropping keeps the previous - consistent - geometry until the rebuild that
     * {@code setDirty} already queued lands.
     *
     * <p>Guarded by {@code isCompiled()} so a section that has never produced
     * geometry still accepts its first result, stale or not; otherwise a section
     * whose only build raced an update would stay invisible forever.
     */
    private static final boolean DROP_STALE_RESULTS =
            com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("DROPSTALE", true);
    private static final int MAX_MISSING_CHUNK_RETRIES = 200;
    private final Queue<CompileResult> compileResults = Queues.newLinkedBlockingDeque();
    public final ThreadBuilderPack fixedBuffers;

    private volatile boolean stopThreads;
    private Thread[] threads;
    private BuilderResources[] resources;
    private int idleThreads;
    private final Queue<ChunkTask> highPriorityTasks = Queues.newConcurrentLinkedQueue();
    private final Queue<ChunkTask> lowPriorityTasks = Queues.newConcurrentLinkedQueue();

    public TaskDispatcher() {
        this.fixedBuffers = new ThreadBuilderPack();

        this.stopThreads = true;
    }

    public void createThreads() {
        int n = Math.max((Runtime.getRuntime().availableProcessors() - 1) / 2, 1);
        createThreads(n);
    }

    public void createThreads(int n) {
        if(!this.stopThreads) {
            this.stopThreads();
        }

        this.stopThreads = false;

        if(this.resources != null) {
            for (BuilderResources resources : this.resources) {
                resources.clear();
            }
        }

        // Auto select thread count
        if (n == 0) {
            n = Math.max((Runtime.getRuntime().availableProcessors() - 1) / 2, 1);
        }

        this.threads = new Thread[n];
        this.resources = new BuilderResources[n];

        for (int i = 0; i < n; i++) {
            BuilderResources builderResources = new BuilderResources();
            Thread thread = new Thread(() -> runTaskThread(builderResources),
                    "Builder-" + i);
            thread.setPriority(Thread.NORM_PRIORITY);

            this.threads[i] = thread;
            this.resources[i] = builderResources;
            thread.start();
        }
    }

    private void runTaskThread(BuilderResources builderResources) {
        while(!this.stopThreads) {
            ChunkTask task = this.pollTask();

            if(task == null)
                synchronized (this) {
                    try {
                        this.idleThreads++;
                        this.wait();
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                    this.idleThreads--;
                }

            if(task == null)
                continue;

            try {
                task.runTask(builderResources);
            } catch (Throwable t) {
                // A single bad section used to kill the worker thread permanently:
                // every section queued behind it then stayed uncompiled forever,
                // which is one of the "holes" signatures. Keep the thread alive.
                ChunkDiag.WORKER_EXCEPTIONS.incrementAndGet();
                com.yuhan123.vulkanmod.VulkanMod.LOGGER.error(
                        "[CHUNKDIAG] worker exception in {} (section {},{},{})",
                        task.name(), task.section.xOffset(), task.section.yOffset(),
                        task.section.zOffset(), t);
            }
        }
    }

    public void schedule(ChunkTask chunkTask) {
        if(chunkTask == null)
            return;

        if (chunkTask.highPriority) {
            this.highPriorityTasks.offer(chunkTask);
        } else {
            this.lowPriorityTasks.offer(chunkTask);
        }

        synchronized (this) {
            this.notify();
        }
    }

    @Nullable
    private ChunkTask pollTask() {
        ChunkTask task = this.highPriorityTasks.poll();

        if(task == null)
            task = this.lowPriorityTasks.poll();

        return task;
    }

    public void stopThreads() {
        if(this.stopThreads)
            return;

        this.stopThreads = true;

        synchronized (this) {
            this.notifyAll();
        }

        for (Thread thread : this.threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

    }

    public boolean updateSections() {
        CompileResult result;
        boolean flag = false;
        while((result = this.compileResults.poll()) != null) {
            flag = true;
            doSectionUpdate(result);
        }

        return flag;
    }

    public void scheduleSectionUpdate(CompileResult compileResult) {
        this.compileResults.add(compileResult);
    }

    private void doSectionUpdate(CompileResult compileResult) {
        RenderSection section = compileResult.renderSection;
        if (compileResult.queuedGeneration != section.dirtyGeneration) {
            // Block(s) changed while this section was being built: the geometry
            // describes a world state that no longer exists. Applying it writes
            // temporary holes / floating faces into the draw buffers - on a
            // streaming ocean that is the "black parallelograms + light-blue
            // shards" artefact, because the translucent layer's indices then
            // point at geometry from a previous terrain state.
            //
            // Dropping is safe: setDirty() bumped the generation AND queued a
            // graph update, so a fresh build is already on its way. Keeping the
            // previous geometry (consistent, just one revision old) beats
            // installing geometry that describes blocks which are gone.
            ChunkDiag.STALE_RESULTS.incrementAndGet();
            if (DROP_STALE_RESULTS && section.isCompiled()) {
                compileResult.renderedLayers.values().forEach(UploadBuffer::release);
                return;
            }
        }
        if (compileResult.queuedX != section.xOffset
                || compileResult.queuedY != section.yOffset
                || compileResult.queuedZ != section.zOffset) {
            // The section moved while this build was in flight. The geometry
            // describes the old position but would be installed at the new one,
            // so the quads land in the wrong place and sample the wrong atlas
            // cells. Always drop - unlike the generation case there is no
            // "keep the previous geometry" here, the old geometry is equally
            // wrong for the new position; just make sure it rebuilds.
            ChunkDiag.STALE_RESULTS.incrementAndGet();
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            section.setDirty(false);
            return;
        }
        if (!compileResult.hasRegionData) {
            // The chunk was not available when this task ran. Do NOT install the
            // empty result (it would erase good geometry and never retry); put the
            // section back in the rebuild queue instead.
            ChunkDiag.MISSING_CHUNK.incrementAndGet();
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            // Retry later, but not forever: a section whose chunk never arrives
            // would otherwise re-queue itself every frame.
            if (++section.missingChunkRetries <= MAX_MISSING_CHUNK_RETRIES) {
                section.setDirty(false);
                return;
            }
        }

        ChunkArea renderArea = section.getChunkArea();
        DrawBuffers drawBuffers = renderArea.getDrawBuffers();

        // Check if area has been dismissed before uploading
        ChunkAreaManager chunkAreaManager = WorldRenderer.getInstance().getChunkAreaManager();
        if (chunkAreaManager.getChunkArea(renderArea.index) != renderArea) {
            ChunkDiag.DROPPED_UPLOADS.incrementAndGet();
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            return;
        }

        if(compileResult.fullUpdate) {
            var renderLayers = compileResult.renderedLayers;
            for(TerrainRenderType renderType : TerrainRenderType.values()) {
                UploadBuffer uploadBuffer = renderLayers.get(renderType);

                if(uploadBuffer != null) {
                    drawBuffers.upload(section, uploadBuffer, renderType);
                } else {
                    section.resetDrawParameters(renderType);
                }
            }

            compileResult.updateSection();
            section.missingChunkRetries = 0;
        }
        else {
            UploadBuffer uploadBuffer = compileResult.renderedLayers.get(TerrainRenderType.TRANSLUCENT);
            drawBuffers.upload(section, uploadBuffer, TerrainRenderType.TRANSLUCENT);
        }
    }

    public boolean isIdle() { return this.idleThreads == this.threads.length && this.compileResults.isEmpty(); }

    public void clearBatchQueue() {
        while(!this.highPriorityTasks.isEmpty()) {
            ChunkTask chunkTask = this.highPriorityTasks.poll();
            if (chunkTask != null) {
                chunkTask.cancel();
            }
        }

        while(!this.lowPriorityTasks.isEmpty()) {
            ChunkTask chunkTask = this.lowPriorityTasks.poll();
            if (chunkTask != null) {
                chunkTask.cancel();
            }
        }
    }

    public String getStats() {
        int taskCount = highPriorityTasks.size() + lowPriorityTasks.size();
        return String.format("iT: %d Ts: %d", this.idleThreads, taskCount);
    }

    public BuilderResources[] getResourcesArray() {
        return resources;
    }
}
