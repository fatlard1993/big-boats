package justfatlard.big_boats.gametest;

import justfatlard.big_boats.helm.Helm;
import justfatlard.big_boats.helm.Orders;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * With as low a view distance as a server is likely to have, a long run high over open country that nobody
 * has loaded: the ground keeps coming in round her passenger fast enough that she reaches her cruising
 * speed and is never stopped by the edge of it.
 */
public final class TaxiAtSpeed implements FabricClientGameTest {
	private static final int RUN = 400;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.server.runCommand("forceload remove all");
			quay.board(0);
			Npc npc = quay.npc("captain", "wait 20");
			quay.run(s -> {
				s.getPlayerList().setViewDistance(5);
				s.getPlayerList().setSimulationDistance(5);
				npc.runProgram((justfatlard.pandorical.program.Program) null);
			});
			context.waitTicks(20);
			Vec3 target = new Vec3(quay.middle.getX() + RUN, 0, quay.middle.getZ() - 40);
			double[] fastest = {0};
			int[] stalled = {0}, worst = {0}, ticks = {0};
			long[] slowest = {0};
			quay.run(s -> {
				var follow = Helm.sailTo(() -> target, 4);
				double clear = quay.ship.getY() + 20;
				check(Helm.take(quay.ship, npc, quay.player().getUUID(), ship -> {
					// Lifted clear of the land first, which in a flat world is all there is out there.
					if (ship.getY() < clear) return new Orders(0, 0, 1, 0, 0);
					ticks[0]++;
					long began = System.nanoTime();
					Orders orders = follow.orders(ship);
					slowest[0] = Math.max(slowest[0], System.nanoTime() - began);
					fastest[0] = Math.max(fastest[0], ship.speed());
					stalled[0] = ticks[0] > 200 && ship.speed() < 0.1 && Math.abs(ship.getHelmX() - target.x) > 30 ? stalled[0] + 1 : 0;
					worst[0] = Math.max(worst[0], stalled[0]);
					return orders;
				}) == null, "the captain was refused");
				rate(quay.ship);
			});
			int arrived = quay.until(2000, () -> Math.abs(quay.ship.getHelmX() - target.x) < 8);
			Quay.said("%d blocks in %d ticks at view distance 5: fastest %.2f blocks a tick, longest stall %d ticks, slowest tick of planning and steering %.1f ms"
				.formatted(RUN, arrived, fastest[0], worst[0], slowest[0] / 1e6));
			check(arrived > 0, "she never got there: at " + quay.ask(s -> quay.ship.position()) + ", stalled " + worst[0] + " ticks");
			check(fastest[0] > 0.65, "she never got up to speed: " + fastest[0]);
			check(worst[0] < 40, "she was stopped " + worst[0] + " ticks by ground not loaded");
			quay.run(s -> check(quay.ship.isAboard(quay.player()), "the passenger was left behind at " + quay.player().position()));
		}
	}

	/** As a breeze rod in her helm would make her, without the rod. */
	private static void rate(justfatlard.big_boats.ship.MultiBlockShipEntity ship) {
		try {
			var windborne = ship.getClass().getDeclaredField("windborne");
			windborne.setAccessible(true);
			windborne.setBoolean(ship, true);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not make her Windborne", e);
		}
	}
}
