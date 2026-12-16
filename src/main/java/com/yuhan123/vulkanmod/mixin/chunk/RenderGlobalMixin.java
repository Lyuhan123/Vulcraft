package com.yuhan123.vulkanmod.mixin.chunk;

import com.llamalad7.mixinextras.sugar.Local;
import com.yuhan123.vulkanmod.render.chunk.WorldRenderer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.List;

@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    @Shadow
    @Final
    private Minecraft mc;
    @Shadow
    @Final
    private RenderManager renderManager;

    @Shadow
    protected abstract boolean isOutlineActive(Entity entityIn, Entity viewer, ICamera camera);

    @Shadow
    private WorldClient world;
    @Shadow
    private int countEntitiesRendered;
    private WorldRenderer worldRenderer;

    private List<Entity>[] collectedEntities;


    @Inject(method = "<init>", at = @At("RETURN"))
    public void init(CallbackInfo ci) {
        worldRenderer = WorldRenderer.init();
    }

    @Overwrite
    public void setupTerrain(Entity viewEntity, double partialTicks, ICamera camera, int frameCount, boolean playerSpectator) {
        worldRenderer.setupRenderer(viewEntity, partialTicks, camera, false, playerSpectator);
    }

    @Overwrite
    public int renderBlockLayer(BlockRenderLayer blockLayerIn, double partialTicks, int pass, Entity entityIn) {
        worldRenderer.renderSectionLayer(blockLayerIn, partialTicks, entityIn);
        // Vanilla uses the return value as "did anything render"; the terrain is now
        // owned by the Vulkan section renderer, so report the visible section count.
        return worldRenderer.getVisibleSectionsCount();
    }

    /**
     * Entity pass.
     *
     * <p>{@code renderEntities} builds its two loops from {@code renderInfos}, which
     * only vanilla {@code setupTerrain} ever fills - and that method is overwritten
     * above, so with the vanilla loop alone every entity and block entity is
     * silently dropped. The mod's own traversal takes the loop's place here.
     *
     * <p>Anchor: the pooled BlockPos retained just before the loop body. It is the
     * one call site that sits AFTER {@code cacheActiveRenderInfo}/{@code
     * setRenderPosition}/{@code enableLightmap} and after the weather pass, i.e.
     * exactly where vanilla starts drawing sections' entities - so the render
     * manager already carries the right translation and the lightmap texture is
     * armed. Anchoring on the Loop's {@code Profiler.endStartSection("entities")}
     * instead would collide with the @Redirect the entity-walk mixin installs on
     * that same invoke.
     */
    @Inject(method = "renderEntities", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;", ordinal = 0))
    private void renderEntities(Entity renderViewEntity, ICamera camera, float partialTicks, CallbackInfo ci,
                                @Local(ordinal = 1) List<Entity> outlineEntityList,
                                @Local(ordinal = 2) List<Entity> multipassEntityList,
                                @Local(ordinal = 0) double renderViewX,
                                @Local(ordinal = 1) double renderViewY,
                                @Local(ordinal = 2) double renderViewZ) {
        int pass = net.minecraftforge.client.MinecraftForgeClient.getRenderPass();
        if (pass == 0 || collectedEntities == null) {

            collectedEntities = worldRenderer.getLoadedEntities();
        }
        EntityPlayerSP player = this.mc.player;
        BlockPos.MutableBlockPos entityBlockPos = new BlockPos.MutableBlockPos();
        // Apply entity distance scaling
        Entity.setRenderDistanceWeight(MathHelper.clamp((double)this.mc.gameSettings.renderDistanceChunks / 8.0D, 1.0D, 2.5D) * 1);

        worldRenderer.collectEntities();
        for (Entity entity : collectedEntities[pass]) {
            // Do regular vanilla checks for visibility
            if(!this.renderManager.shouldRender(entity, camera, renderViewX, renderViewY, renderViewZ) && !entity.isRidingOrBeingRiddenBy(player)) {
                continue;
            }

            // Check if any corners of the bounding box are in a visible subchunk
//            if(!worldRenderer.isEntityVisible(entity)) {
//                continue;
//            }

            boolean isSleeping = renderViewEntity instanceof EntityLivingBase && ((EntityLivingBase) renderViewEntity).isPlayerSleeping();

            if ((entity != renderViewEntity || this.mc.gameSettings.thirdPersonView != 0 || isSleeping)
                    && (entity.posY < 0.0D || entity.posY >= 256.0D || this.world.isBlockLoaded(entityBlockPos.setPos(entity))))
            {
                ++this.countEntitiesRendered;
                this.renderManager.renderEntityStatic(entity, partialTicks, false);

                if (this.isOutlineActive(entity, renderViewEntity, camera))
                {
                    outlineEntityList.add(entity);
                }

                if (this.renderManager.isRenderMultipass(entity)) {
                    multipassEntityList.add(entity);
                }
            }
        }
        worldRenderer.collectBlockEntities(camera, partialTicks,
                net.minecraftforge.client.MinecraftForgeClient.getRenderPass());
    }

    @Inject(method = "setWorldAndLoadRenderers", at = @At("RETURN"))
    public void setWorld(@Nullable WorldClient worldClientIn, CallbackInfo ci) {
        worldRenderer.setLevel(worldClientIn);
    }

    @Inject(method = "loadRenderers", at = @At("RETURN"))
    public void allChanged(CallbackInfo ci) {
        worldRenderer.allChanged();
    }

    /**
     * Vanilla chunk rebuilds are bypassed (renderBlockLayer is overwritten), so the
     * Vulkan section grid has to be told about block changes itself.
     */
    @Inject(method = "notifyBlockUpdate", at = @At("RETURN"))
    public void onBlockUpdate(World worldIn, BlockPos pos, IBlockState oldState, IBlockState newState, int flags, CallbackInfo ci) {
        worldRenderer.setSectionDirty(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4, true);
    }

    @Inject(method = "markBlockRangeForRenderUpdate", at = @At("RETURN"))
    public void onBlockRangeUpdate(int x1, int y1, int z1, int x2, int y2, int z2, CallbackInfo ci) {
        for (int secX = x1 >> 4; secX <= x2 >> 4; secX++) {
            for (int secY = y1 >> 4; secY <= y2 >> 4; secY++) {
                for (int secZ = z1 >> 4; secZ <= z2 >> 4; secZ++) {
                    worldRenderer.setSectionDirty(secX, secY, secZ, true);
                }
            }
        }
    }
}
