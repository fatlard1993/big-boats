package justfatlard.big_boats;

import justfatlard.big_boats.block.HelmBlock;
import justfatlard.big_boats.detection.DetectionResult;
import justfatlard.big_boats.detection.FloodFillDetector;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.ship.ShipConfig;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Throwable christening bottle projectile.
 * When it hits a valid ship (helm block with connected solid blocks),
 * it christens the ship. Otherwise, it returns to item form with an error message.
 *
 * <p>Rendered to Pandorical clients as a normal thrown item via
 * {@code PandoricalApi.registerEntityRenderer(..., "thrown_item")}; see
 * {@link BigBoats#onInitialize}.</p>
 */
public class ChristeningBottleEntity extends ThrowableItemProjectile {
	private static final Logger LOGGER = LoggerFactory.getLogger(ChristeningBottleEntity.class);

	public ChristeningBottleEntity(EntityType<? extends ThrowableItemProjectile> entityType, Level world) {
		super(entityType, world);
	}

	public ChristeningBottleEntity(Level world, LivingEntity owner, ItemStack stack) {
		super(BigBoats.CHRISTENING_BOTTLE_ENTITY_TYPE, owner, world, stack);
	}

	public ChristeningBottleEntity(Level world, double x, double y, double z, ItemStack stack) {
		super(BigBoats.CHRISTENING_BOTTLE_ENTITY_TYPE, x, y, z, world, stack);
	}

	@Override
	protected Item getDefaultItem() {
		return BigBoats.CHRISTENING_BOTTLE;
	}

	@Override
	protected void onHit(HitResult hitResult) {
		super.onHit(hitResult);

		Level world = this.level();
		if (world.isClientSide()) {
			return;
		}

		ServerLevel serverWorld = (ServerLevel) world;
		BlockPos targetPos;

		if (hitResult instanceof BlockHitResult blockHit) {
			targetPos = blockHit.getBlockPos();
		} else if (hitResult instanceof EntityHitResult entityHit) {
			targetPos = entityHit.getEntity().blockPosition();
		} else {
			failChristening(serverWorld, this.blockPosition(), "Missed target");
			return;
		}

		FloodFillDetector.Search helmSearch = findHelmInStructure(world, targetPos);
		BlockPos helmPos = helmSearch.found();

		if (helmPos == null) {
			// A search that gave up was walking something bigger than any ship is ever counted, so
			// whatever helm is in there, the answer is the same.
			failChristening(serverWorld, targetPos, helmSearch.gaveUp()
				? new DetectionResult.TooLarge(ShipConfig.MAX_BLOCKS, ShipConfig.SIZE_REPORT_LIMIT + 1).message()
				: "No helm block found - build a ship with a helm!");
			return;
		}

		BlockState helmState = world.getBlockState(helmPos);
		Direction helmFacing = helmState.getValue(HelmBlock.FACING);

		// What this particular helm can hold together, not what the mod can: a plain helm is rated
		// for a boat, and Tonnage is what buys a ship.
		int capacity = justfatlard.big_boats.block.HelmBlock.capacityAt(world, helmPos);
		DetectionResult result = FloodFillDetector.detect(world, helmPos, capacity);

		if (!(result instanceof DetectionResult.Success success)) {
			String reason = result instanceof DetectionResult.Failure failure
				? failure.message() : "Detection failed";
			failChristening(serverWorld, targetPos, reason);
			return;
		}

		// Check if any detected block overlaps with an existing ship
		Set<BlockPos> shipPositions = new HashSet<>();
		for (ShipBlock block : success.blocks()) {
			shipPositions.add(block.relativePos().toWorldPos(helmPos));
		}
		for (MultiBlockShipEntity existingShip : serverWorld.getEntities(
				EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(helmPos).inflate(ShipConfig.SHIP_OVERLAP_SEARCH_RANGE),
				MultiBlockShipEntity::isDocked)) {
			for (BlockPos existingPos : existingShip.getDockedBlockPositions()) {
				if (shipPositions.contains(existingPos)) {
					failChristening(serverWorld, targetPos, "These blocks are already part of a ship!");
					return;
				}
			}
		}
		var groundingResult = FloodFillDetector.detectGrounding(
			serverWorld, shipPositions, success.blockCount(), capacity, helmPos);
		if (!groundingResult.canUndock()) {
			failChristening(serverWorld, targetPos, "Ship is connected to land - disconnect it first!");
			return;
		}

		LOGGER.info("Christening ship at {} with {} blocks", helmPos, success.blockCount());
		successChristening(serverWorld, helmPos, helmFacing, success);
	}

	/**
	 * Searches for a helm block by BFS through connected ship-eligible blocks.
	 * This allows hitting any part of the ship structure to christen it.
	 */
	private FloodFillDetector.Search findHelmInStructure(Level world, BlockPos pos) {
		if (pos == null) {
			return new FloodFillDetector.Search(null, false);
		}

		BlockState hitState = world.getBlockState(pos);
		if (hitState.getBlock() instanceof HelmBlock) {
			return new FloodFillDetector.Search(pos, false);
		}

		// If hit block isn't a valid ship block, check adjacent positions for a starting point
		BlockPos startPos = null;
		if (ShipBlockUtils.isShipEligible(hitState)) {
			startPos = pos;
		} else {
			for (Direction dir : Direction.values()) {
				BlockPos adjacent = pos.relative(dir);
				BlockState adjacentState = world.getBlockState(adjacent);
				if (adjacentState.getBlock() instanceof HelmBlock) {
					return new FloodFillDetector.Search(adjacent, false);
				}
				if (ShipBlockUtils.isShipEligible(adjacentState)) {
					startPos = adjacent;
					break;
				}
			}
		}

		if (startPos == null) {
			return new FloodFillDetector.Search(null, false);
		}

		return FloodFillDetector.findBlock(world, startPos, state -> state.getBlock() instanceof HelmBlock);
	}

	/**
	 * Called when christening fails: drops the bottle and notifies the player.
	 */
	private void failChristening(ServerLevel world, BlockPos pos, String errorMessage) {
		world.playSound(
			null,
			this.getX(), this.getY(), this.getZ(),
			SoundEvents.GLASS.breakSound().orElseThrow().value(),
			SoundSource.PLAYERS,
			1.0F, 0.8F
		);

		world.sendParticles(
			ParticleTypes.SMOKE,
			this.getX(), this.getY(), this.getZ(),
			10, 0.2, 0.2, 0.2, 0.02
		);

		// The stack, not a fresh item: a bottle someone took the trouble to name is the same
		// bottle after a miss, and dropping a bare item quietly threw the name away.
		this.spawnAtLocation(world, this.getItem().copy());

		LOGGER.debug("Christening failed at {}: {}", pos, errorMessage);

		if (this.getOwner() instanceof ServerPlayer player) {
			player.sendSystemMessage(
				Component.translatable("big-boats.christening.fail", errorMessage)
					.withStyle(ChatFormatting.RED),
				false
			);
		}

		this.discard();
	}

	/** The most blocks of a hull that sparkle when it is christened; a bigger hull sparkles every so many. */
	private static final int MOST_SPARKLES = 256;

	/** How near a player has to be to see a sparkle, as vanilla's own particle range. */
	private static final double SEEN_WITHIN = 32.0;

	/**
	 * The whole hull sparkling at once, sent to each player as one bundle.
	 *
	 * <p>Once a packet per block, which for a big ship was a couple of thousand packets to
	 * everyone nearby in a single tick. Now at most {@link #MOST_SPARKLES} blocks, spread evenly
	 * over the hull and each scattering a little wider for the ones it stands in for, so a big
	 * ship still lights up end to end.
	 */
	private static void sparkle(ServerLevel world, BlockPos helmPos, List<ShipBlock> blocks) {
		if (blocks.isEmpty()) return;
		int every = Math.max(1, (blocks.size() + MOST_SPARKLES - 1) / MOST_SPARKLES);
		float spread = (float) Math.min(0.9, 0.3 * Math.sqrt(every));
		List<Vec3> at = new ArrayList<>();
		for (int i = 0; i < blocks.size(); i += every) {
			at.add(Vec3.atCenterOf(blocks.get(i).relativePos().toWorldPos(helmPos)));
		}
		for (ServerPlayer player : world.players()) {
			List<Packet<? super ClientGamePacketListener>> motes = new ArrayList<>();
			for (Vec3 spot : at) {
				if (!player.position().closerThan(spot, SEEN_WITHIN)) continue;
				motes.add(new ClientboundLevelParticlesPacket(ParticleTypes.HAPPY_VILLAGER,
					false, false, spot.x, spot.y, spot.z, spread, spread, spread, 0F, 3));
			}
			if (!motes.isEmpty()) player.connection.send(new ClientboundBundlePacket(motes));
		}
	}

	/**
	 * Called when christening succeeds: converts the structure to a ship entity.
	 */
	private void successChristening(ServerLevel world, BlockPos helmPos, Direction helmFacing, DetectionResult.Success result) {
		world.playSound(
			null,
			helmPos.getX() + 0.5, helmPos.getY() + 0.5, helmPos.getZ() + 0.5,
			SoundEvents.SPLASH_POTION_BREAK,
			SoundSource.PLAYERS,
			1.0F, 1.0F
		);

		world.playSound(
			null,
			helmPos.getX() + 0.5, helmPos.getY() + 0.5, helmPos.getZ() + 0.5,
			SoundEvents.PLAYER_LEVELUP,
			SoundSource.PLAYERS,
			0.5F, 1.2F
		);

		sparkle(world, helmPos, result.blocks());

		// Spawn the multi-block ship entity at helm block corner
		MultiBlockShipEntity ship = new MultiBlockShipEntity(
			world,
			helmPos.getX(),
			helmPos.getY(),
			helmPos.getZ(),
			result.blocks(),
			helmFacing
		);
		ship.setCapacity(justfatlard.big_boats.block.HelmBlock.capacityAt(world, helmPos));
		ship.readHelm(world, helmPos);
		if (this.getOwner() instanceof ServerPlayer christener) {
			// Owned from the first moment, and unlocked until its owner says otherwise: the lock
			// has somebody to belong to without changing who can sail it.
			ship.setLock(justfatlard.big_boats.ship.ShipLock
				.of(christener.getUUID(), christener.getGameProfile().name())
				.published(true));
		}

		// Transfer custom name from christening bottle to ship
		ItemStack bottleStack = this.getItem();
		String shipName = null;
		if (bottleStack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) {
			Component customName = bottleStack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
			if (customName != null) {
				shipName = customName.getString();
				ship.setShipName(shipName);
			}
		}

		// Initialize ship BEFORE spawning to prevent tick() firing on uninitialized state
		ship.initializeShip(helmPos);
		world.addFreshEntity(ship);

		if (this.getOwner() instanceof ServerPlayer player) {
			Component message = shipName != null
				? Component.translatable("big-boats.christening.success_named", shipName, result.blockCount())
				: Component.translatable("big-boats.christening.success", result.blockCount());
			player.sendSystemMessage(message.copy().withStyle(ChatFormatting.GREEN), false);
		}

		this.discard();
	}
}
