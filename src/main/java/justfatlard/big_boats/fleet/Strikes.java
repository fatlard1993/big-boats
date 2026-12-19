package justfatlard.big_boats.fleet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Where a ship is struck: which of her blocks a path through the world crosses, and which lie
 * within a blast, asked of her blocks where she is now, in port or under way. Each answer is an
 * index into {@link MultiBlockShipEntity#getBlocks()} as it stands this tick.
 */
final class Strikes {
	private Strikes() {}

	/** How finely a path is walked: a quarter block, so an arrow cannot step over a plank. */
	private static final double STEP = 0.25;

	/** Her blocks by place, built again only when her blocks change. */
	record Hull(int layout, Map<RelativeBlockPos, Integer> cells, int helm, double reach, List<ShipBlock> blocks) {
		/** The first of her blocks the path from {@code from} to {@code to} goes into, or -1. */
		int firstStruck(ShipPose pose, Vec3 from, Vec3 to) {
			double length = from.distanceTo(to);
			int steps = Math.max(1, (int) Math.ceil(length / STEP));
			for (int i = 0; i <= steps; i++) {
				Vec3 local = pose.toLocalPoint(from.lerp(to, i / (double) steps));
				Integer index = cells.get(new RelativeBlockPos(Mth.floor(local.x), Mth.floor(local.y), Mth.floor(local.z)));
				if (index != null) return index;
			}
			return -1;
		}

		/** Every block of hers but the helm whose middle is within {@code radius} of this point. */
		List<Integer> within(ShipPose pose, Vec3 at, double radius) {
			Vec3 local = pose.toLocalPoint(at);
			List<Integer> found = new ArrayList<>();
			for (int i = 0; i < blocks.size(); i++) {
				if (i == helm) continue;
				RelativeBlockPos rel = blocks.get(i).relativePos();
				double dx = rel.x() + 0.5 - local.x, dy = rel.y() + 0.5 - local.y, dz = rel.z() + 0.5 - local.z;
				if (dx * dx + dy * dy + dz * dz <= radius * radius) found.add(i);
			}
			return found;
		}

		double distanceToHelm(ShipPose pose, Vec3 at) {
			return pose.toLocalPoint(at).distanceTo(new Vec3(0.5, 0.5, 0.5));
		}
	}

	private static final Map<MultiBlockShipEntity, Hull> KNOWN = new WeakHashMap<>();

	static Hull of(MultiBlockShipEntity ship) {
		Hull known = KNOWN.get(ship);
		if (known != null && known.layout() == ship.blockLayout()) return known;
		List<ShipBlock> blocks = ship.getBlocks();
		Map<RelativeBlockPos, Integer> cells = new HashMap<>(blocks.size() * 2);
		int helm = -1;
		double reach = 0;
		for (int i = 0; i < blocks.size(); i++) {
			RelativeBlockPos rel = blocks.get(i).relativePos();
			cells.put(rel, i);
			if (blocks.get(i).isHelm()) helm = i;
			reach = Math.max(reach, Math.sqrt(rel.x() * rel.x() + rel.y() * rel.y() + rel.z() * rel.z()) + 1);
		}
		Hull hull = new Hull(ship.blockLayout(), cells, helm, reach, blocks);
		KNOWN.put(ship, hull);
		return hull;
	}

	/** Where one of a docked ship's blocks stands in the world. */
	static BlockPos dockedAt(MultiBlockShipEntity ship, ShipBlock block) {
		RelativeBlockPos rel = block.relativePos();
		return BlockPos.containing(ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + 0.5, rel.z() + 0.5)));
	}
}
