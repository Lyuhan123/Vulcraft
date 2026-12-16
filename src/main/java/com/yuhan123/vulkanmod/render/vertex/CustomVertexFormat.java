package com.yuhan123.vulkanmod.render.vertex;

import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.client.renderer.vertex.VertexFormatElement;

/**
 * Terrain vertex layouts.
 *
 * <p>The compressed layout is 16 bytes / vertex and matches
 * {@link VertexBuilder.CompressedVertexBuilder} byte for byte:
 * <pre>
 *   +0  position : 4 x short (x, y, z, packed light)
 *   +8  uv       : 2 x ushort
 *   +12 color    : 4 x ubyte  (RGBA)
 * </pre>
 *
 * <p>The four position components are deliberate: {@code GraphicsPipeline}
 * maps a SHORT {@code POSITION} element to {@code VK_FORMAT_R16G16B16A16_SINT}
 * and advances 8 bytes, and the terrain shader declares
 * {@code layout(location = 0) in ivec4 Position} using {@code Position.a}
 * as the lightmap coordinate.
 */
public class CustomVertexFormat {

    private static final VertexFormatElement POSITION_4SH =
            new VertexFormatElement(0, VertexFormatElement.EnumType.SHORT, VertexFormatElement.EnumUsage.POSITION, 4);
    private static final VertexFormatElement UV_2US =
            new VertexFormatElement(0, VertexFormatElement.EnumType.USHORT, VertexFormatElement.EnumUsage.UV, 2);
    private static final VertexFormatElement COLOR_4UB =
            new VertexFormatElement(0, VertexFormatElement.EnumType.UBYTE, VertexFormatElement.EnumUsage.COLOR, 4);

    public static final VertexFormat COMPRESSED_TERRAIN = new VertexFormat();

    /** Fallback layout, 32 bytes / vertex, used when compression is disabled. */
    public static final VertexFormat DEFAULT_TERRAIN = new VertexFormat();

    static {
        COMPRESSED_TERRAIN.addElement(POSITION_4SH);
        COMPRESSED_TERRAIN.addElement(UV_2US);
        COMPRESSED_TERRAIN.addElement(COLOR_4UB);

        DEFAULT_TERRAIN.addElement(new VertexFormatElement(0, VertexFormatElement.EnumType.FLOAT, VertexFormatElement.EnumUsage.POSITION, 3));
        DEFAULT_TERRAIN.addElement(new VertexFormatElement(0, VertexFormatElement.EnumType.UBYTE, VertexFormatElement.EnumUsage.COLOR, 4));
        DEFAULT_TERRAIN.addElement(new VertexFormatElement(0, VertexFormatElement.EnumType.FLOAT, VertexFormatElement.EnumUsage.UV, 2));
        DEFAULT_TERRAIN.addElement(new VertexFormatElement(1, VertexFormatElement.EnumType.USHORT, VertexFormatElement.EnumUsage.UV, 2));
        DEFAULT_TERRAIN.addElement(new VertexFormatElement(0, VertexFormatElement.EnumType.INT, VertexFormatElement.EnumUsage.NORMAL, 1));
    }
}
