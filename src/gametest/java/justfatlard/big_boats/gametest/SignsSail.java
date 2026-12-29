package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.item.DyeColor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Signs of every kind, a hanging lantern and a cocoa pod put on a moored ship cast off with her and
 * come back up where she docks, words and all, in the open and with an island lying close alongside: near other
 * blocks she takes only what meets hers, and a hanging sign is drawn short of what it hangs from.
 * One hung out over the island does not hold her to it.
 */
public final class SignsSail implements FabricClientGameTest {
	private static final int SAILED = 12;

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			world.getConnection().waitForChunksRender();
			server.runCommand("gamemode spectator @a");
			BlockPos here = server.computeOnServer(s -> world.getConnection().getServerPlayer().blockPosition()).above(12);
			List<String> wrong = new ArrayList<>();
			for (boolean island : new boolean[] {false, true}) {
				try {
					sails(context, server, here.south(island ? 40 : -40), island);
				} catch (AssertionError e) {
					wrong.add((island ? "beside an island: " : "in the open: ") + e.getMessage());
				}
			}
			check(wrong.isEmpty(), String.join("; ", wrong));
		}
	}

	private static void sails(ClientGameTestContext context, TestServerContext server, BlockPos origin, boolean island) {
		int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
		fill(server, x - 2, deck, z - 4, x + 1, deck, z + 4, "minecraft:oak_planks");
		// A mast with a yard out over where the island will be, and her side a slab beside its edge.
		fill(server, x, deck + 1, z + 2, x, deck + 4, z + 2, "minecraft:jungle_log");
		fill(server, x + 1, deck + 4, z + 2, x + 4, deck + 4, z + 2, "minecraft:oak_planks");
		server.runCommand("setblock %d %d %d minecraft:oak_slab[type=bottom]".formatted(x + 2, deck, z));
		server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 4));
		server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x - 1, deck + 10, z));
		context.waitTicks(60);
		server.runOnServer(s -> check(ship(s, origin).isDocked(), "she is christened and moored"));

		if (island) fill(server, x + 3, deck, z - 8, x + 14, deck, z + 8, "minecraft:stone");
		if (island) {
			server.runCommand("setblock %d %d %d minecraft:stone_slab[type=top]".formatted(x + 3, deck, z));
			fill(server, x + 4, deck + 1, z + 2, x + 4, deck + 2, z + 2, "minecraft:stone");
		}
		Map<BlockPos, String> fixed = new LinkedHashMap<>();
		fixed.put(new BlockPos(x - 1, deck + 1, z - 1), "minecraft:oak_sign[rotation=4]");
		fixed.put(new BlockPos(x - 1, deck + 3, z + 2), "minecraft:oak_wall_sign[facing=west]");
		fixed.put(new BlockPos(x + 2, deck + 3, z + 2), "minecraft:oak_hanging_sign[rotation=0]");
		fixed.put(new BlockPos(x + 4, deck + 3, z + 2), "minecraft:oak_hanging_sign[rotation=0]");
		fixed.put(new BlockPos(x, deck + 4, z + 3), "minecraft:oak_wall_hanging_sign[facing=east]");
		fixed.put(new BlockPos(x + 3, deck + 3, z + 2), "minecraft:lantern[hanging=true]");
		fixed.put(new BlockPos(x, deck + 2, z + 1), "minecraft:cocoa[facing=south]");
		fixed.put(new BlockPos(x + 2, deck + 1, z), "minecraft:oak_sign[rotation=0]");
		fixed.forEach((at, block) -> server.runCommand("setblock %d %d %d %s".formatted(at.getX(), at.getY(), at.getZ(), block)));
		server.runOnServer(s -> fixed.forEach((at, block) -> {
			check(!s.overworld().getBlockState(at).isAir(), block + " would not stand where the test put it");
			if (s.overworld().getBlockEntity(at) instanceof SignBlockEntity sign) {
				List<Component> words = List.of(Component.literal(block), Component.empty(), Component.empty(), Component.empty());
				sign.setText(new SignText(words, words, DyeColor.BLACK, false), SignTextSlot.FRONT);
			}
		}));

		int cow = server.computeOnServer(s -> {
			MultiBlockShipEntity ship = ship(s, origin);
			var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
			rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
			s.overworld().addFreshEntity(rider);
			check(rider.startRiding(ship, true, false), "the cow takes the helm");
			ship.undock();
			check(!ship.isDocked(), "an island alongside keeps her in port");
			List<String> left = new ArrayList<>();
			fixed.forEach((at, block) -> { if (!s.overworld().getBlockState(at).isAir() && !s.overworld().getBlockState(at).is(Blocks.LIGHT)) left.add(block); });
			check(left.isEmpty(), "left behind as she cast off: " + left);
			check(!island || s.overworld().getBlockState(new BlockPos(x + 4, deck + 2, z + 2)).is(Blocks.STONE), "she took the island's stone from under a sign");
			return rider.getId();
		});
		for (int tick = 0; tick < SAILED * 5; tick++) {
			server.runOnServer(s -> sail(ship(s, origin), -0.2));
			context.waitTick();
		}
		check(context.computeOnClient(client -> wordsAtSea()), "the words on her signs never reached the player's game");
		server.runOnServer(s -> s.overworld().getEntity(cow).stopRiding());
		context.waitTicks(20);
		server.runOnServer(s -> {
			check(ship(s, origin).isDocked(), "she docks");
			fixed.forEach((was, block) -> {
				BlockPos at = was.west(SAILED);
				String kind = block.substring(0, block.indexOf('['));
				check(BuiltInRegistries.BLOCK.getKey(s.overworld().getBlockState(at).getBlock()).toString().equals(kind),
					"after she docked, where " + block + " belongs is " + s.overworld().getBlockState(at));
				if (s.overworld().getBlockEntity(at) instanceof SignBlockEntity sign) {
					check(sign.getText(SignTextSlot.FRONT).getMessages(false).getFirst().getString().equals(block), "after she docked, " + block + " has lost its words");
				}
			});
		});
		// Cast off again with them all hers, one of them resting on nothing of the island's.
		server.runOnServer(s -> {
			check(s.overworld().getEntity(cow).startRiding(ship(s, origin), true, false), "the cow takes the helm again");
			if (ship(s, origin).isDocked()) ship(s, origin).undock();
			check(!ship(s, origin).isDocked(), "she casts off again");
		});
	}

	/** Whether this client was sent the words of all her signs; a Pandorical from before it drew them has nowhere to look. */
	private static boolean wordsAtSea() {
		try {
			var byId = (Map<?, ?>) Class.forName("justfatlard.pandorical.client.structure.StructureManager").getMethod("byId").invoke(null);
			for (Object structure : byId.values()) {
				var signs = structure.getClass().getDeclaredField("signs");
				signs.setAccessible(true);
				if (structure.getClass().getField("visible").getBoolean(structure) && ((Map<?, ?>) signs.get(structure)).size() == 6) return true;
			}
		} catch (NoSuchFieldException e) {
			if (!e.getMessage().equals("signs")) throw new AssertionError("could not read whether a structure is drawn", e);
			System.out.println("[big-boats test] SKIPPED the words at sea: this Pandorical draws none");
			return true;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not read the signs of a structure", e);
		}
		return false;
	}

	private static void sail(MultiBlockShipEntity ship, double by) {
		try {
			var helmX = MultiBlockShipEntity.class.getDeclaredField("helmX");
			helmX.setAccessible(true);
			helmX.setDouble(ship, helmX.getDouble(ship) + by);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not move the ship", e);
		}
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(30));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}

	private static void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y1, z1, x2, y2, z2, block));
	}
}
