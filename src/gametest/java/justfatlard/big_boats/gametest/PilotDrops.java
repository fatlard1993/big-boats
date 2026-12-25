package justfatlard.big_boats.gametest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;

/**
 * A pilot whose connection drops at sea leaves one ship behind, docked and still christened, and
 * finds her as they left her: her blocks once, what was in her chest once, and nothing in the water.
 */
public final class PilotDrops implements FabricClientGameTest {
	private static final int PLANKS = 25;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(onFreePort())) {
			BlockPos origin;
			UUID christened;
			try (TestDedicatedServerConnection connection = server.connect()) {
				connection.waitForChunksRender();
				origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
				christened = castOff(context, server, connection, origin);
			}
			context.waitTicks(40);
			whole(server, origin, christened, "with her pilot gone");

			try (TestDedicatedServerConnection connection = server.connect()) {
				connection.waitForChunksRender();
				context.waitTicks(40);
				whole(server, origin, christened, "with her pilot back");
				server.runOnServer(s -> check(ships(s, origin).getFirst().tryMount(connection.getServerPlayer()),
					"she does not take her pilot again"));
				context.waitTicks(20);
				server.runOnServer(s -> connection.getServerPlayer().stopRiding());
				context.waitTicks(20);
				whole(server, origin, christened, "after sailing again");
			}
		}
		quits(context);
		System.out.println("[big-boats test] PASSED PilotDrops");
	}

	/** Leaving a single-player world at the helm, which stops its server rather than only dropping its player. */
	private static void quits(ClientGameTestContext context) {
		BlockPos origin;
		UUID christened;
		TestWorldSave save;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			save = world.getWorldSave();
			origin = world.getServer().computeOnServer(s -> world.getConnection().getServerPlayer().blockPosition());
			christened = castOff(context, world.getServer(), world.getConnection(), origin);
		}
		try (TestSingleplayerContext world = save.open()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(40);
			// Back at the helm or beside it: either way she is one ship once they are off it.
			world.getServer().runOnServer(s -> world.getConnection().getServerPlayer().stopRiding());
			context.waitTicks(20);
			whole(world.getServer(), origin, christened, "after quitting the world and coming back");
		}
	}

	/** A deck of planks with a chest of diamonds on it, christened and put to sea with the player at the helm. */
	private static UUID castOff(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, BlockPos origin) {
		int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
		server.runCommand("gamemode spectator @a");
		// Nobody is on for a while, and a ship in a chunk put away is not there to be counted.
		server.runCommand("forceload add %d %d %d %d".formatted(x - 20, z - 20, x + 20, z + 20));
		server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x - 20, deck - 3, z - 20, x + 20, deck - 1, z + 20));
		server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 20, deck, z - 20, x + 20, deck + 8, z + 20));
		server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck, z - 2, x + 2, deck, z + 2));
		server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z));
		server.runCommand("setblock %d %d %d minecraft:chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}".formatted(x + 2, deck + 1, z + 2));
		server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 6, z + 1));
		context.waitTicks(60);
		server.runCommand("gamemode survival @a");
		UUID christened = server.computeOnServer(s -> {
			List<MultiBlockShipEntity> ships = ships(s, origin);
			check(!ships.isEmpty(), "no ship was christened");
			check(ships.getFirst().tryMount(connection.getServerPlayer()), "the ship did not take her pilot");
			return ships.getFirst().getUUID();
		});
		context.waitTicks(20);
		server.runOnServer(s -> check(ships(s, origin).getFirst().getShipState() == MultiBlockShipEntity.ShipState.SAILING,
			"she never cast off, so nothing here is tested"));
		return christened;
	}

	private static void whole(TestServerContext server, BlockPos origin, UUID christened, String when) {
		String wrong = server.computeOnServer(s -> {
			AABB sea = new AABB(origin).inflate(25);
			List<MultiBlockShipEntity> ships = ships(s, origin);
			int planks = 0, diamonds = 0;
			for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-20, -4, -20), origin.offset(20, 8, 20))) {
				if (s.overworld().getBlockState(pos).is(Blocks.OAK_PLANKS)) planks++;
				if (s.overworld().getBlockEntity(pos) instanceof ChestBlockEntity chest) {
					for (ItemStack stack : chest) if (stack.is(Items.DIAMOND)) diamonds += stack.getCount();
				}
			}
			List<String> loose = s.overworld().getEntitiesOfClass(ItemEntity.class, sea).stream().map(item -> item.getItem().toString()).toList();
			boolean fine = ships.size() == 1 && ships.getFirst().getUUID().equals(christened)
				&& ships.getFirst().getShipState() == MultiBlockShipEntity.ShipState.DOCKED
				&& ships.getFirst().getBlockCount() == PLANKS + 2 && planks == PLANKS && diamonds == 5 && loose.isEmpty();
			return fine ? "" : ships.size() + " ship(s) " + ships.stream().map(ship -> ship.getShipState() + " of " + ship.getBlockCount()).toList()
				+ ", " + planks + " planks and " + diamonds + " diamonds in the world, loose: " + loose;
		});
		check(wrong.isEmpty(), when + ": " + wrong);
	}

	private static List<MultiBlockShipEntity> ships(MinecraftServer s, BlockPos origin) {
		return s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(40));
	}

	/** Not the default port: a real server may be running beside the test. */
	private static Properties onFreePort() {
		Properties properties = new Properties();
		try (ServerSocket socket = new ServerSocket(0)) {
			properties.setProperty("server-port", String.valueOf(socket.getLocalPort()));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return properties;
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
