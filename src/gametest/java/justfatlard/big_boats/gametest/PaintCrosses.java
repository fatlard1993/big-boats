package justfatlard.big_boats.gametest;

import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.chest_utils.block.DyedChests;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * A chest and a barrel painted in Chest Utils are aboard with their colours: under way nothing stays
 * filed where they stood, and where she docks each has its own again, for everybody to see.
 */
public final class PaintCrosses implements FabricClientGameTest {
	private static final List<Block> BOXES = List.of(Blocks.CHEST, Blocks.BARREL);
	private static final List<String> COLOURS = List.of("red", "blue");

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamemode spectator @a");
			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			server.runCommand("fill %d %d %d %d %d %d minecraft:water".formatted(x - 12, deck - 3, z - 12, x + 12, deck - 1, z + 12));
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 12, deck, z - 12, x + 12, deck + 10, z + 12));
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - 2, deck - 1, z - 3, x + 2, deck - 1, z + 2));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck, z - 3));
			BlockPos[] stood = {origin.offset(-1, 0, 1), origin.offset(1, 0, 1)};
			server.runOnServer(s -> {
				for (int i = 0; i < 2; i++) {
					s.overworld().setBlockAndUpdate(stood[i], BOXES.get(i).defaultBlockState());
					DyedChests.get(s.overworld()).paint(s.overworld(), stood[i], COLOURS.get(i));
				}
			});
			server.runCommand("summon big-boats-justfatlard:christening_bottle %.1f %d %.1f {Motion:[0.0,-0.4,0.0]}".formatted(x + 2.5, deck + 8, z + 0.5));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
				ship.undock();
			});
			context.waitTicks(10);
			server.runOnServer(s -> {
				for (int i = 0; i < 2; i++) {
					check(s.overworld().getBlockState(stood[i]).isAir(), "she is not under way: " + s.overworld().getBlockState(stood[i]));
					check(DyedChests.get(s.overworld()).colourAt(stood[i]) == null, "the " + COLOURS.get(i) + " paint stayed behind when she sailed");
				}
				connection.getServerPlayer().stopRiding();
			});
			context.waitTicks(20);
			server.runOnServer(s -> {
				check(ship(s, origin).getShipState() == MultiBlockShipEntity.ShipState.DOCKED, "she did not dock");
				for (int i = 0; i < 2; i++) {
					BlockPos at = null;
					for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-10, -3, -10), origin.offset(10, 6, 10))) {
						if (s.overworld().getBlockState(pos).is(BOXES.get(i))) at = pos.immutable();
					}
					check(at != null, "she docked without her " + BOXES.get(i));
					String colour = DyedChests.get(s.overworld()).colourAt(at);
					check(COLOURS.get(i).equals(colour), BOXES.get(i) + " went to sea " + COLOURS.get(i) + " and docked " + colour);
				}
			});
		}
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
