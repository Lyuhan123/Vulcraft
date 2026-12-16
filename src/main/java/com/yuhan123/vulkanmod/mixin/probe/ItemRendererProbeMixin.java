package com.yuhan123.vulkanmod.mixin.probe;

import com.yuhan123.vulkanmod.render.util.PhaseProfiler;
import com.yuhan123.vulkanmod.config.VulkanModConfig;
import net.minecraft.client.renderer.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times the first-person hand pass. It runs inside {@code renderWorldPass} but
 * outside every phase timed so far: the held item is drawn through
 * {@code RenderItem} (immediate-mode quads) and is the only world geometry with
 * its own projection setup, so it is not covered by TERRAIN or ENTITIES.
 */
@Mixin(ItemRenderer.class)
public class ItemRendererProbeMixin {

    @Unique private static long vulcraft$handT0;

    /** NOHAND=1: skip the entire first-person held-item/arm pass. */
    @Unique private static final boolean NOHAND =
            VulkanModConfig.getBool("NOHAND", false);

    @Inject(method = "renderItemInFirstPerson(F)V", at = @At("HEAD"), cancellable = true)
    private void vulcraft$handStart(CallbackInfo ci) {
        if (NOHAND) {
            ci.cancel();
            return;
        }
        vulcraft$handT0 = PhaseProfiler.start(PhaseProfiler.HAND);
    }

    @Inject(method = "renderItemInFirstPerson(F)V", at = @At("RETURN"))
    private void vulcraft$handEnd(CallbackInfo ci) {
        if (NOHAND) return;
        PhaseProfiler.stop(PhaseProfiler.HAND, vulcraft$handT0);
    }
}
