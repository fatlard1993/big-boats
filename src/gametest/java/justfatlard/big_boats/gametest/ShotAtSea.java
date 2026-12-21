package justfatlard.big_boats.gametest;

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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A ship at sea shields whoever is aboard as her blocks would in port: an arrow shot at a pig on
 * her deck through the wall along one side thuds into the planks and the pig is not touched, while
 * one shot from the open side, the same way, hits it. And she burns as she would in port: a blaze's
 * fireball against her wall sets it alight, and a bucket of water thrown on it puts it out.
 */
public final class ShotAtSea implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			fill(server, x - 20, deck - 4, z - 20, x + 20, deck - 1, z + 20, "minecraft:water");
			fill(server, x - 20, deck, z - 20, x + 20, deck + 12, z + 20, "minecraft:air");
			fill(server, x - 2, deck, z - 3, x + 2, deck, z + 3, "minecraft:oak_planks");
			// The wall along her east side, two blocks high: the pig behind it is shot at from the east.
			fill(server, x + 2, deck + 1, z - 3, x + 2, deck + 2, z + 3, "minecraft:oak_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 1, z - 3));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %.1f %d %.1f {Motion:[0.0,-0.4,0.0]}".formatted(x + 0.5, deck + 10, z - 1.5));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");

			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes its pilot");
				ship.undock();
				var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				cow.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(cow);
				check(cow.startRiding(ship, true, false), "a second rider to keep her sailing");
				connection.getServerPlayer().stopRiding();
				connection.getServerPlayer().teleportTo(x - 12, deck + 1, z);
			});
			context.waitTicks(40);
			server.runOnServer(s -> check(ship(s, origin).getShipState() == MultiBlockShipEntity.ShipState.SAILING,
				"she never got under way: " + ship(s, origin).getShipState()));

			// Through the wall: from the east, at the pig's middle.
			server.runOnServer(s -> target(s, new Vec3(x + 0.5, deck + 1, z + 1.5)));
			server.runOnServer(s -> shoot(s, new Vec3(x + 8.5, deck + 1.5, z + 1.5), new Vec3(-2, 0, 0)));
			context.waitTicks(20);
			server.runOnServer(s -> {
				LivingEntity pig = pig(s, origin);
				check(pig.getHealth() == pig.getMaxHealth(), "the arrow went through her wall at sea and hit the pig: "
					+ pig.getHealth() + " of " + pig.getMaxHealth());
				pig.discard();
			});

			// The open side: from the west, the same height, nothing in the way but the air over her deck.
			server.runOnServer(s -> target(s, new Vec3(x + 0.5, deck + 1, z + 1.5)));
			server.runOnServer(s -> shoot(s, new Vec3(x - 7.5, deck + 1.5, z + 1.5), new Vec3(2, 0, 0)));
			context.waitTicks(20);
			server.runOnServer(s -> {
				LivingEntity pig = pig(s, origin);
				check(pig.getHealth() < pig.getMaxHealth(), "an arrow over her open side missed the pig: the scene proves nothing");
			});

			// A blaze's fireball against her wall sets it alight, as it would in port.
			server.runOnServer(s -> {
				var fireball = new net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball(
					s.overworld(), x + 8.5, deck + 1.5, z - 0.5, new Vec3(-1, 0, 0));
				s.overworld().addFreshEntity(fireball);
			});
			context.waitTicks(40);
			server.runOnServer(s -> check(ship(s, origin).fire().alight() > 0, "a fireball against her wall at sea set nothing alight"));

			// A bucket of water thrown on it from beside her puts it out.
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				int before = ship.fire().alight();
				var player = connection.getServerPlayer();
				player.teleportTo(s.overworld(), x + 4.5, deck + 1.5 - player.getEyeHeight(), z - 0.5, java.util.Set.of(), 90, 0, true);
				player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WATER_BUCKET));
				var thrown = justfatlard.big_boats.ship.sea.Fire.thrownWater(player, net.minecraft.world.InteractionHand.MAIN_HAND);
				check(thrown == net.minecraft.world.InteractionResult.SUCCESS, "a bucket thrown on her burning wall landed on nothing");
				check(ship.fire().alight() < before, "a bucket thrown on her burning wall put nothing out: " + ship.fire().alight() + " of " + before);
			});
		}
	}

	private static void target(MinecraftServer s, Vec3 at) {
		var pig = EntityTypes.PIG.create(s.overworld(), EntitySpawnReason.COMMAND);
		pig.setNoAi(true);
		pig.setNoGravity(true);
		pig.snapTo(at.x, at.y, at.z, 0, 0);
		s.overworld().addFreshEntity(pig);
	}

	private static void shoot(MinecraftServer s, Vec3 from, Vec3 motion) {
		Arrow arrow = EntityTypes.ARROW.create(s.overworld(), EntitySpawnReason.COMMAND);
		arrow.snapTo(from.x, from.y, from.z, 0, 0);
		arrow.setDeltaMovement(motion);
		s.overworld().addFreshEntity(arrow);
	}

	private static LivingEntity pig(MinecraftServer s, BlockPos origin) {
		var pigs = s.overworld().getEntitiesOfClass(net.minecraft.world.entity.animal.pig.Pig.class, new AABB(origin).inflate(32));
		check(pigs.size() == 1, "expected one pig on her deck, found " + pigs.size());
		return pigs.get(0);
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(32));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y1, z1, x2, y2, z2, block));
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
