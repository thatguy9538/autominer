package com.babbur.waypointer.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minecraft 1.21.10 port helper. In 1.21.11 every line vertex carries its own width
 * ({@code VertexConsumer.setLineWidth}); in 1.21.10 the width belongs to the render type.
 * Line geometry is recorded here (already transformed by the pose, as the vertex consumer
 * receives it), grouped by width, and then replayed into one width-specific render type per group.
 */
final class LineRecorder implements VertexConsumer {

    private static final class Batch {
        float[] data = new float[10 * 64];
        int size;

        void add(float x, float y, float z, int argb, float nx, float ny, float nz) {
            if (size + 7 > data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
            data[size++] = x;
            data[size++] = y;
            data[size++] = z;
            data[size++] = Float.intBitsToFloat(argb);
            data[size++] = nx;
            data[size++] = ny;
            data[size++] = nz;
        }
    }

    private final Map<Float, Batch> batches = new LinkedHashMap<>();
    private float width = 1f;
    // the vertex being built
    private boolean open;
    private float x, y, z, nx, ny = 1f, nz;
    private int argb = 0xFFFFFFFF;

    /** Sets the width for the next vertices, if this consumer is a recorder (no-op otherwise). */
    static void width(VertexConsumer c, float w) {
        if (c instanceof LineRecorder r) r.width = w;
    }

    private void flush() {
        if (!open) return;
        batches.computeIfAbsent(width, k -> new Batch()).add(x, y, z, argb, nx, ny, nz);
        open = false;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        flush();
        this.x = x;
        this.y = y;
        this.z = z;
        this.argb = 0xFFFFFFFF;
        this.nx = 0f;
        this.ny = 1f;
        this.nz = 0f;
        open = true;
        return this;
    }

    @Override
    public VertexConsumer setColor(int r, int g, int b, int a) {
        argb = (a & 0xFF) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | (b & 0xFF);
        return this;
    }

    @Override
    public VertexConsumer setColor(int argb) {
        this.argb = argb;
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        nx = x;
        ny = y;
        nz = z;
        return this;
    }

    /** Draws everything recorded into width-specific variants of {@code base}. */
    void replay(MultiBufferSource buffers, RenderType base) {
        flush();
        for (Map.Entry<Float, Batch> e : batches.entrySet()) {
            RenderType type = WaypointerRenderPipelines.lineTypeWithWidth(base, e.getKey());
            VertexConsumer out = buffers.getBuffer(type);
            Batch b = e.getValue();
            for (int i = 0; i + 7 <= b.size; i += 7) {
                out.addVertex(b.data[i], b.data[i + 1], b.data[i + 2])
                        .setColor(Float.floatToRawIntBits(b.data[i + 3]))
                        .setNormal(b.data[i + 4], b.data[i + 5], b.data[i + 6]);
            }
            if (buffers instanceof MultiBufferSource.BufferSource bufferSource) bufferSource.endBatch(type);
        }
        batches.clear();
    }
}
