package justfatlard.big_boats.ship;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import justfatlard.big_boats.block.HelmBlock;
import justfatlard.big_boats.detection.DetectionResult;
import justfatlard.big_boats.detection.FloodFillDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

/**
 * Making a ship of the blocks standing round a helm: what a christening bottle does when it breaks,
 * and what anything else that launches a ship does, so a ship made in code is made exactly as one a
 * player christens.
 *
 * <p>The checks are the bottle's: the helm holds the hull together up to its rating, none of the
 * blocks is already part of a moored ship, and she is not fast to more land than she could carry
 * away. A ship that passes starts moored, her blocks still standing where they were built.
 */
public final class Christening {
	private Christening() {}

	/** What came of it. */
	public sealed interface Outcome permits Launched, Refused {}

	/** She is a ship, moored where she was built; {@code hull} is what the helm took in. */
	public record Launched(MultiBlockShipEntity ship, DetectionResult.Success hull) implements Outcome {}

	/** She is not, and why, in words for whoever tried. */
	public record Refused(String reason) implements Outcome {}

	/**
	 * Christens the structure round this helm.
	 *
	 * @param by     who is christening her, for what glue lets them take; null for nobody, who may take no glued block
	 * @param fitOut anything the new ship is given before she is in the world (an owner, a name),
	 *               so her first tick and first save already have it
	 */
	public static Outcome launch(ServerLevel world, BlockPos helmPos, Consumer<MultiBlockShipEntity> fitOut) {
		return launch(world, helmPos, null, fitOut);
	}

	public static Outcome launch(ServerLevel world, BlockPos helmPos, ServerPlayer by, Consumer<MultiBlockShipEntity> fitOut) {
		BlockState helmState = world.getBlockState(helmPos);
		if (!(helmState.getBlock() instanceof HelmBlock)) {
			return new Refused("There is no helm here: a ship is christened at her helm");
		}
		Direction helmFacing = helmState.getValue(HelmBlock.FACING);

		// What this particular helm can hold together, not what the mod can: a plain helm is rated
		// for a boat, and Tonnage is what buys a ship.
		int capacity = HelmBlock.capacityAt(world, helmPos);
		DetectionResult result = FloodFillDetector.detect(world, helmPos, capacity);
		if (!(result instanceof DetectionResult.Success success)) {
			return new Refused(result instanceof DetectionResult.Failure failure ? failure.message() : "Detection failed");
		}

		// None of these blocks may already be part of a ship.
		Set<BlockPos> shipPositions = new HashSet<>();
		for (ShipBlock block : success.blocks()) {
			shipPositions.add(block.relativePos().toWorldPos(helmPos));
		}
		for (BlockPos pos : shipPositions) {
			String keeper = justfatlard.big_boats.integration.GlueAboard.keptBy(world, by, pos);
			if (keeper != null) return new Refused("Part of her is glued down by " + keeper + ": only they can make a ship of it");
		}
		for (MultiBlockShipEntity existingShip : world.getEntities(
				EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(helmPos).inflate(ShipConfig.SHIP_OVERLAP_SEARCH_RANGE),
				MultiBlockShipEntity::isDocked)) {
			for (BlockPos existingPos : existingShip.getDockedBlockPositions()) {
				if (shipPositions.contains(existingPos)) {
					return new Refused("These blocks are already part of a ship!");
				}
			}
		}
		var groundingResult = FloodFillDetector.detectGrounding(
			world, shipPositions, success.blockCount(), capacity, helmPos);
		if (!groundingResult.canUndock()) {
			return new Refused("She is joined to the land: cut her free first");
		}

		// Spawned at the helm block's corner.
		MultiBlockShipEntity ship = new MultiBlockShipEntity(
			world, helmPos.getX(), helmPos.getY(), helmPos.getZ(), success.blocks(), helmFacing);
		ship.setCapacity(capacity);
		ship.readHelm(world, helmPos);
		fitOut.accept(ship);

		// Initialised before she is spawned, so her first tick never sees her half made.
		ship.initializeShip(helmPos);
		world.addFreshEntity(ship);
		return new Launched(ship, success);
	}
}
