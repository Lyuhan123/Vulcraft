package com.yuhan123.vulkanmod.render.chunk.build.thread;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.chunk.RenderSection;
import com.yuhan123.vulkanmod.render.chunk.build.RenderRegion;
import com.yuhan123.vulkanmod.render.chunk.build.light.LightMode;
import com.yuhan123.vulkanmod.render.chunk.build.light.LightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.ArrayLightDataCache;
import com.yuhan123.vulkanmod.render.chunk.build.light.data.QuadLightData;
import com.yuhan123.vulkanmod.render.chunk.build.light.flat.FlatLightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.smooth.NewSmoothLightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.light.smooth.SmoothLightPipeline;
import com.yuhan123.vulkanmod.render.chunk.build.renderer.BlockRenderer;
import com.yuhan123.vulkanmod.render.chunk.build.renderer.FluidRenderer;

public class BuilderResources {
    public final ThreadBuilderPack builderPack = new ThreadBuilderPack();

    public final BlockRenderer blockRenderer;
    public final FluidRenderer fluidRenderer;

    public final ArrayLightDataCache lightDataCache = new ArrayLightDataCache();
    public final QuadLightData quadLightData = new QuadLightData();

    private RenderRegion region;

    private int totalBuildTime = 0, buildCount = 0;

    public BuilderResources() {
        LightPipeline flatLightPipeline = new FlatLightPipeline(this.lightDataCache);

        LightPipeline smoothLightPipeline;
        if (VulkanModConfig.getBool("subBlockAo", false)) {
            smoothLightPipeline = new NewSmoothLightPipeline(lightDataCache);
        }
        else {
            smoothLightPipeline = new SmoothLightPipeline(lightDataCache);
        }

        this.blockRenderer = new BlockRenderer(flatLightPipeline, smoothLightPipeline);
        this.fluidRenderer = new FluidRenderer(flatLightPipeline, smoothLightPipeline);

        this.blockRenderer.setResources(this);
        this.fluidRenderer.setResources(this);
    }

    public void update(RenderRegion region, RenderSection renderSection) {
        this.region = region;

        this.lightDataCache.reset(region, renderSection.xOffset(), renderSection.yOffset(), renderSection.zOffset());
    }

    public void clear() {
        builderPack.clearAll();
    }

    public void updateBuildStats(int buildTime) {
        this.buildCount++;
        this.totalBuildTime += buildTime;
    }

    public RenderRegion getRegion() {
        return region;
    }

    public int getTotalBuildTime() {
        return totalBuildTime;
    }

    public int getBuildCount() {
        return buildCount;
    }

    public void resetCounters() {
        totalBuildTime = 0;
        buildCount = 0;
    }
}
