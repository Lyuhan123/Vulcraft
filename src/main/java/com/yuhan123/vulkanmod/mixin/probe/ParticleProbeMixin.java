package com.yuhan123.vulkanmod.mixin.probe;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.util.PhaseProfiler;
import net.minecraft.client.particle.ParticleManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times {@code ParticleManager.renderParticles}: every particle is tessellated
 * through a BufferBuilder and flushed per render layer, so this is one of the
 * candidate owners of the frame's unexplained ~2 ms.
 */
@Mixin(ParticleManager.class)
public class ParticleProbeMixin {

    @Unique private static long vulcraft$particleT0;

    /** NOPARTICLES=1: skip the whole particle pass (diagnostic for the camera-following black quads). */
    @Unique private static final boolean NOPARTICLES =
            VulkanModConfig.getBool("NOPARTICLES", false);

    @Inject(method = "renderParticles", at = @At("HEAD"), cancellable = true)
    private void vulcraft$particlesStart(CallbackInfo ci) {
        if (NOPARTICLES) {
            ci.cancel();
            return;
        }
        vulcraft$particleT0 = PhaseProfiler.start(PhaseProfiler.PARTICLES);
    }

    @Inject(method = "renderParticles", at = @At("RETURN"))
    private void vulcraft$particlesEnd(CallbackInfo ci) {
        if (NOPARTICLES) return;
        PhaseProfiler.stop(PhaseProfiler.PARTICLES, vulcraft$particleT0);
    }
}
