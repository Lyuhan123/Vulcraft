package com.yuhan123.vulkanmod.render.chunk.build.thread;

import com.yuhan123.vulkanmod.render.vertex.TerrainBuilder;
import com.yuhan123.vulkanmod.render.vertex.TerrainRenderType;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

public class ThreadBuilderPack {
    /** Initial arena per render layer, grown on demand by {@link TerrainBuilder}. */
    private static final int DEFAULT_BUFFER_SIZE = 1 << 18; // 256 KiB

    private static Function<TerrainRenderType, TerrainBuilder> terrainBuilderConstructor =
            renderType -> new TerrainBuilder(DEFAULT_BUFFER_SIZE);

    public static void defaultTerrainBuilderConstructor() {
        terrainBuilderConstructor = renderType -> new TerrainBuilder(DEFAULT_BUFFER_SIZE);
    }

    public static void setTerrainBuilderConstructor(Function<TerrainRenderType, TerrainBuilder> constructor) {
        terrainBuilderConstructor = constructor;
    }

    private final Map<TerrainRenderType, TerrainBuilder> builders;

    public ThreadBuilderPack() {
        var map = new EnumMap<TerrainRenderType, TerrainBuilder>(TerrainRenderType.class);
        Arrays.stream(TerrainRenderType.values()).forEach(
                terrainRenderType -> map.put(terrainRenderType,
                        terrainBuilderConstructor.apply(terrainRenderType))
        );
        builders = map;
    }

    public TerrainBuilder builder(TerrainRenderType renderType) {
        return this.builders.get(renderType);
    }

    public void clearAll() {
        this.builders.values().forEach(TerrainBuilder::clear);
    }

}
