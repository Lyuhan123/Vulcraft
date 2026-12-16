package com.yuhan123.vulkanmod.mixin.entity;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ENTDUMP=1 diagnostic: is {@code RenderManager.renderEntityStatic} ever reached?
 *
 * <p>The entity pass can lose entities in two entirely different places, and the
 * frame report cannot tell them apart: {@code countEntitiesRendered=0} happens
 * both when the loop rejects every entity (culling, distance, {@code shouldRender})
 * and when the loop renders them but the geometry never reaches the GPU. This
 * hook sits between those two: it fires only for entities the loop actually
 * committed to drawing, so a zero here means "culled upstream" and a non-zero
 * here with an empty screen means "drawn and lost in the renderer".
 *
 * <p>Only compiled in behind the flag; the injected body is a static-final test
 * that the JIT removes when {@code ENTDUMP} is off.
 */
@Mixin(RenderManager.class)
public class RenderManagerMixin {

    /**
     * Resolved lazily on first use, NOT in a static initialiser: this mixin is
     * loaded when {@code RenderManager} is transformed during {@code Minecraft}'s
     * own construction, which happens before the mod reads its config file. A
     * {@code static final boolean} captured there stays {@code false} for the whole
     * process and every diagnostic below silently switches itself off.
     */
    @Unique
    private static Boolean entDumpEnabled;

    @Unique
    private static boolean entDump() {
        Boolean enabled = entDumpEnabled;
        if (enabled == null) {
            enabled = VulkanModConfig.getBool("ENTDUMP", false);
            entDumpEnabled = enabled;
        }
        return enabled;
    }

    @Unique
    private static long entDumpCalls;

    @Unique
    private static long entDumpLogged;

    @Inject(method = "renderEntityStatic(Lnet/minecraft/entity/Entity;FZ)V", at = @At("HEAD"))
    private void vulkanmod$entityStatic(Entity entity, float partialTicks, boolean unused,
                                        CallbackInfo ci) {
        if (!entDump()) {
            return;
        }
        entDumpCalls++;
        if (entDumpLogged < 24) {
            entDumpLogged++;
        }
    }

    @Unique
    private static long shouldCalls;
    @Unique
    private static long shouldLogged;

    /**
     * ENTDUMP=1: which condition does {@code shouldRender} reject on?
     *
     * <p>{@code Render.shouldRender} is
     * {@code isInRangeToRender3d(...) && (ignoreFrustumCheck || camera.isBoundingBoxInFrustum(box))}.
     * Both halves are silent when they fail, and they mean completely different
     * bugs: the range test is distance/bounding-box driven (nothing to do with the
     * GPU path), the frustum test is the vanilla clipping helper reading matrices
     * back through {@code GlStateManager.getFloat}. This hook reports the two
     * halves plus the numbers the range test is built from.
     */
    @Inject(method = "shouldRender(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/renderer/culling/ICamera;DDD)Z",
            at = @At("HEAD"))
    private void vulkanmod$shouldRender(Entity entity,
                                        net.minecraft.client.renderer.culling.ICamera camera,
                                        double camX, double camY, double camZ,
                                        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (!entDump()) {
            return;
        }
        shouldCalls++;
        if (shouldLogged < 20) {
            shouldLogged++;
            final net.minecraft.util.math.AxisAlignedBB box = entity.getEntityBoundingBox();
        }
    }
}
