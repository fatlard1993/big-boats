package justfatlard.big_boats.gametest;

import com.mojang.authlib.GameProfile;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

/**
 * A locked ship is altered only by her owner and her crew. Somebody the lock leaves out cannot
 * break her blocks or her helm while she is moored. Unlocked, anybody can break her, and a stranger
 * taking her helm adds the blocks she touches, as a crewmate does.
 */
public final class LockedShipStaysWhole implements FabricClientGameTest {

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
			int top = deck + 1;
			fill(server, x - 30, deck - 4, z - 30, x + 30, deck - 1, z + 30, "minecraft:water");
			fill(server, x - 30, deck, z - 30, x + 30, deck + 12, z + 30, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 3, "minecraft:oak_planks");
			fill(server, x - 1, top, z - 4, x + 1, top + 1, z - 4, "minecraft:spruce_planks");
			BlockPos helm = new BlockPos(x, deck + 3, z - 4);
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(helm.getX(), helm.getY(), helm.getZ()));

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z - 2));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			UUID owner = UUID.randomUUID();
			UUID crew = UUID.randomUUID();
			BlockPos corner = new BlockPos(x - 2, deck, z + 3);
			BlockPos crewCorner = new BlockPos(x + 2, deck, z + 3);
			int christened = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.isDocked(), "the ship is not moored after christening");
				ship.setLock(ShipLock.of(owner, "Owner").with(new ShipLock.Share(crew, "Crew")));
				return ship.getBlocks().size();
			});

			// Somebody the lock leaves out: neither a deck plank nor the helm comes up.
			boolean[] strangerBroke = server.computeOnServer(s -> {
				ServerLevel level = s.overworld();
				FakePlayer stranger = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Stranger"));
				return new boolean[] {stranger.gameMode.destroyBlock(corner), stranger.gameMode.destroyBlock(helm)};
			});
			check(!strangerBroke[0], "somebody the lock leaves out broke a plank of a locked ship");
			check(!strangerBroke[1], "somebody the lock leaves out broke the helm of a locked ship");
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				check(level.getBlockState(corner).is(Blocks.OAK_PLANKS), "the refused plank is gone");
				check(level.getBlockState(helm).is(justfatlard.big_boats.BigBoats.HELM_BLOCK), "the refused helm is gone");
				check(!s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(32)).isEmpty(),
					"the ship was disbanded by a refused break");
			});

			// The crew may: a plank comes up for them.
			boolean crewBroke = server.computeOnServer(s -> {
				FakePlayer crewmate = FakePlayer.get(s.overworld(), new GameProfile(crew, "Crew"));
				return crewmate.gameMode.destroyBlock(crewCorner);
			});
			check(crewBroke, "the crew could not break a plank of their own ship");
			check(server.computeOnServer(s -> s.overworld().getBlockState(crewCorner).isAir()), "the crew's plank still stands");
			server.runCommand("setblock %d %d %d minecraft:oak_planks".formatted(crewCorner.getX(), crewCorner.getY(), crewCorner.getZ()));

			// A plank set against her side, and the ship made public: anyone may sail her, and a
			// stranger at the helm takes the plank along.
			boolean anybodyBroke = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				ship.setLock(ship.getLock().published(true));
				FakePlayer stranger = FakePlayer.get(s.overworld(), new GameProfile(UUID.randomUUID(), "Stranger"));
				return stranger.gameMode.destroyBlock(corner);
			});
			check(anybodyBroke, "an unlocked ship kept a stranger from breaking her plank");
			server.runCommand("setblock %d %d %d minecraft:oak_planks".formatted(corner.getX(), corner.getY(), corner.getZ()));
			BlockPos touching = new BlockPos(x + 3, deck, z);
			server.runCommand("setblock %d %d %d minecraft:oak_planks".formatted(touching.getX(), touching.getY(), touching.getZ()));
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				ship.setLock(ship.getLock().published(true));
				check(ship.tryMount(connection.getServerPlayer()), "a public ship refused a stranger at the helm");
				check(!ship.isDocked(), "the ship did not set sail for the stranger");
			});
			int strangerSailed = server.computeOnServer(s -> ship(s, origin).getBlocks().size());
			check(strangerSailed == christened + 1,
				"a stranger at the helm of an unlocked ship left ashore what she touched: " + christened + " blocks became " + strangerSailed);
			check(server.computeOnServer(s -> s.overworld().getBlockState(touching).isAir()),
				"the plank that went aboard still stands ashore");

			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
			context.waitTicks(20);

			// Locked again, with the player among her crew: so does one on her other side.
			server.runCommand("setblock %d %d %d minecraft:oak_planks".formatted(x - 3, deck, z));
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.isDocked(), "she docked when her pilot stepped off");
				var player = connection.getServerPlayer();
				ship.setLock(ship.getLock().published(false)
					.with(new ShipLock.Share(player.getUUID(), player.getGameProfile().name())));
				check(ship.tryMount(player), "the crew could not take the helm");
			});
			int crewSailed = server.computeOnServer(s -> ship(s, origin).getBlocks().size());
			check(crewSailed == christened + 2, "the crew's ship did not take on the plank she touched: " + christened + " blocks became " + crewSailed);
			server.runOnServer(s -> connection.getServerPlayer().stopRiding());
			context.waitTicks(20);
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
