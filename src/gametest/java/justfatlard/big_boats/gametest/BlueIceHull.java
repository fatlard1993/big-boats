package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Water beside blue ice turns to brittle ice whenever anything near it changes, so a ship with blue
 * ice below her waterline is ringed in it wherever she docks. An unenchanted helm must still take
 * her out of that ring, even in the hands of somebody who cannot add it to her: brittle ice gives
 * under any hull, and never becomes part of one.
 */
public final class BlueIceHull implements FabricClientGameTest {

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
			fill(server, x - 60, deck - 4, z - 60, x + 60, deck - 1, z + 60, "minecraft:water");
			fill(server, x - 60, deck, z - 60, x + 60, deck + 12, z + 60, "minecraft:air");
			fill(server, x - 1, deck, z - 2, x + 1, deck, z + 2, "minecraft:oak_planks");
			// Her keel: blue ice under the deck, below the waterline.
			fill(server, x - 1, deck - 1, z - 2, x + 1, deck - 1, z + 2, "minecraft:blue_ice");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 2));

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			// Somebody else's public ship: anyone may sail her, but a stranger at the helm adds
			// nothing she touches, so the ice cannot simply come aboard and has to give way.
			int built = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.isDocked(), "the ship is not moored after christening");
				ship.setLock(ShipLock.of(UUID.randomUUID(), "Owner").published(true));
				return ship.getBlocks().size();
			});

			Vec3 start = sail(context, server, connection, origin);
			double run = server.computeOnServer(s -> ship(s, origin).position().distanceTo(start));
			check(run > 4, "she could not sail from where she was built: she moved " + run + ": the test cannot tell");

			// Docking in open water freezes a ring of brittle ice against her keel.
			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
			context.waitTicks(20);
			BlockPos keel = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.isDocked(), "she did not dock when her pilot stepped off");
				ServerLevel level = s.overworld();
				for (BlockPos p : BlockPos.betweenClosed(ship.blockPosition().offset(-6, -3, -6), ship.blockPosition().offset(6, 3, 6))) {
					if (level.getBlockState(p).is(Blocks.BLUE_ICE)) return p.immutable();
				}
				throw new AssertionError("her blue-ice keel is not in the world after docking");
			});
			check(server.computeOnServer(s -> ringedAround(s.overworld(), keel)),
				"docking froze no brittle ice beside her keel: the test cannot tell");

			// And she sails out of it, with an unenchanted helm.
			Vec3 moored = sail(context, server, connection, origin);
			double second = server.computeOnServer(s -> ship(s, origin).position().distanceTo(moored));
			int after = server.computeOnServer(s -> ship(s, origin).getBlocks().size());
			check(after == built, "the brittle ice joined her hull: " + built + " blocks became " + after);
			check(built == 31, "the brittle ice her keel froze where she was built joined her hull: she was christened with "
				+ built + " blocks, not her 31 of deck, keel and helm");
			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
			context.waitTicks(20);
		}
	}

	/** Mount her and hold full ahead for a few seconds; where she started. */
	private static Vec3 sail(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, BlockPos origin) {
		Vec3 start = server.computeOnServer(s -> {
			MultiBlockShipEntity ship = ship(s, origin);
			check(ship.tryMount(connection.getServerPlayer()), "the ship takes her pilot");
			return ship.position();
		});
		Input ahead = new Input(true, false, false, false, false, false, false);
		for (int tick = 0; tick < 80; tick++) {
			server.runOnServer(s -> PlayerInputStorage.setInput(connection.getServerPlayer().getUUID(), ahead));
			context.waitTick();
		}
		server.runOnServer(s -> PlayerInputStorage.setInput(connection.getServerPlayer().getUUID(), Input.EMPTY));
		return start;
	}

	private static boolean ringedAround(ServerLevel level, BlockPos anyKeel) {
		for (BlockPos p : BlockPos.betweenClosed(anyKeel.offset(-4, 0, -4), anyKeel.offset(4, 0, 4))) {
			if (level.getBlockState(p).is(Blocks.BRITTLE_ICE)) return true;
		}
		return false;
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
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
