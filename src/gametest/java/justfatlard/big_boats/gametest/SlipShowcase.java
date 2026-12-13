package justfatlard.big_boats.gametest;

import justfatlard.big_boats.integration.BoatwrightsSlip;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.village_builder.building.StructureEntry;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The picture of the boatwright's slip for the readme: a pond dug beside where the world starts, the
 * slip built on its shore through Village Builder's own placement, and her boat moored alongside.
 */
public final class SlipShowcase implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// Only a picture comes of this, so without -Ppictures its world is not built at all.
		if (!Pictures.wanted()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			Pictures.stage(context, server, Pictures.MORNING);

			BlockPos center = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = center.getX(), y = center.getY() - 1, z = center.getZ();
			server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x + 10, y - 2, z - 10, x + 30, y, z + 10));
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x + 9, y + 1, z - 11, x + 31, y + 8, z + 11));
			context.waitTicks(5);

			BlockPos origin = server.computeOnServer(s -> {
				var level = s.overworld();
				StructureEntry entry = justfatlard.village_builder.Main.STRUCTURE_REGISTRY.get(BoatwrightsSlip.ID);
				BlockPos site = entry.siteFinder().findSite(level, center, level.getRandom());
				if (site == null) throw new AssertionError("no shore for the slip in the picture");
				if (!justfatlard.village_builder.Main.BUILDING_MANAGER.placeBuildPlan(level, site, entry.planProvider(),
						"plains", entry.clearanceSize(), center, true)) {
					throw new AssertionError("Village Builder could not build the slip in the picture");
				}
				return site;
			});
			context.waitTicks(5);

			// From over the water, off her bow and a little above, looking back at the slip and shore.
			Vec3 middle = new Vec3(origin.getX() + 4.0, y + 1.0, origin.getZ() + 3.5);
			Pictures.look(server, middle.add(12.0, 5.0, 9.0), middle);
			Pictures.shoot(context, connection, "slip");
		}
	}
}
