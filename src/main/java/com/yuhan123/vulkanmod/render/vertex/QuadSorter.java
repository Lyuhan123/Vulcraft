package com.yuhan123.vulkanmod.render.vertex;

import com.yuhan123.vulkanmod.render.util.SortUtil;
import com.yuhan123.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

public class QuadSorter {

    private Vector3f[] sortingPoints;
    private float sortX = Float.NaN;
    private float sortY = Float.NaN;
    private float sortZ = Float.NaN;
    private boolean indexOnly;

    private VertexFormat format;
    private int vertexCount;
    private int indexCount;

    private float[] distances;
    private int[] sortingPointsIndices;

    public void setQuadSortOrigin(float x, float y, float z) {
        this.sortX = x;
        this.sortY = y;
        this.sortZ = z;
    }

    public SortState getSortState() {
        return new SortState(this.vertexCount, this.sortingPoints, this.distances, this.sortingPointsIndices);
    }

    public void restoreSortState(SortState sortState) {
        this.vertexCount = sortState.vertexCount;
        this.sortingPoints = sortState.sortingPoints;
        this.distances = sortState.distances;
        this.sortingPointsIndices = sortState.sortingPointsIndices;

        this.indexOnly = true;
    }

    public void setupQuadSortingPoints(long bufferPtr, int vertexCount, VertexFormat format) {
        this.vertexCount = vertexCount;
        int pointCount = vertexCount / 4;
        Vector3f[] sortingPoints = new Vector3f[pointCount];

        int vertexSize = format.getSize();
        int quadStride = vertexSize * 4;
        int offset = vertexSize * 2;

        if (format == CustomVertexFormat.COMPRESSED_TERRAIN) {
            final float invConv = 1.0f / VertexBuilder.CompressedVertexBuilder.POS_CONV_MUL;
            final float convOffset = -VertexBuilder.CompressedVertexBuilder.POS_OFFSET;

            for (int m = 0; m < pointCount; ++m) {
                long ptr = bufferPtr + (long) m * quadStride;

                short x0 = MemoryUtil.memGetShort(ptr + 0);
                short y0 = MemoryUtil.memGetShort(ptr + 2);
                short z0 = MemoryUtil.memGetShort(ptr + 4);
                short x2 = MemoryUtil.memGetShort(ptr + offset + 0);
                short y2 = MemoryUtil.memGetShort(ptr + offset + 2);
                short z2 = MemoryUtil.memGetShort(ptr + offset + 4);

                float xa = (x0 + x2) * invConv * 0.5f + convOffset;
                float ya = (y0 + y2) * invConv * 0.5f + convOffset;
                float za = (z0 + z2) * invConv * 0.5f + convOffset;
                sortingPoints[m] = new Vector3f(xa, ya, za);
            }
        } else {
            for (int m = 0; m < pointCount; ++m) {
                long ptr = bufferPtr + (long) m * quadStride;

                float x0 = MemoryUtil.memGetFloat(ptr + 0);
                float y0 = MemoryUtil.memGetFloat(ptr + 4);
                float z0 = MemoryUtil.memGetFloat(ptr + 8);
                float x2 = MemoryUtil.memGetFloat(ptr + offset + 0);
                float y2 = MemoryUtil.memGetFloat(ptr + offset + 4);
                float z2 = MemoryUtil.memGetFloat(ptr + offset + 8);

                float q = (x0 + x2) * 0.5f;
                float r = (y0 + y2) * 0.5f;
                float s = (z0 + z2) * 0.5f;
                sortingPoints[m] = new Vector3f(q, r, s);
            }
        }

        this.sortingPoints = sortingPoints;
        this.distances = new float[pointCount];
        this.sortingPointsIndices = new int[pointCount];
    }

    public void putSortedQuadIndices(TerrainBufferBuilder bufferBuilder, IndexBuffer.IndexType indexType) {
        float[] distances = this.distances;
        int[] sortingPointsIndices = this.sortingPointsIndices;

        for (int i = 0; i < this.sortingPoints.length; sortingPointsIndices[i] = i++) {
            float dx = this.sortingPoints[i].x() - this.sortX;
            float dy = this.sortingPoints[i].y() - this.sortY;
            float dz = this.sortingPoints[i].z() - this.sortZ;
            distances[i] = dx * dx + dy * dy + dz * dz;
        }

        SortUtil.mergeSort(sortingPointsIndices, distances);

        long ptr = bufferBuilder.getPtr();

        this.writeIndices(sortingPointsIndices, ptr, indexType);
    }

    public void putSortedQuadIndices(TerrainBuilder bufferBuilder, IndexBuffer.IndexType indexType) {
        float[] distances = new float[this.sortingPoints.length];
        int[] sortingPoints = new int[this.sortingPoints.length];

        for (int i = 0; i < this.sortingPoints.length; sortingPoints[i] = i++) {
            float dx = this.sortingPoints[i].x() - this.sortX;
            float dy = this.sortingPoints[i].y() - this.sortY;
            float dz = this.sortingPoints[i].z() - this.sortZ;
            distances[i] = dx * dx + dy * dy + dz * dz;
        }

        SortUtil.mergeSort(sortingPoints, distances);

        this.writeIndices(sortingPoints, bufferBuilder.indexBufferPtr, indexType);
    }

    private void writeIndices(int[] sortedQuads, long ptr, IndexBuffer.IndexType indexType) {
        final int size = indexType.size;
        final int stride = 4; // 4 vertices in a quad

        for (int quadIndex : sortedQuads) {
            final int baseVertex = quadIndex * stride;

            int[] indices = {baseVertex, baseVertex + 1, baseVertex + 2,
                    baseVertex + 2, baseVertex + 3, baseVertex};

            for (int index : indices) {
                if (size == 2) {
                    MemoryUtil.memPutShort(ptr, (short) index);
                } else {
                    MemoryUtil.memPutInt(ptr, index);
                }
                ptr += size;
            }
        }
    }

    public void reset() {
        this.vertexCount = 0;
    }

    public int getVertexCount() {
        return vertexCount;
    }

    public int getIndexCount() {
        return indexCount;
    }

    public static class SortState {
        final int vertexCount;

        public int vertexCount() {
            return this.vertexCount;
        }

        final Vector3f[] sortingPoints;
        final float[] distances;
        final int[] sortingPointsIndices;

        SortState(int vertexCount, Vector3f[] sortingPoints, float[] distances, int[] sortingPointsIndices) {
            this.vertexCount = vertexCount;
            this.sortingPoints = sortingPoints;
            this.distances = distances;
            this.sortingPointsIndices = sortingPointsIndices;
        }
    }
}
