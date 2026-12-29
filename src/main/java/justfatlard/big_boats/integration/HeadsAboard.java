package justfatlard.big_boats.integration;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Dead Heads' heads aboard. It keeps what a head holds by where the head stands and spills it when
 * the head is gone from there, into the void if that is what is under her. One that can hand a head
 * over ({@code HeadCarry}) has it carried whole; an older one's heads are left standing where they are.
 *
 * <p>By reflection: neither mod is built against the other.
 */
public final class HeadsAboard {
	private HeadsAboard() {}

	private static final Method LIFT = carry("lift", ServerLevel.class, BlockPos.class);
	private static final Method LAY = carry("lay", ServerLevel.class, BlockPos.class, CompoundTag.class);
	private static final Method CARRIED_TO = carry("carriedTo", ServerLevel.class, BlockPos.class, CompoundTag.class);
	private static final Method SPILL = carry("spill", ServerLevel.class, BlockPos.class, CompoundTag.class);
	private static final Method HAS_HEAD = find("justfatlard.dead_heads.DeadHeadManager", "hasHead", GlobalPos.class);
	private static final boolean CARRIES = LIFT != null && LAY != null && CARRIED_TO != null && SPILL != null;

	/** Whether this is a head that has to stay where it is, as nothing can carry what it holds. */
	public static boolean staysAshore(Level level, BlockPos pos, BlockState state) {
		if (CARRIES || HAS_HEAD == null || !(state.getBlock() instanceof SkullBlock)) return false;
		return Boolean.TRUE.equals(call(HAS_HEAD, GlobalPos.of(level.dimension(), pos.immutable())));
	}

	static CompoundTag lift(ServerLevel level, BlockPos pos) {
		return CARRIES ? (CompoundTag) call(LIFT, level, pos) : null;
	}

	static void lay(ServerLevel level, BlockPos pos, CompoundTag carried) {
		if (CARRIES && carried != null) call(LAY, level, pos, carried);
	}

	/** Where the head is as she sails, for the compasses pointing at it. */
	public static void carriedTo(ServerLevel level, BlockPos pos, CompoundTag carried) {
		if (CARRIES) call(CARRIED_TO, level, pos, carried);
	}

	/** The head could not be set down: what it holds is dropped here. */
	public static void spill(ServerLevel level, BlockPos pos, CompoundTag carried) {
		if (CARRIES) call(SPILL, level, pos, carried);
	}

	private static Method carry(String name, Class<?>... takes) {
		return find("justfatlard.dead_heads.HeadCarry", name, takes);
	}

	private static Method find(String owner, String name, Class<?>... takes) {
		if (!FabricLoader.getInstance().isModLoaded("dead-heads")) return null;
		try {
			return Class.forName(owner).getMethod(name, takes);
		} catch (ReflectiveOperationException | LinkageError older) {
			return null;
		}
	}

	private static Object call(Method method, Object... with) {
		try {
			return method.invoke(null, with);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Dead Heads could not " + method.getName() + " a head", e);
		}
	}
}
