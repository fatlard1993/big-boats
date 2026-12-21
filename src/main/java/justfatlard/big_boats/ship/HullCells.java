package justfatlard.big_boats.ship;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import justfatlard.big_boats.util.RelativeBlockPos;

/** A ship's blocks by place: each one's index in {@link MultiBlockShipEntity#getBlocks}, built again only when her layout changes. */
public final class HullCells {
	private HullCells() {}

	private record Known(int layout, Map<RelativeBlockPos, Integer> byPlace) {}

	private static final Map<MultiBlockShipEntity, Known> KNOWN = new WeakHashMap<>();

	public static Map<RelativeBlockPos, Integer> of(MultiBlockShipEntity ship) {
		Known known = KNOWN.get(ship);
		if (known != null && known.layout() == ship.blockLayout()) return known.byPlace();
		var blocks = ship.getBlocks();
		Map<RelativeBlockPos, Integer> byPlace = new HashMap<>(blocks.size() * 2);
		for (int i = 0; i < blocks.size(); i++) byPlace.put(blocks.get(i).relativePos(), i);
		Known fresh = new Known(ship.blockLayout(), Map.copyOf(byPlace));
		KNOWN.put(ship, fresh);
		return fresh.byPlace();
	}
}
