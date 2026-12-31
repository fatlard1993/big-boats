package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Whoever is aboard a flying ship is on her boards once she docks, however she was moving: her
 * pilot stepping off, a passenger standing or jumping, and one getting up off a cushion about when
 * she docks. There is nothing under her to stand on, and feet a hair inside a floor fall through it.
 *
 * <p>She is steered and watched on the server's own ticks, so that a voyage is a few long waits: a test
 * run can hurry those, and never a wait of one tick.
 */
public final class SetDownInTheSky implements FabricClientGameTest {
	private static final int UP = 50;
	/** Her deck from the helm, which stands at the middle of her after edge. */
	private static final int LENGTH = 9, BEAM = 2;

	private enum Way {
		UP(0, 0.1, 0), DOWN(0, -0.1, 0), AHEAD(-0.3, 0, 0), FAST(-0.7, 0, 0), TURNING(-0.3, 0.1, 2.3);
		final double along, up, turn;
		Way(double along, double up, double turn) { this.along = along; this.up = up; this.turn = turn; }
	}

	enum Doing { STANDING, JUMPING, GETTING_UP, HITCHING }

	/** A slow line, both ways, counted in the game's ticks: the test's own server is reached at once. */
	private static final class Lag extends ChannelDuplexHandler {
		private record Held(long due, Runnable pass) {}

		private final ArrayDeque<Held> in = new ArrayDeque<>(), out = new ArrayDeque<>();
		private volatile int ticks;
		private volatile long now;

		static Lag on(ClientGameTestContext context) {
			Lag lag = new Lag();
			context.runOnClient(client -> {
				Channel channel;
				try {
					var field = Connection.class.getDeclaredField("channel");
					field.setAccessible(true);
					channel = (Channel) field.get(client.getConnection().getConnection());
				} catch (ReflectiveOperationException e) {
					throw new AssertionError("no line to slow", e);
				}
				channel.pipeline().addBefore("packet_handler", "test_lag", lag);
				net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(ticking -> {
					lag.now++;
					if (channel.isOpen()) channel.eventLoop().submit(lag::release).syncUninterruptibly();
				});
			});
			return lag;
		}

		void set(ClientGameTestContext context, int each) {
			ticks = each;
			context.waitTicks(30);
		}

		private void release() {
			for (var queue : List.of(in, out)) while (!queue.isEmpty() && queue.peek().due() <= now) queue.poll().pass().run();
		}

		@Override
		public void channelRead(ChannelHandlerContext line, Object message) {
			if (ticks == 0 && in.isEmpty()) line.fireChannelRead(message);
			else in.add(new Held(now + ticks, () -> line.fireChannelRead(message)));
		}

		@Override
		public void write(ChannelHandlerContext line, Object message, ChannelPromise promise) {
			if (ticks == 0 && out.isEmpty()) line.write(message, promise);
			else out.add(new Held(now + ticks, () -> line.writeAndFlush(message, promise)));
		}
	}

	private static void turn(MultiBlockShipEntity ship, double degrees) {
		try {
			var yaw = MultiBlockShipEntity.class.getDeclaredField("yawRadians");
			yaw.setAccessible(true);
			yaw.setFloat(ship, yaw.getFloat(ship) + (float) Math.toRadians(degrees));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not turn the ship", e);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this starts a server, so only a full run comes here.
		if (!Smoke.full()) return;
		voyages(context, true, 3, () -> {}, Doing.STANDING, Doing.JUMPING, Doing.GETTING_UP);
	}

	/** @param hitch the server held up, before she docks and after */
	static void voyages(ClientGameTestContext context, boolean pilots, int times, Runnable hitch, Doing... doings) {
		steered = false;
		steering = null;
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(onFreePort());
				TestDedicatedServerConnection connection = server.connect()) {
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule fall_damage false");
			server.runCommand("gamemode spectator @a");
			BlockPos helm = server.computeOnServer(s -> connection.getServerPlayer().blockPosition()).above(UP);
			int x = helm.getX(), y = helm.getY(), z = helm.getZ();
			server.runCommand("tp @a %d %d %d".formatted(x + 1, y + 1, z));
			context.waitTicks(20);
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks".formatted(x - LENGTH, y - 1, z - BEAM, x, y - 1, z + BEAM));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm[facing=west,windborne=true]".formatted(x - 1, y, z));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x - 4, y + 8, z));
			context.waitTicks(60);
			server.runCommand("tp @a %.1f %d %.1f".formatted(x - 3.5, y, z + 0.5));
			server.runCommand("gamemode survival @a");
			context.waitTicks(20);
			ServerPlayer player = server.computeOnServer(s -> connection.getServerPlayer());
			MultiBlockShipEntity ship = server.computeOnServer(s -> ship(s, helm));
			int cushion = server.computeOnServer(s -> {
				Cushion seat = new Cushion(EntityTypes.CUSHION, s.overworld());
				seat.setPos(x - 5.5, y, z + 0.5);
				s.overworld().addFreshEntity(seat);
				return seat.getId();
			});
			int cow = server.computeOnServer(s -> {
				var rider = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				rider.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				rider.setPersistenceRequired();
				// Loose on a narrow deck in the sky between voyages: with its mind gone, a fall is the ship's doing and not a stroll.
				rider.removeAllGoals(goal -> true);
				s.overworld().addFreshEntity(rider);
				return rider.getId();
			});
			List<String> lost = new ArrayList<>();

			// Her pilot, with the keys a player presses: climbing or diving still as they step off.
			for (Way way : pilots ? new Way[] {Way.UP, Way.DOWN, Way.AHEAD, Way.UP, Way.DOWN, Way.AHEAD} : new Way[0]) {
				Vec3 seat = server.computeOnServer(s -> {
					check(ship.tryMount(player), "the ship takes her pilot");
					if (ship.isDocked()) ship.undock();
					check(!ship.isDocked() && ship.isWindborne(), "she flies");
					return ship.pose().toLocalPoint(new Vec3(ship.getX(), ship.getY(), ship.getZ()));
				});
				context.waitTicks(15);
				context.runOnClient(client -> client.player.setXRot(way == Way.DOWN ? 60 : 0));
				if (way == Way.AHEAD) context.getInput().holdKey(options -> options.keyUp);
				else context.getInput().holdKey(options -> options.keyJump);
				context.waitTicks(way == Way.AHEAD ? 40 : 17);
				context.getInput().holdKeyFor(options -> options.keyShift, 3);
				context.getInput().releaseKey(options -> options.keyUp);
				context.getInput().releaseKey(options -> options.keyJump);
				settled(context, server, ship, player, seat, "the pilot stepping off, going " + way, lost, 40);
			}

			Vec3 amidships = server.computeOnServer(s -> new Vec3(-3.5, 0, 0.5));
			Vec3 onCushion = server.computeOnServer(s -> {
				Entity seat = s.overworld().getEntity(cushion);
				check(seat != null, "the cushion went overboard");
				return ship.pose().toLocalPoint(seat.position());
			});
			Lag lag = Lag.on(context);
			Random random = new Random(20261228);
			for (int each : new int[] {0, 3, 8}) {
				lag.set(context, each);
				for (Way way : Way.values()) {
					for (int again = 0; again < times; again++) {
						for (Doing doing : doings) {
							board(context, server, ship, player, cow, amidships, each, lost);
							if (doing == Doing.GETTING_UP) {
								server.runOnServer(s -> check(player.startRiding(s.overworld().getEntity(cushion), true, false), "sits down"));
							}
							sail(context, server, ship, way, 10 + random.nextInt(8) + 2 * each);
							int before = random.nextInt(7);
							if (doing == Doing.JUMPING) {
								context.getInput().holdKeyFor(options -> options.keyJump, 2);
								sail(context, server, ship, way, before + each);
							}
							if (doing == Doing.GETTING_UP) {
								context.getInput().holdKey(options -> options.keyShift);
								int waited = 0;
								while (server.computeOnServer(s -> player.isPassenger())) {
									sail(context, server, ship, way, 1);
									check(++waited < 40, "sneaking gets nobody off a cushion");
								}
								context.getInput().releaseKey(options -> options.keyShift);
								sail(context, server, ship, way, before);
							}
							server.runOnServer(s -> {
								hitch.run();
								helmsman(s, cow).stopRiding();
								hitch.run();
							});
							String who = "a passenger " + doing + (doing == Doing.GETTING_UP ? " " + before + " ticks before" : "")
								+ ", going " + way + ", " + 2 * each + " ticks of lag";
							settled(context, server, ship, player, doing == Doing.GETTING_UP ? onCushion : amidships, who, lost, 40 + 4 * each);
						}
					}
				}
			}
			lag.set(context, 0);
			check(lost.isEmpty(), "not on her deck once she docked: " + String.join("; ", lost));
		}
	}

	/** The cow at the helm, casting her off, and the player on her deck at this spot of hers. */
	private static void board(ClientGameTestContext context, TestDedicatedServerContext server, MultiBlockShipEntity ship,
			ServerPlayer player, int cow, Vec3 spot, int lag, List<String> lost) {
		server.runOnServer(s -> {
			Vec3 at = ship.pose().toWorldPoint(spot);
			player.teleportTo(at.x, at.y, at.z);
		});
		context.waitTicks(10 + 2 * lag);
		server.runOnServer(s -> {
			Entity helmsman = helmsman(s, cow);
			Vec3 stood = ship.pose().toLocalPoint(helmsman.position());
			if (steered && stood.y < -0.6) lost.add("the pilot of the voyage before, " + stood + " from her helm");
			check(helmsman.startRiding(ship, true, false), "the cow takes the helm");
			steered = true;
			if (ship.isDocked()) ship.undock();
			check(!ship.isDocked(), "she casts off");
		});
		context.waitTicks(10 + 2 * lag);
	}

	private static LivingEntity steering;
	/** Before the cow's first voyage a player had the helm, and where the cow stood by then is nothing to do with being set down from it. */
	private static boolean steered;

	/** Mended each time it is asked for, and what hurt it said: it steers more voyages than any cow would. */
	private static LivingEntity helmsman(MinecraftServer s, int cow) {
		if (s.overworld().getEntity(cow) instanceof LivingEntity there) steering = there;
		check(steering != null && !steering.isRemoved(), "the cow at the helm is gone: " + (steering == null ? "never there" : steering.getRemovalReason()
			+ " at " + steering.position() + ", last hurt by " + steering.getLastDamageSource()));
		if (steering.getHealth() < steering.getMaxHealth()) {
			System.out.println("[big-boats test] the cow is hurt, " + steering.getHealth() + " left, by " + steering.getLastDamageSource());
			steering.setHealth(steering.getMaxHealth());
		}
		return steering;
	}

	private static void sail(ClientGameTestContext context, TestDedicatedServerContext server, MultiBlockShipEntity ship, Way way, int ticks) {
		if (ticks == 0) return;
		int[] sailed = {0};
		eachTick(context, server, ticks, s -> {
			sailed[0]++;
			Vec3 ahead = justfatlard.big_boats.util.ShipBlockUtils.rotateXZ(way.along, 0, ship.pose().yawRadians());
			nudge(ship, "helmX", ahead.x);
			nudge(ship, "helmZ", ahead.z);
			turn(ship, way.turn);
			// Her own easing is what moves her in height, so she is held well off it.
			if (way.up != 0) nudge(ship, "heldY", ship.getY() + Math.signum(way.up) * 5 - field(ship, "heldY"));
		});
		check(server.computeOnServer(s -> sailed[0]) == ticks, "she was steered for " + sailed[0] + " ticks and not " + ticks);
	}

	private static volatile Consumer<MinecraftServer> doing;
	private static boolean listening;

	/** Done before each of the server's next ticks, as many as are waited for. */
	private static void eachTick(ClientGameTestContext context, TestDedicatedServerContext server, int ticks, Consumer<MinecraftServer> what) {
		if (!listening) {
			listening = true;
			ServerTickEvents.START_SERVER_TICK.register(s -> {
				if (doing != null) doing.accept(s);
			});
		}
		server.runOnServer(s -> doing = what);
		context.waitTicks(ticks);
		server.runOnServer(s -> doing = null);
	}

	/** Docked, and the player on her boards within a step or two of the spot they were at, the whole time after. */
	private static void settled(ClientGameTestContext context, TestDedicatedServerContext server, MultiBlockShipEntity ship,
			ServerPlayer player, Vec3 spot, String who, List<String> lost, int ticks) {
		int waited = 0;
		while (!server.computeOnServer(s -> ship.isDocked())) {
			context.waitTick();
			check(++waited < 20, who + ": she never docked");
		}
		double[] seen = {Double.MAX_VALUE, 0, 0};
		eachTick(context, server, ticks, s -> {
			Vec3 at = ship.pose().toLocalPoint(player.position());
			seen[0] = Math.min(seen[0], at.y);
			seen[1] = Math.max(seen[1], Math.hypot(at.x - spot.x, at.z - spot.z));
			seen[2]++;
		});
		double lowest = server.computeOnServer(s -> seen[0]), furthest = seen[1];
		check(seen[2] == ticks, who + " was watched for " + seen[2] + " ticks and not " + ticks);
		boolean aboard = lowest > -0.01 && furthest < 1.6;
		System.out.printf("[big-boats test] %s: lowest %.2f from her deck, %.2f from their spot: %s%n", who, lowest, furthest, aboard ? "aboard" : "LOST");
		if (!aboard) lost.add(who);
	}

	private static double field(MultiBlockShipEntity ship, String name) {
		try {
			var field = MultiBlockShipEntity.class.getDeclaredField(name);
			field.setAccessible(true);
			return field.getDouble(ship);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not read the ship", e);
		}
	}

	private static void nudge(MultiBlockShipEntity ship, String name, double by) {
		try {
			var field = MultiBlockShipEntity.class.getDeclaredField(name);
			field.setAccessible(true);
			field.setDouble(ship, field.getDouble(ship) + by);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not move the ship", e);
		}
	}

	/** Not the default port: a real server may be running beside the test. */
	private static Properties onFreePort() {
		Properties properties = new Properties();
		try (ServerSocket socket = new ServerSocket(0)) {
			properties.setProperty("server-port", String.valueOf(socket.getLocalPort()));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return properties;
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos near) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(near).inflate(60));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
