package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.AABB;

/**
 * The pilot's Y switches between the view behind the ship and the view from her helm, and the
 * helm view is what the next helm taken opens on.
 */
public final class HelmViewSwitch implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			server.runCommand("weather clear");
			server.runCommand("time set 2000");
			server.runCommand("gamemode spectator @a");
			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x - 20, deck - 4, z - 20, x + 20, deck - 1, z + 20));
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 20, deck, z - 20, x + 20, deck + 12, z + 20));
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck, z - 3, x + 2, deck, z + 3));
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck + 1, z + 3, x + 2, deck + 1, z + 3));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm[facing=south]".formatted(x, deck + 1, z - 3));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %.1f %d %.1f {Motion:[0.0,-0.4,0.0]}".formatted(x + 0.5, deck + 10, z + 0.5));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			board(context, server, connection, origin);
			context.waitFor(client -> client.options.getCameraType() == CameraType.THIRD_PERSON_BACK, 100);

			context.getInput().pressKey(InputConstants.KEY_Y);
			context.waitFor(client -> client.options.getCameraType() == CameraType.FIRST_PERSON, 100);
			if (Pictures.wanted()) {
				Pictures.settle(context, connection);
				context.takeScreenshot(TestScreenshotOptions.of("helm-view").withSize(Pictures.WIDTH, Pictures.HEIGHT).disableCounterPrefix());
			}

			// Step off, and the next helm taken opens on the helm view.
			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
			context.waitTicks(40);
			board(context, server, connection, origin);
			context.waitTicks(40);
			check(context.computeOnClient(client -> client.options.getCameraType()) == CameraType.FIRST_PERSON,
				"the next helm taken forgot the helm view");

			context.getInput().pressKey(InputConstants.KEY_Y);
			context.waitFor(client -> client.options.getCameraType() == CameraType.THIRD_PERSON_BACK, 100);
			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
		}
	}

	private static void board(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, BlockPos origin) {
		server.runOnServer(s -> {
			MultiBlockShipEntity ship = ship(s, origin);
			check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
		});
		context.waitTicks(20);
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
