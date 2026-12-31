package justfatlard.big_boats.fleet;

import java.util.LinkedHashMap;
import java.util.Map;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The two ships a fleet battle is fought in, drawn block by block round the helm the way a player
 * builds one: a floor on the water's surface, a gunwale round it, the helm at the stern and masts
 * carrying sails in the team's colour. Nothing here places a block; {@link #draw} says where each
 * goes, and the game lays them and christens the helm as a bottle would.
 *
 * <p>Offsets are from the helm, across the ship ({@code side}), along it toward the bow
 * ({@code ahead}) and up, with the floor one below the helm. The sloop holds under a plain helm's
 * hundred blocks; the ship needs a helm with one level of Tonnage.
 */
public final class Hulls {
	private Hulls() {}

	/** One kind of ship: how long and wide she is, and what the helm must be rated for. */
	public enum Kind {
		/** A sloop: nine long, five wide, one mast. */
		SMALL(-1, 7, 2, false, new int[] {4}, 0),
		/** A two-masted ship: fifteen long, seven wide, a keel under her floor and a raised stern rail. */
		LARGE(-2, 12, 3, true, new int[] {4, 8}, 1);

		final int stern;
		final int bow;
		final int beam;
		final boolean keel;
		final int[] masts;
		final int tonnage;

		Kind(int stern, int bow, int beam, boolean keel, int[] masts, int tonnage) {
			this.stern = stern;
			this.bow = bow;
			this.beam = beam;
			this.keel = keel;
			this.masts = masts;
			this.tonnage = tonnage;
		}

		/** The Tonnage her helm carries. */
		public int tonnage() {
			return tonnage;
		}

		/** How far to either side of the helm her rail runs amidships. */
		public int beam() {
			return beam;
		}

		/** How far her hull reaches from its middle, the longer way. */
		public int reach() {
			return (bow - stern + 2) / 2;
		}

		/** How far ahead of the helm the middle of her hull is. */
		public int middle() {
			return (bow + stern) / 2;
		}

		/** How tall her masts stand above the helm. */
		public int height() {
			return masts.length > 1 ? 5 : 4;
		}

		/** Where a sailor is set down aboard: on the deck two ahead of the helm, clear of mast and rail. */
		public int standAhead() {
			return 2;
		}
	}

	/**
	 * Every block of her, keyed by its offset from the helm in the world, for a ship whose bow
	 * points {@code ahead}. The helm faces back toward its pilot, so she sails the way she points.
	 */
	public static Map<BlockPos, BlockState> draw(Kind kind, Direction ahead, DyeColor sails) {
		Direction side = ahead.getClockWise();
		Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
		BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
		BlockState rail = Blocks.SPRUCE_PLANKS.defaultBlockState();
		BlockState keel = Blocks.DARK_OAK_PLANKS.defaultBlockState();
		BlockState mast = Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
		BlockState sail = Blocks.WOOL.pick(sails).defaultBlockState();

		for (int along = kind.stern; along <= kind.bow; along++) {
			int width = widthAt(kind, along);
			for (int across = -width; across <= width; across++) {
				blocks.put(at(ahead, side, along, across, -1), planks);
				boolean edge = Math.abs(across) == width || along == kind.stern || along == kind.bow;
				if (edge) blocks.put(at(ahead, side, along, across, 0), rail);
				if (kind.keel && along > kind.stern && along < kind.bow && Math.abs(across) < kind.beam) {
					blocks.put(at(ahead, side, along, across, -2), keel);
				}
			}
		}
		// A second rail across the stern, for whoever holds the helm to crouch behind.
		if (kind.keel) {
			for (int across = -kind.beam; across <= kind.beam; across++) blocks.put(at(ahead, side, kind.stern, across, 1), rail);
		}
		for (int step : kind.masts) {
			for (int up = 0; up < kind.height(); up++) blocks.put(at(ahead, side, step, 0, up), mast);
			for (int up = 2; up < kind.height(); up++) {
				for (int across = 1; across <= kind.beam; across++) {
					blocks.put(at(ahead, side, step, across, up), sail);
					blocks.put(at(ahead, side, step, -across, up), sail);
				}
			}
		}
		blocks.put(BlockPos.ZERO, BigBoats.HELM_BLOCK.defaultBlockState().setValue(HelmBlock.FACING, ahead.getOpposite()));
		return blocks;
	}

	/** Her half width at this step: the full beam, drawn in at the bow. */
	private static int widthAt(Kind kind, int along) {
		if (along == kind.bow) return 1;
		if (along == kind.bow - 1 && kind.beam > 2) return kind.beam - 1;
		return kind.beam;
	}

	private static BlockPos at(Direction ahead, Direction side, int along, int across, int up) {
		return new BlockPos(ahead.getStepX() * along + side.getStepX() * across, up,
			ahead.getStepZ() * along + side.getStepZ() * across);
	}
}
