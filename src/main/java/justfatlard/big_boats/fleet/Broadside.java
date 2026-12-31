package justfatlard.big_boats.fleet;

import java.util.List;
import java.util.function.ToIntFunction;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Another mod's shot landing on a ship of a fleet battle. What it does to her is that mod's to say;
 * whose ship may be hurt, and what the battle makes of it, is decided here. Ships in no battle are never
 * touched. In port her blocks are the world's, and only her helm is reckoned here.
 */
public final class Broadside {
	private final FleetBattle.State state;
	private final FleetBattle.Side side;
	private final MultiBlockShipEntity ship;
	private final int struck;
	private final Vec3 at;

	private Broadside(FleetBattle.State state, FleetBattle.Side side, MultiBlockShipEntity ship, int struck, Vec3 at) {
		this.state = state;
		this.side = side;
		this.ship = ship;
		this.struck = struck;
		this.at = at;
	}

	/**
	 * The enemy ship a shot struck, or null for the gunner's own, for a ship in no battle and for no ship.
	 *
	 * @param pos the block struck, as the game names it: at sea, its place in her own stretch
	 * @param at where in the world it was struck
	 */
	public static @Nullable Broadside on(ServerLevel level, BlockPos pos, Vec3 at, ServerPlayer gunner) {
		return on(level, ship -> struck(ship, pos), at, gunner);
	}

	/**
	 * The enemy ship whose pilot a shot struck, her helm struck with them: they stand so close in to it that
	 * it could be reached past them only from ahead. Null as above, and for anybody not at a helm.
	 */
	public static @Nullable Broadside on(ServerLevel level, Entity struck, Vec3 at, ServerPlayer gunner) {
		return on(level, ship -> struck.getVehicle() == ship ? Strikes.of(ship).helm() : -1, at, gunner);
	}

	private static @Nullable Broadside on(ServerLevel level, ToIntFunction<MultiBlockShipEntity> where, Vec3 at, ServerPlayer gunner) {
		for (FleetBattle.State state : FleetBattle.fought(level)) {
			int mine = FleetBattle.side(state.run, gunner);
			if (mine < 0 || !state.run.players().contains(gunner)) continue;
			for (FleetBattle.Side side : state.sides) {
				if (side.team == mine) continue;
				MultiBlockShipEntity ship = FleetBattle.ship(state.run, side);
				if (ship == null) continue;
				int struck = where.applyAsInt(ship);
				if (struck >= 0) return new Broadside(state, side, ship, struck, at);
			}
		}
		return null;
	}

	/** Which of her blocks this is, in port or at sea, or -1. */
	private static int struck(MultiBlockShipEntity ship, BlockPos pos) {
		RelativeBlockPos rel;
		if (ship.isDocked()) {
			Vec3 local = ship.pose().toLocalPoint(Vec3.atCenterOf(pos));
			rel = new RelativeBlockPos(Mth.floor(local.x), Mth.floor(local.y), Mth.floor(local.z));
		} else {
			if (ship.getHold() == null) return -1;
			BlockPos off = pos.subtract(ship.getHold().virtual(new RelativeBlockPos(0, 0, 0)));
			rel = new RelativeBlockPos(off.getX(), off.getY(), off.getZ());
		}
		return Strikes.of(ship).cells().getOrDefault(rel, -1);
	}

	/** A blast as big as TNT's, already gone off in the world: every ship near feels it as she would TNT, whoever lit it. */
	public static void blast(ServerLevel level, Vec3 at) {
		for (FleetBattle.State state : FleetBattle.fought(level)) {
			for (FleetBattle.Side side : state.sides) {
				MultiBlockShipEntity ship = FleetBattle.ship(state.run, side);
				if (ship != null) FleetBattle.blast(state, side, ship, Strikes.of(ship), at);
			}
		}
	}

	/** Puts out what burns at sea within {@code radius} of here, aboard either ship. */
	public static void douse(ServerLevel level, Vec3 at, double radius) {
		for (FleetBattle.State state : FleetBattle.fought(level)) {
			for (FleetBattle.Side side : state.sides) {
				MultiBlockShipEntity ship = FleetBattle.ship(state.run, side);
				if (ship == null || ship.isDocked() || ship.fire().alight() == 0) continue;
				Vec3 local = ship.pose().toLocalPoint(at);
				ship.fire().douse(new RelativeBlockPos(Mth.floor(local.x), Mth.floor(local.y), Mth.floor(local.z)), Mth.ceil(radius));
			}
		}
	}

	public boolean helm() {
		return struck == Strikes.of(ship).helm();
	}

	/** Takes this much from her helm's strength, out of {@link FleetBattle#HELM_STRENGTH}. */
	public void weaken(int hits) {
		if (hits > 0) FleetBattle.weaken(state, side, ship, hits);
	}

	/** At sea, knocks out her blocks within {@code radius} of the strike; never her helm. */
	public void hole(double radius) {
		if (!ship.isDocked()) FleetBattle.take(state, side, ship, Strikes.of(ship).within(ship.pose(), at, radius));
	}

	/** At sea, sets alight what burns of the block struck and of those within {@code radius}. */
	public void kindle(double radius) {
		if (ship.isDocked()) return;
		FleetBattle.burn(state, side, ship, struck);
		List<Integer> near = Strikes.of(ship).within(ship.pose(), at, radius);
		for (int index : near) FleetBattle.burn(state, side, ship, index);
	}
}
