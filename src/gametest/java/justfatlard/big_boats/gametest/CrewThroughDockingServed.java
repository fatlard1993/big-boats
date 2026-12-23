package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.Properties;

/**
 * On a dedicated server, a player inside the bulwarks at the stern of a long hull docks with her.
 *
 * <p>{@link CrewThroughDocking} is the same on an open raft in a single-player world, whose owner
 * the server never holds to a speed. Here the snap is judged: a small turn carries the player
 * through bulwarks the server has just set down, and a large one further than a player may go in a
 * tick. Refused either, they are put back where the unsnapped stern was, which is the sea.
 */
public final class CrewThroughDockingServed implements FabricClientGameTest {
	/** From the helm to the stern, where the player stands. */
	private static final int LENGTH = 27;

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this starts a server, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(onFreePort());
				TestDedicatedServerConnection connection = server.connect()) {
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 40, deck - 4, z - 40, x + 40, deck - 1, z + 40, "minecraft:water");
			fill(server, x - 40, deck, z - 40, x + 40, deck + 12, z + 40, "minecraft:air");
			fill(server, x - 1, deck, z, x + 1, deck, z + LENGTH + 1, "minecraft:oak_planks");
			fill(server, x - 1, deck + 1, z + LENGTH - 1, x + 1, deck + 1, z + LENGTH + 1, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d minecraft:air".formatted(x, deck + 1, z + LENGTH));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 10, z + 3));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			int cow = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
				ship.undock();
				var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(rider);
				check(rider.startRiding(ship, true, false), "a second rider to keep her sailing");
				connection.getServerPlayer().stopRiding();
				return rider.getId();
			});
			server.runCommand("tp @a %.1f %d %.1f".formatted(x + 0.5, deck + 1, z + LENGTH + 0.5));
			context.waitTicks(20);
			standing(context, server, connection, origin, "before she moves");

			for (int degrees : new int[] {8, 40}) {
				turn(context, server, origin, degrees);
				context.waitTicks(20);
				server.runOnServer(s -> s.overworld().getEntity(cow).stopRiding());
				context.waitTicks(40);
				standing(context, server, connection, origin, "after she docked from " + degrees + " degrees askew");
				server.runOnServer(s -> check(s.overworld().getEntity(cow).startRiding(ship(s, origin), true, false),
					"the cow takes the helm again"));
				context.waitTicks(20);
				standing(context, server, connection, origin, "after she cast off from there");
			}
		}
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

	/** Eased round rather than set: the deck carrying its crew is tested elsewhere, and this is not a jump. */
	private static void turn(ClientGameTestContext context, TestServerContext server, BlockPos origin, int degrees) {
		for (int tick = 0; tick < degrees; tick++) {
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				try {
					var yaw = MultiBlockShipEntity.class.getDeclaredField("yawRadians");
					yaw.setAccessible(true);
					yaw.setFloat(ship, yaw.getFloat(ship) + (float) Math.toRadians(1));
				} catch (ReflectiveOperationException e) {
					throw new AssertionError("could not turn the ship", e);
				}
			});
			context.waitTick();
		}
	}

	/** On both sides, the player is in their cell at the stern, on the boards. */
	private static void standing(ClientGameTestContext context, TestServerContext server,
								 TestServerConnection connection, BlockPos origin, String when) {
		Vec3 cell = new Vec3(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + LENGTH + 0.5);
		Vec3 serverAt = server.computeOnServer(s -> connection.getServerPlayer().position());
		Vec3 clientAt = context.computeOnClient(client -> client.player.position());
		check(serverAt.distanceTo(cell) < 0.3, when + ", the server has the player at " + serverAt + ", not " + cell);
		check(clientAt.distanceTo(cell) < 0.3, when + ", the client has the player at " + clientAt + ", not " + cell);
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
		int slab = Math.max(1, 32768 / ((x2 - x1 + 1) * (z2 - z1 + 1)));
		for (int y = y1; y <= y2; y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(y2, y + slab - 1), z2, block));
		}
	}
}
