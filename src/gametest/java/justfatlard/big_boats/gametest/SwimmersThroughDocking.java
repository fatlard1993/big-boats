package justfatlard.big_boats.gametest;

import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
import justfatlard.big_boats.ship.ShipRiders;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Set;
import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Swimmers lie all round a long hull, and boats among them, as she docks forty degrees askew and her
 * ends swing over where they are: none is left inside her, none in the water is put ashore or sent
 * far, and the cow standing on her deck is still aboard.
 */
public final class SwimmersThroughDocking implements FabricClientGameTest {

	private static final double ASKEW = Math.toRadians(40);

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
			fill(server, x - 40, deck - 4, z - 40, x + 40, deck - 1, z + 40, "minecraft:water");
			fill(server, x - 40, deck, z - 40, x + 40, deck + 12, z + 40, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 10, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 4));

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x + 1, deck + 10, z));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			// Cast off with a cow at the helm, and the player sent to stand at her stern.
			int cow = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
				ship.undock();
				var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(rider);
				check(rider.startRiding(ship, true, false), "a second rider to keep her sailing");
				connection.getServerPlayer().stopRiding();
				return rider.getId();
			});
			// The player swims too, clear of her until she has turned.
			server.runCommand("tp @a %d %d %d".formatted(x + 14, deck - 1, z));
			for (int tick = 0; tick < 20; tick++) {
				server.runOnServer(s -> nudge(ship(s, origin), "yawRadians", (float) (ASKEW / 20)));
				context.waitTick();
			}
			List<Integer> swimmers = new CopyOnWriteArrayList<>();
			List<Vec3> swam = new CopyOnWriteArrayList<>();
			server.runOnServer(s -> {
				var level = s.overworld();
				Set<Entity> onHer = new ShipRiders().aboard(level, ship(s, origin), ship(s, origin).getBlocks(), ship(s, origin).pose(), new AABB(origin).inflate(60));
				check(onHer.stream().noneMatch(e -> e instanceof ServerPlayer), "the player swimming clear of her counts as aboard");
				for (int dx = -12; dx <= 12; dx++) for (int dz = -8; dz <= 14; dz++) {
					var one = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
					one.setNoAi(true);
					one.snapTo(x + dx + 0.5, deck - 0.6, z + dz + 0.5, 0, 0);
					level.addFreshEntity(one);
					swimmers.add(one.getId());
					swam.add(one.position());
				}
				s.overworld().getEntity(cow).stopRiding();
			});
			context.waitTicks(40);
			server.runOnServer(s -> {
				var level = s.overworld();
				check(!level.getBlockState(new BlockPos(x, deck, z)).isAir(), "she did not dock: the scene is wrong");
				int under = 0;
				for (int i = 0; i < swimmers.size(); i++) {
					Entity one = level.getEntity(swimmers.get(i));
					check(one != null, "a swimmer at " + swam.get(i) + " is gone");
					if (!level.noBlockCollision(one, one.getBoundingBox().move(swam.get(i).subtract(one.position())).deflate(0.01))) under++;
					check(level.noBlockCollision(one, one.getBoundingBox().deflate(0.01)), "a swimmer from " + swam.get(i) + " is in her hull at " + one.position());
					check(one.position().distanceTo(swam.get(i)) < 8, "a swimmer from " + swam.get(i) + " was sent to " + one.position());
				}
				check(under > 5, "she docked on only " + under + ": the scene is wrong");
				System.out.println("[big-boats test] PASSED SwimmersThroughDocking: " + under + " moved clear");
			});
		}
	}

	private static void nudge(MultiBlockShipEntity ship, String name, double by) {
		try {
			var field = MultiBlockShipEntity.class.getDeclaredField(name);
			field.setAccessible(true);
			if (field.getType() == float.class) field.setFloat(ship, field.getFloat(ship) + (float) by);
			else field.setDouble(ship, field.getDouble(ship) + by);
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

	/** In slabs, since /fill stops at 32768 blocks. */
	private void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
