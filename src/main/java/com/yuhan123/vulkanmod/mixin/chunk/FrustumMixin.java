package com.yuhan123.vulkanmod.mixin.chunk;

import net.minecraft.client.renderer.culling.Frustum;
import com.yuhan123.vulkanmod.gl.MatrixState;
import com.yuhan123.vulkanmod.interfaces.FrustumMixed;
import com.yuhan123.vulkanmod.render.chunk.frustum.VFrustum;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Frustum.class)
public class FrustumMixin implements FrustumMixed {

    @Shadow private double x;
    @Shadow private double y;
    @Shadow private double z;

    private final VFrustum vFrustum = new VFrustum();
    private final Matrix4f modelView = new Matrix4f();
    private final Matrix4f projection = new Matrix4f();

    /**
     * Rebuild the section frustum from the frame's real matrices.
     *
     * <p>{@code VFrustum.calculateFrustum} was never called anywhere in this
     * tree: the camera offset was set here, the culling code then asked
     * {@code FrustumIntersection} about section boxes, and that object still
     * held all-zero planes. A zero-plane frustum reports every box as INSIDE,
     * so {@code SectionGraph.notInFrustum} never returned true - the section
     * graph was built with no frustum culling whatsoever.
     *
     * <p>What that costs is measurable rather than theoretical: with the camera
     * pinned, terrain got submitted in all twelve 30-degree azimuth sectors
     * (BANDDIAG), against a roughly 60-degree wedge for the vulcraft tree on the
     * same world and viewpoint. Vanilla's own Frustum only stores the six planes
     * for {@code isBoxInFrustum}; the custom chunk path needs the matrix form.
     *
     * <p>{@code setPosition} is called by RenderGlobal once per frame, after the
     * camera transform is on the modelview stack and before setupTerrain, which
     * is exactly where upstream VulkanMod refreshes this frustum too.
     */
    @Inject(method = "setPosition", at = @At("RETURN"))
    public void prepare(double d, double e, double f, CallbackInfo ci) {
        this.vFrustum.setCamOffset(this.x, this.y, this.z);

        MatrixState.copyModelView(this.modelView);
        MatrixState.copyProjection(this.projection);
        this.vFrustum.calculateFrustum(this.modelView, this.projection);
    }

    @Override
    public VFrustum customFrustum() {
        return vFrustum;
    }
}
