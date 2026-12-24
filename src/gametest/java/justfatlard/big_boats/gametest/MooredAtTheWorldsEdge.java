package justfatlard.big_boats.gametest;

import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.detection.DetectionResult;
import justfatlard.big_boats.detection.FloodFillDetector;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * A ship moored on the lowest layer of the world, where a Windborne dive over the End's void puts
 * her, casts off again; and one built up to the highest is counted whole.
 */
public final class MooredAtTheWorldsEdge implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), z = origin.getZ();
			int bottom = server.computeOnServer(s -> s.overworld().getMinY());
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 8, bottom, z - 8, x + 8, bottom + 20, z + 8));
			server.runOnServer(s -> build(s.overworld(), new BlockPos(x, bottom, z), 1));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, bottom + 10, z + 1));
			context.waitTicks(60);
			server.runCommand("tp @a %s %d %s".formatted(x + 1.5, bottom + 1, z + 1.5));
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);

			server.runOnServer(s -> {
				var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(new BlockPos(x, bottom, z)).inflate(16));
				check(!ships.isEmpty(), "a ship on the lowest layer of the world was not christened");
				MultiBlockShipEntity ship = ships.get(0);
				check(ship.tryMount(connection.getServerPlayer()), "a ship on the lowest layer of the world would not cast off");
				check(!ship.isDocked(), "her pilot has the helm and she is still moored");
				check(s.overworld().getBlockState(new BlockPos(x, bottom, z)).isAir(), "she cast off and left her hull behind");
			});

			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos deck = new BlockPos(x, level.getMaxY(), z);
				build(level, deck, -1);
				var found = FloodFillDetector.detect(level, deck.below(), 100);
				check(found instanceof DetectionResult.Success ship && ship.blocks().size() == 10,
					"a ship on the highest layer of the world was not counted whole: " + found);
			});
		}
	}

	/** Nine planks and a helm, on the side of them given. */
	private static void build(ServerLevel level, BlockPos middle, int helmSide) {
		for (BlockPos plank : BlockPos.betweenClosed(middle.offset(-1, 0, -1), middle.offset(1, 0, 1))) {
			level.setBlockAndUpdate(plank, Blocks.OAK_PLANKS.defaultBlockState());
		}
		level.setBlockAndUpdate(middle.above(helmSide), BigBoats.HELM_BLOCK.defaultBlockState());
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
