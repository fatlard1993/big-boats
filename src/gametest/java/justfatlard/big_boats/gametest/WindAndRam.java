package justfatlard.big_boats.gametest;

import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlock;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.big_boats.util.ShipBlockUtils;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A breeze rod makes a helm Windborne, the helm keeps it when broken, and her pilot climbs on jump
 * and dives on jump while looking down. Ram lets a hull knock loose rock held on by more faces, and ice and wild
 * leaves, and never anything somebody built.
 */
public final class WindAndRam implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			// Raised off the ground: on a flat world six blocks below the player is under the world,
			// where a fill fails whole and leaves the scene in dirt.
			int x = origin.getX(), deck = origin.getY() + 10, z = origin.getZ();
			fill(server, x - 30, deck - 6, z - 30, x + 30, deck - 1, z + 30, "minecraft:water");
			fill(server, x - 30, deck, z - 30, x + 30, deck + 24, z + 30, "minecraft:air");
			fill(server, x - 1, deck, z - 1, x + 1, deck, z + 1, "minecraft:oak_planks");
			BlockPos helm = new BlockPos(x, deck + 1, z);
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(helm.getX(), helm.getY(), helm.getZ()));
			// A second helm, to be upgraded and broken for its drop.
			BlockPos spare = new BlockPos(x + 20, deck, z + 20);
			server.runCommand("setblock %d %d %d minecraft:stone".formatted(spare.getX(), spare.getY() - 1, spare.getZ()));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(spare.getX(), spare.getY(), spare.getZ()));
			// On the deck, not inside it, before taking a body that can suffocate.
			server.runCommand("tp @a %s %d %s".formatted(x + 1.5, deck + 1, z + 1.5));
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);

			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				var player = connection.getServerPlayer();

				// The rod binds in and is spent; a second one is not.
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREEZE_ROD, 2));
				useRod(level, player, spare);
				check(level.getBlockState(spare).getValue(HelmBlock.WINDBORNE), "the rod makes the helm Windborne");
				check(player.getMainHandItem().getCount() == 1, "the rod is spent");
				useRod(level, player, spare);
				check(player.getMainHandItem().getCount() == 1, "a Windborne helm does not take a second rod");

				var drops = Block.getDrops(level.getBlockState(spare), level, spare, level.getBlockEntity(spare), null, net.minecraft.world.item.ItemStack.EMPTY);
				check(!drops.isEmpty() && HelmBlock.levelOf(drops.get(0), level, BigBoats.WINDBORNE) == 1,
					"a broken Windborne helm drops as Windborne");
				var model = drops.get(0).get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
				check(model != null && model.strings().contains(HelmBlock.WINDBORNE_MODEL), "a Windborne helm item is drawn with its rod");

				// A rock held on three faces: below, west, east.
				BlockPos rock = new BlockPos(x + 10, deck - 3, z);
				for (BlockPos p : new BlockPos[] {rock, rock.below(), rock.west(), rock.east()}) {
					level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
				}
				var stone = level.getBlockState(rock);
				check(!ShipBlockUtils.isKnockedLooseByShip(level, rock, stone, 0), "a plain hull stops at rock held on three faces");
				check(ShipBlockUtils.isKnockedLooseByShip(level, rock, stone, 1), "Ram I knocks loose rock held on three faces");

				BlockPos ice = new BlockPos(x - 10, deck - 1, z);
				level.setBlockAndUpdate(ice, Blocks.ICE.defaultBlockState());
				check(!ShipBlockUtils.isKnockedLooseByShip(level, ice, level.getBlockState(ice), 0), "a plain hull stops at ice");
				check(ShipBlockUtils.isKnockedLooseByShip(level, ice, level.getBlockState(ice), 1), "Ram I breaks ice");

				BlockPos road = new BlockPos(x - 10, deck - 1, z + 4);
				level.setBlockAndUpdate(road, Blocks.PACKED_ICE.defaultBlockState());
				check(!ShipBlockUtils.isKnockedLooseByShip(level, road, level.getBlockState(road), 3), "no Ram breaks packed ice");

				BlockPos wild = new BlockPos(x - 10, deck + 3, z);
				BlockPos placed = wild.east(2);
				level.setBlockAndUpdate(wild, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false));
				level.setBlockAndUpdate(placed, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
				check(ShipBlockUtils.isKnockedLooseByShip(level, wild, level.getBlockState(wild), 1), "Ram I breaks wild leaves");
				check(!ShipBlockUtils.isKnockedLooseByShip(level, placed, level.getBlockState(placed), 3), "no Ram breaks placed leaves");

				BlockPos brick = new BlockPos(x + 10, deck + 3, z + 6);
				level.setBlockAndUpdate(brick, Blocks.STONE_BRICKS.defaultBlockState());
				check(!ShipBlockUtils.isKnockedLooseByShip(level, brick, level.getBlockState(brick), 3), "no Ram breaks a lone built block");
				for (Block solid : new Block[] {Blocks.SCULK, Blocks.SCULK_CATALYST, Blocks.RESIN_BLOCK,
						Blocks.BROWN_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM, Blocks.END_STONE}) {
					level.setBlock(brick, solid.defaultBlockState(), 18);
					check(!ShipBlockUtils.isKnockedLooseByShip(level, brick, level.getBlockState(brick), 0), "a hull goes through solid " + solid);
				}
				for (Block grown : new Block[] {Blocks.SCULK_VEIN, Blocks.CAVE_VINES, Blocks.PALE_HANGING_MOSS, Blocks.BROWN_MUSHROOM}) {
					check(ShipBlockUtils.isShipEligible(grown.defaultBlockState()), grown + " on a deck is left behind");
				}
			});

			// The rod as players see it, standing out of the spare helm's pedestal: a look at the
			// frame is the only check that the sprite reached the blocks atlas and not a missing texture.
			server.runCommand("gamemode spectator @a");
			look(server, spare.getX() + 2.8, spare.getY() - 0.6, spare.getZ() + 2.6, spare.getX() + 0.5, spare.getY() + 0.5, spare.getZ() + 0.5);
			context.waitTicks(20);
			context.takeScreenshot(net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions.of("windborne_helm")
				.withSize(854, 480).disableCounterPrefix());
			look(server, spare.getX() + 1.4, spare.getY() - 0.8, spare.getZ() + 2.4, spare.getX() + 0.8, spare.getY() + 0.4, spare.getZ() + 0.5);
			context.waitTicks(5);
			context.takeScreenshot(net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions.of("windborne_helm_side")
				.withSize(854, 480).disableCounterPrefix());
			server.runCommand("tp @a %s %d %s".formatted(x + 1.5, deck + 1, z + 1.5));
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);
			// Held, as the item is drawn in a hand.
			server.runOnServer(s -> {
				var level = s.overworld();
				var player = connection.getServerPlayer();
				var drop = Block.getDrops(level.getBlockState(spare), level, spare, level.getBlockEntity(spare), null, net.minecraft.world.item.ItemStack.EMPTY).get(0);
				player.setItemInHand(InteractionHand.MAIN_HAND, drop);
				// A plain helm beside it, so the frame shows what the rod adds.
				player.getInventory().setItem(1, new ItemStack(BigBoats.HELM_ITEM));
				player.setXRot(10);
			});
			context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
			context.waitTicks(10);
			context.takeScreenshot(net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions.of("windborne_helm_item")
				.withSize(854, 480).disableCounterPrefix());


			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z + 1));
			context.waitTicks(60);

			// Bound into her helm after her christening, while she lies moored: she holds the states
			// she was christened with, and the rod has to reach them.
			double before = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(!ship.isWindborne(), "a plain helm christens a plain ship");
				useRod(s.overworld(), connection.getServerPlayer(), helm);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes her pilot");
				ship.undock();
				check(ship.isWindborne(), "the ship takes Windborne off her helm");
				return ship.getY();
			});
			context.waitTicks(5);

			hold(context, server, connection, new Input(false, false, false, false, true, false, false), 40);
			double risen = server.computeOnServer(s -> ship(s, origin).getY());
			check(risen - before > 3, "jump climbs: she rose only " + (risen - before));

			hold(context, server, connection, Input.EMPTY, 20);
			double held = server.computeOnServer(s -> ship(s, origin).getY());
			check(Math.abs(held - risen) < 0.5, "she keeps the height she climbed to, not " + held + " after " + risen);

			// A controller latches sprint with the stick full forward: sailing ahead keeps her height.
			hold(context, server, connection, new Input(true, false, false, false, false, false, true), 20);
			double sailed = server.computeOnServer(s -> ship(s, origin).getY());
			check(Math.abs(sailed - held) < 0.5, "forward with sprint held sank her from " + held + " to " + sailed);

			context.runOnClient(client -> client.player.setXRot(60));
			hold(context, server, connection, new Input(false, false, false, false, true, false, false), 20);
			double dived = server.computeOnServer(s -> ship(s, origin).getY());
			check(sailed - dived > 1.5, "jump looking down dives: she sank only " + (sailed - dived));
			context.runOnClient(client -> client.player.setXRot(0));
			hold(context, server, connection, Input.EMPTY, 1);

			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				connection.getServerPlayer().stopRiding();
				ship.dock();
				BlockPos moored = BlockPos.containing(ship.getHelmX(), ship.getY(), ship.getHelmZ());
				var standing = s.overworld().getBlockState(moored);
				check(standing.getBlock() instanceof HelmBlock && standing.getValue(HelmBlock.WINDBORNE),
					"the rod bound while she lay moored is still in her helm when she docks");
			});
		}
	}

	private static void useRod(ServerLevel level, net.minecraft.server.level.ServerPlayer player, BlockPos pos) {
		if (!player.getMainHandItem().is(Items.BREEZE_ROD)) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREEZE_ROD));
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
		level.getBlockState(pos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
	}

	/** The pilot holding these keys for a while, set every tick so the client's own idle input cannot undo it. */
	private static void hold(ClientGameTestContext context, TestServerContext server, TestServerConnection connection,
			Input input, int ticks) {
		for (int tick = 0; tick < ticks; tick++) {
			server.runOnServer(s -> PlayerInputStorage.setInput(connection.getServerPlayer().getUUID(), input));
			context.waitTick();
		}
	}

	/** Stand the camera at one place, feet there and eyes 1.62 up, and point it at another. */
	private static void look(TestServerContext server, double x, double y, double z, double atX, double atY, double atZ) {
		double dx = atX - x, dy = atY - (y + 1.62), dz = atZ - z;
		double yaw = -Math.toDegrees(Math.atan2(dx, dz));
		double pitch = -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		server.runCommand("tp @a %.2f %.2f %.2f %.1f %.1f".formatted(x, y, z, yaw, pitch));
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(60));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}

	/** In slabs, since /fill stops at 32768 blocks. */
	private static void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
