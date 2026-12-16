package com.yuhan123.vulkanmod.render.chunk.build.light.flat;

import com.yuhan123.vulkanmod.render.chunk.build.light.LightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.LightDataAccess;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.QuadLightData;
import com.yuhan123.vulkanmod.render.chunk.util.SimpleDirection;
import com.yuhan123.vulkanmod.render.model.quad.ModelQuadFlags;
import com.yuhan123.vulkanmod.render.model.quad.ModelQuadView;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import java.util.Arrays;

/**
 * A light pipeline which implements "classic-style" lighting through simply using the light value of the adjacent
 * block to a face.
 */
public class FlatLightPipeline implements LightPipeline {
    /**
     * The cache which light data will be accessed from.
     */
    private final LightDataAccess lightCache;

    public FlatLightPipeline(LightDataAccess lightCache) {
        this.lightCache = lightCache;
    }

    @Override
    public void calculate(ModelQuadView quad, BlockPos pos, QuadLightData out, EnumFacing cullFace, EnumFacing lightFace, boolean shade) {
        int lightmap;

        // To match vanilla behavior, use the cull face if it exists/is available
        if (cullFace != null) {
            lightmap = getLightmap(pos, cullFace);
        } else {
            int flags = quad.getFlags();
            // If the face is aligned, use the light data above it
            // To match vanilla behavior, also treat the face as aligned if it is parallel and the block state is a full cube
            if ((flags & ModelQuadFlags.IS_ALIGNED) != 0 || ((flags & ModelQuadFlags.IS_PARALLEL) != 0 && LightDataAccess.unpackFC(this.lightCache.get(pos)))) {
                lightmap = getLightmap(pos, lightFace);
            } else {
                lightmap = LightDataAccess.getEmissiveLightmap(this.lightCache.get(pos));
            }
        }

        Arrays.fill(out.lm, lightmap);
        Arrays.fill(out.br, this.lightCache.getRegion().getShade(lightFace, shade));
    }

    private int getLightmap(BlockPos pos, EnumFacing face) {
        int word = this.lightCache.get(pos);

        // Check emissivity of the origin state
        if (LightDataAccess.unpackEM(word)) {
            return LightDataAccess.FULL_BRIGHT;
        }

        int adjWord = this.lightCache.get(pos, SimpleDirection.of(face));
        return LightDataAccess.getLightmap(adjWord);
    }
}
