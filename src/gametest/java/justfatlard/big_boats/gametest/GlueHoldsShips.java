package justfatlard.big_boats.gametest;

import java.util.List;
import java.util.UUID;
import justfatlard.big_boats.ChristeningBottleEntity;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import justfatlard.kragle.Glue;
import justfatlard.kragle.Kragle;
import justfatlard.kragle.KragleMarks;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * Somebody else's glue keeps a block out of a ship as it keeps it from being broken: a glued hull is
 * christened only by a player the glue is for, and a glued block built against her later sails only
 * with one. Their own glue goes with the block and is on it where she docks.
 */
public final class GlueHoldsShips implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			var connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamemode spectator @a");
			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 30, deck - 4, z - 30, x + 30, deck - 1, z + 30, "minecraft:water");
			fill(server, x - 30, deck, z - 30, x + 30, deck + 12, z + 30, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 3, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d minecraft:spruce_planks".formatted(x, deck + 1, z - 4));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 2, z - 4));

			Glue somebodys = new Glue(List.of(new Glue.Owner(UUID.randomUUID(), "Somebody")));
			BlockPos plank = new BlockPos(x + 2, deck, z + 3);
			server.runOnServer(s -> {
				KragleMarks.get(s.overworld()).glue(plank, somebodys);
				check(!Kragle.mayTouch(s.overworld(), connection.getServerPlayer(), plank), "the player may touch anybody's glue, so nothing here is tested");
			});
			christen(context, world, origin);
			server.runOnServer(s -> check(ship(s, origin) == null, "a stranger made a ship of a glued hull"));

			Glue theirs = server.computeOnServer(s -> new Glue(List.of(new Glue.Owner(connection.getServerPlayer().getUUID(), "Them"))));
			server.runOnServer(s -> KragleMarks.get(s.overworld()).glue(plank, theirs));
			christen(context, world, origin);
			server.runOnServer(s -> check(ship(s, origin) != null, "the glue's own player could not make a ship of the hull"));

			// Unlocked, and somebody else's: the player is a friend at the helm. Two blocks built on since, one
			// of nobody's and one glued by somebody; and moored against a glued wall with a loose block behind it.
			BlockPos wall = new BlockPos(x + 3, deck, z), behind = new BlockPos(x + 4, deck, z);
			BlockPos own = new BlockPos(x + 1, deck + 1, z), others = new BlockPos(x - 1, deck + 1, z);
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				level.setBlockAndUpdate(own, Blocks.BRICKS.defaultBlockState());
				level.setBlockAndUpdate(others, Blocks.BRICKS.defaultBlockState());
				KragleMarks.get(level).glue(others, somebodys);
				level.setBlockAndUpdate(wall, Blocks.BRICKS.defaultBlockState());
				level.setBlockAndUpdate(behind, Blocks.BOOKSHELF.defaultBlockState());
				KragleMarks.get(level).glue(wall, somebodys);
				ship(s, origin).setLock(ShipLock.of(UUID.randomUUID(), "Owner").published(true));
			});
			server.runCommand("gamemode survival @a");
			server.runOnServer(s -> check(ship(s, origin).tryMount(connection.getServerPlayer()), "she takes no pilot"));
			context.waitTicks(10);
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				check(!ship(s, origin).isDocked(), "she never cast off");
				check(level.getBlockState(others).is(Blocks.BRICKS), "she sailed off with somebody else's glued block");
				check(KragleMarks.get(level).isGlued(others), "it lost its glue");
				check(level.getBlockState(wall).is(Blocks.BRICKS), "she sailed off with the glued wall she lay against");
				check(level.getBlockState(behind).is(Blocks.BOOKSHELF), "she reached through a glued wall for what stood behind it");
				check(level.getBlockState(own).isAir(), "the block that is nobody's stayed ashore");
				check(!KragleMarks.get(level).isGlued(plank), "her own glue stayed at the mooring");
				level.setBlockAndUpdate(others, Blocks.AIR.defaultBlockState());
				ship(s, origin).getPassengers().forEach(net.minecraft.world.entity.Entity::stopRiding);
			});
			context.waitTicks(20);
			server.runOnServer(s -> {
				check(ship(s, origin).isDocked(), "she never docked");
				Glue back = KragleMarks.get(s.overworld()).ownerOf(plank);
				check(back != null && back.sameOwners(theirs), "her glued plank docked glued by " + (back == null ? "nobody" : back.names()));
			});
		}
	}

	/** A bottle of the player's own, broken over the deck. */
	private static void christen(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
		TestServerContext server = world.getServer();
		server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(origin.getX(), origin.getY() + 6, origin.getZ()));
		server.runOnServer(s -> {
			ServerPlayer player = world.getConnection().getServerPlayer();
			var bottles = s.overworld().getEntitiesOfClass(ChristeningBottleEntity.class, new AABB(origin).inflate(16));
			check(bottles.size() == 1, "there are " + bottles.size() + " bottles in the air");
			bottles.get(0).setOwner(player);
		});
		context.waitTicks(60);
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(32));
		return ships.isEmpty() ? null : ships.get(0);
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
