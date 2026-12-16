package com.yuhan123.vulkanmod.render.model.quad;

import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import com.yuhan123.vulkanmod.render.vertex.format.I32_SNorm;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.EnumFacing;

/**
 * 1.12.2 adapter for {@link ModelQuadView}. The view is reusable, so no object is
 * allocated per quad.
 *
 * <p>In 1.12.2, {@link BakedQuad#getVertexData()} is a packed int array. Each
 * vertex uses {@code 7} ints in BLOCK format:
 * <pre>
 *   [0..2] position (3 x float)
 *   [3]    color    (ARGB, 4 x ubyte)
 *   [4..5] uv       (2 x float)
 *   [6]    lightmap (2 x ushort) + normal (1 x byte, BLOCK only)
 * </pre>
 * ITEM format has no lightmap and uses 6 ints per vertex. Neither normal nor
 * lighting is needed here, so {@code data.length / 4} is used as the stride for
 * both formats.
 */
public class BakedQuadView implements ModelQuadView {

    private BakedQuad quad;
    private int[] data;
    private int stride;
    private EnumFacing face;
    private int flags;

    public BakedQuadView() {
    }

    public BakedQuadView(BakedQuad quad) {
        this.setQuad(quad);
    }

    public void setQuad(BakedQuad quad) {
        this.quad = quad;
        this.data = quad.getVertexData();
        this.stride = this.data.length / 4;

        EnumFacing quadFace = quad.getFace();
        this.face = quadFace != null ? quadFace : this.computeFace();
        this.flags = ModelQuadFlags.getQuadFlags(this, this.face);
    }

    public BakedQuad getQuad() {
        return this.quad;
    }

    @Override
    public int getFlags() {
        return this.flags;
    }

    @Override
    public float getX(int idx) {
        return Float.intBitsToFloat(this.data[idx * this.stride]);
    }

    @Override
    public float getY(int idx) {
        return Float.intBitsToFloat(this.data[idx * this.stride + 1]);
    }

    @Override
    public float getZ(int idx) {
        return Float.intBitsToFloat(this.data[idx * this.stride + 2]);
    }

    @Override
    public int getColor(int idx) {
        return this.data[idx * this.stride + 3];
    }

    @Override
    public float getU(int idx) {
        return Float.intBitsToFloat(this.data[idx * this.stride + 4]);
    }

    @Override
    public float getV(int idx) {
        return Float.intBitsToFloat(this.data[idx * this.stride + 5]);
    }

    @Override
    public int getColorIndex() {
        return this.quad.hasTintIndex() ? this.quad.getTintIndex() : -1;
    }

    @Override
    public boolean hasShade() {
        return this.quad.shouldApplyDiffuseLighting();
    }

    @Override
    public EnumFacing getFacingDirection() {
        return this.face;
    }

    @Override
    public EnumFacing lightFace() {
        return this.face;
    }

    @Override
    public QuadFacing getQuadFacing() {
        return QuadFacing.fromDirection(this.face);
    }

    @Override
    public int getNormal() {
        return I32_SNorm.packNormal(this.face.getXOffset(), this.face.getYOffset(), this.face.getZOffset());
    }

    /**
     * General quads (those returned by {@code getQuads(..., null, ...)}) have no
     * face. Derive a dominant normal from vertex winding for lighting and culling
     * buckets.
     */
    private EnumFacing computeFace() {
        float x0 = this.getX(0), y0 = this.getY(0), z0 = this.getZ(0);

        float ax = this.getX(1) - x0;
        float ay = this.getY(1) - y0;
        float az = this.getZ(1) - z0;

        float bx = this.getX(3) - x0;
        float by = this.getY(3) - y0;
        float bz = this.getZ(3) - z0;

        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;

        float absX = Math.abs(nx);
        float absY = Math.abs(ny);
        float absZ = Math.abs(nz);

        if (absX < 1.0e-6f && absY < 1.0e-6f && absZ < 1.0e-6f) {
            // Degenerate to a line (one face of a cross model): use a safe value.
            return EnumFacing.UP;
        }

        if (absY >= absX && absY >= absZ) {
            return ny >= 0.0f ? EnumFacing.UP : EnumFacing.DOWN;
        }
        if (absX >= absZ) {
            return nx >= 0.0f ? EnumFacing.EAST : EnumFacing.WEST;
        }
        return nz >= 0.0f ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }
}
