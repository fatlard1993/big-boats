package justfatlard.big_boats.block;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import java.util.List;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.ship.ShipConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The helm block is the anchor point for ship construction.
 * Players place this block on their ship structure. Throwing a Christening
 * Bottle at any part of the ship converts the connected structure into a ship entity.
 *
 * <p>Rendering (per-facing rotated model) is driven entirely by the vanilla-format
 * blockstate/model JSON synced to Pandorical clients via {@code registerModAssets};
 * see {@link justfatlard.big_boats.BigBoats#onInitialize}. Pandorical clients bake
 * the real custom block's model like any other resource pack entry.</p>
 */
public class HelmBlock extends HorizontalDirectionalBlock implements EntityBlock {
	/**
	 * The rod seating in the pedestal and the wind it holds rushing into the helm, composed on a
	 * Pandorical client from wood, a lever's click and air (assets/.../composed/windborne.json): a
	 * wind charge's burst would tell anyone in earshot a breeze or a wind charge was there.
	 */
	private static final net.minecraft.sounds.SoundEvent WINDBORNE_BOUND = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
		net.minecraft.resources.Identifier.fromNamespaceAndPath(BigBoats.MOD_ID, "windborne"));
	private static final VoxelShape OUTLINE_SHAPE = Block.box(2, 0, 2, 14, 16, 14);

	/** The custom model data string a Windborne helm item is drawn with its rod by. */
	public static final String WINDBORNE_MODEL = "windborne";

	/**
	 * A breeze rod bound into the helm, drawn as a lever standing out of its pedestal. In the
	 * state rather than the block entity because it is seen, and a ship carries her blocks' states
	 * to sea, so the rod is drawn on the helm under way as well as moored.
	 */
	public static final net.minecraft.world.level.block.state.properties.BooleanProperty WINDBORNE =
		net.minecraft.world.level.block.state.properties.BooleanProperty.create("windborne");

	public HelmBlock(Properties settings) {
		super(settings);
		this.registerDefaultState(this.getStateDefinition().any().setValue(FACING, Direction.NORTH).setValue(WINDBORNE, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, WINDBORNE);
	}

	/**
	 * A breeze rod used on the helm binds into it and makes it Windborne: her pilot can climb into
	 * the air and dive under the sea. Spent like any ingredient, once; a helm already Windborne
	 * takes the click as an ordinary one and is boarded.
	 *
	 * <p>Recorded on the helm item as the Windborne enchantment, which nothing else grants, so it
	 * shows on the tooltip and comes back with the helm when it is broken.
	 */
	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level world, BlockPos pos,
			Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
		if (!stack.is(net.minecraft.world.item.Items.BREEZE_ROD) || state.getValue(WINDBORNE)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (!(world instanceof ServerLevel serverWorld) || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS;
		}

		MultiBlockShipEntity locked = MultiBlockShipEntity.lockedDockedAt(world, pos);
		if (locked != null && !locked.permits(player.getUUID(), justfatlard.big_boats.ship.ShipLock.Use.BREAK)) {
			serverPlayer.sendSystemMessage(net.minecraft.network.chat.Component
				.translatable("big-boats.ship.locked", locked.getLock().ownerName())
				.withStyle(net.minecraft.ChatFormatting.RED), true);
			return InteractionResult.FAIL;
		}

		world.setBlock(pos, state.setValue(WINDBORNE, true), Block.UPDATE_ALL);
		stack.consume(1, player);
		serverWorld.playSound(null, pos, WINDBORNE_BOUND, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 1.0F);
		serverWorld.sendParticles(net.minecraft.core.particles.ParticleTypes.GUST,
			pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 1, 0, 0, 0, 0);
		serverPlayer.sendSystemMessage(net.minecraft.network.chat.Component
			.translatable("big-boats.helm.windborne").withStyle(net.minecraft.ChatFormatting.AQUA), true);
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
		if (!world.isClientSide() && player instanceof ServerPlayer serverPlayer) {
			// Find docked ship whose helm position matches this block
			var nearbyShips = world.getEntities(
				net.minecraft.world.level.entity.EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(pos).inflate(ShipConfig.DOCKED_HELM_SEARCH_RANGE),
				MultiBlockShipEntity::isDocked
			);

			for (var ship : nearbyShips) {
				// Verify this ship's helm is at the clicked block position
				BlockPos helmPos = ship.getHelmBlockPos();
				if (helmPos != null && helmPos.equals(pos)) {
					ship.tryMount(serverPlayer);
					return InteractionResult.SUCCESS;
				}
			}
		}
		return InteractionResult.PASS;
	}

	/**
	 * Taking the helm out disbands the ship it steered.
	 *
	 * <p>Handled at removal rather than on a break event so that it holds however the block goes -
	 * mined, exploded, washed away. The ship is only found while DOCKED, and undocking flips that
	 * state before it lifts its own blocks, so the mod pulling its helm up to set sail never reads
	 * as the helm being destroyed.
	 */
	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel world, BlockPos pos,
			boolean movedByPiston) {
		super.affectNeighborsAfterRemoval(state, world, pos, movedByPiston);

		// A piston is moving it, not breaking it: the flag exists to tell those apart, and
		// treating a push as a destruction let any redstone contraption beside a moored ship
		// delete the ship, its name and its rating while leaving the hull standing.
		if (movedByPiston) return;

		for (MultiBlockShipEntity ship : world.getEntities(
				net.minecraft.world.level.entity.EntityTypeTest.forClass(MultiBlockShipEntity.class),
				new AABB(pos).inflate(ShipConfig.DOCKED_HELM_SEARCH_RANGE),
				MultiBlockShipEntity::isDocked)) {
			BlockPos helmPos = ship.getHelmBlockPos();
			if (helmPos != null && helmPos.equals(pos)) ship.discard();
		}
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new HelmBlockEntity(pos, state);
	}

	/**
	 * Carry the helm's enchantments - Tonnage, Ram, Windborne - from the item onto the block.
	 *
	 * <p>This is the one moment the two exist together. After it the stack is gone, and a block
	 * that did not take a note here has no way to find out later what it was rated for.
	 */
	@Override
	public void setPlacedBy(Level world, BlockPos pos, BlockState state, LivingEntity placer,
			ItemStack stack) {
		super.setPlacedBy(world, pos, state, placer, stack);

		if (world.getBlockEntity(pos) instanceof HelmBlockEntity helm) {
			helm.setTonnage(tonnageOf(stack, world));
			helm.setRam(levelOf(stack, world, BigBoats.RAM));
		}
	}

	/**
	 * Give the ratings back when the helm comes up.
	 *
	 * <p>Otherwise enchanting a helm would be a one-way trade: place it once and the enchantments
	 * are spent, because the block drops the plain item its loot table names and they are simply
	 * gone. Breaking your own helm to move it is an ordinary thing to do.
	 */
	@Override
	protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
		List<ItemStack> drops = super.getDrops(state, params);

		if (!(params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof HelmBlockEntity helm)) {
			return drops;
		}

		for (ItemStack drop : drops) {
			if (!drop.is(BigBoats.HELM_ITEM)) continue;
			enchant(drop, params.getLevel(), BigBoats.TONNAGE, helm.getTonnage());
			enchant(drop, params.getLevel(), BigBoats.RAM, helm.getRam());
			enchant(drop, params.getLevel(), BigBoats.WINDBORNE, state.getValue(WINDBORNE) ? 1 : 0);
			showRod(drop, params.getLevel());
		}
		return drops;
	}

	/** What the item model reads to draw a Windborne helm's rod: it can test this component, and cannot ask which enchantments a stack carries. */
	public static void showRod(ItemStack stack, Level world) {
		if (levelOf(stack, world, BigBoats.WINDBORNE) == 0) return;
		stack.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(
			List.of(), List.of(), List.of(WINDBORNE_MODEL), List.of()));
	}

	private static void enchant(ItemStack stack, Level world, ResourceKey<Enchantment> key, int level) {
		if (level <= 0) return;
		Holder<Enchantment> holder = holder(world, key);
		if (holder != null) stack.enchant(holder, level);
	}

	/** The Tonnage level on a helm stack, or 0 when it carries none. */
	public static int tonnageOf(ItemStack stack, Level world) {
		return levelOf(stack, world, BigBoats.TONNAGE);
	}

	/** The level of one of the helm's enchantments on a stack, or 0 when it carries none. */
	public static int levelOf(ItemStack stack, Level world, ResourceKey<Enchantment> key) {
		Holder<Enchantment> holder = holder(world, key);
		if (holder == null) return 0;

		return stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY)
			.getLevel(holder);
	}

	private static Holder<Enchantment> holder(Level world, ResourceKey<Enchantment> key) {
		return world.registryAccess()
			.lookupOrThrow(Registries.ENCHANTMENT)
			.get(key)
			.orElse(null);
	}

	/** How large a ship the helm standing here can command. */
	public static int capacityAt(Level world, BlockPos pos) {
		return world.getBlockEntity(pos) instanceof HelmBlockEntity helm
			? helm.capacity()
			: ShipConfig.capacityForTonnage(0);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext ctx) {
		Direction facing = ctx.getPlayer() != null ? ctx.getPlayer().getDirection().getOpposite() : Direction.NORTH;
		return defaultBlockState().setValue(FACING, facing)
			.setValue(WINDBORNE, levelOf(ctx.getItemInHand(), ctx.getLevel(), BigBoats.WINDBORNE) > 0);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return OUTLINE_SHAPE;
	}

	/**
	 * Returns an empty shape for culling purposes.
	 * The helm is a decorative ship wheel with many gaps, so adjacent blocks
	 * should NOT cull their faces; otherwise you'd see through to missing faces.
	 */
	@Override
	protected VoxelShape getOcclusionShape(BlockState state) {
		return Shapes.empty();
	}

	/**
	 * Only hide helm's faces when touching another helm block (same type optimization).
	 */
	@Override
	protected boolean skipRendering(BlockState state, BlockState adjacentState, Direction direction) {
		if (adjacentState.getBlock() == this) {
			return true;
		}
		return super.skipRendering(state, adjacentState, direction);
	}

	/**
	 * Plain {@link BlockItem} for the helm; client appearance is declared via Pandorical's
	 * content API in {@link justfatlard.big_boats.BigBoats#onInitialize}.
	 */
	public static class HelmBlockItem extends BlockItem {
		public HelmBlockItem(Block block, Properties settings) {
			super(block, settings);
		}
	}
}
