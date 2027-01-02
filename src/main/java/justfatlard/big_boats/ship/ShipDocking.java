package justfatlard.big_boats.ship;

import justfatlard.big_boats.integration.DyedChestPaint;
import justfatlard.big_boats.mixin.BlockAttachedEntityAccessor;
import justfatlard.big_boats.mixin.HangingEntityAccessor;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.big_boats.util.ShipBlockNbtUtil;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.serialization.Codec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles world-mutation operations for the ship dock/undock lifecycle.
 *
 * <p>Owns {@code dockedBlockPositions} and {@code decorations} state.
 * Places/removes real blocks in the world, captures/restores decoration entities
 * (item frames, paintings), and salvages obstructed blocks as items.</p>
 *
 * <p>MultiBlockShipEntity orchestrates the state machine and coordinates other
 * delegates (physics, collision, lighting, display). This class handles the
 * block-level world mutations that those delegates don't own.</p>
 */
public class ShipDocking {
	private static final Logger LOGGER = LoggerFactory.getLogger(ShipDocking.class);
	static final Codec<List<ShipDecoration>> DECORATIONS_CODEC = ShipDecoration.CODEC.listOf();
	static final Codec<List<BlockPos>> BLOCK_POS_LIST_CODEC = BlockPos.CODEC.listOf();

	// IMMUTABLE SNAPSHOTS: every assignment uses List.copyOf().
	// Volatile: read by addAdditionalSaveData on the chunk-saving thread.
	private volatile List<BlockPos> dockedBlockPositions = List.of();
	private volatile List<ShipDecoration> decorations = List.of();

	/**
	 * Write a ship block without asking its neighbours what they think.
	 *
	 * <p>A ship goes up and comes down one block at a time, so for most of both operations it is a
	 * half-built structure - and {@code UPDATE_ALL}, which is what both used to pass, invites every
	 * neighbour to react to that half-built state. Anything that needs something under it does
	 * react: a carpet laid before its floor arrives, or left standing when its floor is taken away,
	 * decides it has no support and pops off as an item. Rugs, torches, ladders, signs, rails,
	 * buttons, pressure plates, banners - the entire class of block that makes a hull look lived in
	 * was falling on the deck every time the ship set sail, and the ship sailed off without it.
	 *
	 * <p>{@code UPDATE_KNOWN_SHAPE} is the flag that says "I know what I am doing, do not re-derive
	 * shapes" - the same one structure placement and pistons use for the same reason.
	 */
	private static final int STRUCTURE_WRITE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	/** As above, and the block being cleared is kept by the ship rather than dropped. */
	private static final int STRUCTURE_CLEAR =
		Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

	/**
	 * Empty the sea out of the ship's dry space.
	 *
	 * <p>A ship displaces nothing while it is sailing: its blocks are not in the world, so the
	 * water it left simply closes over the space. Docking puts back the hull and only the hull, so
	 * a hold or a cabin comes back full to the waterline - source blocks standing inside the ship,
	 * which is not a leak anyone can find or plug.
	 *
	 * <p>What is drained is what she kept dry at sea, {@link DrySpace}: the space below the water
	 * the sea outside cannot get into. That is what keeps this from draining the pond a ship
	 * happens to be moored in. Where no water stands around her, none came in and nothing is drained.
	 */
	private static void bailOut(ServerLevel world, List<BlockPos> shipPositions) {
		if (shipPositions.isEmpty()) return;

		BlockPos first = shipPositions.get(0);
		int minX = first.getX(), minY = first.getY(), minZ = first.getZ();
		int maxX = minX, maxY = minY, maxZ = minZ;
		for (BlockPos pos : shipPositions) {
			minX = Math.min(minX, pos.getX()); maxX = Math.max(maxX, pos.getX());
			minY = Math.min(minY, pos.getY()); maxY = Math.max(maxY, pos.getY());
			minZ = Math.min(minZ, pos.getZ()); maxZ = Math.max(maxZ, pos.getZ());
		}
		java.util.OptionalInt waterline = DrySpace.waterline(world, minX, minY, minZ, maxX, maxY, maxZ);
		if (waterline.isEmpty()) return;

		Set<BlockPos> hull = new HashSet<>(shipPositions);
		int bailed = 0;
		for (BlockPos pos : DrySpace.of(hull, waterline.getAsInt())) {
			if (hull.contains(pos) || world.getBlockState(pos).getFluidState().isEmpty()) continue;
			world.setBlock(pos, Blocks.AIR.defaultBlockState(), STRUCTURE_CLEAR);
			bailed++;
		}

		if (bailed > 0) LOGGER.debug("Bailed {} block(s) of water out of the ship", bailed);
	}

	/**
	 * Let the world react, once the structure is whole.
	 *
	 * <p>The updates suppressed above are not unwanted, only premature: water still has to flow
	 * into the hole a departing hull leaves, and redstone still has to notice a lever that arrived.
	 * Run after the last block is written, every neighbour is reacting to the finished state, and
	 * nothing is left half-supported to fall.
	 */
	private static void settle(ServerLevel world, List<BlockPos> positions) {
		for (BlockPos pos : positions) {
			world.updateNeighborsAt(pos, world.getBlockState(pos).getBlock(), null);
		}
	}

	/**
	 * Knock down a pile the ship had no room to take, now that the deck it lay on has gone.
	 *
	 * <p>The hull comes out without shape updates (see {@link #STRUCTURE_CLEAR}), and the
	 * neighbour updates {@link #settle} sends after are not what a pile listens to: snow, and
	 * every pile built like it, checks its footing only when the shape beside it changes. So one
	 * left out of the ship was left standing on nothing at the mooring, in the middle of the hull
	 * she was drawn as, and was still there, in the way of her own blocks, when she came back.
	 * Ordinarily a pile on the deck sails with her ({@code FloodFillDetector.detect}); this is for
	 * one that would have taken her past what her helm holds.
	 */
	private static void dropLeftBehind(ServerLevel world, List<BlockPos> hull) {
		for (BlockPos pos : hull) {
			BlockPos above = pos.above();
			BlockState state = world.getBlockState(above);
			if (ShipBlockUtils.ridesOnShip(state) && !state.canSurvive(world, above)) {
				world.destroyBlock(above, true);
			}
		}
	}

	/**
	 * Records world positions of all blocks after christening.
	 */
	public void recordPositions(List<ShipBlock> blocks, BlockPos helmPos) {
		List<BlockPos> positions = new ArrayList<>();
		for (ShipBlock block : blocks) {
			positions.add(helmPos.offset(
				block.relativePos().x(),
				block.relativePos().y(),
				block.relativePos().z()
			));
		}
		dockedBlockPositions = List.copyOf(positions);
	}

	/**
	 * Places ship blocks back into the world. Returns dock statistics.
	 */
	public DockStats placeBlocks(ServerLevel world, List<ShipBlock> blocks,
								  double helmX, double helmY, double helmZ,
								  ShipBlockUtils.SnappedRotation snap, UUID ship) {
		int cos = snap.cos();
		int sin = snap.sin();
		net.minecraft.world.level.block.Rotation blockRotation = ShipBlockUtils.yawToBlockRotation(snap.yawDegrees());

		List<BlockPos> newDockedPositions = new ArrayList<>();
		List<RelativeBlockPos> salvaged = new ArrayList<>();
		int blockedCount = 0;
		int lostBlockEntities = 0;

		for (ShipBlock block : blocks) {
			BlockPos worldPos = ShipBlockUtils.relativeToWorld(block.relativePos(), helmX, helmY, helmZ, cos, sin);
			BlockState rotatedState = block.blockState().rotate(blockRotation);
			BlockState existing = world.getBlockState(worldPos);

			// What the hull sails through without stopping - kelp, grass, chorus, a drift of snow, a pile
			// left lying where she moored - is cleared for her, the same as it is at sea. Treated
			// as an obstruction, it pushed one of her own blocks out instead: a railing that came
			// round onto the pile left behind on the deck was handed back as an item, and she lost
			// it to something she would have sailed straight through.
			//
			// Dropped and written over rather than destroyed: destroying is a block update with
			// the hull half placed around it, which is the thing STRUCTURE_WRITE is there to avoid.
			if (!existing.isAir() && !existing.liquid()
					&& (ShipBlockUtils.isBreakableByShip(existing) || ShipBlockUtils.isWildGrowth(existing))) {
				Block.dropResources(existing, world, worldPos, world.getBlockEntity(worldPos));
				existing = Blocks.AIR.defaultBlockState();
			}

			if (existing.isAir() || existing.liquid()) {
				world.setBlock(worldPos, rotatedState, STRUCTURE_WRITE);
				newDockedPositions.add(worldPos);
				if (rotatedState.is(Blocks.LODESTONE)) Lodestones.laid(world, ship, block.relativePos(), worldPos);

				block.paint().ifPresent(colour -> DyedChestPaint.lay(world, worldPos, colour));
				justfatlard.big_boats.integration.LockCarry.lay(world, worldPos, rotatedState, block.lock().orElse(null));
				block.glue().ifPresent(glue -> justfatlard.big_boats.integration.GlueAboard.lay(world, worldPos, glue));

				if (block.hasBlockEntityData()) {
					CompoundTag savedNbt = block.blockEntityData().get();
					BlockEntity restored = BlockEntity.loadStatic(worldPos, rotatedState, savedNbt, world.registryAccess());
					if (restored != null) {
						world.setBlockEntity(restored);
						// Verify the block entity was actually added: setBlockEntity can fail
						// silently if a block entity already exists at that position
						if (world.getBlockEntity(worldPos) == null) {
							LOGGER.warn("Block entity at {} was not added to world — salvaging contents", worldPos);
							salvageBlockEntityContents(world, savedNbt, worldPos);
							lostBlockEntities++;
						}
					} else {
						LOGGER.warn("Failed to restore block entity at {} for state {} — salvaging contents", worldPos, rotatedState);
						salvageBlockEntityContents(world, savedNbt, worldPos);
						lostBlockEntities++;
					}
				}
			} else {
				salvageObstructedBlock(world, block, worldPos);
				if (rotatedState.getBlock() instanceof net.minecraft.world.level.block.SkullBlock) {
					block.lock().ifPresent(head -> justfatlard.big_boats.integration.HeadsAboard.spill(world, worldPos, head));
				}
				salvaged.add(block.relativePos());
				if (rotatedState.is(Blocks.LODESTONE)) Lodestones.lost(world, ship, block.relativePos());
				// A painted chest that cannot be set down comes apart into a chest and its dye,
				// which is what breaking one does. The colour was taken off its old position when
				// the ship sailed, so without this the dye is simply gone.
				block.paint().ifPresent(colour -> DyedChestPaint.refund(world, worldPos, colour));
				blockedCount++;
			}
		}

		bailOut(world, newDockedPositions);
		settle(world, newDockedPositions);

		dockedBlockPositions = List.copyOf(newDockedPositions);
		LOGGER.debug("Dock placed {} blocks, {} obstructed, {} lost block entities",
			newDockedPositions.size(), blockedCount, lostBlockEntities);

		return new DockStats(newDockedPositions.size(), blockedCount, lostBlockEntities, List.copyOf(salvaged));
	}

	public void restoreDecorations(ServerLevel world, double helmX, double helmY, double helmZ,
									ShipBlockUtils.SnappedRotation snap) {
		if (decorations.isEmpty()) return;

		int cos = snap.cos();
		int sin = snap.sin();
		net.minecraft.world.level.block.Rotation blockRotation = ShipBlockUtils.yawToBlockRotation(snap.yawDegrees());

		for (ShipDecoration decoration : decorations) {
			BlockPos worldAttachPos = ShipBlockUtils.relativeToWorld(
				decoration.attachmentPos(), helmX, helmY, helmZ, cos, sin);
			Direction worldFacing = blockRotation.rotate(decoration.facing());

			CompoundTag nbt = decoration.entityNbt().copy();
			nbt.remove("UUID");

			// Reconstruct the entity at its OLD (docked) attachment position/facing exactly as
			// captured, then reposition it via accessor mixins rather than patching raw NBT
			// tags: the item frame/painting NBT format (tag names, facing encoding) isn't
			// stable across mapping/version changes, but the public entity object always is.
			Entity loaded = EntityType.loadEntityRecursive(nbt, world,
				new EntitySpawnRequest(EntitySpawnReason.LOAD, false), entity -> {
					entity.setUUID(UUID.randomUUID());
					if (entity instanceof HangingEntity hanging) {
						((BlockAttachedEntityAccessor) hanging).setAttachedPos(worldAttachPos);
						((HangingEntityAccessor) hanging).invokeSetDirection(worldFacing);
						((HangingEntityAccessor) hanging).invokeRecalculateBoundingBox();
					}
					return entity;
				});
			if (loaded != null) {
				world.addFreshEntity(loaded);
			}
		}
		LOGGER.debug("Restored {} decoration entities", decorations.size());
		decorations = List.of();
	}

	/**
	 * Captures decoration entities and removes ship blocks from the world.
	 * Returns updated block list with fresh block entity data.
	 *
	 * @param posToBlockIndex mapping from world position to block index (caller computes this)
	 */
	public List<ShipBlock> removeBlocks(ServerLevel world, List<ShipBlock> blocks,
										 double helmX, double helmY, double helmZ,
										 ShipBlockUtils.SnappedRotation snap,
										 Map<BlockPos, Integer> posToBlockIndex,
										 ShipSeats seats, UUID ship) {
		int cos = snap.cos();
		int sin = snap.sin();
		net.minecraft.world.level.block.Rotation inverseRotation = ShipBlockUtils.yawToBlockRotation(-snap.yawDegrees());

		if (dockedBlockPositions.isEmpty()) {
			dockedBlockPositions = List.copyOf(posToBlockIndex.keySet());
		}

		captureDecorations(world, posToBlockIndex, helmX, helmY, helmZ, cos, sin, inverseRotation,
			seats, new ShipPose(helmX, helmY, helmZ, snap.yawRadians()));

		// Save block entity data and remove all placed blocks.
		// Build mutable working copy, then return as immutable snapshot.
		List<ShipBlock> updatedBlocks = new ArrayList<>(blocks);
		Set<BlockPos> seaWater = Soaked.bySea(world, dockedBlockPositions);
		for (BlockPos pos : dockedBlockPositions) {
			if (posToBlockIndex.containsKey(pos)) {
				// Paint first, while the chest is still standing at the position its colour is
				// filed under. A moment later it is air and there is nothing left to ask.
				String paint = DyedChestPaint.lift(world, pos);
				if (paint != null) {
					Integer painted = posToBlockIndex.get(pos);
					if (painted != null) {
						updatedBlocks.set(painted, updatedBlocks.get(painted).withPaint(paint));
					}
				}
				// Its lock goes with it too, lifted while the chest or door still stands here to lift it
				// from; and one with none now carries none, though it had one the last time she sailed.
				net.minecraft.nbt.CompoundTag lock = justfatlard.big_boats.integration.LockCarry.lift(world, pos, world.getBlockState(pos));
				Integer locked = posToBlockIndex.get(pos);
				if (locked != null) updatedBlocks.set(locked, updatedBlocks.get(locked).withLock(lock)
					.withGlue(justfatlard.big_boats.integration.GlueAboard.lift(world, pos)));

				// Her state as it stands now, not as it stood at her christening: a breeze rod bound
				// into the helm while she lay moored, or a door left open, sails and docks as it is.
				BlockState standing = world.getBlockState(pos);
				if (seaWater.contains(pos)) standing = Soaked.dry(standing);
				if (locked != null && !standing.isAir()) {
					updatedBlocks.set(locked, updatedBlocks.get(locked).withState(standing.rotate(inverseRotation)));
				}

				if (standing.is(Blocks.LODESTONE)) Lodestones.lifted(world, ship, blocks.get(posToBlockIndex.get(pos)).relativePos(), pos);

				BlockEntity blockEntity = world.getBlockEntity(pos);
				if (blockEntity != null) {
					Integer blockIndex = posToBlockIndex.get(pos);
					if (blockIndex != null) {
						TagValueOutput output = ShipBlockNbtUtil.newOutput(world);
						blockEntity.saveWithId(output);
						CompoundTag nbt = output.buildResult();
						ShipBlock oldBlock = updatedBlocks.get(blockIndex);
						updatedBlocks.set(blockIndex, oldBlock.withBlockEntityData(nbt));
					}
					if (blockEntity instanceof Container container) {
						container.clearContent();
					}
					world.removeBlockEntity(pos);
				}
				world.setBlock(pos, Blocks.AIR.defaultBlockState(), STRUCTURE_CLEAR);
			}
		}

		settle(world, dockedBlockPositions);
		dropLeftBehind(world, dockedBlockPositions);
		dockedBlockPositions = List.of();
		return List.copyOf(updatedBlocks);
	}

	private void captureDecorations(ServerLevel world, Map<BlockPos, Integer> posToBlockIndex,
									 double helmX, double helmY, double helmZ,
									 int cos, int sin, net.minecraft.world.level.block.Rotation inverseRotation,
									 ShipSeats seats, ShipPose pose) {
		// Build bounding box from block positions
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (BlockPos pos : posToBlockIndex.keySet()) {
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX() + 1);
			maxY = Math.max(maxY, pos.getY() + 1);
			maxZ = Math.max(maxZ, pos.getZ() + 1);
		}
		AABB searchBox = new AABB(minX - 1, minY - 1, minZ - 1, maxX + 1, maxY + 1, maxZ + 1);

		List<ShipDecoration> capturedDecorations = new ArrayList<>();

		for (BlockAttachedEntity attachedEntity : world.getEntities(
				net.minecraft.world.level.entity.EntityTypeTest.forClass(BlockAttachedEntity.class),
				searchBox, e -> !e.isRemoved())) {
			if (attachedEntity instanceof net.minecraft.world.entity.decoration.Cushion cushion) {
				// Furniture, not decoration. Everything else here is saved to NBT and deleted for
				// the voyage; a cushion is something you sit on, so it sails with the ship as
				// itself - see ShipSeats. Hers if it lies on her, not if it lies beside her: one on
				// a pier alongside would hang off her side all voyage and drop when she docked.
				if (ShipSeats.restsOn(posToBlockIndex.keySet(), cushion.position(), cushion.getBbWidth() / 2 - 0.01)) {
					seats.take(cushion, pose);
				}
				continue;
			}

			BlockPos attachedPos = attachedEntity.getPos();
			// Check attached pos AND all neighbors: getPos() returns the
			// air block the entity occupies, not the support block behind it
			boolean attachedToShip = posToBlockIndex.containsKey(attachedPos);
			if (!attachedToShip) {
				for (Direction dir : Direction.values()) {
					if (posToBlockIndex.containsKey(attachedPos.relative(dir))) {
						attachedToShip = true;
						break;
					}
				}
			}
			if (attachedToShip) {
				int worldDeltaX = attachedPos.getX() - (int) Math.floor(helmX);
				int worldDeltaY = attachedPos.getY() - (int) Math.floor(helmY);
				int worldDeltaZ = attachedPos.getZ() - (int) Math.floor(helmZ);
				var localPos = ShipBlockUtils.worldToRelative(worldDeltaX, worldDeltaY, worldDeltaZ, cos, sin);
				Direction localFacing = inverseRotation.rotate(attachedEntity.getDirection());

				TagValueOutput writeView = ShipBlockNbtUtil.newOutput(world);
				attachedEntity.save(writeView);
				CompoundTag nbt = writeView.buildResult();
				capturedDecorations.add(new ShipDecoration(localPos, localFacing, nbt));
				attachedEntity.discard();
			}
		}
		decorations = List.copyOf(capturedDecorations);
		if (!decorations.isEmpty()) {
			LOGGER.debug("Captured {} decoration entities", decorations.size());
		}
	}

	/** A docked ship that has grown owns the ground its new blocks stand on. */
	public void addDockedPositions(List<BlockPos> newPositions) {
		List<BlockPos> updated = new ArrayList<>(dockedBlockPositions);
		updated.addAll(newPositions);
		dockedBlockPositions = List.copyOf(updated);
	}

	// --- Salvage helpers ---

	private void salvageObstructedBlock(ServerLevel world, ShipBlock block, BlockPos worldPos) {
		Item blockItem = block.blockState().getBlock().asItem();
		if (blockItem != null && blockItem != Items.AIR) {
			ItemStack stack = new ItemStack(blockItem);
			if (block.hasBlockEntityData()) {
				if (!applyBlockEntityToStack(stack, block.blockEntityData().get())) {
					salvageBlockEntityContents(world, block.blockEntityData().get(), worldPos);
				}
			}
			world.addFreshEntity(new ItemEntity(world,
				worldPos.getX() + 0.5, worldPos.getY() + 1, worldPos.getZ() + 0.5, stack));
		} else if (block.hasBlockEntityData()) {
			salvageBlockEntityContents(world, block.blockEntityData().get(), worldPos);
		}
	}

	private boolean applyBlockEntityToStack(ItemStack stack, CompoundTag nbt) {
		return nbt.getString("id").map(idStr ->
			BuiltInRegistries.BLOCK_ENTITY_TYPE.get(Identifier.parse(idStr))
				.map(beTypeRef -> {
					CompoundTag dataNbt = nbt.copy();
					dataNbt.remove("id");
					dataNbt.remove("x");
					dataNbt.remove("y");
					dataNbt.remove("z");
					stack.set(DataComponents.BLOCK_ENTITY_DATA,
						TypedEntityData.of(beTypeRef.value(), dataNbt));
					return true;
				}).orElse(false)
		).orElse(false);
	}

	private void salvageBlockEntityContents(ServerLevel world, CompoundTag nbt, BlockPos worldPos) {
		nbt.getList("Items").ifPresent(itemsNbt -> {
			for (int j = 0; j < itemsNbt.size(); j++) {
				itemsNbt.getCompound(j).ifPresent(itemNbt -> {
					ItemStack.CODEC.parse(world.registryAccess().createSerializationContext(NbtOps.INSTANCE), itemNbt)
						.result().ifPresent(stack -> {
							if (!stack.isEmpty()) {
								world.addFreshEntity(new ItemEntity(world,
									worldPos.getX() + 0.5, worldPos.getY() + 1, worldPos.getZ() + 0.5, stack));
							}
						});
				});
			}
		});
	}

	// --- Getters ---

	public List<BlockPos> getDockedBlockPositions() {
		return dockedBlockPositions;
	}

	public List<ShipDecoration> getDecorations() {
		return decorations;
	}

	public boolean hasDockedPositions() {
		return !dockedBlockPositions.isEmpty();
	}

	// --- Serialization ---

	public void loadState(List<BlockPos> positions, List<ShipDecoration> decos) {
		this.dockedBlockPositions = List.copyOf(positions);
		this.decorations = List.copyOf(decos);
	}

	// --- Result record ---

	/**
	 * @param salvaged the blocks handed back as dropped items because their cell was occupied.
	 *                 The ship must let these go: they have been paid out once, and a ship that
	 *                 keeps them in its manifest places them again at the next clear dock, which
	 *                 is one cobblestone per duplicated block for anyone who notices.
	 */
	public record DockStats(int placed, int obstructed, int lostBlockEntities,
							List<RelativeBlockPos> salvaged) {}
}
