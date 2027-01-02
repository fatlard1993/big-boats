package justfatlard.big_boats.integration;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Carries what MoreDoor keeps about a trapdoor - its slide, and the place it goes home to when the
 * hatch it is part of stands open - as {@link DoorLockCarry} carries a door's lock. Not held at sea:
 * there a trapdoor turns by itself, with no land under it for a hatch to lie on.
 */
final class HatchAboard {
	private HatchAboard() {}

	private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("moredoor-justfatlard");
	private static boolean warned = false;

	static CompoundTag lift(ServerLevel level, BlockPos pos) {
		if (!PRESENT) return null;
		try {
			return justfatlard.moredoor.HatchCarry.lift(level, pos);
		} catch (LinkageError e) {
			warnOnce(e);
			return null;
		}
	}

	static void lay(ServerLevel level, BlockPos pos, CompoundTag carried) {
		if (!PRESENT) return;
		try {
			justfatlard.moredoor.HatchCarry.lay(level, pos, carried);
		} catch (LinkageError e) {
			warnOnce(e);
		}
	}

	private static void warnOnce(LinkageError e) {
		if (warned) return;
		warned = true;
		org.slf4j.LoggerFactory.getLogger(HatchAboard.class)
			.info("This MoreDoor is from before trapdoors moved as one, so a ship carries nothing for them ({})", e.toString());
	}
}
