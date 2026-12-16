package com.yuhan123.vulkanmod.render.util;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.config.VulkanModConfig;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Per-frame timing recorder for the steady-state benchmark window.
 *
 * <p>Enabled with {@code FRAMEDUMP=1}. Records the wall-clock interval of
 * every measured frame, writes a raw CSV under {@code framecsv/}, and logs
 * peak / percentile statistics. Unlike the aggregate BENCH fps this exposes
 * short-lived peaks and stalls.
 */
public final class BenchFrameTiming {
    private static final boolean ENABLED = VulkanModConfig.getBool("FRAMEDUMP", false);
    private static final List<Long> DELTAS_NS = new ArrayList<>();
    private static long startNs;
    private static long prevNs;

    private BenchFrameTiming() {}

    public static boolean enabled() {
        return ENABLED;
    }

    public static void reset(long nowNs) {
        DELTAS_NS.clear();
        startNs = nowNs;
        prevNs = nowNs;
    }

    public static void onFrame(long nowNs) {
        if (!ENABLED || startNs == 0L) {
            return;
        }
        if (prevNs != 0L && nowNs > prevNs) {
            DELTAS_NS.add(nowNs - prevNs);
        }
        prevNs = nowNs;
    }

    public static void dump(String tag) {
        if (!ENABLED || tag == null) {
            return;
        }
        int n = DELTAS_NS.size();
        if (n == 0) {
            VulkanMod.LOGGER.warn("[FRAMEDUMP] {} no frames recorded", tag);
            return;
        }

        long[] ts = new long[n];
        long t = startNs;
        for (int i = 0; i < n; i++) {
            ts[i] = t;
            t += DELTAS_NS.get(i);
        }

        long minNs = Long.MAX_VALUE;
        long maxNs = 0L;
        List<Long> sorted = new ArrayList<>(DELTAS_NS);
        Collections.sort(sorted);
        for (long d : DELTAS_NS) {
            if (d < minNs) minNs = d;
            if (d > maxNs) maxNs = d;
        }

        // Best number of frames inside any trailing 1000 ms window.
        int best = 0;
        long bestSpan = 0L;
        int r = 0;
        for (int l = 0; l < n; l++) {
            if (r < l) r = l;
            while (r < n && ts[r] - ts[l] <= 1_000_000_000L) r++;
            int count = r - l;
            if (count > best) {
                best = count;
                bestSpan = count > 0 ? ts[r - 1] - ts[l] : 0L;
            }
        }

        double p50 = sorted.get((int) ((n - 1) * 0.50)) / 1e6;
        double p90 = sorted.get((int) ((n - 1) * 0.90)) / 1e6;
        double p99 = sorted.get((int) ((n - 1) * 0.99)) / 1e6;
        double mean = (t - startNs) / 1e6 / n;

        File dir = new File(System.getProperty("user.dir"), "framecsv");
        dir.mkdirs();
        File out = new File(dir, tag + "-frames.csv");
        try (PrintWriter w = new PrintWriter(out, StandardCharsets.UTF_8)) {
            w.println("frame,time_ms,delta_ms");
            for (int i = 0; i < n; i++) {
                w.printf("%d,%.3f,%.3f%n", i, (ts[i] - startNs) / 1e6, DELTAS_NS.get(i) / 1e6);
            }
        } catch (Exception e) {
            VulkanMod.LOGGER.warn("[FRAMEDUMP] {} write failed: {}", out, e.toString());
        }

        VulkanMod.LOGGER.info(
                "[FRAMEDUMP] {} frames={} avg_ms={} p50_ms={} p90_ms={} p99_ms={} min_ms={} max_ms={} peak_fps_1s={} peak_fps_frame={} span_ms={} csv={}",
                tag, Integer.valueOf(n),
                String.format("%.3f", mean), String.format("%.3f", p50),
                String.format("%.3f", p90), String.format("%.3f", p99),
                String.format("%.3f", minNs / 1e6), String.format("%.3f", maxNs / 1e6),
                String.format("%.1f", bestSpan > 0 ? best * 1e9 / bestSpan : 0.0),
                String.format("%.1f", 1e9 / minNs),
                String.format("%.1f", bestSpan / 1e6),
                out.getAbsolutePath());
        DELTAS_NS.clear();
        startNs = 0L;
        prevNs = 0L;
    }
}
