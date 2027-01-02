package justfatlard.big_boats.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrittleIceBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.KelpPlantBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.LilyPadBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.HangingMossBlock;
import net.minecraft.world.level.block.HangingRootsBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SporeBlossomBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * Shared utility methods for ship block operations and coordinate transforms.
 */
public final class ShipBlockUtils {

	/**
	 * Checks if a block should be broken by ship collision instead of blocking movement.
	 * These are fragile/plant blocks like seagrass, kelp, lily pads, etc.
	 *
	 * <p>{@link DoublePlantBlock} covers both tall seagrass and tall flowers; the
	 * subclasses other mappings name {@code TallSeagrassBlock}/{@code TallFlowerBlock}
	 * share this common parent on the current version.</p>
	 *
	 * <p>Brittle ice is here rather than with the ice Ram breaks: it cracks under a footstep, so
	 * it is no more a ship's material than kelp is, and no more in her way. The water beside a
	 * blue-ice keel freezes into it whenever anything changes nearby, christening and docking
	 * included; were it hull, she would take on a skirt of it, and were it ice, a ship without
	 * Ram could be frozen in at her own mooring.</p>
	 */
	public static boolean isBreakableByShip(BlockState state) {
		Block block = state.getBlock();

		if (block instanceof SeagrassBlock
			|| block instanceof KelpBlock
			|| block instanceof KelpPlantBlock
			|| block instanceof LilyPadBlock
			|| block instanceof DoublePlantBlock
			|| block instanceof FlowerBlock
			|| block instanceof SugarCaneBlock
			|| block instanceof VineBlock
			|| block instanceof SnowLayerBlock
			|| block instanceof WebBlock
			|| block instanceof LightBlock
			|| block instanceof BrittleIceBlock) {
			return true;
		}

		// Also break replaceable non-air blocks (tall grass, ferns, etc.)
		return state.canBeReplaced() && !state.isAir();
	}

	/**
	 * What grows over rock and hangs from it, and chorus trees: sculk veins, lichen, resin, roots,
	 * hanging moss and vines, mushrooms. It gives way to any hull as kelp does and costs her nothing.
	 * Not among {@link #isBreakableByShip} with the kelp, because one growing on deck is hers.
	 */
	public static boolean isWildGrowth(BlockState state) {
		Block block = state.getBlock();
		return state.is(Blocks.CHORUS_PLANT) || state.is(Blocks.CHORUS_FLOWER)
			|| block instanceof MultifaceBlock
			|| block instanceof GrowingPlantBlock
			|| block instanceof HangingRootsBlock
			|| block instanceof HangingMossBlock
			|| block instanceof SporeBlossomBlock
			|| block instanceof MushroomBlock;
	}

	/**
	 * Most solid neighbours a block of natural terrain can have and still be knocked loose by a
	 * hull: a spur of reef, a lone rock on the seabed, the corner of a ledge. Each level of Ram on
	 * the helm allows one more, so Ram III takes any terrain with a face open to the water.
	 */
	public static final int LOOSE_AT_MOST_SUPPORTS = 2;

	/** Whether a hull with an unenchanted helm clears this block from its path. */
	public static boolean isKnockedLooseByShip(BlockGetter world, BlockPos pos, BlockState state) {
		return isKnockedLooseByShip(world, pos, state, 0);
	}

	/**
	 * Whether a sailing hull clears this block from its path rather than stopping at it: coral
	 * growing on the reef, chorus and other wild growth, and natural terrain held on by no more than
	 * {@link #LOOSE_AT_MOST_SUPPORTS} faces, plus one face for each level of {@code ram}. From
	 * Ram I a hull also breaks ice and the leaves of a tree, however they are held.
	 *
	 * <p>Only natural terrain, because the rule cannot tell a spur of reef from the end of a jetty,
	 * and a ship should not take out a pier post by bumping it. Ram widens what counts as loose,
	 * never what counts as natural: no level breaks a block somebody built. Leaves count only
	 * when they grew there, which the game records; plain ice is taken to be the sea's, and
	 * packed and blue ice, which do not form on water, are left as somebody's road.
	 *
	 * <p>Kept out of {@link #isBreakableByShip}, which also decides what a ship can be built from,
	 * so a coral fan or a sea pickle on deck is still part of the ship.
	 *
	 * <p>Support is counted on the world as it stands; a caller breaking several blocks in one
	 * move should decide all of them before breaking any, or one broken block loosens the next.
	 */
	public static boolean isKnockedLooseByShip(BlockGetter world, BlockPos pos, BlockState state, int ram) {
		Block block = state.getBlock();
		if (block instanceof BaseCoralPlantTypeBlock || block instanceof SeaPickleBlock || isWildGrowth(state)) return true;
		if (ram > 0 && (block instanceof IceBlock
				|| block instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT))) {
			return true;
		}
		if (!isNaturalTerrain(state)) return false;

		int allowed = LOOSE_AT_MOST_SUPPORTS + Math.max(0, ram);
		int supports = 0;
		for (Direction side : Direction.values()) {
			BlockPos neighbourPos = pos.relative(side);
			// Unloaded reads as air; a neighbour nobody can see is not evidence of a spur.
			if (world instanceof LevelReader reader && !Land.here(reader, neighbourPos.getX(), neighbourPos.getZ())) {
				if (++supports > allowed) return false;
				continue;
			}
			BlockState neighbour = world.getBlockState(neighbourPos);
			if (neighbour.isAir() || neighbour.liquid() || isBreakableByShip(neighbour)
					|| neighbour.getCollisionShape(world, neighbourPos).isEmpty()) {
				continue;
			}
			if (++supports > allowed) return false;
		}
		return true;
	}

	private static boolean isNaturalTerrain(BlockState state) {
		return state.is(BlockTags.CORAL_BLOCKS)
			|| state.is(Blocks.DEAD_TUBE_CORAL_BLOCK) || state.is(Blocks.DEAD_BRAIN_CORAL_BLOCK)
			|| state.is(Blocks.DEAD_BUBBLE_CORAL_BLOCK) || state.is(Blocks.DEAD_FIRE_CORAL_BLOCK)
			|| state.is(Blocks.DEAD_HORN_CORAL_BLOCK)
			|| state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.SUBSTRATE_OVERWORLD)
			|| state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
			|| state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.MAGMA_BLOCK);
	}

	/**
	 * Checks if a block state is eligible for ship construction.
	 * Excludes air, liquids, and fragile/plant blocks that ships break through.
	 *
	 * <p>That leaves out a layer of snow, or a pile of anything else built the way snow is, even
	 * one lying on the deck. Those join a ship by a rule of their own, {@link #ridesOnShip}: they
	 * are part of whatever they rest on, and nothing else.
	 */
	public static boolean isShipEligible(BlockState state) {
		if (state.isAir() || state.liquid()) {
			return false;
		}

		return !isBreakableByShip(state);
	}

	/**
	 * Whether this block goes where the block under it goes: a layer of snow, or a pile of
	 * anything else stacked in layers the way snow is - by the game's own {@code layers} property,
	 * so a mod's droppings or ash count without this knowing the mod.
	 *
	 * <p>Such a block is replaceable and often has no collision at all, so on its own terms it is
	 * something a hull breaks through rather than builds with ({@link #isBreakableByShip}), and in
	 * the world it still is: a hull still ploughs the snow off a jetty. But one lying on the deck
	 * is not in the hull's way, it is on the hull, and leaving it out of the ship left it hanging
	 * in the air where the deck had been once she sailed. Whether one is resting on a ship is the
	 * caller's to decide, because only the caller knows which blocks are the ship.
	 */
	public static boolean ridesOnShip(BlockState state) {
		return state.hasProperty(BlockStateProperties.LAYERS);
	}

	/**
	 * Whether this block is a sign, a hanging lantern or a cocoa pod held up by the block it was
	 * reached from, going {@code toward} it: where that one goes, it goes, whether or not the two are
	 * drawn touching.
	 */
	public static boolean isFixedTo(BlockState state, Direction toward) {
		Block block = state.getBlock();
		if (block instanceof StandingSignBlock) return toward == Direction.UP;
		if (block instanceof WallSignBlock) return toward == state.getValue(WallSignBlock.FACING);
		if (block instanceof WallHangingSignBlock) {
			return toward.getAxis().isHorizontal() && toward.getAxis() != state.getValue(WallHangingSignBlock.FACING).getAxis();
		}
		if (block instanceof CocoaBlock) return toward == state.getValue(CocoaBlock.FACING).getOpposite();
		return toward == Direction.DOWN && isFixedToSomething(state);
	}

	/** Whether {@link #isFixedTo} is ever so of this block. */
	public static boolean isFixedToSomething(BlockState state) {
		return state.getBlock() instanceof SignBlock || state.getBlock() instanceof CocoaBlock
			|| state.hasProperty(BlockStateProperties.HANGING) && state.getValue(BlockStateProperties.HANGING);
	}

	public static Rotation yawToBlockRotation(float yaw) {
		float normalizedYaw = ((yaw % 360) + 360) % 360;
		int rotation = Math.round(normalizedYaw / 90) % 4;
		return switch (rotation) {
			case 0 -> Rotation.NONE;
			case 1 -> Rotation.CLOCKWISE_90;
			case 2 -> Rotation.CLOCKWISE_180;
			case 3 -> Rotation.COUNTERCLOCKWISE_90;
			default -> Rotation.NONE;
		};
	}

	/**
	 * The heading a helm of this facing sails on, in degrees.
	 *
	 * <p>Away from the way the helm faces, not toward it: the wheel faces the pilot, the pilot
	 * faces the bow, so a helm you read from the south drives the ship north. Deliberately the
	 * inverse of vanilla's {@code Direction.toYRot()}, and the only statement of the convention
	 * anywhere - {@code Showcase} builds its scene from it.
	 */
	public static float directionToYaw(Direction dir) {
		return switch (dir) {
			case SOUTH -> 180f;
			case WEST -> -90f;
			case NORTH -> 0f;
			case EAST -> 90f;
			default -> 0f;
		};
	}

	/**
	 * Rotates an (x, z) offset around the Y axis by the given yaw in radians.
	 */
	public static Vec3 rotateXZ(double x, double z, float yawRadians) {
		double cos = Math.cos(yawRadians);
		double sin = Math.sin(yawRadians);
		return new Vec3(x * cos - z * sin, 0, x * sin + z * cos);
	}

	/**
	 * Snaps a visual yaw to the nearest 90 degrees and computes integer cos/sin.
	 */
	public record SnappedRotation(int cos, int sin, float yawDegrees) {
		public float yawRadians() {
			return (float) Math.toRadians(yawDegrees);
		}
	}

	public static SnappedRotation snappedRotation(float visualYaw) {
		float snapped = Math.round(visualYaw / 90.0f) * 90.0f;
		float rad = (float) Math.toRadians(snapped);
		int cos = (int) Math.round(Math.cos(rad));
		int sin = (int) Math.round(Math.sin(rad));
		return new SnappedRotation(cos, sin, snapped);
	}

	// Cached seat offsets per direction; avoids allocating a new Vec3 every call
	private static final Vec3 SEAT_OFFSET_NORTH = new Vec3(0, 0, -0.5);
	private static final Vec3 SEAT_OFFSET_SOUTH = new Vec3(0, 0, 0.5);
	private static final Vec3 SEAT_OFFSET_EAST = new Vec3(0.5, 0, 0);
	private static final Vec3 SEAT_OFFSET_WEST = new Vec3(-0.5, 0, 0);

	/** Where the pilot stands: on the side the wheel faces, looking back along the heading. */
	public static Vec3 helmSeatOffset(Direction helmFacing) {
		return switch (helmFacing) {
			case NORTH -> SEAT_OFFSET_NORTH;
			case SOUTH -> SEAT_OFFSET_SOUTH;
			case EAST -> SEAT_OFFSET_EAST;
			case WEST -> SEAT_OFFSET_WEST;
			default -> Vec3.ZERO;
		};
	}

	public static BlockPos relativeToWorld(RelativeBlockPos relPos, double helmX, double helmY, double helmZ, int cos, int sin) {
		int rotatedX = relPos.x() * cos - relPos.z() * sin;
		int rotatedZ = relPos.x() * sin + relPos.z() * cos;
		return new BlockPos(
			(int) Math.floor(helmX) + rotatedX,
			(int) Math.floor(helmY) + relPos.y(),
			(int) Math.floor(helmZ) + rotatedZ
		);
	}

	/**
	 * Inverse of relativeToWorld: converts world deltas back to local relative coordinates.
	 */
	public static RelativeBlockPos worldToRelative(int worldDeltaX, int worldDeltaY, int worldDeltaZ, int cos, int sin) {
		int localX = worldDeltaX * cos + worldDeltaZ * sin;
		int localZ = -worldDeltaX * sin + worldDeltaZ * cos;
		return new RelativeBlockPos(localX, worldDeltaY, localZ);
	}

	private ShipBlockUtils() {}
}
