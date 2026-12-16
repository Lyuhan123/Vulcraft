package com.yuhan123.vulkanmod.render.util;

import com.yuhan123.vulkanmod.config.VulkanModConfig;

/**
 * Coarse frame-phase timing for the "where does the 200 fps go?" question.
 *
 * <p>Deliberately tiny and gated by {@code PHASEPROF=1} in vulcraft.properties.
 * The flag is resolved lazily on first use (a static-final in a mixin class
 * would freeze during Minecraft's construction, before the config is read).
 * With the flag off every method returns before touching nanoTime, so this is
 * safe to leave wired into the release build.
 *
 * <p>Phases:
 * <ol>
 *   <li>0 graph - sectionGraph.update() + rebuild scheduling on the render thread</li>
 *   <li>1 upload - TaskDispatcher.updateSections() / area buffer uploads</li>
 *   <li>2 terrain - WorldRenderer.renderSectionLayer() CPU recording</li>
 *   <li>3 drawCmd - vkCmdDraw* recording for NON-terrain draws (entities, GUI, ...)</li>
 *   <li>4 entities - RenderGlobal.renderEntities() both passes</li>
 *   <li>5 buildWorkers - sum of BuildTask.runTask() across all worker threads</li>
 * </ol>
 *
 * <p>Phases 6-12 cover the rest of {@code renderWorldPass}, which the first six
 * left as a ~2 ms residual: sky dome, clouds, rain/snow, particles, the hand
 * pass and the in-game HUD (plus {@code setupTerrain}, whose chunk-list BFS is
 * skipped on a stationary camera but not before the graph settles).
 */
public final class PhaseProfiler {
    public static final int GRAPH = 0;
    public static final int UPLOAD = 1;
    public static final int TERRAIN = 2;
    public static final int DRAWS = 3;
    public static final int ENTITIES = 4;
    public static final int BUILD = 5;
    public static final int SETUP = 6;
    public static final int SKY = 7;
    public static final int CLOUDS = 8;
    public static final int WEATHER = 9;
    public static final int PARTICLES = 10;
    public static final int HAND = 11;
    public static final int HUD = 12;
    private static final int N = 13;
    private static final String[] NAMES = {"graph", "upload", "terrain", "drawCmd", "entities", "buildWorkers",
                                          "setup", "sky", "clouds", "weather", "particles", "hand", "hud"};

    private static Boolean enabled;
    private static final long[] nanos = new long[N];
    private static long frames;

    private PhaseProfiler() {
    }

    private static boolean on() {
        Boolean e = enabled;
        if (e == null) {
            e = VulkanModConfig.getBool("PHASEPROF", false);
            enabled = e;
        }
        return e;
    }

    public static long start(int phase) {
        return on() ? System.nanoTime() : 0L;
    }

    public static void stop(int phase, long t0) {
        if (t0 != 0L) {
            nanos[phase] += System.nanoTime() - t0;
        }
    }

    /** For worker threads: phase 5 is summed over all builder threads. */
    public static void add(int phase, long dt) {
        if (on() && dt > 0L) {
            synchronized (PhaseProfiler.class) {
                nanos[phase] += dt;
            }
        }
    }

    public static void frame() {
        if (on() && ++frames >= 3000) {
            // The bench harness owns the auto-quit path, so a shutdown-only dump
            // can be missed. Periodic dumps average ~16 s at 180 fps; the last
            // line of a run is the steady-state figure.
            dump();
        }
    }

    public static void dump() {
        if (!on() || frames == 0) {
            return;
        }
        final StringBuilder sb = new StringBuilder(160);
        for (int i = 0; i < N; i++) {
            if (i > 0) sb.append(' ');
            sb.append(NAMES[i]).append('=')
              .append(String.format(java.util.Locale.ROOT, "%.3f", nanos[i] / 1e6 / frames))
              .append("ms");
        }
        java.util.Arrays.fill(nanos, 0L);
        frames = 0;
    }
}
