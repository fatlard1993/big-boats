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
import net.minecraft.world.phys.AABB;

import java.util.Set;

/**
 * A ship at sea sounds like one to whoever is aboard, with the richer ambience on: the water laps
 * at her hull and her timbers creak, at the helm and on her deck, as a vanilla boat's rider hears
 * the water. Docked, she is only a build, and is quiet.
 */
public final class HeardAtSea implements FabricClientGameTest {
	private static final String LAPPING = "big-boats-justfatlard:lapping";

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			context.runOnClient(client -> ambienceOn(true));
			try {
				server.runCommand("gamerule advance_time false");
				server.runCommand("gamerule advance_weather false");
				server.runCommand("weather clear");
				server.runCommand("gamemode spectator @a");
				BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
				int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
				server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x - 20, deck - 4, z - 20, x + 20, deck - 1, z + 20));
				server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 20, deck, z - 20, x + 20, deck + 12, z + 20));
				server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck, z - 3, x + 2, deck, z + 3));
				server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 3));
				server.runCommand("summon big-boats-justfatlard:christening_bottle %.1f %d %.1f {Motion:[0.0,-0.4,0.0]}".formatted(x + 0.5, deck + 10, z - 1.5));
				context.waitTicks(60);
				server.runCommand("gamemode survival @a");
				server.runCommand("tp @a %d %d %d".formatted(x, deck + 1, z));
				context.waitTicks(100);
				check(!beds(context).contains(LAPPING), "a docked ship laps like one at sea: " + beds(context));

				server.runOnServer(s -> {
					MultiBlockShipEntity ship = ship(s, origin);
					check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
					ship.undock();
				});
				context.waitFor(client -> beds().contains(LAPPING), 200);

				// A cow at the wheel keeps her at sea while the player stands on her deck.
				server.runOnServer(s -> {
					MultiBlockShipEntity ship = ship(s, origin);
					var cow = net.minecraft.world.entity.EntityTypes.COW.create(s.overworld(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
					cow.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
					s.overworld().addFreshEntity(cow);
					check(cow.startRiding(ship, true, false), "a second rider to keep her sailing");
					connection.getServerPlayer().stopRiding();
				});
				context.waitTicks(100);
				check(beds(context).contains(LAPPING), "standing on her deck at sea, the water is not heard: " + beds(context));
			} finally {
				context.runOnClient(client -> ambienceOn(false));
			}
		}
	}

	private static Set<String> beds(ClientGameTestContext context) {
		return context.computeOnClient(client -> beds());
	}

	/** Reflected: this build compiles against Pandorical's main classes only, as {@link DrawnAtSea} says. */
	@SuppressWarnings("unchecked")
	private static Set<String> beds() {
		try {
			return (Set<String>) ambience().getMethod("beds").invoke(null);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not ask Pandorical's ambience what is playing", e);
		}
	}

	private static void ambienceOn(boolean on) {
		try {
			var set = ambience().getDeclaredMethod("setOn", boolean.class);
			set.setAccessible(true);
			set.invoke(null, on);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not turn Pandorical's richer ambience on", e);
		}
	}

	private static Class<?> ambience() throws ClassNotFoundException {
		return Class.forName("justfatlard.pandorical.client.ambience.Ambience");
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(32));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
