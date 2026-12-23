package com.example.ghostbot.v5;

import net.minecraft.block.*;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.block.ShapeContext;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * How V5's pathfinder sees each block: a set of flags per block state.
 *
 * <p>Ported from V5Loader's {@code NativeStateEncoder.kt} and {@code common.hpp}
 * (https://github.com/V5-Client/V5Loader, GPL-3.0, by the V5 contributors), with
 * the Mojang class names changed to Yarn's. Only the walking flags are kept
 * (no etherwarp flags).
 */
public final class V5Blocks {

    private V5Blocks() {
    }

    public static final int PASSABLE = 1;
    public static final int SOLID = 1 << 1;
    public static final int PASSABLE_FLY = 1 << 2;
    public static final int BLOCKING_WALL = 1 << 3;
    public static final int FLUID = 1 << 4;
    public static final int SLAB_BOTTOM = 1 << 5;
    public static final int SLAB_TOP = 1 << 6;
    public static final int FENCE_LIKE = 1 << 7;
    public static final int STAIRS_BOTTOM = 1 << 8;
    public static final int CARPET_LIKE = 1 << 9;

    public static final int AIR = PASSABLE | PASSABLE_FLY;

    private static final Map<BlockState, Integer> CACHE = new IdentityHashMap<>();

    /** Flags of the block at (x, y, z); an unloaded chunk counts as a wall you can't stand on. */
    public static int at(World world, BlockPos.Mutable m, int x, int y, int z) {
        if (y < world.getBottomY()) return 0;
        if (y > world.getTopYInclusive()) return AIR;
        if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return BLOCKING_WALL;
        m.set(x, y, z);
        return of(world.getBlockState(m));
    }

    public static int of(BlockState state) {
        Integer cached = CACHE.get(state);
        if (cached != null) return cached;
        int f = compute(state);
        CACHE.put(state, f);
        return f;
    }

    private static int compute(BlockState state) {
        if (state.isAir()) return AIR;
        int flags = 0;
        Block block = state.getBlock();
        VoxelShape shape = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent());

        if (!state.getFluidState().isEmpty()) flags |= FLUID;
        if (block instanceof CarpetBlock) return flags | PASSABLE | PASSABLE_FLY | CARPET_LIKE;
        if (block instanceof AbstractSkullBlock) return flags | PASSABLE | PASSABLE_FLY;
        // open doors and trapdoors: you walk through them
        if ((block instanceof DoorBlock && state.get(DoorBlock.OPEN)) || (block instanceof TrapdoorBlock && state.get(TrapdoorBlock.OPEN))) {
            return flags | PASSABLE | PASSABLE_FLY;
        }
        if (block instanceof FenceGateBlock && state.get(FenceGateBlock.OPEN)) return flags | PASSABLE | PASSABLE_FLY;

        boolean passThrough = block instanceof SlabBlock || block instanceof StairsBlock || block instanceof DoorBlock
                || block instanceof TrapdoorBlock || block instanceof TorchBlock || block instanceof SignBlock
                || block instanceof WallSignBlock || block instanceof PlantBlock || block instanceof AbstractRailBlock
                || block instanceof VineBlock || block instanceof LadderBlock || block instanceof SnowBlock
                || block instanceof AbstractPressurePlateBlock || block instanceof ButtonBlock
                || block instanceof RedstoneWireBlock || block instanceof LeverBlock || block instanceof BannerBlock
                || block instanceof WallBannerBlock || block instanceof TripwireBlock || block instanceof TripwireHookBlock;

        if (block instanceof FenceBlock || block instanceof FenceGateBlock || block instanceof WallBlock) {
            flags |= SOLID | BLOCKING_WALL | FENCE_LIKE;
        }

        if (block instanceof SlabBlock) {
            flags |= SOLID;
            SlabType t = state.get(SlabBlock.TYPE);
            if (t == SlabType.BOTTOM) flags |= SLAB_BOTTOM;
            else if (t == SlabType.TOP) flags |= SLAB_TOP | BLOCKING_WALL;
            else flags |= BLOCKING_WALL;
        } else if (block instanceof StairsBlock) {
            flags |= SOLID;
            if (state.get(StairsBlock.HALF) == BlockHalf.BOTTOM) flags |= STAIRS_BOTTOM;
        } else if (shape.isEmpty()) {
            flags |= PASSABLE;
        } else {
            flags |= SOLID;
            Box box = shape.getBoundingBox();
            if (box.maxY - box.minY >= 0.5 && !passThrough) flags |= BLOCKING_WALL;
        }
        if ((flags & (PASSABLE | CARPET_LIKE)) != 0) flags |= PASSABLE_FLY;
        return flags;
    }

    public static boolean has(int flags, int bit) {
        return (flags & bit) != 0;
    }

    public static boolean passable(int flags) {
        return (flags & (PASSABLE | CARPET_LIKE)) != 0;
    }
}
