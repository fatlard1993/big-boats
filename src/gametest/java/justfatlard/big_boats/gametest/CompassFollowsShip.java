package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A compass linked to a lodestone built into a ship points at her at sea and at the lodestone once
 * she docks, voyage after voyage; one that sat in a chest meanwhile finds her when it is taken out;
 * and one linked to a lodestone ashore, or to hers once it is broken, does what the game's own does.
 */
public final class CompassFollowsShip implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			world.getConnection().waitForChunksRender();
			server.runCommand("gamemode creative @a");
			BlockPos origin = server.computeOnServer(s -> world.getConnection().getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			server.runCommand("tp @a %d %d %d".formatted(x, deck + 14, z + 14));
			server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x - 25, deck - 3, z - 25, x + 25, deck - 1, z + 25));
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 25, deck, z - 25, x + 25, deck + 12, z + 25));
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck, z - 4, x + 1, deck, z + 6));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 4));
			BlockPos aboard = new BlockPos(x, deck + 1, z + 3), ashore = new BlockPos(x + 20, deck + 1, z + 20);
			server.runOnServer(s -> {
				s.overworld().setBlockAndUpdate(aboard, Blocks.LODESTONE.defaultBlockState());
				s.overworld().setBlockAndUpdate(ashore, Blocks.LODESTONE.defaultBlockState());
			});
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 10, z));
			context.waitTicks(60);

			ItemStack[] chest = new ItemStack[1];
			server.runOnServer(s -> {
				ServerPlayer player = world.getConnection().getServerPlayer();
				player.getInventory().clearContent();
				player.getInventory().setItem(3, link(player, aboard));
				player.getInventory().setItem(4, link(player, ashore));
				chest[0] = link(player, aboard);
			});
			context.waitTicks(5);
			points(server, world, 3, aboard, "before she sails, her compass");

			BlockPos docked = voyage(context, server, world, origin);
			points(server, world, 3, docked, "after she docked, her compass");
			points(server, world, 4, ashore, "the compass of the lodestone ashore");
			docked = voyage(context, server, world, origin);
			points(server, world, 3, docked, "after her second voyage, her compass");
			server.runOnServer(s -> world.getConnection().getServerPlayer().getInventory().setItem(5, chest[0]));
			context.waitTicks(5);
			points(server, world, 5, docked, "a compass that sat in a chest through both voyages");

			// Linked anew to another lodestone, it is that one's.
			server.runOnServer(s -> {
				ServerPlayer player = world.getConnection().getServerPlayer();
				player.getInventory().setItem(5, link(player, player.getInventory().getItem(5), ashore));
			});
			context.waitTicks(5);
			points(server, world, 5, ashore, "her compass linked again to the lodestone ashore");

			BlockPos last = docked;
			server.runOnServer(s -> s.overworld().setBlockAndUpdate(last, Blocks.AIR.defaultBlockState()));
			context.waitTicks(5);
			points(server, world, 3, null, "with her lodestone broken, her compass");
			points(server, world, 4, ashore, "the compass of the lodestone ashore");
		}
	}

	/** Out and back into the block grid somewhere else, turned a quarter; where her lodestone is after. */
	private static BlockPos voyage(ClientGameTestContext context, TestServerContext server, TestSingleplayerContext world, BlockPos origin) {
		server.runOnServer(s -> {
			MultiBlockShipEntity ship = ship(s, origin);
			var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
			rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
			s.overworld().addFreshEntity(rider);
			check(rider.startRiding(ship, true, false), "the cow takes the helm");
			ship.undock();
			check(!ship.isDocked(), "she casts off");
			try {
				var helmX = MultiBlockShipEntity.class.getDeclaredField("helmX");
				var yaw = MultiBlockShipEntity.class.getDeclaredField("yawRadians");
				helmX.setAccessible(true);
				yaw.setAccessible(true);
				helmX.setDouble(ship, helmX.getDouble(ship) - 5);
				yaw.setFloat(ship, yaw.getFloat(ship) + (float) (Math.PI / 2));
			} catch (ReflectiveOperationException e) {
				throw new AssertionError("could not move the ship", e);
			}
		});
		context.waitTicks(45);
		server.runOnServer(s -> {
			MultiBlockShipEntity ship = ship(s, origin);
			BlockPos expected = null;
			for (var block : ship.getBlocks()) if (block.blockState().is(Blocks.LODESTONE)) expected = BlockPos.containing(ship.pose().toWorld(block.relativePos()).add(0.5, 0.5, 0.5));
			LodestoneTracker tracker = world.getConnection().getServerPlayer().getInventory().getItem(3).get(DataComponents.LODESTONE_TRACKER);
			BlockPos sea = tracker.target().map(GlobalPos::pos).orElse(null);
			check(sea != null && sea.distManhattan(expected) <= 1, "at sea, her compass points at " + sea + " and not at the lodestone aboard, " + expected);
			ship.ejectPassengers();
			if (!ship.isDocked()) ship.dock();
		});
		context.waitTicks(10);
		return server.computeOnServer(s -> {
			for (BlockPos at : BlockPos.betweenClosed(origin.offset(-24, 0, -24), origin.offset(18, 6, 18))) {
				if (s.overworld().getBlockState(at).is(Blocks.LODESTONE)) return at.immutable();
			}
			throw new AssertionError("her lodestone is not where she docked");
		});
	}

	private static ItemStack link(ServerPlayer player, BlockPos lodestone) {
		return link(player, new ItemStack(Items.COMPASS), lodestone);
	}

	/** As a right-click on the lodestone does it. */
	private static ItemStack link(ServerPlayer player, ItemStack compass, BlockPos lodestone) {
		player.setItemInHand(InteractionHand.OFF_HAND, compass);
		boolean building = player.getAbilities().instabuild;
		player.getAbilities().instabuild = false;
		compass.useOn(new UseOnContext(player, InteractionHand.OFF_HAND, new BlockHitResult(Vec3.atCenterOf(lodestone), Direction.UP, lodestone, false)));
		player.getAbilities().instabuild = building;
		ItemStack linked = player.getItemInHand(InteractionHand.OFF_HAND);
		player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
		check(linked.has(DataComponents.LODESTONE_TRACKER), "the compass did not link: " + linked);
		return linked;
	}

	private static void points(TestServerContext server, TestSingleplayerContext world, int slot, BlockPos at, String which) {
		BlockPos found = server.computeOnServer(s -> {
			LodestoneTracker tracker = world.getConnection().getServerPlayer().getInventory().getItem(slot).get(DataComponents.LODESTONE_TRACKER);
			check(tracker != null, which + " is no longer linked to anything");
			return tracker.target().map(GlobalPos::pos).orElse(null);
		});
		check(java.util.Objects.equals(found, at), which + " points at " + found + ", not " + at);
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(60));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}
}
