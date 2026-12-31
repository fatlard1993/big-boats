package justfatlard.big_boats.ship.sea;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import justfatlard.big_boats.ship.HullCells;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipConfig;
import justfatlard.big_boats.util.Land;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Fire aboard one ship. In port her blocks are the world's, and the game's own fire burns them;
 * at sea there is nothing in the world for it to burn, so it burns here: which of her blocks are
 * alight, how long each has left, and what catches next. What is alight crosses with her when she
 * sets sail or docks.
 *
 * <p>At sea it is lit as the game's fire is lit, by fire set beside her blocks in her stretch of
 * {@link AtSea} (a fire arrow, a blaze's fireball), and fought as the game's is: a bucket of water
 * thrown on it, or rain. Whoever stands on a burning block catches. Under way the wind of her going
 * fans it: fire takes faster the faster she sails, and fastest towards her stern.
 *
 * <p>Her helm is never burnt away, here or by the game's fire in port, which would release her: it
 * burns until it is put out, and each burning stretch of it is counted, for a fleet battle to
 * take from her helm's strength.
 */
public final class Fire {
	/** Ignite odds for a block lava would light but the flammability registry does not list, a helm say: a plank's. */
	private static final int PLANK_ODDS = 5;
	private static final int PLANK_BURN = 20;
	/** How much a ship at full speed multiplies the odds of the block astern of a fire catching. */
	private static final double FANNED = 4.0;
	/** Ticks between one burning helm's losses of strength. */
	private static final int HELM_SCORCH_EVERY = 40;
	/** Ticks between setting alight whoever stands on a burning block. */
	private static final int SCORCH_EVERY = 10;
	/** The odds, each second, that rain puts out one block's fire: the game's own fire's, when it is fresh. */
	private static final double RAIN_PUTS_OUT = 0.2;

	/** Her blocks alight at sea, and the ticks each has before it is burnt away. */
	private final Map<RelativeBlockPos, Integer> burning = new HashMap<>();
	/** Burnt away at sea and scorched at the helm since a fleet battle last asked. */
	private int goneSince;
	private int scorchedSince;

	/** What fire has done to her since last asked: blocks burnt away, and how much it took from her helm. */
	public record Burnt(int gone, int scorched) {}

	public int alight() {
		return burning.size();
	}

	public boolean isAlight(RelativeBlockPos rel) {
		return burning.containsKey(rel);
	}

	/** Sets one of her blocks at sea alight, if it burns and is not already: whether it caught. */
	public boolean light(ShipBlock block, RandomSource random) {
		if (burning.containsKey(block.relativePos())) return false;
		int[] odds = odds(block.blockState());
		if (odds[0] <= 0) return false;
		burning.put(block.relativePos(), burnTicks(odds[1], random));
		return true;
	}

	/**
	 * Fire set in an empty place of her stretch: each of her blocks beside it that burns catches,
	 * as the game's fire there would have burnt them. Whether any did.
	 */
	boolean kindleBeside(MultiBlockShipEntity ship, RelativeBlockPos at, RandomSource random) {
		Map<RelativeBlockPos, Integer> cells = HullCells.of(ship);
		var blocks = ship.getBlocks();
		boolean caught = false;
		for (Direction way : Direction.values()) {
			Integer index = cells.get(new RelativeBlockPos(at.x() + way.getStepX(), at.y() + way.getStepY(), at.z() + way.getStepZ()));
			if (index != null && light(blocks.get(index), random)) caught = true;
		}
		return caught;
	}

	/** Puts out every fire of hers within {@code radius} blocks of this one: how many. */
	public int douse(RelativeBlockPos at, int radius) {
		int before = burning.size();
		burning.keySet().removeIf(rel -> Math.abs(rel.x() - at.x()) <= radius && Math.abs(rel.y() - at.y()) <= radius
			&& Math.abs(rel.z() - at.z()) <= radius);
		return before - burning.size();
	}

	/** What fire has done to her since this was last asked. */
	public Burnt drain() {
		Burnt burnt = new Burnt(goneSince, scorchedSince);
		goneSince = 0;
		scorchedSince = 0;
		return burnt;
	}

	/**
	 * Setting sail: her blocks the game's fire is beside in port, looked for while they still stand
	 * in the world. Lit at sea by {@link #carriedAboard} once they are hers alone.
	 */
	public static Set<RelativeBlockPos> alightInPort(ServerLevel level, MultiBlockShipEntity ship) {
		Set<RelativeBlockPos> alight = new HashSet<>();
		for (ShipBlock block : ship.getBlocks()) {
			BlockPos pos = standsAt(ship, block);
			if (!Land.here(level, pos)) continue;
			for (Direction side : Direction.values()) {
				if (level.getBlockState(pos.relative(side)).getBlock() instanceof BaseFireBlock) {
					alight.add(block.relativePos());
					break;
				}
			}
		}
		return alight;
	}

	/** Under way: what was burning in port burns on at sea. */
	public void carriedAboard(MultiBlockShipEntity ship, Set<RelativeBlockPos> alight, RandomSource random) {
		if (alight.isEmpty()) return;
		Map<RelativeBlockPos, Integer> cells = HullCells.of(ship);
		for (RelativeBlockPos rel : alight) {
			Integer index = cells.get(rel);
			if (index != null) light(ship.getBlocks().get(index), random);
		}
	}

	/** Docked: what was burning at sea set alight in the world, beside the block it was burning on. */
	public void handAshore(ServerLevel level, MultiBlockShipEntity ship) {
		if (burning.isEmpty()) return;
		for (ShipBlock block : ship.getBlocks()) {
			if (!burning.containsKey(block.relativePos())) continue;
			setAlight(level, standsAt(ship, block));
		}
		burning.clear();
	}

	/** A tick at sea: what is alight burns and spreads, and what has burnt through is gone from her. */
	public void tick(ServerLevel level, MultiBlockShipEntity ship) {
		if (burning.isEmpty()) return;
		int ticks = ship.tickCount;
		RandomSource random = level.getRandom();
		Map<RelativeBlockPos, Integer> cells = HullCells.of(ship);
		var blocks = ship.getBlocks();
		Vec3 motion = ship.getDeltaMovement();
		double speed = motion.horizontalDistance();
		double fanned = Math.min(1, speed / ShipConfig.MAX_SPEED);
		// The way the wind of her going blows, in her own frame: astern.
		Vec3 astern = Vec3.ZERO;
		if (speed > 1.0E-3) {
			Vec3 here = ship.position();
			astern = ship.pose().toLocalPoint(here.subtract(motion.x, 0, motion.z)).subtract(ship.pose().toLocalPoint(here)).normalize();
		}

		List<Integer> gone = new ArrayList<>();
		Map<RelativeBlockPos, Integer> caught = new HashMap<>();
		for (Map.Entry<RelativeBlockPos, Integer> fire : List.copyOf(burning.entrySet())) {
			RelativeBlockPos rel = fire.getKey();
			Integer index = cells.get(rel);
			if (index == null) {
				burning.remove(rel);
				continue;
			}
			Vec3 at = ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + 0.5, rel.z() + 0.5));
			boolean second = Math.floorMod(ticks + rel.hashCode(), 20) == 0;
			if (second && level.isRainingAt(BlockPos.containing(at).above()) && random.nextDouble() < RAIN_PUTS_OUT) {
				burning.remove(rel);
				level.sendParticles(ParticleTypes.SMOKE, at.x, at.y + 0.5, at.z, 6, 0.3, 0.2, 0.3, 0.01);
				level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 1.0F);
				continue;
			}
			if ((ticks + rel.hashCode()) % 3 == 0) {
				level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, 2, 0.3, 0.3, 0.3, 0.01);
			}
			if ((ticks + rel.hashCode()) % 9 == 0) {
				level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.6, at.z, 1, 0.2, 0.2, 0.2, 0.02);
			}
			if (random.nextInt(60) == 0) {
				level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 1.0F, 0.8F + random.nextFloat() * 0.4F);
			}
			if (blocks.get(index).isHelm()) {
				if ((ticks + rel.hashCode()) % HELM_SCORCH_EVERY == 0) scorchedSince++;
			} else if (fire.getValue() <= 1) {
				burning.remove(rel);
				gone.add(index);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.03);
				continue;
			} else {
				burning.put(rel, fire.getValue() - 1);
			}
			// Once a second, each fire reaches for its neighbours.
			if (!second) continue;
			for (Direction way : Direction.values()) {
				RelativeBlockPos next = new RelativeBlockPos(rel.x() + way.getStepX(), rel.y() + way.getStepY(), rel.z() + way.getStepZ());
				if (burning.containsKey(next) || caught.containsKey(next)) continue;
				Integer nextIndex = cells.get(next);
				if (nextIndex == null) continue;
				int[] odds = odds(blocks.get(nextIndex).blockState());
				if (odds[0] <= 0) continue;
				double chance = (odds[0] + 10) / 100.0 * 0.6;
				if (way == Direction.UP) chance *= 1.5;
				double along = way.getStepX() * astern.x + way.getStepZ() * astern.z;
				chance *= along > 0 ? 1 + FANNED * fanned * along : 1 - 0.5 * fanned * -along;
				if (random.nextDouble() < chance) caught.put(next, burnTicks(odds[1], random));
			}
		}
		burning.putAll(caught);
		if (ticks % SCORCH_EVERY == 0) scorchDeck(level, ship);
		if (gone.isEmpty()) return;
		gone.sort((a, b) -> Integer.compare(b, a));
		for (int index : gone) ship.removeShipBlock(index);
		goneSince += gone.size();
	}

	/** Whoever stands on a burning block of hers catches, as they would standing in fire in port. */
	private void scorchDeck(ServerLevel level, MultiBlockShipEntity ship) {
		if (burning.isEmpty()) return;
		var around = ship.getBoundingBox().inflate(ship.hullReach() + 2);
		for (LivingEntity standing : level.getEntitiesOfClass(LivingEntity.class, around, LivingEntity::isAlive)) {
			Vec3 feet = ship.pose().toLocalPoint(standing.position().subtract(0, 0.2, 0));
			if (burning.containsKey(new RelativeBlockPos(Mth.floor(feet.x), Mth.floor(feet.y), Mth.floor(feet.z)))) {
				standing.igniteForSeconds(3);
			}
		}
	}

	/** How far round the block a bucket of water is thrown on puts fire out. */
	private static final int DOUSE = 1;
	/** How finely a thrown bucket's path is walked: a quarter block, so it cannot step over a plank. */
	private static final double STEP = 0.25;
	/** How far from a player a ship's anchor can be with her blocks still in reach, as her sounds reckon it. */
	private static final double SEARCH = 48;

	/**
	 * A bucket of water thrown on a fire aboard a ship at sea, where there is no fire in the world
	 * for it to land on: it puts out what burns round the first of her blocks the player looks at.
	 */
	public static InteractionResult thrownWater(ServerPlayer player, InteractionHand hand) {
		ItemStack held = player.getItemInHand(hand);
		if (!held.is(Items.WATER_BUCKET) || !(player.level() instanceof ServerLevel level)) return InteractionResult.PASS;
		Vec3 eye = player.getEyePosition();
		Vec3 reach = eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
		for (MultiBlockShipEntity ship : level.getEntitiesOfClass(MultiBlockShipEntity.class, player.getBoundingBox().inflate(SEARCH),
				ship -> !ship.isDocked() && ship.fire().alight() > 0)) {
			RelativeBlockPos struck = ship.sailedLately().stream().map(since -> firstStruck(ship, eye.add(since), reach.add(since)))
				.filter(rel -> rel != null && ship.fire().douse(rel, DOUSE) > 0).findFirst().orElse(null);
			if (struck == null) continue;
			Vec3 at = ship.pose().toWorldPoint(new Vec3(struck.x() + 0.5, struck.y() + 0.5, struck.z() + 0.5));
			level.sendParticles(ParticleTypes.SPLASH, at.x, at.y + 0.5, at.z, 20, 0.6, 0.3, 0.6, 0.1);
			level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 1.0F);
			if (!player.hasInfiniteMaterials()) player.setItemInHand(hand, new ItemStack(Items.BUCKET));
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	private static @Nullable RelativeBlockPos firstStruck(MultiBlockShipEntity ship, Vec3 from, Vec3 to) {
		Map<RelativeBlockPos, Integer> cells = HullCells.of(ship);
		int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / STEP));
		for (int i = 0; i <= steps; i++) {
			Vec3 local = ship.pose().toLocalPoint(from.lerp(to, i / (double) steps));
			RelativeBlockPos rel = new RelativeBlockPos(Mth.floor(local.x), Mth.floor(local.y), Mth.floor(local.z));
			if (cells.containsKey(rel)) return rel;
		}
		return null;
	}

	/** Fire set on a block standing in the world, on its top where it can be or else beside it: whether it took. */
	public static boolean setAlight(ServerLevel level, BlockPos pos) {
		if (!Land.here(level, pos)) return false;
		for (Direction side : new Direction[] {Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
			BlockPos flame = pos.relative(side);
			if (!level.getBlockState(flame).isAir() || !BaseFireBlock.canBePlacedAt(level, flame, side.getOpposite())) continue;
			level.setBlock(flame, BaseFireBlock.getState(level, flame), Block.UPDATE_ALL);
			return true;
		}
		return false;
	}

	/** Where one of a docked ship's blocks stands in the world. */
	public static BlockPos standsAt(MultiBlockShipEntity ship, ShipBlock block) {
		RelativeBlockPos rel = block.relativePos();
		return BlockPos.containing(ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + 0.5, rel.z() + 0.5)));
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
