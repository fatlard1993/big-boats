package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A ship takes the cushions on her own deck to sea and leaves everybody else's: one on a pier
 * alongside, touching a boom of hers, and one further along it stay where they were put, through her
 * casting off, sailing and docking. The one aboard goes with her, and so does one set down on her
 * deck at sea.
 */
public final class CushionsAshoreStay implements FabricClientGameTest {
	private static final int SAILED = 6;

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			world.getConnection().waitForChunksRender();
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> world.getConnection().getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 25, deck - 3, z - 25, x + 25, deck - 1, z + 25, "minecraft:water");
			fill(server, x - 25, deck, z - 25, x + 25, deck + 12, z + 25, "minecraft:air");
			// The pier stands a block off her deck, or it would be part of her; a boom on her deck
			// reaches across to the side of the cushion that lies on it.
			fill(server, x + 3, deck - 1, z - 4, x + 7, deck, z + 4, "minecraft:stone");
			fill(server, x - 2, deck, z - 4, x + 1, deck, z + 6, "minecraft:oak_planks");
			fill(server, x + 1, deck + 1, z, x + 2, deck + 1, z, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 4));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 10, z));
			context.waitTicks(60);

			Vec3 aboardAt = new Vec3(x + 0.5, deck + 1, z + 3.5);
			Vec3 alongsideAt = new Vec3(x + 3.5, deck + 1, z + 0.5);
			Vec3 ashoreAt = new Vec3(x + 6.5, deck + 1, z + 2.5);
			int aboard = cushion(server, aboardAt);
			int alongside = cushion(server, alongsideAt);
			int ashore = cushion(server, ashoreAt);
			context.waitTicks(5);

			int cow = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(rider);
				check(rider.startRiding(ship, true, false), "the cow takes the helm");
				ship.undock();
				check(!ship.isDocked(), "she casts off");
				return rider.getId();
			});
			for (int tick = 0; tick < SAILED * 5; tick++) {
				server.runOnServer(s -> sail(ship(s, origin), -0.2));
				context.waitTick();
			}
			int setDownAtSea = cushion(server, new Vec3(x + 0.5 - SAILED, deck + 1, z + 1.5));
			// Past the ship's look round for cushions, and the game's own for what one rests on.
			context.waitTicks(130);
			at(server, alongside, alongsideAt, "while she sails, the cushion on the pier alongside");
			at(server, ashore, ashoreAt, "while she sails, the cushion on the pier");
			at(server, aboard, aboardAt.add(-SAILED, 0, 0), "while she sails, the cushion aboard");

			server.runOnServer(s -> s.overworld().getEntity(cow).stopRiding());
			context.waitTicks(130);
			at(server, alongside, alongsideAt, "after she docked, the cushion on the pier alongside");
			at(server, ashore, ashoreAt, "after she docked, the cushion on the pier");
			at(server, aboard, aboardAt.add(-SAILED, 0, 0), "after she docked, the cushion aboard");
			at(server, setDownAtSea, new Vec3(x + 0.5 - SAILED, deck + 1, z + 1.5), "after she docked, the cushion set down at sea");
		}
	}

	private static int cushion(TestServerContext server, Vec3 at) {
		return server.computeOnServer(s -> {
			Cushion cushion = new Cushion(EntityTypes.CUSHION, s.overworld());
			cushion.setPos(at.x, at.y, at.z);
			s.overworld().addFreshEntity(cushion);
			return cushion.getId();
		});
	}

	private static void at(TestServerContext server, int id, Vec3 spot, String which) {
		server.runOnServer(s -> {
			Entity cushion = s.overworld().getEntity(id);
			check(cushion != null, which + " is gone");
			check(cushion.position().distanceTo(spot) < 0.1, which + " is at " + cushion.position() + ", not " + spot);
		});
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
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(60));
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
