package justfatlard.big_boats.helm;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/**
 * The room a ship takes up, measured from her helm, which is what she turns about.
 *
 * @param turning the radius that clears her whichever way she turns
 * @param beam half the width that clears her along her heading
 * @param bottom her lowest cell at the height measured, and {@code top} her highest
 */
record Hull(double turning, double beam, int bottom, int top) {
	static Hull of(MultiBlockShipEntity ship, double helmY) {
		double turning = 0, beam = 0;
		int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
		boolean alongZ = ship.getHelmFacing().getAxis() == Direction.Axis.Z;
		for (ShipBlock block : ship.getBlocks()) {
			RelativeBlockPos at = block.relativePos();
			turning = Math.max(turning, Math.hypot(Math.abs(at.x()) + 0.5, Math.abs(at.z()) + 0.5));
			beam = Math.max(beam, Math.abs(alongZ ? at.x() : at.z()) + 0.5);
			low = Math.min(low, at.y());
			high = Math.max(high, at.y());
		}
		return new Hull(turning, beam, Mth.floor(helmY) + low, Mth.ceil(helmY) + high);
	}

	static double headingX(MultiBlockShipEntity ship, double yawRadians) {
		return -Math.sin(Math.toRadians(ShipBlockUtils.directionToYaw(ship.getHelmFacing())) + yawRadians);
	}

	static double headingZ(MultiBlockShipEntity ship, double yawRadians) {
		return Math.cos(Math.toRadians(ShipBlockUtils.directionToYaw(ship.getHelmFacing())) + yawRadians);
	}

	/** The yaw that points her bow this way. */
	static double yawToward(MultiBlockShipEntity ship, double dx, double dz) {
		return Math.atan2(-dx, dz) - Math.toRadians(ShipBlockUtils.directionToYaw(ship.getHelmFacing()));
	}

	/** The way round from one heading to another, the short way, positive to raise her yaw. */
	static double turnBetween(double from, double to) {
		return Math.IEEEremainder(to - from, 2 * Math.PI);
	}

	static double speedAhead(MultiBlockShipEntity ship) {
		ShipPose pose = ship.pose();
		return ship.velocityX() * headingX(ship, pose.yawRadians()) + ship.velocityZ() * headingZ(ship, pose.yawRadians());
	}
}
