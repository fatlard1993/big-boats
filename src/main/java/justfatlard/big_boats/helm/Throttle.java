package justfatlard.big_boats.helm;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipConfig;

final class Throttle {
	private Throttle() {}

	/** Under what full astern and drag take off her together, so a stop planned at it is one she makes. */
	private static final double BRAKING = 0.007;

	/** The throttle that brings her toward this speed along her heading, negative for astern. */
	static float toward(MultiBlockShipEntity ship, double speed) {
		double ahead = Hull.speedAhead(ship);
		double wanted = speed - ahead * ShipConfig.DRAG;
		double rate = speed > 0 && ahead >= ShipConfig.HARBOUR_SPEED ? ShipConfig.OPEN_WATER_ACCELERATION : ShipConfig.ACCELERATION;
		return (float) Math.clamp(wanted / (wanted < 0 ? ShipConfig.ACCELERATION : rate), -1, 1);
	}

	/** The fastest she may go and still stop within this many blocks. */
	static double stoppingIn(double blocks) {
		return blocks <= 0 ? 0 : Math.sqrt(2 * BRAKING * blocks);
	}

	/** How far she runs on from this speed before she is stopped. */
	static double runOn(double speed) {
		return speed * speed / (2 * BRAKING);
	}
}
