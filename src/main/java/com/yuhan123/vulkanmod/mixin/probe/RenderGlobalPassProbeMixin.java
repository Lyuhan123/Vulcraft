package com.yuhan123.vulkanmod.mixin.probe;

import com.yuhan123.vulkanmod.render.util.PhaseProfiler;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times the world-pass steps that live in {@link RenderGlobal} but were not
 * covered by the TERRAIN / ENTITIES phases: the chunk-graph BFS
 * ({@code setupTerrain}, here @Overwrite'n to the mod's own renderer), the sky
 * dome plus sun/moon/stars ({@code renderSky}) and the world border.
 */
@Mixin(RenderGlobal.class)
public class RenderGlobalPassProbeMixin {

    @Unique private static long vulcraft$setupT0;
    @Unique private static long vulcraft$skyT0;
    @Unique private static long vulcraft$borderT0;

    /**
     * Independent sky counter.
     *
     * <p>The phase accumulator reported exactly 0.000 ms/frame while the scene
     * visibly has a sky - which can only mean "the inject never ran" or "the
     * timing pair is broken". This counts calls and keeps its own total so the
     * two hypotheses can be told apart from one extra log line per 600 frames.
     */
    @Unique private static int vulcraft$skyCalls;
    @Unique private static long vulcraft$skyNanos;

    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void vulcraft$setupStart(CallbackInfo ci) {
        vulcraft$setupT0 = PhaseProfiler.start(PhaseProfiler.SETUP);
    }

    @Inject(method = "setupTerrain", at = @At("RETURN"))
    private void vulcraft$setupEnd(CallbackInfo ci) {
        PhaseProfiler.stop(PhaseProfiler.SETUP, vulcraft$setupT0);
    }

    // Descriptor is required: 1.12.2 RenderGlobal also has a private
    // renderSky(BufferBuilder,float,boolean), so a bare name is ambiguous and
    // remapJar refuses the whole jar ("member renderSky:null is ambiguous").
    @Inject(method = "renderSky(FI)V", at = @At("HEAD"))
    private void vulcraft$skyStart(CallbackInfo ci) {
        vulcraft$skyT0 = PhaseProfiler.start(PhaseProfiler.SKY);
        ++vulcraft$skyCalls;
    }

    @Inject(method = "renderSky(FI)V", at = @At("RETURN"))
    private void vulcraft$skyEnd(CallbackInfo ci) {
        PhaseProfiler.stop(PhaseProfiler.SKY, vulcraft$skyT0);
        if (vulcraft$skyT0 != 0L) {
            vulcraft$skyNanos += System.nanoTime() - vulcraft$skyT0;
            if (vulcraft$skyCalls % 600 == 0) {
            }
        }
    }

    @Inject(method = "renderWorldBorder", at = @At("HEAD"))
    private void vulcraft$borderStart(CallbackInfo ci) {
        vulcraft$borderT0 = PhaseProfiler.start(PhaseProfiler.WEATHER);
    }

    @Inject(method = "renderWorldBorder", at = @At("RETURN"))
    private void vulcraft$borderEnd(CallbackInfo ci) {
        PhaseProfiler.stop(PhaseProfiler.WEATHER, vulcraft$borderT0);
    }
}
