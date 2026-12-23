package justfatlard.big_boats.gametest;

import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.copper_golem_workers.Owners;
import justfatlard.copper_golem_workers.Programs;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.program.Program;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * The ferryman of Copper Golem Workers' examples: clicked, it asks where to, takes one emerald of three,
 * sails round an island and in beside a pier with the player on deck, and puts the fare in her chest.
 * Then back again, and then the player takes the helm by hand as ever.
 */
public final class TaxiByGolem implements FabricClientGameTest {
	private static final String FERRYMAN = """
		on click with emerald
		ask Where to?
		choice Harbour Town
		take 1 emerald from clicker
		sail to Harbour Town
		put emerald into nearest chest
		choice Lighthouse
		take 1 emerald from clicker
		sail to Lighthouse
		put emerald into nearest chest
		end
		end
		""";

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.nameBerths();
			quay.board(3);
			CopperGolem golem = quay.ask(s -> {
				CopperGolem made = EntityTypes.COPPER_GOLEM.create(quay.level(s), EntitySpawnReason.COMMAND);
				Vec3 spot = quay.ship.pose().toWorldPoint(new Vec3(-0.5, 0, 1.5));
				made.snapTo(spot.x, spot.y, spot.z, 0, 0);
				made.setPersistenceRequired();
				made.setAttached(Owners.OWNER, quay.player().getUUID());
				quay.level(s).addFreshEntity(made);
				Program.Parsed parsed = Program.parse(FERRYMAN);
				check(parsed.ok(), "the ferryman does not parse: " + parsed.problems());
				Programs.assign(made, parsed.program());
				return made;
			});
			context.waitTicks(40);

			this.trip(quay, golem, "answer:1", "at Lighthouse");
			quay.at(quay.lighthouse, "at Lighthouse");
			this.trip(quay, golem, "answer:0", "back at Harbour Town");
			quay.at(quay.harbour, "back at Harbour Town");
			quay.run(s -> check(quay.player().getInventory().countItem(Items.EMERALD) == 1, "two trips did not cost two emeralds"));

			// By hand, as before: the player's hull goes through what a helmsman's stops at, and stepping off docks her.
			int x = quay.harbour.getX(), y = quay.harbour.getY(), z = quay.harbour.getZ();
			quay.fill(x - 4, y - 1, z - 9, x + 4, y, z - 9, "minecraft:cobweb");
			quay.fill(x - 4, y - 1, z + 11, x + 4, y, z + 11, "minecraft:cobweb");
			quay.run(s -> {
				check(quay.ship.tryMount(quay.player()), "the player could not take the helm after the golem");
				check(!quay.ship.isDocked(), "she did not cast off for the player");
				PlayerInputStorage.setInput(quay.player().getUUID(), new Input(true, false, false, false, false, false, false));
			});
			int through = quay.until(200, () -> Math.abs(quay.ship.getHelmZ() - z) > 9);
			quay.run(s -> {
				PlayerInputStorage.setInput(quay.player().getUUID(), Input.EMPTY);
				check(through > 0, "sailed by hand she did not go through a cobweb: at " + quay.ship.position());
			});
			context.waitTicks(80);
			quay.run(s -> quay.player().stopRiding());
			context.waitTicks(10);
			quay.server.runCommand("kill @e[type=item]");
			quay.whole("after sailing by hand");
		}
	}

	private void trip(Quay quay, CopperGolem golem, String answer, String when) {
		int before = quay.emeralds();
		quay.run(s -> check(UseEntityCallback.EVENT.invoker().interact(quay.player(), quay.player().level(), InteractionHand.MAIN_HAND, golem, null)
			!= InteractionResult.PASS, "the golem left the click to the game"));
		quay.press(answer);
		check(quay.until(400, () -> !quay.ship.isDocked()) > 0, "she never cast off; " + quay.ask(s -> Programs.lastFailure(golem)));
		check(quay.emeralds() == before - 1, "the fare was not one emerald: " + before + " became " + quay.emeralds());
		check(quay.ask(s -> golem.getMainHandItem().isEmpty()), "the golem holds the fare at sea");
		int docked = quay.until(2400, () -> quay.ship.isDocked());
		check(docked > 0, "she never docked: at " + quay.ask(s -> quay.ship.position()));
		quay.whole(when);
		quay.playerOnDeck(when);
		int banked = quay.until(600, () -> golem.getMainHandItem().isEmpty() && fares(quay) >= 1);
		check(banked > 0, when + ", the fare is not in her chest: she has " + quay.ask(s -> fares(quay)) + ", the golem " + golem.getMainHandItem()
			+ "; " + quay.ask(s -> Programs.lastFailure(golem)));
		// It shuts the chest before it will hear another click.
		quay.context.waitTicks(60);
		Quay.said(when + " in " + docked + " ticks, the fare in her chest");
	}

	private static int fares(Quay quay) {
		int count = 0;
		for (var at : quay.ship.getDockedBlockPositions()) {
			if (quay.ship.level().getBlockEntity(at) instanceof ChestBlockEntity chest) count += chest.countItem(Items.EMERALD);
		}
		return count;
	}
}
