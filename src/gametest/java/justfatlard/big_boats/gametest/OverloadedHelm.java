package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * A moored ship sails from beside something huge that she does not touch, and leaves it there. One
 * that is refused the helm only once her blocks are counted leaves the player on the server:
 * mounting her once ran that count inside the mount, threw, and kicked them.
 */
public final class OverloadedHelm implements FabricClientGameTest {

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
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 30, deck - 4, z - 30, x + 30, deck - 1, z + 30, "minecraft:water");
			fill(server, x - 30, deck, z - 30, x + 30, deck + 12, z + 30, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 3, "minecraft:oak_planks");
			fill(server, x - 1, deck + 1, z - 4, x + 1, deck + 2, z - 4, "minecraft:spruce_planks");
			server.runCommand("setblock %d %d %d minecraft:oak_slab[type=bottom]".formatted(x + 3, deck, z));
			BlockPos helm = new BlockPos(x, deck + 3, z - 4);
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(helm.getX(), helm.getY(), helm.getZ()));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z - 2));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			// A wall standing over her bottom slab. Their faces never meet, so she is afloat and leaves
			// it where it is, though it is more than the 2000 blocks any helm holds.
			fill(server, x + 3, deck + 1, z - 30, x + 3, deck + 40, z + 30, "minecraft:oak_planks");
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.isDocked(), "the ship is not moored after christening");
				int hers = ship.getBlockCount();
				var player = connection.getServerPlayer();
				ship.setLock(ShipLock.of(player.getUUID(), player.getGameProfile().name()));
				check(ship.tryMount(player), "a wall she does not touch kept her from sailing");
				check(!ship.isDocked() && ship.getBlockCount() == hers, "she sailed with " + ship.getBlockCount() + " blocks of her " + hers);
				check(s.overworld().getBlockState(new BlockPos(x + 3, deck + 1, z)).is(Blocks.OAK_PLANKS), "she took the wall she does not touch");
				check(s.overworld().getBlockState(new BlockPos(x + 3, deck, z)).isAir(), "she left her slab behind");
				player.stopRiding();
			});
			context.waitTicks(20);

			// Broken up under her helm until there is no ship to sail, which only the count can tell.
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - 3, deck, z - 5, x + 3, deck + 2, z + 4));
			boolean mounted = server.computeOnServer(s -> ship(s, origin).tryMount(connection.getServerPlayer()));
			check(!mounted, "a helm with nothing under it set sail");
			server.runOnServer(s -> {
				check(ship(s, origin).isDocked(), "the refused ship is not moored");
				check(!connection.getServerPlayer().isPassenger(), "the refused pilot is riding her");
			});
			context.waitTicks(5);
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().size()) == 1, "the refused pilot was disconnected");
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

	/** In slabs, since /fill stops at 32768 blocks. */
	private void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
