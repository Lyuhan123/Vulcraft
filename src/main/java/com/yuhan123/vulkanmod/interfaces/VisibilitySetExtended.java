package com.yuhan123.vulkanmod.interfaces;

/**
 * Exposes the raw face-visibility bitmask of a 1.12.2 {@code SetVisibility}.
 *
 * <p>The vanilla class only offers per-pair queries, but the section graph walks
 * six neighbours per section and needs the whole row at once. Keeping the mask
 * as a {@code long} lets {@code RenderSection.getVisibilityDirs()} extract one
 * byte per incoming direction without allocating or calling into vanilla for
 * every edge.
 */
public interface VisibilitySetExtended {
    long getVisibility();
}
