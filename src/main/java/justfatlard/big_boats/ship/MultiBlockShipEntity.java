package justfatlard.big_boats.ship;

import com.mojang.serialization.Codec;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.detection.FloodFillDetector;
import justfatlard.big_boats.util.Land;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.big_boats.util.ShipBlockUtils;
import justfatlard.pandorical.api.PandoricalApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import justfatlard.big_boats.block.HelmBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.ChatFormatting;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToDoubleFunction;
import org.jspecify.annotations.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A multi-block ship entity that can be driven by players. Blocks are detected via
 * flood-fill from the helm.
 *
 * <h2>Dual coordinate system</h2>
 * <ul>
 *   <li><b>helmX/helmZ</b>: the world position of the helm block's corner. All ship
 *       blocks, collision, display, and lighting are positioned relative to this.</li>
 *   <li><b>Entity position (getX/getZ)</b>: orbits helmX/helmZ based on helm facing and
 *       current yaw; this is where the passenger sits. Computed each tick as
 *       {@code entityX = helmX + 0.5 + rotateXZ(helmSeatOffset, yawRadians).x}</li>
 * </ul>
 * Use helmX/helmZ for anything that positions ship elements. Use entity position only
 * for passenger placement and Minecraft's entity system.
 *
 * <p>Ships are plain server {@link Entity} instances registered with Pandorical's
 * {@code "invisible"} renderer ({@link BigBoats#onInitialize}), so the entity draws
 * nothing. {@link ShipStructure} renders the blocks, posed at {@link ShipPose#renderOrigin}
 * so they turn about the helm block's centre. Camera pull-back while piloting is pushed via
 * {@link PandoricalApi#camera()} on mount/dismount. Delegates receive a
 * {@link ShipPose} to transform ship-local coordinates to world coordinates.
 */
public class MultiBlockShipEntity extends Entity {
	private static final Logger LOGGER = LoggerFactory.getLogger(MultiBlockShipEntity.class);
	private static final Codec<List<ShipBlock>> BLOCKS_CODEC = ShipBlock.CODEC.listOf();
	private static final Codec<List<BlockPos>> BLOCK_POS_LIST_CODEC = BlockPos.CODEC.listOf();
	private static final Codec<List<UUID>> UUID_LIST_CODEC = UUIDUtil.CODEC.listOf();
	private static final String BLOCKS_KEY = "ship_blocks";

	/**
	 * Ship lifecycle states. Transitions:
	 * <pre>
	 *   DOCKED → UNDOCKING → SAILING   (player mounts, blocks removed from world)
	 *   SAILING → DOCKING → DOCKED     (player dismounts, blocks placed back)
	 * </pre>
	 *
	 * UNDOCKING and DOCKING are reentry guards, not durations. They exist because
	 * Minecraft's passenger system calls addPassenger/removePassenger during state
	 * transitions, which would re-trigger undock/dock without these locks.
	 * dock() and undock() use try-finally to guarantee the ship never gets stuck
	 * in a transient state.
	 */
	public enum ShipState {
		DOCKED, UNDOCKING, SAILING, DOCKING
	}

	// addAdditionalSaveData reads this from the chunk-saving thread while tick/rescan writes on the
	// server thread. Every assignment must be a fresh immutable list: blocks = List.copyOf(local).
	//
	// That freezes the list and the references in it, and nothing further. A ShipBlock's
	// CompoundTag is mutable and shared, so mutating a stored tag in place is a data race against
	// serialisation that no exception will ever report. Replace the ShipBlock instead; withPaint
	// and withBlockEntityData exist for exactly that.
	private volatile List<ShipBlock> blocks = List.of();
	// Which blocks she has and in what order; see blockLayout().
	private int blockLayout;
	private ShipStructure structure;

	private final ShipPhysics physics = new ShipPhysics();
	private final ShipCollision collision = new ShipCollision();
	/** Fire aboard her at sea; in port the game's own. Server only, and not saved. */
	private final justfatlard.big_boats.ship.sea.Fire fire = new justfatlard.big_boats.ship.sea.Fire();
	private final ShipLighting lighting = new ShipLighting();

	private final ShipChildEntities children = new ShipChildEntities();

	private final ShipDocking docking = new ShipDocking();
	/** Her blocks' stretch of the world while she sails, so they work at sea; null in port. */
	private justfatlard.big_boats.ship.sea.Hold hold;
	private final ShipSeats seats = new ShipSeats();
	private final ShipRiders riders = new ShipRiders();

	/**
	 * Largest this ship may grow, from its helm's Tonnage rating.
	 *
	 * <p>Defaults to the absolute ceiling rather than to a plain helm's rating, because a ship
	 * saved before helms had ratings has nothing to say about its own - and reading "no rating" as
	 * "a hundred blocks" would have the next rescan quietly leave most of an existing ship behind.
	 * A ship already afloat keeps whatever size it was built at.
	 */
	private volatile int capacity = ShipConfig.MAX_BLOCKS;

	/** Her helm's Ram level: how much terrain she ploughs through. Read off the helm as she casts off. */
	private volatile int ram;

	/** Whether her helm is Windborne, so her pilot can climb and dive. Read off the helm as she casts off. */
	private volatile boolean windborne;

	/** The block her helm stood in when the dry hold was last measured; it is measured again when she leaves it. */
	private int dryMeasuredAtY = Integer.MIN_VALUE;

	/**
	 * The height this ship keeps, set at christening and moved only by the pilot of a Windborne
	 * helm; never tracked to anything.
	 *
	 * <p>The NBT key is {@code target_y}, which does not match the field name; it is what existing
	 * saves are written with and renaming it would strand every ship already afloat.
	 *
	 * <p>Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	 */
	private volatile double heldY;

	// The direction the helm faces (where the wheel is visible from).
	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile Direction helmFacing = Direction.NORTH;

	/**
	 * Whether this undock has taken the hull out of the world yet.
	 *
	 * <p>The one fact undock's recovery turns on: before it, the blocks are still standing and the
	 * ship must abort; after it, they exist only in {@link #blocks} and must be put back.
	 */
	private boolean blocksLeftWorld = false;

	/**
	 * Entities from a previous session that still need discarding, and how long we have
	 * been asking. Empty on all but the first seconds after a load.
	 */
	private List<UUID> pendingOrphans = List.of();
	private int orphanSweepTicks = 0;

	/** The pilot whose dismount is docking the ship, while it docks; see {@link ShipRiders#settle}. */
	private Entity steppingOff;

	// Ship rotation in radians (converted to/from degrees only at serialization boundaries).
	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile float yawRadians = 0;

	// See class javadoc for the dual coordinate system explanation.
	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile double helmX, helmZ;

	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile ShipState state = ShipState.DOCKED;


	private int lastRescanRejectedBlocks = 0;
	/** Blocks it found touching her and left ashore, held there by glue that is not her pilot's. */
	private int lastRescanGluedBlocks = 0;

	// Hull world positions for ship-to-ship collision, read by other ships'
	// gatherNearbyShipHullPositions; kept for as long as the pose and the blocks they came from.
	private LongSet cachedHullPositions = LongSets.EMPTY_SET;
	private ShipPose cachedHullPose;
	private int cachedHullLayout = -1;

	private double hullReach;
	private int hullReachLayout = -1;

	private int ticksSinceHelmCheck = 0;

	private int ticksSinceSeatScan = 0;

	// Set by a named christening bottle.
	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile String shipName = null;

	/**
	 * Who may sail this ship, or null for anybody.
	 *
	 * <p>Null on every ship built before locks existed and on every ship since that nobody has
	 * locked, so the default is exactly the behaviour that was here before: a helm is a helm and
	 * whoever reaches it sails. Locking is a thing the owner does, not a thing christening does.
	 */
	private ShipLock lock = null;

	/**
	 * Hers who takes the helm first: a ship built by somebody other than a player, a village's
	 * boatwright say, belongs to nobody until then, and a ship nobody owns can never be locked.
	 * Spent the moment she is taken.
	 */
	private boolean forTheTaking = false;

	/** How far a pose of hers lies past the waters she is kept to, or null for anywhere. Never saved. */
	private @Nullable ToDoubleFunction<ShipPose> waters = null;

	/** Who steers for the mob at her helm, or null with a player there or nobody. Never saved: a voyage ends with the server. */
	private justfatlard.big_boats.helm.@Nullable Pilot pilot;

	/** Where {@link #moor} would have her lie, for the dock it begins; null to dock where she is. */
	private @Nullable ShipPose mooring;

	/**
	 * From being read out of a save until her first tick. The mob that had her helm is seated again
	 * then, while she is moored, and must not cast her off in the middle of loading.
	 */
	private boolean justLoaded;

	public MultiBlockShipEntity(EntityType<?> entityType, Level world) {
		super(entityType, world);
		this.setPermanentlyInvulnerable(true);
	}

	public MultiBlockShipEntity(Level world, double x, double y, double z, List<ShipBlock> blocks, Direction helmFacing) {
		this(BigBoats.MULTI_BLOCK_SHIP_ENTITY_TYPE, world);
		this.setPos(x, y, z);
		replaceBlocks(List.copyOf(blocks));
		this.heldY = y;
		this.helmFacing = helmFacing;

		this.helmX = x;
		this.helmZ = z;

		collision.computeHullBlocks(blocks);

		this.setYRot(0);
		this.yawRadians = 0;

		LOGGER.debug("Ship created at ({}, {}, {}) with {} blocks, facing {}", x, y, z, blocks.size(), helmFacing);

		initializeStructure();
	}

	/**
	 * Initializes the ship after christening.
	 * Ship starts DOCKED with real blocks still in place - undocks when player mounts.
	 */
	public void initializeShip(BlockPos helmPos) {
		if (!(this.level() instanceof ServerLevel)) {
			return;
		}

		state = ShipState.DOCKED;
		docking.recordPositions(blocks, helmPos);

		// Hide structure (real blocks are visible)
		if (structure != null) {
			structure.setVisible(false);
		}
	}

	/**
	 * Docks the ship - places real blocks at current position for full interaction.
	 * Called when no one is driving. Snaps to nearest cardinal direction.
	 */
	public void dock() {
		if (state == ShipState.DOCKED || state == ShipState.DOCKING
				|| !(this.level() instanceof ServerLevel world)) {
			return;
		}

		state = ShipState.DOCKING;

		try {
			dockInner(world);
		} catch (RuntimeException e) {
			// Broad catch intentional: dock involves world mutations (block placement, entity
			// spawning, NBT restoration) that can fail in many ways. The ship MUST reach DOCKED
			// state regardless; a stuck DOCKING state strands the entity permanently.
			LOGGER.error("Exception during dock — forcing DOCKED state to prevent stranding", e);
		} finally {
			state = ShipState.DOCKED;
		}
	}

	private void dockInner(ServerLevel world) {
		LOGGER.debug("Docking ship ({} blocks) at ({}, {}, {})", blocks.size(), helmX, this.getY(), helmZ);

		lighting.remove(world);
		physics.reset();

		// The frame everyone aboard is standing in, before the hull snaps out from under them.
		ShipPose adrift = pose();
		if (mooring != null) {
			helmX = mooring.helmX();
			helmZ = mooring.helmZ();
			yawRadians = mooring.yawRadians();
			this.setPos(this.getX(), mooring.helmY(), this.getZ());
			heldY = mooring.helmY();
		}

		// Snap rotation and position to block grid
		float yawDegrees = (float) Math.toDegrees(yawRadians);
		ShipBlockUtils.SnappedRotation snap = ShipBlockUtils.snappedRotation(yawDegrees);
		yawRadians = snap.yawRadians();
		this.setYRot(snap.yawDegrees());
		helmX = Math.round(helmX);
		helmZ = Math.round(helmZ);
		// Height too: blocks go down at the floor of it, and a hull easing back to its waterline
		// can stop a hair under, which would put every block a storey below the deck its cushions
		// and passengers were carried on.
		this.setPos(this.getX(), Math.round(this.getY()), this.getZ());
		ShipPose moored = pose();

		// Sent before the drawn ship is hidden below: a client that walks decks carries its own
		// player through the snap, to the newest pose it holds as she is hidden, and the hidden
		// ship keeps that pose to be drawn from when she casts off again.
		if (structure != null) {
			structure.updatePose(moored);
		}

		// The anchor follows the helm to its snapped seat, so the next voyage starts from it.
		Vec3 mooredSeat = computeSeatWorldPos();
		this.setPos(mooredSeat.x, this.getY(), mooredSeat.z);

		// Everyone standing on the deck - the pilot who just stepped off the helm among them -
		// goes where the snap took the boards under their feet. The snap is up to half a block
		// and forty-five degrees, and a rider left where they were stood in a wall or over the
		// side, and slid about as the hull placed itself around them.
		//
		// Settling them is a courtesy; putting the hull back is the contract. Held apart so that
		// a throw in here cannot skip the placement below - dock() would then mark the ship DOCKED
		// with its blocks in no world at all, and the next undock's rescan, finding nothing where
		// the ship should be, would abort forever.
		AABB reach = this.getBoundingBox().inflate(hullReach());
		Set<Entity> aboard = Set.of();
		Map<ServerPlayer, Vec3> standing = Map.of();
		try {
			aboard = riders.aboard(world, this, blocks, adrift, reach);
			standing = riders.onTheirOwnFeet(world, aboard, steppingOff);
			riders.settle(world, this, blocks, adrift, moored,
				reach, steppingOff);

			// Before the cushions are released: the last sailing tick already put them over the
			// hull, and the deck they were floating above is about to become blocks again
			// underneath them.
			seats.updatePositions(moored);
			seats.release();
		} catch (RuntimeException e) {
			LOGGER.error("Failed to settle riders or cushions while docking — placing the hull anyway", e);
		}

		// Every chest, furnace and screen at sea is written back to her blocks before they go down.
		// Guarded like the riders: what runs here is other mods' screens and block entities, and a
		// throw past this point would leave her docked with her hull in no world at all.
		try {
			justfatlard.big_boats.ship.sea.AtSea.close(hold);
		} catch (RuntimeException e) {
			LOGGER.error("Failed writing back what was in use at sea while docking — placing the hull anyway", e);
		} finally {
			hold = null;
		}

		// Whoever is not aboard is beside her or under her, where the snap can swing her bow by
		// blocks: stepped clear of the hull, in the water if that is where they were.
		Set<Entity> carried = aboard;
		ShipDocking.DockStats[] placed = new ShipDocking.DockStats[1];
		PandoricalApi.landing().makeRoom(world, reach, entity -> entity == this || carried.contains(entity) || ownsChildEntity(entity),
			() -> placed[0] = docking.placeBlocks(world, blocks, helmX, this.getY(), helmZ, snap, this.getUUID()));
		ShipDocking.DockStats stats = placed[0];

		// A block that could not be set down was handed back as an item. It is not the ship's any
		// more; keeping it would place a second copy at the next dock that had room for it.
		if (!stats.salvaged().isEmpty()) {
			Set<RelativeBlockPos> paidOut = new HashSet<>(stats.salvaged());
			List<ShipBlock> remaining = new ArrayList<>(blocks.size());
			for (ShipBlock block : blocks) {
				if (!paidOut.contains(block.relativePos())) remaining.add(block);
			}
			replaceBlocks(List.copyOf(remaining));
		}
		docking.restoreDecorations(world, helmX, this.getY(), helmZ, snap);
		fire.handAshore(world, this);

		// Notify nearby players of docking issues
		if (stats.obstructed() > 0 || stats.lostBlockEntities() > 0) {
			AABB notifyArea = new AABB(helmX - 10, this.getY() - 5, helmZ - 10,
				helmX + 10, this.getY() + 10, helmZ + 10);
			for (Player player : world.getEntities(EntityTypeTest.forClass(Player.class), notifyArea, p -> true)) {
				if (player instanceof ServerPlayer serverPlayer) {
					if (stats.obstructed() > 0) {
						serverPlayer.sendSystemMessage(
							Component.translatable("big-boats.ship.obstructed", stats.obstructed())
								.withStyle(ChatFormatting.YELLOW), true);
					}
					if (stats.lostBlockEntities() > 0) {
						serverPlayer.sendSystemMessage(
							Component.translatable("big-boats.ship.lost_contents", stats.lostBlockEntities())
								.withStyle(ChatFormatting.RED), true);
					}
				}
			}
		}

		if (structure != null) {
			structure.setVisible(false);
		}
		riders.setDown(world, standing, steppingOff, adrift, moored);
		children.discardAll();
	}

	/**
	 * Undocks the ship - removes real blocks, enables the structure for movement.
	 * Called when player starts driving.
	 *
	 * <p>Two failure modes with different recovery:
	 * <ul>
	 *   <li>Pre-mutation failure (rescan): blocks are still in the world abort to DOCKED</li>
	 *   <li>Post-mutation failure (after removeBlocks): blocks are gone force-dock to restore</li>
	 * </ul>
	 */
	public void undock() {
		undock(true);
	}

	/** Undocks, adding what she touches only if {@code absorb}: a mob at the helm of a ship somebody owns leaves it ashore. */
	public void undock(boolean absorb) {
		if (state != ShipState.DOCKED || !(this.level() instanceof ServerLevel world)) {
			return;
		}

		state = ShipState.UNDOCKING;
		blocksLeftWorld = false;

		try {
			if (!undockInner(world, absorb)) {
				// Rescan or validation failed; blocks are still in the world, just abort.
				state = ShipState.DOCKED;
				return;
			}
			state = ShipState.SAILING;
		} catch (RuntimeException e) {
			// Which half threw decides what recovery means, and only the hull knows:
			// blocksLeftWorld is set the instant removeBlocks returns. Before that the hull is
			// still standing, and force-docking would find every cell occupied by the ship's own
			// blocks and pay the whole ship out a second time as dropped items.
			if (blocksLeftWorld) {
				LOGGER.error("Exception during undock, hull already out of the world — force-docking to restore it", e);
				state = ShipState.SAILING;
				dock();
			} else {
				LOGGER.error("Exception during undock, hull still standing — aborting to docked", e);
				state = ShipState.DOCKED;
			}
		} finally {
			// An Error is not a RuntimeException and does not stop at the catch - but it passes
			// through here. A state left at UNDOCKING is saved as docked, and a hull already out
			// of the world is then owed by nobody and never comes back. The state always resolves.
			if (state == ShipState.UNDOCKING) {
				state = blocksLeftWorld ? ShipState.SAILING : ShipState.DOCKED;
			}
		}
	}

	/**
	 * @return true if undock completed, false if aborted safely (blocks still in world)
	 * @throws RuntimeException if failure occurs after blocks were removed from world
	 */
	private boolean undockInner(ServerLevel world, boolean absorb) {
		LOGGER.debug("Undocking ship ({} blocks)", blocks.size());

		// Re-detect ship structure to include/remove blocks changed while docked.
		// If rescan fails, return false; blocks are still in the world, safe to abort.
		BlockPos helmWorldPos = BlockPos.containing(helmX, this.getY(), helmZ);
		if (!rescanShipStructure(world, helmWorldPos, absorb)) {
			LOGGER.warn("Aborting undock — rescan failed, ship structure may be missing");
			for (Entity p : this.getPassengers()) {
				if (p instanceof ServerPlayer sp) {
					sp.sendSystemMessage(
						Component.translatable("big-boats.ship.structure_damaged").withStyle(ChatFormatting.RED), true);
				}
				p.stopRiding();
			}
			return false;
		}

		collision.computeHullBlocks(blocks);

		// Build mapping from world position to ShipBlock index
		float yawDegrees = (float) Math.toDegrees(yawRadians);
		ShipBlockUtils.SnappedRotation snap = ShipBlockUtils.snappedRotation(yawDegrees);
		Map<BlockPos, Integer> posToBlockIndex = new HashMap<>();
		for (int i = 0; i < blocks.size(); i++) {
			BlockPos worldPos = ShipBlockUtils.relativeToWorld(
				blocks.get(i).relativePos(), helmX, this.getY(), helmZ, snap.cos(), snap.sin());
			posToBlockIndex.put(worldPos, i);
		}

		// Her helm's ratings, while it is still a block: a breeze rod or a new helm set on her
		// while she lay moored counts from this voyage, not her next christening.
		readHelm(world, helmWorldPos);

		var alightInPort = justfatlard.big_boats.ship.sea.Fire.alightInPort(world, this);

		// Capture decorations, snapshot block entities, remove blocks from world
		List<ShipBlock> moored = blocks;
		replaceBlocks(docking.removeBlocks(world, blocks, helmX, this.getY(), helmZ, snap, posToBlockIndex, seats, this.getUUID()));
		blocksLeftWorld = true;
		fire.carriedAboard(this, alightInPort, world.getRandom());

		// Position entity at passenger seat and sync structure
		Vec3 seatWorld = computeSeatWorldPos();
		this.setPos(seatWorld.x, this.getY(), seatWorld.z);

		if (structure != null) {
			for (int i = 0; i < blocks.size(); i++) {
				if (blocks.get(i).blockState() != moored.get(i).blockState()) structure.updateBlockState(blocks.get(i));
			}
			structure.setVisible(true);
			structure.updatePose(pose());
		}

		ShipPose currentPose = pose();
		children.spawnHelm(world, currentPose);
		warnDeckStanders(world);

		lighting.detectFromBlocks(blocks);
		lighting.spawnLightBlocks(world, currentPose);

		hold = justfatlard.big_boats.ship.sea.AtSea.open(this, world);
		refreshDry(world);

		LOGGER.debug("Undock complete: {} blocks, lighting={}", blocks.size(), lighting.hasLightSources());
		return true;
	}

	public ShipPose pose() {
		return new ShipPose(helmX, this.getY(), helmZ, yawRadians);
	}

	/** Whether this entity is one of the ship's own: the helm interaction. */
	public boolean ownsChildEntity(Entity entity) {
		return children.ownsChildEntity(entity.getUUID());
	}

	/**
	 * Tell anyone standing aboard as she casts off whose client cannot stand on a moving deck:
	 * at sea the deck is only solid to a client that walks structures, and without one a player
	 * left standing drops through it.
	 */
	private void warnDeckStanders(ServerLevel world) {
		for (ServerPlayer player : world.getEntitiesOfClass(ServerPlayer.class, this.getBoundingBox().inflate(hullReach()),
				p -> p.getVehicle() == null && !ShipRiders.walksDecks(p))) {
			player.sendSystemMessage(Component.translatable("big-boats.ship.deck_needs_pandorical")
				.withStyle(ChatFormatting.YELLOW), true);
		}
	}

	/**
	 * The pose this ship will hold in {@code ticks}, if it keeps doing what it just did.
	 *
	 * <p>Straight-line extrapolation from the last tick's movement. It does not need to be right
	 * about the future - a ship under way changes course slowly, and being wrong costs a fraction
	 * of a block on the tick it turns, against the better part of one lost on every tick otherwise.
	 */
	private static ShipPose leadBy(ShipPose from, ShipPose to, double ticks) {
		return new ShipPose(
			to.helmX() + (to.helmX() - from.helmX()) * ticks,
			to.helmY() + (to.helmY() - from.helmY()) * ticks,
			to.helmZ() + (to.helmZ() - from.helmZ()) * ticks,
			(float) (to.yawRadians() + (to.yawRadians() - from.yawRadians()) * ticks));
	}

	/**
	 * How far the hull reaches from the helm, for entity queries that must contain the whole ship.
	 *
	 * <p>Across the deck the reach is the diagonal, not the widest axis: the box is axis-aligned
	 * and the ship is not, so a corner block swings out to its Euclidean radius as the ship turns
	 * and is furthest out at forty-five degrees. Taking the per-axis maximum instead left every
	 * search box short on a diagonal heading, which is a rider the deck stops carrying and a
	 * cushion the ship stops taking aboard, on the headings nobody tests.
	 *
	 * <p>Height is kept separate rather than folded in with them, because a mast turns about the
	 * hull and does not swing outward: rolling it into the diagonal would inflate every box by a
	 * spar's length, and dropping it would lose whoever is up there.
	 */
	public double hullReach() {
		if (hullReachLayout == blockLayout) return hullReach;
		double acrossX = 1;
		double acrossZ = 1;
		double vertical = 1;
		for (ShipBlock block : blocks) {
			acrossX = Math.max(acrossX, Math.abs(block.relativePos().x()));
			acrossZ = Math.max(acrossZ, Math.abs(block.relativePos().z()));
			vertical = Math.max(vertical, Math.abs(block.relativePos().y()));
		}
		hullReach = Math.max(Math.hypot(acrossX, acrossZ), vertical) + 1;
		hullReachLayout = blockLayout;
		return hullReach;
	}

	private Vec3 computeSeatWorldPos() {
		Vec3 seatOffset = ShipBlockUtils.helmSeatOffset(helmFacing);
		Vec3 rotated = ShipBlockUtils.rotateXZ(seatOffset.x, seatOffset.z, yawRadians);
		return new Vec3(helmX + 0.5 + rotated.x, this.getY(), helmZ + 0.5 + rotated.z);
	}

	public boolean isDocked() {
		return state == ShipState.DOCKED;
	}

	/** Who may sail this ship, or null if anybody may. */
	public ShipLock getLock() {
		return lock;
	}

	public void setLock(ShipLock lock) {
		this.lock = lock;
	}

	/** Makes her the first pilot's: see {@link #forTheTaking}. */
	public void setForTheTaking(boolean forTheTaking) {
		this.forTheTaking = forTheTaking;
	}

	public boolean isForTheTaking() {
		return forTheTaking;
	}

	/** Whether this player may do this with the ship. An unlocked ship permits everything. */
	public boolean permits(java.util.UUID player, ShipLock.Use use) {
		return lock == null || lock.permits(player, use);
	}

	/** The moored ship whose own block holds up feet at this spot, and not a quay or a plank laid over her. */
	public static @org.jspecify.annotations.Nullable MultiBlockShipEntity mooredUnder(Level level, Vec3 feet) {
		// The topmost solid blocks under them, as far down as somebody mid-jump is above them.
		Set<BlockPos> holding = new HashSet<>();
		for (int y = (int) Math.floor(feet.y); y >= (int) Math.floor(feet.y - 1.5) && holding.isEmpty(); y--) {
			for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(feet.x - 0.3, y, feet.z - 0.3), BlockPos.containing(feet.x + 0.3, y, feet.z + 0.3))) {
				if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) holding.add(pos.immutable());
			}
		}
		if (holding.isEmpty()) return null;
		for (MultiBlockShipEntity ship : level.getEntities(
				EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(feet, feet).inflate(ShipConfig.SHIP_OVERLAP_SEARCH_RANGE),
				MultiBlockShipEntity::isDocked)) {
			if (holding.contains(ship.getHelmBlockPos())) return ship;
			for (BlockPos hers : ship.docking.getDockedBlockPositions()) if (holding.contains(hers)) return ship;
		}
		return null;
	}

	/**
	 * The locked, moored ship this block is part of, helm included, or null if it is part of none.
	 * Only a moored ship has blocks in the world to break; at sea they are drawn. Searched as far
	 * from her helm as christening looks for a ship already standing on a block.
	 */
	public static MultiBlockShipEntity lockedDockedAt(Level level, BlockPos pos) {
		for (MultiBlockShipEntity ship : level.getEntities(
				EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(pos).inflate(ShipConfig.SHIP_OVERLAP_SEARCH_RANGE),
				candidate -> candidate.lock != null && candidate.isDocked())) {
			if (pos.equals(ship.getHelmBlockPos()) || ship.docking.getDockedBlockPositions().contains(pos)) return ship;
		}
		return null;
	}

	public ShipState getShipState() {
		return state;
	}

	/**
	 * Re-scans the ship structure from the helm position.
	 * @return true if rescan succeeded, false if detection failed (ship structure may be corrupted)
	 */
	private boolean rescanShipStructure(ServerLevel world, BlockPos helmWorldPos, boolean absorb) {
		ServerPlayer pilot = null;
		for (Entity rider : this.getPassengers()) if (rider instanceof ServerPlayer player) pilot = player;
		return rescan(world, helmWorldPos, pilot, absorb, true) == null;
	}

	/**
	 * Why the rescan an undock starts with would fail, changing nothing, or null when it would not.
	 * Asked before a pilot mounts: a rescan failing inside {@link #addPassenger} dismounts them in
	 * the middle of vanilla's startRiding, which then reads their vehicle and throws, and the server
	 * kicks them.
	 */
	private String rescanRefusal(ServerLevel world, BlockPos helmWorldPos, @Nullable ServerPlayer pilot) {
		return rescan(world, helmWorldPos, pilot, false, false);
	}

	/** Null when the rescan succeeded, otherwise why it failed, in words for the player. */
	private String rescan(ServerLevel world, BlockPos helmWorldPos, @Nullable ServerPlayer pilot, boolean absorb, boolean commit) {
		float yawDegrees = (float) Math.toDegrees(yawRadians);
		ShipBlockUtils.SnappedRotation snap = ShipBlockUtils.snappedRotation(yawDegrees);
		int cos = snap.cos();
		int sin = snap.sin();
		net.minecraft.world.level.block.Rotation inverseRotation =
			ShipBlockUtils.yawToBlockRotation(-snap.yawDegrees());

		// Build set of world positions for current blocks and reverse lookup
		Set<BlockPos> currentWorldPositions = new HashSet<>();
		Map<BlockPos, ShipBlock> worldPosToBlock = new HashMap<>();
		Map<RelativeBlockPos, BlockPos> relToWorldPos = new HashMap<>();
		for (ShipBlock block : blocks) {
			BlockPos worldPos = ShipBlockUtils.relativeToWorld(block.relativePos(), helmX, this.getY(), helmZ, cos, sin);
			currentWorldPositions.add(worldPos);
			worldPosToBlock.put(worldPos, block);
			relToWorldPos.put(block.relativePos(), worldPos);
		}

		// Glue asks whoever is sailing her; a golem at the helm may take none. A chest or door somebody
		// locked is not asked about: friends keep theirs on deck, and it stays locked wherever it goes.
		Set<BlockPos> moored = mooredBeside(world);
		Set<BlockPos> gluedDown = new HashSet<>();
		var detectionResult = FloodFillDetector.detect(world, helmWorldPos, capacity, currentWorldPositions, pos -> {
			if (moored.contains(pos)) return true;
			if (justfatlard.big_boats.integration.GlueAboard.keptBy(world, pilot, pos) == null) return false;
			gluedDown.add(pos.immutable());
			return true;
		});
		if (!(detectionResult instanceof justfatlard.big_boats.detection.DetectionResult.Success successResult)) {
			String reason = detectionResult instanceof justfatlard.big_boats.detection.DetectionResult.Failure failure
				? failure.message() : "Ship detection failed";
			LOGGER.warn("Rescan detection failed: {} — ship structure may be corrupt", reason);
			return reason;
		}

		// Build set of detected world positions
		Set<BlockPos> detectedWorldPositions = new HashSet<>();
		for (ShipBlock detectedBlock : successResult.blocks()) {
			detectedWorldPositions.add(helmWorldPos.offset(
				detectedBlock.relativePos().x(),
				detectedBlock.relativePos().y(),
				detectedBlock.relativePos().z()
			));
		}

		// Remove blocks that are no longer in the detected structure (broken while docked)
		int removedCount = 0;
		List<ShipBlock> survivingBlocks = new ArrayList<>();
		List<RelativeBlockPos> removedRelPositions = new ArrayList<>();
		for (ShipBlock block : blocks) {
			BlockPos worldPos = relToWorldPos.get(block.relativePos());

			if (worldPos != null && detectedWorldPositions.contains(worldPos)) {
				survivingBlocks.add(block);
			} else if (block.isHelm()) {
				survivingBlocks.add(block);
			} else {
				removedCount++;
				removedRelPositions.add(block.relativePos());
			}
		}
		// Guard: if only the helm survived, the ship is too damaged to sail
		if (survivingBlocks.size() < ShipConfig.MIN_BLOCKS) {
			LOGGER.warn("Ship reduced to {} blocks (minimum {}) — aborting rescan",
				survivingBlocks.size(), ShipConfig.MIN_BLOCKS);
			return new justfatlard.big_boats.detection.DetectionResult.TooSmall(survivingBlocks.size(), ShipConfig.MIN_BLOCKS).message();
		}
		if (!commit) return null;

		if (removedCount > 0) {
			LOGGER.debug("Removed {} missing blocks during rescan", removedCount);
		}

		// Find newly added blocks
		List<ShipBlock> newBlocks = new ArrayList<>();
		for (ShipBlock detectedBlock : successResult.blocks()) {
			BlockPos detectedWorldPos = helmWorldPos.offset(
				detectedBlock.relativePos().x(),
				detectedBlock.relativePos().y(),
				detectedBlock.relativePos().z()
			);

			if (!currentWorldPositions.contains(detectedWorldPos)) {
				int worldDeltaX = detectedWorldPos.getX() - (int) Math.floor(helmX);
				int worldDeltaY = detectedWorldPos.getY() - (int) Math.floor(this.getY());
				int worldDeltaZ = detectedWorldPos.getZ() - (int) Math.floor(helmZ);

				RelativeBlockPos newRelPos =
					ShipBlockUtils.worldToRelative(worldDeltaX, worldDeltaY, worldDeltaZ, cos, sin);

				// The state is un-turned the same way the position is. A ShipBlock holds the ship's
				// own orientation, and dock() turns it back into the world's; a block absorbed here
				// is read standing in the world, so storing it as it stands would have it turned
				// twice - stairs added to a ship lying east came back facing south.
				BlockState localState = detectedBlock.blockState().rotate(inverseRotation);

				ShipBlock newBlock = new ShipBlock(newRelPos, localState, detectedBlock.blockEntityData());
				newBlocks.add(newBlock);
			}
		}

		if (!absorb) newBlocks = new ArrayList<>();

		lastRescanGluedBlocks = gluedDown.size();

		// Cap absorbed blocks to prevent exceeding MAX_BLOCKS
		int availableCapacity = capacity - survivingBlocks.size();
		lastRescanRejectedBlocks = 0;
		if (newBlocks.size() > availableCapacity) {
			lastRescanRejectedBlocks = newBlocks.size() - availableCapacity;
			LOGGER.debug("Capping absorbed blocks: {} available, {} detected, {} rejected",
				availableCapacity, newBlocks.size(), lastRescanRejectedBlocks);
			newBlocks = newBlocks.subList(0, availableCapacity);
		}

		if (!newBlocks.isEmpty()) {
			List<BlockPos> newPositions = new ArrayList<>();
			for (ShipBlock block : newBlocks) {
				newPositions.add(ShipBlockUtils.relativeToWorld(
					block.relativePos(), helmX, this.getY(), helmZ, cos, sin));
			}
			docking.addDockedPositions(newPositions);
			LOGGER.debug("Added {} new blocks during rescan", newBlocks.size());
		}

		// Assign as immutable snapshot: safe for concurrent read by the chunk-saving thread
		if (removedCount > 0 || !newBlocks.isEmpty()) {
			List<ShipBlock> updatedBlocks = new ArrayList<>(survivingBlocks);
			updatedBlocks.addAll(newBlocks);
			replaceBlocks(List.copyOf(updatedBlocks));

			if (structure != null) {
				if (!removedRelPositions.isEmpty()) structure.removeBlocks(removedRelPositions);
				if (!newBlocks.isEmpty()) structure.addBlocks(newBlocks);
			}
		}

		return null;
	}

	/** Helm to helm, further than two of the longest ships can lie end to end and still touch. */
	private static final double MOORED_BESIDE = 256;

	/** Every block of the other ships moored near her: a plank laid between two decks makes neither part of the other. */
	private Set<BlockPos> mooredBeside(ServerLevel world) {
		Set<BlockPos> theirs = new HashSet<>();
		for (MultiBlockShipEntity other : world.getEntities(EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(helmX, this.getY(), helmZ, helmX, this.getY(), helmZ).inflate(MOORED_BESIDE),
				ship -> ship != this && ship.isDocked())) {
			theirs.addAll(other.getDockedBlockPositions());
		}
		return theirs;
	}

	private void initializeStructure() {
		if (this.structure != null) {
			return;
		}

		if (this.level() instanceof ServerLevel && !blocks.isEmpty()) {
			this.structure = new ShipStructure("bigboats:" + this.getUUID());
			this.structure.spawn(this, new ArrayList<>(blocks), pose());
		}
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		// No tracked data: ship state is server-authoritative and synced to Pandorical
		// clients out-of-band via the structure API, not vanilla entity tracked data.
	}

	/**
	 * Not a target. Its box is a tracking anchor around the helm, not the ship's shape, so a
	 * server-side look through it - block-tip's - found "Ship" over the planks beneath the helm.
	 * The helm block, docked, and the helm interaction, at sea, are where a ship is clicked.
	 */
	@Override
	public boolean isPickable() {
		return false;
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public void push(Entity entity) {
		// Don't get pushed
	}

	@Override
	public boolean hurtServer(ServerLevel world, DamageSource source, float amount) {
		// Ships are invulnerable; removal is via /kill, which triggers remove() -> dock()
		return false;
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand, Vec3 hitPos) {
		if (!this.level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
			return tryMount(serverPlayer) ? InteractionResult.CONSUME : InteractionResult.PASS;
		}
		return InteractionResult.PASS;
	}

	/**
	 * Single entry point for mounting the ship. All mount paths converge here.
	 * Returns true if the player was successfully mounted.
	 *
	 * Grounding check runs HERE (before startRiding) rather than in addPassenger,
	 * to avoid calling stopRiding() inside addPassenger() which is recursive and
	 * can cause inconsistent passenger state.
	 */
	public boolean tryMount(ServerPlayer player) {
		if (!permits(player.getUUID(), ShipLock.Use.PILOT)) {
			player.sendSystemMessage(
				Component.translatable("big-boats.ship.locked", lock.ownerName())
					.withStyle(ChatFormatting.RED), true);
			return false;
		}

		if (this.hasPassenger(player)) {
			// Helm click while piloting stops driving: stopRiding -> removePassenger
			// handles the dock and camera reset, same as the sneak dismount
			player.stopRiding();
			return true;
		}

		if (!this.getPassengers().isEmpty()) {
			player.sendSystemMessage(
				Component.translatable("big-boats.ship.occupied").withStyle(ChatFormatting.YELLOW), true);
			return false;
		}

		Component refusal = castOffRefusal(player);
		if (refusal != null) {
			player.sendSystemMessage(refusal.copy().withStyle(ChatFormatting.RED), true);
			return false;
		}

		boolean mounted = player.startRiding(this);
		if (mounted && forTheTaking && lock == null) {
			// Owned and unlocked, exactly as a ship is when her christener throws the bottle.
			forTheTaking = false;
			lock = ShipLock.of(player.getUUID(), player.getGameProfile().name()).published(true);
			player.sendSystemMessage(Component.translatable("big-boats.ship.taken").withStyle(ChatFormatting.GREEN), false);
		}
		return mounted;
	}

	/** Why she cannot leave her mooring, whoever has the helm; null when she can, or is at sea. */
	private @Nullable Component castOffRefusal(@Nullable ServerPlayer pilot) {
		if (state != ShipState.DOCKED || !(this.level() instanceof ServerLevel world)) return null;
		Set<BlockPos> shipPositions = new HashSet<>(docking.getDockedBlockPositions());
		BlockPos helmPos = BlockPos.containing(helmX, this.getY(), helmZ);
		var groundingResult = FloodFillDetector.detectGrounding(
			world, shipPositions, blocks.size(), capacity, helmPos);
		if (!groundingResult.canUndock()) return Component.translatable("big-boats.ship.grounded");
		String refusal = rescanRefusal(world, helmPos, pilot);
		return refusal == null ? null : Component.literal(refusal);
	}

	/**
	 * Why a mob sailing with this player's rights could not take her out now, or null when it could.
	 * Null rights are nobody's: a ship anybody may sail, and no other.
	 */
	public @Nullable Component helmRefusal(@Nullable UUID rights) {
		if (!permits(rights, ShipLock.Use.PILOT)) return Component.translatable("big-boats.ship.locked", lock.ownerName());
		if (!this.getPassengers().isEmpty()) return Component.translatable("big-boats.ship.occupied");
		return castOffRefusal(null);
	}

	/** Seats a mob at the helm and casts off; see {@link justfatlard.big_boats.helm.Helm#take}. */
	public @Nullable Component takeHelm(LivingEntity helmsman, @Nullable UUID rights, justfatlard.big_boats.helm.Pilot pilot) {
		Component refusal = helmRefusal(rights);
		if (refusal != null) return refusal;
		this.pilot = pilot;
		boolean seated = helmsman.startRiding(this, true, false);
		if (seated && state == ShipState.SAILING) return null;
		this.pilot = null;
		if (helmsman.getVehicle() == this) helmsman.stopRiding();
		return Component.translatable("big-boats.ship.structure_damaged");
	}

	/**
	 * Docks her at this pose, a step or two from where she is, with everyone aboard carried along, and
	 * lets a mob at her helm off onto the deck. The pose is the caller's to have found clear.
	 */
	public void moor(ShipPose at) {
		if (state != ShipState.SAILING) return;
		Entity helmsman = this.getFirstPassenger();
		this.pilot = null;
		this.mooring = at;
		try {
			dock();
		} finally {
			this.mooring = null;
		}
		if (helmsman != null && !(helmsman instanceof Player)) stepOntoDeck(helmsman);
	}

	/** Off the helm, or out of the water, to the spot on deck nearest the helm. */
	public void stepOntoDeck(Entity who) {
		who.stopRiding();
		Vec3 spot = deckSpot();
		if (who instanceof ServerPlayer player) {
			player.teleportTo((ServerLevel) this.level(), spot.x, spot.y, spot.z, Set.of(), player.getYRot(), player.getXRot(), false);
		} else {
			who.setPos(spot.x, spot.y, spot.z);
			who.setDeltaMovement(Vec3.ZERO);
		}
	}

	/** The nearest place to her helm with a block of hers underfoot and room to stand; the helm's own seat if there is none. */
	private Vec3 deckSpot() {
		Map<RelativeBlockPos, BlockState> hull = new HashMap<>();
		RelativeBlockPos helm = RelativeBlockPos.ORIGIN;
		for (ShipBlock block : blocks) hull.put(block.relativePos(), block.blockState());
		RelativeBlockPos best = null;
		double nearest = Double.MAX_VALUE;
		for (ShipBlock block : blocks) {
			RelativeBlockPos at = block.relativePos();
			if (block.isHelm() || !block.blockState().isCollisionShapeFullBlock(this.level(), BlockPos.ZERO)) continue;
			if (hull.containsKey(new RelativeBlockPos(at.x(), at.y() + 1, at.z())) || hull.containsKey(new RelativeBlockPos(at.x(), at.y() + 2, at.z()))) continue;
			double away = Math.pow(at.x() - helm.x(), 2) + Math.pow(at.z() - helm.z(), 2) + 2 * Math.pow(at.y() + 1 - helm.y(), 2);
			if (away < nearest) {
				nearest = away;
				best = at;
			}
		}
		if (best == null) return new Vec3(this.getX(), this.getY(), this.getZ());
		return pose().toWorldPoint(new Vec3(best.x() + 0.5, best.y() + 1, best.z() + 0.5));
	}

	/**
	 * Whether this is aboard her, on foot or on a seat. At sea a player is where their client last said,
	 * a round trip astern of the deck, so there it is looser the faster she goes.
	 */
	public boolean isAboard(Entity who) {
		if (who.level() != this.level()) return false;
		if (who.getRootVehicle() == this) return true;
		double slack = state == ShipState.SAILING ? 2 + 8 * physics.getSpeed() : 0;
		return riders.overDeck(this, blocks, who.getRootVehicle().position(), pose(), slack);
	}

	/** Whether her hull would be clear of everything here, as a mob at the helm must keep it. */
	public boolean clearAt(ShipPose at) {
		return collision.clearForMob(this.level(), at, otherHulls());
	}

	private LongSet otherHulls = LongSets.EMPTY_SET;
	private long otherHullsAt = Long.MIN_VALUE;

	/** The cells every other ship at sea near her is in, looked up once a tick. */
	public LongSet otherHulls() {
		long now = this.level().getGameTime();
		if (now != otherHullsAt) {
			otherHulls = gatherNearbyShipHullPositions();
			otherHullsAt = now;
		}
		return otherHulls;
	}

	/** The cells her hull would be in at this pose. */
	public LongSet hullAt(ShipPose at) {
		return collision.getWorldHullPositions(at);
	}

	public Direction getHelmFacing() { return helmFacing; }
	public double velocityX() { return physics.getVelocityX(); }
	public double velocityZ() { return physics.getVelocityZ(); }
	public double speed() { return physics.getSpeed(); }

	/** Ticks of sailing a player aboard may be late by: the server has them on the deck of a round trip ago. */
	private static final int LATEST = 8;

	/**
	 * How far she has come since each of the last few ticks, none first. Added to where the server has a player on her
	 * deck, one of these puts them where they stand, so anything that asks what they can reach or see of her tries each.
	 */
	public java.util.List<Vec3> sailedLately() {
		return java.util.stream.IntStream.rangeClosed(0, speed() > 0 ? LATEST : 0)
			.mapToObj(ticks -> new Vec3(velocityX() * ticks, 0, velocityZ() * ticks)).toList();
	}

	@Override
	protected void addPassenger(Entity passenger) {
		super.addPassenger(passenger);
		if (justLoaded && !(passenger instanceof Player)) return;

		if (state == ShipState.DOCKED && !this.level().isClientSide()
				&& this.level() instanceof ServerLevel) {
			// Grounding already checked in tryMount().
			int blocksBefore = blocks.size();
			// Any player let take the helm may add to her. A mob can be asked nothing, so it adds only to a ship nobody owns.
			undock(passenger instanceof Player || pilot == null && lock == null);
			int blocksAfter = blocks.size();

			if (passenger instanceof ServerPlayer player) {
				// In chat: over the hotbar, the word that they have the helm would take the place of either at once.
				int absorbed = blocksAfter - blocksBefore;
				if (absorbed > 0) {
					player.sendSystemMessage(
						Component.translatable("big-boats.ship.absorbed", absorbed).withStyle(ChatFormatting.GREEN), false);
				}
				if (lastRescanGluedBlocks > 0) {
					player.sendSystemMessage(
						Component.translatable("big-boats.ship.absorption_glued", lastRescanGluedBlocks)
							.withStyle(ChatFormatting.YELLOW), false);
				}
				if (lastRescanRejectedBlocks > 0) {
					player.sendSystemMessage(
						Component.translatable("big-boats.ship.absorption_capped", lastRescanRejectedBlocks, capacity)
							.withStyle(ChatFormatting.YELLOW), false);
				}
				Component pilotMessage = hasShipName()
					? Component.translatable("big-boats.ship.piloting_named", shipName).withStyle(ChatFormatting.GOLD)
					: Component.translatable("big-boats.ship.piloting").withStyle(ChatFormatting.GOLD);
				if (windborne) {
					pilotMessage = pilotMessage.copy().append(
						Component.translatable("big-boats.ship.windborne_controls").withStyle(ChatFormatting.AQUA));
				}
				player.sendSystemMessage(pilotMessage, true);

				applyPilotingCameraHints(player);
			}
		}
	}

	@Override
	protected void removePassenger(Entity passenger) {
		super.removePassenger(passenger);

		if (passenger instanceof ServerPlayer player) {
			PandoricalApi.camera().reset(player);
			// Their last input dies with the voyage; kept, it is a stuck key on the next helm.
			PlayerInputStorage.removePlayer(player.getUUID());
		}

		// Unloading, already saved as at sea: docked now, her blocks would be in the world and in her
		// save both, and there would be two of her when it was read back.
		if (this.getRemovalReason() != null && !this.getRemovalReason().shouldDestroy()) {
			if (pilot != null) pilot.relieved(this);
			pilot = null;
			return;
		}

		if (pilot != null && this.getPassengers().isEmpty()) {
			justfatlard.big_boats.helm.Pilot relieved = pilot;
			ShipPose clear = state == ShipState.SAILING ? justfatlard.big_boats.helm.Lookout.mooringNear(this, pose(), 6) : null;
			if (clear != null) moor(clear);
			if (state == ShipState.DOCKED && !passenger.isRemoved()) stepOntoDeck(passenger);
			pilot = null;
			relieved.relieved(this);
		}

		if (state == ShipState.SAILING && this.getPassengers().isEmpty() && !this.level().isClientSide()) {
			steppingOff = passenger;
			try {
				dock();
			} finally {
				steppingOff = null;
			}
		}
	}

	/**
	 * The pilot's view, via Pandorical's CameraApi: behind the ship, pulled back by her size, or
	 * first person at the helm, as {@link HelmView} has it. No-op for players without Pandorical.
	 */
	void applyPilotingCameraHints(ServerPlayer player) {
		if (!PandoricalApi.isAvailable(player)) return;
		float distance = Math.min(ShipConfig.MAX_CAMERA_DISTANCE,
			Math.max(ShipConfig.MIN_CAMERA_DISTANCE, ShipConfig.MIN_CAMERA_DISTANCE + blocks.size() * ShipConfig.CAMERA_DISTANCE_PER_BLOCK));
		PandoricalApi.camera().setDistance(player, distance);
		PandoricalApi.camera().setPerspective(player, HelmView.atTheHelm(player) ? "first_person" : "third_person_back");
	}

	/** A block gone from her at sea - an anvil worn through - taken off her blocks and her hull. */
	public void removeShipBlock(int index) {
		List<ShipBlock> current = blocks;
		if (index < 0 || index >= current.size() || current.get(index).isHelm()) return;
		RelativeBlockPos gone = current.get(index).relativePos();
		if (current.get(index).blockState().getBlock() instanceof net.minecraft.world.level.block.SkullBlock && this.level() instanceof ServerLevel world) {
			BlockPos at = BlockPos.containing(pose().toWorldPoint(new Vec3(gone.x() + 0.5, gone.y() + 0.5, gone.z() + 0.5)));
			current.get(index).lock().ifPresent(head -> justfatlard.big_boats.integration.HeadsAboard.spill(world, at, head));
		}
		List<ShipBlock> updated = new ArrayList<>(current);
		updated.remove(index);
		replaceBlocks(List.copyOf(updated));
		collision.computeHullBlocks(blocks);
		if (structure != null) structure.removeBlocks(List.of(gone));
		if (this.level() instanceof ServerLevel world) refreshDry(world);
	}

	/**
	 * Keep the sea out of her hold while she sails, as it was kept out ashore: her blocks are not
	 * in the world at sea, and the world's water stands where they are. Measured off the water
	 * around her where she is now, with her height fixed, so the waterline only moves when she does.
	 */
	private void refreshDry(ServerLevel world) {
		if (structure == null) return;
		List<ShipBlock> current = blocks;
		if (current.isEmpty()) return;
		ShipPose pose = pose();
		int helmY = net.minecraft.util.Mth.floor(this.getY());
		dryMeasuredAtY = helmY;

		// Her footprint in the world: each block's centre turned, and half a cell's diagonal round it.
		double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		List<BlockPos> hull = new ArrayList<>(current.size());
		for (ShipBlock block : current) {
			RelativeBlockPos rel = block.relativePos();
			hull.add(new BlockPos(rel.x(), rel.y(), rel.z()));
			Vec3 centre = pose.toWorldPoint(new Vec3(rel.x() + 0.5, 0, rel.z() + 0.5));
			minX = Math.min(minX, centre.x - 0.71); maxX = Math.max(maxX, centre.x + 0.71);
			minZ = Math.min(minZ, centre.z - 0.71); maxZ = Math.max(maxZ, centre.z + 0.71);
			minY = Math.min(minY, rel.y()); maxY = Math.max(maxY, rel.y());
		}
		java.util.OptionalInt waterline = DrySpace.waterline(world, minX, helmY + minY, minZ, maxX, helmY + maxY, maxZ);
		structure.setDry(waterline.isEmpty() ? Set.of() : DrySpace.of(hull, waterline.getAsInt() - helmY));
	}

	/**
	 * Her blocks, edited in one copy: what her block entities hold and the locks on them, as they
	 * stand at sea. Each block stays at its index and its place; {@link #blockLayout} does not change.
	 */
	public void editBlocks(java.util.function.Consumer<List<ShipBlock>> edit) {
		List<ShipBlock> updated = new ArrayList<>(blocks);
		edit.accept(updated);
		blocks = List.copyOf(updated);
	}

		/** A block aboard began or stopped giving light - a furnace lit - so her lights are set again. */
	public void refreshLights() {
		if (!(this.level() instanceof ServerLevel world) || state != ShipState.SAILING) return;
		lighting.remove(world);
		lighting.detectFromBlocks(blocks);
		lighting.spawnLightBlocks(world, pose());
	}

	/**
	 * Builds a new immutable block list; safe for concurrent read by the chunk-saving thread.
	 */
	public void updateShipBlock(int index, BlockState newState) {
		List<ShipBlock> current = blocks;
		if (index >= 0 && index < current.size()) {
			ShipBlock oldBlock = current.get(index);
			List<ShipBlock> updated = new ArrayList<>(current);
			updated.set(index, oldBlock.withState(newState));
			blocks = List.copyOf(updated);

			if (structure != null) {
				structure.updateBlockState(updated.get(index));
			}
		}
	}

	@Override
	public void tick() {
		super.tick();

		sweepOrphanedChildren();

		if (justLoaded) {
			justLoaded = false;
			Entity helmsman = this.getFirstPassenger();
			if (state == ShipState.DOCKED && helmsman != null && !(helmsman instanceof Player)) stepOntoDeck(helmsman);
		}

		if (state != ShipState.SAILING) {
			if (state == ShipState.DOCKED) {
				checkHelmSurvives();
				ShipLeads.tend(this, pose(), pose());
			}
			return;
		}

		if (blocks.isEmpty()) {
			LOGGER.warn("Ship entity has no blocks, discarding phantom entity");
			this.discard();
			return;
		}
		ShotsAtSea.sailing(this);

		if (hold == null && this.level() instanceof ServerLevel sailingIn) {
			// A ship that came back from a save still at sea: her stretch is made on her first tick.
			hold = justfatlard.big_boats.ship.sea.AtSea.open(this, sailingIn);
			refreshDry(sailingIn);
		}
		if (hold != null) hold.tick();
		if (this.level() instanceof ServerLevel burningIn) fire.tick(burningIn, this);

		justfatlard.big_boats.helm.Orders orders = pilot == null ? null : pilot.orders(this);
		if (state != ShipState.SAILING) return;

		// A ship holds the height it was christened at, and nothing moves it but its own
		// collision.
		//
		// Chasing the water surface was the source of every altitude complaint in turn: floating by
		// the helm sank tall ships, floating by the keel needed a draft nobody could pick, and
		// holding a measured height above the water made an airship rise and fall with whatever
		// happened to be underneath it - down over land, up over the sea, following terrain it had
		// no business following. Minecraft's water is at one level nearly everywhere, so tracking it
		// bought almost nothing and cost an altitude bug every time.

		// The frame everyone aboard is still standing in. Captured before a single axis moves,
		// because riders are carried by the difference between this and where the ship ends up.
		ShipPose entryPose = pose();

		// Ease back to the held height, wherever collision has pushed it.
		double currentY = this.getY();
		double yDiff = heldY - currentY;
		double yVelocity = 0;

		if (Math.abs(yDiff) > ShipConfig.HOLD_SNAP_THRESHOLD) {
			yVelocity = yDiff * ShipConfig.HOLD_LERP_FACTOR;
			yVelocity = Math.max(-ShipConfig.HOLD_MAX_Y_SPEED, Math.min(ShipConfig.HOLD_MAX_Y_SPEED, yVelocity));
		}

		boolean climbing = false;
		ServerPlayer controller = null;
		if (this.isVehicle() && this.getFirstPassenger() instanceof ServerPlayer passenger) {
			controller = passenger;
		}

		// Hull positions of other sailing ships, computed once per tick and reused
		// for the rotation, X, Z, and Y collision checks.
		LongSet otherShipHullPositions = gatherNearbyShipHullPositions();

		if (controller != null) {
			Input input = PlayerInputStorage.getInput(controller);

			float forward = 0;
			float sideways = 0;
			if (input.forward()) forward += 1.0f;
			if (input.backward()) forward -= 1.0f;
			if (input.left()) sideways += 1.0f;
			if (input.right()) sideways -= 1.0f;

			// A/D rotates the ship; blocked by terrain or other ships
			if (sideways != 0) {
				// Wrapped, because this one is absolute and kept: every consumer that takes a
				// difference is fine either way, but the value is also serialised as a float in
				// degrees and bucketed by ShipLighting, and an angle that only ever grows loses
				// resolution in both.
				float newYaw = (float) Math.IEEEremainder(
					yawRadians - sideways * ShipConfig.TURN_SPEED, 2 * Math.PI);
				ShipPose rotatedPose = new ShipPose(helmX, this.getY(), helmZ, newYaw);
				if (!collision.checkTurnBlocked(this.level(), rotatedPose, otherShipHullPositions) && withinWaters(rotatedPose)) {
					yawRadians = newYaw;
					this.setYRot((float) Math.toDegrees(yawRadians));
				}
			}

			// W/S applies acceleration
			physics.applyAcceleration(forward, helmFacing, yawRadians);

			// Jump climbs, or dives with the pilot looking down. Not sprint: a controller latches
			// it with the stick full forward, and toggle-sprint latches it on any keyboard, so
			// sailing ahead sank her. Sneak is already the way off.
			if (windborne && input.jump()) {
				int climb = controller.getXRot() >= ShipConfig.DIVE_PITCH ? -1 : 1;
				yVelocity = climbWithinWorld(climb * ShipConfig.CLIMB_SPEED);
				climbing = true;
			}
		}

		if (orders != null) {
			if (orders.turn() != 0) {
				float newYaw = (float) Math.IEEEremainder(
					yawRadians + Math.clamp(orders.turn(), -1, 1) * ShipConfig.TURN_SPEED, 2 * Math.PI);
				ShipPose turned = new ShipPose(helmX, this.getY(), helmZ, newYaw);
				if (collision.clearForMob(this.level(), turned, otherShipHullPositions) && withinWaters(turned)) {
					yawRadians = newYaw;
					this.setYRot((float) Math.toDegrees(yawRadians));
				}
			}
			physics.applyAcceleration(Math.clamp(orders.throttle(), -1, 1), helmFacing, yawRadians);
			if (windborne && orders.climb() != 0) {
				yVelocity = climbWithinWorld(Math.clamp(orders.climb(), -1, 1) * ShipConfig.CLIMB_SPEED);
				climbing = true;
			}
			warp(Math.clamp(orders.warpX(), -justfatlard.big_boats.helm.Orders.MOST_WARP, justfatlard.big_boats.helm.Orders.MOST_WARP), 0, otherShipHullPositions);
			warp(0, Math.clamp(orders.warpZ(), -justfatlard.big_boats.helm.Orders.MOST_WARP, justfatlard.big_boats.helm.Orders.MOST_WARP), otherShipHullPositions);
		}

		physics.applyDrag(helmFacing, yawRadians);
		physics.clampToMaxSpeed(helmFacing, yawRadians);
		physics.stopIfSlow();

		// Apply velocity with collision checks (terrain + ship-to-ship)
		double newY = this.getY();

		double velX = physics.getVelocityX();
		double velZ = physics.getVelocityZ();

		// World border: Minecraft world limit is ±30,000,000 blocks
		double worldLimit = 29_999_984;

		if (velX != 0 && Math.abs(helmX + velX) < worldLimit) {
			ShipPose movedPose = new ShipPose(helmX + velX, this.getY(), helmZ, yawRadians);
			ShipCollision.Move move = tryMove(movedPose, otherShipHullPositions);
			if (!move.blocked() && withinWaters(movedPose)) {
				helmX += velX;
			} else {
				physics.stopX();
			}
			physics.scale(move.speedKept());
		} else if (velX != 0) {
			physics.stopX();
		}

		if (velZ != 0 && Math.abs(helmZ + velZ) < worldLimit) {
			ShipPose movedPose = new ShipPose(helmX, this.getY(), helmZ + velZ, yawRadians);
			ShipCollision.Move move = tryMove(movedPose, otherShipHullPositions);
			if (!move.blocked() && withinWaters(movedPose)) {
				helmZ += velZ;
			} else {
				physics.stopZ();
			}
			physics.scale(move.speedKept());
		} else if (velZ != 0) {
			physics.stopZ();
		}

		if (yVelocity != 0) {
			ShipPose movedPose = new ShipPose(helmX, this.getY() + yVelocity, helmZ, yawRadians);
			// Slowed, not just stopped, by what she ploughs through: a dive into the seabed on Ram
			// grinds down through it rather than boring a shaft at full speed.
			ShipCollision.Move move = tryMove(movedPose, otherShipHullPositions);
			if (!move.blocked()) {
				newY += yVelocity * move.speedKept();
			}
		}
		if (climbing) {
			// Wherever the climb got her is the height she now keeps; held further on, a climb
			// stopped by the seabed would leave her straining at it after the key came up.
			heldY = newY;
		}

		// Anchor the entity at the passenger seat with setPos, never move(): swept collision
		// against terrain or this ship's own deck can block move() and strand
		// the anchor (and the mounted pilot, positioned via positionRider) behind the
		// rendered deck. Hull collision already gated helmX/helmZ/newY above.
		Vec3 seatWorld = computeSeatWorldPos();
		this.setDeltaMovement(seatWorld.x - this.getX(), newY - this.getY(), seatWorld.z - this.getZ());
		this.setPos(seatWorld.x, newY, seatWorld.z);

		// The waterline is measured with her height fixed; a Windborne ship that has climbed or
		// dived into another block is measured again, so her hold is dry under the sea and not
		// kept dry in the open air.
		if (Mth.floor(newY) != dryMeasuredAtY && this.level() instanceof ServerLevel dryWorld) {
			refreshDry(dryWorld);
		}

		// Sync structure pose: pushed every tick while sailing (Pandorical's client-side
		// interpolation expects a steady stream; see StructureManager's docs).
		if (structure != null) {
			structure.updatePose(pose());
		}

		ShipPose tickPose = pose();

		// The helm's click box is placed AHEAD of the ship, by as far as it travels while a client
		// is catching up to it: the rendered deck is posed exactly every tick, but a client slides
		// an ordinary entity to where it is told over a few ticks, so one sent where the ship is
		// would be drawn astern of the helm it stands for.
		ShipPose leadPose = leadBy(entryPose, tickPose, ShipConfig.CLIENT_INTERP_TICKS);
		children.updatePositions(leadPose);
		ShipLeads.tend(this, tickPose, leadPose);
		// Not ahead: a cushion blends the way the deck blends, so where the deck is sent is
		// where the cushion is drawn on it.
		seats.updatePositions(tickPose);

		// After the structure's pose, so anything standing on the deck is carried onto the deck
		// as it now stands, which is the deck Pandorical holds it up on.
		if (this.level() instanceof ServerLevel riderWorld) {
			riders.carry(riderWorld, this, blocks, entryPose, tickPose,
				this.getBoundingBox().inflate(hullReach()));
		}

		// Ahead of vanilla's own hundred-tick check, so a cushion is taken back aboard before it
		// gets round to asking what it is resting on.
		if (++ticksSinceSeatScan >= ShipConfig.SEAT_SCAN_INTERVAL
				&& this.level() instanceof ServerLevel scanWorld) {
			ticksSinceSeatScan = 0;
			seats.scan(scanWorld, blocks, tickPose, this.getBoundingBox().inflate(hullReach()));
		}

		if (this.tickCount % 20 == 0 && this.level() instanceof ServerLevel stoneWorld) {
			Lodestones.sailing(stoneWorld, this.getUUID(), blocks, tickPose);
			for (ShipBlock block : blocks) {
				if (block.lock().isEmpty() || !(block.blockState().getBlock() instanceof net.minecraft.world.level.block.SkullBlock)) continue;
				RelativeBlockPos at = block.relativePos();
				justfatlard.big_boats.integration.HeadsAboard.carriedTo(stoneWorld, BlockPos.containing(tickPose.toWorldPoint(
					new Vec3(at.x() + 0.5, at.y() + 0.5, at.z() + 0.5))), block.lock().get());
			}
		}

		if (lighting.hasLightSources() && this.level() instanceof ServerLevel serverWorld) {
			if (lighting.needsUpdate(tickPose)) {
				lighting.updatePositions(serverWorld, tickPose);
			}
		}

	}

	/**
	 * Discard the collision hull a previous session left behind, once it can actually be found.
	 *
	 * <p>Runs in every state, because a ship that crashed while sailing comes back docked and its
	 * orphans are no less solid for that. Gives up after a bounded wait so a genuinely vanished
	 * entity is not asked after forever, and says so rather than going quiet.
	 */
	private void sweepOrphanedChildren() {
		if (pendingOrphans.isEmpty() || !(this.level() instanceof ServerLevel world)) return;

		pendingOrphans = children.cleanupOrphanedEntities(world, pendingOrphans);
		if (pendingOrphans.isEmpty()) {
			orphanSweepTicks = 0;
			return;
		}

		if (++orphanSweepTicks >= ShipConfig.ORPHAN_SWEEP_TICKS) {
			LOGGER.warn("Gave up looking for {} ship entities from a previous session; "
				+ "if any are still in the world they are left behind", pendingOrphans.size());
			pendingOrphans = List.of();
			orphanSweepTicks = 0;
		}
	}

	/**
	 * Step off onto the deck, not into the sea.
	 *
	 * <p>Vanilla goes looking for solid ground beside the vehicle to put the passenger down on,
	 * and at the moment of dismount there is none to find: the ship is still blocks-in-waiting and
	 * the deck is a structure, which that search does not count as ground. Finding nothing, it
	 * drops them to whatever is under the hull, which out at sea is the sea. Standing them exactly
	 * where they already are is right in both directions - docking puts the deck back under their
	 * feet a moment later, and a dismount that does not dock leaves them on the deck they were
	 * already standing on.
	 */
	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
		return passenger.position();
	}

	@Override
	public void onPassengerTurned(Entity passenger) {
		// Ship rotation controlled by A/D, not player look
	}

	@Override
	protected void positionRider(Entity passenger, MoveFunction positionUpdater) {
		if (this.hasPassenger(passenger)) {
			// Entity position is already at the player seat (see computeSeatWorldPos)
			// calculated in tick(). No additional offset needed.
			positionUpdater.accept(passenger, this.getX(), this.getY(), this.getZ());
		}
	}

	@Override
	protected void readAdditionalSaveData(ValueInput view) {
		justLoaded = true;
		replaceBlocks(List.copyOf(view.read(BLOCKS_KEY, BLOCKS_CODEC).orElse(List.of())));

		collision.computeHullBlocks(blocks);

		int facingOrdinal = view.getIntOr("helm_facing", Direction.NORTH.ordinal());
		Direction[] directions = Direction.values();
		Direction loaded = (facingOrdinal >= 0 && facingOrdinal < directions.length)
			? directions[facingOrdinal]
			: Direction.NORTH;
		// Guard against corrupt data; only horizontal directions are valid for helms
		this.helmFacing = loaded.getAxis().isHorizontal() ? loaded : Direction.NORTH;

		this.capacity = view.getIntOr("capacity", ShipConfig.MAX_BLOCKS);
		this.ram = view.getIntOr("ram", 0);
		this.windborne = view.getBooleanOr("windborne", false);
		this.heldY = view.getDoubleOr("target_y", this.getY());

		float savedYawDegrees = view.getFloatOr("ship_yaw", 0f);
		this.yawRadians = (float) Math.toRadians(savedYawDegrees);
		this.setYRot(savedYawDegrees);

		// Legacy fallback: "base_x"/"base_z" from pre-rename saves. Safe to remove once
		// all existing worlds have been loaded at least once under the current version.
		this.helmX = view.getDoubleOr("helm_x", view.getDoubleOr("base_x", this.getX()));
		this.helmZ = view.getDoubleOr("helm_z", view.getDoubleOr("base_z", this.getZ()));

		boolean savedDocked = view.getBooleanOr("docked", true);
		this.state = savedDocked ? ShipState.DOCKED : ShipState.SAILING;
		List<BlockPos> loadedPositions = List.copyOf(view.read("docked_positions", ShipDocking.BLOCK_POS_LIST_CODEC).orElse(List.of()));
		boolean needsForceDock = !savedDocked;

		String savedName = view.getStringOr("ship_name", "");
		if (!savedName.isEmpty()) {
			setShipName(savedName);
		}

		this.lock = view.read("lock", ShipLock.CODEC).orElse(null);
		this.forTheTaking = view.getBooleanOr("for_the_taking", false);

		// Held for the tick to deal with, not swept here: during a load neither this ship nor the
		// entities it is asking about are in the level's lookup yet, so every answer would be null
		// and every orphan would be written off as already gone.
		List<UUID> orphans = new ArrayList<>(view.read("child_uuids", UUID_LIST_CODEC).orElse(List.of()));
		orphans.addAll(view.read("pending_orphans", UUID_LIST_CODEC).orElse(List.of()));
		pendingOrphans = List.copyOf(orphans);

		List<BlockPos> savedLightPositions = new ArrayList<>(view.read("light_pos", BLOCK_POS_LIST_CODEC).orElse(List.of()));
		if (!savedLightPositions.isEmpty() && this.level() instanceof ServerLevel serverWorld) {
			ShipLighting.cleanupLightPositions(serverWorld, savedLightPositions);
		}

		List<ShipDecoration> loadedDecorations = List.copyOf(view.read("decorations", ShipDocking.DECORATIONS_CODEC).orElse(List.of()));
		docking.loadState(loadedPositions, loadedDecorations);

		if (!blocks.isEmpty()) {
			initializeStructure();
			if (needsForceDock && this.level() instanceof ServerLevel) {
				// Ship was undocked when saved (server crash/restart during sailing)
				// Force dock to place blocks back in the world
				this.state = ShipState.SAILING; // Set to SAILING so dock() can transition
				dock();
				LOGGER.debug("Force-docked ship that was undocked when saved");
			} else if (state == ShipState.DOCKED) {
				if (structure != null) {
					structure.setVisible(false);
				}
			}
		}

		LOGGER.debug("Loaded ship: {} blocks, state={}, yaw={} deg", blocks.size(), state, Math.toDegrees(yawRadians));
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput view) {
		// blocks is already an immutable snapshot, so this List.copyOf is a no-op.
		List<ShipBlock> blocksSnapshot = List.copyOf(blocks);
		view.store(BLOCKS_KEY, BLOCKS_CODEC, blocksSnapshot);
		// Ordinal encoding is fragile if the Direction enum is ever reordered; kept for
		// backward compatibility. readAdditionalSaveData bounds-checks and guards horizontals.
		view.putInt("helm_facing", helmFacing.ordinal());
		view.putInt("capacity", capacity);
		view.putInt("ram", ram);
		view.putBoolean("windborne", windborne);
		view.putDouble("target_y", heldY);
		view.putFloat("ship_yaw", (float) Math.toDegrees(yawRadians));
		view.putDouble("helm_x", helmX);
		view.putDouble("helm_z", helmZ);
		// Treat transient states (UNDOCKING/DOCKING) as docked to prevent
		// force-dock on reload from duplicating blocks already in the world
		view.putBoolean("docked", state != ShipState.SAILING);

		if (state == ShipState.DOCKED && !docking.getDockedBlockPositions().isEmpty()) {
			view.store("docked_positions", ShipDocking.BLOCK_POS_LIST_CODEC, docking.getDockedBlockPositions());
		}

		if (shipName != null && !shipName.isEmpty()) {
			view.putString("ship_name", shipName);
		}

		List<UUID> childUUIDs = children.getTrackedChildEntityUUIDs();
		if (!childUUIDs.isEmpty()) {
			view.store("child_uuids", UUID_LIST_CODEC, childUUIDs);
		}

		if (lock != null) {
			view.store("lock", ShipLock.CODEC, lock);
		}
		if (forTheTaking) {
			view.putBoolean("for_the_taking", true);
		}

		// Carried across the save so a second crash mid-sweep does not lose the handle on them.
		if (!pendingOrphans.isEmpty()) {
			view.store("pending_orphans", UUID_LIST_CODEC, pendingOrphans);
		}

		List<BlockPos> lightPositions = lighting.getPlacedLightPositions();
		if (!lightPositions.isEmpty()) {
			view.store("light_pos", BLOCK_POS_LIST_CODEC, lightPositions);
		}

		if (!docking.getDecorations().isEmpty()) {
			view.store("decorations", ShipDocking.DECORATIONS_CODEC, docking.getDecorations());
		}
	}

	@Override
	public ItemStack getPickResult() {
		if (!blocks.isEmpty()) {
			return new ItemStack(blocks.get(0).blockState().getBlock().asItem());
		}
		return ItemStack.EMPTY;
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		return this.getPassengers().isEmpty();
	}

	@Override
	public LivingEntity getControllingPassenger() {
		Entity entity = this.getFirstPassenger();
		return entity instanceof LivingEntity living ? living : null;
	}

	/**
	 * The server says where this ship is, even with somebody at the wheel.
	 *
	 * <p>Naming a controlling passenger is how a boat asks for the opposite. Vanilla reads
	 * "a player is steering it" as "that player's client owns its position", and hands the whole
	 * vehicle over to them: the client stops accepting the server's positions for it outright
	 * (see {@code ClientPacketListener.handleMoveEntity}, which drops the packet on the floor for
	 * a locally authoritative entity) and starts sending its own back instead.
	 *
	 * <p>Which strands the pilot, because this ship has nothing to hand over. A boat is simulated
	 * on the client that steers it; this hull is simulated here and nowhere else - the client's
	 * copy never leaves {@link ShipState#DOCKED} and so never moves an inch. The deck the pilot
	 * watches sail away is Pandorical's structure, posed straight from the helm; the entity they
	 * are actually sitting on stayed at the quay with their camera on it, until they dismounted
	 * and the server's word snapped them back aboard. Twenty blocks of sailing, nothing in the
	 * log, and no client anywhere ever asked for the job.
	 *
	 * <p>A seated rider never had this: a cushion names no controlling passenger, so it is the
	 * server's to move, and "a passenger goes where its vehicle goes" was true for them all along.
	 * This says the same about the wheel. The pilot's steering does not need it - their input
	 * arrives by {@code ServerboundPlayerInputPacket} whoever is deemed to own the hull.
	 */
	@Override
	public boolean isClientAuthoritative() {
		return false;
	}

	@Override
	protected boolean isLocalClientAuthoritative() {
		return false;
	}

	/** Her blocks' stretch of the world while she sails; null in port. */
	/** Her stretch was handed back for her, the server stopping. */
	public void stretchClosed(justfatlard.big_boats.ship.sea.Hold closed) {
		if (hold == closed) hold = null;
	}

	public justfatlard.big_boats.ship.sea.Fire fire() {
		return fire;
	}

	public justfatlard.big_boats.ship.sea.Hold getHold() {
		return hold;
	}

	/**
	 * Changes only when blocks are added, removed or reordered, not when one changes state or what
	 * its block entity holds: anything indexed by a block's place or position in
	 * {@link #getBlocks} stays good for as long as this does.
	 */
	public int blockLayout() {
		return blockLayout;
	}

	private void replaceBlocks(List<ShipBlock> fresh) {
		blocks = fresh;
		blockLayout++;
	}

	public List<ShipBlock> getBlocks() {
		return Collections.unmodifiableList(blocks);
	}

	public int getBlockCount() {
		return blocks.size();
	}

	public List<BlockPos> getDockedBlockPositions() {
		return docking.getDockedBlockPositions();
	}

	public boolean isHelmInteraction(Entity entity) {
		return children.isHelmInteraction(entity);
	}

	public double getHelmX() { return helmX; }
	public double getHelmZ() { return helmZ; }
	public float getYawRadians() { return yawRadians; }

	/**
	 * Take her Ram and Windborne ratings off the helm standing here. Anything that is not a helm
	 * rates her as a plain one.
	 */
	public void readHelm(Level world, BlockPos helmPos) {
		BlockState helm = world.getBlockState(helmPos);
		this.ram = world.getBlockEntity(helmPos) instanceof justfatlard.big_boats.block.HelmBlockEntity rated
			? rated.getRam() : 0;
		this.windborne = helm.getBlock() instanceof HelmBlock && helm.getValue(HelmBlock.WINDBORNE);
	}

	public int getRam() { return ram; }

	/**
	 * Keeps her to some waters: a move or a turn is refused, as land refuses it, when it takes her
	 * further past them than she already is. {@code past} answers how far a pose lies outside, 0 or
	 * less for inside; null lets her sail anywhere.
	 */
	public void keepTo(@Nullable ToDoubleFunction<ShipPose> past) {
		this.waters = past;
	}

	private boolean withinWaters(ShipPose moved) {
		if (waters == null) return true;
		double after = waters.applyAsDouble(moved);
		return after <= 0 || after < waters.applyAsDouble(pose());
	}
	public boolean isWindborne() { return windborne; }

	/**
	 * Clip a climb so no block of her leaves the height the world builds in: she has to come back
	 * down to dock, and a block placed past the top of the world is a block lost.
	 */
	private double climbWithinWorld(double climb) {
		int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
		for (ShipBlock block : blocks) {
			lowest = Math.min(lowest, block.relativePos().y());
			highest = Math.max(highest, block.relativePos().y());
		}
		double floor = this.level().getMinY() - lowest;
		double ceiling = this.level().getMaxY() - highest;
		double target = Math.max(floor, Math.min(ceiling, this.getY() + climb));
		return Math.max(-Math.abs(climb), Math.min(Math.abs(climb), target - this.getY()));
	}

	private void warp(double x, double z, LongSet others) {
		if (x == 0 && z == 0) return;
		ShipPose hauled = new ShipPose(helmX + x, this.getY(), helmZ + z, yawRadians);
		if (!collision.clearForMob(this.level(), hauled, others) || !withinWaters(hauled)) return;
		helmX += x;
		helmZ += z;
	}

	/** A move tried against the world. With a mob at the helm, stopped by whatever a player's hull would have broken through. */
	private ShipCollision.Move tryMove(ShipPose moved, LongSet others) {
		if (pilot == null) return collision.checkMove(this.level(), moved, others, ram);
		if (!collision.clearForMob(this.level(), moved, others)) return new ShipCollision.Move(true, 1);
		return collision.checkMove(this.level(), moved, others, 0);
	}

	/** Set from the helm's Tonnage rating when the ship is christened. */
	public void setCapacity(int capacity) {
		this.capacity = capacity;
	}

	public BlockPos getHelmBlockPos() {
		return BlockPos.containing(helmX, this.getY(), helmZ);
	}

	public void setShipName(String name) {
		this.shipName = name;
		if (name != null && !name.isEmpty()) {
			this.setCustomName(Component.literal(name));
			this.setCustomNameVisible(true);
		}
	}

	public String getShipName() {
		return shipName;
	}

	public boolean hasShipName() {
		return shipName != null && !shipName.isEmpty();
	}

	/**
	 * Returns this ship's hull world positions where she is now.
	 * Other ships call this to check for overlap; caching avoids recomputing the
	 * same positions for every querying ship.
	 *
	 * <p>Kept by pose, not by tick. Kept by tick, a ship that ticked before this one was handed
	 * where this one stood a tick ago, a whole move astern of where she is - and two ships closing
	 * at the top speed then moved up to two moves into each other between one test and the next,
	 * enough for a one-block bow to pass clean through a one-block side. Measured from the real
	 * pose, each test is one ship's single move against where the other really is, which a move
	 * under {@link ShipConfig#MAX_SPEED} cannot jump.
	 */
	private LongSet getOrComputeHullPositions() {
		ShipPose now = pose();
		if (!now.equals(cachedHullPose) || blockLayout != cachedHullLayout) {
			cachedHullPositions = collision.getWorldHullPositions(now);
			cachedHullPose = now;
			cachedHullLayout = blockLayout;
		}
		return cachedHullPositions;
	}

	/**
	 * Gathers the combined hull world positions of all other sailing ships nearby.
	 * Used for ship-to-ship collision: ships stop when they meet, same as terrain.
	 * Computed once per tick and reused for all axis checks.
	 */
	private LongSet gatherNearbyShipHullPositions() {
		Level world = this.level();
		if (!(world instanceof ServerLevel)) return LongSets.EMPTY_SET;

		double searchRange = ShipConfig.SHIP_OVERLAP_SEARCH_RANGE;
		AABB searchBox = new AABB(
			helmX - searchRange, this.getY() - 20, helmZ - searchRange,
			helmX + searchRange, this.getY() + 20, helmZ + searchRange);

		List<MultiBlockShipEntity> nearbyShips = world.getEntities(
			EntityTypeTest.forClass(MultiBlockShipEntity.class), searchBox,
			other -> other != this && other.state == ShipState.SAILING);

		if (nearbyShips.isEmpty()) return LongSets.EMPTY_SET;
		if (nearbyShips.size() == 1) return nearbyShips.get(0).getOrComputeHullPositions();

		LongSet positions = new LongOpenHashSet();
		for (MultiBlockShipEntity other : nearbyShips) {
			positions.addAll(other.getOrComputeHullPositions());
		}
		return positions;
	}

	/**
	 * A docked ship with no helm left is a ghost, so it lets go.
	 *
	 * <p>The helm is the whole of a docked ship's interface: mounting looks for a ship whose helm
	 * position is the block you clicked, and there is no other way to reach one. Destroy that block
	 * and the entity remained, holding title to every block of the hull - unsteerable, because
	 * nothing could be clicked to steer it, and unchristenable, because christening refuses blocks
	 * another ship already owns. The hull became permanently inert: not a ship, and not free to
	 * become one either.
	 *
	 * <p>Discarding while DOCKED leaves the blocks exactly where they stand - they are real world
	 * blocks, not the virtual ones a sailing ship carries - so this gives the hull back rather than
	 * taking it away. Build a new helm and christen it again.
	 */
	private void checkHelmSurvives() {
		if (!(this.level() instanceof ServerLevel world)) return;
		if (++ticksSinceHelmCheck < ShipConfig.DOCKED_HELM_CHECK_INTERVAL) return;
		ticksSinceHelmCheck = 0;

		BlockPos helmPos = getHelmBlockPos();
		// Only where the answer is knowable. An unloaded chunk has no block to ask about, and
		// "absent" is the wrong reading of "not here right now".
		if (!Land.here(world, helmPos)) return;
		if (world.getBlockState(helmPos).getBlock() instanceof HelmBlock) return;

		LOGGER.info("Docked ship '{}' has lost its helm at {}; releasing its {} blocks",
			shipName != null ? shipName : "unnamed", helmPos, blocks.size());
		this.discard();
	}

	/**
	 * Unloaded with her chunk, or gone to another dimension, while at sea: her stretch is handed
	 * back. She is saved as sailing and docks wherever she next loads.
	 */
	@Override
	public void onRemoval(RemovalReason reason) {
		super.onRemoval(reason);
		ShipLeads.letGo(this);
		if (hold != null) {
			try {
				justfatlard.big_boats.ship.sea.AtSea.close(hold);
			} catch (RuntimeException e) {
				LOGGER.error("Failed handing back a ship's stretch at sea as she was removed", e);
			} finally {
				hold = null;
			}
		}
	}

	@Override
	public void remove(RemovalReason reason) {
		// If the ship is not fully docked, place blocks back in the world; without this,
		// /kill or entity removal permanently destroys all ship blocks.
		// SAILING: blocks are virtual, dock restores them.
		// UNDOCKING: blocks are being removed mid-transition.
		// DOCKING: dock() is on the call stack and finishes via try-finally; the call
		//   here hits the reentry guard and is a no-op.
		if (state != ShipState.DOCKED
				&& !blocks.isEmpty() && this.level() instanceof ServerLevel) {
			LOGGER.info("Ship removed while {} — force-docking to preserve {} blocks", state, blocks.size());
			dock();
		}

		super.remove(reason);

		// Pandorical does not auto-despawn structures on entity removal; despawn explicitly
		// to avoid leaking server-side structure state.
		if (structure != null) {
			structure.despawn();
		}

		// Idempotent; safe even if dock/undock already handled these
		children.discardAll();
		// Otherwise the cushions stay exempt from the ground check for the rest of the session,
		// held by a ship that no longer exists.
		seats.release();

		if (this.level() instanceof ServerLevel serverWorld) {
			lighting.remove(serverWorld);
		}
	}
}
