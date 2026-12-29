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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What has been put on an unlocked ship since she docked sails with her whoever takes the helm, her
 * owner or a friend, in the open and with an island close alongside. A plank laid from her to
 * another moored ship goes with her; the other ship does not.
 */
public final class WhoeverSteers implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamemode creative @a");
			BlockPos here = server.computeOnServer(s -> connection.getServerPlayer().blockPosition()).above(12);
			List<String> wrong = new ArrayList<>();
			for (boolean owner : new boolean[] {true, false}) {
				for (boolean island : new boolean[] {false, true}) {
					String when = (owner ? "her owner" : "a friend") + " steering, " + (island ? "an island alongside" : "in the open");
					attempt(wrong, when, () -> castsOff(context, server, connection, here.offset(owner ? 40 : -40, 0, island ? 40 : -40), owner, island));
				}
			}
			attempt(wrong, "a plank between two ships", () -> leavesTheOther(context, server, connection, here));
			check(wrong.isEmpty(), String.join("; ", wrong));
		}
	}

	private static void castsOff(ClientGameTestContext context, TestServerContext server, TestServerConnection connection,
			BlockPos origin, boolean owner, boolean island) {
		int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
		ship(context, server, origin);
		if (island) {
			// Level with a slab of hers but not touching it, which is as near as land comes without holding her.
			fill(server, x + 4, deck, z - 8, x + 14, deck, z + 8, "minecraft:stone");
			set(server, new BlockPos(x + 3, deck, z), "minecraft:stone_slab[type=top]");
		}
		Map<BlockPos, String> added = new LinkedHashMap<>();
		added.put(new BlockPos(x - 3, deck, z), "minecraft:oak_planks");
		added.put(new BlockPos(x - 1, deck + 1, z), "minecraft:oak_fence");
		added.put(new BlockPos(x - 1, deck + 2, z), "minecraft:torch");
		added.put(new BlockPos(x, deck + 1, z + 1), "minecraft:chest");
		added.put(new BlockPos(x - 2, deck + 1, z - 2), "minecraft:white_carpet");
		added.put(new BlockPos(x - 1, deck + 1, z + 3), "minecraft:flower_pot");
		added.put(new BlockPos(x, deck + 1, z + 3), "minecraft:end_rod");
		added.put(new BlockPos(x + 1, deck + 1, z + 3), "minecraft:candle");
		added.put(new BlockPos(x - 2, deck + 1, z + 3), "minecraft:iron_bars");
		added.put(new BlockPos(x, deck + 1, z - 1), "minecraft:stone_button[face=floor]");
		added.put(new BlockPos(x - 2, deck - 1, z + 1), "minecraft:lantern[hanging=true]");
		added.put(new BlockPos(x - 1, deck - 1, z + 1), "minecraft:iron_chain");
		added.forEach((at, block) -> set(server, at, block));
		server.runOnServer(s -> {
			added.forEach((at, block) -> check(!s.overworld().getBlockState(at).isAir(), block + " would not stand where the test put it"));
			MultiBlockShipEntity ship = shipAt(s, origin);
			var player = connection.getServerPlayer();
			UUID whose = owner ? player.getUUID() : UUID.randomUUID();
			ship.setLock(ShipLock.of(whose, "Owner").published(true));
			check(ship.tryMount(player) && !ship.isDocked(), "she does not cast off");
			// Not air: her lamps are lit at sea by the game's own unseen light, where they stood.
			List<String> left = new ArrayList<>();
			added.forEach((at, block) -> { if (stands(s, at, block)) left.add(block); });
			player.stopRiding();
			check(left.isEmpty(), "left behind: " + left);
		});
		context.waitTicks(20);
	}

	private static void leavesTheOther(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, BlockPos origin) {
		// The other's side is one block off, where the plank goes.
		BlockPos other = origin.west(6);
		ship(context, server, origin);
		ship(context, server, other);
		BlockPos plank = origin.west(3), theirs = origin.west(4);
		set(server, plank, "minecraft:spruce_planks");
		server.runOnServer(s -> {
			check(!s.overworld().getBlockState(theirs).isAir(), "the other ship is not where the plank reaches");
			MultiBlockShipEntity ship = shipAt(s, origin), beside = shipAt(s, other);
			check(ship != beside, "the test found one ship twice");
			var player = connection.getServerPlayer();
			int hers = ship.getBlocks().size(), its = beside.getBlocks().size();
			check(ship.tryMount(player) && !ship.isDocked(), "she does not cast off");
			int took = ship.getBlocks().size() - hers;
			boolean stands = !s.overworld().getBlockState(theirs).isAir();
			player.stopRiding();
			check(took == 1 && stands, "she took " + took + " blocks, the plank and " + (took - 1) + " of the other ship's " + its);
		});
		context.waitTicks(20);
	}

	private static void ship(ClientGameTestContext context, TestServerContext server, BlockPos origin) {
		int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
		fill(server, x - 2, deck, z - 4, x + 1, deck, z + 4, "minecraft:oak_planks");
		set(server, new BlockPos(x + 2, deck, z), "minecraft:oak_slab[type=bottom]");
		set(server, new BlockPos(x, deck + 1, z - 4), "big-boats-justfatlard:helm");
		server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x - 1, deck + 10, z));
		context.waitTicks(60);
		server.runOnServer(s -> check(shipAt(s, origin).isDocked(), "she is not moored after christening"));
	}

	/** The ship whose helm stands on this deck. */
	private static MultiBlockShipEntity shipAt(MinecraftServer s, BlockPos origin) {
		BlockPos helm = origin.offset(0, 1, -4);
		return s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(12)).stream()
			.filter(ship -> helm.equals(ship.getHelmBlockPos())).findFirst()
			.orElseThrow(() -> new AssertionError("no ship: the scene never christened"));
	}

	private static boolean stands(MinecraftServer s, BlockPos at, String block) {
		return BuiltInRegistries.BLOCK.getKey(s.overworld().getBlockState(at).getBlock()).toString().equals(block.replaceFirst("\\[.*", ""));
	}

	private static void attempt(List<String> wrong, String when, Runnable scene) {
		try {
			scene.run();
		} catch (AssertionError e) {
			wrong.add(when + ": " + e.getMessage());
		}
	}

	private static void set(TestServerContext server, BlockPos at, String block) {
		server.runCommand("setblock %d %d %d %s".formatted(at.getX(), at.getY(), at.getZ(), block));
	}

	private static void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y1, z1, x2, y2, z2, block));
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
