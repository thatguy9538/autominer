package com.babbur.waypointer.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;

/** Bridges Fabric world-render submission APIs across supported versions. */
public final class RenderSubmission {

    @FunctionalInterface
    public interface Geometry {
        void emit(VertexConsumer consumer, PoseStack poseStack);
    }

    private RenderSubmission() {}

    static boolean requiredBindingsAvailable() {
        return true;
    }

    public static PoseStack poseStack(WorldRenderContext context) {
        return context == null ? null : context.matrices();
    }

    public static boolean submit(WorldRenderContext context, PoseStack poseStack,
                                 RenderType renderType, Geometry geometry) {
        if (context == null || poseStack == null || renderType == null || geometry == null) {
            return false;
        }

        MultiBufferSource buffers = context.consumers();
        VertexConsumer consumer = buffers.getBuffer(renderType);
        geometry.emit(consumer, poseStack);
        if (buffers instanceof MultiBufferSource.BufferSource bufferSource) {
            bufferSource.endBatch(renderType);
        }
        return true;
    }
}
