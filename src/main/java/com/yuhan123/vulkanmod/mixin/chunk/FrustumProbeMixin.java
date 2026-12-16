package com.yuhan123.vulkanmod.mixin.chunk;

import net.minecraft.client.renderer.culling.ClippingHelper;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.math.AxisAlignedBB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ENTDUMP=1 probe: is the vanilla frustum what rejects every entity?
 *
 * <p>Chunk culling goes through the mod's own {@code VFrustum}; the entity loop
 * instead asks {@code ICamera.isBoundingBoxInFrustum} on this vanilla {@code
 * Frustum}, which is built by {@code ClippingHelperImpl} from the matrices read
 * back through {@code GlStateManager.getFloat} - a call this port re-routes into
 * {@code MatrixState}. If those reads do not return what the camera was set up
 * with, every plane degenerates and every entity is rejected while the terrain
 * still draws (it never consults this frustum). Printing the six planes and the
 * admit/reject tally separates that from "the loop never asks".
 *
 * <p>Deliberately a SEPARATE mixin from {@code FrustumMixin}: that one carries an
 * instance field with an initializer, and Mixin merges such initializers into one
 * chosen constructor. Adding members there changed which constructor got the merge
 * and left {@code vFrustum} null (NullPointerException in {@code setPosition}).
 * This class declares no instance state, so it cannot perturb that merge.
 */
@Mixin(Frustum.class)
public class FrustumProbeMixin {

    @Unique
    private static final boolean ENT_DUMP = com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("ENTDUMP", false);

    @Unique
    private static long probeCalls;
    @Unique
    private static long probeTrue;
    @Unique
    private static long probeLogged;
    @Unique
    private static long probeFrames;

    @Shadow
    private ClippingHelper clippingHelper;

    @Inject(method = "isBoundingBoxInFrustum", at = @At("RETURN"))
    private void vulkanmod$countFrustum(AxisAlignedBB box, CallbackInfoReturnable<Boolean> cir) {
        if (!ENT_DUMP) {
            return;
        }
        probeCalls++;
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            probeTrue++;
        }
        if (probeLogged < 3) {
            probeLogged++;
            final StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                final float[] p = this.clippingHelper.frustum[i];
                sb.append(String.format(java.util.Locale.ROOT, " [%d](%.3f,%.3f,%.3f,%.3f)",
                        i, p[0], p[1], p[2], p[3]));
            }
        }
    }

    @Inject(method = "setPosition", at = @At("RETURN"))
    private void vulkanmod$logFrustumStats(double d, double e, double f, CallbackInfo ci) {
        if (!ENT_DUMP) {
            return;
        }
        // Once every 120 frames: one line per frame would out-log the renderer.
        if (++probeFrames % 120 == 0) {
        }
        probeCalls = 0;
        probeTrue = 0;
    }
}
