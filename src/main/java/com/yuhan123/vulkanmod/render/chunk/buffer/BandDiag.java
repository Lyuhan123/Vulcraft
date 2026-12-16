package com.yuhan123.vulkanmod.render.chunk.buffer;

import com.yuhan123.vulkanmod.VulkanMod;
import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;

import java.util.HashSet;

/**
 * BANDDIAG: one frame of submitted terrain, split by layer, section-Y band,
 * section, and azimuth around the camera.
 *
 * <p>Two forks, same world, same camera, and github submits ~1.4x the terrain
 * indices of the vulcraft tree. A total cannot separate the two causes:
 *
 * <ol>
 *   <li><b>more geometry per section</b> - a build-side over-emission, which
 *       would show up as a higher quads/section in the same bands;</li>
 *   <li><b>more sections</b> - a section-set / culling difference, which shows
 *       up as more sections but the same quads/section.</li>
 * </ol>
 *
 * The probe is fed from the draw parameters themselves, so it counts exactly
 * what the command buffer asks for. The azimuth histogram is the culling test:
 * a frustum-culled set has a hard 90-degree cutoff, while a set that ignores
 * camera direction keeps submitting sections behind the viewer.
 */
public final class BandDiag {

    private static final boolean ENABLED = VulkanModConfig.getBool("BANDDIAG", false);
    private static final int LAYERS = TerrainRenderType.VALUES.length;
    private static final int BANDS = 16;   // 256 blocks / 16
    private static final int AZIMUTH = 12; // 30-degree sectors

    private static final long[][] QUADS = new long[LAYERS][BANDS];
    private static final HashSet<Long>[][] SECTIONS = new HashSet[LAYERS][BANDS];
    private static final long[] LAYER_TOTAL = new long[LAYERS];
    private static final HashSet<Long>[] SECTIONS_AZ = new HashSet[AZIMUTH];

    private static long[] azQuads = new long[AZIMUTH];
    private static boolean dirty;
    private static long printWindow = System.nanoTime();

    private BandDiag() {
    }

    static {
        for (int i = 0; i < LAYERS; i++) {
            for (int j = 0; j < BANDS; j++) {
                SECTIONS[i][j] = new HashSet<>();
            }
        }
        for (int i = 0; i < AZIMUTH; i++) {
            SECTIONS_AZ[i] = new HashSet<>();
        }
    }

    /** Called once per frame, at the first terrain layer, before any draw. */
    public static void beginFrame() {
        if (!ENABLED) {
            return;
        }
        if (dirty) {
            final long now = System.nanoTime();
            if (now - printWindow > 3_000_000_000L) {
                printWindow = now;
                dump();
            }
            clear();
        }
        dirty = false;
    }

    public static void add(TerrainRenderType layer, int secX, int secY, int secZ, int baseInstance,
                           int areaIndex, int indexCount, double camX, double camZ) {
        if (!ENABLED) {
            return;
        }

        final int band = Math.max(0, Math.min(BANDS - 1, secY >> 4));
        final int l = layer.ordinal();
        final long sectionKey = ((long) areaIndex << 16)
                | (((long) (baseInstance & 0x7F)) << 8)
                | ((baseInstance >> 8) & 0x7F);

        QUADS[l][band] += indexCount / 6;
        LAYER_TOTAL[l] += indexCount / 6;
        SECTIONS[l][band].add(sectionKey);

        // Azimuth of the section's centre around the camera. 0 = straight ahead
        // is not knowable here (the mod has no facing), so this is a compass
        // rose: a frustum-culled set fills roughly half of it, a set that keeps
        // the whole neighbourhood fills all twelve sectors with equal counts.
        final double dx = (secX + 8) - camX;
        final double dz = (secZ + 8) - camZ;
        final double ang = Math.atan2(dz, dx); // -PI..PI
        int sector = (int) Math.floor((ang + Math.PI) / (2 * Math.PI) * AZIMUTH);
        sector = Math.max(0, Math.min(AZIMUTH - 1, sector));
        azQuads[sector] += indexCount / 6;
        SECTIONS_AZ[sector].add(sectionKey);

        dirty = true;
    }

    private static void clear() {
        for (int l = 0; l < LAYERS; l++) {
            LAYER_TOTAL[l] = 0;
            for (int b = 0; b < BANDS; b++) {
                QUADS[l][b] = 0;
                SECTIONS[l][b].clear();
            }
        }
        for (int i = 0; i < AZIMUTH; i++) {
            azQuads[i] = 0;
            SECTIONS_AZ[i].clear();
        }
    }

    private static void dump() {
        long total = 0;
        for (int l = 0; l < LAYERS; l++) {
            total += LAYER_TOTAL[l];
        }
        if (total == 0) {
            return;
        }

        final StringBuilder sb = new StringBuilder("[BANDDIAG] one frame of terrain, by layer and section-Y");
        for (int l = 0; l < LAYERS; l++) {
            if (LAYER_TOTAL[l] == 0) {
                continue;
            }
            for (int b = 0; b < BANDS; b++) {
                final long q = QUADS[l][b];
                if (q <= 0) {
                    continue;
                }
                final int n = SECTIONS[l][b].size();
                sb.append(String.format("%n  %-14s y=%3d  quads=%7d  sections=%4d  q/section=%7.1f",
                        TerrainRenderType.VALUES[l], b << 4, q, n, (double) q / Math.max(n, 1)));
            }
            sb.append(String.format("%n  %-14s TOTAL  quads=%7d", TerrainRenderType.VALUES[l], LAYER_TOTAL[l]));
        }

        sb.append(String.format("%n  GRAND TOTAL quads=%d", total));

        StringBuilder az = new StringBuilder();
        for (int i = 0; i < AZIMUTH; i++) {
            az.append(String.format(" %d:%d/%d", i * (360 / AZIMUTH), SECTIONS_AZ[i].size(), azQuads[i]));
        }
        sb.append(String.format("%n  azimuth(sector: sections/quads)%s", az));

        VulkanMod.LOGGER.info(sb.toString());
    }
}
