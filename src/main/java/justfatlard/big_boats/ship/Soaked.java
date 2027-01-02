package justfatlard.big_boats.ship;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import justfatlard.big_boats.util.Land;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;

/**
 * The water standing in a ship's own fences, stairs and slabs. What the sea soaked into them is the
 * sea's and stays in it when she leaves; the game soaks them again itself where she next lies in water.
 * Water kept aboard with no sea touching it, a basin on the deck, is hers and goes with her.
 */
final class Soaked {
	private Soaked() {}

	/** The ship's blocks the water around her stands in: those touching it, and those touching it through them. */
	static Set<BlockPos> bySea(ServerLevel world, Collection<BlockPos> blocks) {
		Set<BlockPos> hull = new HashSet<>(blocks), soaked = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		for (BlockPos pos : hull) {
			if (!wet(world.getBlockState(pos))) continue;
			for (Direction side : Direction.values()) {
				BlockPos beside = pos.relative(side);
				if (hull.contains(beside) || !Land.here(world, beside) || !stands(world.getFluidState(beside))) continue;
				if (soaked.add(pos)) queue.add(pos);
				break;
			}
		}
		while (!queue.isEmpty()) {
			BlockPos pos = queue.poll();
			for (Direction side : Direction.values()) {
				BlockPos next = pos.relative(side);
				if (hull.contains(next) && !soaked.contains(next) && wet(world.getBlockState(next))) {
					soaked.add(next);
					queue.add(next);
				}
			}
		}
		return soaked;
	}

	static BlockState dry(BlockState state) {
		return wet(state) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : state;
	}

	private static boolean wet(BlockState state) {
		return state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED);
	}

	private static boolean stands(FluidState fluid) {
		return fluid.is(FluidTags.WATER) && fluid.isSource();
	}
}
