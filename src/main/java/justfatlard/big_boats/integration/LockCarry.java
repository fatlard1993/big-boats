package justfatlard.big_boats.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Whatever lock a block aboard carries, from whichever mod locks that kind of block. */
public final class LockCarry {
	private LockCarry() {}

	/** What is kept for the block standing here, taken off it, or null. */
	public static CompoundTag lift(ServerLevel level, BlockPos pos, BlockState state) {
		return state.getBlock() instanceof DoorBlock ? DoorLockCarry.lift(level, pos) : ChestLockCarry.lift(level, pos);
	}

	/** Put back on the block now standing here; null clears whatever was left at the spot. */
	public static void lay(ServerLevel level, BlockPos pos, BlockState state, CompoundTag carried) {
		if (state.getBlock() instanceof DoorBlock) {
			if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) DoorLockCarry.lay(level, pos, carried);
		} else if (state.hasBlockEntity()) {
			ChestLockCarry.lay(level, pos, carried);
		}
	}

	/** Whether a lock keeps this player from using the block, told to them. A chest asks for itself as it opens. */
	public static boolean turnsAway(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
		return state.getBlock() instanceof DoorBlock && DoorLockCarry.turnsAway(player, level, pos, state);
	}
}
