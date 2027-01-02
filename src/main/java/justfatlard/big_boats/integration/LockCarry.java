package justfatlard.big_boats.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Whatever another mod keeps about a block by where it stands: a chest's lock, a door's, a hatch's way home, what a dead head holds. */
public final class LockCarry {
	private LockCarry() {}

	/** What is kept for the block standing here, taken off it, or null. */
	public static CompoundTag lift(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof SkullBlock) return HeadsAboard.lift(level, pos);
		if (state.getBlock() instanceof TrapDoorBlock) return HatchAboard.lift(level, pos);
		return state.getBlock() instanceof DoorBlock ? DoorLockCarry.lift(level, pos) : ChestLockCarry.lift(level, pos);
	}

	/** Put back on the block now standing here; null clears whatever was left at the spot. */
	public static void lay(ServerLevel level, BlockPos pos, BlockState state, CompoundTag carried) {
		if (state.getBlock() instanceof SkullBlock) {
			HeadsAboard.lay(level, pos, carried);
		} else if (state.getBlock() instanceof DoorBlock) {
			if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) DoorLockCarry.lay(level, pos, carried);
		} else if (state.getBlock() instanceof TrapDoorBlock) {
			HatchAboard.lay(level, pos, carried);
		} else if (state.hasBlockEntity()) {
			ChestLockCarry.lay(level, pos, carried);
		}
	}

	/** Whether it is asked for as the block is used at sea, so goes on the block's place up there. A head is not opened at sea. */
	public static boolean heldAtSea(BlockState state) {
		return state.getBlock() instanceof DoorBlock || state.hasBlockEntity() && !(state.getBlock() instanceof SkullBlock);
	}

	/** Whether a lock keeps this player from using the block, told to them. A chest asks for itself as it opens. */
	public static boolean turnsAway(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
		return state.getBlock() instanceof DoorBlock && DoorLockCarry.turnsAway(player, level, pos, state);
	}
}
