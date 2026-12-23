package justfatlard.big_boats.helm;

/**
 * What a pilot wants of her this tick, in the units a player's keys give her.
 *
 * @param throttle -1 full astern to 1 full ahead
 * @param turn -1 to 1 of {@link justfatlard.big_boats.ship.ShipConfig#TURN_SPEED}, positive to raise her yaw
 * @param climb -1 to 1, heard only by a Windborne helm
 * @param warpX blocks to haul her sideways or along, as if on her lines, a tick: the last fraction into a berth
 */
public record Orders(float throttle, float turn, float climb, double warpX, double warpZ) {
	/** The most a tick's warp moves her on each axis. */
	public static final double MOST_WARP = 0.06;

	/** Throttle off, drifting to a stop. */
	public static final Orders NONE = new Orders(0, 0, 0, 0, 0);

	public Orders(float throttle, float turn) {
		this(throttle, turn, 0, 0, 0);
	}
}
