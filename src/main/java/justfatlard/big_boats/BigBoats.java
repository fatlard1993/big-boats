package justfatlard.big_boats;

import justfatlard.big_boats.block.HelmBlock;
import justfatlard.big_boats.util.Land;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.item.enchantment.Enchantment;
import justfatlard.big_boats.block.HelmBlockEntity;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipConfig;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.pandorical.api.BlockRegistration;
import justfatlard.pandorical.api.ItemRegistration;
import justfatlard.pandorical.api.PandoricalApi;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Queue;

import net.minecraft.commands.CommandPermissionLevels;
public class BigBoats implements ModInitializer {
	public static final String MOD_ID = "big-boats-justfatlard";
	private static final Logger LOGGER = LoggerFactory.getLogger(BigBoats.class);

	private static ResourceKey<Item> itemKeyOf(String name) {
		return ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, name));
	}

	private static ResourceKey<Block> blockKeyOf(String name) {
		return ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(MOD_ID, name));
	}

	private static ResourceKey<BlockEntityType<?>> blockEntityKeyOf(String name) {
		return ResourceKey.create(Registries.BLOCK_ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(MOD_ID, name));
	}

	private static ResourceKey<EntityType<?>> entityKeyOf(String name) {
		return ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(MOD_ID, name));
	}

	public static final ResourceKey<Item> CHRISTENING_BOTTLE_KEY = itemKeyOf("christening_bottle");
	public static final ChristeningBottleItem CHRISTENING_BOTTLE = new ChristeningBottleItem(
		new Item.Properties()
			.setId(CHRISTENING_BOTTLE_KEY)
			.stacksTo(16)
	);

	public static final ResourceKey<Block> HELM_BLOCK_KEY = blockKeyOf("helm");
	public static final HelmBlock HELM_BLOCK = new HelmBlock(
		BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PLANKS)
			.setId(HELM_BLOCK_KEY)
			.noOcclusion()
	);

	public static final ResourceKey<Item> HELM_ITEM_KEY = itemKeyOf("helm");
	public static final HelmBlock.HelmBlockItem HELM_ITEM = new HelmBlock.HelmBlockItem(
		HELM_BLOCK,
		new Item.Properties()
			.setId(HELM_ITEM_KEY)
			// So an enchanting table will take it at all. Without an enchantability the table
			// refuses the item outright and Tonnage could only ever be applied from a book.
			.enchantable(1)
	);

	/**
	 * How large a ship a helm is rated to command. Three levels, and the plain helm below them.
	 *
	 * @see justfatlard.big_boats.ship.ShipConfig#capacityForTonnage(int)
	 */
	public static final ResourceKey<Enchantment> TONNAGE = ResourceKey.create(
		Registries.ENCHANTMENT,
		Identifier.fromNamespaceAndPath(MOD_ID, "tonnage")
	);

	/** How much terrain a ship ploughs through. Three levels, and the plain helm below them. */
	public static final ResourceKey<Enchantment> RAM = ResourceKey.create(
		Registries.ENCHANTMENT,
		Identifier.fromNamespaceAndPath(MOD_ID, "ram")
	);

	/**
	 * A helm with a breeze rod bound into it, so its pilot can climb and dive. Only a breeze rod
	 * used on a placed helm grants it; no table, trade or chest does.
	 */
	public static final ResourceKey<Enchantment> WINDBORNE = ResourceKey.create(
		Registries.ENCHANTMENT,
		Identifier.fromNamespaceAndPath(MOD_ID, "windborne")
	);

	public static final BlockEntityType<HelmBlockEntity> HELM_BLOCK_ENTITY_TYPE =
		new BlockEntityType<>(HelmBlockEntity::new, java.util.Set.of(HELM_BLOCK));

	public static final ResourceKey<EntityType<?>> MULTI_BLOCK_SHIP_ENTITY_KEY = entityKeyOf("ship");
	public static final EntityType<MultiBlockShipEntity> MULTI_BLOCK_SHIP_ENTITY_TYPE = EntityType.Builder
		.<MultiBlockShipEntity>of(MultiBlockShipEntity::new, MobCategory.MISC)
		.sized(3.0F, 1.5F) // Large enough for entity tracker to keep ship loaded when nearby
		.eyeHeight(1.0F)
		.clientTrackingRange(ShipConfig.ENTITY_TRACKING_RANGE)
		.updateInterval(1)
		.build(MULTI_BLOCK_SHIP_ENTITY_KEY);

	public static final ResourceKey<EntityType<?>> CHRISTENING_BOTTLE_ENTITY_KEY = entityKeyOf("christening_bottle");
	public static final EntityType<ChristeningBottleEntity> CHRISTENING_BOTTLE_ENTITY_TYPE = EntityType.Builder
		.<ChristeningBottleEntity>of(ChristeningBottleEntity::new, MobCategory.MISC)
		.sized(0.25F, 0.25F)
		.clientTrackingRange(4)
		.updateInterval(10)
		.build(CHRISTENING_BOTTLE_ENTITY_KEY);

	@Override
	public void onInitialize() {
		justfatlard.pandorical.api.PandoricalApi.commandHelp().describe("/bigboats", "For operators: cleanup-lights clears stray light blocks a ship left near you");
		justfatlard.pandorical.api.PandoricalApi.commandHelp().describe("/ship-lock", "Lock the ship you are on or nearest, so only you and the crew you share her with can sail her");
		justfatlard.pandorical.api.PandoricalApi.commandHelp().describe("/ship-berth", "Name the berth a docked ship lies in, so a golem or an NPC can be told to sail to it");
		// Guarded class load: BoatKitDialogue names village-quests types.
		if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("village-quests-justfatlard")) {
			justfatlard.big_boats.integration.BoatKitDialogue.register();
		}
		// Checks for village-builder itself, and reaches it only by reflection.
		justfatlard.big_boats.integration.BoatwrightsSlip.register();
		net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) ->
			player instanceof net.minecraft.server.level.ServerPlayer sailor
				? justfatlard.big_boats.ship.sea.Fire.thrownWater(sailor, hand)
				: net.minecraft.world.InteractionResult.PASS);

		if (PandoricalApi.isAvailable()) {
			PandoricalApi.content().registerBlock(MOD_ID + ":helm", new BlockRegistration()
				.baseBlock("minecraft:oak_planks")
				.interactive()
				.model(MOD_ID + ":block/helm"));
			PandoricalApi.content().registerItem(MOD_ID + ":helm", new ItemRegistration()
				.model(MOD_ID + ":item/helm"));
			PandoricalApi.content().registerItem(MOD_ID + ":christening_bottle", new ItemRegistration()
				.model(MOD_ID + ":item/christening_bottle")
				.maxStackSize(16)
				.hasGlint(true));
			PandoricalApi.content().registerModAssets(MOD_ID);
			// The breeze rod on a Windborne helm is drawn with the item's own sprite, which lives in
			// the items atlas; block models read the blocks atlas, so it is added there. Outside the
			// mod's namespace, so registerModAssets does not reach it.
			try (var atlas = BigBoats.class.getResourceAsStream("/assets/minecraft/atlases/blocks.json")) {
				if (atlas != null) PandoricalApi.content().registerAsset("assets/minecraft/atlases/blocks.json", atlas.readAllBytes());
			} catch (java.io.IOException e) {
				LOGGER.warn("Could not read the blocks atlas addition; a Windborne helm's rod will be drawn missing", e);
			}
			// The lock as a menu: the ship is the one you are aboard or nearest, so a button needs
			// nothing aimed, and sharing asks who by face rather than for a name.
			// A Pandorical before 15.17 sends {players} as typed, so there sharing stays a command.
			java.util.List<justfatlard.pandorical.api.ActionMenuApi.Button> buttons = new java.util.ArrayList<>(java.util.List.of(
				justfatlard.pandorical.api.ActionMenuApi.Button.runs("minecraft:oak_boat", "Who has it", "ship-lock list"),
				justfatlard.pandorical.api.ActionMenuApi.Button.runs("minecraft:chain", "Lock", "ship-lock lock"),
				justfatlard.pandorical.api.ActionMenuApi.Button.runs("minecraft:tripwire_hook", "Unlock", "ship-lock unlock")));
			if (PandoricalVersion.atLeast("15.17.0")) {
				buttons.add(justfatlard.pandorical.api.ActionMenuApi.Button.runs("minecraft:player_head", "Share", "ship-lock share {players}"));
				buttons.add(justfatlard.pandorical.api.ActionMenuApi.Button.runs("minecraft:skeleton_skull", "Unshare", "ship-lock unshare {players}"));
			}
			PandoricalApi.actionMenus().suggestMenu(MOD_ID + ":ship", "Ship", buttons);
			// Ships on the minimap and any other map reading Pandorical's markers.
			if (PandoricalVersion.atLeast("15.47.0")) ShipMarkers.register();
			// Her timbers and the water at her hull, to anyone aboard with the richer ambience on.
			justfatlard.big_boats.ship.ShipSounds.register();
			justfatlard.big_boats.ship.HelmView.register();
		}

		Registry.register(BuiltInRegistries.BLOCK, HELM_BLOCK_KEY.identifier(), HELM_BLOCK);

		Registry.register(BuiltInRegistries.ITEM, CHRISTENING_BOTTLE_KEY.identifier(), CHRISTENING_BOTTLE);
		Registry.register(BuiltInRegistries.ITEM, HELM_ITEM_KEY.identifier(), HELM_ITEM);
		Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			blockEntityKeyOf("helm").identifier(), HELM_BLOCK_ENTITY_TYPE);

		Registry.register(BuiltInRegistries.ENTITY_TYPE, MULTI_BLOCK_SHIP_ENTITY_KEY.identifier(), MULTI_BLOCK_SHIP_ENTITY_TYPE);
		Registry.register(BuiltInRegistries.ENTITY_TYPE, CHRISTENING_BOTTLE_ENTITY_KEY.identifier(), CHRISTENING_BOTTLE_ENTITY_TYPE);

		// Ships render nothing themselves: the Pandorical structure is the visible object.
		// The christening bottle renders as a normal thrown item.
		//
		// Inside the same guard as every other Pandorical call, not beside it. Pandorical is a
		// hard dependency and the guard is always true, but a reader deciding whether their new
		// call needs wrapping should not have to work out which of two answers this file means.
		if (PandoricalApi.isAvailable()) {
			PandoricalApi.registerEntityRenderer(MULTI_BLOCK_SHIP_ENTITY_TYPE, "invisible");
			PandoricalApi.registerEntityRenderer(CHRISTENING_BOTTLE_ENTITY_TYPE, "thrown_item");
		}

		// After the last of vanilla's boats, where a player looking to go to sea already is: the
		// helm that makes a ship of a build, then the bottle that launches it.
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(output ->
			output.insertAfter(Items.BAMBOO_CHEST_RAFT, HELM_ITEM, CHRISTENING_BOTTLE));

		UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (entity instanceof Interaction && player instanceof ServerPlayer serverPlayer) {
				// Find the ship that owns this interaction entity
				for (MultiBlockShipEntity ship : world.getEntities(
						net.minecraft.world.level.entity.EntityTypeTest.forClass(MultiBlockShipEntity.class),
						entity.getBoundingBox().inflate(1.0),
						s -> s.isHelmInteraction(entity))) {
					if (ship.tryMount(serverPlayer)) {
						return InteractionResult.SUCCESS;
					}
				}
			}

			return InteractionResult.PASS;
		});

		// A door, chest, furnace or anvil aboard a ship at sea, used by anyone on her deck: the
		// block's own handling, in her stretch of the world. See ship/sea/AtSea.
		PandoricalApi.structures().onBlockUse((player, anchor, structureId, pos, state) ->
			anchor instanceof MultiBlockShipEntity ship && ship.getHold() != null
				? ship.getHold().use(player, new justfatlard.big_boats.util.RelativeBlockPos(pos.x(), pos.y(), pos.z()))
				: InteractionResult.PASS);

		// A moored ship's blocks are real blocks, and breaking one - or her helm, which disbands
		// her - alters her: on a locked ship, that is her owner's and her crew's to do.
		net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			MultiBlockShipEntity ship = MultiBlockShipEntity.lockedDockedAt(level, pos);
			if (ship == null || ship.permits(player.getUUID(), justfatlard.big_boats.ship.ShipLock.Use.BREAK)) return true;
			if (player instanceof ServerPlayer serverPlayer) {
				serverPlayer.sendSystemMessage(Component.translatable("big-boats.ship.locked", ship.getLock().ownerName())
					.withStyle(net.minecraft.ChatFormatting.RED), true);
			}
			return false;
		});

		justfatlard.big_boats.ship.ShipLeads.register();

		ShipLockCommand.register();
		justfatlard.big_boats.taxi.BerthCommand.register();
		if (PandoricalVersion.atLeast("15.57.0")) justfatlard.big_boats.taxi.Taxi.register();

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(
				Commands.literal("bigboats")
					.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
					.then(Commands.literal("cleanup-lights")
						.executes(BigBoats::cleanupLightsCommand)
					)
			);
		});

		// Clean up player input storage on disconnect to prevent memory leak
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			// Guarded because this runs inside another mod's event chain as much as ours: an NPE
			// thrown out of here stops every later handler's cleanup, not just this one's.
			ServerPlayer leaving = handler.getPlayer();
			if (leaving != null) PlayerInputStorage.removePlayer(leaving.getUUID());
		});

		// A pilot who leaves is off the helm before the game saves them. It saves a player with what they
		// ride and only then puts them off it, so she would be at sea in their save and docked in the world
		// both, and on rejoining would dock over herself, pay her blocks out as items and be thrown away.
		// Not on the disconnect event above, which can come on the network's thread: docking her there
		// loses blocks.
		net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.LEAVE.register(player -> {
			if (player.getVehicle() instanceof justfatlard.big_boats.ship.MultiBlockShipEntity) player.stopRiding();
		});

		// Tick-spread listener for cleanup-lights command (registered once, checks flag each tick)
		ServerTickEvents.END_SERVER_TICK.register(BigBoats::tickCleanup);

		// Before the worlds are saved: what is in use at sea goes back into each ship, so she is
		// saved holding it, and the stretches are emptied for the next world.
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server ->
			justfatlard.big_boats.ship.sea.AtSea.closeAll());

		// Two static registries and a half-finished sweep, all of which outlive a world that
		// is only unloaded rather than exited. In single player that means the next world starts
		// holding the last one's ids.
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			resetCleanup();
			PlayerInputStorage.forgetAll();
			justfatlard.big_boats.ship.ShipSeats.forgetAll();
		});

		LOGGER.info("[" + MOD_ID + "] Loaded");
	}

	// Tick-spread state for cleanup-lights command.
	// Only one cleanup runs at a time. The tick listener is registered once in onInitialize.
	private static Queue<int[]> cleanupQueue = null;
	private static net.minecraft.commands.CommandSourceStack cleanupSource = null;
	private static net.minecraft.server.level.ServerLevel cleanupWorld = null;
	private static int cleanupMinY = 0;
	private static int cleanupMaxY = 0;
	private static int cleanupRadius = 0;
	private static int cleanupRemoved = 0;
	private static final int COLUMNS_PER_TICK = 50;

	private static void tickCleanup(MinecraftServer server) {
		if (cleanupQueue == null || cleanupQueue.isEmpty()) return;

		// The level this sweep was started in, and whether it is still the one running. A single-
		// player world that was left mid-sweep used to leave this field pointing at an unloaded
		// level - keeping it in memory, and resuming against it on the next world load while the
		// command refused every new request with "already in progress".
		if (cleanupWorld == null || cleanupWorld.getServer() != server) {
			resetCleanup();
			return;
		}

		int processed = 0;
		try {
			while (!cleanupQueue.isEmpty() && processed < COLUMNS_PER_TICK) {
				int[] col = cleanupQueue.poll();
				for (int y = cleanupMinY; y <= cleanupMaxY; y++) {
					var checkPos = new BlockPos(col[0], y, col[1]);
					// Unloaded chunks are not swept and are certainly not generated to be swept.
					if (!Land.here(cleanupWorld, checkPos)) continue;
					if (cleanupWorld.getBlockState(checkPos).getBlock() == Blocks.LIGHT) {
						cleanupWorld.setBlock(checkPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
						cleanupRemoved++;
					}
				}
				processed++;
			}
		} catch (RuntimeException e) {
			// Without this the same throw repeats every tick for the rest of the session.
			LOGGER.error("Light cleanup failed — abandoning the sweep", e);
			resetCleanup();
			return;
		}

		if (cleanupQueue.isEmpty()) {
			final int count = cleanupRemoved;
			final int r = cleanupRadius;
			cleanupSource.sendSuccess(
				() -> Component.translatable("big-boats.command.cleanup_lights", count, r), true);
			cleanupQueue = null;
			cleanupSource = null;
			cleanupWorld = null;
		}
	}

	/** Forget a sweep, whether it finished, failed, or lost the world it belonged to. */
	private static void resetCleanup() {
		cleanupQueue = null;
		cleanupSource = null;
		cleanupWorld = null;
		cleanupRemoved = 0;
	}

	private static int cleanupLightsCommand(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> context) {
		var source = context.getSource();

		if (cleanupQueue != null && !cleanupQueue.isEmpty()) {
			source.sendSuccess(() -> Component.literal("Cleanup already in progress"), false);
			return 0;
		}

		var world = source.getLevel();
		var pos = BlockPos.containing(source.getPosition());
		int radius = ShipConfig.CLEANUP_LIGHT_RADIUS;

		// Processing COLUMNS_PER_TICK columns per server tick spreads the work
		// across frames instead of freezing the server.
		Queue<int[]> columns = new ArrayDeque<>();
		for (int x = -radius; x <= radius; x++) {
			for (int z = -radius; z <= radius; z++) {
				columns.add(new int[]{pos.getX() + x, pos.getZ() + z});
			}
		}

		cleanupQueue = columns;
		cleanupSource = source;
		cleanupWorld = world;
		cleanupMinY = Math.max(world.getMinY(), pos.getY() - radius);
		cleanupMaxY = Math.min(world.getMaxY(), pos.getY() + radius);
		cleanupRadius = radius;
		cleanupRemoved = 0;

		source.sendSuccess(() -> Component.literal("Cleaning up light blocks..."), false);
		return 1;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
