package justfatlard.big_boats.gametest;

import java.util.UUID;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;

import static justfatlard.big_boats.gametest.Quay.check;

/** The passenger gone right across the world mid-voyage, and the ground under her with them: she is docked whole, and the fare is back in their hands. */
public final class TaxiLeftBehind implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.nameBerths();
			farAway(quay);
		}
	}

	private static void farAway(Quay quay) {
		int x = quay.middle.getX(), y = quay.middle.getY(), z = quay.middle.getZ();
		Npc far = TaxiInTrouble.setOut(quay, "far");
		quay.server.runCommand("forceload remove all");
		quay.context.waitTicks(60);
		quay.run(s -> {
			quay.player().setGameMode(GameType.CREATIVE);
			quay.player().teleportTo(x + 3000.5, y + 60, z + 0.5);
		});
		quay.context.waitTicks(200);
		UUID her = quay.ship.getUUID();
		for (int waited = 0; waited < 1200 && quay.ask(s -> quay.level(s).getEntity(her) != null); waited += 20) quay.context.waitTicks(20);
		check(quay.ask(s -> quay.level(s).getEntity(her) == null), "her ground never unloaded, so this proves nothing");
		quay.run(s -> quay.player().teleportTo(x + 0.5, y + 3, z + 0.5));
		quay.server.runCommand("forceload add %d %d %d %d".formatted(x - Quay.WIDE, z - Quay.LONG, x + Quay.WIDE, z + Quay.LONG));
		quay.context.waitTicks(80);
		quay.run(s -> {
			check(quay.level(s).getEntity(her) instanceof MultiBlockShipEntity, "she is gone after her ground unloaded");
			quay.ship = (MultiBlockShipEntity) quay.level(s).getEntity(her);
			for (var npc : quay.level(s).getEntitiesOfClass(Npc.class, new AABB(quay.middle).inflate(120))) npc.discard();
		});
		quay.whole("the passenger far away");
		check(quay.emeralds() == 3, "gone far away, the passenger has " + quay.emeralds() + " emeralds of 3");
	}
}
