package justfatlard.big_boats.util;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;

/** Land that can be read this moment. The game's own checks also say yes to land still being made, and reading that stops the server until it is. */
public final class Land {
	private Land() {}

	/** Never outside the world, above or below included. */
	public static boolean here(LevelReader level, BlockPos pos) {
		return (!(level instanceof Level world) || world.isInValidBounds(pos)) && here(level, pos.getX(), pos.getZ());
	}

	public static boolean here(LevelReader level, int x, int z) {
		return level instanceof ServerLevel server ? server.getChunkSource().getChunkNow(x >> 4, z >> 4) != null : level.hasChunkAt(x, z);
	}
}
