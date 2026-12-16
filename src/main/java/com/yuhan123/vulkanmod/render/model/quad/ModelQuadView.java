package com.yuhan123.vulkanmod.render.model.quad;

import com.yuhan123.vulkanmod.render.chunk.cull.QuadFacing;
import net.minecraft.client.renderer.EnumFaceDirection;
import net.minecraft.util.EnumFacing;

public interface ModelQuadView {

    int getFlags();

    float getX(int idx);

    float getY(int idx);

    float getZ(int idx);

    int getColor(int idx);

    float getU(int idx);

    float getV(int idx);

    int getColorIndex();

    /** Celeritas's BakedQuadView.hasShade(): the model part's diffuse-lighting flag. */
    default boolean hasShade() {
        return true;
    }

    EnumFacing getFacingDirection();

    EnumFacing lightFace();

    QuadFacing getQuadFacing();

    int getNormal();

    default boolean isTinted() {
        return this.getColorIndex() != -1;
    }


}
