package justfatlard.big_boats.fleet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleFunction;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlockEntity;
import justfatlard.big_boats.ship.Christening;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.big_boats.util.ShipBlockUtils;
import justfatlard.pvp_dimensions.api.ArenaGame;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.api.Setting;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fleet battle: two teams, a ship each, built and christened at either end of an open sea before
 * anyone arrives. A ship is lost when her helm is broken, by arrows, blasts and boarders hacking at
 * it, or when she has lost two thirds of her hull. When time runs out, the less battered ship wins.
 *
 * <p>A game of PvP Dimensions, loaded only where that mod is, by its {@code pvp-dimensions-game}
 * entrypoint. The ships are real Big Boats ships, made by {@link Christening} as a bottle makes
 * one: either team sails its own from the helm, and its sailors are carried on the deck.
 *
 * <p>A ship at sea has no blocks in the world for an arrow or a blast to strike, so the strikes are
 * worked out here, every tick, against her blocks where she is: an arrow that flies into her hull
 * stops there, a burning one sets the plank it hits alight, and TNT going off beside her takes
 * what it would have taken in port. Fire at sea burns as {@link Fire} has it, fanned by her
 * going. In port she is blocks like any other, broken and burnt the usual way, except her helm,
 * which only ever loses strength.
 *
 * <p>She is kept to the arena: its border holds players, not ships, and a ship sailed past it
 * would carry her crew out where the arena sets them back inside, off her deck.
 */
public final class FleetBattle implements ArenaGame {
	public static final String ID = BigBoats.MOD_ID + ":fleet_battle";
	private static final Logger LOGGER = LoggerFactory.getLogger(BigBoats.MOD_ID);

	public static final Setting.Choice SIZE = new Setting.Choice(BigBoats.MOD_ID + ":ship_size", "Ships",
		"How big a ship each team sails", "small", List.of(
			new Setting.Choice.Option("small", "Sloops, one mast"),
			new Setting.Choice.Option("large", "Ships, two masts")));
	public static final Setting.Toggle TNT = new Setting.Toggle(BigBoats.MOD_ID + ":tnt", "TNT",
		"Every sailor carries TNT and flint and steel, to blow a hole in a hull", true);

	/** The two sides. More teams than this share the two ships, each by the side its number falls on. */
	static final int SIDES = 2;
	/** How many hits a helm takes before it breaks. */
	public static final int HELM_STRENGTH = 20;
	/** A ship with less than this share of her hull left goes down. */
	static final double SINKS_BELOW = 1.0 / 3.0;
	/** What a burning arrow does to a helm, against a plain arrow's one. */
	static final int BURNING_HIT = 2;
	static final double BLAST_HULL = 3.0;
	/** A blast this close to a helm breaks it outright; from here out to {@link #BLAST_HELM} it does less and less. */
	static final double BLAST_POINT_BLANK = 1.5;
	static final double BLAST_HELM = 5.0;
	/** How far inside the arena's edge her blocks are kept, so whoever stands at her rail is inside too. */
	static final double ROOM = 1.5;
	/** Ticks between telling a pilot she is at the edge of the open water. */
	static final int EDGE_TOLD_EVERY = 60;
	/** How far round the block a bucket of water is thrown on puts fire out. */
	static final int DOUSE = 1;
	/** Ticks between checking who aboard stands in fire. */
	static final int SCORCH_EVERY = 10;
	/** Ticks between one sailor's blows to a helm: a sword's swing, not a click's. */
	static final int BLOW_EVERY = 10;
	/** Seconds a ship may be missing before she is counted lost: long enough for her chunk to come back. */
	static final int MISSING_FOR = 5;
	/** Water carved under a ship at her mooring, so her keel floats clear. */
	static final int DEPTH = 5;
	/** Room above her masts, kept clear when her place is levelled. */
	static final int HEADROOM = 2;

	private static final String KEY = BigBoats.MOD_ID + ".fleet.";
	private static final String[] NAMES = {"Scarlet Gull", "Blue Heron"};
	private static final DyeColor[] SAILS = {DyeColor.RED, DyeColor.BLUE};
	private static final Identifier FIRE_ARROW = Identifier.fromNamespaceAndPath("fire-arrows-justfatlard", "fire_arrow");

	/** One side's ship, as far as the game follows her. */
	static final class Side {
		final int team;
		UUID ship;
		int start;
		int helm;
		/** Offset from her helm, in her own frame, where a sailor is set down. */
		int standX, standZ;
		/** Her helm's height, where sailors stand; the water's surface is the block below. */
		int deckY;
		@Nullable MultiBlockShipEntity cached;
		int missing;
		int hull;
		final Fire fire = new Fire();
		int edgeToldAt = -EDGE_TOLD_EVERY;

		Side(int team) {
			this.team = team;
		}
	}

	/** What a run keeps between its seconds: rebuilt from its saved data after a restart. */
	static final class State {
		final GameRun run;
		final Side[] sides = new Side[SIDES];
		boolean over;
		final Set<UUID> owedADeck = new HashSet<>();
		final Map<UUID, Integer> lastBlow = new HashMap<>();
		int ticks;

		State(GameRun run) {
			this.run = run;
		}
	}

	private static final Map<String, State> STATES = new ConcurrentHashMap<>();
	private static boolean listening;

	public FleetBattle() {
		listen();
	}

	/** Once for the server's life, however many times the game is made: the strikes at sea, the blows to a helm. */
	private static synchronized void listen() {
		if (listening) return;
		listening = true;
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (State state : List.copyOf(STATES.values())) {
				try {
					everyTick(state);
				} catch (RuntimeException e) {
					LOGGER.warn("[{}] A fleet battle's tick failed", BigBoats.MOD_ID, e);
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> STATES.clear());
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			if (level.isClientSide() || !(player instanceof ServerPlayer sailor)) return InteractionResult.PASS;
			try {
				struckByHand(sailor, pos);
			} catch (RuntimeException e) {
				LOGGER.warn("[{}] A blow to a helm failed", BigBoats.MOD_ID, e);
			}
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (level.isClientSide() || !(player instanceof ServerPlayer sailor)) return InteractionResult.PASS;
			try {
				return thrownWater(sailor, hand);
			} catch (RuntimeException e) {
				LOGGER.warn("[{}] A bucket thrown on a fire failed", BigBoats.MOD_ID, e);
				return InteractionResult.PASS;
			}
		});
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String name() {
		return "Fleet battle";
	}

	@Override
	public String icon() {
		return BigBoats.MOD_ID + ":helm";
	}

	@Override
	public String about() {
		return "Each team has a ship. Sink the other one, or break her helm with arrows, TNT and boarding";
	}

	@Override
	public List<Setting> settings() {
		return List.of(SIZE, TNT);
	}

	// --- The run ---

	@Override
	public void begin(GameRun run) {
		State state = new State(run);
		STATES.put(run.id(), state);
		Hulls.Kind kind = "large".equals(run.choice(SIZE)) ? Hulls.Kind.LARGE : Hulls.Kind.SMALL;
		for (int team = 0; team < SIDES; team++) {
			Side side = launch(run, kind, team);
			if (side == null) {
				run.end("there was no room on the water for the " + teamName(team) + " ship");
				state.over = true;
				return;
			}
			state.sides[team] = side;
			save(run, side);
		}
		run.data().putBoolean(KEY + "begun", true);
	}

	@Override
	public void joined(GameRun run, ServerPlayer player) {
		State state = state(run);
		if (state == null) return;
		aboard(state, player);
		equip(run, player);
	}

	@Override
	public void left(GameRun run, ServerPlayer player) {
		State state = STATES.get(run.id());
		if (state == null) return;
		state.owedADeck.remove(player.getUUID());
		state.lastBlow.remove(player.getUUID());
	}

	@Override
	public void died(GameRun run, ServerPlayer victim, @Nullable ServerPlayer killer) {
		State state = state(run);
		if (state != null) state.owedADeck.add(victim.getUUID());
	}

	@Override
	public void tick(GameRun run) {
		State state = state(run);
		if (state == null || state.over) return;
		boolean[] down = new boolean[SIDES];
		String[] how = new String[SIDES];
		for (Side side : state.sides) {
			MultiBlockShipEntity ship = ship(run, side);
			if (ship == null) {
				if (++side.missing >= MISSING_FOR) {
					down[side.team] = true;
					how[side.team] = "the " + teamName(side.team) + " ship is gone";
				}
				continue;
			}
			side.missing = 0;
			side.hull = hull(run.level(), ship);
			if (side.helm <= 0) {
				down[side.team] = true;
				how[side.team] = "broke the " + teamName(side.team) + " helm";
			} else if (side.hull < side.start * SINKS_BELOW) {
				down[side.team] = true;
				how[side.team] = "sank the " + teamName(side.team) + " ship";
			}
		}
		if (down[0] && down[1]) {
			state.over = true;
			run.end("both ships went down together");
		} else if (down[0] || down[1]) {
			int lost = down[0] ? 0 : 1;
			state.over = true;
			run.winTeam(1 - lost, how[lost]);
		}
	}

	@Override
	public InteractionResult useBlock(GameRun run, ServerPlayer player, BlockPos pos, InteractionHand hand) {
		State state = state(run);
		if (state == null) return InteractionResult.PASS;
		for (Side side : state.sides) {
			MultiBlockShipEntity ship = ship(run, side);
			if (ship == null || !ship.isDocked() || !pos.equals(ship.getHelmBlockPos())) continue;
			if (side(run, player) == side.team) return InteractionResult.PASS;
			player.sendOverlayMessage(Component.literal("That is their helm: break it, you can't steer it"));
			return InteractionResult.FAIL;
		}
		return InteractionResult.PASS;
	}

	@Override
	public boolean protects(GameRun run, BlockPos pos, @Nullable ServerPlayer breaker) {
		State state = state(run);
		if (state == null) return false;
		for (Side side : state.sides) {
			MultiBlockShipEntity ship = ship(run, side);
			if (ship == null || !ship.isDocked()) continue;
			if (pos.equals(ship.getHelmBlockPos())) return true;
			if (breaker != null && side(run, breaker) == side.team && ship.getDockedBlockPositions().contains(pos)) return true;
		}
		return false;
	}

	@Override
	public @Nullable String status(GameRun run, ServerPlayer player) {
		State state = state(run);
		if (state == null) return null;
		int mine = side(run, player);
		if (mine < 0) return describe(state.sides[0]) + "; " + describe(state.sides[1]);
		Side ours = state.sides[mine], theirs = state.sides[1 - mine];
		return "Your helm " + Math.max(0, ours.helm) + "/" + HELM_STRENGTH + ", hull " + share(ours) + "%. Theirs "
			+ Math.max(0, theirs.helm) + "/" + HELM_STRENGTH + ", " + share(theirs) + "%";
	}

	@Override
	public boolean timeUp(GameRun run) {
		State state = state(run);
		if (state == null) return false;
		int ahead = ahead(state.sides[0], state.sides[1]);
		if (ahead < 0) return false;
		run.winTeam(ahead, "the less battered ship when time ran out");
		return true;
	}

	@Override
	public void end(GameRun run) {
		State state = STATES.remove(run.id());
		if (state == null) return;
		for (Side side : state.sides) {
			if (side == null) continue;
			MultiBlockShipEntity ship = ship(run, side);
			if (ship == null) continue;
			// Docked first, wherever she is, so every block she has is in the world to be cleared.
			ship.ejectPassengers();
			List<BlockPos> blocks = List.copyOf(ship.getDockedBlockPositions());
			ship.discard();
			for (BlockPos pos : blocks) {
				if (!run.level().hasChunkAt(pos)) continue;
				run.level().setBlock(pos, pos.getY() <= side.deckY - 1 ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(),
					Block.UPDATE_CLIENTS);
			}
		}
	}

	// --- Ships ---

	/**
	 * A ship for this team, at her end of the water: a place claimed on the ground, carved back to
	 * open water where levelling filled it, the hull laid and christened. Null if there was no room.
	 */
	private static @Nullable Side launch(GameRun run, Hulls.Kind kind, int team) {
		double angle = Math.PI * team + Math.PI / 4;
		double radius = run.width() * 0.32;
		Direction ahead = Math.cos(angle) > 0 ? Direction.WEST : Direction.EAST;
		int east = (int) Math.round(run.width() / 2.0 + Math.cos(angle) * radius);
		int south = (int) Math.round(run.width() / 2.0 + Math.sin(angle) * radius);
		int reach = kind.reach() + 2;
		BlockPos middle = run.place(BigBoats.MOD_ID + ":ship_" + team, east, south, reach, kind.height() + HEADROOM, false);
		if (middle == null) return null;
		ServerLevel level = run.level();

		// Levelling lays ground over the water to stand on; she wants the water back.
		int waterY = middle.getY() - 1;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = middle.getX() - reach; x <= middle.getX() + reach; x++) {
			for (int z = middle.getZ() - reach; z <= middle.getZ() + reach; z++) {
				for (int y = waterY - DEPTH + 1; y <= waterY; y++) level.setBlock(pos.set(x, y, z), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}

		BlockPos helm = middle.relative(ahead, -kind.middle());
		for (Map.Entry<BlockPos, BlockState> block : Hulls.draw(kind, ahead, SAILS[team]).entrySet()) {
			level.setBlock(helm.offset(block.getKey()), block.getValue(), Block.UPDATE_ALL);
		}
		if (level.getBlockEntity(helm) instanceof HelmBlockEntity entity) entity.setTonnage(kind.tonnage());

		String name = NAMES[team];
		Christening.Outcome outcome = Christening.launch(level, helm, ship -> ship.setShipName(name));
		if (!(outcome instanceof Christening.Launched launched)) {
			LOGGER.warn("[{}] The {} ship of a fleet battle would not launch: {}", BigBoats.MOD_ID, teamName(team),
				((Christening.Refused) outcome).reason());
			return null;
		}
		Side side = new Side(team);
		side.ship = launched.ship().getUUID();
		side.cached = launched.ship();
		side.cached.keepTo(waters(run, side.cached));
		side.start = launched.hull().blockCount();
		side.hull = side.start;
		side.helm = HELM_STRENGTH;
		side.standX = ahead.getStepX() * kind.standAhead();
		side.standZ = ahead.getStepZ() * kind.standAhead();
		side.deckY = helm.getY();
		return side;
	}

	private static void save(GameRun run, Side side) {
		String key = KEY + side.team + ".";
		run.data().putString(key + "ship", side.ship.toString());
		run.data().putInt(key + "start", side.start);
		run.data().putInt(key + "helm", side.helm);
		run.data().putInt(key + "standX", side.standX);
		run.data().putInt(key + "standZ", side.standZ);
		run.data().putInt(key + "deck", side.deckY);
	}

	/** The run's state, read back from its saved data the first time it is asked for after a restart. */
	private static @Nullable State state(GameRun run) {
		State known = STATES.get(run.id());
		if (known != null) return known;
		if (!run.data().getBooleanOr(KEY + "begun", false)) return null;
		State state = new State(run);
		for (int team = 0; team < SIDES; team++) {
			String key = KEY + team + ".";
			Side side = new Side(team);
			try {
				side.ship = UUID.fromString(run.data().getStringOr(key + "ship", ""));
			} catch (IllegalArgumentException e) {
				return null;
			}
			side.start = Math.max(1, run.data().getIntOr(key + "start", 1));
			side.hull = side.start;
			side.helm = run.data().getIntOr(key + "helm", HELM_STRENGTH);
			side.standX = run.data().getIntOr(key + "standX", 0);
			side.standZ = run.data().getIntOr(key + "standZ", 0);
			side.deckY = run.data().getIntOr(key + "deck", run.center().getY());
			state.sides[team] = side;
		}
		STATES.put(run.id(), state);
		return state;
	}

	private static @Nullable MultiBlockShipEntity ship(GameRun run, Side side) {
		if (side.cached != null && !side.cached.isRemoved()) return side.cached;
		side.cached = run.level().getEntity(side.ship) instanceof MultiBlockShipEntity ship && !ship.isRemoved() ? ship : null;
		if (side.cached != null) side.cached.keepTo(waters(run, side.cached));
		return side.cached;
	}

	/** How far the farthest of her blocks lies past the arena's edge, {@link #ROOM} in from it; 0 or less, inside. */
	static ToDoubleFunction<ShipPose> waters(GameRun run, MultiBlockShipEntity ship) {
		BlockPos corner = run.at(0, 0, 0);
		double minX = corner.getX() + ROOM, minZ = corner.getZ() + ROOM;
		double maxX = corner.getX() + run.width() - ROOM, maxZ = corner.getZ() + run.width() - ROOM;
		return pose -> {
			double past = Double.NEGATIVE_INFINITY;
			for (ShipBlock block : ship.getBlocks()) {
				Vec3 at = pose.toWorldPoint(new Vec3(block.relativePos().x() + 0.5, 0, block.relativePos().z() + 0.5));
				past = Math.max(past, Math.max(Math.max(minX - at.x, at.x - maxX), Math.max(minZ - at.z, at.z - maxZ)));
			}
			return past;
		};
	}

	/** How many blocks she has: at sea what she carries, in port what still stands where she put it. */
	static int hull(ServerLevel level, MultiBlockShipEntity ship) {
		if (!ship.isDocked()) return ship.getBlockCount();
		int standing = 0;
		for (BlockPos pos : ship.getDockedBlockPositions()) {
			if (level.hasChunkAt(pos) && ShipBlockUtils.isShipEligible(level.getBlockState(pos))) standing++;
		}
		return standing;
	}

	private static int side(GameRun run, ServerPlayer player) {
		int team = run.team(player);
		return team < 0 ? -1 : team % SIDES;
	}

	private static String teamName(int team) {
		return team == 0 ? "red" : "blue";
	}

	private static int share(Side side) {
		return (int) Math.round(100.0 * Math.min(side.hull, side.start) / Math.max(1, side.start));
	}

	private static String describe(Side side) {
		return (side.team == 0 ? "Red" : "Blue") + " helm " + Math.max(0, side.helm) + "/" + HELM_STRENGTH + ", hull " + share(side) + "%";
	}

	/**
	 * The side whose ship has come through better, half for her helm and half for her hull, or -1
	 * when there is nothing between them.
	 */
	static int ahead(Side first, Side second) {
		double a = battered(first), b = battered(second);
		if (Math.abs(a - b) < 0.005) return -1;
		return a < b ? first.team : second.team;
	}

	private static double battered(Side side) {
		double helm = (HELM_STRENGTH - Math.max(0, side.helm)) / (double) HELM_STRENGTH;
		double hull = 1 - Math.min(side.hull, side.start) / (double) Math.max(1, side.start);
		return (helm + hull) / 2;
	}

	// --- Sailors ---

	/** Set down on their own ship's deck, wherever she is. */
	private static void aboard(State state, ServerPlayer player) {
		int mine = side(state.run, player);
		Side side = state.sides[Math.max(0, mine)];
		MultiBlockShipEntity ship = ship(state.run, side);
		if (ship == null) return;
		sweepRaft(state, player);
		Vec3 deck = ship.pose().toWorldPoint(new Vec3(side.standX + 0.5, 0, side.standZ + 0.5));
		float yaw = (float) Math.toDegrees(Math.atan2(-side.standX, side.standZ)) + (float) Math.toDegrees(ship.getYawRadians());
		player.teleportTo(state.run.level(), deck.x, deck.y, deck.z, Set.of(), yaw, 0F, true);
	}

	/**
	 * The raft the arena puts a sailor on where there was nowhere to stand, gone from the water
	 * once they are aboard: left there, it is a little island any ship runs aground on.
	 */
	private static void sweepRaft(State state, ServerPlayer player) {
		ServerLevel level = state.run.level();
		if (player.level() != level) return;
		BlockPos under = player.blockPosition().below();
		Side any = state.sides[0];
		if (under.getY() != any.deckY - 1 || !level.hasChunkAt(under)) return;
		List<BlockPos> raft = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				BlockPos plank = under.offset(dx, 0, dz);
				if (!level.hasChunkAt(plank) || !level.getBlockState(plank).is(Blocks.OAK_PLANKS)) return;
				raft.add(plank);
			}
		}
		for (Side side : state.sides) {
			MultiBlockShipEntity ship = ship(state.run, side);
			if (ship != null && ship.isDocked() && raft.stream().anyMatch(ship.getDockedBlockPositions()::contains)) return;
		}
		for (BlockPos plank : raft) level.setBlock(plank, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
	}

	/**
	 * What the game hands out beside the preset's kit: a bucket of water for fires aboard, TNT where
	 * it is allowed, and fire arrows where Fire Arrows is installed.
	 */
	private static void equip(GameRun run, ServerPlayer player) {
		player.getInventory().add(new ItemStack(Items.WATER_BUCKET));
		if (run.toggle(TNT)) {
			player.getInventory().add(new ItemStack(Items.TNT, 4));
			player.getInventory().add(new ItemStack(Items.FLINT_AND_STEEL));
		}
		Item fire = BuiltInRegistries.ITEM.getOptional(FIRE_ARROW).orElse(null);
		if (fire != null) player.getInventory().add(new ItemStack(fire, 8));
	}

	// --- Strikes ---

	private static void everyTick(State state) {
		if (state.over) return;
		state.ticks++;
		GameRun run = state.run;
		ServerLevel level = run.level();
		if (!state.owedADeck.isEmpty()) {
			for (ServerPlayer player : run.players()) {
				if (!state.owedADeck.contains(player.getUUID()) || player.isDeadOrDying() || player.level() != level) continue;
				state.owedADeck.remove(player.getUUID());
				aboard(state, player);
				equip(run, player);
			}
		}
		for (Side side : state.sides) {
			MultiBlockShipEntity ship = ship(run, side);
			if (ship == null) continue;
			Strikes.Hull hull = Strikes.of(ship);
			var around = ship.getBoundingBox().inflate(hull.reach() + 4);
			// Not in its first tick: until it has ticked once, where it was is not yet where it started.
			for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, around, arrow -> arrow.isAlive()
					&& arrow.tickCount > 0 && !arrow.oldPosition().equals(arrow.position()))) {
				if (friendly(run, arrow.getOwner(), side)) continue;
				struckByArrow(state, side, ship, hull, arrow);
			}
			for (PrimedTnt tnt : level.getEntitiesOfClass(PrimedTnt.class, around, tnt -> tnt.isAlive() && tnt.getFuse() <= 1)) {
				blast(state, side, ship, hull, tnt.position());
			}
			if (ship.isRemoved()) continue;
			hull = Strikes.of(ship);
			Fire.Burnt burnt = side.fire.tick(level, ship, hull, state.ticks);
			if (burnt.scorched() > 0) weaken(state, side, ship, burnt.scorched());
			take(state, side, ship, burnt.gone());
			if (!ship.isDocked()) {
				scorchDeck(state, side, ship);
				atTheEdge(state, side, ship);
			}
		}
	}

	/** Whoever stands on a burning block of hers at sea catches, as they would on fire in port. */
	private static void scorchDeck(State state, Side side, MultiBlockShipEntity ship) {
		if (side.fire.alight() == 0 || state.ticks % SCORCH_EVERY != 0) return;
		var around = ship.getBoundingBox().inflate(Strikes.of(ship).reach() + 2);
		for (ServerPlayer player : state.run.players()) {
			if (player.level() != state.run.level() || !player.getBoundingBox().intersects(around)) continue;
			Vec3 feet = ship.pose().toLocalPoint(player.position().subtract(0, 0.2, 0));
			var under = new RelativeBlockPos(Mth.floor(feet.x), Mth.floor(feet.y), Mth.floor(feet.z));
			if (side.fire.isAlight(under)) player.igniteForSeconds(3);
		}
	}

	/** Her pilot told, now and then, that the open water ends here: she stops at the edge as she would on a shore. */
	private static void atTheEdge(State state, Side side, MultiBlockShipEntity ship) {
		if (state.ticks - side.edgeToldAt < EDGE_TOLD_EVERY) return;
		if (!(ship.getControllingPassenger() instanceof ServerPlayer pilot)) return;
		if (waters(state.run, ship).applyAsDouble(ship.pose()) < -0.5) return;
		side.edgeToldAt = state.ticks;
		pilot.sendOverlayMessage(Component.literal("The open water ends here: bring her about"));
	}

	private static boolean friendly(GameRun run, @Nullable Entity owner, Side side) {
		return owner instanceof ServerPlayer player && side(run, player) == side.team;
	}

	private static void struckByArrow(State state, Side side, MultiBlockShipEntity ship, Strikes.Hull hull, AbstractArrow arrow) {
		Vec3 from = arrow.oldPosition();
		Vec3 to = arrow.position();
		Vec3 heading = to.subtract(from);
		// On past where it stopped, half a block: an arrow stuck in a block rests just outside it.
		Vec3 past = heading.lengthSqr() > 1.0E-6 ? to.add(heading.normalize().scale(0.5)) : to;
		int index = hull.firstStruck(ship.pose(), from, past);
		if (index < 0) return;
		boolean burning = arrow.isOnFire();
		if (index == hull.helm()) {
			arrow.discard();
			weaken(state, side, ship, burning ? BURNING_HIT : 1);
			return;
		}
		if (burning) {
			arrow.discard();
			burn(state, side, ship, index);
		} else if (!ship.isDocked()) {
			// The hull at sea stops it as a plank would in port.
			arrow.discard();
		}
	}

	/** A burning arrow's block, if it burns, set alight: at sea by {@link Fire}, in port by the game's own fire. */
	private static void burn(State state, Side side, MultiBlockShipEntity ship, int index) {
		ShipBlock block = ship.getBlocks().get(index);
		if (!block.blockState().ignitedByLava()) return;
		ServerLevel level = state.run.level();
		boolean caught = ship.isDocked()
			? Fire.setAlight(level, Strikes.dockedAt(ship, block))
			: side.fire.light(block, level.getRandom());
		if (!caught) return;
		Vec3 at = ship.pose().toWorldPoint(new Vec3(block.relativePos().x() + 0.5, block.relativePos().y() + 0.5, block.relativePos().z() + 0.5));
		level.sendParticles(ParticleTypes.FLAME, at.x, at.y, at.z, 12, 0.3, 0.3, 0.3, 0.02);
		level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.8F, 1.0F);
	}

	/** A bucket of water thrown on a fire aboard a ship at sea, where there is no fire in the world for it to land on. */
	private static InteractionResult thrownWater(ServerPlayer player, InteractionHand hand) {
		ItemStack held = player.getItemInHand(hand);
		if (!held.is(Items.WATER_BUCKET)) return InteractionResult.PASS;
		for (State state : STATES.values()) {
			if (state.over || player.level() != state.run.level() || !state.run.players().contains(player)) continue;
			Vec3 eye = player.getEyePosition();
			Vec3 reach = eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
			for (Side side : state.sides) {
				MultiBlockShipEntity ship = ship(state.run, side);
				if (ship == null || ship.isDocked() || side.fire.alight() == 0) continue;
				Strikes.Hull hull = Strikes.of(ship);
				int index = hull.firstStruck(ship.pose(), eye, reach);
				if (index < 0) continue;
				var struck = hull.blocks().get(index).relativePos();
				if (side.fire.douse(struck, DOUSE) == 0) continue;
				Vec3 at = ship.pose().toWorldPoint(new Vec3(struck.x() + 0.5, struck.y() + 0.5, struck.z() + 0.5));
				ServerLevel level = state.run.level();
				level.sendParticles(ParticleTypes.SPLASH, at.x, at.y + 0.5, at.z, 20, 0.6, 0.3, 0.6, 0.1);
				level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 1.0F);
				if (!player.hasInfiniteMaterials()) player.setItemInHand(hand, new ItemStack(Items.BUCKET));
				return InteractionResult.SUCCESS;
			}
		}
		return InteractionResult.PASS;
	}

	/** TNT about to go off beside her: at sea it takes her blocks itself; in port the blast does, but never the helm. */
	private static void blast(State state, Side side, MultiBlockShipEntity ship, Strikes.Hull hull, Vec3 at) {
		int hit = blastHit(hull.distanceToHelm(ship.pose(), at));
		if (hit > 0) weaken(state, side, ship, hit);
		if (ship.isDocked()) return;
		take(state, side, ship, hull.within(ship.pose(), at, BLAST_HULL));
	}

	/** What a blast this far from a helm's middle takes from it: all of it point blank, falling away to nothing at {@link #BLAST_HELM}. */
	static int blastHit(double distance) {
		if (distance >= BLAST_HELM) return 0;
		if (distance <= BLAST_POINT_BLANK) return HELM_STRENGTH;
		double near = (BLAST_HELM - distance) / (BLAST_HELM - BLAST_POINT_BLANK);
		return Math.max(1, (int) Math.ceil(HELM_STRENGTH * near * near));
	}

	/** These blocks of hers gone: at sea from what she carries, in port from where they stand. */
	private static void take(State state, Side side, MultiBlockShipEntity ship, List<Integer> indices) {
		if (indices.isEmpty()) return;
		if (ship.isDocked()) {
			ServerLevel level = state.run.level();
			List<BlockPos> docked = ship.getDockedBlockPositions();
			var blocks = ship.getBlocks();
			for (int index : indices) {
				if (blocks.get(index).isHelm()) continue;
				BlockPos pos = Strikes.dockedAt(ship, blocks.get(index));
				if (!docked.contains(pos) || !level.hasChunkAt(pos)) continue;
				level.setBlock(pos, pos.getY() <= side.deckY - 1 ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
		} else {
			List<Integer> descending = new ArrayList<>(indices);
			descending.sort((a, b) -> Integer.compare(b, a));
			for (int index : descending) ship.removeShipBlock(index);
		}
		side.hull = hull(state.run.level(), ship);
	}

	/** Her helm takes a hit: it shudders, and at no strength left it breaks. */
	private static void weaken(State state, Side side, MultiBlockShipEntity ship, int hit) {
		if (side.helm <= 0) return;
		side.helm = Math.max(0, side.helm - hit);
		state.run.data().putInt(KEY + side.team + ".helm", side.helm);
		ServerLevel level = state.run.level();
		Vec3 at = ship.pose().toWorldPoint(new Vec3(0.5, 0.5, 0.5));
		level.playSound(null, at.x, at.y, at.z, side.helm > 0 ? SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR : SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
			SoundSource.BLOCKS, 0.7F, 1.2F);
		level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 8, 0.3, 0.3, 0.3, 0.1);
		if (side.helm == 0) state.run.tell("The " + teamName(side.team) + " helm is broken");
	}

	/** A sailor hacking at the other side's helm in port, a blow a swing. */
	private static void struckByHand(ServerPlayer player, BlockPos pos) {
		for (State state : STATES.values()) {
			if (state.over || player.level() != state.run.level() || !state.run.players().contains(player)) continue;
			for (Side side : state.sides) {
				MultiBlockShipEntity ship = ship(state.run, side);
				if (ship == null || !ship.isDocked() || !pos.equals(ship.getHelmBlockPos())) continue;
				if (side(state.run, player) == side.team) return;
				Integer last = state.lastBlow.get(player.getUUID());
				if (last != null && state.ticks - last < BLOW_EVERY) return;
				state.lastBlow.put(player.getUUID(), state.ticks);
				weaken(state, side, ship, 1);
				return;
			}
		}
	}

	/** One side's helm strength and hull, as the game counts them: for the tests. */
	public static int[] count(GameRun run, int team) {
		State state = state(run);
		if (state == null) return new int[] {0, 0, 0};
		Side side = state.sides[team];
		return new int[] {side.helm, side.hull, side.start};
	}

	/** Whether a sailor who died is still waiting to be set back aboard: for the tests. */
	static boolean owes(GameRun run, ServerPlayer player) {
		State state = STATES.get(run.id());
		return state != null && state.owedADeck.contains(player.getUUID());
	}

	/** How many of one side's blocks are alight at sea: for the tests. */
	static int alight(GameRun run, int team) {
		State state = state(run);
		return state == null ? 0 : state.sides[team].fire.alight();
	}

	/** One side's ship: for the tests. */
	public static @Nullable MultiBlockShipEntity shipOf(GameRun run, int team) {
		State state = state(run);
		return state == null ? null : ship(run, state.sides[team]);
	}
}
