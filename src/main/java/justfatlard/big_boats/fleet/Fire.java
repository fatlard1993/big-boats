package justfatlard.big_boats.fleet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Fire aboard one ship. In port her blocks are the world's, and the game's own fire burns them;
 * at sea there is nothing in the world for it to burn, so it burns here: which of her blocks are
 * alight, how long each has left, and what catches next. What is alight crosses with her when she
 * sets sail or docks.
 *
 * <p>Under way the wind of her going fans it: fire takes faster the faster she sails, and fastest
 * towards her stern.
 */
final class Fire {
	/** Ignite odds for a block lava would light but the flammability registry does not list, a helm say: a plank's. */
	private static final int PLANK_ODDS = 5;
	private static final int PLANK_BURN = 20;
	/** How much a ship at full speed multiplies the odds of the block astern of a fire catching. */
	private static final double FANNED = 4.0;
	/** Ticks between one burning helm's losses of strength. */
	static final int HELM_SCORCH_EVERY = 40;

	/** Her blocks alight at sea, and the ticks each has before it is burnt away. */
	private final Map<RelativeBlockPos, Integer> burning = new HashMap<>();
	/** Her blocks with fire beside them, the last time she was looked at in port. */
	private Set<RelativeBlockPos> alightInPort = Set.of();
	private boolean wasDocked = true;

	/** What a tick of fire did to her: blocks burnt away, and how much it took from her helm. */
	record Burnt(List<Integer> gone, int scorched) {
		static final Burnt NOTHING = new Burnt(List.of(), 0);
	}

	int alight() {
		return burning.size();
	}

	boolean isAlight(RelativeBlockPos rel) {
		return burning.containsKey(rel);
	}

	/** Sets one of her blocks at sea alight, if it burns and is not already: whether it caught. */
	boolean light(ShipBlock block, RandomSource random) {
		if (burning.containsKey(block.relativePos())) return false;
		int[] odds = odds(block.blockState());
		if (odds[0] <= 0) return false;
		burning.put(block.relativePos(), burnTicks(odds[1], random));
		return true;
	}

	/** Puts out every fire of hers within {@code radius} blocks of this one: how many. */
	int douse(RelativeBlockPos at, int radius) {
		int before = burning.size();
		burning.keySet().removeIf(rel -> Math.abs(rel.x() - at.x()) <= radius && Math.abs(rel.y() - at.y()) <= radius
			&& Math.abs(rel.z() - at.z()) <= radius);
		return before - burning.size();
	}

	/**
	 * A tick of fire. In port it only watches for the game's fire on her; at sea it burns and spreads.
	 * The moment she docks, what burns at sea is set alight in the world.
	 */
	Burnt tick(ServerLevel level, MultiBlockShipEntity ship, Strikes.Hull hull, int ticks) {
		boolean docked = ship.isDocked();
		boolean sailed = wasDocked && !docked;
		boolean moored = !wasDocked && docked;
		wasDocked = docked;
		if (docked) {
			if (moored) handAshore(level, ship);
			if (ticks % 10 == 0) alightInPort = watchInPort(level, ship);
			return Burnt.NOTHING;
		}
		if (sailed) {
			for (RelativeBlockPos rel : alightInPort) {
				Integer index = hull.cells().get(rel);
				if (index != null) light(hull.blocks().get(index), level.getRandom());
			}
			alightInPort = Set.of();
		}
		if (burning.isEmpty()) return Burnt.NOTHING;
		return burn(level, ship, hull, ticks);
	}

	private Burnt burn(ServerLevel level, MultiBlockShipEntity ship, Strikes.Hull hull, int ticks) {
		RandomSource random = level.getRandom();
		Vec3 motion = ship.getDeltaMovement();
		double speed = motion.horizontalDistance();
		double fanned = Math.min(1, speed / justfatlard.big_boats.ship.ShipConfig.MAX_SPEED);
		// The way the wind of her going blows, in her own frame: astern.
		Vec3 astern = Vec3.ZERO;
		if (speed > 1.0E-3) {
			Vec3 here = ship.position();
			astern = ship.pose().toLocalPoint(here.subtract(motion.x, 0, motion.z)).subtract(ship.pose().toLocalPoint(here)).normalize();
		}

		List<Integer> gone = new ArrayList<>();
		int scorched = 0;
		Map<RelativeBlockPos, Integer> caught = new HashMap<>();
		for (Map.Entry<RelativeBlockPos, Integer> fire : List.copyOf(burning.entrySet())) {
			RelativeBlockPos rel = fire.getKey();
			Integer index = hull.cells().get(rel);
			if (index == null) {
				burning.remove(rel);
				continue;
			}
			Vec3 at = ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + 0.5, rel.z() + 0.5));
			if ((ticks + rel.hashCode()) % 3 == 0) {
				level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, 2, 0.3, 0.3, 0.3, 0.01);
			}
			if ((ticks + rel.hashCode()) % 9 == 0) {
				level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.6, at.z, 1, 0.2, 0.2, 0.2, 0.02);
			}
			if (random.nextInt(60) == 0) {
				level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 1.0F, 0.8F + random.nextFloat() * 0.4F);
			}
			if (index == hull.helm()) {
				// A helm is not burnt away; it only loses strength, as to every other blow.
				if ((ticks + rel.hashCode()) % HELM_SCORCH_EVERY == 0) scorched++;
			} else if (fire.getValue() <= 1) {
				burning.remove(rel);
				gone.add(index);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.03);
				continue;
			} else {
				burning.put(rel, fire.getValue() - 1);
			}
			// Once a second, each fire reaches for its neighbours.
			if (Math.floorMod(ticks + rel.hashCode(), 20) != 0) continue;
			for (Direction way : Direction.values()) {
				RelativeBlockPos next = new RelativeBlockPos(rel.x() + way.getStepX(), rel.y() + way.getStepY(), rel.z() + way.getStepZ());
				if (burning.containsKey(next) || caught.containsKey(next)) continue;
				Integer nextIndex = hull.cells().get(next);
				if (nextIndex == null) continue;
				int[] odds = odds(hull.blocks().get(nextIndex).blockState());
				if (odds[0] <= 0) continue;
				double chance = (odds[0] + 10) / 100.0 * 0.6;
				if (way == Direction.UP) chance *= 1.5;
				double along = way.getStepX() * astern.x + way.getStepZ() * astern.z;
				chance *= along > 0 ? 1 + FANNED * fanned * along : 1 - 0.5 * fanned * -along;
				if (random.nextDouble() < chance) caught.put(next, burnTicks(odds[1], random));
			}
		}
		burning.putAll(caught);
		return new Burnt(gone, scorched);
	}

	/** Docked: what was burning at sea set alight in the world, beside the block it was burning on. */
	private void handAshore(ServerLevel level, MultiBlockShipEntity ship) {
		if (burning.isEmpty()) return;
		for (ShipBlock block : ship.getBlocks()) {
			if (!burning.containsKey(block.relativePos())) continue;
			setAlight(level, Strikes.dockedAt(ship, block));
		}
		burning.clear();
	}

	/** Fire set on a block standing in the world, on its top where it can be or else beside it: whether it took. */
	static boolean setAlight(ServerLevel level, BlockPos pos) {
		if (!level.hasChunkAt(pos)) return false;
		for (Direction side : new Direction[] {Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
			BlockPos flame = pos.relative(side);
			if (!level.getBlockState(flame).isAir() || !BaseFireBlock.canBePlacedAt(level, flame, side.getOpposite())) continue;
			level.setBlock(flame, BaseFireBlock.getState(level, flame), Block.UPDATE_ALL);
			return true;
		}
		return false;
	}

	/** Her blocks the game's fire is beside, in port. */
	private static Set<RelativeBlockPos> watchInPort(ServerLevel level, MultiBlockShipEntity ship) {
		Set<RelativeBlockPos> alight = new HashSet<>();
		for (ShipBlock block : ship.getBlocks()) {
			BlockPos pos = Strikes.dockedAt(ship, block);
			if (!level.hasChunkAt(pos)) continue;
			for (Direction side : Direction.values()) {
				if (level.getBlockState(pos.relative(side)).getBlock() instanceof BaseFireBlock) {
					alight.add(block.relativePos());
					break;
				}
			}
		}
		return alight;
	}

	/** Ignite odds and burn odds, as the game's fire knows them; nothing for what does not burn. */
	private static int[] odds(BlockState state) {
		FlammableBlockRegistry.Entry entry = FlammableBlockRegistry.getDefaultInstance().get(state.getBlock());
		if (entry != null && entry.getIgniteOdds() > 0) return new int[] {entry.getIgniteOdds(), entry.getBurnOdds()};
		return state.ignitedByLava() ? new int[] {PLANK_ODDS, PLANK_BURN} : new int[] {0, 0};
	}

	/** How long a block burns before it is gone: a plank some twelve seconds, wool eight. */
	private static int burnTicks(int burnOdds, RandomSource random) {
		return 20 * (6 + 200 / (burnOdds + 10)) + random.nextInt(60);
	}
}
