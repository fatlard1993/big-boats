package justfatlard.big_boats.ship;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import justfatlard.big_boats.ship.sea.Hold;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A ship at sea stops what is shot at her as her blocks would in port. Her blocks are drawn, not
 * placed, so the game's search for the block in a projectile's path finds the sea or the air
 * through her; this answers that search with the first of her blocks the path goes into, and the
 * game does the rest: an arrow thuds against the plank and nobody behind it is hit, a snowball
 * breaks, a fireball goes off against her side.
 *
 * <p>Asked where the game looks for a projectile's next block ({@code mixin/ArrowsAtSeaMixin},
 * {@code mixin/ThrownAtSeaMixin}), and only on the server, which is where anyone is hurt.
 */
public final class ShotsAtSea {
	private ShotsAtSea() {}

	private static final Set<MultiBlockShipEntity> SAILING = Collections.newSetFromMap(new WeakHashMap<>());
	private static final Map<MultiBlockShipEntity, Cells> CELLS = new WeakHashMap<>();
	/**
	 * Shots that have already struck a hull at sea. An arrow cannot stick in a block that is not
	 * there, so it drops where it struck; met again by her deck as it falls, it would strike it every
	 * tick on its way down.
	 */
	private static final Set<Projectile> SPENT = Collections.newSetFromMap(new WeakHashMap<>());

	/** Her blocks' places in {@link MultiBlockShipEntity#getBlocks}, good while her layout is. */
	private record Cells(int layout, Map<RelativeBlockPos, Integer> byPlace) {}

	/** A ship under way, told each tick she sails on the server. */
	static void sailing(MultiBlockShipEntity ship) {
		if (!ship.level().isClientSide()) SAILING.add(ship);
	}

	/** What the shot's path meets first: the world's block {@code found}, or one of a sailing ship's. */
	public static BlockHitResult clip(Level level, ClipContext context, BlockHitResult found, Entity shot) {
		// The same search finds what a brush is held over: only what is shot is stopped.
		if (!(shot instanceof Projectile projectile) || level.isClientSide() || SAILING.isEmpty() || SPENT.contains(projectile)) return found;
		Vec3 from = context.getFrom();
		Vec3 to = found.getType() == HitResult.Type.MISS ? context.getTo() : found.getLocation();
		AABB path = new AABB(from, to);
		BlockHitResult nearest = null;
		double nearestSq = from.distanceToSqr(to);
		for (MultiBlockShipEntity ship : SAILING) {
			if (ship.isRemoved() || ship.level() != level || ship.getShipState() != MultiBlockShipEntity.ShipState.SAILING) continue;
			if (!ship.getBoundingBox().inflate(ship.hullReach() + 1).intersects(path)) continue;
			BlockHitResult hit = struck(ship, context, from, to);
			if (hit == null) continue;
			double distanceSq = from.distanceToSqr(hit.getLocation());
			if (distanceSq < nearestSq) {
				nearest = hit;
				nearestSq = distanceSq;
			}
		}
		if (nearest == null) return found;
		SPENT.add(projectile);
		return nearest;
	}

	/** Where the path from {@code from} to {@code to} first goes into one of her blocks, in the world, or null. */
	private static @Nullable BlockHitResult struck(MultiBlockShipEntity ship, ClipContext context, Vec3 from, Vec3 to) {
		// Her first tick back at sea from a save, before her stretch is made.
		Hold hold = ship.getHold();
		if (hold == null) return null;
		ShipPose pose = ship.pose();
		Map<RelativeBlockPos, Integer> cells = cells(ship);
		var blocks = ship.getBlocks();
		Vec3 localFrom = pose.toLocalPoint(from);
		Vec3 localTo = pose.toLocalPoint(to);
		BlockHitResult local = BlockGetter.traverseBlocks(localFrom, localTo, context, (ctx, cell) -> {
			Integer index = cells.get(new RelativeBlockPos(cell.getX(), cell.getY(), cell.getZ()));
			if (index == null) return null;
			var shape = ctx.getBlockShape(blocks.get(index).blockState(), EmptyBlockGetter.INSTANCE, cell);
			if (shape.isEmpty()) return null;
			// Shot from inside one of her blocks: a sailor seated in a stair. Their own seat does not stop it.
			if (shape.bounds().move(cell).contains(localFrom)) return null;
			return shape.clip(localFrom, localTo, cell);
		}, ctx -> null);
		if (local == null) return null;
		Vec3 at = pose.toWorldPoint(local.getLocation());
		Vec3 face = local.getDirection().getUnitVec3();
		Vec3 turned = ShipBlockUtils.rotateXZ(face.x, face.z, pose.yawRadians());
		Direction facing = Direction.getApproximateNearest(turned.x, face.y, turned.z);
		// The block struck is named by its place in her stretch, where the game finds her plank: at
		// its place in the world it finds the air, and a projectile ignores a hit on air.
		BlockPos cell = local.getBlockPos();
		return new BlockHitResult(at, facing, hold.virtual(new RelativeBlockPos(cell.getX(), cell.getY(), cell.getZ())), false);
	}

	private static Map<RelativeBlockPos, Integer> cells(MultiBlockShipEntity ship) {
		Cells known = CELLS.get(ship);
		if (known != null && known.layout() == ship.blockLayout()) return known.byPlace();
		var blocks = ship.getBlocks();
		Map<RelativeBlockPos, Integer> byPlace = new HashMap<>(blocks.size() * 2);
		for (int i = 0; i < blocks.size(); i++) byPlace.put(blocks.get(i).relativePos(), i);
		CELLS.put(ship, new Cells(ship.blockLayout(), byPlace));
		return byPlace;
	}
}
