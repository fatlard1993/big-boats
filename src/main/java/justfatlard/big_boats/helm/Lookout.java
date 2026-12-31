package justfatlard.big_boats.helm;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.util.Land;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrittleIceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/** What is in a mob-sailed ship's way, and where she has room to lie. */
public final class Lookout {
	private Lookout() {}

	/**
	 * Whether a ship with a mob at the helm may pass through this: water, air, and what grows wild in the
	 * sea. Narrower than what a player's hull ploughs through, which takes in crops, flowers and snow
	 * somebody may have put there.
	 */
	public static boolean passable(BlockState state) {
		return state.isAir() || state.liquid() || state.is(Blocks.LIGHT) || state.is(Blocks.BUBBLE_COLUMN)
			|| state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)
			|| state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)
			|| state.getBlock() instanceof BrittleIceBlock;
	}

	/** Whether nothing in this column, from one height to another, is in a ship's way. Asked only of loaded ground. */
	static boolean columnClear(Level level, int x, int z, int from, int to, Set<BlockPos> ignored) {
		int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		if (top <= from) return true;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top - 1, z);
		// Open sea, which nearly every column is: water on top and the bottom below her keel.
		if (level.getBlockState(pos).liquid() && level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) <= from) return true;
		for (int y = from; y <= Math.min(to, top - 1); y++) {
			pos.setY(y);
			if (!passable(level.getBlockState(pos)) && !ignored.contains(pos)) return false;
		}
		return true;
	}

	/** The radius that clears her, from her helm, whichever way she turns. */
	public static double turningRoom(MultiBlockShipEntity ship) {
		return Hull.of(ship, ship.getY()).turning();
	}

	public static boolean sameWay(ShipPose a, ShipPose b) {
		return HarbourPlan.quarterOf(a.yawRadians()) == HarbourPlan.quarterOf(b.yawRadians());
	}

	/** Whether she could be set down here block for block, clear of the world and of other ships. */
	public static boolean mooringClear(MultiBlockShipEntity ship, ShipPose pose) {
		return clearance(ship, pose) != Clearance.BLOCKED;
	}

	private enum Clearance { BLOCKED, TOUCHING, FREE }

	private static Clearance clearance(MultiBlockShipEntity ship, ShipPose pose) {
		Level level = ship.level();
		LongSet others = ship.otherHulls();
		Set<BlockPos> own = ship.isDocked() ? new HashSet<>(ship.getDockedBlockPositions()) : Set.of();
		ShipBlockUtils.SnappedRotation snap = ShipBlockUtils.snappedRotation((float) Math.toDegrees(pose.yawRadians()));
		Set<BlockPos> cells = new HashSet<>();
		for (ShipBlock block : ship.getBlocks()) {
			BlockPos cell = pose.toWorldBlockPos(block.relativePos(), snap.cos(), snap.sin());
			if (!Land.here(level, cell) || level.isOutsideBuildHeight(cell) || others.contains(cell.asLong())) return Clearance.BLOCKED;
			if (!passable(level.getBlockState(cell)) && !own.contains(cell)) return Clearance.BLOCKED;
			cells.add(cell);
		}
		for (BlockPos cell : cells) {
			for (Direction side : Direction.values()) {
				BlockPos beside = cell.relative(side);
				if (cells.contains(beside) || own.contains(beside) || !Land.here(level, beside)) continue;
				if (ShipBlockUtils.isShipEligible(level.getBlockState(beside))) return Clearance.TOUCHING;
			}
		}
		return Clearance.FREE;
	}

	/**
	 * The nearest place to {@code around}, within {@code reach} blocks and on the square, where she can be
	 * set down whole; one clear of everything rather than touching if there is one, since a ship that
	 * docks against land is aground. Null for none.
	 */
	public static @Nullable ShipPose mooringNear(MultiBlockShipEntity ship, ShipPose around, int reach) {
		float square = ShipBlockUtils.snappedRotation((float) Math.toDegrees(around.yawRadians())).yawDegrees();
		record Spot(ShipPose pose, double cost) {}
		List<Spot> spots = new ArrayList<>();
		for (int quarter = 0; quarter < 4; quarter++) {
			float yaw = (float) Math.toRadians(net.minecraft.util.Mth.wrapDegrees(square + 90 * quarter));
			double turned = quarter == 0 ? 0 : reach + (quarter == 2 ? 2 : 1);
			for (int dx = -reach; dx <= reach; dx++) {
				for (int dz = -reach; dz <= reach; dz++) {
					spots.add(new Spot(new ShipPose(Math.round(around.helmX()) + dx, Math.round(around.helmY()), Math.round(around.helmZ()) + dz, yaw),
						Math.hypot(dx, dz) + turned));
				}
			}
		}
		spots.sort(Comparator.comparingDouble(Spot::cost));
		ShipPose touching = null;
		for (Spot spot : spots) {
			Clearance clearance = clearance(ship, spot.pose());
			if (clearance == Clearance.FREE) return spot.pose();
			if (clearance == Clearance.TOUCHING && touching == null) touching = spot.pose();
		}
		return touching;
	}
}
