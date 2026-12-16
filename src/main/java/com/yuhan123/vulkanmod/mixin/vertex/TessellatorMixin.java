package com.yuhan123.vulkanmod.mixin.vertex;

import com.yuhan123.vulkanmod.config.VulkanModConfig;
import com.yuhan123.vulkanmod.render.PipelineManager;
import com.yuhan123.vulkanmod.render.shader.ShaderInstance;
import com.yuhan123.vulkanmod.vulkan.Renderer;
import com.yuhan123.vulkanmod.vulkan.shader.Pipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.ByteBuffer;

@Mixin(Tessellator.class)
public class TessellatorMixin {

    /** TEMP DIAGNOSTIC (TEXDIAG=1): log the image each GUI draw samples. */
    @org.spongepowered.asm.mixin.Unique
    private static final boolean TEX_DIAG = VulkanModConfig.getBool("TEXDIAG", false);
    @org.spongepowered.asm.mixin.Unique
    private static int texDiagLogged;
    @org.spongepowered.asm.mixin.Unique
    private static String texDiagScreen = "";
    @org.spongepowered.asm.mixin.Unique
    private static final boolean ORDER_DIAG = VulkanModConfig.getBool("ORDER", false);
    @org.spongepowered.asm.mixin.Unique
    private static int orderDiagCount;
    @org.spongepowered.asm.mixin.Unique
    private static String orderDiagScreen = "";
    @org.spongepowered.asm.mixin.Unique
    private static final boolean ITEM_DIAG = VulkanModConfig.getBool("ITEMDIAG", false);
    @org.spongepowered.asm.mixin.Unique
    private static int itemDiagCount;
    @org.spongepowered.asm.mixin.Unique
    private static String itemDiagScreen = "";
    @org.spongepowered.asm.mixin.Unique
    private static final boolean SKIP_DIAG = VulkanModConfig.getBool("SKIPDIAG", false);
    @org.spongepowered.asm.mixin.Unique
    private static int skipDiagCount;
    @org.spongepowered.asm.mixin.Unique
    private static final boolean POS_DIAG = VulkanModConfig.getBool("POSDIAG", false);
    @org.spongepowered.asm.mixin.Unique
    private static int posDiagCount;
    @org.spongepowered.asm.mixin.Unique
    private static String posDiagScreen = "";

//    private static int vkDrawLogs = 0;
//
    @Redirect(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldVertexBufferUploader;draw(Lnet/minecraft/client/renderer/BufferBuilder;)V"))
    public void vkDraw(WorldVertexBufferUploader uploader, BufferBuilder buffer) {
        int vertexCount = buffer.getVertexCount();
//        if (vkDrawLogs < 16 && vertexCount > 0) {
//                    vertexCount, buffer.getDrawMode(), buffer.getVertexFormat());
//            vkDrawLogs++;
//        }
        if (vertexCount <= 0)
            return;

        if (!Renderer.isRecording()) {
            if (SKIP_DIAG && skipDiagCount < 20) { skipDiagCount++; }
            return;
        }

        VertexFormat vertexFormat = buffer.getVertexFormat();
        ShaderInstance shader = PipelineManager.chooseShader(vertexFormat);

        if (shader == null || shader.getPipeline() == null) {
            if (SKIP_DIAG && skipDiagCount < 20) { skipDiagCount++; }
            return;
        }

        // Update uniforms and bind the graphics pipeline + descriptor sets
        // (ShaderInstance.apply() already uploads UBOs and binds descriptor sets)
        shader.apply();

        Renderer renderer = Renderer.getInstance();
        Pipeline pipeline = renderer.getBoundPipeline();
        if (pipeline == null) {
            if (SKIP_DIAG && skipDiagCount < 20) { skipDiagCount++; }
            return;
        }

        // TEMP DIAGNOSTIC (POSDIAG=1): what the GUI batches actually look like at
        // submit time - stride, chosen shader, and the first quad's positions.
        if (POS_DIAG) {
            final String cur = Minecraft.getMinecraft().currentScreen == null
                    ? "" : Minecraft.getMinecraft().currentScreen.getClass().getSimpleName();
            if (!cur.equals(posDiagScreen)) {
                posDiagScreen = cur;
                posDiagCount = 0;
            }
            if (!cur.isEmpty() && posDiagCount < 400) {
                posDiagCount++;
                final int stride = vertexFormat.getSize();
                final ByteBuffer db = buffer.getByteBuffer();
                final int base = 0;
                final StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(4, vertexCount); i++) {
                    final int o = base + i * stride;
                    sb.append(String.format(java.util.Locale.ROOT, " (%.1f,%.1f)",
                            db.getFloat(o), db.getFloat(o + 4)));
                }
                float minX = 1e9f, maxX = -1e9f, minY = 1e9f, maxY = -1e9f;
                float minZ = 1e9f, maxZ = -1e9f;
                for (int i = 0; i < vertexCount; i++) {
                    final int o = i * stride;
                    final float px = db.getFloat(o), py = db.getFloat(o + 4);
                    final float pz = db.getFloat(o + 8);
                    minX = Math.min(minX, px); maxX = Math.max(maxX, px);
                    minY = Math.min(minY, py); maxY = Math.max(maxY, py);
                    minZ = Math.min(minZ, pz); maxZ = Math.max(maxZ, pz);
                }
                if (maxX - minX > 100 && maxY - minY > 100) {
                    final java.nio.FloatBuffer mvpNow =
                            com.yuhan123.vulkanmod.vulkan.VRenderSystem.mvpFloatBuffer();
                }
                if (posDiagCount <= 60 || (maxX - minX > 100 && maxY - minY > 100)) {
                    final java.nio.ByteBuffer vb = buffer.getByteBuffer();
                    final StringBuilder ord = new StringBuilder();
                    for (int i = 0; i < Math.min(6, vertexCount); i++) {
                        final int o = i * stride;
                        ord.append(String.format(java.util.Locale.ROOT, " (%.0f,%.0f)",
                                vb.getFloat(o), vb.getFloat(o + 4)));
                    }
                }
            }
        }

        // TEMP DIAGNOSTIC (ORDER=1): log the pipeline sequence of a GUI frame.
        // A world pipeline appearing here (or an unexpected order) is exactly the
        // kind of thing that would paint the world over the panel.
        if (ORDER_DIAG) {
            final String curName = Minecraft.getMinecraft().currentScreen == null
                    ? ""
                    : Minecraft.getMinecraft().currentScreen.getClass().getSimpleName();
            if (!curName.equals(orderDiagScreen)) {
                orderDiagScreen = curName;
                orderDiagCount = 0;
            }
            if (!curName.isEmpty() && orderDiagCount < 220) {
                orderDiagCount++;
            }
        }

        // TEMP DIAGNOSTIC (ITEMDIAG=1): compare the item pipeline's identity and
        // MVP between the first GUI open (which renders correctly) and the
        // second (whose icons stretch into full-height bands). A different
        // pipeline instance means a bad {pipeline variant}; an identical instance
        // with a different MVP means the matrix state is wrong.
        if (ITEM_DIAG) {
            final String cur = Minecraft.getMinecraft().currentScreen == null
                    ? ""
                    : Minecraft.getMinecraft().currentScreen.getClass().getSimpleName();
            if (!cur.equals(itemDiagScreen)) {
                itemDiagScreen = cur;
                itemDiagCount = 0;
            }
        }
        if (ITEM_DIAG && Minecraft.getMinecraft().currentScreen != null
                && "item".equals(pipeline.name)) {
            final String name = Minecraft.getMinecraft().currentScreen.getClass().getSimpleName();
            if (itemDiagCount < 40) {
                itemDiagCount++;
                final java.nio.FloatBuffer m = com.yuhan123.vulkanmod.vulkan.VRenderSystem.mvpFloatBuffer();
                final java.nio.ByteBuffer db = buffer.getByteBuffer();
            }
        }

        // TEMP DIAGNOSTIC (TEXDIAG=1): identify the image a GUI draw samples.
        // Dumping the interpolated UV proved the coordinates are correct (the
        // panel paints a clean u/v gradient), yet the panel shows the world, so
        // the suspect is sampler0 itself: either a render target leaked into the
        // texture unit, or the descriptor kept a stale view.
        if (TEX_DIAG) {
            final String texDiagName = Minecraft.getMinecraft().currentScreen == null
                    ? ""
                    : Minecraft.getMinecraft().currentScreen.getClass().getSimpleName();
            if (!texDiagName.equals(texDiagScreen)) {
                texDiagScreen = texDiagName;
                texDiagLogged = 0;
            }
        }
        if (TEX_DIAG && Minecraft.getMinecraft().currentScreen != null
                && pipeline.name.startsWith("position_tex")) {
            final boolean logThis = texDiagLogged < 600;
            final com.yuhan123.vulkanmod.vulkan.texture.VulkanImage img =
                    com.yuhan123.vulkanmod.vulkan.texture.VTextureSelector.getImage(0);
            final com.yuhan123.vulkanmod.vulkan.framebuffer.Framebuffer fb =
                    renderer.getBoundFramebuffer();
            final com.yuhan123.vulkanmod.vulkan.texture.VulkanImage fbImg =
                    fb == null ? null : fb.getColorAttachment();
            if (logThis) {
                texDiagLogged++;
            }
        }

        ByteBuffer vertexData = buffer.getByteBuffer();
        vertexData.position(0);

        // Entity models are compiled into GL display lists (glNewList..glEndList)
        // via Tessellator.draw. During compilation the vertices must be captured
        // into the list so glCallList can replay them; drawing them immediately
        // would both waste work and leave the list empty (invisible entities).
        if (com.yuhan123.vulkanmod.gl.DisplayListManager.isRecordingList()) {
            com.yuhan123.vulkanmod.gl.DisplayListManager.captureDisplayListDraw(
                    vertexData, buffer.getDrawMode(), vertexFormat, vertexCount);
            return;
        }

        if (com.yuhan123.vulkanmod.render.util.FrameProfiler.entLoopOpen()) {
        }

        // TEMP DIAGNOSTIC (FBDBG=1): the falling-block report describes
        // blocks that turn sky-coloured in some chunks, normal in others, with a
        // gradient between - the classic signature of a lightmap coordinate that
        // varies with world position. Falling blocks render through the BLOCK
        // format (the same "block" pipeline as terrain chunks), whose lightmap is
        // the per-vertex UV2 element folded into vertexColor by block.vsh via
        // texture(Sampler2, (UV2+8)/256). The first pass only captured ITEM
        // draws and so never saw the falling block at all. Capture BOTH ITEM and
        // BLOCK, and for BLOCK decode the raw UV2 (little-endian shorts at byte
        // 24) so we can see whether it carries a real packed-light value or some
        // stray world coordinate. Cap 64.
        if (VulkanModConfig.getBool("FBDBG", false) && fbdbgDumps < 64
                && (vertexFormat == net.minecraft.client.renderer.vertex.DefaultVertexFormats.ITEM
                    || vertexFormat == net.minecraft.client.renderer.vertex.DefaultVertexFormats.BLOCK)) {
            fbdbgDumps++;
            final int stride = vertexFormat.getSize();
            final boolean isBlock = vertexFormat == net.minecraft.client.renderer.vertex.DefaultVertexFormats.BLOCK;
            final java.nio.FloatBuffer mvp = com.yuhan123.vulkanmod.vulkan.VRenderSystem.mvpFloatBuffer();
            final StringBuilder sb = new StringBuilder("[VKPROF] FBDBG draw #").append(fbdbgDumps)
                    .append(isBlock ? " BLOCK" : " ITEM")
                    .append(" count=").append(vertexCount)
                    .append(" stride=").append(stride)
                    .append(String.format(" mvpT=(%.1f,%.1f,%.1f)", mvp.get(12), mvp.get(13), mvp.get(14)));
            if (isBlock) {
                // BLOCK layout: Position(12) Color(4) UV0(8) UV2(4, ivec2 shorts) Normal(4) -> 32
                // UV2 carries the lightmap coords (0..240); (UV2+8)/256 is what block.vsh samples.
                final int u = (vertexData.get(25) & 0xff) << 8 | (vertexData.get(24) & 0xff);
                final int v = (vertexData.get(27) & 0xff) << 8 | (vertexData.get(26) & 0xff);
                sb.append(String.format(" uv2=(%d,%d) lmSample=(%.3f,%.3f)", u, v, (u + 8) / 256.0, (v + 8) / 256.0));
                final int cr = vertexData.get(12) & 0xff, cg = vertexData.get(13) & 0xff,
                          cb = vertexData.get(14) & 0xff, ca = vertexData.get(15) & 0xff;
                sb.append(String.format(" vColor=(%d,%d,%d,%d)", cr, cg, cb, ca));
            } else {
                sb.append(String.format(" lm=(%.1f,%.1f)", com.yuhan123.vulkanmod.vulkan.VRenderSystem.getLightmapU(),
                        com.yuhan123.vulkanmod.vulkan.VRenderSystem.getLightmapV()));
            }
            sb.append(String.format(" fog=(%.1f..%.1f)", com.yuhan123.vulkanmod.vulkan.VRenderSystem.getShaderFogStart(),
                    com.yuhan123.vulkanmod.vulkan.VRenderSystem.getShaderFogEnd()));
            final float[] col = com.yuhan123.vulkanmod.vulkan.VRenderSystem.getColor();
            sb.append(String.format(" color=(%.2f,%.2f,%.2f,%.2f)", col[0], col[1], col[2], col[3]));
            com.yuhan123.vulkanmod.VKProf.info(sb.toString());
            // first two vertices, raw 32-bit words (decode helper: pos=w0..2,
            // vColor=w3, uv0=w4..5, [BLOCK] uv2=w6, normal=w7).
            for (int vv = 0; vv < 2 && vv < vertexCount; vv++) {
                final StringBuilder vb = new StringBuilder("[VKPROF] FBDBG v").append(vv).append(':');
                for (int i = 0; i < stride / 4; i++) {
                    vb.append(String.format(" %08x", vertexData.getInt(vv * stride + i * 4)));
                }
                com.yuhan123.vulkanmod.VKProf.info(vb.toString());
            }
        }

        // CLOUD DIAGNOSTIC (CLOUDDIAG=1): clouds render through this
        // immediate path as either POSITION_TEX_COLOR (fast: one 1024-vertex
        // 16x16 grid) or POSITION_TEX_COLOR_NORMAL (fancy: many small tiles with
        // a modelview scale(12,1,12)). Both bake Vanilla's camera XZ offset into
        // the per-vertex UV. Dump the MVP translation and the first vertex's
        // position+UV so we can see (a) whether the modelview carries a
        // camera-position translate (mvpT.x/y large instead of ~0) and (b)
        // whether the captured UV still has Vanilla's offset. Capped at 16 dumps.
        // TEMP TRACER: which vertex formats actually reach the draw path, and at
        // what size? Large batches only (GUI/text/panorama are 4-vertex draws),
        // capped, so this cannot flood. Fast clouds are a 1024-vertex
        // POSITION_TEX_COLOR draw; if nothing near that size shows up, the cloud
        // pass is not reaching Tessellator.draw at all and the problem is upstream
        // of the vertex data.
        // PARTICLEDIAG: the particle vsh samples slot 2 (lightmap) with per-vertex
        // UV2. If slot 2 is not the 16x16 lightmap at particle draw time the sample
        // lands in a random atlas pixel -> black quads / item textures on screen.
        if (com.yuhan123.vulkanmod.config.VulkanModConfig.getBool("PARTICLEDIAG", false)
                && cloudDiagDumps < 24 && vertexCount >= 256) {
            cloudDiagDumps++;
            com.yuhan123.vulkanmod.vulkan.texture.VulkanImage slot0 =
                    com.yuhan123.vulkanmod.vulkan.texture.VTextureSelector.getImage(0);
            com.yuhan123.vulkanmod.vulkan.texture.VulkanImage slot2 =
                    com.yuhan123.vulkanmod.vulkan.texture.VTextureSelector.getImage(2);
            final java.nio.ByteBuffer pdb = buffer.getByteBuffer();
            pdb.position(0);
        }
        if (cloudDiagDumps < 24 && vertexCount >= 256) {
            cloudDiagDumps++;
            final java.nio.FloatBuffer mvp = com.yuhan123.vulkanmod.vulkan.VRenderSystem.mvpFloatBuffer();
            double camX = Double.NaN, camZ = Double.NaN;
            final net.minecraft.entity.Entity cam = Minecraft.getMinecraft().getRenderViewEntity();
            if (cam != null) {
                camX = cam.posX;
                camZ = cam.posZ;
            }
            final int stride = vertexFormat.getSize();
            final float u0 = vertexData.getFloat(12);
            final float v0 = vertexData.getFloat(16);
            vertexData.position(0);
        }

        Renderer.getDrawer().draw(vertexData, buffer.getDrawMode(), vertexFormat, vertexCount);
    }

    private static int fbdbgDumps = 0;

    /**
     * CLOUD DIAGNOSTIC (CLOUDDIAG=1): confirm whether the cloud draw's
     * modelview carries a camera-position translate and whether the captured UV
     * still carries Vanilla's camera offset. Catches both fast clouds
     * (POSITION_TEX_COLOR, 1024 verts) and fancy clouds (POSITION_TEX_COLOR_NORMAL).
     */
    private static int cloudDiagDumps = 0;

    /** CPU-side lightmap pixels (EntityRenderer.lightmapTexture's int[]), fetched once. */
    private static int[] lightmapTexels;

    /**
     * The three fields this walks are private/final in vanilla; they are read
     * through the accessor mixins {@code MinecraftAccessor},
     * {@code EntityRendererAccessor} and {@code DynamicTextureAccessor}, whose
     * targets are remapped via {@code vulcraft.mixin-refmap.json}.
     *
     * <p>Access Transformer would be the natural tool here, but Unimined's
     * cleanroom AT route resolves {@code top.outlands:accesstransformers:8.3.0},
     * which is not published in any repository, so it cannot be built.
     *
     * <p>This used to walk the field chain with {@code getDeclaredField}. That
     * cost three reflective lookups plus {@code setAccessible} and, worse, keyed
     * off MCP names: reobfuscation renames those members, so in the exported jar
     * every lookup threw NoSuchFieldException and this silently handed back an
     * empty array instead of the lightmap.
     */
    private static int[] lightmapTexels() {
        if (lightmapTexels != null) {
            return lightmapTexels;
        }
        try {
            // Field access through accessor mixins (remapped by the refmap), not
            // reflection: no getDeclaredField lookup, no setAccessible, and no
            // MCP-name dependency to break once the jar is reobfuscated.
            EntityRenderer er = ((com.yuhan123.vulkanmod.mixin.MinecraftAccessor)
                    Minecraft.getMinecraft()).getEntityRenderer();
            DynamicTexture tex = ((com.yuhan123.vulkanmod.mixin.EntityRendererAccessor) er).getLightmapTexture();
            lightmapTexels = ((com.yuhan123.vulkanmod.mixin.texture.DynamicTextureAccessor) tex)
                    .getDynamicTextureData();
        } catch (Throwable t) {
            com.yuhan123.vulkanmod.VKProf.info("[VKPROF] FBDBG lightmap fetch failed: {}", t.toString());
            lightmapTexels = new int[0];
        }
        return lightmapTexels;
    }
}
