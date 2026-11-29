package com.babbur.waypointer.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.babbur.waypointer.Waypointer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Custom render pipelines for Waypointer.
 *
 * <p>Vanilla's stock pipelines (e.g. {@code RenderTypes.lines()}) use
 * {@code LEQUAL_DEPTH_TEST} so geometry occludes behind terrain. Waypoint
 * overlays intentionally pierce terrain so markers remain usable through caves
 * and walls.
 *
 * <p>We reuse the private {@code *_SNIPPET} base pipelines (exposed via
 * access widener) to inherit the correct shader + vertex format, then flip
 * depth testing off and -- for filled boxes -- force translucent blending.
 *
 * <p>Pipelines are built lazily because {@link RenderPipelines} static init
 * has to finish before we derive new pipelines from its snippets.
 *
 * <p>Minecraft 1.21.10 port: render types are built with 1.21.10's
 * {@code CompositeState} instead of 1.21.11's {@code RenderSetup}, and line
 * width is a per-render-type state (1.21.11 stores it per vertex), so each
 * line pipeline has one render type per width; see {@link RenderSubmission}.
 */
public final class WaypointerRenderPipelines {

    private static RenderType linesThroughWalls;
    private static RenderPipeline linesThroughWallsPipeline;
    private static RenderPipeline linesDepthTestedPipeline;
    private static final Map<Long, RenderType> lineTypesByWidth = new HashMap<>();
    private static RenderType quadsThroughWalls;
    private static RenderType linesDepthTested;
    private static RenderType quadsDepthTested;
    private static RenderType beaconBeamThroughWalls;
    private static RenderType beaconBeamDepthTested;
    private static RenderPipeline paintedQuadsThroughWallsPipeline;
    private static RenderPipeline paintedQuadsDepthTestedPipeline;
    private static final DepthTestFunction NO_DEPTH_TEST = DepthTestFunction.NO_DEPTH_TEST;
    private static final DepthTestFunction DEPTH_TESTED = DepthTestFunction.LEQUAL_DEPTH_TEST;

    private WaypointerRenderPipelines() {}

    private static RenderType create(String name, RenderPipeline pipeline, boolean sortOnUpload,
                                     RenderType.CompositeState state) {
        return RenderType.create(name, RenderType.TRANSIENT_BUFFER_SIZE, false, sortOnUpload, pipeline, state);
    }

    private static RenderType.CompositeState plainState() {
        return RenderType.CompositeState.builder().createCompositeState(false);
    }

    private static RenderType.CompositeState texturedState(ResourceLocation texture) {
        return RenderType.CompositeState.builder()
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false))
                .createCompositeState(false);
    }

    /** True for the two base line types, whose vertices carry a width. */
    static boolean isLineType(RenderType type) {
        return type != null && (type == linesThroughWalls || type == linesDepthTested);
    }

    /** The variant of a base line type drawn at this width (in pixels, like 1.21.11's per-vertex width). */
    static RenderType lineTypeWithWidth(RenderType base, float width) {
        boolean depth = base == linesDepthTested;
        float w = Math.max(0.25f, Math.round(width * 4f) / 4f);
        long key = ((long) Float.floatToIntBits(w) << 1) | (depth ? 1L : 0L);
        return lineTypesByWidth.computeIfAbsent(key, k -> create(
                "waypointer_lines_" + (depth ? "depth_tested_" : "through_walls_") + w,
                depth ? linesDepthTestedPipeline : linesThroughWallsPipeline, false,
                RenderType.CompositeState.builder()
                        .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(w)))
                        .createCompositeState(false)));
    }

    /** Opaque lines that ignore the depth buffer -- visible through terrain. */
    public static RenderType linesThroughWalls() {
        if (linesThroughWalls == null) linesThroughWalls = buildLinesType();
        return linesThroughWalls;
    }

    /**
     * Translucent coloured quads that ignore the depth buffer. Used by the
     * filled box style so the cube fill reads through terrain the same way
     * the line outline does.
     */
    public static RenderType quadsThroughWalls() {
        if (quadsThroughWalls == null) quadsThroughWalls = buildQuadsType();
        return quadsThroughWalls;
    }

    public static RenderType linesDepthTested() {
        if (linesDepthTested == null) linesDepthTested = buildDepthTestedLinesType();
        return linesDepthTested;
    }

    public static RenderType quadsDepthTested() {
        if (quadsDepthTested == null) quadsDepthTested = buildDepthTestedQuadsType();
        return quadsDepthTested;
    }

    public static RenderType beaconBeamThroughWalls() {
        if (beaconBeamThroughWalls == null) {
            beaconBeamThroughWalls = buildBeaconBeamType(
                    "waypointer_beacon_beam_through_walls",
                    "beacon_beam_through_walls",
                    NO_DEPTH_TEST);
        }
        return beaconBeamThroughWalls;
    }

    public static RenderType beaconBeamDepthTested() {
        if (beaconBeamDepthTested == null) {
            beaconBeamDepthTested = buildBeaconBeamType(
                    "waypointer_beacon_beam_depth_tested",
                    "beacon_beam_depth_tested",
                    DEPTH_TESTED);
        }
        return beaconBeamDepthTested;
    }

    /** Textured translucent quads for a waypoint paint atlas. */
    public static RenderType paintedQuads(ResourceLocation texture, boolean depthTested) {
        RenderPipeline pipeline = depthTested
                ? paintedQuadsDepthTestedPipeline()
                : paintedQuadsThroughWallsPipeline();
        return create("waypointer_painted_quads_"
                + (depthTested ? "depth_" : "through_")
                + Integer.toUnsignedString(texture.hashCode()), pipeline, true, texturedState(texture));
    }

    private static RenderType buildLinesType() {
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, "lines_through_walls"))
                .withDepthTestFunction(NO_DEPTH_TEST)
                .withDepthWrite(false)
                .build();
        linesThroughWallsPipeline = pipeline;
        return create("waypointer_lines_through_walls", pipeline, false, plainState());
    }

    private static RenderPipeline paintedQuadsThroughWallsPipeline() {
        if (paintedQuadsThroughWallsPipeline == null) {
            paintedQuadsThroughWallsPipeline = buildPaintedQuadsPipeline(
                    "painted_quads_through_walls", NO_DEPTH_TEST);
        }
        return paintedQuadsThroughWallsPipeline;
    }

    private static RenderPipeline paintedQuadsDepthTestedPipeline() {
        if (paintedQuadsDepthTestedPipeline == null) {
            paintedQuadsDepthTestedPipeline = buildPaintedQuadsPipeline(
                    "painted_quads_depth_tested", DEPTH_TESTED);
        }
        return paintedQuadsDepthTestedPipeline;
    }

    private static RenderPipeline buildPaintedQuadsPipeline(String path,
                                                             DepthTestFunction depthState) {
        return RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, path))
                .withDepthTestFunction(depthState)
                .withDepthWrite(false)
                .withBlend(BlendFunction.TRANSLUCENT)
                .withCull(false)
                .build();
    }

    private static RenderType buildQuadsType() {
        // DEBUG_FILLED_SNIPPET is the shared base vanilla uses for DEBUG_FILLED_BOX
        // / DEBUG_QUADS -- POSITION_COLOR vertex format, position_color shader.
        // We layer translucent blending on top (the snippet is opaque) and disable
        // the depth test/write so the fill is visible through walls like the lines.
        // Backface culling also stays off because emitFilledBox emits all six faces
        // in a single winding; culling would make back faces pop out when looking
        // around the cube.
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, "quads_through_walls"))
                .withDepthTestFunction(NO_DEPTH_TEST)
                .withDepthWrite(false)
                .withBlend(BlendFunction.TRANSLUCENT)
                .withCull(false)
                .build();
        return create("waypointer_quads_through_walls", pipeline, false, plainState());
    }

    private static RenderType buildDepthTestedLinesType() {
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, "lines_depth_tested"))
                .withDepthTestFunction(DEPTH_TESTED)
                .withDepthWrite(false)
                .build();
        linesDepthTestedPipeline = pipeline;
        return create("waypointer_lines_depth_tested", pipeline, false, plainState());
    }

    private static RenderType buildBeaconBeamType(String renderTypeName,
                                                   String pipelinePath,
                                                   DepthTestFunction depthState) {
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, pipelinePath))
                .withDepthTestFunction(depthState)
                .withDepthWrite(false)
                .withBlend(BlendFunction.TRANSLUCENT)
                .withCull(false)
                .build();
        return create(renderTypeName, pipeline, true, texturedState(BeaconRenderer.BEAM_LOCATION));
    }

    private static RenderType buildDepthTestedQuadsType() {
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath(Waypointer.MOD_ID, "quads_depth_tested"))
                .withDepthTestFunction(DEPTH_TESTED)
                .withDepthWrite(false)
                .withBlend(BlendFunction.TRANSLUCENT)
                .withCull(false)
                .build();
        return create("waypointer_quads_depth_tested", pipeline, false, plainState());
    }

}
