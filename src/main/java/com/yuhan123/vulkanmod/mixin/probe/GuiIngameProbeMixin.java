package com.yuhan123.vulkanmod.mixin.probe;

import com.yuhan123.vulkanmod.render.util.PhaseProfiler;
import net.minecraftforge.client.GuiIngameForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times the in-game HUD. Under this renderer every HUD element is its own
 * immediate-mode draw (hotbar, hearts, XP bar, crosshair, chat), each paying a
 * shader apply, so the HUD is a plausible owner of the frame's residual time.
 *
 * <p>Targets {@link GuiIngameForge}, not {@code GuiIngame}: Forge replaces the
 * HUD wholesale and its override does not call {@code super}, so a probe on the
 * vanilla class measures a body that never runs (measured 0.000 ms/frame).
 */
@Mixin(GuiIngameForge.class)
public class GuiIngameProbeMixin {

    @Unique private static long vulcraft$hudT0;

    @Inject(method = "renderGameOverlay", at = @At("HEAD"))
    private void vulcraft$hudStart(CallbackInfo ci) {
        vulcraft$hudT0 = PhaseProfiler.start(PhaseProfiler.HUD);
    }

    @Inject(method = "renderGameOverlay", at = @At("RETURN"))
    private void vulcraft$hudEnd(CallbackInfo ci) {
        PhaseProfiler.stop(PhaseProfiler.HUD, vulcraft$hudT0);
    }
}
