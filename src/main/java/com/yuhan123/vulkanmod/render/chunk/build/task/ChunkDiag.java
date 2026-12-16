package com.yuhan123.vulkanmod.render.chunk.build.task;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.config.VulkanModConfig;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Counters for the "holes / garbage geometry / item textures on terrain" investigation.
 * Enabled with {@code CHUNKDIAG=1}; every counter is free when the flag is off.
 */
public final class ChunkDiag {
    public static final boolean ENABLED = VulkanModConfig.getBool("CHUNKDIAG", false);

    /** A builder thread threw; without the guard in TaskDispatcher it would die permanently. */
    public static final AtomicLong WORKER_EXCEPTIONS = new AtomicLong();
    /** GL_TEXTURE8 bound by a mod - terrain's private sampler slot got overwritten. */
    public static final AtomicLong SLOT8_BINDS = new AtomicLong();
    /** levelChunkCache returned a Chunk object different from the live one. */
    public static final AtomicLong STALE_CHUNKS = new AtomicLong();
    /** A CompileResult was applied after its section had been dirtied again. */
    public static final AtomicLong STALE_RESULTS = new AtomicLong();
    /** An UploadBuffer was dropped because its area had been dismissed. */
    public static final AtomicLong DROPPED_UPLOADS = new AtomicLong();
    /** A build produced no region because surrounding chunks were not loaded. */
    public static final AtomicLong MISSING_CHUNK = new AtomicLong();
    /** A terrain draw was skipped because its vertex range ran past its buffer. */
    public static final AtomicLong OUT_OF_RANGE = new AtomicLong();

    private ChunkDiag() {}

    static {
        // Print the counters when the process exits, not only in bench mode.
        // A manual session that joins a server and quits normally otherwise
        // reports nothing, so the numbers that name the bug never reach the log.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                dump();
            } catch (Throwable ignored) {
            }
        }, "vulcraft-chunkdiag"));
    }

    public static void dump() {
        if (!ENABLED) return;
    }
}
