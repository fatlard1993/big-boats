package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A player standing at the stern stays on the deck as she docks off the grid and askew, and as
 * she casts off again from where she docked.
 *
 * <p>Docking snaps the hull to the block grid and a cardinal heading. A player whose client walks
 * decks is carried through that snap by their own client, which can only do it if it is told the
 * pose she snapped to before the drawn deck is swapped for blocks. Far from the helm a small turn
 * is a long way: twenty degrees at the stern of this hull is the whole of its beam.
 */
public final class CrewThroughDocking implements FabricClientGameTest {

	private static final double ASKEW = Math.toRadians(20);

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 40, deck - 4, z - 40, x + 40, deck - 1, z + 40, "minecraft:water");
			fill(server, x - 40, deck, z - 40, x + 40, deck + 12, z + 40, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 10, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 4));

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 10, z));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			// Cast off with a cow at the helm, and the player sent to stand at her stern.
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
			server.runCommand("tp @a %.1f %d %.1f".formatted(x + 0.5, deck + 1, z + 9.5));
			context.waitTicks(20);
			standing(context, server, connection, deck, "at the stern before she moves");

			// Off the grid and askew, as she is after any voyage. Eased round rather than set, so
			// this is the deck carrying its crew, which is already tested, and not a jump.
			for (int tick = 0; tick < 20; tick++) {
				server.runOnServer(s -> {
					MultiBlockShipEntity ship = ship(s, origin);
					nudge(ship, "yawRadians", (float) (ASKEW / 20));
					nudge(ship, "helmX", 0.37 / 20);
					nudge(ship, "helmZ", 0.21 / 20);
				});
				context.waitTick();
			}
			context.waitTicks(20);
			standing(context, server, connection, deck, "askew at sea");

			server.runOnServer(s -> s.overworld().getEntity(cow).stopRiding());
			context.waitTicks(40);
			standing(context, server, connection, deck, "after she docked");

			// From where she docked: the deck the client draws as she casts off is where she lay.
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(s.overworld().getEntity(cow).startRiding(ship, true, false), "the cow takes the helm again");
			});
			context.waitTicks(40);
			standing(context, server, connection, deck, "after she cast off again");
		}
	}

	/** The player is on the boards, on both sides: not in the sea, not sunk into the hull. */
	private static void standing(ClientGameTestContext context, TestServerContext server,
								 TestServerConnection connection, int deck, String when) {
		double boards = deck + 1;
		Vec3 serverAt = server.computeOnServer(s -> connection.getServerPlayer().position());
		Vec3 clientAt = context.computeOnClient(client -> client.player.position());
		check(Math.abs(serverAt.y - boards) < 0.05, when + ", the player is off the deck on the server: " + serverAt);
		check(Math.abs(clientAt.y - boards) < 0.05, when + ", the player is off the deck on their client: " + clientAt);
	}

	private static void nudge(MultiBlockShipEntity ship, String name, double by) {
		try {
			var field = MultiBlockShipEntity.class.getDeclaredField(name);
			field.setAccessible(true);
			if (field.getType() == float.class) field.setFloat(ship, field.getFloat(ship) + (float) by);
			else field.setDouble(ship, field.getDouble(ship) + by);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not move the ship", e);
		}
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
	private void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
