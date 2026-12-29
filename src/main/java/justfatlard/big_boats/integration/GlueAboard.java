package justfatlard.big_boats.integration;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Kragle's glue and what a ship may take. Taking a block into a ship moves it, so whoever may not
 * break a glued block may not sail off with it either. Glue on a single block goes with the block;
 * an area's glue is on the place and stays there.
 */
public final class GlueAboard {
	private GlueAboard() {}

	private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("kragle");

	/** Whose glue keeps this block out of a ship this player is making or sailing, by name, or null. Nobody at all may take no glued block. */
	public static String keptBy(ServerLevel level, ServerPlayer player, BlockPos pos) {
		if (!PRESENT) return null;
		try {
			var glue = justfatlard.kragle.KragleMarks.get(level).ownerOf(pos);
			if (glue == null || player != null && justfatlard.kragle.Kragle.mayTouch(level, player, pos)) return null;
			return glue.names();
		} catch (LinkageError e) {
			warnOnce(e);
			return null;
		}
	}

	/** The glue on this one block, taken off it, or null. */
	public static CompoundTag lift(ServerLevel level, BlockPos pos) {
		if (!PRESENT) return null;
		try {
			var marks = justfatlard.kragle.KragleMarks.get(level);
			var glue = marks.ownerOf(pos);
			if (glue == null || !marks.forget(pos)) return null;
			return (CompoundTag) justfatlard.kragle.Glue.CODEC.encodeStart(NbtOps.INSTANCE, glue).getOrThrow();
		} catch (LinkageError e) {
			warnOnce(e);
			return null;
		}
	}

	public static void lay(ServerLevel level, BlockPos pos, CompoundTag carried) {
		if (!PRESENT) return;
		try {
			justfatlard.kragle.Glue.CODEC.parse(NbtOps.INSTANCE, carried).ifSuccess(glue -> justfatlard.kragle.KragleMarks.get(level).glue(pos, glue));
		} catch (LinkageError e) {
			warnOnce(e);
		}
	}

	private static boolean warned = false;

	private static void warnOnce(LinkageError e) {
		if (warned) return;
		warned = true;
		org.slf4j.LoggerFactory.getLogger(GlueAboard.class).warn("Kragle has changed under us; ships will not ask its glue", e);
	}
}
