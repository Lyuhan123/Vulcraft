package com.yuhan123.vulkanmod.render.vertex;

import net.minecraft.util.BlockRenderLayer;
import com.yuhan123.vulkanmod.vulkan.VRenderSystem;

import java.util.EnumSet;
import java.util.function.Function;

import static com.yuhan123.vulkanmod.config.VulkanModConfig.uniqueOpaqueLayer;

public enum TerrainRenderType {
    SOLID(0.0f),
    CUTOUT_MIPPED(0.5f),
    CUTOUT(0.5f),
    TRANSLUCENT(0.1f);
    //Refer to 1.12.2 alpha cutout

    public static final TerrainRenderType[] VALUES = TerrainRenderType.values();

    public static final EnumSet<TerrainRenderType> COMPACT_RENDER_TYPES = EnumSet.of(CUTOUT_MIPPED, TRANSLUCENT);
    public static final EnumSet<TerrainRenderType> SEMI_COMPACT_RENDER_TYPES = EnumSet.of(CUTOUT_MIPPED, CUTOUT, TRANSLUCENT);

    private static Function<TerrainRenderType, TerrainRenderType> remapper;

    static {
        SEMI_COMPACT_RENDER_TYPES.add(CUTOUT);
        SEMI_COMPACT_RENDER_TYPES.add(CUTOUT_MIPPED);
        SEMI_COMPACT_RENDER_TYPES.add(TRANSLUCENT);

        COMPACT_RENDER_TYPES.add(CUTOUT_MIPPED);
        COMPACT_RENDER_TYPES.add(TRANSLUCENT);
    }

    public final float alphaCutout;

    TerrainRenderType(float alphaCutout) {
        this.alphaCutout = alphaCutout;
    }

    public void setCutoutUniform() {
        VRenderSystem.alphaCutout = this.alphaCutout;
    }

    public static TerrainRenderType get(BlockRenderLayer renderType) {
        // 1.12.2 enum names are SOLID / CUTOUT / CUTOUT_MIPPED / TRANSLUCENT,
        // not the 1.13+ RenderType names used by get(String).
        return switch (renderType) {
            case SOLID -> SOLID;
            case CUTOUT -> CUTOUT;
            case CUTOUT_MIPPED -> CUTOUT_MIPPED;
            case TRANSLUCENT -> TRANSLUCENT;
        };
    }

    public static TerrainRenderType get(String name) {
        return switch (name) {
            case "Solid" -> SOLID;
            case "Cutout" -> CUTOUT;
            case "Mipped Cutout" -> CUTOUT_MIPPED;
            case "Translucent" -> TRANSLUCENT;
            default -> null;
        };
    }

    public static BlockRenderLayer getRenderType(TerrainRenderType renderType) {
        return switch (renderType) {
            case SOLID -> BlockRenderLayer.SOLID;
            case CUTOUT -> BlockRenderLayer.CUTOUT;
            case CUTOUT_MIPPED -> BlockRenderLayer.CUTOUT_MIPPED;
            case TRANSLUCENT -> BlockRenderLayer.TRANSLUCENT;
        };
    }

    public static void updateMapping() {
        if (uniqueOpaqueLayer) {
            remapper = (renderType) -> switch (renderType) {
                case SOLID, CUTOUT, CUTOUT_MIPPED -> TerrainRenderType.CUTOUT_MIPPED;
                case TRANSLUCENT -> TerrainRenderType.TRANSLUCENT;
            };
        } else {
            remapper = (renderType) -> switch (renderType) {
                case SOLID, CUTOUT_MIPPED -> TerrainRenderType.CUTOUT_MIPPED;
                case CUTOUT -> TerrainRenderType.CUTOUT;
                case TRANSLUCENT -> TerrainRenderType.TRANSLUCENT;
            };
        }
    }

    public static TerrainRenderType getRemapped(TerrainRenderType renderType) {
        return remapper.apply(renderType);
    }
}
