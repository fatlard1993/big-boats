package justfatlard.big_boats.ship;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.pandorical.api.Capabilities;
import justfatlard.pandorical.api.PandoricalApi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Everything standing on the deck that is not a player, carried along as the ship moves under it.
 *
 * <p>A seated rider needs none of this: sit on a cushion and you are that cushion's passenger, and
 * vanilla moves passengers with their vehicle. Standing is the hard case, because a deck is not a
 * vehicle and the thing standing on it has no idea it is on a ship at all. Pandorical holds it up;
 * this moves it with the boards, setting its position outright, since for anything but a player
 * the server's word is final.
 *
 * <p>Players are not carried from here. A Pandorical client that walks structures carries its own
 * player across the deck it draws, in step with it frame by frame ({@link #walksDecks}); a player
 * without one has no deck under them at sea at all, and is told so as she casts off.
 */
public final class ShipRiders {

	/** Whether this player's client stands on and rides a sailing ship by itself. */
	public static boolean walksDecks(ServerPlayer player) {
		return PandoricalApi.hasCapability(player, Capabilities.WALKABLE_STRUCTURES);
	}

	/** How far below its feet an entity may find deck and still count as standing on it. */
	private static final double SUPPORT_REACH = 1.2;

	/**
	 * How far below a rider the deck may be while they are off it and still be theirs.
	 *
	 * <p>A jump's height and room to spare. A rider who jumps has no deck within
	 * {@link #SUPPORT_REACH} of their feet for most of the arc, and judged on that alone the ship
	 * would let go the moment they left it and pick them up again on landing - so jumping on a
	 * moving ship would put you down somewhere aft of where you left, and on a fast one it would
	 * put you in the sea. Going up and coming down in the same spot is the whole of what a jump
	 * means on a moving deck.
	 */
	private static final double AIRBORNE_REACH = 4.0;

	/** Beyond this a rider has genuinely moved itself rather than merely failed to keep up. */
	private static final double SELF_MOVED = 0.02;

	/** Below this the ship has not really moved, and nudging everyone aboard is noise. */
	private static final double MOVED_EPSILON = 1.0E-4;

	private int knownLayout = -1;
	private Set<RelativeBlockPos> occupied = Set.of();

	/** What is known about one rider between ticks. */
	private static final class Carried {
		/** Where they are meant to be standing, in the ship's own unrotated frame. */
		Vec3 anchor;
		/** Where we last put them, so a shortfall can be told from a step taken. */
		Vec3 commanded;
	}

	private final Map<UUID, Carried> riders = new HashMap<>();

	/**
	 * Move everything standing on the ship by however far the ship just moved.
	 *
	 * @param from the pose at the start of this tick, which is the frame the riders are still in
	 * @param to   the pose the ship has arrived at
	 */
	public void carry(ServerLevel world, MultiBlockShipEntity ship, List<ShipBlock> blocks,
					  ShipPose from, ShipPose to, AABB searchBox) {
		noteWhoGotUp(world, ship, blocks, from);
		// Both early returns forget who was aboard, because what the map buys is the looser reach
		// that keeps a jumping rider - and a ship that has stopped is not carrying anyone through
		// a jump. Kept across a standstill, an entry that had wandered onto a jetty four blocks
		// up still counted as aboard, and the ship took them with it when it got under way.
		if (!moved(from, to)) {
			riders.clear();
			return;
		}

		indexBlocks(ship, blocks);
		if (occupied.isEmpty()) {
			riders.clear();
			return;
		}

		Set<UUID> aboard = new HashSet<>();

		// A passenger is already being carried by whatever it is riding - a mob on a cushion, the
		// pilot by the ship - and moving it again would double the trip. Players are their
		// clients' to carry; see the class comment.
		for (Entity rider : world.getEntities(ship, searchBox,
				e -> couldRide(e) && e.getVehicle() == null && !ship.ownsChildEntity(e) && !(e instanceof Player))) {
			UUID id = rider.getUUID();
			Carried state = riders.get(id);
			Vec3 position = rider.position();
			Vec3 local = toLocal(position, from);

			// Deck under the feet is what puts someone aboard. Staying aboard is a looser test,
			// because a rider mid-jump has no deck under their feet and is still on the ship.
			if (!hasDeckBeneath(local, state != null ? AIRBORNE_REACH : SUPPORT_REACH)) continue;

			aboard.add(id);
			if (state == null) {
				state = new Carried();
				riders.put(id, state);
			}

			// The anchor is a spot on the deck, not a position in the world, and it only moves
			// when the rider moves ITSELF. Re-deriving it from where the rider actually is each
			// tick was the whole of the sliding-off bug: a rider that fell short of last tick's
			// carry had that shortfall written into the anchor as though it had walked backwards,
			// so every tick lost a little more ground.
			if (state.anchor == null || movedItself(position, state.commanded)) {
				state.anchor = local;
			}

			// Aimed at the anchor rather than fed the ship's displacement, so a rider that is
			// behind is brought back rather than merely moved along in parallel with its gap.
			Vec3 target = toWorld(state.anchor, to);
			rider.setPos(target.x, target.y, target.z);
			state.commanded = target;
		}

		riders.keySet().retainAll(aboard);
	}

	/**
	 * Move everyone standing on the deck by a snap the hull just made, once and outright.
	 *
	 * <p>Docking is the one move that is not a tick of travel: the hull jumps to the block grid
	 * and turns to a cardinal, and nobody aboard is carried through it by velocity. A teleport
	 * is fine here, where it is not while sailing - the pause it puts on a player's own movement
	 * lasts one round trip, and the ship has stopped.
	 *
	 * @param pilot who is stepping off the helm, if that is what docked it. They are stood at the
	 *              seat, wherever they were: a passenger is moved after its vehicle and gets off
	 *              before it, so theirs is where the seat was a tick ago, which on a ship climbing
	 *              is a little way into the deck, and nobody stands on a floor their feet are in.
	 */
	public void settle(ServerLevel world, MultiBlockShipEntity ship, List<ShipBlock> blocks,
					   ShipPose from, ShipPose to, AABB searchBox, Entity pilot) {
		riders.clear();
		float turn = Mth.wrapDegrees((float) Math.toDegrees(to.yawRadians() - from.yawRadians()));
		if (pilot instanceof ServerPlayer player) {
			player.teleportTo(world, ship.getX(), ship.getY(), ship.getZ(), Set.of(), player.getYRot() + turn, player.getXRot(), false);
		} else if (pilot != null) {
			pilot.setPos(ship.position());
			pilot.setYRot(pilot.getYRot() + turn);
		}
		if (!moved(from, to)) return;

		indexBlocks(ship, blocks);
		if (occupied.isEmpty()) return;

		for (Entity rider : world.getEntities(ship, searchBox,
				e -> couldRide(e) && e.getVehicle() == null && !ship.ownsChildEntity(e))) {
			// Pandorical sets them down as the drawn ship is hidden, where their own client has them
			// standing on her: their position here is where the deck was a round trip ago.
			if (rider == pilot || rider instanceof ServerPlayer player && walksDecks(player)) continue;

			Vec3 position = rider.position();
			Vec3 local = toLocal(position, from);
			if (!hasDeckBeneath(local, AIRBORNE_REACH)) continue;

			Vec3 target = toWorld(local, to);
			if (rider instanceof ServerPlayer player) {
				player.teleportTo(world, target.x, target.y, target.z, Set.of(),
					player.getYRot() + turn, player.getXRot(), false);
			} else {
				rider.setPos(target.x, target.y, target.z);
				rider.setYRot(rider.getYRot() + turn);
			}
		}
	}

	/** Where a player got up off a seat, in the world and on her, and when. */
	private record GotUp(Vec3 at, Vec3 local, long when) {}

	/** Longer than this with no word of moving, and it is not a slow connection: they are not riding her. */
	private static final int GOT_UP_TICKS = 40;

	private final Set<UUID> seated = new HashSet<>();
	private final Map<UUID, GotUp> gotUp = new HashMap<>();

	/**
	 * The server leaves a player who got up where the seat was until their client says they have
	 * moved, a round trip in which she sails on. So the spot is worked out while she is still there.
	 */
	private void noteWhoGotUp(ServerLevel world, MultiBlockShipEntity ship, List<ShipBlock> blocks, ShipPose pose) {
		for (ServerPlayer player : world.players()) {
			UUID id = player.getUUID();
			if (player.isPassenger()) {
				gotUp.remove(id);
				seated.add(id);
			} else if (seated.remove(id)) {
				indexBlocks(ship, blocks);
				Vec3 local = toLocal(player.position(), pose);
				if (hasDeckBeneath(local, SUPPORT_REACH)) gotUp.put(id, new GotUp(player.position(), local, world.getGameTime()));
			} else if (gotUp.containsKey(id) && !stillThere(player)) {
				gotUp.remove(id);
			}
		}
	}

	/** Whether the server still has them where they got up. */
	private boolean stillThere(ServerPlayer player) {
		GotUp up = gotUp.get(player.getUUID());
		return up != null && up.at().equals(player.position()) && player.level().getGameTime() - up.when() <= GOT_UP_TICKS;
	}

	/**
	 * Players whose own client is to stand them on her as she docks, and where the server has them
	 * now: a client that has not said yet that they stand on her, as in the moment after they get up
	 * off a cushion, is not one Pandorical can set down. See {@link #setDown}.
	 */
	public Map<ServerPlayer, Vec3> onTheirOwnFeet(ServerLevel world, Set<Entity> aboard, Entity pilot) {
		Map<ServerPlayer, Vec3> standing = new HashMap<>();
		for (ServerPlayer player : world.players()) {
			// She may have sailed out from under where they got up.
			if ((aboard.contains(player) || stillThere(player)) && player != pilot && walksDecks(player) && !player.isPassenger() && player.isAlive()
					&& !player.isSpectator() && !player.getAbilities().flying && !player.isFallFlying()) {
				standing.put(player, player.position());
			}
		}
		return standing;
	}

	/**
	 * Her blocks are down and Pandorical has set down everyone it knew to be standing on her.
	 * Anyone it left where they were is stood on their spot of the deck, and whoever is a part of a
	 * block into her boards is stood on top of them.
	 */
	public void setDown(ServerLevel world, Map<ServerPlayer, Vec3> standing, Entity pilot, ShipPose from, ShipPose to) {
		standing.forEach((player, before) -> {
			if (player.isPassenger() || player.level() != world || !player.position().equals(before)) return;
			Vec3 spot = to.toWorldPoint(stillThere(player) ? gotUp.get(player.getUUID()).local() : from.toLocalPoint(before));
			if (spot.distanceToSqr(before) > MOVED_EPSILON * MOVED_EPSILON) player.teleportTo(spot.x, spot.y, spot.z);
		});
		seated.clear();
		gotUp.clear();
		standing.keySet().forEach(player -> standOnTop(world, player));
		if (pilot instanceof ServerPlayer player) standOnTop(world, player);
	}

	private static void standOnTop(ServerLevel world, ServerPlayer player) {
		if (player.isPassenger() || player.level() != world) return;
		AABB feet = player.getBoundingBox().deflate(FEET_IN, 0, FEET_IN);
		feet = new AABB(feet.minX, feet.minY, feet.minZ, feet.maxX, feet.minY + 1.0E-3, feet.maxZ);
		double top = player.getY();
		for (var shape : world.getBlockCollisions(player, feet)) top = Math.max(top, shape.max(net.minecraft.core.Direction.Axis.Y));
		double lift = top - player.getY();
		if (lift <= 0 || lift > 1 || !world.noBlockCollision(player, player.getBoundingBox().deflate(FEET_IN, 0, FEET_IN).move(0, lift + 1.0E-3, 0))) return;
		player.teleportTo(player.getX(), top, player.getZ());
		player.resetFallDistance();
	}

	/** Leaning into a wall or the helm's own post is not having it underfoot. */
	private static final double FEET_IN = 0.2;

	/** Everyone on or in her in this pose: she carries them through a docking, or their own client does. */
	public Set<Entity> aboard(ServerLevel world, MultiBlockShipEntity ship, List<ShipBlock> blocks, ShipPose pose, AABB searchBox) {
		indexBlocks(ship, blocks);
		return new HashSet<>(world.getEntities(ship, searchBox, e -> hasDeckBeneath(toLocal(e.position(), pose), AIRBORNE_REACH)));
	}

	/** Entities worth considering; the ship's own furniture and hardware move by other means. */
	private static boolean couldRide(Entity entity) {
		return !entity.isRemoved()
			&& !(entity instanceof Cushion)
			&& !(entity instanceof MultiBlockShipEntity)
			&& !ShipLeads.isCleat(entity);
	}

	/** Whether this rider went somewhere under its own power since we last placed it. */
	private static boolean movedItself(Vec3 position, Vec3 lastCommanded) {
		if (lastCommanded == null) return true;
		return position.distanceToSqr(lastCommanded) > SELF_MOVED * SELF_MOVED;
	}

	private Vec3 toLocal(Vec3 worldPos, ShipPose pose) {
		return pose.toLocalPoint(worldPos);
	}

	private Vec3 toWorld(Vec3 local, ShipPose pose) {
		return pose.toWorldPoint(local);
	}

	/**
	 * Deck within {@code reach} under these ship-local coordinates.
	 *
	 * <p>A block at relative Y occupies {@code [y, y+1)}, so feet resting on it sit at {@code y+1};
	 * the small bias below keeps a rider standing exactly on a boundary from reading as one storey
	 * up, hanging off nothing.
	 */
	private boolean hasDeckBeneath(Vec3 local, double reach) {
		int x = Mth.floor(local.x);
		int z = Mth.floor(local.z);
		int top = Mth.floor(local.y - 0.05);
		int bottom = Mth.floor(local.y - reach);

		for (int y = top; y >= bottom; y--) {
			if (occupied.contains(new RelativeBlockPos(x, y, z))) return true;
		}
		return false;
	}

	/** Whether there is deck under this place in the world, give or take {@code slack} blocks across it. */
	boolean overDeck(MultiBlockShipEntity ship, List<ShipBlock> blocks, Vec3 at, ShipPose pose, double slack) {
		indexBlocks(ship, blocks);
		Vec3 local = toLocal(at, pose);
		if (hasDeckBeneath(local, AIRBORNE_REACH)) return true;
		for (double x = -slack; x <= slack; x++) {
			for (double z = -slack; z <= slack; z++) {
				if (hasDeckBeneath(local.add(x, 0, z), AIRBORNE_REACH)) return true;
			}
		}
		return false;
	}

	/** Rebuilt only when blocks are added to or taken off the ship. */
	private void indexBlocks(MultiBlockShipEntity ship, List<ShipBlock> blocks) {
		if (ship.blockLayout() == knownLayout) return;

		Set<RelativeBlockPos> rebuilt = new HashSet<>(blocks.size());
		for (ShipBlock block : blocks) rebuilt.add(block.relativePos());

		occupied = rebuilt;
		knownLayout = ship.blockLayout();
	}

	private static boolean moved(ShipPose from, ShipPose to) {
		return Math.abs(to.helmX() - from.helmX()) > MOVED_EPSILON
			|| Math.abs(to.helmY() - from.helmY()) > MOVED_EPSILON
			|| Math.abs(to.helmZ() - from.helmZ()) > MOVED_EPSILON
			|| Math.abs(to.yawRadians() - from.yawRadians()) > MOVED_EPSILON;
	}
}
