package com.yuhan123.vulkanmod.gl;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * CPU-side S3TC (DXT1/3/5) decompression for {@code glCompressedTexImage2D}.
 *
 * <p>Vulkan can sample BC blocks directly, but the rest of the texture path
 * (the sampler flags, the RGBA8 upload contract in VkGlTexture, the shader
 * formats) is built around plain R8G8B8A8_UNORM images, and 1.12.2 mods use
 * compressed textures at GUI scale where a few milliseconds of CPU decode is
 * irrelevant. So compressed uploads are decoded here to RGBA8 and handed to
 * the normal texImage2D path.
 *
 * <p>Supported GL compressed internal formats (values hardcoded rather than
 * imported because they live in different LWJGL facade classes per version -
 * EXTTextureCompressionS3TC / GL13 / GL12):
 * <ul>
 *   <li>0x83F0 GL_COMPRESSED_RGB_S3TC_DXT1_EXT</li>
 *   <li>0x83F1 GL_COMPRESSED_RGBA_S3TC_DXT1_EXT</li>
 *   <li>0x83F2 GL_COMPRESSED_RGBA_S3TC_DXT3_EXT</li>
 *   <li>0x83F3 GL_COMPRESSED_RGBA_S3TC_DXT5_EXT</li>
 *   <li>0x84ED GL_COMPRESSED_RGB (driver-chosen; DXT1 on every desktop driver)</li>
 *   <li>0x84EE GL_COMPRESSED_RGBA (driver-chosen; DXT5 on every desktop driver)</li>
 * </ul>
 * Anything else throws - the caller (VkGlTexture) treats that like the
 * existing "Unsupported glFormat" IllegalStateException in GlUtil, i.e. a loud
 * failure rather than a silently wrong texture.
 */
public abstract class CompressedTexture {

    private static final int GL_COMPRESSED_RGB_S3TC_DXT1_EXT = 0x83F0;
    private static final int GL_COMPRESSED_RGBA_S3TC_DXT1_EXT = 0x83F1;
    private static final int GL_COMPRESSED_RGBA_S3TC_DXT3_EXT = 0x83F2;
    private static final int GL_COMPRESSED_RGBA_S3TC_DXT5_EXT = 0x83F3;
    private static final int GL_COMPRESSED_RGB = 0x84ED;
    private static final int GL_COMPRESSED_RGBA = 0x84EE;

    private static final int BLOCK_BYTES_DXT1 = 8;
    private static final int BLOCK_BYTES_DXT3 = 16;
    private static final int BLOCK_BYTES_DXT5 = 16;

    /**
     * Decodes {@code src} (compressed blocks for a {@code width x height} image)
     * into a freshly allocated RGBA8 buffer of {@code width*height*4} bytes.
     * The caller frees the returned buffer.
     */
    public static ByteBuffer decompress(int internalFormat, int width, int height, ByteBuffer src) {
        int blockBytes;
        boolean alphaMode; // DXT3 explicit alpha / DXT5 interpolated alpha
        int alphaBits;     // DXT3: 4-bit per texel; DXT5: 3-bit indices

        switch (internalFormat) {
            case GL_COMPRESSED_RGB_S3TC_DXT1_EXT, GL_COMPRESSED_RGB -> {
                blockBytes = BLOCK_BYTES_DXT1;
                alphaMode = false;
                alphaBits = 0;
            }
            case GL_COMPRESSED_RGBA_S3TC_DXT1_EXT -> {
                blockBytes = BLOCK_BYTES_DXT1;
                alphaMode = false;
                alphaBits = 0;
            }
            case GL_COMPRESSED_RGBA_S3TC_DXT3_EXT -> {
                blockBytes = BLOCK_BYTES_DXT3;
                alphaMode = true;
                alphaBits = 4;
            }
            case GL_COMPRESSED_RGBA_S3TC_DXT5_EXT, GL_COMPRESSED_RGBA -> {
                blockBytes = BLOCK_BYTES_DXT5;
                alphaMode = true;
                alphaBits = 3;
            }
            default -> throw new IllegalStateException(
                    "Unsupported compressed texture format: 0x" + Integer.toHexString(internalFormat));
        }

        final int blocksX = (width + 3) / 4;
        final int blocksY = (height + 3) / 4;
        final int expectedBytes = blocksX * blocksY * blockBytes;

        if (src == null) {
            throw new IllegalStateException("compressed texture data is null");
        }
        if (src.remaining() < expectedBytes) {
            throw new IllegalStateException(String.format(
                    "compressed texture data too small: have %d bytes, %dx%d %s needs %d",
                    src.remaining(), width, height,
                    "0x" + Integer.toHexString(internalFormat), expectedBytes));
        }

        ByteBuffer out = MemoryUtil.memAlloc(width * height * 4);
        try {
            final int[] palette = new int[4]; // 0xRRGGBB
            final int[] alpha = new int[16];

            for (int by = 0; by < blocksY; by++) {
                for (int bx = 0; bx < blocksX; bx++) {
                    if (alphaBits == 4) {
                        decodeDxt3Alpha(src, alpha);
                    } else if (alphaBits == 3) {
                        decodeDxt5Alpha(src, alpha);
                    }

                    // Colour sub-block: two RGB565 endpoints + 16 2-bit indices,
                    // exactly the DXT1 colour path. DXT3/DXT5 always use the
                    // four-colour mode (their alpha is carried separately, so the
                    // "third colour is transparent black" DXT1 case never applies).
                    int c0 = src.getShort() & 0xFFFF;
                    int c1 = src.getShort() & 0xFFFF;
                    long bits = src.getInt() & 0xFFFFFFFFL;

                    int rgb0 = rgb565(c0);
                    int rgb1 = rgb565(c1);
                    boolean dxt1 = !alphaMode;
                    boolean opaque4 = dxt1 && c0 > c1;

                    palette[0] = rgb0;
                    palette[1] = rgb1;
                    if (opaque4 || !dxt1) {
                        palette[2] = lerp23(rgb0, rgb1);
                        palette[3] = lerp13(rgb0, rgb1);
                    } else {
                        palette[2] = mid(rgb0, rgb1);
                        palette[3] = 0;
                    }

                    for (int i = 0; i < 16; i++) {
                        int texelX = bx * 4 + (i & 3);
                        int texelY = by * 4 + (i >>> 2);
                        if (texelX >= width || texelY >= height) {
                            continue; // padded edge block
                        }

                        int idx = (int) ((bits >>> (2 * i)) & 3);
                        int rgb = palette[idx];
                        int a = alphaMode
                                ? alpha[i]
                                : (dxt1 && !opaque4 && idx == 3 ? 0x00 : 0xFF);

                        int o = (texelY * width + texelX) * 4;
                        out.put(o, (byte) ((rgb >>> 16) & 0xFF));
                        out.put(o + 1, (byte) ((rgb >>> 8) & 0xFF));
                        out.put(o + 2, (byte) (rgb & 0xFF));
                        out.put(o + 3, (byte) a);
                    }
                }
            }
        } catch (Throwable t) {
            MemoryUtil.memFree(out);
            throw t;
        }

        out.position(0);
        out.limit(width * height * 4);
        return out;
    }

    /** DXT3: 16 x 4-bit alpha values, two texels per byte, LSB first. */
    private static void decodeDxt3Alpha(ByteBuffer src, int[] alpha) {
        long row = src.getLong(); // little-endian: texel0 in bits 0..3
        for (int i = 0; i < 16; i++) {
            int a4 = (int) ((row >>> (4 * i)) & 0xF);
            alpha[i] = a4 | (a4 << 4); // expand 0..15 to 0..255
        }
    }

    /** DXT5: two endpoint bytes + 16 x 3-bit indices into the 8/6-value ramp. */
    private static void decodeDxt5Alpha(ByteBuffer src, int[] alpha) {
        int a0 = src.get() & 0xFF;
        int a1 = src.get() & 0xFF;
        long bits = src.getLong(); // 48 used bits of 3-bit indices, LSB first

        int[] ramp = new int[8];
        if (a0 > a1) {
            ramp[0] = a0;
            ramp[1] = a1;
            ramp[2] = (6 * a0 + 1 * a1) / 7;
            ramp[3] = (5 * a0 + 2 * a1) / 7;
            ramp[4] = (4 * a0 + 3 * a1) / 7;
            ramp[5] = (3 * a0 + 4 * a1) / 7;
            ramp[6] = (2 * a0 + 5 * a1) / 7;
            ramp[7] = (1 * a0 + 6 * a1) / 7;
        } else {
            ramp[0] = a0;
            ramp[1] = a1;
            ramp[2] = (4 * a0 + 1 * a1) / 5;
            ramp[3] = (3 * a0 + 2 * a1) / 5;
            ramp[4] = (2 * a0 + 3 * a1) / 5;
            ramp[5] = (1 * a0 + 4 * a1) / 5;
            ramp[6] = 0;
            ramp[7] = 255;
        }

        for (int i = 0; i < 16; i++) {
            alpha[i] = ramp[(int) ((bits >>> (3 * i)) & 7)];
        }
    }

    /** RGB565 (5/6/5) -> 0xRRGGBB, expanding each channel to 8 bits. */
    private static int rgb565(int c) {
        int r5 = (c >>> 11) & 0x1F;
        int g6 = (c >>> 5) & 0x3F;
        int b5 = c & 0x1F;
        int r = (r5 << 3) | (r5 >>> 2);
        int g = (g6 << 2) | (g6 >>> 4);
        int b = (b5 << 3) | (b5 >>> 2);
        return (r << 16) | (g << 8) | b;
    }

    private static int lerp23(int a, int b) {
        return lerpChannel(a, b, 2, 1, 3);
    }

    private static int lerp13(int a, int b) {
        return lerpChannel(a, b, 1, 2, 3);
    }

    private static int lerpChannel(int a, int b, int wa, int wb, int div) {
        int ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int r = (wa * ar + wb * br + div - 1) / div;
        int g = (wa * ag + wb * bg + div - 1) / div;
        int bl = (wa * ab + wb * bb + div - 1) / div;
        return (r << 16) | (g << 8) | bl;
    }

    private static int mid(int a, int b) {
        int ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (((ar + br + 1) >> 1) << 16) | (((ag + bg + 1) >> 1) << 8) | ((ab + bb + 1) >> 1);
    }
}
