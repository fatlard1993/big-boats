package justfatlard.big_boats.gametest;

import java.util.ArrayList;
import java.util.List;
import justfatlard.big_boats.ship.Christening;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShotsAtSea;
import justfatlard.big_boats.ship.sea.AtSea;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Two ships side by side at sea, each with a wall along her east side. A shot told it is leaving the
 * first goes out through her wall; the second stops it, and so does the first when it comes back, or
 * when she has been in port since.
 */
public final class ShotLeavesShip implements FabricClientGameTest {
	private static final int APART = 9;

	private final List<String> failed = new ArrayList<>();

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		failed.clear();
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			world.getConnection().waitForChunksRender();
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamemode spectator @a");
			BlockPos at = server.computeOnServer(s -> world.getConnection().getServerPlayer().blockPosition());
			fill(server, at.offset(-12, -4, -12), at.offset(24, -1, 12), "water");
			fill(server, at.offset(-12, 0, -12), at.offset(24, 14, 12), "air");
			MultiBlockShipEntity first = launch(context, server, at);
			MultiBlockShipEntity second = launch(context, server, at.offset(APART, 0, 0));
			sail(context, server, first, second);

			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				Vec3 deck = Vec3.atCenterOf(at).add(0, 1, 1);
				Vec3 between = deck.add(4, 0, 0);
				Vec3 pastBoth = deck.add(APART + 5, 0, 0);
				check("a shot nobody spoke for is stopped by her wall", first == struck(level, snowball(level), deck, between));

				Projectile shot = snowball(level);
				ShotsAtSea.leaving(shot, first);
				check("a shot leaving her goes out through her wall", struck(level, shot, deck, between) == null);
				check("the ship beside her stops it", struck(level, shot, between, pastBoth) == second);

				Projectile both = snowball(level);
				ShotsAtSea.leaving(both, first);
				check("in one stride too", struck(level, both, deck, pastBoth) == second);

				Projectile lobbed = snowball(level);
				ShotsAtSea.leaving(lobbed, first);
				Vec3 high = deck.add(0, 10, 0);
				struck(level, lobbed, deck, high);
				check("one that comes back down on her strikes her", struck(level, lobbed, high, deck.add(0, -3, 0)) == first);
			});

			Projectile inside = server.computeOnServer(s -> snowball(s.overworld()));
			server.runOnServer(s -> {
				ShotsAtSea.leaving(inside, first);
				first.dock();
			});
			context.waitTicks(5);
			Vec3 deck = Vec3.atCenterOf(at).add(0, 1, 1);
			server.runOnServer(s -> {
				BlockHitResult hit = world(s.overworld(), inside, deck, deck.add(4, 0, 0));
				check("in port, her wall stops one still inside her", hit.getType() == HitResult.Type.BLOCK && !AtSea.above(hit.getBlockPos()));
			});
			sail(context, server, first);
			server.runOnServer(s -> check("and once she sails again", struck(s.overworld(), inside, deck, deck.add(4, 0, 0)) == first));

			// The same with a real arrow in flight, at a pig in the water's air beyond her wall.
			Pig pig = server.computeOnServer(s -> {
				Pig target = EntityTypes.PIG.create(s.overworld(), EntitySpawnReason.COMMAND);
				target.setNoAi(true);
				target.setNoGravity(true);
				target.snapTo(deck.x + 4.5, deck.y - 0.5, deck.z, 0, 0);
				s.overworld().addFreshEntity(target);
				var arrow = EntityTypes.ARROW.create(s.overworld(), EntitySpawnReason.COMMAND);
				arrow.snapTo(deck.x, deck.y, deck.z, 0, 0);
				arrow.setDeltaMovement(1.5, 0, 0);
				ShotsAtSea.leaving(arrow, first);
				s.overworld().addFreshEntity(arrow);
				return target;
			});
			context.waitTicks(20);
			server.runOnServer(s -> check("an arrow leaving her hits what is beyond her wall", pig.getHealth() < pig.getMaxHealth()));
		}
		if (!failed.isEmpty()) throw new AssertionError("shot leaving ship: " + String.join("; ", failed));
	}

	/** Five wide and seven long, a wall two high along her east side, her helm forward. */
	private MultiBlockShipEntity launch(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		fill(server, at.offset(-2, 0, -3), at.offset(2, 0, 3), "oak_planks");
		fill(server, at.offset(2, 1, -3), at.offset(2, 2, 3), "oak_planks");
		BlockPos helm = at.offset(0, 1, -3);
		server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(helm.getX(), helm.getY(), helm.getZ()));
		context.waitTicks(5);
		return server.computeOnServer(s -> {
			Christening.Outcome outcome = Christening.launch(s.overworld(), helm, ship -> {});
			if (!(outcome instanceof Christening.Launched launched)) throw new AssertionError("not launched: " + outcome);
			return launched.ship();
		});
	}

	/** Under way with a cow at each helm, so she stays so. */
	private static void sail(ClientGameTestContext context, TestServerContext server, MultiBlockShipEntity... ships) {
		server.runOnServer(s -> {
			for (MultiBlockShipEntity ship : ships) {
				var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				cow.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(cow);
				if (!cow.startRiding(ship, true, false)) throw new AssertionError("no rider to keep her sailing");
				if (ship.isDocked()) ship.undock(false);
			}
		});
		context.waitTicks(10);
		server.runOnServer(s -> {
			for (MultiBlockShipEntity ship : ships) {
				if (ship.getShipState() != MultiBlockShipEntity.ShipState.SAILING) throw new AssertionError("she never got under way: " + ship.getShipState());
			}
		});
	}

	private static Projectile snowball(ServerLevel level) {
		return EntityTypes.SNOWBALL.create(level, EntitySpawnReason.COMMAND);
	}

	/** Which ship stops this shot between here and there, or null for none. */
	private static MultiBlockShipEntity struck(ServerLevel level, Projectile shot, Vec3 from, Vec3 to) {
		BlockHitResult hit = world(level, shot, from, to);
		return hit.getType() == HitResult.Type.MISS || !AtSea.above(hit.getBlockPos()) ? null : AtSea.at(level, hit.getBlockPos()).ship();
	}

	private static BlockHitResult world(ServerLevel level, Entity shot, Vec3 from, Vec3 to) {
		ClipContext path = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shot);
		return ShotsAtSea.clip(level, path, level.clip(path), shot);
	}

	private static void fill(TestServerContext server, BlockPos from, BlockPos to, String block) {
		server.runCommand("fill %d %d %d %d %d %d minecraft:%s".formatted(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ(), block));
	}

	private void check(String what, boolean held) {
		if (!held) failed.add(what);
		System.out.println((held ? "PASS" : "FAIL") + " leaving ship: " + what);
	}
}
