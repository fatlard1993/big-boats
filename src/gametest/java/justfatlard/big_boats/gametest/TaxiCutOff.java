package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * The server stops in the middle of a crossing, then a world is opened that was saved in the middle of one
 * and never stopped, as after a crash. Each time there is one ship, whole and docked, with her passenger
 * on deck, her helmsman off the helm and the fare back in the passenger's hands, once.
 */
public final class TaxiCutOff implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		for (boolean crash : new boolean[] {false, true}) this.cutOff(context, crash);
	}

	private void cutOff(ClientGameTestContext context, boolean crash) {
		String when = crash ? "after a crash" : "after a stop";
		TestWorldSave save;
		int blocks;
		BlockPos middle;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			save = world.getWorldSave();
			Quay quay = new Quay(context, world);
			quay.nameBerths();
			quay.board(3);
			Npc npc = quay.npc("ferryman", "on click\ntake emerald from clicker\nsail to Lighthouse\nend");
			quay.run(s -> check(npc.answerWithProgram(quay.player()), "the NPC left the click"));
			check(quay.until(600, () -> !quay.ship.isDocked()) > 0, "she never cast off");
			context.waitTicks(100);
			blocks = quay.blocks;
			middle = quay.middle;
			// What a crash leaves behind is the last save: the same as a stop that no voyage was told of.
			if (crash) quay.run(s -> forgetVoyages());
		}
		try (TestSingleplayerContext world = save.open()) {
			var connection = world.getConnection();
			connection.waitForChunksRender();
			context.waitTicks(120);
			world.getServer().runOnServer(s -> {
				var player = connection.getServerPlayer();
				var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(middle).inflate(120));
				check(ships.size() == 1, when + ", there are " + ships.size() + " ships");
				MultiBlockShipEntity ship = ships.get(0);
				check(ship.isDocked(), when + ", she is at sea with nobody sailing her");
				check(ship.getPassengers().isEmpty(), when + ", her helm is still taken by " + ship.getPassengers());
				check(ship.getBlockCount() == blocks, when + ", she has " + ship.getBlockCount() + " blocks of " + blocks);
				for (BlockPos at : ship.getDockedBlockPositions()) check(!s.overworld().getBlockState(at).isAir(), when + ", a block of hers is gone at " + at);
				check(ship.isAboard(player) && !player.isInWater(), when + ", the passenger is at " + player.position() + ", she at " + ship.position());
				check(player.getInventory().countItem(Items.EMERALD) == 3, when + ", the passenger has " + player.getInventory().countItem(Items.EMERALD) + " emeralds of 3");
				var npcs = s.overworld().getEntitiesOfClass(Npc.class, new AABB(middle).inflate(120));
				check(npcs.size() == 1 && ship.isAboard(npcs.get(0)), when + ", the helmsman is not aboard: " + npcs);
				check(npcs.get(0).getMainHandItem().isEmpty(), when + ", the helmsman has the fare too");
			});
		}
	}

	private static void forgetVoyages() {
		try {
			var underWay = Class.forName("justfatlard.big_boats.taxi.Taxi").getDeclaredField("UNDER_WAY");
			underWay.setAccessible(true);
			Class<?> voyage = Class.forName("justfatlard.big_boats.taxi.Voyage");
			var stage = voyage.getDeclaredField("stage");
			stage.setAccessible(true);
			Object over = java.util.Arrays.stream(stage.getType().getEnumConstants()).filter(each -> each.toString().equals("OVER")).findFirst().orElseThrow();
			for (Object each : (java.util.List<?>) underWay.get(null)) stage.set(each, over);
			((java.util.List<?>) underWay.get(null)).clear();
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not forget the voyages", e);
		}
	}
}
