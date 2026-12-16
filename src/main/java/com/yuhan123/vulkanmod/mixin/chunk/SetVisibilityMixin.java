package com.yuhan123.vulkanmod.mixin.chunk;

import com.yuhan123.vulkanmod.interfaces.VisibilitySetExtended;
import net.minecraft.client.renderer.chunk.SetVisibility;
import net.minecraft.util.EnumFacing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

/**
 * Replaces vanilla's {@link java.util.BitSet}-backed face visibility with a
 * {@code long} bitmask.
 *
 * <p>The section graph needs one whole row of six neighbour bits per visited
 * section. Vanilla only exposes {@link SetVisibility#isVisible(EnumFacing,
 * EnumFacing)}, so the graph would have to do 36 lookups per section just to
 * decide where to walk. The bit layout is:
 *
 * <pre>
 *     bit = (sourceFacing.ordinal() &lt;&lt; 3) | destinationFacing.ordinal()
 * </pre>
 *
 * which matches {@code RenderSection.getVisibilityDirs()} shifting by
 * {@code opposite(mainDir) << 3}.
 *
 * <p>The previous implementation simply wrote {@code -1L} into the section,
 * marking every face visible. That made the graph traverse every neighbour in
 * the frustum, including underground lava/water that is completely hidden by
 * the surface.
 */
@Mixin(SetVisibility.class)
public class SetVisibilityMixin implements VisibilitySetExtended {

    @Unique
    private long vis;

    @Overwrite
    public void setVisible(EnumFacing facing, EnumFacing facing2, boolean visible) {
        final long bits = (1L << ((facing.ordinal() << 3) + facing2.ordinal()))
                | (1L << ((facing2.ordinal() << 3) + facing.ordinal()));
        if (visible) {
            this.vis |= bits;
        } else {
            this.vis &= ~bits;
        }
    }

    @Overwrite
    public void setAllVisible(boolean visible) {
        this.vis = visible ? -1L : 0L;
    }

    @Overwrite
    public boolean isVisible(EnumFacing facing, EnumFacing facing2) {
        return (this.vis & (1L << ((facing.ordinal() << 3) + facing2.ordinal()))) != 0L;
    }

    @Override
    public long getVisibility() {
        return this.vis;
    }
}
