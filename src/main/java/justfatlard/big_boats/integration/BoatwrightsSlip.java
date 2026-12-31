package justfatlard.big_boats.integration;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlock;
import justfatlard.big_boats.ship.Christening;
import justfatlard.big_boats.util.Land;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The boatwright's slip, for Village Builder's villages by the water: a jetty run out from the shore
 * on log piles, with the boatwright's workbench and a stack of timber at its landward end, a chest of
 * the yard's stores, and a little sailing boat moored alongside, a real ship that whoever takes her
 * helm first sails away and owns.
 *
 * <p>Sited the way minedew-fishing's pier is, through Village Builder's {@code SiteFinder}: a village
 * is offered a slip only while a shore with open water running out from it is within reach, deep
 * enough under the boat that her keel floats clear of the bed, and the slip goes exactly there, with
 * no ground levelled. One per village (a limit group of one).
 *
 * <p>The boat is drawn into the plan as blocks, the way a player builds a hull, and launched on the
 * tick after Village Builder has set them down, by the same {@link Christening} a bottle uses. Not
 * from the provider itself: the provider only describes the building, and the blocks are placed
 * after it returns. Not from Village Builder's construction listener either: that is cleared with
 * every world, and fires only for buildings finished at dawn, not for one placed any other way.
 *
 * <p>Reached by reflection and proxies, as minedew-fishing reaches it: nothing here names a Village
 * Builder type, so Big Boats builds and runs without it.
 */
public final class BoatwrightsSlip {
	private BoatwrightsSlip() {}

	private static final Logger LOGGER = LoggerFactory.getLogger(BigBoats.MOD_ID);

	public static final Identifier ID = Identifier.fromNamespaceAndPath(BigBoats.MOD_ID, "boatwrights_slip");

	/** Every slip counts against this, so a village has one. */
	public static final String LIMIT_GROUP = BigBoats.MOD_ID + ":boatwrights_slip";

	/** The yard's stores in the chest at the landward end. */
	public static final Identifier STORES = Identifier.fromNamespaceAndPath(BigBoats.MOD_ID, "chests/boatwrights_slip");

	/** How far from the village's middle a shore is looked for, as for the pier. */
	static final int SEARCH_RADIUS = 40;

	/** Jetty cells out over the water, past the one on the shore. */
	static final int LENGTH = 7;

	/**
	 * Across the slip, from the shore cell's column: the jetty is -2..0, a channel of open water at 1,
	 * the boat at 2..4, and open water at 5 beside her, so nothing she lies against comes away with
	 * her or holds her fast.
	 */
	static final int JETTY_FROM = -2, CHANNEL = 1, BOAT_FROM = 2, BOAT_TO = 4, CLEAR_TO = 5;

	/** Along the slip: the boat from stern to bow, with water ahead of the bow to the end of the scan. */
	static final int STERN = 2, BOW = 6, CLEAR_AHEAD = 8;

	/** Water under her keel: her floor is the surface, so one more of water keeps her off the bed. */
	static final int MIN_DEPTH = 2;

	/** The deepest a pile is driven: below that the jetty stands on the piles it has. */
	static final int MAX_PILE = 16;

	/** Above the water: the boat's mast and sail reach four up, and one more is kept clear over them. */
	static final int HEADROOM = 5;

	/** The slip's footprint as Village Builder records it: the longer side both ways. */
	static final int CLEARANCE = LENGTH + 1;

	/**
	 * Slips found and not yet built, by origin: the finder works the whole layout out, and the
	 * provider that builds it is handed only the origin. Emptied when the server stops, since a
	 * position means nothing in the next world, and whenever it grows past a few dozen, since a
	 * village asks its finder more often than it builds.
	 */
	private static final Map<BlockPos, Slip> FOUND = new ConcurrentHashMap<>();

	/** Helms drawn into a plan, to be launched once their hull is standing. Server thread only. */
	private static final List<Launch> LAUNCHES = new ArrayList<>();

	private record Launch(ServerLevel level, BlockPos helm) {}

	/**
	 * Where a slip goes: the shore cell it starts from, the way it runs out, the side the boat lies
	 * on, the deck's height and the water's surface. {@code origin} is the plan's minimum corner.
	 */
	public record Slip(BlockPos shore, Direction out, Direction across, int deckY, int waterY,
			BlockPos origin, Vec3i size) {
		/** A cell of the slip, {@code step} out from the shore and {@code side} across, at height y. */
		BlockPos at(int step, int side, int y) {
			return shore.relative(out, step).relative(across, side).atY(y);
		}

		/** Where the boat's helm stands. */
		public BlockPos helm() {
			return at(STERN + 1, BOAT_FROM + 1, waterY + 1);
		}
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			FOUND.clear();
			LAUNCHES.clear();
		});
		if (!FabricLoader.getInstance().isModLoaded("village-builder")) return;

		ServerTickEvents.END_SERVER_TICK.register(server -> launchMoored());
		try {
			Class<?> api = Class.forName("justfatlard.village_builder.api.VillageBuilderAPI");
			Class<?> needs = Class.forName("justfatlard.village_builder.village.VillageNeedsAnalyzer$VillageNeed");
			@SuppressWarnings({"unchecked", "rawtypes"})
			Object utility = Enum.valueOf((Class) needs, "UTILITY");
			@SuppressWarnings({"unchecked", "rawtypes"})
			Object prosperity = Enum.valueOf((Class) needs, "PROSPERITY");
			Constructor<?> requirement = Class.forName(
				"justfatlard.village_builder.building.StructureType$MaterialRequirement")
				.getDeclaredConstructor(Item.class, int.class);
			Class<?> planClass = Class.forName("justfatlard.village_builder.api.BuildPlan");
			Constructor<?> plan = planClass.getDeclaredConstructor(Vec3i.class, Map.class, List.class);
			Constructor<?> chest = Class.forName("justfatlard.village_builder.api.BuildPlan$Chest")
				.getDeclaredConstructor(BlockPos.class, Direction.class, Identifier.class);
			Class<?> providerInterface = Class.forName("justfatlard.village_builder.api.BuildPlanProvider");
			Class<?> finderInterface = Class.forName("justfatlard.village_builder.api.SiteFinder");
			Method registerSited = api.getMethod("registerProceduralPersistent",
				Identifier.class, String.class, Set.class, List.class, Set.class, int.class,
				String.class, int.class, providerInterface, finderInterface);

			Object provider = proxy(providerInterface, "generate", args -> {
				ServerLevel level = (ServerLevel) args[0];
				Slip slip = FOUND.remove((BlockPos) args[1]);
				if (slip == null) return null;
				Plan drawn = draw(level, slip, (String) args[3]);
				// Launched at the end of this tick or the next, once Village Builder has set her down;
				// if it never does, there is no helm there to launch and nothing happens.
				LAUNCHES.add(new Launch(level, slip.helm()));
				List<Object> chests = new ArrayList<>();
				chests.add(chest.newInstance(drawn.chest(), drawn.chestFacing(), STORES));
				return plan.newInstance(slip.size(), drawn.blocks(), chests);
			});
			Object finder = proxy(finderInterface, "findSite", args -> {
				Slip slip = find((ServerLevel) args[0], (BlockPos) args[1]);
				if (slip == null) return null;
				if (FOUND.size() > 64) FOUND.clear();
				FOUND.put(slip.origin(), slip);
				return slip.origin();
			});

			List<Object> requirements = new ArrayList<>();
			for (Map.Entry<Item, Integer> each : MATERIALS.entrySet()) {
				requirements.add(requirement.newInstance(each.getKey(), each.getValue()));
			}
			registerSited.invoke(null, ID, "Boatwright's Slip", Set.of(utility, prosperity), requirements, Set.of(),
				CLEARANCE, LIMIT_GROUP, 1, provider, finder);
			LOGGER.info("[{}] Registered the boatwright's slip with Village Builder", BigBoats.MOD_ID);
		} catch (ReflectiveOperationException | LinkageError e) {
			LOGGER.warn("[{}] Village Builder is installed but has no way to build on a shore (too old?); "
				+ "villages will not build boatwright's slips ({})", BigBoats.MOD_ID, e.toString());
		}
	}

	/**
	 * What the builders gather: the jetty, the boat and the workbench as oak planks, the piles,
	 * posts and timber as oak logs, the lanterns and the helm's iron, and the sail's wool. Village
	 * Builder asks one list of every biome; the slip itself is built in the village's own wood.
	 */
	static final Map<Item, Integer> MATERIALS = Map.of(
		Items.OAK_PLANKS, 64,
		Items.OAK_LOG, 32,
		Items.IRON_INGOT, 3,
		Items.WOOL.pick(net.minecraft.world.item.DyeColor.WHITE), 4);

	/** Launches every boat drawn since the last tick whose hull is standing. Never throws. */
	private static void launchMoored() {
		if (LAUNCHES.isEmpty()) return;
		List<Launch> due = List.copyOf(LAUNCHES);
		LAUNCHES.clear();
		for (Launch launch : due) {
			try {
				if (!Land.here(launch.level(), launch.helm())
						|| !(launch.level().getBlockState(launch.helm()).getBlock() instanceof HelmBlock)) {
					continue;
				}
				Christening.Outcome outcome = Christening.launch(launch.level(), launch.helm(),
					ship -> ship.setForTheTaking(true));
				if (outcome instanceof Christening.Refused refused) {
					LOGGER.warn("[{}] The boat at the boatwright's slip at {} would not launch: {}",
						BigBoats.MOD_ID, launch.helm(), refused.reason());
				}
			} catch (RuntimeException e) {
				LOGGER.warn("[{}] Launching the boat at the boatwright's slip at {} failed", BigBoats.MOD_ID, launch.helm(), e);
			}
		}
	}

	@FunctionalInterface
	private interface Body {
		Object apply(Object[] args) throws Exception;
	}

	private static Object proxy(Class<?> type, String method, Body body) {
		return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, called, args) ->
			switch (called.getName()) {
				case "equals" -> self == args[0];
				case "hashCode" -> System.identityHashCode(self);
				case "toString" -> "big-boats boatwright's slip " + method;
				default -> {
					if (!called.getName().equals(method)) {
						throw new UnsupportedOperationException("Village Builder's " + type.getSimpleName()
							+ " gained an unexpected method: " + called.getName());
					}
					try {
						yield body.apply(args);
					} catch (Exception e) {
						LOGGER.warn("[{}] Boatwright's slip {} failed: {}", BigBoats.MOD_ID, method, e.toString());
						yield null;
					}
				}
			});
	}

	// --- Where ----------------------------------------------------------------------------------

	/**
	 * The nearest shore to the village's middle that a slip can run out from: a dry cell with open
	 * water ahead of it, eight wide and {@link #CLEAR_AHEAD} long, its surface level with the land or
	 * a block under it, at least {@link #MIN_DEPTH} deep under the boat, with nothing standing on it.
	 * Reads only loaded chunks; null if there is no such shore.
	 */
	public static @Nullable Slip find(ServerLevel level, BlockPos center) {
		Slip best = null;
		long bestDistance = Long.MAX_VALUE;
		for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
			for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
				long distance = (long) dx * dx + (long) dz * dz;
				if (distance > (long) SEARCH_RADIUS * SEARCH_RADIUS || distance >= bestDistance) continue;
				int x = center.getX() + dx, z = center.getZ() + dz;
				int landY = landTop(level, x, z);
				if (landY == Integer.MIN_VALUE) continue;
				search:
				for (Direction out : Direction.Plane.HORIZONTAL) {
					for (Direction across : new Direction[]{out.getClockWise(), out.getCounterClockWise()}) {
						Slip slip = slipFrom(level, new BlockPos(x, landY, z), out, across);
						if (slip != null) {
							best = slip;
							bestDistance = distance;
							break search;
						}
					}
				}
			}
		}
		return best;
	}

	private static @Nullable Slip slipFrom(ServerLevel level, BlockPos shore, Direction out, Direction across) {
		int deckY = shore.getY();
		int waterY = Integer.MIN_VALUE;
		int lowest = deckY;
		for (int step = 1; step <= CLEAR_AHEAD; step++) {
			for (int side = JETTY_FROM; side <= CLEAR_TO; side++) {
				BlockPos column = shore.relative(out, step).relative(across, side);
				int surface = waterSurface(level, column.getX(), column.getZ());
				if (surface != deckY && surface != deckY - 1) return null;
				if (waterY == Integer.MIN_VALUE) waterY = surface;
				else if (surface != waterY) return null;
				// Open air over the water, and nothing built over it already.
				for (int up = 1; up <= HEADROOM; up++) {
					if (!level.getBlockState(column.atY(surface + up)).isAir()) return null;
				}
				int bed = bedBelow(level, column.atY(surface));
				boolean underBoat = step >= STERN && step <= BOW && side >= BOAT_FROM && side <= BOAT_TO;
				if (underBoat && surface - bed < MIN_DEPTH) return null;
				boolean pile = (side == JETTY_FROM || side == 0) && step <= LENGTH && (step % 3 == 1);
				if (pile) lowest = Math.min(lowest, Math.max(bed + 1, deckY - MAX_PILE));
			}
		}
		// Room on the shore for the workbench and the stores, where the jetty starts.
		for (int side = JETTY_FROM; side <= 0; side++) {
			BlockPos column = shore.relative(across, side);
			if (!Land.here(level, column)) return null;
			for (int up = 1; up <= 3; up++) {
				BlockState above = level.getBlockState(column.atY(deckY + up));
				if (!above.isAir() && !above.canBeReplaced()) return null;
			}
		}
		lowest = Math.min(lowest, waterY);
		int top = Math.max(deckY + 2, waterY + 4);

		int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (int step : new int[]{0, LENGTH}) {
			for (int side : new int[]{JETTY_FROM, BOAT_TO}) {
				BlockPos corner = shore.relative(out, step).relative(across, side);
				minX = Math.min(minX, corner.getX());
				minZ = Math.min(minZ, corner.getZ());
				maxX = Math.max(maxX, corner.getX());
				maxZ = Math.max(maxZ, corner.getZ());
			}
		}
		BlockPos origin = new BlockPos(minX, lowest, minZ);
		return new Slip(shore, out, across, deckY, waterY, origin,
			new Vec3i(maxX - minX + 1, top - lowest + 1, maxZ - minZ + 1));
	}

	/** The top of dry, solid ground here, or MIN_VALUE for water, an unloaded column, or no ground. */
	private static int landTop(ServerLevel level, int x, int z) {
		if (!Land.here(level, x, z)) return Integer.MIN_VALUE;
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
		BlockState top = level.getBlockState(new BlockPos(x, y, z));
		if (!top.getFluidState().isEmpty() || !top.isSolid()) return Integer.MIN_VALUE;
		return y;
	}

	/** The surface of open water here, or MIN_VALUE when the column's top is not water or not loaded. */
	private static int waterSurface(ServerLevel level, int x, int z) {
		if (!Land.here(level, x, z)) return Integer.MIN_VALUE;
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
		BlockState top = level.getBlockState(new BlockPos(x, y, z));
		if (!top.is(Blocks.WATER) || !top.getFluidState().is(FluidTags.WATER)) return Integer.MIN_VALUE;
		return y;
	}

	/** The first block below the surface that is not water: what a pile stands on. */
	private static int bedBelow(ServerLevel level, BlockPos surface) {
		BlockPos.MutableBlockPos at = surface.mutable();
		for (int depth = 0; depth <= MAX_PILE; depth++) {
			at.setY(surface.getY() - depth);
			if (!level.getBlockState(at).getFluidState().is(FluidTags.WATER)) return at.getY();
		}
		return surface.getY() - MAX_PILE - 1;
	}

	// --- What -----------------------------------------------------------------------------------

	record Plan(Map<BlockPos, BlockState> blocks, BlockPos chest, Direction chestFacing) {}

	private record Wood(Block planks, Block log, Block stripped, Block fence) {}

	private static Wood wood(String biome) {
		return switch (biome) {
			case "taiga", "snowy" -> new Wood(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_FENCE);
			case "savanna" -> new Wood(Blocks.ACACIA_PLANKS, Blocks.ACACIA_LOG, Blocks.STRIPPED_ACACIA_LOG, Blocks.ACACIA_FENCE);
			case "desert" -> new Wood(Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_LOG, Blocks.STRIPPED_JUNGLE_LOG, Blocks.JUNGLE_FENCE);
			default -> new Wood(Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG, Blocks.OAK_FENCE);
		};
	}

	/**
	 * The slip's blocks, relative to its origin.
	 *
	 * <p>The jetty, three wide, from the shore cell out, on piles every third cell down to the bed:
	 * a rail down its outer side with a lantern on the end post; the workbench, a stack of timber
	 * and the stores chest at the landward end; on the side the boat lies, two bollards with a rope
	 * strung between them and a lantern on the end post.
	 *
	 * <p>The boat across one cell of open water: a floor on the surface three wide and five long, a
	 * gunwale round it, her helm at the stern facing back to the shore so she sails out, and a mast
	 * with a square of sail. Thirty-six blocks, a third of what a plain helm holds, and nothing of
	 * her touching anything that is not her.
	 */
	static Plan draw(ServerLevel level, Slip slip, String biome) {
		Wood wood = wood(biome);
		Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
		Direction.Axis along = slip.out().getAxis();
		BlockState planks = wood.planks().defaultBlockState();
		BlockState upright = wood.log().defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
		BlockState timber = wood.stripped().defaultBlockState().setValue(RotatedPillarBlock.AXIS, along);
		BlockState rail = joined(wood.fence().defaultBlockState(), slip.out(), slip.out().getOpposite());
		BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);
		BlockState rope = joined(Blocks.TRIPWIRE.defaultBlockState(), slip.out(), slip.out().getOpposite());
		int deck = slip.deckY(), water = slip.waterY();

		// The jetty.
		for (int step = 0; step <= LENGTH; step++) {
			for (int side = JETTY_FROM; side <= 0; side++) {
				BlockPos cell = slip.at(step, side, deck);
				put(blocks, slip, cell, planks);
				boolean pile = (side == JETTY_FROM || side == 0) && step % 3 == 1;
				if (pile) {
					for (int y = deck - 1; y >= slip.origin().getY(); y--) {
						BlockState here = level.getBlockState(cell.atY(y));
						if (here.getFluidState().isEmpty() && !here.canBeReplaced()) break;
						put(blocks, slip, cell.atY(y), upright);
					}
				}
			}
		}
		// The outer side: the workbench on the shore, timber stacked by it, then the rail to the end.
		put(blocks, slip, slip.at(0, JETTY_FROM, deck + 1), Blocks.CRAFTING_TABLE.defaultBlockState());
		for (int step = 1; step <= 3; step++) put(blocks, slip, slip.at(step, JETTY_FROM, deck + 1), timber);
		put(blocks, slip, slip.at(2, JETTY_FROM, deck + 2), timber);
		put(blocks, slip, slip.at(4, JETTY_FROM, deck + 1), upright);
		for (int step = 5; step < LENGTH; step++) put(blocks, slip, slip.at(step, JETTY_FROM, deck + 1), rail);
		put(blocks, slip, slip.at(LENGTH, JETTY_FROM, deck + 1), upright);
		put(blocks, slip, slip.at(LENGTH, JETTY_FROM, deck + 2), lantern);
		// The boat's side: bollards fore and aft of her, the rope between, and the end post.
		put(blocks, slip, slip.at(STERN, 0, deck + 1), upright);
		for (int step = STERN + 1; step < BOW; step++) put(blocks, slip, slip.at(step, 0, deck + 1), rope);
		put(blocks, slip, slip.at(BOW, 0, deck + 1), upright);
		put(blocks, slip, slip.at(LENGTH, 0, deck + 1), upright);
		put(blocks, slip, slip.at(LENGTH, 0, deck + 2), lantern);
		// The stores, on the shore at the boat's side, opening onto the walkway.
		BlockPos chest = slip.at(0, 0, deck + 1);
		put(blocks, slip, chest, Blocks.AIR.defaultBlockState());

		// The boat.
		for (int step = STERN; step <= BOW; step++) {
			for (int side = BOAT_FROM; side <= BOAT_TO; side++) {
				put(blocks, slip, slip.at(step, side, water), planks);
				boolean gunwale = side != BOAT_FROM + 1 || step == STERN || step == BOW;
				if (gunwale) put(blocks, slip, slip.at(step, side, water + 1), planks);
			}
		}
		// The helm faces her pilot, who stands behind it: so facing the shore, she sails out.
		put(blocks, slip, slip.helm(), BigBoats.HELM_BLOCK.defaultBlockState()
			.setValue(HelmBlock.FACING, slip.out().getOpposite()));
		int mastStep = BOW - 1, mast = BOAT_FROM + 1;
		for (int up = 1; up <= 4; up++) {
			BlockState spar = up >= 3
				? joined(wood.fence().defaultBlockState(), slip.across(), slip.across().getOpposite())
				: wood.fence().defaultBlockState();
			put(blocks, slip, slip.at(mastStep, mast, water + up), spar);
		}
		BlockState sail = Blocks.WOOL.white().defaultBlockState();
		for (int up = 3; up <= 4; up++) {
			put(blocks, slip, slip.at(mastStep, BOAT_FROM, water + up), sail);
			put(blocks, slip, slip.at(mastStep, BOAT_TO, water + up), sail);
		}
		return new Plan(blocks, rel(slip, chest), slip.across().getOpposite());
	}

	/** A fence or a rope, drawn joined toward these two sides. */
	private static BlockState joined(BlockState state, Direction one, Direction other) {
		return state.trySetValue(PipeBlock.PROPERTY_BY_DIRECTION.get(one), true)
			.trySetValue(PipeBlock.PROPERTY_BY_DIRECTION.get(other), true);
	}

	private static void put(Map<BlockPos, BlockState> blocks, Slip slip, BlockPos world, BlockState state) {
		blocks.put(rel(slip, world), state);
	}

	private static BlockPos rel(Slip slip, BlockPos world) {
		return world.subtract(slip.origin());
	}
}
