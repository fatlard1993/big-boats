package justfatlard.big_boats.gametest;

import justfatlard.big_boats.helm.Helm;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * An NPC sails the program as the ferry was first asked for, the whole of what the player holds its fare,
 * with a villager standing on deck beside them. Then a villager with no program, owner or player about it
 * takes the helm through the API alone, and follows a target that moves as she sails.
 */
public final class TaxiByNpc implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.nameBerths();
			quay.board(3);
			var villager = quay.ask(s -> {
				var made = EntityTypes.VILLAGER.create(quay.level(s), EntitySpawnReason.COMMAND);
				Vec3 spot = quay.ship.pose().toWorldPoint(new Vec3(-0.5, 0, 3.5));
				made.snapTo(spot.x, spot.y, spot.z, 0, 0);
				made.setNoAi(true);
				quay.level(s).addFreshEntity(made);
				return made;
			});
			Npc npc = quay.npc("ferryman", "on click\nask Where to?\nchoice Harbour Town\ntake emerald from clicker\nsail to Harbour Town\nchoice Lighthouse\ntake emerald from clicker\nsail to Lighthouse\nend\nend");
			quay.run(s -> check(npc.answerWithProgram(quay.player()), "the NPC left the click"));
			quay.press("answer:1");
			check(quay.until(400, () -> !quay.ship.isDocked()) > 0, "she never cast off; " + quay.ask(s -> npc.getProgramFailure()));
			check(quay.emeralds() == 0, "the fare was not taken");
			check(quay.until(2400, () -> quay.ship.isDocked()) > 0, "she never docked");
			quay.whole("at Lighthouse");
			quay.at(quay.lighthouse, "at Lighthouse");
			quay.playerOnDeck("at Lighthouse");
			quay.run(s -> {
				check(npc.getMainHandItem().is(Items.EMERALD) && npc.getMainHandItem().getCount() == 3, "the NPC holds " + npc.getMainHandItem() + " for its fare");
				check(quay.ship.isAboard(npc) && !npc.isInWater(), "the NPC is not aboard: at " + npc.position());
				check(quay.ship.isAboard(villager) && !villager.isInWater(), "the villager did not ride along: at " + villager.position());
			});

			// Any mob, no program, and a target that moves: first ahead, then back the other way.
			quay.run(s -> quay.player().teleportTo(quay.middle.getX() + 0.5, quay.middle.getY() + 3, quay.middle.getZ() + 0.5));
			Vec3[] target = {new Vec3(quay.middle.getX() - 18, 0, quay.middle.getZ() + 20)};
			quay.run(s -> {
				var harbour = justfatlard.big_boats.helm.Harbour.leaving(quay.ship);
				while (harbour.work() == justfatlard.big_boats.helm.Harbour.Status.WORKING) {}
				var follow = Helm.sailTo(() -> target[0], 4);
				var refused = Helm.take(quay.ship, villager, null, ship -> harbour.done() ? follow.orders(ship) : harbour.orders(ship));
				check(refused == null, "the villager was refused the helm: " + refused);
			});
			check(quay.until(1600, () -> near(quay, target[0], 6)) > 0, "the villager never reached the target: at " + quay.ask(s -> quay.ship.position()));
			target[0] = new Vec3(quay.middle.getX() - 18, 0, quay.middle.getZ() - 35);
			check(quay.until(1600, () -> near(quay, target[0], 6)) > 0, "the villager did not follow the target: at " + quay.ask(s -> quay.ship.position()));
			quay.run(s -> check(Helm.leave(quay.ship), "she could not be moored in open water"));
			context.waitTicks(10);
			quay.whole("after the villager left the helm");
			quay.run(s -> check(quay.ship.isAboard(villager), "the villager is not on deck: at " + villager.position()));
		}
	}

	private static boolean near(Quay quay, Vec3 at, double within) {
		return Math.hypot(at.x - quay.ship.getHelmX(), at.z - quay.ship.getHelmZ()) < within;
	}
}
