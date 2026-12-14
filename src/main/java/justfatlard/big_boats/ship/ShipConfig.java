package justfatlard.big_boats.ship;

/**
 * Central configuration constants for ship behavior.
 * All values tuned by playtesting unless noted otherwise.
 */
public final class ShipConfig {
	// --- Physics constants (tuned by feel to match vanilla boat "weight") ---

	// Acceleration per tick when W is held, up to harbour speed. Low value gives ships inertia.
	public static final double ACCELERATION = 0.008;

	/**
	 * Harbour speed, blocks/tick: 0.18 is about 3.6 blocks a second, which a ship reaches in a
	 * second and a half and can be steered through a channel at. Reversing tops out here too.
	 */
	public static final double HARBOUR_SPEED = 0.18;

	/**
	 * Past harbour speed a held throttle keeps building, this much a tick before drag, so open
	 * water is crossed fast and a channel is not: it takes some sixteen seconds of clear water to
	 * get from harbour speed to the top.
	 *
	 * <p>Paired with {@link #POWERED_DRAG}: under throttle speed levels off where this equals what
	 * drag takes, {@code a * d / (1 - d)}, which here is about 1.5 blocks a tick. That has to sit
	 * well above {@link #MAX_SPEED} or a held throttle creeps up on the top and never quite gets
	 * there; at 0.0015 it levelled off near 0.75, under the 0.8 the top was raised to.
	 */
	public static final double OPEN_WATER_ACCELERATION = 0.003;

	/**
	 * Top speed in blocks/tick. 0.8 is 16 blocks a second, about twice what a vanilla boat makes on
	 * open water. Let go of the throttle up there and it takes three or four seconds to come back
	 * down to harbour speed.
	 *
	 * <p>Keep it under 0.98. A move is tested where the hull ends up, not along the way, and a hull
	 * block is sampled just inside its own faces, 0.98 of a block apart; a step longer than that
	 * could carry a one-block wall clean through a one-block wall between one tick and the next.
	 * Each axis is stepped and tested on its own, so it is the speed along an axis that matters,
	 * never more than this.
	 */
	public static final double MAX_SPEED = 0.8;

	// Multiplied against velocity each tick with no throttle: 2% a tick, a few seconds to stop.
	public static final double DRAG = 0.98;

	// The same under throttle: light enough that speed can build. MAX_SPEED is what caps it.
	public static final double POWERED_DRAG = 0.998;

	/**
	 * Kept of sideways speed each tick: the keel. A ship slides only a little across its heading,
	 * so at speed a turn carves rather than drifts on the way it was going.
	 */
	public static final double KEEL = 0.85;

	// Rotation rate: 2 degrees/tick = 40 deg/sec = full 360° in 9 seconds.
	public static final float TURN_SPEED = (float) Math.toRadians(2.0);

	/**
	 * The largest box a docking ship will flood to look for enclosed rooms to drain.
	 *
	 * <p>Not a tuning knob so much as a floor under the worst case: the search is over the hull's
	 * bounding box, and a ship's block count says nothing about how far apart those blocks are.
	 * Half a million positions is a generous forty-block cube and still a cheap HashSet.
	 */
	public static final long MAX_BAIL_VOLUME = 512_000;

	/**
	 * How long a ship keeps asking the level for the collision entities its last session left.
	 *
	 * <p>Ten seconds. They arrive with their chunk, which is not the tick the ship arrives on, and
	 * an entity that has not appeared in this long is not going to.
	 */
	public static final int ORPHAN_SWEEP_TICKS = 200;

	// --- Size limits ---

	// Upper bound on flood-fill detection. Balances ship ambition vs. server entity budget.
	/**
	 * The largest ship any helm can command: the Tonnage III rating.
	 *
	 * <p>Also the ceiling on every internal search bound but one, which is why it stays a plain
	 * constant rather than becoming per-ship - those bounds are about not walking the world
	 * forever, not about what a particular helm is rated for. The exception is
	 * {@link #SIZE_REPORT_LIMIT}.
	 */
	public static final int MAX_BLOCKS = 2000;

	/**
	 * How far a ship too big for its helm is counted, so the refusal can say how big it is; past
	 * this it is only "3000+". The one search allowed past {@link #MAX_BLOCKS}, and only ever on the
	 * way to saying no.
	 */
	public static final int SIZE_REPORT_LIMIT = 3000;

	/**
	 * Ship size a helm can hold together, by Tonnage level.
	 *
	 * <p>Index 0 is a plain helm off the crafting table, and 100 blocks is a boat rather than a
	 * barge - enough to be worth sailing and cheap enough to try. The enchantment is the whole of
	 * the progression from there, so a big ship is something earned rather than the only size on
	 * offer.
	 */
	private static final int[] CAPACITY_BY_TONNAGE = {100, 400, 1000, MAX_BLOCKS};

	/** Capacity for an enchantment level, clamped so an over-levelled helm is still answerable. */
	public static int capacityForTonnage(int tonnage) {
		if (tonnage <= 0) return CAPACITY_BY_TONNAGE[0];
		return CAPACITY_BY_TONNAGE[Math.min(tonnage, CAPACITY_BY_TONNAGE.length - 1)];
	}

	// Helm + at least one other block. A lone helm is not a ship.
	public static final int MIN_BLOCKS = 2;

	// --- Grounding detection ---

	// Max vertical distance (blocks) when scanning for land mass below/above ship.
	// 8 blocks covers most dock/shore scenarios without catching sea floor in deep ocean.
	public static final int MAX_GROUNDING_Y_RANGE = 8;

	/**
	 * How far behind its latest position a client draws a moving entity, in ticks of travel.
	 *
	 * <p>A client slides an entity a third of the way to each new position per tick, and with a
	 * new position every tick that settles two ticks of travel behind. The helm's click box is
	 * sent this far ahead so the sliding lands it on the helm the deck draws.
	 *
	 * <p>Cushions are not sent ahead at all. They blend by the deck's own rule, so sent where the
	 * deck is they are drawn where the deck is drawn, and whoever sits on one sits on the boards.
	 */
	public static final double CLIENT_INTERP_TICKS = 2.0;

	// --- Height keeping ---
	// A ship holds the height it was christened at; nothing tracks the water any more.

	/**
	 * Ticks between a sailing ship looking for cushions it should be carrying. Comfortably under
	 * vanilla's own hundred-tick support check, which is the thing being got in front of.
	 */
	public static final int SEAT_SCAN_INTERVAL = 40;

	/** Ticks between a docked ship checking that it still has a helm to be steered by. */
	public static final int DOCKED_HELM_CHECK_INTERVAL = 40;

	public static final double HOLD_SNAP_THRESHOLD = 0.01;

	// Fraction of Y distance to close per tick. 0.1 = 10% per tick ≈ smooth ease-in.
	public static final double HOLD_LERP_FACTOR = 0.1;

	// Maximum Y velocity in blocks/tick. Prevents jarring vertical jumps.
	public static final double HOLD_MAX_Y_SPEED = 0.1;

	/**
	 * How fast a Windborne helm climbs or dives while its pilot holds jump, in blocks a tick: a
	 * little quicker than she eases back to her held height, so the key is felt at once.
	 */
	public static final double CLIMB_SPEED = 0.15;

	/** How far down a Windborne pilot looks, in degrees below level, for jump to dive instead of climb. */
	public static final float DIVE_PITCH = 45;

	/**
	 * Speed lost to each block of terrain a hull knocks loose, per point of the block's hardness:
	 * sand (0.5) keeps 95%, stone (1.5) 85%, deepslate (3) 70%.
	 */
	public static final double RAM_DRAG = 0.1;

	/** The least of her speed one move can keep, however much she ploughs through at once. */
	public static final double RAM_LEAST_KEPT = 0.25;

	/**
	 * Most terrain blocks one move knocks loose. A broad hull meeting a cliff face on Ram III
	 * would otherwise break the whole face in one tick and bury the sea in drops; past this she
	 * is held up a tick while she works through it.
	 */
	public static final int RAM_MOST_PER_MOVE = 12;

	// --- Entity tracking ---

	// Tracking range in chunks. 32 ensures large ships remain visible at distance.
	public static final int ENTITY_TRACKING_RANGE = 32;

	// --- Interaction ranges ---
	public static final double PLAYER_REACH = 4.5;
	public static final int CLEANUP_LIGHT_RADIUS = 50;
	public static final double DOCKED_HELM_SEARCH_RANGE = 5.0;
	public static final double SHIP_OVERLAP_SEARCH_RANGE = 50.0;

	// --- Camera (Pandorical CameraApi hints, pushed server-side on mount/dismount) ---
	// Distance scales with ship size: MIN + blockCount * PER_BLOCK, clamped to [MIN, MAX].
	/**
	 * Camera pull-back for someone sitting on a cushion rather than steering.
	 *
	 * <p>Deliberately under {@link #MIN_CAMERA_DISTANCE}, which is where the pilot's own view
	 * starts before it grows with the ship: a passenger gets enough of a step back to see the deck
	 * they are on, and the wider view stays the helm's.
	 */
	public static final float PASSENGER_CAMERA_DISTANCE = 4.0f;

	public static final float MIN_CAMERA_DISTANCE = 6.0f;
	public static final float MAX_CAMERA_DISTANCE = 20.0f;
	public static final float CAMERA_DISTANCE_PER_BLOCK = 0.15f;

	private ShipConfig() {}
}
