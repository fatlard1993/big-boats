package justfatlard.big_boats.gametest;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Predicate;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import justfatlard.big_boats.helm.Lookout;
import justfatlard.big_boats.ship.Lodestones;
import justfatlard.big_boats.ship.ShipCollision;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Whoever steers, and the ship herself, look at land that is still being made without stopping the server until it is:
 * the pilot's chart, a mooring, a turn, a mob's course, and the lodestone a compass points to.
 */
public final class SailsPastUnmadeLand implements FabricClientGameTest {
	private static int places;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		places = 0;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.run(s -> {
				ServerLevel level = quay.level(s);
				LongSet none = new LongOpenHashSet();
				ShipCollision hull = new ShipCollision();
				hull.computeHullBlocks(quay.ship.getBlocks());
				waitsForNone(level, "the pilot's chart", at -> unseen(quay, level, at));
				waitsForNone(level, "looking for a mooring", at -> !Lookout.mooringClear(quay.ship, pose(at)));
				waitsForNone(level, "turning", at -> hull.checkTurnBlocked(level, pose(at), none));
				waitsForNone(level, "a mob's course", at -> !hull.clearForMob(level, pose(at), none));
				waitsForNone(level, "sailing on", at -> hull.checkMove(level, pose(at), none, 0).blocked());
				waitsForNone(level, "a compass's lodestone", at -> !stands(s, level, at));
			});
			Quay.check(places == 6, "only " + places + " of 6 were tried");
		}
		System.out.println("[big boats test] PASSED SailsPastUnmadeLand");
	}

	/** Fresh land each time, asked for and not made. It must be so still when whoever looked at it is done. */
	private static void waitsForNone(ServerLevel level, String who, Predicate<BlockPos> refuses) {
		BlockPos at = new BlockPos(100_008 + 1600 * ++places, 63, 8);
		level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(at), 2);
		level.getChunkSource().tick(() -> false, false);
		Quay.check(level.isLoaded(at), "the land for " + who + " was not asked for, so this shows nothing");
		Quay.check(!made(level, at), "the land for " + who + " is made already, so this shows nothing");
		boolean refused = refuses.test(at);
		Quay.check(!made(level, at), who + " stopped the server to make the land");
		Quay.check(refused, who + " took land nobody has seen for clear");
	}

	private static boolean made(ServerLevel level, BlockPos at) {
		return level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null;
	}

	private static ShipPose pose(BlockPos at) {
		return new ShipPose(at.getX(), at.getY(), at.getZ(), 0);
	}

	/** What she cannot see she must guess at, which costs more than the clear water's 1. */
	private static boolean unseen(Quay quay, ServerLevel level, BlockPos at) {
		return reflected(() -> {
			Class<?> hull = Class.forName("justfatlard.big_boats.helm.Hull"), chart = Class.forName("justfatlard.big_boats.helm.SeaChart");
			Method of = open(hull.getDeclaredMethod("of", quay.ship.getClass(), double.class));
			Constructor<?> make = chart.getDeclaredConstructor(Level.class, hull);
			make.setAccessible(true);
			Object drawn = make.newInstance(level, of.invoke(null, quay.ship, (double) at.getY()));
			open(chart.getDeclaredMethod("newTick")).invoke(drawn);
			Object cell = open(chart.getDeclaredMethod("cellAt", double.class, double.class)).invoke(null, (double) at.getX(), (double) at.getZ());
			return (double) open(chart.getDeclaredMethod("toll", long.class, double.class)).invoke(drawn, cell, 4.0) > 1;
		});
	}

	private static boolean stands(MinecraftServer s, ServerLevel level, BlockPos at) {
		return reflected(() -> (boolean) open(Lodestones.class.getDeclaredMethod("standsAt", MinecraftServer.class, GlobalPos.class))
			.invoke(null, s, GlobalPos.of(level.dimension(), at)));
	}

	private static Method open(Method method) {
		method.setAccessible(true);
		return method;
	}

	private interface Reflected { boolean ask() throws ReflectiveOperationException; }

	private static boolean reflected(Reflected what) {
		try {
			return what.ask();
		} catch (InvocationTargetException e) {
			throw new AssertionError(e.getCause());
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}
