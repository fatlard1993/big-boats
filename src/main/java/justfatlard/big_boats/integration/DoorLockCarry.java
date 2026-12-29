package justfatlard.big_boats.integration;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Carries what MoreDoor keeps about a door - its lock, a slide, a leaf cut loose - as
 * {@link ChestLockCarry} carries a chest's lock, and asks its lock when the door is used at sea,
 * where MoreDoor never sees the click.
 */
final class DoorLockCarry {
	private DoorLockCarry() {}

	private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("moredoor-justfatlard");

	static CompoundTag lift(ServerLevel level, BlockPos pos) {
		if (!PRESENT) return null;
		try {
			return justfatlard.moredoor.DoorCarry.lift(level, pos);
		} catch (LinkageError e) {
			warnOnce(e);
			return null;
		}
	}

	static void lay(ServerLevel level, BlockPos foot, CompoundTag carried) {
		if (!PRESENT) return;
		try {
			justfatlard.moredoor.DoorCarry.lay(level, foot, carried);
		} catch (LinkageError e) {
			warnOnce(e);
		}
	}

	static boolean turnsAway(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
		if (!PRESENT) return false;
		try {
			return justfatlard.moredoor.DoorCarry.turnsAway(player, level, pos, state);
		} catch (LinkageError e) {
			warnOnce(e);
			return false;
		}
	}

	private static boolean warned = false;

	private static void warnOnce(LinkageError e) {
		if (warned) return;
		warned = true;
		org.slf4j.LoggerFactory.getLogger(DoorLockCarry.class)
			.warn("This MoreDoor is too old to let a ship carry its locks; locked doors will travel unlocked", e);
	}
}
